package com.armin.music.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.armin.music.data.backup.TasteBackupManager
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.TimeBucket
import com.armin.music.playback.PlaybackState
import com.armin.music.ui.debug.SettingsDebugScreen
import com.armin.music.ui.player.NowPlayingSheetContent
import com.armin.music.ui.player.formatPlaybackDuration
import com.armin.music.ui.theme.MusicPalette
import com.armin.music.ui.theme.TrackArtwork

private enum class ArminTab(val label: String) {
    LISTEN("Listen"),
    LIBRARY("Library"),
    SETTINGS("Settings"),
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
    var selectedTab by rememberSaveable { mutableStateOf(ArminTab.LISTEN) }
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

    val currentTrack = remember(uiState.allTracks, uiState.playback.currentTrackId) {
        uiState.allTracks.firstOrNull { it.id == uiState.playback.currentTrackId }
    }

    Scaffold(
        containerColor = MusicPalette.Canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (uiState.playback.currentTrackId != null) {
                    FloatingMiniPlayer(
                        playback = uiState.playback,
                        trackUri = currentTrack?.uri,
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSkipNext = viewModel::skipNext,
                        onClick = { showNowPlayingSheet = true },
                    )
                }
                NavigationBar(
                    containerColor = MusicPalette.SurfaceLow,
                    tonalElevation = 0.dp,
                ) {
                    NavigationBarItem(
                        selected = selectedTab == ArminTab.LISTEN,
                        onClick = { selectedTab = ArminTab.LISTEN },
                        icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                        label = { Text(ArminTab.LISTEN.label) },
                        colors = navBarItemColors(),
                    )
                    NavigationBarItem(
                        selected = selectedTab == ArminTab.LIBRARY,
                        onClick = { selectedTab = ArminTab.LIBRARY },
                        icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                        label = { Text(ArminTab.LIBRARY.label) },
                        colors = navBarItemColors(),
                    )
                    NavigationBarItem(
                        selected = selectedTab == ArminTab.SETTINGS,
                        onClick = { selectedTab = ArminTab.SETTINGS },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        label = { Text(ArminTab.SETTINGS.label) },
                        colors = navBarItemColors(),
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MusicPalette.Canvas)
                .statusBarsPadding()
                .padding(innerPadding),
        ) {
            if (uiState.isScanning) {
                LinearProgressIndicator(
                    color = MusicPalette.Accent,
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
                    ArminTab.LISTEN -> ListenHomeContent(
                        uiState = uiState,
                        onStartRadio = { viewModel.startRadio() },
                        onStartMoodMix = { viewModel.startMoodMix() },
                        onPlayTrack = viewModel::playTrack,
                        onStartTrackRadio = viewModel::startRadio,
                        onRescan = viewModel::scanLibrary,
                    )

                    ArminTab.LIBRARY -> LibraryBrowseContent(
                        uiState = uiState,
                        onSearchQueryChanged = viewModel::onSearchQueryChanged,
                        onPlayTrack = viewModel::playTrack,
                        onToggleLike = viewModel::toggleLike,
                        onStartTrackRadio = viewModel::startRadio,
                        onRescan = viewModel::scanLibrary,
                    )

                    ArminTab.SETTINGS -> SettingsDebugScreen(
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
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNowPlayingSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MusicPalette.Canvas,
            contentColor = MusicPalette.TextPrimary,
        ) {
            NowPlayingSheetContent(
                playback = uiState.playback,
                currentTrackUri = currentTrack?.uri,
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
private fun navBarItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = MusicPalette.Accent,
    selectedTextColor = MusicPalette.TextPrimary,
    indicatorColor = MusicPalette.AccentSoft,
    unselectedIconColor = MusicPalette.TextMuted,
    unselectedTextColor = MusicPalette.TextMuted,
)

@Composable
private fun ListenHomeContent(
    uiState: LibraryUiState,
    onStartRadio: () -> Unit,
    onStartMoodMix: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onStartTrackRadio: (TrackEntity) -> Unit,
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

    val greeting = when (uiState.currentTimeBucket) {
        TimeBucket.MORNING -> "Good morning"
        TimeBucket.AFTERNOON -> "Good afternoon"
        TimeBucket.EVENING -> "Good evening"
        TimeBucket.LATE_NIGHT -> "Late night"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MusicPalette.TextPrimary,
                    )
                    IconButton(
                        onClick = onRescan,
                        enabled = !uiState.isScanning,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Rescan music",
                            tint = MusicPalette.TextSecondary,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    MixStarterCard(
                        title = "Radio",
                        subtitle = "From your vibe",
                        icon = Icons.Rounded.Radio,
                        highlighted = true,
                        onClick = onStartRadio,
                        modifier = Modifier.weight(1f),
                    )
                    MixStarterCard(
                        title = "${uiState.currentTimeBucket.displayName} Mix",
                        subtitle = "For right now",
                        icon = Icons.Rounded.AutoAwesome,
                        highlighted = false,
                        onClick = onStartMoodMix,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (uiState.rediscoveredTracks.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Rediscovered",
                        style = MaterialTheme.typography.titleLarge,
                        color = MusicPalette.TextPrimary,
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(uiState.rediscoveredTracks, key = { it.id }) { track ->
                            RediscoveredAlbumCard(
                                track = track,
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
                Text(
                    text = "Favorites",
                    style = MaterialTheme.typography.titleLarge,
                    color = MusicPalette.TextPrimary,
                )
            }
            items(
                items = uiState.likedTracks.take(10),
                key = { "fav_${it.id}" },
            ) { track ->
                val isCurrent = uiState.playback.currentTrackId == track.id
                TrackListRow(
                    track = track,
                    isCurrent = isCurrent,
                    onClick = { onPlayTrack(track) },
                    onLongClick = { onStartTrackRadio(track) },
                    onToggleLike = null,
                )
            }
        }
    }
}

@Composable
private fun MixStarterCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (highlighted) MusicPalette.AccentSoft else MusicPalette.SurfaceLow,
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (highlighted) MusicPalette.Accent else MusicPalette.Surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (highlighted) MusicPalette.AccentText else MusicPalette.TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MusicPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MusicPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
            .width(138.dp)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onStartRadio,
            ),
    ) {
        TrackArtwork(
            trackId = track.id,
            trackUri = track.uri,
            cornerRadius = 14.dp,
            iconSize = 32.dp,
            modifier = Modifier.size(138.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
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

@Composable
private fun LibraryBrowseContent(
    uiState: LibraryUiState,
    onSearchQueryChanged: (String) -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onToggleLike: (TrackEntity) -> Unit,
    onStartTrackRadio: (TrackEntity) -> Unit,
    onRescan: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineMedium,
                color = MusicPalette.TextPrimary,
            )
            IconButton(
                onClick = onRescan,
                enabled = !uiState.isScanning,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Rescan library",
                    tint = MusicPalette.TextSecondary,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Clean pill search bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MusicPalette.SurfaceLow)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MusicPalette.TextMuted,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (uiState.searchQuery.isEmpty()) {
                    Text(
                        text = "Search songs, artists, albums",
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

        uiState.scanError?.let { errorMessage ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = errorMessage,
                color = MusicPalette.ErrorSoft,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (uiState.tracks.isEmpty() && !uiState.isScanning) {
            EmptyLibraryView(
                hasSearchQuery = uiState.searchQuery.isNotBlank(),
                onRescan = onRescan,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(
                    items = uiState.tracks,
                    key = { it.id },
                ) { track ->
                    val isCurrent = uiState.playback.currentTrackId == track.id
                    TrackListRow(
                        track = track,
                        isCurrent = isCurrent,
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
private fun TrackListRow(
    track: TrackEntity,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleLike: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (isCurrent) Modifier.background(MusicPalette.SurfaceLow) else Modifier,
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtwork(
            trackId = track.id,
            trackUri = track.uri,
            cornerRadius = 10.dp,
            iconSize = 20.dp,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (isCurrent) MusicPalette.Accent else MusicPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${track.artist} · ${formatPlaybackDuration(track.durationMs)}",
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
                    imageVector = if (track.isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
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
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MusicPalette.Surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clickable(onClick = onClick),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(
                    trackId = playback.currentTrackId,
                    trackUri = trackUri,
                    cornerRadius = 8.dp,
                    iconSize = 18.dp,
                    modifier = Modifier.size(42.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playback.title.ifBlank { "Now Playing" },
                        style = MaterialTheme.typography.titleSmall,
                        color = MusicPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = playback.artist.ifBlank { "Unknown Artist" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(40.dp),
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
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = if (playback.hasNext) MusicPalette.TextPrimary else MusicPalette.TextMuted,
                        modifier = Modifier.size(24.dp),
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
                trackColor = MusicPalette.SurfaceHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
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
                Text("Allow Audio Access")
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
