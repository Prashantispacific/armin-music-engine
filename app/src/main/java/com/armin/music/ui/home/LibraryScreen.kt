package com.armin.music.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.armin.music.data.backup.TasteBackupManager
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.QueueMode
import com.armin.music.playback.PlaybackState
import com.armin.music.ui.debug.SettingsDebugScreen
import com.armin.music.ui.player.NowPlayingSheetContent
import com.armin.music.ui.player.TrackReasonDialog
import com.armin.music.ui.player.formatPlaybackDuration
import com.armin.music.ui.theme.ArminBrandMark
import com.armin.music.ui.theme.MusicPalette
import com.armin.music.ui.theme.TrackArtwork
import com.armin.music.ui.theme.rememberTrackArtwork
import kotlin.math.abs

private enum class ArminTab(val label: String) {
    HOME("Home"),
    SEARCH("Search"),
    LIBRARY("Library"),
    SETTINGS("Settings"),
}

private enum class HomeFilter(val label: String) {
    ALL("All"),
    FAVORITES("Liked"),
    REDISCOVERED("Rediscovered"),
    RECENT("Recent"),
}

private enum class HomeCollection {
    LIKED_SONGS,
    ARMIN_RADIO,
    MOOD_MIX,
}

private enum class LibraryFilter(val label: String) {
    ALL("All Songs"),
    LIKED("Liked"),
    RECENT("Played"),
    BLISS("Bliss v2"),
}

private enum class LibrarySort(val label: String) {
    TITLE("A–Z"),
    RECENT("Recents"),
    PLAY_COUNT("Most Played"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val audioPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var selectedTab by rememberSaveable { mutableStateOf(ArminTab.HOME) }
    var showNowPlayingSheet by remember { mutableStateOf(false) }
    var showMiniPlayerAlgoInfo by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val granted = results[audioPermission] == true
        hasAudioPermission = granted
        if (granted) {
            viewModel.scanLibrary()
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(uri)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importBackup(uri)
        }
    }

    fun requestPermissions() {
        val permissions = buildList {
            add(audioPermission)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(permissions)
    }

    LaunchedEffect(hasAudioPermission) {
        if (hasAudioPermission) {
            viewModel.scanLibrary()
        }
    }

    LaunchedEffect(uiState.allTracks.size, uiState.playback.currentTrackId) {
        if (uiState.allTracks.isNotEmpty()) {
            viewModel.refreshMixPreviews()
        }
    }

    val currentTrack = remember(uiState.allTracks, uiState.playback.currentTrackId) {
        uiState.allTracks.firstOrNull { it.id == uiState.playback.currentTrackId }
    }

    BackHandler(enabled = selectedTab == ArminTab.SEARCH && uiState.searchQuery.isNotEmpty()) {
        viewModel.onSearchQueryChanged("")
    }
    BackHandler(
        enabled = selectedTab != ArminTab.HOME &&
            !(selectedTab == ArminTab.SEARCH && uiState.searchQuery.isNotEmpty()),
    ) {
        selectedTab = ArminTab.HOME
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MusicPalette.Canvas)
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (uiState.isScanning) {
                LinearProgressIndicator(
                    color = MusicPalette.Accent,
                    trackColor = MusicPalette.Surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            } else if (uiState.youtubeImport.isDownloading) {
                LinearProgressIndicator(
                    progress = { uiState.youtubeImport.currentFraction.coerceIn(0f, 1f) },
                    color = MusicPalette.AccentGold,
                    trackColor = MusicPalette.Surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            }

            if (!hasAudioPermission && selectedTab != ArminTab.SETTINGS) {
                PermissionPrompt(
                    onGrantClick = ::requestPermissions,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                when (selectedTab) {
                    ArminTab.HOME -> HomeContent(
                        uiState = uiState,
                        onRefreshMixes = viewModel::refreshMixPreviews,
                        onStartRadio = { viewModel.startRadio(it) },
                        onStartMoodMix = { viewModel.startMoodMix() },
                        onPlayLiked = { viewModel.playLikedSongs() },
                        onPlayFromList = viewModel::playFromList,
                        onToggleLike = viewModel::toggleLike,
                        onOpenImport = { viewModel.openImportDialog() },
                        onRescan = viewModel::scanLibrary,
                    )

                    ArminTab.SEARCH -> SearchContent(
                        uiState = uiState,
                        onSearchQueryChanged = viewModel::onSearchQueryChanged,
                        onPlayTrack = viewModel::playTrack,
                        onToggleLike = viewModel::toggleLike,
                        onStartTrackRadio = viewModel::startRadio,
                        onStartRadio = { viewModel.startRadio() },
                        onStartMoodMix = { viewModel.startMoodMix() },
                        onOpenLibrary = { selectedTab = ArminTab.LIBRARY },
                    )

                    ArminTab.LIBRARY -> LibraryBrowseContent(
                        uiState = uiState,
                        onPlayFromList = viewModel::playFromList,
                        onToggleLike = viewModel::toggleLike,
                        onStartTrackRadio = viewModel::startRadio,
                        onOpenSearch = { selectedTab = ArminTab.SEARCH },
                        onOpenImport = { viewModel.openImportDialog() },
                        onRescan = viewModel::scanLibrary,
                    )

                    ArminTab.SETTINGS -> SettingsDebugScreen(
                        metrics = uiState.debugMetrics,
                        statusMessage = uiState.backupStatus,
                        updateState = uiState.appUpdate,
                        onExportBackup = {
                            exportBackupLauncher.launch(TasteBackupManager.DEFAULT_FILENAME)
                        },
                        onImportBackup = {
                            importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                        },
                        onRunAudioAnalysis = viewModel::triggerAudioAnalysis,
                        onCheckForUpdates = { viewModel.checkForUpdates(manual = true) },
                        onOpenUpdateDialog = viewModel::openUpdateDialog,
                        onOpenDownloadPage = viewModel::openUpdateDownloadPage,
                    )
                }
            }
        }

        // Translucent bottom bar overlay with Floating MiniPlayer + 4-tab Nav Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.30f to MusicPalette.Canvas.copy(alpha = 0.92f),
                            0.55f to Color(0xFF0A0B0E).copy(alpha = 0.98f),
                            1.0f to Color(0xFF090A0D),
                        ),
                    ),
                )
                .navigationBarsPadding(),
        ) {
            if (uiState.playback.currentTrackId != null) {
                FloatingMiniPlayer(
                    playback = uiState.playback,
                    trackUri = currentTrack?.uri,
                    isCurrentLiked = currentTrack?.isLiked == true,
                    onShowAlgoInfo = { showMiniPlayerAlgoInfo = true },
                    onToggleLike = viewModel::toggleCurrentLike,
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onSkipNext = viewModel::skipNext,
                    onClick = { showNowPlayingSheet = true },
                )
            }
            ArminBottomNavBar(
                selectedTab = selectedTab,
                onSelect = { selectedTab = it },
            )
        }
    }

    if (showNowPlayingSheet && uiState.playback.currentTrackId != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNowPlayingSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(0.dp),
            containerColor = MusicPalette.Canvas,
            contentColor = MusicPalette.TextPrimary,
            dragHandle = null,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            NowPlayingSheetContent(
                playback = uiState.playback,
                currentTrack = currentTrack,
                currentTrackUri = currentTrack?.uri,
                isCurrentLiked = currentTrack?.isLiked == true,
                onDismiss = { showNowPlayingSheet = false },
                onToggleLike = viewModel::toggleCurrentLike,
                onToggleRepeatOne = viewModel::toggleRepeatOne,
                onStartRadioFromCurrent = { viewModel.startRadio(currentTrack) },
                onTogglePlayPause = viewModel::togglePlayPause,
                onSkipPrevious = viewModel::skipPrevious,
                onSkipNext = viewModel::skipNext,
                onSeekTo = viewModel::seekTo,
                onPlayQueueItem = viewModel::playQueueItem,
            )
        }
    }

    if (showMiniPlayerAlgoInfo && uiState.playback.currentTrackId != null) {
        TrackReasonDialog(
            trackTitle = uiState.playback.title.ifBlank { "Current Track" },
            artist = uiState.playback.artist,
            queueMode = uiState.playback.queueMode,
            track = currentTrack,
            reason = uiState.playback.playReason,
            onDismiss = { showMiniPlayerAlgoInfo = false },
        )
    }

    if (uiState.youtubeImport.isDialogOpen) {
        YouTubeImportDialog(
            state = uiState.youtubeImport,
            onUrlChange = viewModel::onImportUrlChanged,
            onDownload = { viewModel.startYouTubeImport() },
            onCancel = { viewModel.cancelYouTubeImport(closeDialog = false) },
            onCutAndClose = {
                if (uiState.youtubeImport.isDownloading) {
                    viewModel.cancelYouTubeImport(closeDialog = true)
                } else {
                    viewModel.dismissImportDialog()
                }
            },
            onDismiss = viewModel::dismissImportDialog,
        )
    }

    if (uiState.appUpdate.isDialogOpen && uiState.appUpdate.availableRelease != null) {
        AppUpdateDialog(
            state = uiState.appUpdate,
            onInstallInApp = viewModel::downloadAndInstallUpdate,
            onCancelDownload = viewModel::cancelUpdateDownload,
            onOpenDownloadPage = viewModel::openUpdateDownloadPage,
            onDismiss = viewModel::dismissUpdateDialog,
        )
    }
}

@Composable
private fun ArminBottomNavBar(
    selectedTab: ArminTab,
    onSelect: (ArminTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArminTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val icon = when (tab) {
                ArminTab.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
                ArminTab.SEARCH -> Icons.Rounded.Search
                ArminTab.LIBRARY -> if (selected) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic
                ArminTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = tab.label,
                    tint = if (selected) MusicPalette.Accent else MusicPalette.TextSecondary,
                    modifier = Modifier.size(23.dp),
                )
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MusicPalette.TextPrimary else MusicPalette.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HomeContent(
    uiState: LibraryUiState,
    onRefreshMixes: () -> Unit,
    onStartRadio: (TrackEntity?) -> Unit,
    onStartMoodMix: () -> Unit,
    onPlayLiked: () -> Unit,
    onPlayFromList: (List<TrackEntity>, TrackEntity) -> Unit,
    onToggleLike: (TrackEntity) -> Unit,
    onOpenImport: () -> Unit,
    onRescan: () -> Unit,
) {
    if (uiState.allTracks.isEmpty() && !uiState.isScanning) {
        EmptyLibraryView(
            hasSearchQuery = false,
            onRescan = onRescan,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    var activeFilter by rememberSaveable { mutableStateOf(HomeFilter.ALL) }
    var openedCollection by rememberSaveable { mutableStateOf<HomeCollection?>(null) }

    BackHandler(enabled = openedCollection != null) {
        openedCollection = null
    }
    BackHandler(enabled = openedCollection == null && activeFilter != HomeFilter.ALL) {
        activeFilter = HomeFilter.ALL
    }

    val recentPlayed = remember(uiState.allTracks) {
        uiState.allTracks
            .filter { it.lastPlayedAt > 0L }
            .sortedByDescending { it.lastPlayedAt }
            .take(15)
    }
    val quickPicks = remember(uiState.allTracks, recentPlayed, uiState.likedTracks) {
        (recentPlayed + uiState.likedTracks + uiState.allTracks)
            .distinctBy { it.id }
            .take(3)
    }
    val pickedTrack = remember(uiState.rediscoveredTracks, uiState.likedTracks, uiState.allTracks) {
        uiState.rediscoveredTracks.firstOrNull()
            ?: uiState.likedTracks.firstOrNull()
            ?: uiState.allTracks.firstOrNull()
    }

    // Collection detail view opened when tapping a Home quick-access card
    val activeCollection = openedCollection
    if (activeCollection != null) {
        val collectionTitle = when (activeCollection) {
            HomeCollection.LIKED_SONGS -> "Liked Songs"
            HomeCollection.ARMIN_RADIO -> "Armin Radio"
            HomeCollection.MOOD_MIX -> "${uiState.currentTimeBucket.displayName} Mix"
        }
        val collectionSubtitle = when (activeCollection) {
            HomeCollection.LIKED_SONGS -> "${uiState.likedTracks.size} saved tracks"
            HomeCollection.ARMIN_RADIO -> "Adaptive queue based on your current vibe"
            HomeCollection.MOOD_MIX -> "Tuned for ${uiState.currentTimeBucket.displayName.lowercase()} listening"
        }
        val collectionTracks = when (activeCollection) {
            HomeCollection.LIKED_SONGS -> uiState.likedTracks
            HomeCollection.ARMIN_RADIO -> uiState.radioPreviewTracks.ifEmpty { uiState.allTracks.take(12) }
            HomeCollection.MOOD_MIX -> uiState.moodMixPreviewTracks.ifEmpty { uiState.allTracks.take(12) }
        }
        val playLabel = when (activeCollection) {
            HomeCollection.LIKED_SONGS -> "Play Liked"
            HomeCollection.ARMIN_RADIO -> "Start Radio"
            HomeCollection.MOOD_MIX -> "Play Mix"
        }

        HomeCollectionDetail(
            title = collectionTitle,
            subtitle = collectionSubtitle,
            tracks = collectionTracks,
            currentTrackId = uiState.playback.currentTrackId,
            playButtonLabel = playLabel,
            onBack = { openedCollection = null },
            onPlayCollection = {
                when (activeCollection) {
                    HomeCollection.LIKED_SONGS -> onPlayLiked()
                    HomeCollection.ARMIN_RADIO -> onStartRadio(collectionTracks.firstOrNull())
                    HomeCollection.MOOD_MIX -> onStartMoodMix()
                }
            },
            onPlayTrack = { track ->
                if (activeCollection == HomeCollection.ARMIN_RADIO) {
                    onStartRadio(track)
                } else {
                    onPlayFromList(collectionTracks, track)
                }
            },
            onStartTrackRadio = { onStartRadio(it) },
            onToggleLike = onToggleLike,
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // Claude-style personalized witty header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ArminBrandMark()
                    Text(
                        text = uiState.greeting,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenImport,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Pull audio from YouTube URL",
                            tint = MusicPalette.TextPrimary,
                        )
                    }
                    IconButton(
                        onClick = onRescan,
                        enabled = !uiState.isScanning,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Rescan library",
                            tint = MusicPalette.TextSecondary,
                        )
                    }
                }
            }
        }

        // Filter chips row — switching chips immediately updates the view to show that list
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(HomeFilter.entries) { filter ->
                    FilterChipPill(
                        label = filter.label,
                        selected = activeFilter == filter,
                        onClick = { activeFilter = filter },
                    )
                }
            }
        }

        if (activeFilter != HomeFilter.ALL) {
            val filteredTracks = when (activeFilter) {
                HomeFilter.FAVORITES -> uiState.likedTracks
                HomeFilter.REDISCOVERED -> uiState.rediscoveredTracks
                HomeFilter.RECENT -> recentPlayed
                HomeFilter.ALL -> emptyList()
            }
            val sectionHeading = when (activeFilter) {
                HomeFilter.FAVORITES -> "Liked Songs"
                HomeFilter.REDISCOVERED -> "Rediscovered (14+ days)"
                HomeFilter.RECENT -> "Recently Played"
                HomeFilter.ALL -> ""
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = sectionHeading,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MusicPalette.TextPrimary,
                        )
                        Text(
                            text = "${filteredTracks.size} tracks",
                            style = MaterialTheme.typography.bodySmall,
                            color = MusicPalette.TextSecondary,
                        )
                    }
                    if (filteredTracks.isNotEmpty()) {
                        Button(
                            onClick = { onPlayFromList(filteredTracks, filteredTracks.first()) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MusicPalette.Accent,
                                contentColor = MusicPalette.AccentText,
                            ),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Play all", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (filteredTracks.isEmpty()) {
                item {
                    Text(
                        text = "No tracks in this view yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MusicPalette.TextSecondary,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            } else {
                items(
                    items = filteredTracks,
                    key = { "chip_${activeFilter.name}_${it.id}" },
                ) { track ->
                    TrackListRow(
                        track = track,
                        isCurrent = uiState.playback.currentTrackId == track.id,
                        showFolderBadge = false,
                        onClick = { onPlayFromList(filteredTracks, track) },
                        onLongClick = { onStartRadio(track) },
                        onToggleLike = { onToggleLike(track) },
                    )
                }
            }
        } else {
            // 2-Column Quick-Access Grid (tapping collection cards opens their list!)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QuickShortcutTile(
                            title = "Liked Songs",
                            subtitle = "${uiState.likedTracks.size} tracks",
                            onClick = { openedCollection = HomeCollection.LIKED_SONGS },
                            leading = {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    MusicPalette.LikedGradientStart,
                                                    MusicPalette.LikedGradientEnd,
                                                ),
                                            ),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Favorite,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        QuickShortcutTile(
                            title = "Armin Radio",
                            subtitle = "View mix",
                            onClick = {
                                onRefreshMixes()
                                openedCollection = HomeCollection.ARMIN_RADIO
                            },
                            leading = {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(Color(0xFF9F3134), MusicPalette.Accent),
                                            ),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Radio,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QuickShortcutTile(
                            title = "${uiState.currentTimeBucket.displayName} Mix",
                            subtitle = "View mix",
                            onClick = {
                                onRefreshMixes()
                                openedCollection = HomeCollection.MOOD_MIX
                            },
                            leading = {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(Color(0xFF3E4A7A), Color(0xFF6B538C)),
                                            ),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        val firstQuick = quickPicks.getOrNull(0)
                        if (firstQuick != null) {
                            QuickTrackTile(
                                track = firstQuick,
                                onClick = { onPlayFromList(uiState.allTracks, firstQuick) },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }

                    if (quickPicks.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val secondQuick = quickPicks[1]
                            QuickTrackTile(
                                track = secondQuick,
                                onClick = { onPlayFromList(uiState.allTracks, secondQuick) },
                                modifier = Modifier.weight(1f),
                            )
                            val thirdQuick = quickPicks.getOrNull(2)
                            if (thirdQuick != null) {
                                QuickTrackTile(
                                    track = thirdQuick,
                                    onClick = { onPlayFromList(uiState.allTracks, thirdQuick) },
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // Featured Seed Spotlight Card
            if (pickedTrack != null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Soundtrack Spotlight",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MusicPalette.TextPrimary,
                        )
                        SpotlightMixCard(
                            track = pickedTrack,
                            onPlay = { onStartRadio(pickedTrack) },
                            onToggleLike = { onToggleLike(pickedTrack) },
                        )
                    }
                }
            }

            // "Rediscovered" Horizontal Carousel
            if (uiState.rediscoveredTracks.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Rediscovered",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MusicPalette.TextPrimary,
                            )
                            Text(
                                text = "See all",
                                style = MaterialTheme.typography.labelMedium,
                                color = MusicPalette.Accent,
                                modifier = Modifier.clickable {
                                    activeFilter = HomeFilter.REDISCOVERED
                                },
                            )
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(uiState.rediscoveredTracks, key = { it.id }) { track ->
                                RediscoveredAlbumCard(
                                    track = track,
                                    onPlay = { onPlayFromList(uiState.rediscoveredTracks, track) },
                                    onStartRadio = { onStartRadio(track) },
                                )
                            }
                        }
                    }
                }
            }

            val spotlightList = uiState.likedTracks.ifEmpty {
                recentPlayed.ifEmpty { uiState.allTracks.take(10) }
            }
            val spotlightTitle = if (uiState.likedTracks.isNotEmpty()) {
                "Favorites"
            } else {
                "Jump back in"
            }

            if (spotlightList.isNotEmpty()) {
                item {
                    Text(
                        text = spotlightTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                    )
                }
                items(
                    items = spotlightList.take(12),
                    key = { "home_fav_${it.id}" },
                ) { track ->
                    TrackListRow(
                        track = track,
                        isCurrent = uiState.playback.currentTrackId == track.id,
                        showFolderBadge = false,
                        onClick = { onPlayFromList(spotlightList, track) },
                        onLongClick = { onStartRadio(track) },
                        onToggleLike = { onToggleLike(track) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeCollectionDetail(
    title: String,
    subtitle: String,
    tracks: List<TrackEntity>,
    currentTrackId: Long?,
    playButtonLabel: String,
    onBack: () -> Unit,
    onPlayCollection: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onStartTrackRadio: (TrackEntity) -> Unit,
    onToggleLike: (TrackEntity) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Home",
                        tint = MusicPalette.TextPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.TextSecondary,
                    )
                }
                if (tracks.isNotEmpty()) {
                    Button(
                        onClick = onPlayCollection,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MusicPalette.Accent,
                            contentColor = MusicPalette.AccentText,
                        ),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(playButtonLabel, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            item {
                Text(
                    text = "No songs in this list yet. Like songs or listen to build this mix.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MusicPalette.TextSecondary,
                    modifier = Modifier.padding(vertical = 32.dp, horizontal = 8.dp),
                )
            }
        } else {
            items(
                items = tracks,
                key = { "col_${title}_${it.id}" },
            ) { track ->
                TrackListRow(
                    track = track,
                    isCurrent = currentTrackId == track.id,
                    showFolderBadge = false,
                    onClick = { onPlayTrack(track) },
                    onLongClick = { onStartTrackRadio(track) },
                    onToggleLike = { onToggleLike(track) },
                )
            }
        }
    }
}

@Composable
private fun QuickShortcutTile(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MusicPalette.Surface,
        border = BorderStroke(1.dp, MusicPalette.SubtleStroke),
        modifier = modifier
            .height(58.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Spacer(modifier = Modifier.width(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MusicPalette.TextPrimary,
                    maxLines = if (subtitle != null) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MusicPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (subtitle != null) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MusicPalette.TextMuted,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun QuickTrackTile(
    track: TrackEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    QuickShortcutTile(
        title = track.title,
        subtitle = null,
        onClick = onClick,
        leading = {
            TrackArtwork(
                trackId = track.id,
                trackUri = track.uri,
                cornerRadius = 0.dp,
                iconSize = 20.dp,
                modifier = Modifier.size(58.dp),
            )
        },
        modifier = modifier,
    )
}

@Composable
private fun SpotlightMixCard(
    track: TrackEntity,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MusicPalette.SurfaceLow,
        border = BorderStroke(1.dp, MusicPalette.SubtleStroke),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                trackId = track.id,
                trackUri = track.uri,
                cornerRadius = 12.dp,
                iconSize = 40.dp,
                modifier = Modifier
                    .padding(10.dp)
                    .size(112.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 12.dp, bottom = 12.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Radio Seed · ${track.genre ?: track.folder}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MusicPalette.AccentGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MusicPalette.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MusicPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onToggleLike,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = if (track.isLiked) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = if (track.isLiked) "Unlike" else "Like",
                            tint = if (track.isLiked) MusicPalette.Accent else MusicPalette.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MusicPalette.Accent)
                            .clickable(onClick = onPlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Start radio",
                            tint = MusicPalette.AccentText,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RediscoveredAlbumCard(
    track: TrackEntity,
    onPlay: () -> Unit,
    onStartRadio: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(146.dp)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onStartRadio,
            ),
    ) {
        TrackArtwork(
            trackId = track.id,
            trackUri = track.uri,
            cornerRadius = 12.dp,
            iconSize = 36.dp,
            modifier = Modifier.size(146.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MusicPalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = track.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MusicPalette.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class BrowseCategory(
    val title: String,
    val subtitle: String,
    val color: Color,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

private val CategoryColors = listOf(
    Color(0xFF9E3A4D),
    Color(0xFF285D58),
    Color(0xFF31446E),
    Color(0xFF6B4E80),
    Color(0xFF8C5633),
    Color(0xFF3B6678),
)

@Composable
private fun SearchContent(
    uiState: LibraryUiState,
    onSearchQueryChanged: (String) -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onToggleLike: (TrackEntity) -> Unit,
    onStartTrackRadio: (TrackEntity) -> Unit,
    onStartRadio: () -> Unit,
    onStartMoodMix: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val folders = remember(uiState.allTracks) {
        uiState.allTracks
            .groupBy { it.folder }
            .entries
            .sortedByDescending { it.value.size }
            .take(4)
    }

    val categories = remember(uiState.currentTimeBucket, folders) {
        buildList {
            add(
                BrowseCategory(
                    title = "Armin Radio",
                    subtitle = "Adaptive mix",
                    color = Color(0xFF8E3538),
                    icon = Icons.Rounded.Radio,
                    onClick = onStartRadio,
                ),
            )
            add(
                BrowseCategory(
                    title = "${uiState.currentTimeBucket.displayName} Mix",
                    subtitle = "Time-aware",
                    color = Color(0xFF3B4B75),
                    icon = Icons.Rounded.AutoAwesome,
                    onClick = onStartMoodMix,
                ),
            )
            folders.forEachIndexed { idx, (folder, tracks) ->
                val shortName = folder.substringAfterLast('/').ifBlank { folder }
                val countLabel = if (tracks.size == 1) "1 song" else "${tracks.size} songs"
                add(
                    BrowseCategory(
                        title = shortName,
                        subtitle = countLabel,
                        color = CategoryColors[abs(idx + shortName.hashCode()) % CategoryColors.size],
                        icon = Icons.Rounded.MusicNote,
                        onClick = { onOpenLibrary() },
                    ),
                )
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                text = "Search",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MusicPalette.TextPrimary,
            )
        }

        // Sleek dark slate search input pill
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MusicPalette.Surface)
                    .border(1.dp, MusicPalette.SubtleStroke, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MusicPalette.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (uiState.searchQuery.isEmpty()) {
                        Text(
                            text = "Search songs, artists, albums...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MusicPalette.TextMuted,
                        )
                    }
                    BasicTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchQueryChanged,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MusicPalette.TextPrimary,
                        ),
                        cursorBrush = SolidColor(MusicPalette.Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { focusManager.clearFocus() },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (uiState.searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = MusicPalette.TextSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onSearchQueryChanged("") },
                    )
                }
            }
        }

        if (uiState.searchQuery.isBlank()) {
            item {
                Text(
                    text = "Quick browse",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MusicPalette.TextPrimary,
                )
            }
            val rows = categories.chunked(2)
            items(rows) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    pair.forEach { cat ->
                        BrowseCategoryCard(
                            category = cat,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else if (uiState.tracks.isEmpty()) {
            item {
                EmptyLibraryView(
                    hasSearchQuery = true,
                    onRescan = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                )
            }
        } else {
            items(
                items = uiState.tracks,
                key = { "search_${it.id}" },
            ) { track ->
                TrackListRow(
                    track = track,
                    isCurrent = uiState.playback.currentTrackId == track.id,
                    showFolderBadge = false,
                    onClick = { onPlayTrack(track) },
                    onLongClick = { onStartTrackRadio(track) },
                    onToggleLike = { onToggleLike(track) },
                )
            }
        }
    }
}

@Composable
private fun BrowseCategoryCard(
    category: BrowseCategory,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(88.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(category.color)
            .clickable(onClick = category.onClick)
            .padding(14.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(end = 36.dp),
        ) {
            Text(
                text = category.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = category.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
                maxLines = 1,
            )
        }
        Icon(
            imageVector = category.icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.25f),
            modifier = Modifier
                .size(44.dp)
                .align(Alignment.BottomEnd)
                .rotate(14f),
        )
    }
}

@Composable
private fun LibraryBrowseContent(
    uiState: LibraryUiState,
    onPlayFromList: (List<TrackEntity>, TrackEntity) -> Unit,
    onToggleLike: (TrackEntity) -> Unit,
    onStartTrackRadio: (TrackEntity) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenImport: () -> Unit,
    onRescan: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.TITLE) }

    val displayedTracks = remember(uiState.allTracks, filter, sort) {
        val base = when (filter) {
            LibraryFilter.ALL -> uiState.allTracks
            LibraryFilter.LIKED -> uiState.allTracks.filter { it.isLiked }
            LibraryFilter.RECENT -> uiState.allTracks.filter { it.lastPlayedAt > 0L }
            LibraryFilter.BLISS -> uiState.allTracks.filter {
                it.featureVersion == TrackEntity.FEATURE_VERSION_BLISS
            }
        }
        when (sort) {
            LibrarySort.TITLE -> base.sortedBy { it.title.lowercase() }
            LibrarySort.RECENT -> base.sortedByDescending { it.lastPlayedAt }
            LibrarySort.PLAY_COUNT -> base.sortedByDescending { it.playCount }
        }
    }

    val duplicateTitles = remember(displayedTracks) {
        displayedTracks
            .groupingBy { it.title.trim().lowercase() }
            .eachCount()
            .filterValues { it > 1 }
            .keys
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArminBrandMark()
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MusicPalette.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onOpenImport) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Pull audio from YouTube URL",
                    tint = MusicPalette.TextPrimary,
                )
            }
            IconButton(onClick = onOpenSearch) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search",
                    tint = MusicPalette.TextPrimary,
                )
            }
            IconButton(
                onClick = onRescan,
                enabled = !uiState.isScanning,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Rescan library",
                    tint = MusicPalette.TextPrimary,
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(LibraryFilter.entries) { entry ->
                FilterChipPill(
                    label = entry.label,
                    selected = filter == entry,
                    onClick = { filter = entry },
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        val all = LibrarySort.entries
                        sort = all[(sort.ordinal + 1) % all.size]
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapVert,
                    contentDescription = null,
                    tint = MusicPalette.TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = sort.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MusicPalette.TextPrimary,
                )
            }
            Text(
                text = "${displayedTracks.size} tracks",
                style = MaterialTheme.typography.labelSmall,
                color = MusicPalette.TextSecondary,
            )
        }

        uiState.scanError?.let { errorMessage ->
            Text(
                text = errorMessage,
                color = MusicPalette.ErrorSoft,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (displayedTracks.isEmpty() && !uiState.isScanning) {
            EmptyLibraryView(
                hasSearchQuery = filter != LibraryFilter.ALL,
                onRescan = onRescan,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 152.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(
                    items = displayedTracks,
                    key = { it.id },
                ) { track ->
                    TrackListRow(
                        track = track,
                        isCurrent = uiState.playback.currentTrackId == track.id,
                        showFolderBadge = track.title.trim().lowercase() in duplicateTitles,
                        onClick = { onPlayFromList(displayedTracks, track) },
                        onLongClick = { onStartTrackRadio(track) },
                        onToggleLike = { onToggleLike(track) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MusicPalette.Accent else MusicPalette.Surface,
        border = if (selected) null else BorderStroke(1.dp, MusicPalette.SubtleStroke),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MusicPalette.AccentText else MusicPalette.TextPrimary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackListRow(
    track: TrackEntity,
    isCurrent: Boolean,
    showFolderBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleLike: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (isCurrent) Modifier.background(MusicPalette.SurfaceLow) else Modifier,
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtwork(
            trackId = track.id,
            trackUri = track.uri,
            cornerRadius = 8.dp,
            iconSize = 22.dp,
            modifier = Modifier.size(50.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isCurrent) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MusicPalette.Accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (isCurrent) MusicPalette.Accent else MusicPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            val subtitle = if (showFolderBadge) {
                val folderName = track.folder.substringAfterLast('/').ifBlank { track.folder }
                "${track.artist} · $folderName · ${formatPlaybackDuration(track.durationMs)}"
            } else {
                "${track.artist} · ${formatPlaybackDuration(track.durationMs)}"
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MusicPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onToggleLike != null) {
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = if (track.isLiked) {
                        Icons.Rounded.Favorite
                    } else {
                        Icons.Rounded.FavoriteBorder
                    },
                    contentDescription = if (track.isLiked) "Unlike" else "Like",
                    tint = if (track.isLiked) MusicPalette.Accent else MusicPalette.TextMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun FloatingMiniPlayer(
    playback: PlaybackState,
    trackUri: String?,
    isCurrentLiked: Boolean,
    onShowAlgoInfo: () -> Unit,
    onToggleLike: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onClick: () -> Unit,
) {
    val artworkResult = rememberTrackArtwork(
        trackId = playback.currentTrackId,
        trackUri = trackUri,
    )
    val barColor = lerp(
        MusicPalette.Surface,
        artworkResult.tintColor ?: MusicPalette.Surface,
        0.52f,
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = barColor,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clickable(onClick = onClick),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(
                    trackId = playback.currentTrackId,
                    trackUri = trackUri,
                    cornerRadius = 8.dp,
                    iconSize = 18.dp,
                    modifier = Modifier.size(42.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playback.title.ifBlank { "Now Playing" },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MusicPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val secondaryLine = when (playback.queueMode) {
                        QueueMode.RADIO -> "Armin Radio · ${playback.artist}"
                        QueueMode.MOOD_MIX -> "Mood Mix · ${playback.artist}"
                        QueueMode.LIBRARY -> playback.artist.ifBlank { "Unknown Artist" }
                    }
                    Text(
                        text = secondaryLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (playback.queueMode != QueueMode.LIBRARY) {
                            MusicPalette.AccentGold
                        } else {
                            MusicPalette.TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onShowAlgoInfo,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Why this track",
                        tint = MusicPalette.TextSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (isCurrentLiked) {
                            Icons.Rounded.Favorite
                        } else {
                            Icons.Rounded.FavoriteBorder
                        },
                        contentDescription = if (isCurrentLiked) "Unlike" else "Like",
                        tint = if (isCurrentLiked) MusicPalette.Accent else MusicPalette.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = MusicPalette.TextPrimary,
                        modifier = Modifier.size(26.dp),
                    )
                }
                IconButton(
                    onClick = onSkipNext,
                    enabled = playback.hasNext,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = if (playback.hasNext) MusicPalette.TextPrimary else MusicPalette.TextMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            val progress = if (playback.durationMs > 0L) {
                (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            LinearProgressIndicator(
                progress = { progress },
                color = MusicPalette.Accent,
                trackColor = Color.White.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(2.dp),
            )
            Spacer(modifier = Modifier.height(1.dp))
        }
    }
}

@Composable
private fun PermissionPrompt(
    onGrantClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MusicPalette.AccentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MusicPalette.Accent,
                    modifier = Modifier.size(32.dp),
                )
            }
            Text(
                text = "Access your local music",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MusicPalette.TextPrimary,
            )
            Text(
                text = "Armin plays and learns from songs stored on your device, completely offline.",
                style = MaterialTheme.typography.bodyMedium,
                color = MusicPalette.TextSecondary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onGrantClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MusicPalette.Accent,
                    contentColor = MusicPalette.AccentText,
                ),
                shape = RoundedCornerShape(24.dp),
            ) {
                Text("Allow Audio Access", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun EmptyLibraryView(
    hasSearchQuery: Boolean,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MusicPalette.TextMuted,
                modifier = Modifier.size(44.dp),
            )
            Text(
                text = if (hasSearchQuery) "No matching songs" else "No songs found",
                style = MaterialTheme.typography.titleMedium,
                color = MusicPalette.TextPrimary,
            )
            if (!hasSearchQuery) {
                Button(
                    onClick = onRescan,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MusicPalette.Surface,
                        contentColor = MusicPalette.TextPrimary,
                    ),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Text("Scan Device")
                }
            }
        }
    }
}

@Composable
private fun YouTubeImportDialog(
    state: YouTubeImportUiState,
    onUrlChange: (String) -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onCutAndClose: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MusicPalette.SurfaceLow,
        titleContentColor = MusicPalette.TextPrimary,
        textContentColor = MusicPalette.TextSecondary,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Pull Audio from YouTube",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                    )
                    Text(
                        text = "Paste a YouTube song or playlist link — saves to Music/Armin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.TextSecondary,
                    )
                }
                IconButton(
                    onClick = onCutAndClose,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = if (state.isDownloading) "Cancel and close" else "Close",
                        tint = MusicPalette.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MusicPalette.Surface)
                        .border(1.dp, MusicPalette.SubtleStroke, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (state.url.isEmpty()) {
                            Text(
                                text = "https://youtu.be/... or playlist URL",
                                style = MaterialTheme.typography.bodySmall,
                                color = MusicPalette.TextMuted,
                            )
                        }
                        BasicTextField(
                            value = state.url,
                            onValueChange = onUrlChange,
                            enabled = !state.isDownloading,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = MusicPalette.TextPrimary,
                            ),
                            cursorBrush = SolidColor(MusicPalette.Accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { onDownload() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (state.url.isNotEmpty() && !state.isDownloading) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = MusicPalette.TextSecondary,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { onUrlChange("") },
                        )
                    } else if (!state.isDownloading) {
                        Text(
                            text = "Paste",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MusicPalette.Accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    clipboard.getText()?.text?.let { clip ->
                                        onUrlChange(clip)
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                if (state.isDownloading) {
                    LinearProgressIndicator(
                        progress = { state.currentFraction.coerceIn(0f, 1f) },
                        color = MusicPalette.HealthyGreen,
                        trackColor = MusicPalette.SurfaceHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                }

                state.statusText?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            state.isDownloading -> MusicPalette.AccentGold
                            status == "Cancelled" -> MusicPalette.TextSecondary
                            else -> MusicPalette.HealthyGreen
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                state.errorText?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.ErrorSoft,
                    )
                }
            }
        },
        confirmButton = {
            if (state.isDownloading) {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MusicPalette.SurfaceHigh,
                        contentColor = MusicPalette.TextPrimary,
                    ),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Text(
                        text = "Cancel",
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Button(
                    onClick = onDownload,
                    enabled = state.url.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MusicPalette.Accent,
                        contentColor = MusicPalette.AccentText,
                    ),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Text(
                        text = "Download Audio",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = if (state.isDownloading) "Hide" else "Close",
                    color = MusicPalette.TextSecondary,
                )
            }
        },
    )
}

@Composable
private fun AppUpdateDialog(
    state: AppUpdateUiState,
    onInstallInApp: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenDownloadPage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val release = state.availableRelease ?: return
    val sizeText = formatUpdateBytes(release.sizeBytes)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MusicPalette.SurfaceLow,
        titleContentColor = MusicPalette.TextPrimary,
        textContentColor = MusicPalette.TextSecondary,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Armin v${release.versionName} Available",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                    )
                    val meta = buildString {
                        append("v${state.currentVersionName} → v${release.versionName}")
                        if (sizeText != null) append(" · $sizeText")
                        if (!release.publishedAt.isNullOrBlank()) append(" · ${release.publishedAt}")
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.HealthyGreen,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = MusicPalette.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (release.notes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        release.notes.forEach { note ->
                            Text(
                                text = "• $note",
                                style = MaterialTheme.typography.bodySmall,
                                color = MusicPalette.TextPrimary,
                            )
                        }
                    }
                }

                if (state.isDownloading) {
                    LinearProgressIndicator(
                        progress = { state.downloadFraction.coerceIn(0f, 1f) },
                        color = MusicPalette.HealthyGreen,
                        trackColor = MusicPalette.SurfaceHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                    )
                    val downloadedLabel = formatUpdateBytes(state.downloadedBytes) ?: "0 MB"
                    val totalLabel = formatUpdateBytes(state.totalBytes)
                    Text(
                        text = if (totalLabel != null) {
                            "Downloading APK: $downloadedLabel / $totalLabel"
                        } else {
                            "Downloading APK: $downloadedLabel"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MusicPalette.AccentGold,
                    )
                }

                state.statusText?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.HealthyGreen,
                    )
                }

                state.errorText?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.ErrorSoft,
                    )
                }

                OutlinedButton(
                    onClick = onOpenDownloadPage,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Open Download Page (Browser)",
                        color = MusicPalette.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        confirmButton = {
            if (state.isDownloading) {
                Button(
                    onClick = onCancelDownload,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MusicPalette.SurfaceHigh,
                        contentColor = MusicPalette.TextPrimary,
                    ),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Text("Cancel Download", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onInstallInApp,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MusicPalette.HealthyGreen,
                        contentColor = MusicPalette.AccentText,
                    ),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Text(
                        text = if (state.downloadedApkReady) "Install APK" else "Install Update",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = if (state.isDownloading) "Hide" else "Later",
                    color = MusicPalette.TextSecondary,
                )
            }
        },
    )
}

private fun formatUpdateBytes(bytes: Long): String? {
    if (bytes <= 0L) return null
    val mb = bytes / (1024.0 * 1024.0)
    return java.lang.String.format(java.util.Locale.US, "%.2f MB", mb)
}
