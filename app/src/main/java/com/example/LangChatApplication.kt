package com.example

import android.app.Application
import com.example.audio.SpeechCaptureController
import com.example.audio.TtsSpeaker
import com.example.data.AppSettings
import com.example.data.ChatHistoryRepository
import com.example.data.SettingsRepository
import com.example.engine.LiteRtEngineManager
import com.example.engine.ModelFileManager
import com.example.engine.SherpaOnnxAsrManager
import com.example.mesh.MeshClusterManager
import com.example.mesh.MeshLanClient
import com.example.pipeline.PipelineOrchestrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class LangChatApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var chatHistoryRepository: ChatHistoryRepository
        private set
    lateinit var engineManager: LiteRtEngineManager
        private set
    lateinit var sherpaAsrManager: SherpaOnnxAsrManager
        private set
    lateinit var modelFileManager: ModelFileManager
        private set
    lateinit var lanClient: MeshLanClient
        private set
    lateinit var clusterManager: MeshClusterManager
        private set
    lateinit var speechController: SpeechCaptureController
        private set
    lateinit var ttsSpeaker: TtsSpeaker
        private set
    lateinit var pipelineOrchestrator: PipelineOrchestrator
        private set
    lateinit var latestSettings: StateFlow<AppSettings>
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        chatHistoryRepository = ChatHistoryRepository(this)
        engineManager = LiteRtEngineManager(this)
        sherpaAsrManager = SherpaOnnxAsrManager()
        modelFileManager = ModelFileManager(this)
        lanClient = MeshLanClient()
        clusterManager = MeshClusterManager(this, lanClient)
        speechController = SpeechCaptureController(this)
        ttsSpeaker = TtsSpeaker(this)
        pipelineOrchestrator = PipelineOrchestrator(engineManager, sherpaAsrManager, lanClient)

        latestSettings = settingsRepository.settingsFlow.stateIn(
            scope = appScope,
            started = SharingStarted.Eagerly,
            initialValue = AppSettings()
        )
    }

    override fun onTerminate() {
        clusterManager.stopDiscovery()
        clusterManager.unregisterWorkerService()
        ttsSpeaker.shutdown()
        super.onTerminate()
    }
}
