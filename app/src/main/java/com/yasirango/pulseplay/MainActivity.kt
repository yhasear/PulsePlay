package com.yasirango.pulseplay

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PulsePlayApp()
        }
    }
}

enum class AppTab(val label: String, val icon: ImageVector) {
    SONGS("Songs", Icons.Rounded.MusicNote),
    PLAYLISTS("Playlists", Icons.Rounded.PlaylistPlay),
    FAVORITES("Favorites", Icons.Rounded.FavoriteBorder),
    EQUALIZER("Equalizer", Icons.Rounded.Tune)
}

private val BgObsidian = Color(0xFF0A0A0F)
private val CardDark = Color(0xFF12121A)
private val BorderSubtle = Color.White.copy(alpha = 0.08f)
private val BrandPurple = Color(0xFF7B61FF)
private val BrandCyan = Color(0xFF28D8E6)
private val AccentPink = Color(0xFFFF5F7E)
private val WarmOrange = Color(0xFFFF981A)
private val WarmPink = Color(0xFFFA4E88)

private val TileGradients = listOf(
    listOf(Color(0xFFFF981A), Color(0xFFFA4E88)), // Orange -> Pink
    listOf(Color(0xFF5E60CE), Color(0xFF4EA8DE)), // Blue -> Cyan
    listOf(Color(0xFFC77DFF), Color(0xFF7B2CBF)), // Purple
    listOf(Color(0xFF2EC4B6), Color(0xFF009688)), // Teal / Green
    listOf(Color(0xFF6C63FF), Color(0xFF3A86FF)), // Indigo
    listOf(Color(0xFF56CFE1), Color(0xFF5E60CE))  // Cyan -> Blue
)

@Composable
fun PulsePlayApp() {
    val context = LocalContext.current

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var tracks by remember { mutableStateOf<List<AudioTrack>>(emptyList()) }
    var favoriteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var hiddenIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var searchQuery by remember { mutableStateOf("") }
    var currentTab by remember { mutableStateOf(AppTab.SONGS) }
    var showNowPlaying by remember { mutableStateOf(false) }

    var currentTrackIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isShuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_ALL) }
    var mediaController by remember { mutableStateOf<MediaController?>(null) }

    val eqBands = remember { mutableStateListOf(0.5f, 0.6f, 0.5f, 0.65f, 0.7f) }
    val eqLabels = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(audioPermission)
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            tracks = AudioScanner.getLocalTracks(context)
        }
    }

    // Connect to Media3 PlaybackService
    DisposableEffect(context) {
        val sessionToken = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )
        val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture.addListener({
            val controller = controllerFuture.get()
            mediaController = controller
            controller.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    currentTrackIndex = controller.currentMediaItemIndex
                    durationMs = controller.duration.coerceAtLeast(0L)
                }
            })
        }, MoreExecutors.directExecutor())

        onDispose { MediaController.releaseFuture(controllerFuture) }
    }

    // Load tracks into ExoPlayer
    val visibleTracks = remember(tracks, hiddenIds) {
        tracks.filter { it.id !in hiddenIds }
    }

    LaunchedEffect(visibleTracks, mediaController) {
        val controller = mediaController ?: return@LaunchedEffect
        if (visibleTracks.isNotEmpty() && controller.mediaItemCount == 0) {
            val mediaItems = visibleTracks.map { track ->
                MediaItem.Builder()
                    .setUri(track.uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .build()
                    )
                    .build()
            }
            controller.setMediaItems(mediaItems)
            controller.prepare()
            durationMs = visibleTracks.first().durationMs
        }
    }

    // Timeline tick
    LaunchedEffect(isPlaying, mediaController) {
        while (true) {
            mediaController?.let {
                currentPositionMs = it.currentPosition.coerceAtLeast(0L)
                if (it.duration > 0) durationMs = it.duration
            }
            delay(300)
        }
    }

    val currentTrack = visibleTracks.getOrNull(currentTrackIndex)
    val progress = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    // Handle hardware back button inside Now Playing
    BackHandler(enabled = showNowPlaying) {
        showNowPlaying = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Top Header (matches PulsePlay screenshot)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(listOf(BrandPurple, BrandCyan))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "PulsePlay",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "PulsePlay",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // + Import Music Gradient Pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(listOf(BrandPurple, BrandCyan)))
                        .clickable {
                            if (!hasPermission) {
                                permissionLauncher.launch(audioPermission)
                            } else {
                                tracks = AudioScanner.getLocalTracks(context)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Import Music",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Tab Content
            Box(modifier = Modifier.weight(1f)) {
                when (currentTab) {
                    AppTab.SONGS -> {
                        val filtered = visibleTracks.filter {
                            searchQuery.isBlank() ||
                                it.title.contains(searchQuery, ignoreCase = true) ||
                                it.artist.contains(searchQuery, ignoreCase = true)
                        }
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Search Bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(CardDark)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(50))
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.45f),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                androidx.compose.foundation.text.BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = LocalTextStyle.current.copy(
                                        color = Color.White,
                                        fontSize = 14.sp
                                    ),
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { inner ->
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                "Search songs, artists...",
                                                color = Color.White.copy(alpha = 0.4f),
                                                fontSize = 14.sp
                                            )
                                        }
                                        inner()
                                    }
                                )
                            }

                            // LIBRARY (N) + Play All
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "LIBRARY (${filtered.size})",
                                    color = Color.White.copy(alpha = 0.55f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.sp
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .clickable {
                                            if (visibleTracks.isNotEmpty()) {
                                                currentTrackIndex = 0
                                                mediaController?.seekTo(0, 0L)
                                                mediaController?.play()
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "Play All",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            TrackList(
                                tracks = filtered,
                                currentTrackId = currentTrack?.id,
                                isPlaying = isPlaying,
                                favoriteIds = favoriteIds,
                                onTrackClick = { track ->
                                    val idx = visibleTracks.indexOfFirst { it.id == track.id }
                                    if (idx >= 0) {
                                        currentTrackIndex = idx
                                        mediaController?.seekTo(idx, 0L)
                                        mediaController?.play()
                                    }
                                },
                                onToggleFavorite = { id ->
                                    favoriteIds = if (id in favoriteIds) favoriteIds - id else favoriteIds + id
                                },
                                onDelete = { id ->
                                    hiddenIds = hiddenIds + id
                                }
                            )
                        }
                    }

                    AppTab.FAVORITES -> {
                        val favs = visibleTracks.filter { it.id in favoriteIds }
                        Column(modifier = Modifier.fillMaxSize()) {
                            Text(
                                text = "FAVORITES (${favs.size})",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                            if (favs.isEmpty()) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "Tap the heart on any song to add it here.",
                                        color = Color.White.copy(alpha = 0.45f),
                                        fontSize = 14.sp
                                    )
                                }
                            } else {
                                TrackList(
                                    tracks = favs,
                                    currentTrackId = currentTrack?.id,
                                    isPlaying = isPlaying,
                                    favoriteIds = favoriteIds,
                                    onTrackClick = { track ->
                                        val idx = visibleTracks.indexOfFirst { it.id == track.id }
                                        if (idx >= 0) {
                                            currentTrackIndex = idx
                                            mediaController?.seekTo(idx, 0L)
                                            mediaController?.play()
                                        }
                                    },
                                    onToggleFavorite = { id ->
                                        favoriteIds = if (id in favoriteIds) favoriteIds - id else favoriteIds + id
                                    },
                                    onDelete = { id ->
                                        hiddenIds = hiddenIds + id
                                    }
                                )
                            }
                        }
                    }

                    AppTab.PLAYLISTS -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                        ) {
                            Text(
                                text = "PLAYLISTS",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.sp,
                                modifier = Modifier.padding(bottom = 14.dp)
                            )
                            PlaylistCard(
                                title = "All Local Tracks",
                                subtitle = "${visibleTracks.size} songs • Offline",
                                gradient = TileGradients[1],
                                onClick = { currentTab = AppTab.SONGS }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            PlaylistCard(
                                title = "Favorites",
                                subtitle = "${favoriteIds.size} songs • Loved",
                                gradient = TileGradients[0],
                                onClick = { currentTab = AppTab.FAVORITES }
                            )
                        }
                    }

                    AppTab.EQUALIZER -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(20.dp)
                        ) {
                            Text(
                                text = "5-BAND EQUALIZER",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.sp
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            eqLabels.forEachIndexed { idx, label ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = label,
                                        color = Color.White.copy(alpha = 0.7f),
                                        fontSize = 12.sp,
                                        modifier = Modifier.width(56.dp)
                                    )
                                    Slider(
                                        value = eqBands[idx],
                                        onValueChange = { eqBands[idx] = it },
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(
                                            thumbColor = Color.White,
                                            activeTrackColor = BrandCyan,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Floating Mini-Player (docked above bottom nav)
            if (currentTrack != null) {
                MiniPlayerBar(
                    track = currentTrack,
                    isPlaying = isPlaying,
                    progress = progress,
                    onClick = { showNowPlaying = true },
                    onPlayPause = {
                        mediaController?.let { if (it.isPlaying) it.pause() else it.play() }
                    }
                )
            }

            // Bottom 4-Tab Navigation Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0A0A0F))
                    .border(width = 0.5.dp, color = BorderSubtle)
                    .navigationBarsPadding()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppTab.entries.forEach { tab ->
                    val selected = tab == currentTab
                    Column(
                        modifier = Modifier
                            .clickable { currentTab = tab }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = if (selected) Color.White else Color.White.copy(alpha = 0.45f),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tab.label,
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.45f),
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        // Full Now Playing Overlay
        AnimatedVisibility(
            visible = showNowPlaying && currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it })
        ) {
            if (currentTrack != null) {
                NowPlayingScreen(
                    track = currentTrack,
                    isPlaying = isPlaying,
                    isFavorite = currentTrack.id in favoriteIds,
                    progress = progress,
                    currentPositionMs = currentPositionMs,
                    durationMs = durationMs,
                    isShuffle = isShuffle,
                    repeatMode = repeatMode,
                    onClose = { showNowPlaying = false },
                    onToggleFavorite = {
                        favoriteIds = if (currentTrack.id in favoriteIds) {
                            favoriteIds - currentTrack.id
                        } else {
                            favoriteIds + currentTrack.id
                        }
                    },
                    onSeek = { ratio ->
                        val ms = (ratio * durationMs).toLong()
                        currentPositionMs = ms
                        mediaController?.seekTo(ms)
                    },
                    onPlayPause = {
                        mediaController?.let { if (it.isPlaying) it.pause() else it.play() }
                    },
                    onPrev = { mediaController?.seekToPreviousMediaItem() },
                    onNext = { mediaController?.seekToNextMediaItem() },
                    onToggleShuffle = {
                        isShuffle = !isShuffle
                        mediaController?.shuffleModeEnabled = isShuffle
                    },
                    onToggleRepeat = {
                        repeatMode = if (repeatMode == Player.REPEAT_MODE_ALL) {
                            Player.REPEAT_MODE_ONE
                        } else {
                            Player.REPEAT_MODE_ALL
                        }
                        mediaController?.repeatMode = repeatMode
                    }
                )
            }
        }
    }
}

@Composable
fun TrackList(
    tracks: List<AudioTrack>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    favoriteIds: Set<Long>,
    onTrackClick: (AudioTrack) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onDelete: (Long) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { _, track ->
            val isCurrent = track.id == currentTrackId
            val isFav = track.id in favoriteIds
            val gradient = TileGradients[abs(track.title.hashCode()) % TileGradients.size]
            val initial = track.title.firstOrNull()?.uppercase() ?: "♪"

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isCurrent) Color(0xFF1A192D) else CardDark)
                    .border(
                        width = if (isCurrent) 1.dp else 0.5.dp,
                        color = if (isCurrent) BrandPurple.copy(alpha = 0.65f) else BorderSubtle,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable { onTrackClick(track) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Colorful Letter Gradient Tile
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Brush.linearGradient(gradient)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initial,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = if (isCurrent) Color(0xFF9E8CFF) else Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Local Audio • Offline File",
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = { onToggleFavorite(track.id) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFav) AccentPink else Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.size(19.dp)
                    )
                }

                IconButton(
                    onClick = { onDelete(track.id) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = "Hide",
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun PlaylistCard(
    title: String,
    subtitle: String,
    gradient: List<Color>,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Brush.linearGradient(gradient)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = Color.White)
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(subtitle, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
        }
    }
}

@Composable
fun MiniPlayerBar(
    track: AudioTrack,
    isPlaying: Boolean,
    progress: Float,
    onClick: () -> Unit,
    onPlayPause: () -> Unit
) {
    val gradient = TileGradients[abs(track.title.hashCode()) % TileGradients.size]
    val initial = track.title.firstOrNull()?.uppercase() ?: "♪"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF151521))
            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(22.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(gradient)),
                contentAlignment = Alignment.Center
            ) {
                Text(initial, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Local Audio • Offline File",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(BrandPurple, BrandCyan)))
                    .clickable { onPlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Bottom thin progress bar
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(progress)
                .height(2.5.dp)
                .background(Brush.horizontalGradient(listOf(BrandPurple, BrandCyan)))
        )
    }
}

@Composable
fun NowPlayingScreen(
    track: AudioTrack,
    isPlaying: Boolean,
    isFavorite: Boolean,
    progress: Float,
    currentPositionMs: Long,
    durationMs: Long,
    isShuffle: Boolean,
    repeatMode: Int,
    onClose: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSeek: (Float) -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0C0A0F))
    ) {
        // Warm Ambient Backdrop Glow (matching screenshot)
        Box(
            modifier = Modifier
                .size(380.dp)
                .align(Alignment.TopCenter)
                .offset(y = (-40).dp)
                .blur(130.dp)
                .background(
                    Brush.radialGradient(
                        listOf(WarmOrange.copy(alpha = 0.35f), Color.Transparent)
                    ),
                    shape = CircleShape
                )
        )
        Box(
            modifier = Modifier
                .size(320.dp)
                .align(Alignment.BottomCenter)
                .offset(y = (-60).dp)
                .blur(130.dp)
                .background(
                    Brush.radialGradient(
                        listOf(WarmPink.copy(alpha = 0.25f), Color.Transparent)
                    ),
                    shape = CircleShape
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "NOW PLAYING",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp,
                        letterSpacing = 2.sp
                    )
                    Text(
                        text = "Local Library",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = "Add",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(34.dp))

            // Large Rounded-Square Warm Gradient Album Card
            Box(
                modifier = Modifier
                    .size(285.dp)
                    .clip(RoundedCornerShape(34.dp))
                    .background(Brush.linearGradient(listOf(WarmOrange, WarmPink))),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(195.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.size(64.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            // Orange-to-Pink Spectrum Visualizer
            SpectrumVisualizer(
                isPlaying = isPlaying,
                accentStart = WarmOrange,
                accentEnd = WarmPink,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Track Info + Heart
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Local Audio • Offline File",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 13.sp
                    )
                }

                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFavorite) AccentPink else Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Progress Slider
            Slider(
                value = progress,
                onValueChange = onSeek,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatTime(currentPositionMs), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                Text(formatTime(durationMs), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Main Transport Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (isShuffle) BrandCyan else Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(onClick = onPrev) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(BrandPurple, BrandCyan)))
                        .clickable { onPlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
                IconButton(onClick = onToggleRepeat) {
                    Icon(
                        imageVector = if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Repeat",
                        tint = BrandCyan,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Bottom Glass Pill Actions (Timer, Lyrics, Queue)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                GlassActionPill(icon = Icons.Rounded.DarkMode, label = "Timer") {}
                GlassActionPill(icon = Icons.Rounded.Subject, label = "Lyrics") {}
                GlassActionPill(icon = Icons.Rounded.QueueMusic, label = "Queue", onClick = onClose)
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
fun GlassActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White.copy(alpha = 0.8f),
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

@Composable
fun SpectrumVisualizer(
    isPlaying: Boolean,
    accentStart: Color,
    accentEnd: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "visualizer")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Canvas(modifier = modifier) {
        val barCount = 30
        val totalGap = size.width * 0.45f
        val barWidth = (size.width - totalGap) / barCount
        val gapWidth = totalGap / (barCount - 1)
        val brush = Brush.horizontalGradient(listOf(accentStart, accentEnd))

        for (i in 0 until barCount) {
            val wave = if (isPlaying) {
                (sin(phase + i * 0.55f) * 0.5f + 0.5f) * 0.82f + 0.18f
            } else {
                0.18f
            }
            val barHeight = size.height * wave
            val x = i * (barWidth + gapWidth)
            val y = (size.height - barHeight) / 2f

            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
