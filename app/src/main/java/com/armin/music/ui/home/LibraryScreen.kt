package com.armin.music.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.sharp.Close
import androidx.compose.material.icons.sharp.Favorite
import androidx.compose.material.icons.sharp.FavoriteBorder
import androidx.compose.material.icons.sharp.Pause
import androidx.compose.material.icons.sharp.PlayArrow
import androidx.compose.material.icons.sharp.Refresh
import androidx.compose.material.icons.sharp.SkipNext
import androidx.compose.material.icons.sharp.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import com.armin.music.ui.player.formatPlaybackDuration
import com.armin.music.ui.theme.ArminBrandMark
import com.armin.music.ui.theme.ArminColors
import com.armin.music.ui.theme.ArminStamp
import com.armin.music.ui.theme.EditorialSectionHeader
import com.armin.music.ui.theme.FlatConsoleButton
import com.armin.music.ui.theme.TerminalPromptLine
import com.armin.music.ui.theme.UnderlineTabBar
import java.util.Locale

private enum class ArminTab(val label: String) {
    DISCOVER("Discover"),
    LIBRARY("Library"),
    ENGINE("Engine"),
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
    var selectedTab by rememberSaveable { mutableStateOf(ArminTab.DISCOVER) }
    var showNowPlayingSheet by remember { mutableStateOf(false) }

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

    Scaffold(
        containerColor = ArminColors.BgCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ArminColors.BgCanvas)
                    .statusBarsPadding(),
            ) {
                EditorialHeader(
                    trackCount = uiState.allTracks.size,
                    timeBucketLabel = uiState.currentTimeBucket.displayName,
                    isScanning = uiState.isScanning,
                    canRescan = hasAudioPermission,
                    onRescan = viewModel::scanLibrary,
                )
                UnderlineTabBar(
                    tabs = ArminTab.entries,
                    selectedTab = selectedTab,
                    labelOf = { it.label },
                    onSelect = { selectedTab = it },
                )
                if (uiState.isScanning) {
                    LinearProgressIndicator(
                        color = ArminColors.AccentPrimary,
                        trackColor = ArminColors.BorderSubtle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                }
            }
        },
        bottomBar = {
            if (uiState.playback.currentTrackId != null) {
                MiniPlayerDock(
                    playback = uiState.playback,
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onSkipPrevious = viewModel::skipPrevious,
                    onSkipNext = viewModel::skipNext,
                    onClick = { showNowPlayingSheet = true },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ArminColors.BgCanvas)
                .padding(innerPadding),
        ) {
            if (!hasAudioPermission && selectedTab != ArminTab.ENGINE) {
                PermissionRationale(
                    onGrantClick = ::requestPermissions,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                when (selectedTab) {
                    ArminTab.DISCOVER -> HomeDiscoverContent(
                        uiState = uiState,
                        onStartRadio = { viewModel.startRadio() },
                        onStartMoodMix = { viewModel.startMoodMix() },
                        onPlayTrack = viewModel::playTrack,
                        onStartTrackRadio = viewModel::startRadio,
                        onRescan = viewModel::scanLibrary,
                    )

                    ArminTab.LIBRARY -> LibraryListContent(
                        uiState = uiState,
                        onSearchQueryChanged = viewModel::onSearchQueryChanged,
                        onPlayTrack = viewModel::playTrack,
                        onToggleLike = viewModel::toggleLike,
                        onStartTrackRadio = viewModel::startRadio,
                        onRescan = viewModel::scanLibrary,
                    )

                    ArminTab.ENGINE -> SettingsDebugScreen(
                        metrics = uiState.debugMetrics,
                        statusMessage = uiState.backupStatus,
                        onExportBackup = {
                            exportBackupLauncher.launch(TasteBackupManager.DEFAULT_FILENAME)
                        },
                        onImportBackup = {
                            importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                        },
                        onRunAudioAnalysis = viewModel::triggerAudioAnalysis,
                    )
                }
            }
        }
    }

    if (showNowPlayingSheet && uiState.playback.currentTrackId != null) {
        val currentTrack = uiState.allTracks.firstOrNull {
            it.id == uiState.playback.currentTrackId
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNowPlayingSheet = false },
            sheetState = sheetState,
            shape = RectangleShape,
            containerColor = ArminColors.BgCanvas,
            contentColor = ArminColors.TextPrimary,
            scrimColor = ArminColors.BgRoot.copy(alpha = 0.85f),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .height(2.dp)
                            .background(ArminColors.BorderStrong),
                    )
                }
            },
        ) {
            NowPlayingSheetContent(
                playback = uiState.playback,
                isCurrentLiked = currentTrack?.isLiked == true,
                onToggleLike = viewModel::toggleCurrentLike,
                onToggleRepeatOne = viewModel::toggleRepeatOne,
                onStartRadioFromCurrent = { viewModel.startRadio(currentTrack) },
                onTogglePlayPause = viewModel::togglePlayPause,
                onSkipPrevious = viewModel::skipPrevious,
                onSkipNext = viewModel::skipNext,
                onSeekTo = viewModel::seekTo,
            )
        }
    }
}

@Composable
private fun EditorialHeader(
    trackCount: Int,
    timeBucketLabel: String,
    isScanning: Boolean,
    canRescan: Boolean,
    onRescan: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArminBrandMark()
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "ARMIN",
                style = MaterialTheme.typography.displaySmall,
                color = ArminColors.AccentPrimary,
            )
        }

        // Floating minimal utility readout
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${trackCount}t",
                style = MaterialTheme.typography.labelMedium,
                color = ArminColors.TextSand,
            )
            Text(
                text = " · ${timeBucketLabel.lowercase()}",
                style = MaterialTheme.typography.labelMedium,
                color = ArminColors.TextMuted,
            )
            if (canRescan) {
                Spacer(modifier = Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(14.dp)
                        .background(ArminColors.BorderSubtle),
                )
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onRescan,
                    enabled = !isScanning,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Sharp.Refresh,
                        contentDescription = "Rescan library",
                        tint = if (isScanning) ArminColors.AccentPrimary else ArminColors.TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeDiscoverContent(
    uiState: LibraryUiState,
    onStartRadio: () -> Unit,
    onStartMoodMix: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onStartTrackRadio: (TrackEntity) -> Unit,
    onRescan: () -> Unit,
) {
    if (uiState.allTracks.isEmpty() && !uiState.isScanning) {
        EmptyLibraryState(
            hasSearchQuery = false,
            onRescan = onRescan,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        // Left-aligned editorial lead + dual flat console triggers
        item {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ArminStamp(text = "OFFLINE ENGINE")
                    Text(
                        text = "on-device acoustic taste",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArminColors.TextSecondary,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ModeConsoleTrigger(
                        tag = "RADIO",
                        subtitle = "seed from track",
                        active = uiState.playback.queueMode == QueueMode.RADIO,
                        onClick = onStartRadio,
                        modifier = Modifier.weight(1f),
                    )
                    ModeConsoleTrigger(
                        tag = "${uiState.currentTimeBucket.displayName.uppercase()} MIX",
                        subtitle = "time-bucket taste",
                        active = uiState.playback.queueMode == QueueMode.MOOD_MIX,
                        onClick = onStartMoodMix,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (uiState.rediscoveredTracks.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    EditorialSectionHeader(
                        title = "Rediscovered",
                        count = String.format(Locale.US, "%02d · 14D+", uiState.rediscoveredTracks.size),
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(uiState.rediscoveredTracks, key = { it.id }) { track ->
                            RediscoveredTile(
                                track = track,
                                isCurrent = uiState.playback.currentTrackId == track.id,
                                onPlay = { onPlayTrack(track) },
                                onStartRadio = { onStartTrackRadio(track) },
                            )
                        }
                    }
                }
            }
        }

        if (uiState.likedTracks.isNotEmpty()) {
            item {
                EditorialSectionHeader(
                    title = "Favorites",
                    count = String.format(Locale.US, "%02d", uiState.likedTracks.size),
                )
            }
            itemsIndexed(
                items = uiState.likedTracks.take(12),
                key = { _, track -> "liked_${track.id}" },
            ) { index, track ->
                val isCurrent = uiState.playback.currentTrackId == track.id
                EditorialTrackRow(
                    index = index + 1,
                    track = track,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && uiState.playback.isPlaying,
                    onClick = { onPlayTrack(track) },
                    onLongClick = { onStartTrackRadio(track) },
                    onToggleLike = null,
                )
            }
        }
    }
}

@Composable
private fun ModeConsoleTrigger(
    tag: String,
    subtitle: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = if (active) ArminColors.AccentPrimary else ArminColors.BorderSubtle
    Row(
        modifier = modifier
            .background(ArminColors.BgSurface)
            .border(1.dp, borderColor)
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(28.dp)
                .background(if (active) ArminColors.AccentBright else ArminColors.AccentPrimary),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = "▸ $tag",
                style = MaterialTheme.typography.labelLarge,
                color = if (active) ArminColors.AccentBright else ArminColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = subtitle.lowercase(),
                style = MaterialTheme.typography.bodySmall,
                color = ArminColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RediscoveredTile(
    track: TrackEntity,
    isCurrent: Boolean,
    onPlay: () -> Unit,
    onStartRadio: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(176.dp)
            .background(ArminColors.BgSurface)
            .border(1.dp, if (isCurrent) ArminColors.AccentPrimary else ArminColors.BorderSubtle)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onStartRadio,
            )
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isCurrent) "▸ NOW" else "14D+",
                style = MaterialTheme.typography.labelSmall,
                color = if (isCurrent) ArminColors.AccentBright else ArminColors.TextMuted,
            )
            Text(
                text = formatPlaybackDuration(track.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = ArminColors.TextSand,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            color = ArminColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = track.artist.lowercase(),
            style = MaterialTheme.typography.bodySmall,
            color = ArminColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LibraryListContent(
    uiState: LibraryUiState,
    onSearchQueryChanged: (String) -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onToggleLike: (TrackEntity) -> Unit,
    onStartTrackRadio: (TrackEntity) -> Unit,
    onRescan: () -> Unit,
) {
    var searchFocused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 16.dp),
    ) {
        // Terminal command-style search strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .background(ArminColors.BgSurface)
                .border(
                    width = 1.dp,
                    color = if (searchFocused) ArminColors.AccentPrimary else ArminColors.BorderSubtle,
                )
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "▸",
                style = MaterialTheme.typography.labelLarge,
                color = ArminColors.AccentPrimary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (uiState.searchQuery.isEmpty()) {
                    Text(
                        text = "filter title, artist, album...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ArminColors.TextMuted,
                    )
                }
                BasicTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchQueryChanged,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = ArminColors.TextPrimary,
                    ),
                    cursorBrush = SolidColor(ArminColors.AccentPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { searchFocused = it.isFocused },
                )
            }
            if (uiState.searchQuery.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Sharp.Close,
                    contentDescription = "Clear filter",
                    tint = ArminColors.TextMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onSearchQueryChanged("") },
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = String.format(Locale.US, "%02d", uiState.tracks.size),
                style = MaterialTheme.typography.labelMedium,
                color = ArminColors.TextSand,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        TerminalPromptLine(
            text = "tap track to play · hold to start radio",
            modifier = Modifier.padding(horizontal = 20.dp),
        )

        uiState.scanError?.let { errorMessage ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = errorMessage.lowercase(),
                color = ArminColors.AccentBright,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (uiState.tracks.isEmpty() && !uiState.isScanning) {
            EmptyLibraryState(
                hasSearchQuery = uiState.searchQuery.isNotBlank(),
                onRescan = onRescan,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
            ) {
                itemsIndexed(
                    items = uiState.tracks,
                    key = { _, track -> track.id },
                ) { index, track ->
                    val isCurrent = uiState.playback.currentTrackId == track.id
                    EditorialTrackRow(
                        index = index + 1,
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && uiState.playback.isPlaying,
                        onClick = { onPlayTrack(track) },
                        onLongClick = { onStartTrackRadio(track) },
                        onToggleLike = { onToggleLike(track) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EditorialTrackRow(
    index: Int,
    track: TrackEntity,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleLike: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isCurrent) {
                    Modifier.background(ArminColors.BgSurface)
                } else {
                    Modifier
                },
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(vertical = 11.dp, horizontal = if (isCurrent) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left index / active playhead marker
        Box(
            modifier = Modifier.width(28.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (isCurrent) {
                Text(
                    text = if (isPlaying) "▸" else "▪",
                    style = MaterialTheme.typography.titleMedium,
                    color = ArminColors.AccentPrimary,
                )
            } else {
                Text(
                    text = String.format(Locale.US, "%02d", index),
                    style = MaterialTheme.typography.labelSmall,
                    color = ArminColors.TextMuted,
                )
            }
        }

        // Title + concise lowercase artist/album metadata
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (isCurrent) ArminColors.AccentBright else ArminColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${track.artist} · ${track.album}".lowercase(),
                style = MaterialTheme.typography.bodySmall,
                color = ArminColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        // Tabular duration in warm sand
        Text(
            text = formatPlaybackDuration(track.durationMs),
            style = MaterialTheme.typography.labelSmall,
            color = ArminColors.TextSand,
        )

        if (onToggleLike != null) {
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = if (track.isLiked) Icons.Sharp.Favorite else Icons.Sharp.FavoriteBorder,
                    contentDescription = if (track.isLiked) "Unlike" else "Like",
                    tint = if (track.isLiked) ArminColors.AccentPrimary else ArminColors.TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun PermissionRationale(
    onGrantClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        ArminStamp(text = "PERMISSION REQUIRED")
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "local audio index",
            style = MaterialTheme.typography.headlineSmall,
            color = ArminColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "armin reads and analyzes audio files stored on your device offline. grant audio permission to build your library.",
            style = MaterialTheme.typography.bodyMedium,
            color = ArminColors.TextBody,
        )
        Spacer(modifier = Modifier.height(20.dp))
        FlatConsoleButton(
            label = "▸ GRANT AUDIO ACCESS",
            onClick = onGrantClick,
            emphasized = true,
        )
    }
}

@Composable
private fun EmptyLibraryState(
    hasSearchQuery: Boolean,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = if (hasSearchQuery) "NO MATCHES" else "EMPTY LIBRARY",
            style = MaterialTheme.typography.titleMedium,
            color = ArminColors.TextHeading,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (hasSearchQuery) {
                "no tracks match the current filter."
            } else {
                "no music tracks (>= 30s) detected in mediastore."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = ArminColors.TextSecondary,
        )
        if (!hasSearchQuery) {
            Spacer(modifier = Modifier.height(20.dp))
            FlatConsoleButton(
                label = "▸ RESCAN DEVICE",
                onClick = onRescan,
                emphasized = true,
            )
        }
    }
}

@Composable
private fun MiniPlayerDock(
    playback: PlaybackState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ArminColors.BgSurface)
            .navigationBarsPadding()
            .clickable(onClick = onClick),
    ) {
        val progress = if (playback.durationMs > 0L) {
            (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        // Sharp 2dp crimson playhead progress line along top edge
        LinearProgressIndicator(
            progress = { progress },
            color = ArminColors.AccentPrimary,
            trackColor = ArminColors.BorderSubtle,
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (playback.queueMode != QueueMode.LIBRARY) {
                        ArminStamp(
                            text = if (playback.queueMode == QueueMode.RADIO) "RADIO" else "MIX",
                        )
                    }
                    Text(
                        text = playback.title.ifBlank { "Now Playing" },
                        style = MaterialTheme.typography.titleSmall,
                        color = ArminColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${playback.artist.ifBlank { "unknown artist" }} · ${formatPlaybackDuration(playback.positionMs)} / ${formatPlaybackDuration(playback.durationMs)}".lowercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = ArminColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onSkipPrevious,
                    enabled = playback.hasPrevious,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Sharp.SkipPrevious,
                        contentDescription = "Previous",
                        tint = if (playback.hasPrevious) ArminColors.TextBody else ArminColors.TextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(ArminColors.AccentPrimary)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Sharp.Pause else Icons.Sharp.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = ArminColors.TextOnAccent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onSkipNext,
                    enabled = playback.hasNext,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Sharp.SkipNext,
                        contentDescription = "Next",
                        tint = if (playback.hasNext) ArminColors.TextBody else ArminColors.TextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
