package com.example.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.DownloadState
import com.example.data.ModelSlot
import com.example.data.SherpaModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class ImportedModelFile(
    val absolutePath: String,
    val displayName: String,
    val sizeBytes: Long,
    val isSherpaDirectory: Boolean = false,
    val detectedSherpaType: SherpaModelType = SherpaModelType.AUTO
)

class ModelFileManager(private val context: Context) {

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val modelsDir: File
        get() = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

    private val sherpaDir: File
        get() = File(context.filesDir, "sherpa_models").apply { if (!exists()) mkdirs() }

    private val activeCalls = ConcurrentHashMap<ModelSlot, Call>()
    private val activeJobs = ConcurrentHashMap<ModelSlot, Job>()

    private val _downloads = MutableStateFlow(
        ModelSlot.entries.associateWith { DownloadState(slot = it) }
    )
    val downloads: StateFlow<Map<ModelSlot, DownloadState>> = _downloads.asStateFlow()

    /**
     * Copies a user-selected file from Android SAF into app-private storage.
     * Automatically extracts `.tar.bz2`, `.tbz2`, or `.zip` archives into `sherpa_models/`
     * when importing Sherpa-ONNX Whisper/Moonshine/SenseVoice packages.
     */
    suspend fun importFromUri(
        slot: ModelSlot,
        uri: Uri,
        expectSherpaArchive: Boolean = false
    ): Result<ImportedModelFile> = withContext(Dispatchers.IO) {
        runCatching {
            val originalName = queryDisplayName(uri) ?: "${slot.key}_model.litertlm"
            val sanitizedName = sanitizeFilename(originalName)
            val isArchive = expectSherpaArchive || isArchiveFilename(originalName)

            val destFile = File(modelsDir, "${slot.key}_$sanitizedName")
            val tempFile = File(modelsDir, "${slot.key}_$sanitizedName.importing")

            _downloads.update {
                it + (slot to DownloadState(slot = slot, isDownloading = true, statusText = "IMPORTING FILE..."))
            }

            val totalBytes = queryFileSize(uri)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var copied = 0L
                    var lastEmit = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit > 120L) {
                            lastEmit = now
                            _downloads.update {
                                it + (slot to DownloadState(
                                    slot = slot,
                                    bytesDownloaded = copied,
                                    totalBytes = totalBytes,
                                    isDownloading = true,
                                    statusText = "IMPORTING..."
                                ))
                            }
                        }
                    }
                    output.flush()
                }
            } ?: throw IllegalStateException("Could not open selected file.")

            if (isArchive) {
                extractSherpaArchive(slot, tempFile, originalName)
            } else {
                if (destFile.exists()) destFile.delete()
                if (!tempFile.renameTo(destFile)) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                }
                _downloads.update { it + (slot to DownloadState(slot = slot)) }
                ImportedModelFile(
                    absolutePath = destFile.absolutePath,
                    displayName = originalName,
                    sizeBytes = destFile.length()
                )
            }
        }.onFailure { err ->
            _downloads.update {
                it + (slot to DownloadState(
                    slot = slot,
                    isDownloading = false,
                    error = if (err is CancellationException) null else err.message
                ))
            }
        }
    }

    suspend fun downloadFromUrl(
        slot: ModelSlot,
        url: String,
        bearerToken: String = "",
        customDisplayName: String = "",
        isSherpaArchive: Boolean = false
    ): Result<ImportedModelFile> = withContext(Dispatchers.IO) {
        val trimmedUrl = url.trim()
        if (!trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://")) {
            val err = "Enter a valid http:// or https:// model URL."
            _downloads.update { it + (slot to DownloadState(slot = slot, error = err)) }
            return@withContext Result.failure(IllegalArgumentException(err))
        }

        val fileNameFromUrl = trimmedUrl
            .substringBefore("?")
            .substringAfterLast("/")
            .ifBlank { "${slot.key}_model.litertlm" }
        val sanitizedName = sanitizeFilename(fileNameFromUrl)
        val shouldExtract = isSherpaArchive || isArchiveFilename(fileNameFromUrl)
        val destFile = File(modelsDir, "${slot.key}_$sanitizedName")
        val partFile = File(modelsDir, "${slot.key}_$sanitizedName.part")

        _downloads.update {
            it + (slot to DownloadState(slot = slot, isDownloading = true, statusText = "CONNECTING..."))
        }

        try {
            val requestBuilder = Request.Builder().url(trimmedUrl)
            if (bearerToken.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
            }
            val call = okHttpClient.newCall(requestBuilder.build())
            activeCalls[slot] = call
            currentCoroutineContext()[Job]?.let { activeJobs[slot] = it }

            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val msg = when (response.code) {
                        401, 403 -> "HTTP ${response.code}: Access denied. Add your Hugging Face Bearer token for gated models."
                        404 -> "HTTP 404: Model file not found at this URL."
                        else -> "Download failed (HTTP ${response.code})."
                    }
                    throw IllegalStateException(msg)
                }

                val body = response.body ?: throw IllegalStateException("Empty download response.")
                val contentLength = body.contentLength()
                var downloaded = 0L
                var lastEmit = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 120L) {
                                lastEmit = now
                                _downloads.update {
                                    it + (slot to DownloadState(
                                        slot = slot,
                                        bytesDownloaded = downloaded,
                                        totalBytes = contentLength,
                                        isDownloading = true,
                                        statusText = "DOWNLOADING..."
                                    ))
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (shouldExtract) {
                val extracted = extractSherpaArchive(
                    slot = slot,
                    archiveFile = partFile,
                    displayName = customDisplayName.ifBlank { fileNameFromUrl }
                )
                Result.success(extracted)
            } else {
                if (destFile.exists()) destFile.delete()
                if (!partFile.renameTo(destFile)) {
                    partFile.copyTo(destFile, overwrite = true)
                    partFile.delete()
                }
                _downloads.update { it + (slot to DownloadState(slot = slot)) }
                Result.success(
                    ImportedModelFile(
                        absolutePath = destFile.absolutePath,
                        displayName = customDisplayName.ifBlank { fileNameFromUrl },
                        sizeBytes = destFile.length()
                    )
                )
            }
        } catch (e: CancellationException) {
            runCatching { partFile.delete() }
            _downloads.update { it + (slot to DownloadState(slot = slot)) }
            Result.failure(e)
        } catch (e: Throwable) {
            runCatching { partFile.delete() }
            _downloads.update {
                it + (slot to DownloadState(
                    slot = slot,
                    isDownloading = false,
                    error = e.message ?: "Download failed."
                ))
            }
            Result.failure(e)
        } finally {
            activeCalls.remove(slot)
            activeJobs.remove(slot)
        }
    }

    private suspend fun extractSherpaArchive(
        slot: ModelSlot,
        archiveFile: File,
        displayName: String
    ): ImportedModelFile {
        _downloads.update {
            it + (slot to DownloadState(
                slot = slot,
                isDownloading = true,
                statusText = "EXTRACTING ARCHIVE..."
            ))
        }

        val folderSlug = sanitizeFilename(
            displayName
                .removeSuffix(".tar.bz2")
                .removeSuffix(".tbz2")
                .removeSuffix(".zip")
        ).ifBlank { "sherpa_asr" }
        val targetRoot = File(sherpaDir, folderSlug)
        if (targetRoot.exists()) {
            targetRoot.deleteRecursively()
        }
        targetRoot.mkdirs()

        val canonicalRoot = targetRoot.canonicalPath + File.separator
        val lower = archiveFile.name.lowercase()
        val isZip = lower.endsWith(".zip") || displayName.lowercase().endsWith(".zip")

        try {
            if (isZip) {
                ZipInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { zis ->
                    var entry = zis.nextEntry
                    val buffer = ByteArray(64 * 1024)
                    while (entry != null) {
                        currentCoroutineContext().ensureActive()
                        val outFile = File(targetRoot, entry.name)
                        if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                            throw SecurityException("Blocked unsafe archive path: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                while (true) {
                                    val len = zis.read(buffer)
                                    if (len == -1) break
                                    fos.write(buffer, 0, len)
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } else {
                BufferedInputStream(FileInputStream(archiveFile)).use { bis ->
                    BZip2CompressorInputStream(bis).use { bzis ->
                        TarArchiveInputStream(bzis).use { tis ->
                            var entry = tis.nextEntry
                            val buffer = ByteArray(64 * 1024)
                            while (entry != null) {
                                currentCoroutineContext().ensureActive()
                                val outFile = File(targetRoot, entry.name)
                                if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                                    throw SecurityException("Blocked unsafe tar entry: ${entry.name}")
                                }
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else if (entry.isFile) {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val len = tis.read(buffer)
                                            if (len == -1) break
                                            fos.write(buffer, 0, len)
                                        }
                                    }
                                }
                                entry = tis.nextEntry
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { archiveFile.delete() }
        }

        val inspected = SherpaOnnxAsrManager.inspectSherpaDirectory(targetRoot)
            ?: throw IllegalStateException(
                "Archive extracted, but no Sherpa-ONNX Whisper/Moonshine/SenseVoice ONNX files + tokens.txt were found."
            )

        val totalSize = computeDirSize(inspected.rootDir)
        _downloads.update { it + (slot to DownloadState(slot = slot)) }

        return ImportedModelFile(
            absolutePath = inspected.rootDir.absolutePath,
            displayName = displayName,
            sizeBytes = totalSize,
            isSherpaDirectory = true,
            detectedSherpaType = inspected.detectedType
        )
    }

    fun cancelDownload(slot: ModelSlot) {
        activeCalls.remove(slot)?.cancel()
        activeJobs.remove(slot)?.cancel()
        _downloads.update { it + (slot to DownloadState(slot = slot)) }
    }

    fun deleteFileIfManaged(filePath: String) {
        if (filePath.isBlank()) return
        val file = File(filePath)
        val canonical = runCatching { file.canonicalPath }.getOrNull() ?: return
        val modelsRoot = modelsDir.canonicalPath
        val sherpaRoot = sherpaDir.canonicalPath
        if (file.exists() && (canonical.startsWith(modelsRoot) || canonical.startsWith(sherpaRoot))) {
            runCatching {
                if (file.isDirectory) file.deleteRecursively() else file.delete()
            }
        }
    }

    private fun isArchiveFilename(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") || lower.endsWith(".zip")
    }

    private fun computeDirSize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun queryFileSize(uri: Uri): Long {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getLong(0) else -1L
                }
        }.getOrNull() ?: -1L
    }

    private fun sanitizeFilename(name: String): String {
        val cleaned = name.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
        return if (cleaned.length > 80) cleaned.takeLast(80) else cleaned
    }
}
