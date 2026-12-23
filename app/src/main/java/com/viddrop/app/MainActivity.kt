package com.viddrop.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.viddrop.app.model.DownloadStatus
import com.viddrop.app.ui.MainViewModel
import com.viddrop.app.ui.screens.DownloadsScreen
import com.viddrop.app.ui.screens.HomeScreen
import com.viddrop.app.ui.theme.VidDropTheme
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        setContent {
            VidDropTheme {
                val uiState by viewModel.uiState.collectAsState()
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

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = "BGS Video",
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            actions = {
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
                            onOpenTask = viewModel::openTask,
                            onRemoveTask = viewModel::removeTask,
                            modifier = Modifier.padding(innerPadding)
                        )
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
}
