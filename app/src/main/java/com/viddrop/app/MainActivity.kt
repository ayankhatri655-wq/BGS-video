package com.viddrop.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.viddrop.app.model.DownloadStatus
import com.viddrop.app.ui.MainViewModel
import com.viddrop.app.ui.screens.BuiltInPlayerSheet
import com.viddrop.app.ui.screens.DownloadsScreen
import com.viddrop.app.ui.screens.HomeScreen
import com.viddrop.app.ui.screens.MiniPlayerBar
import com.viddrop.app.ui.screens.playTaskWithController
import com.viddrop.app.ui.screens.rememberPlaybackController
import com.viddrop.app.ui.theme.ThemeMode
import com.viddrop.app.ui.theme.VidDropTheme
import com.bgs.updater.AppUpdateManager
import com.bgs.updater.UpdateConfig
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission result handled gracefully by OS notifications */ }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        handleIncomingIntent(intent)
        AppUpdateManager.checkOnFreshLaunch(
            this,
            this,
            UpdateConfig("ayankhatri655-wq", "BGS-video", "BGS Video")
        )

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val playbackController = rememberPlaybackController()

            VidDropTheme(themeMode = uiState.themeMode) {
                val snackbarHostState = remember { SnackbarHostState() }
                var selectedTab by remember { mutableIntStateOf(0) }

                val activeCount = uiState.tasks.count {
                    it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING
                }

                LaunchedEffect(Unit) {
                    viewModel.messages.collectLatest { msg ->
                        snackbarHostState.showSnackbar(msg)
                    }
                }

                LaunchedEffect(uiState.nowPlayingTask?.id, playbackController) {
                    val task = uiState.nowPlayingTask
                    val controller = playbackController
                    if (task != null && controller != null) {
                        playTaskWithController(controller, task)
                    }
                }

                if (uiState.isPlayerOpen && uiState.nowPlayingTask != null) {
                    BuiltInPlayerSheet(
                        task = uiState.nowPlayingTask!!,
                        controller = playbackController,
                        onMinimize = viewModel::minimizePlayer,
                        onStopAndClose = viewModel::stopAndClosePlayer
                    )
                } else {
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            TopAppBar(
                                title = { BgsBrandHeader() },
                                actions = {
                                    IconButton(onClick = viewModel::cycleThemeMode) {
                                        val themeIcon = when (uiState.themeMode) {
                                            ThemeMode.LIGHT -> Icons.Default.LightMode
                                            ThemeMode.DARK -> Icons.Default.DarkMode
                                            ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                                        }
                                        Icon(
                                            imageVector = themeIcon,
                                            contentDescription = "Switch theme (${uiState.themeMode.label})"
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.updateYtDlpEngine() },
                                        enabled = !uiState.isUpdatingEngine
                                    ) {
                                        if (uiState.isUpdatingEngine) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.SystemUpdateAlt,
                                                contentDescription = "Update yt-dlp engine"
                                            )
                                        }
                                    }
                                }
                            )
                        },
                        bottomBar = {
                            Column {
                                uiState.nowPlayingTask?.let { playing ->
                                    MiniPlayerBar(
                                        task = playing,
                                        controller = playbackController,
                                        onExpand = viewModel::openPlayerSheet,
                                        onStop = viewModel::stopAndClosePlayer
                                    )
                                }
                                NavigationBar {
                                    NavigationBarItem(
                                        selected = selectedTab == 0,
                                        onClick = { selectedTab = 0 },
                                        icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                                        label = { Text("Home") }
                                    )
                                    NavigationBarItem(
                                        selected = selectedTab == 1,
                                        onClick = { selectedTab = 1 },
                                        icon = {
                                            BadgedBox(
                                                badge = {
                                                    if (activeCount > 0) {
                                                        Badge { Text(activeCount.toString()) }
                                                    }
                                                }
                                            ) {
                                                Icon(Icons.Default.Download, contentDescription = "Downloads")
                                            }
                                        },
                                        label = { Text("Downloads") }
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        when (selectedTab) {
                            0 -> HomeScreen(
                                uiState = uiState,
                                onUrlChange = viewModel::onUrlChange,
                                onClearUrl = viewModel::clearUrl,
                                onFetchInfo = viewModel::fetchVideoInfo,
                                onSelectMediaType = viewModel::selectMediaType,
                                onSelectVideoQuality = viewModel::selectVideoQuality,
                                onSelectAudioBitrate = viewModel::selectAudioBitrate,
                                onStartDownload = {
                                    viewModel.startDownload()
                                    selectedTab = 1
                                },
                                modifier = Modifier.padding(innerPadding)
                            )

                            1 -> DownloadsScreen(
                                tasks = uiState.tasks,
                                onCancelTask = viewModel::cancelTask,
                                onOpenTask = viewModel::playInBuiltInPlayer,
                                onRemoveTask = viewModel::removeTask,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText ->
                viewModel.setSharedUrl(sharedText)
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
private fun BgsBrandHeader() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFFFF5252), Color(0xFFB71C1C))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        Column {
            Text(
                text = "BGS Video",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "HD Video & MP3 Downloader",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
