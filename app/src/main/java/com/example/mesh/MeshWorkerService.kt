package com.example.mesh

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.LangChatApplication
import com.example.MainActivity
import com.example.R
import com.example.data.ModelSlot
import com.example.data.NodeRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class WorkerRuntimeState(
    val isRunning: Boolean = false,
    val role: NodeRole = NodeRole.COORDINATOR,
    val localIp: String = "",
    val port: Int = 8766,
    val requestsServed: Int = 0,
    val statusMessage: String = "Worker offline",
    val error: String? = null
)

class MeshWorkerService : Service() {

    companion object {
        private const val CHANNEL_ID = "langchat_worker_channel"
        private const val NOTIFICATION_ID = 4103

        private val _runtimeState = MutableStateFlow(WorkerRuntimeState())
        val runtimeState: StateFlow<WorkerRuntimeState> = _runtimeState.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, MeshWorkerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MeshWorkerService::class.java))
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var httpServer: MeshHttpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as LangChatApplication
        createNotificationChannel()

        val initialNotification = buildNotification("Starting LangChat worker node...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, initialNotification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        acquireLocks()

        serviceScope.launch {
            val settings = app.settingsRepository.settingsFlow.first()
            val role = settings.nodeRole
            val port = settings.workerPort
            val localIp = app.clusterManager.getLocalWifiIpAddress()

            val server = MeshHttpServer(
                engineManager = app.engineManager,
                sherpaAsrManager = app.sherpaAsrManager,
                currentSettingsProvider = { app.latestSettings.value }
            )
            httpServer = server

            runCatching {
                server.start(port)
            }.onFailure { err ->
                _runtimeState.value = WorkerRuntimeState(
                    isRunning = false,
                    role = role,
                    localIp = localIp,
                    port = port,
                    statusMessage = "Failed to bind port $port",
                    error = err.message
                )
                stopSelf()
                return@launch
            }

            // Preload assigned model for this worker role if available
            val slot = when (role) {
                NodeRole.WORKER_TRANSCRIBE -> ModelSlot.TRANSCRIBE
                NodeRole.WORKER_TRANSLATE -> ModelSlot.TRANSLATE
                NodeRole.WORKER_REPLY -> ModelSlot.REPLY
                NodeRole.COORDINATOR -> null
            }
            val modelName = slot?.let { settings.effectiveModelDisplayName(it) }.orEmpty()

            app.clusterManager.registerWorkerService(
                port = port,
                role = role,
                modelName = modelName
            )

            updateNotification("${role.label} • $localIp:$port")

            if (slot != null) {
                val useSherpa = slot == ModelSlot.TRANSCRIBE &&
                    settings.isSherpaAssigned &&
                    (settings.asrMode == com.example.data.AsrMode.SHERPA_ONNX || !settings.transcribeModel.isAssigned)

                if (useSherpa) {
                    _runtimeState.value = WorkerRuntimeState(
                        isRunning = true,
                        role = role,
                        localIp = localIp,
                        port = port,
                        statusMessage = "Warming up Sherpa-ONNX ASR model..."
                    )
                    app.sherpaAsrManager.loadModel(
                        modelDir = settings.sherpaModelDir,
                        preferredType = settings.sherpaModelType
                    )
                } else {
                    val modelPath = settings.effectiveModelPath(slot)
                    if (modelPath.isNotBlank()) {
                        _runtimeState.value = WorkerRuntimeState(
                            isRunning = true,
                            role = role,
                            localIp = localIp,
                            port = port,
                            statusMessage = "Warming up ${slot.stageCode} LiteRT model..."
                        )
                        app.engineManager.loadModel(
                            slot = slot,
                            modelPath = modelPath,
                            preferredBackend = settings.hardwareBackend,
                            enableAudio = (slot == ModelSlot.TRANSCRIBE)
                        )
                    }
                }
            }

            // Forward live server stats into runtimeState
            server.stats.collect { stats ->
                _runtimeState.value = WorkerRuntimeState(
                    isRunning = stats.isRunning,
                    role = app.latestSettings.value.nodeRole,
                    localIp = app.clusterManager.getLocalWifiIpAddress(),
                    port = stats.port,
                    requestsServed = stats.requestsServed,
                    statusMessage = stats.lastActivity,
                    error = null
                )
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        val app = application as LangChatApplication
        app.clusterManager.unregisterWorkerService()
        httpServer?.stop()
        httpServer = null
        releaseLocks()
        serviceScope.cancel()
        _runtimeState.value = WorkerRuntimeState(isRunning = false, statusMessage = "Worker offline")
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LangChat::WorkerWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L) // 4 hour safety cap
            }
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm?.createWifiLock(lockMode, "LangChat::WorkerWifiLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.worker_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.worker_notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }
}
