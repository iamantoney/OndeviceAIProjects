package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.AsrMode
import com.example.ui.MainViewModel
import com.example.ui.screens.InterpretScreen
import com.example.ui.screens.MeshScreen
import com.example.ui.screens.ModelsScreen
import com.example.ui.screens.PromptsScreen
import com.example.ui.theme.LangChatTheme

private enum class AppDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    INTERPRET("interpret", R.string.nav_interpret, Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq),
    MESH("mesh", R.string.nav_mesh, Icons.Filled.Hub, Icons.Outlined.Hub),
    MODELS("models", R.string.nav_models, Icons.Filled.Memory, Icons.Outlined.Memory),
    PROMPTS("prompts", R.string.nav_prompts, Icons.Filled.Tune, Icons.Outlined.Tune)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LangChatAppRoot()
        }
    }
}

@Composable
fun LangChatAppRoot(viewModel: MainViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val isDarkTheme = state.settings.darkThemeOverride ?: systemDark
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.bannerMessage) {
        val msg = state.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: AppDestination.INTERPRET.route

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LangChatTheme(darkTheme = isDarkTheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp
                        ) {
                            AppDestination.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(dest.labelRes).uppercase(),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        indicatorColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_${dest.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            AppDestination.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(dest.labelRes).uppercase(),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    modifier = Modifier.testTag("rail_${dest.route}")
                                )
                            }
                        }
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = AppDestination.INTERPRET.route,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 780.dp)
                        ) {
                            composable(AppDestination.INTERPRET.route) {
                                InterpretScreen(
                                    state = state,
                                    isDarkTheme = isDarkTheme,
                                    onToggleTheme = { viewModel.toggleTheme(isDarkTheme) },
                                    onToggleListen = { viewModel.onToggleListen() },
                                    onCancelPipeline = { viewModel.cancelPipeline() },
                                    onClearSession = { viewModel.clearSession() },
                                    onSelectLanguage = { viewModel.setSelectedLanguage(it) },
                                    onToggleAsrMode = {
                                        viewModel.setAsrMode(state.settings.asrMode.next())
                                    },
                                    onToggleSpeakReply = { idx, text, langTag ->
                                        viewModel.toggleSpeakReply(idx, text, langTag)
                                    },
                                    onUpdateCustomReplyInput = { viewModel.updateCustomReplyInput(it) },
                                    onSelectCustomReplyTargetLanguage = {
                                        viewModel.setCustomReplyTargetLanguage(it)
                                    },
                                    onToggleEnglishDictation = { viewModel.onToggleEnglishDictation() },
                                    onSubmitCustomReply = { viewModel.generateCustomEnglishReply() },
                                    onCancelCustomReply = { viewModel.cancelCustomReply() },
                                    onClearCustomReply = { viewModel.clearCustomReply() },
                                    onSaveSpeakerTurnToHistory = { viewModel.saveCurrentSpeakerTurnToHistory() },
                                    onSaveCustomReplyToHistory = { viewModel.saveCustomReplyToHistory() },
                                    onSaveSuggestedReplyToHistory = { reply, langName, langTag ->
                                        viewModel.saveSuggestedReplyToHistory(reply, langName, langTag)
                                    },
                                    onToggleSaveChatHistory = { viewModel.setSaveChatHistory(it) },
                                    onToggleIncludeHistoryInStage3 = { viewModel.setIncludeHistoryInStage3(it) },
                                    onSelectContextWindowN = { viewModel.setContextHistoryCount(it) },
                                    onSelectContextTargetDevice = { viewModel.selectContextTargetDevice(it) },
                                    onSendLastNToDevice = { viewModel.sendLastNChatForRecommendation() },
                                    onCancelContextRecommendation = { viewModel.cancelContextRecommendation() },
                                    onClearContextRecommendation = { viewModel.clearContextRecommendation() },
                                    onDeleteChatMessage = { viewModel.deleteChatMessage(it) },
                                    onClearAllHistory = { viewModel.clearChatHistory() },
                                    onNavigateToMesh = { navigateTo(AppDestination.MESH.route) },
                                    onNavigateToModels = { navigateTo(AppDestination.MODELS.route) },
                                    onNavigateToPrompts = { navigateTo(AppDestination.PROMPTS.route) }
                                )
                            }
                            composable(AppDestination.MESH.route) {
                                MeshScreen(
                                    state = state,
                                    onSelectRole = { viewModel.setNodeRole(it) },
                                    onSelectStageTarget = { slot, target ->
                                        viewModel.setStageTarget(slot, target)
                                    },
                                    onLoadLocalModel = { viewModel.loadModelSlot(it) },
                                    onNavigateToModels = { navigateTo(AppDestination.MODELS.route) },
                                    onUpdatePort = { viewModel.setWorkerPort(it) },
                                    onStartWorker = { viewModel.startWorkerNode() },
                                    onStopWorker = { viewModel.stopWorkerNode() },
                                    onToggleDiscovery = { viewModel.toggleLanDiscovery() },
                                    onPingPeers = { viewModel.pingAllPeers() },
                                    onAddManualPeer = { name, role, host, port ->
                                        viewModel.addManualPeer(name, role, host, port)
                                    },
                                    onRemoveManualPeer = { viewModel.removeManualPeer(it) }
                                )
                            }
                            composable(AppDestination.MODELS.route) {
                                ModelsScreen(
                                    state = state,
                                    onSelectBackend = { viewModel.setHardwareBackend(it) },
                                    onSelectAsrMode = { viewModel.setAsrMode(it) },
                                    onToggleSharedModel = { viewModel.setUseSharedLocalModel(it) },
                                    onToggleDisableThinking = { viewModel.setDisableThinkingMode(it) },
                                    onToggleLanStreaming = { viewModel.setEnableLanStreaming(it) },
                                    onSetTranslateMaxTokens = { viewModel.setTranslateMaxTokens(it) },
                                    onSetRepliesMaxTokens = { viewModel.setRepliesMaxTokens(it) },
                                    onImportFile = { slot, uri -> viewModel.importModelFile(slot, uri) },
                                    onDownloadUrl = { slot, url, token ->
                                        viewModel.downloadModelFromUrl(slot, url, token)
                                    },
                                    onDownloadCatalogModel = { model, token ->
                                        viewModel.downloadCatalogModel(model, token)
                                    },
                                    onCancelDownload = { viewModel.cancelDownload(it) },
                                    onLoadSlot = { viewModel.loadModelSlot(it) },
                                    onUnloadSlot = { viewModel.unloadModelSlot(it) },
                                    onRemoveSlot = { viewModel.removeModelSlot(it) }
                                )
                            }
                            composable(AppDestination.PROMPTS.route) {
                                PromptsScreen(
                                    state = state,
                                    onSelectOutputMode = { mode, applyDefaults ->
                                        viewModel.setOutputFormatMode(mode, applyDefaults)
                                    },
                                    onUpdateTranscribePrompt = { viewModel.updateTranscribePrompt(it) },
                                    onUpdateTranslatePrompt = { viewModel.updateTranslatePrompt(it) },
                                    onUpdateRepliesPrompt = { viewModel.updateRepliesPrompt(it) },
                                    onUpdateCustomReplyPrompt = { viewModel.updateCustomReplyPrompt(it) },
                                    onUpdateContextRecommendPrompt = { viewModel.updateContextRecommendPrompt(it) },
                                    onResetPrompt = { viewModel.resetPromptForSlot(it) },
                                    onResetCustomReplyPrompt = { viewModel.resetCustomReplyPrompt() },
                                    onResetContextRecommendPrompt = { viewModel.resetContextRecommendPrompt() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
