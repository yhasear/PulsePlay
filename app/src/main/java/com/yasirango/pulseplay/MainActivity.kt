package com.yasirango.pulseplay

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.media.audiofx.Equalizer
import android.net.Uri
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

enum class SortMode(val label: String) {
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    NEWEST("Newest"),
    OLDEST("Oldest")
}

private val BgObsidian = Color(0xFF0A0A0F)
private val CardDark = Color(0xFF12121A)
private val BorderSubtle = Color.White.copy(alpha = 0.08f)
private val BrandPurple = Color(0xFF7B61FF)
private val BrandCyan = Color(0xFF28D8E6)
private val AccentPink = Color(0xFFFF5F7E)
private val WarmOrange = Color(0xFFFF981A)
private val WarmPink = Color(0xFFFA4E88)
private val GlassHighlightText = Color(0xFF7CEEF7)

// Original vibrant PulsePlay gradients
private val TileGradients = listOf(
    listOf(Color(0xFFFF981A), Color(0xFFFA4E88)), // Orange-Pink
    listOf(Color(0xFF5E60CE), Color(0xFF4EA8DE)), // Blue-Indigo
    listOf(Color(0xFFC77DFF), Color(0xFF7B2CBF)), // Purple
    listOf(Color(0xFF2EC4B6), Color(0xFF009688)), // Teal
    listOf(Color(0xFF6C63FF), Color(0xFF3A86FF)), // Bright Blue-Purple
    listOf(Color(0xFF56CFE1), Color(0xFF5E60CE))  // Cyan-Purple
)

@OptIn(ExperimentalMaterial3Api::class)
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
    var playlists by remember { mutableStateOf(mapOf("Chill Vibes" to setOf<Long>())) }
    var selectedPlaylist by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(SortMode.NAME_ASC) }
    var showSortMenu by remember { mutableStateOf(false) }

    var currentTab by remember { mutableStateOf(AppTab.SONGS) }
    var showNowPlaying by remember { mutableStateOf(false) }

    // Dialog / Sheet States
    var showTimerSheet by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var playlistToRename by remember { mutableStateOf<String?>(null) }
    var renamePlaylistInput by remember { mutableStateOf("") }
    var playlistToDelete by remember { mutableStateOf<String?>(null) }

    // Sleep Timer state (in seconds remaining)
    var sleepTimerRemainingSec by remember { mutableIntStateOf(0) }

    var currentTrackIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isShuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_ALL) }
    var mediaController by remember { mutableStateOf<MediaController?>(null) }

    // Equalizer state
    var eqEnabled by remember { mutableStateOf(true) }
    val eqBands = remember { mutableStateListOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f) }
    val eqLabels = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
    val systemEqualizer = remember {
        runCatching {
            Equalizer(0, 0).apply { enabled = true }
        }.getOrNull()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    // Real File Picker for "+ Import Music"
    val importAudioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val imported = uris.mapIndexed { i, uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val fileName = uri.lastPathSegment?.substringAfterLast("/") ?: "Imported Track ${i + 1}"
                AudioTrack(
                    id = System.currentTimeMillis() + i,
                    title = fileName.substringBeforeLast("."),
                    artist = "Imported Audio",
                    durationMs = 0L,
                    uri = uri
                )
            }
            tracks = (imported + tracks).distinctBy { it.uri }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(audioPermission)
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission && tracks.isEmpty()) {
            tracks = AudioScanner.getLocalTracks(context)
        }
    }

    // Apply EQ band changes safely
    LaunchedEffect(eqEnabled, eqBands.toList()) {
        systemEqualizer?.let { eq ->
            runCatching {
                eq.enabled = eqEnabled
                val range = eq.bandLevelRange
                val minLevel = range[0]
                val maxLevel = range[1]
                val numBands = eq.numberOfBands.toInt().coerceAtMost(5)
                for (i in 0 until numBands) {
                    val level = (minLevel + (maxLevel - minLevel) * eqBands[i]).toInt().toShort()
                    eq.setBandLevel(i.toShort(), level)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { systemEqualizer?.release() }
    }

    // Sleep timer countdown
    LaunchedEffect(sleepTimerRemainingSec, isPlaying) {
        if (sleepTimerRemainingSec > 0) {
            delay(1000)
            sleepTimerRemainingSec -= 1
            if (sleepTimerRemainingSec == 0) {
                mediaController?.pause()
            }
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

    val visibleTracks = remember(tracks, hiddenIds) {
        tracks.filter { it.id !in hiddenIds }
    }

    LaunchedEffect(visibleTracks, mediaController) {
        val controller = mediaController ?: return@LaunchedEffect
        if (visibleTracks.isNotEmpty() && controller.mediaItemCount != visibleTracks.size) {
            val currentIdx = controller.currentMediaItemIndex.coerceAtLeast(0)
            val currentPos = controller.currentPosition.coerceAtLeast(0L)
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
            controller.setMediaItems(mediaItems, currentIdx.coerceAtMost(mediaItems.lastIndex), currentPos)
            controller.prepare()
            durationMs = visibleTracks.getOrNull(currentIdx)?.durationMs ?: 0L
        }
    }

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

    BackHandler(enabled = showNowPlaying) { showNowPlaying = false }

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
            // Top Header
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
                            .background(Brush.linearGradient(listOf(BrandPurple, BrandCyan))),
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

                // + Import Music Button (Opens real Android Audio Picker)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(listOf(BrandPurple, BrandCyan)))
                        .clickable {
                            importAudioLauncher.launch(arrayOf("audio/*"))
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
                        val filtered = visibleTracks
                            .filter {
                                searchQuery.isBlank() ||
                                    it.title.contains(searchQuery, ignoreCase = true) ||
                                    it.artist.contains(searchQuery, ignoreCase = true)
                            }
                            .let { list ->
                                when (sortMode) {
                                    SortMode.NAME_ASC -> list.sortedBy { it.title.lowercase() }
                                    SortMode.NAME_DESC -> list.sortedByDescending { it.title.lowercase() }
                                    SortMode.NEWEST -> list.sortedByDescending { it.id }
                                    SortMode.OLDEST -> list.sortedBy { it.id }
                                }
                            }

                        Column(modifier = Modifier.fillMaxSize()) {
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
                                    textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 14.sp),
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { inner ->
                                        if (searchQuery.isEmpty()) {
                                            Text("Search songs, artists...", color = Color.White.copy(alpha = 0.4f), fontSize = 14.sp)
                                        }
                                        inner()
                                    }
                                )
                            }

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

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White.copy(alpha = 0.08f))
                                                .clickable { showSortMenu = true }
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    Icons.Rounded.Sort,
                                                    contentDescription = "Sort",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    sortMode.label,
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }

                                        DropdownMenu(
                                            expanded = showSortMenu,
                                            onDismissRequest = { showSortMenu = false },
                                            modifier = Modifier.background(Color(0xFF151521))
                                        ) {
                                            SortMode.entries.forEach { mode ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            mode.label,
                                                            color = if (mode == sortMode) BrandCyan else Color.White,
                                                            fontWeight = if (mode == sortMode) FontWeight.SemiBold else FontWeight.Normal
                                                        )
                                                    },
                                                    onClick = {
                                                        sortMode = mode
                                                        showSortMenu = false
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .clickable {
                                                if (filtered.isNotEmpty()) {
                                                    val idx = visibleTracks.indexOfFirst { it.id == filtered.first().id }.coerceAtLeast(0)
                                                    currentTrackIndex = idx
                                                    mediaController?.seekTo(idx, 0L)
                                                    mediaController?.play()
                                                }
                                            }
                                            .padding(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Text("Play All", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }

                            TrackList(
                                tracks = filtered,
                                currentTrackId = currentTrack?.id,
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
                                onDelete = { id -> hiddenIds = hiddenIds + id }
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
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("Tap the heart on any song to add it here.", color = Color.White.copy(alpha = 0.45f), fontSize = 14.sp)
                                }
                            } else {
                                TrackList(
                                    tracks = favs,
                                    currentTrackId = currentTrack?.id,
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
                                    onDelete = { id -> hiddenIds = hiddenIds + id }
                                )
                            }
                        }
                    }

                    AppTab.PLAYLISTS -> {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            if (selectedPlaylist != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clickable { selectedPlaylist = null }
                                        .padding(bottom = 12.dp)
                                ) {
                                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(selectedPlaylist!!, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                                val pIds = playlists[selectedPlaylist] ?: emptySet()
                                val pTracks = visibleTracks.filter { it.id in pIds }
                                if (pTracks.isEmpty()) {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text("Tap + on the Now Playing screen to add songs.", color = Color.White.copy(alpha = 0.5f))
                                    }
                                } else {
                                    TrackList(
                                        tracks = pTracks,
                                        currentTrackId = currentTrack?.id,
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
                                            playlists = playlists.toMutableMap().apply {
                                                this[selectedPlaylist!!] = pIds - id
                                            }
                                        }
                                    )
                                }
                            } else {
                                Text(
                                    text = "PLAYLISTS",
                                    color = Color.White.copy(alpha = 0.55f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.sp,
                                    modifier = Modifier.padding(bottom = 14.dp)
                                )
                                playlists.entries.forEachIndexed { idx, entry ->
                                    PlaylistCard(
                                        title = entry.key,
                                        subtitle = "${entry.value.size} songs",
                                        gradient = TileGradients[idx % TileGradients.size],
                                        onClick = { selectedPlaylist = entry.key },
                                        onEdit = {
                                            playlistToRename = entry.key
                                            renamePlaylistInput = entry.key
                                        },
                                        onDelete = {
                                            playlistToDelete = entry.key
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                            }
                        }
                    }

                    AppTab.EQUALIZER -> {
                        Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "5-BAND EQUALIZER",
                                    color = Color.White.copy(alpha = 0.55f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.sp
                                )
                                Switch(
                                    checked = eqEnabled,
                                    onCheckedChange = { eqEnabled = it },
                                    colors = SwitchDefaults.colors(checkedTrackColor = BrandCyan)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "Flat" to listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f),
                                    "Bass" to listOf(0.9f, 0.75f, 0.5f, 0.45f, 0.4f),
                                    "Vocal" to listOf(0.35f, 0.5f, 0.8f, 0.75f, 0.55f),
                                    "Rock" to listOf(0.8f, 0.6f, 0.45f, 0.7f, 0.85f)
                                ).forEach { (name, values) ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .clickable {
                                                values.forEachIndexed { i, v -> eqBands[i] = v }
                                            }
                                            .padding(horizontal = 14.dp, vertical = 7.dp)
                                    ) {
                                        Text(name, color = Color.White, fontSize = 12.sp)
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(22.dp))
                            eqLabels.forEachIndexed { idx, label ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(label, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.width(56.dp))
                                    Slider(
                                        value = eqBands[idx],
                                        onValueChange = { eqBands[idx] = it },
                                        enabled = eqEnabled,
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

            // Floating Mini-Player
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

            // Bottom Navigation Bar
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
                            .clickable { currentTab = tab; selectedPlaylist = null }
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
                    sleepTimerRemainingSec = sleepTimerRemainingSec,
                    onClose = { showNowPlaying = false },
                    onAddToPlaylist = { showAddToPlaylistDialog = true },
                    onOpenTimer = { showTimerSheet = true },
                    onOpenLyrics = { showLyricsSheet = true },
                    onOpenQueue = { showQueueSheet = true },
                    onToggleFavorite = {
                        favoriteIds = if (currentTrack.id in favoriteIds) favoriteIds - currentTrack.id else favoriteIds + currentTrack.id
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
                        repeatMode = if (repeatMode == Player.REPEAT_MODE_ALL) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_ALL
                        mediaController?.repeatMode = repeatMode
                    }
                )
            }
        }

        // Sleep Timer Sheet
        if (showTimerSheet) {
            ModalBottomSheet(
                onDismissRequest = { showTimerSheet = false },
                containerColor = Color(0xFF12121A),
                contentColor = Color.White
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("Sleep Timer", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(14.dp))
                    listOf("Off" to 0, "5 minutes" to 300, "15 minutes" to 900, "30 minutes" to 1800, "60 minutes" to 3600).forEach { (label, secs) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    sleepTimerRemainingSec = secs
                                    showTimerSheet = false
                                }
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, fontSize = 15.sp, color = Color.White)
                            if (sleepTimerRemainingSec > 0 && secs > 0 && abs(sleepTimerRemainingSec - secs) < 5) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = BrandCyan)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }

        // Lyrics Sheet
        if (showLyricsSheet && currentTrack != null) {
            ModalBottomSheet(
                onDismissRequest = { showLyricsSheet = false },
                containerColor = Color(0xFF12121A),
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(currentTrack.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(currentTrack.artist, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        "No embedded lyrics found for this local audio file.",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(30.dp))
                }
            }
        }

        // Queue Sheet
        if (showQueueSheet) {
            ModalBottomSheet(
                onDismissRequest = { showQueueSheet = false },
                containerColor = Color(0xFF12121A),
                contentColor = Color.White
            ) {
                Text(
                    "Up Next (${visibleTracks.size})",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    itemsIndexed(visibleTracks) { idx: Int, track: AudioTrack ->
                        val isCurrent = idx == currentTrackIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    currentTrackIndex = idx
                                    mediaController?.seekTo(idx, 0L)
                                    mediaController?.play()
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (isCurrent) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = if (isCurrent) BrandCyan else Color.White.copy(alpha = 0.5f)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.title, color = if (isCurrent) BrandCyan else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }

        // Add to Playlist Dialog
        if (showAddToPlaylistDialog && currentTrack != null) {
            AlertDialog(
                onDismissRequest = { showAddToPlaylistDialog = false },
                containerColor = Color(0xFF151521),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                title = { Text("Add to Playlist") },
                text = {
                    Column {
                        playlists.keys.forEach { name ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val existing = playlists[name] ?: emptySet()
                                        playlists = playlists.toMutableMap().apply {
                                            this[name] = existing + currentTrack.id
                                        }
                                        showAddToPlaylistDialog = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, tint = BrandCyan)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(name, fontSize = 15.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = newPlaylistName,
                            onValueChange = { newPlaylistName = it },
                            placeholder = { Text("New playlist name") },
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) {
                            playlists = playlists.toMutableMap().apply {
                                this[trimmed] = setOf(currentTrack.id)
                            }
                            newPlaylistName = ""
                            showAddToPlaylistDialog = false
                        }
                    }) {
                        Text("Create & Add", color = BrandCyan)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddToPlaylistDialog = false }) {
                        Text("Cancel", color = Color.White.copy(alpha = 0.7f))
                    }
                }
            )
        }

        // Rename Playlist Dialog
        if (playlistToRename != null) {
            AlertDialog(
                onDismissRequest = { playlistToRename = null },
                containerColor = Color(0xFF151521),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                title = { Text("Rename Playlist") },
                text = {
                    OutlinedTextField(
                        value = renamePlaylistInput,
                        onValueChange = { renamePlaylistInput = it },
                        placeholder = { Text("Playlist name") },
                        singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val oldName = playlistToRename!!
                        val newName = renamePlaylistInput.trim()
                        if (newName.isNotEmpty() && newName != oldName) {
                            val tracksInPlaylist = playlists[oldName] ?: emptySet()
                            playlists = playlists.toMutableMap().apply {
                                remove(oldName)
                                this[newName] = tracksInPlaylist
                            }
                            if (selectedPlaylist == oldName) selectedPlaylist = newName
                        }
                        playlistToRename = null
                    }) {
                        Text("Save", color = BrandCyan)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { playlistToRename = null }) {
                        Text("Cancel", color = Color.White.copy(alpha = 0.7f))
                    }
                }
            )
        }

        // Delete Playlist Confirmation Dialog
        if (playlistToDelete != null) {
            AlertDialog(
                onDismissRequest = { playlistToDelete = null },
                containerColor = Color(0xFF151521),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                title = { Text("Delete Playlist") },
                text = { Text("Delete \"${playlistToDelete}\"? Your songs will stay in your library.") },
                confirmButton = {
                    TextButton(onClick = {
                        val name = playlistToDelete!!
                        playlists = playlists.toMutableMap().apply { remove(name) }
                        if (selectedPlaylist == name) selectedPlaylist = null
                        playlistToDelete = null
                    }) {
                        Text("Delete", color = AccentPink)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { playlistToDelete = null }) {
                        Text("Cancel", color = Color.White.copy(alpha = 0.7f))
                    }
                }
            )
        }
    }
}

@Composable
fun TrackList(
    tracks: List<AudioTrack>,
    currentTrackId: Long?,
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
        itemsIndexed(
            items = tracks,
            key = { _: Int, t: AudioTrack -> t.id }
        ) { _: Int, track: AudioTrack ->
            val isCurrent = track.id == currentTrackId
            val isFav = track.id in favoriteIds
            val gradient = TileGradients[abs(track.title.hashCode()) % TileGradients.size]
            val initial = track.title.firstOrNull()?.uppercase() ?: "♪"

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (isCurrent) {
                            Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.14f),
                                    BrandCyan.copy(alpha = 0.08f)
                                )
                            )
                        } else {
                            Brush.linearGradient(listOf(CardDark, CardDark))
                        }
                    )
                    .border(
                        width = if (isCurrent) 1.dp else 0.5.dp,
                        color = if (isCurrent) Color.White.copy(alpha = 0.30f) else BorderSubtle,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable { onTrackClick(track) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Brush.linearGradient(gradient)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(initial, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = if (isCurrent) GlassHighlightText else Color.White,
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
                        maxLines = 1
                    )
                }

                IconButton(onClick = { onToggleFavorite(track.id) }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFav) AccentPink else Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.size(19.dp)
                    )
                }

                IconButton(onClick = { onDelete(track.id) }, modifier = Modifier.size(36.dp)) {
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
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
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
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
        }
        IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Rounded.Edit,
                contentDescription = "Rename Playlist",
                tint = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = "Delete Playlist",
                tint = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
fun MiniPlayerBar(track: AudioTrack, isPlaying: Boolean, progress: Float, onClick: () -> Unit, onPlayPause: () -> Unit) {
    val gradient = TileGradients[abs(track.title.hashCode()) % TileGradients.size]
    val initial = track.title.firstOrNull()?.uppercase() ?: "♪"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.14f),
                        BrandCyan.copy(alpha = 0.08f)
                    )
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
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
                Text(track.title, color = GlassHighlightText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Local Audio • Offline File", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, maxLines = 1)
            }
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape).background(Brush.linearGradient(listOf(BrandPurple, BrandCyan))).clickable { onPlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play/Pause", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }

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
    sleepTimerRemainingSec: Int,
    onClose: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenTimer: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSeek: (Float) -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0C0A0F))) {
        Box(
            modifier = Modifier
                .size(380.dp)
                .align(Alignment.TopCenter)
                .offset(y = (-40).dp)
                .blur(130.dp)
                .background(Brush.radialGradient(listOf(WarmOrange.copy(alpha = 0.35f), Color.Transparent)), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(320.dp)
                .align(Alignment.BottomCenter)
                .offset(y = (-60).dp)
                .blur(130.dp)
                .background(Brush.radialGradient(listOf(WarmPink.copy(alpha = 0.25f), Color.Transparent)), CircleShape)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("NOW PLAYING", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, letterSpacing = 2.sp)
                    Text("Local Library", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = onAddToPlaylist) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add to Playlist", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }

            Spacer(modifier = Modifier.height(34.dp))

            Box(
                modifier = Modifier.size(285.dp).clip(RoundedCornerShape(34.dp)).background(Brush.linearGradient(listOf(WarmOrange, WarmPink))),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier.size(195.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(64.dp))
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            SpectrumVisualizer(isPlaying = isPlaying, accentStart = WarmOrange, accentEnd = WarmPink, modifier = Modifier.fillMaxWidth().height(44.dp))

            Spacer(modifier = Modifier.height(24.dp))

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(3.dp))
                    Text("Local Audio • Offline File", color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (isFavorite) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFavorite) AccentPink else Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Slider(
                value = progress,
                onValueChange = onSeek,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.2f))
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(currentPositionMs), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                Text(formatTime(durationMs), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = if (isShuffle) BrandCyan else Color.White.copy(alpha = 0.75f), modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = onPrev) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Box(
                    modifier = Modifier.size(72.dp).clip(CircleShape).background(Brush.linearGradient(listOf(BrandPurple, BrandCyan))).clickable { onPlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play/Pause", tint = Color.White, modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                IconButton(onClick = onToggleRepeat) {
                    Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, contentDescription = "Repeat", tint = BrandCyan, modifier = Modifier.size(24.dp))
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                val timerLabel = if (sleepTimerRemainingSec > 0) "${sleepTimerRemainingSec / 60}m" else "Timer"
                GlassActionPill(icon = Icons.Rounded.DarkMode, label = timerLabel, onClick = onOpenTimer)
                GlassActionPill(icon = Icons.Rounded.Subject, label = "Lyrics", onClick = onOpenLyrics)
                GlassActionPill(icon = Icons.Rounded.QueueMusic, label = "Queue", onClick = onOpenQueue)
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
fun GlassActionPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

@Composable
fun SpectrumVisualizer(isPlaying: Boolean, accentStart: Color, accentEnd: Color, modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "visualizer")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(animation = tween(1200, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "phase"
    )

    Canvas(modifier = modifier) {
        val barCount = 30
        val totalGap = size.width * 0.45f
        val barWidth = (size.width - totalGap) / barCount
        val gapWidth = totalGap / (barCount - 1)
        val brush = Brush.horizontalGradient(listOf(accentStart, accentEnd))

        for (i in 0 until barCount) {
            val wave = if (isPlaying) (sin(phase + i * 0.55f) * 0.5f + 0.5f) * 0.82f + 0.18f else 0.18f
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
