package app.reeldrop

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import app.reeldrop.domain.model.MediaKind
import app.reeldrop.domain.model.ThemePreference
import app.reeldrop.ui.components.AdaptiveAuroraBackground
import app.reeldrop.ui.components.ReelDropBrandLogo
import app.reeldrop.ui.screens.DownloadOptionsSheet
import app.reeldrop.ui.screens.DownloadsScreen
import app.reeldrop.ui.screens.HomeScreen
import app.reeldrop.ui.screens.LibraryScreen
import app.reeldrop.ui.screens.SettingsScreen
import app.reeldrop.ui.theme.LocalReelDropColors
import app.reeldrop.ui.theme.ReelDropTheme
import app.reeldrop.ui.viewmodel.AnalysisUiState
import app.reeldrop.ui.viewmodel.MainTab
import app.reeldrop.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (settings.themePreference) {
                ThemePreference.SYSTEM -> systemDark
                ThemePreference.DARK -> true
                ThemePreference.LIGHT -> false
            }

            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { _ -> }

            LaunchedEffect(Unit) {
                val needed = buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                            add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        }
                    }
                }
                if (needed.isNotEmpty()) {
                    permissionLauncher.launch(needed.toTypedArray())
                }
            }

            val folderPickerLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri: Uri? ->
                if (uri != null) {
                    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
                    val name = DocumentFile.fromTreeUri(this@MainActivity, uri)?.name
                    viewModel.setCustomFolder(uri, name)
                }
            }

            ReelDropTheme(preference = settings.themePreference) {
                val selectedTab by viewModel.selectedTab.collectAsState()
                val linkInput by viewModel.linkInput.collectAsState()
                val detectedLink by viewModel.detectedLink.collectAsState()
                val clipboardBanner by viewModel.clipboardBannerLink.collectAsState()
                val analysisState by viewModel.analysisState.collectAsState()
                val downloadTasks by viewModel.downloadTasks.collectAsState()
                val libraryItems by viewModel.libraryItems.collectAsState()
                val engineState by viewModel.engineState.collectAsState()
                val isUpdatingEngine by viewModel.isUpdatingEngine.collectAsState()

                var libraryMediaKind by remember { mutableStateOf(MediaKind.VIDEO) }
                val activeCount = remember(downloadTasks) { viewModel.activeDownloadCount(downloadTasks) }

                AdaptiveAuroraBackground {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Scaffold(
                            containerColor = Color.Transparent,
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = 760.dp),
                            topBar = {
                                TopBrandHeader(
                                    onCycleTheme = { viewModel.cycleThemeQuick() }
                                )
                            },
                            bottomBar = {
                                GlassBottomNavBar(
                                    selectedTab = selectedTab,
                                    activeDownloadCount = activeCount,
                                    onSelectTab = { viewModel.selectTab(it) }
                                )
                            }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                                    when (tab) {
                                        MainTab.HOME -> HomeScreen(
                                            linkInput = linkInput,
                                            detectedLink = detectedLink,
                                            clipboardBanner = clipboardBanner,
                                            isSheetOpen = analysisState !is AnalysisUiState.Hidden,
                                            engineState = engineState,
                                            activeTasks = downloadTasks,
                                            libraryItems = libraryItems,
                                            onLinkChanged = viewModel::onLinkInputChanged,
                                            onPasteAndAnalyze = viewModel::pasteAndAnalyze,
                                            onAnalyzeCurrent = viewModel::analyzeCurrentInput,
                                            onDismissClipboardBanner = viewModel::dismissClipboardBanner,
                                            onOpenDownloadsTab = { viewModel.selectTab(MainTab.DOWNLOADS) },
                                            onOpenLibraryTab = { kind ->
                                                libraryMediaKind = kind
                                                viewModel.selectTab(MainTab.LIBRARY)
                                            }
                                        )

                                        MainTab.DOWNLOADS -> DownloadsScreen(
                                            tasks = downloadTasks,
                                            onCancelTask = viewModel::cancelDownload,
                                            onRetryTask = viewModel::retryDownload,
                                            onRemoveTask = viewModel::removeDownloadTask,
                                            onClearFinished = viewModel::clearFinishedTasks,
                                            onOpenLibrary = { kind ->
                                                libraryMediaKind = kind
                                                viewModel.selectTab(MainTab.LIBRARY)
                                            }
                                        )

                                        MainTab.LIBRARY -> LibraryScreen(
                                            items = libraryItems,
                                            selectedKind = libraryMediaKind,
                                            onSelectKind = { libraryMediaKind = it },
                                            resolveUri = viewModel::resolvePlayableUri,
                                            onShareItem = viewModel::shareMediaItem,
                                            onOpenExternal = viewModel::openExternally,
                                            onDeleteItem = viewModel::deleteLibraryItem
                                        )

                                        MainTab.SETTINGS -> SettingsScreen(
                                            settings = settings,
                                            isUpdatingEngine = isUpdatingEngine,
                                            onSelectTheme = viewModel::setThemePreference,
                                            onSelectStorageType = viewModel::setStorageLocation,
                                            onPickCustomFolder = { folderPickerLauncher.launch(null) },
                                            onToggleAutoClipboard = viewModel::setAutoDetectClipboard,
                                            onToggleEmbedArtwork = viewModel::setEmbedAudioArtwork,
                                            onToggleInstantDownload = viewModel::setInstantDownload,
                                            onCheckEngineUpdates = viewModel::checkForEngineUpdates,
                                            onClearStagingCache = viewModel::clearStagingCache
                                        )
                                    }
                                }
                            }
                        }

                        DownloadOptionsSheet(
                            state = analysisState,
                            settings = settings,
                            onDismiss = viewModel::dismissAnalysisSheet,
                            onRetry = { err -> viewModel.analyzeDetectedLink(err.detected) },
                            onQuickDownload = viewModel::quickDownloadBest,
                            onPickCustomFolder = { folderPickerLauncher.launch(null) },
                            onStartVideoDownload = viewModel::startVideoDownload,
                            onStartAudioExtraction = viewModel::startAudioExtraction
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            checkClipboard()
        }
    }

    private fun checkClipboard() {
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            if (cm.hasPrimaryClip()) {
                val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
                viewModel.onClipboardDetected(clipText)
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                viewModel.selectTab(MainTab.HOME)
                viewModel.pasteAndAnalyze(sharedText)
            }
        }
    }
}

@Composable
private fun TopBrandHeader(
    onCycleTheme: () -> Unit
) {
    val c = LocalReelDropColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ReelDropBrandLogo(size = 42.dp)
            Column {
                Text(
                    text = "Meso Link",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Video & Audio Saver",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
            }
        }

        IconButton(
            onClick = onCycleTheme,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(c.glassSurface)
                .border(1.dp, c.glassBorder, CircleShape)
        ) {
            Icon(
                imageVector = Icons.Rounded.Contrast,
                contentDescription = "Switch Theme",
                tint = c.textPrimary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun GlassBottomNavBar(
    selectedTab: MainTab,
    activeDownloadCount: Int,
    onSelectTab: (MainTab) -> Unit
) {
    val c = LocalReelDropColors.current
    val items = listOf(
        Triple(MainTab.HOME, "Home", Icons.Rounded.Home),
        Triple(MainTab.DOWNLOADS, "Downloads", Icons.Rounded.Download),
        Triple(MainTab.LIBRARY, "Library", Icons.Rounded.VideoLibrary),
        Triple(MainTab.SETTINGS, "Settings", Icons.Rounded.Settings)
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(c.navBarSurface)
                .border(1.dp, c.glassBorder, RoundedCornerShape(24.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (tab, label, icon) ->
                val active = selectedTab == tab
                NavPillItem(
                    label = label,
                    icon = icon,
                    active = active,
                    badgeCount = if (tab == MainTab.DOWNLOADS) activeDownloadCount else 0,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTab(tab) }
                )
            }
        }
    }
}

@Composable
private fun NavPillItem(
    label: String,
    icon: ImageVector,
    active: Boolean,
    badgeCount: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = LocalReelDropColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (active) c.accentPrimary.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) c.accentPrimary else c.textMuted,
                modifier = Modifier.size(21.dp)
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(c.accentSecondary),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = badgeCount.coerceAtMost(9).toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Black,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) c.accentPrimary else c.textMuted,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}
