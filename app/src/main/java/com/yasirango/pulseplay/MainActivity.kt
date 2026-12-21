package com.yasirango.pulseplay

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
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
    var currentTrackIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showLibrary by remember { mutableStateOf(false) }
    var mediaController by remember { mutableStateOf<MediaController?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    // Ask for permission on first launch
    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(audioPermission)
        }
    }

    // Scan local audio files when permission is granted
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

        onDispose {
            MediaController.releaseFuture(controllerFuture)
        }
    }

    // Load scanned tracks into ExoPlayer playlist
    LaunchedEffect(tracks, mediaController) {
        val controller = mediaController ?: return@LaunchedEffect
        if (tracks.isNotEmpty() && controller.mediaItemCount == 0) {
            val mediaItems = tracks.map { track ->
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
            durationMs = tracks.first().durationMs
        }
    }

    // Update timeline progress every 300ms
    LaunchedEffect(isPlaying, mediaController) {
        while (true) {
            mediaController?.let {
                currentPositionMs = it.currentPosition.coerceAtLeast(0L)
                if (it.duration > 0) durationMs = it.duration
            }
            delay(300)
        }
    }

    val currentTrack = tracks.getOrNull(currentTrackIndex)
    val progress = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    val obsidianBg = Color(0xFF070709)
    val accentCyan = Color(0xFF00E5FF)
    val accentViolet = Color(0xFF7C4DFF)
    val glassSurface = Color.White.copy(alpha = 0.06f)
    val glassBorder = Color.White.copy(alpha = 0.12f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(obsidianBg)
    ) {
        // Ambient Flagship Glow Backdrop
        Box(
            modifier = Modifier
                .size(340.dp)
                .align(Alignment.TopCenter)
                .offset(y = 60.dp)
                .blur(120.dp)
                .background(
                    Brush.radialGradient(
                        listOf(accentViolet.copy(alpha = 0.45f), Color.Transparent)
                    ),
                    shape = CircleShape
                )
        )
        Box(
            modifier = Modifier
                .size(280.dp)
                .align(Alignment.CenterEnd)
                .offset(x = 60.dp, y = (-40).dp)
                .blur(110.dp)
                .background(
                    Brush.radialGradient(
                        listOf(accentCyan.copy(alpha = 0.28f), Color.Transparent)
                    ),
                    shape = CircleShape
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { showLibrary = true },
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(glassSurface)
                        .border(1.dp, glassBorder, CircleShape)
                ) {
                    Icon(
                        Icons.Rounded.QueueMusic,
                        contentDescription = "Library",
                        tint = Color.White
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "PULSEPLAY",
                        color = accentCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp
                    )
                    Text(
                        text = if (tracks.isNotEmpty()) "${tracks.size} Songs Found" else "Now Playing",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                }

                IconButton(
                    onClick = {
                        if (!hasPermission) {
                            permissionLauncher.launch(audioPermission)
                        } else {
                            tracks = AudioScanner.getLocalTracks(context)
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(glassSurface)
                        .border(1.dp, glassBorder, CircleShape)
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = "Rescan",
                        tint = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(36.dp))

            // Glassmorphic Album Art Card
            Box(
                modifier = Modifier
                    .size(290.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF1A1B2E), Color(0xFF0E0F1A))
                        )
                    )
                    .border(
                        1.dp,
                        Brush.linearGradient(
                            listOf(Color.White.copy(alpha = 0.25f), Color.White.copy(alpha = 0.04f))
                        ),
                        RoundedCornerShape(32.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = accentCyan.copy(alpha = 0.85f),
                    modifier = Modifier.size(96.dp)
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Live Spectrum Visualizer
            SpectrumVisualizer(
                isPlaying = isPlaying,
                accentStart = accentCyan,
                accentEnd = accentViolet,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(horizontal = 8.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Track Info
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentTrack?.title ?: if (hasPermission) "No Songs Found" else "Grant Audio Permission",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = currentTrack?.artist ?: "Tap Library to browse your music",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = { showLibrary = true }) {
                    Icon(
                        Icons.Rounded.LibraryMusic,
                        contentDescription = "Open Library",
                        tint = Color.White.copy(alpha = 0.8f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Progress Slider
            Slider(
                value = progress,
                onValueChange = { newValue ->
                    val seekMs = (newValue * durationMs).toLong()
                    currentPositionMs = seekMs
                    mediaController?.seekTo(seekMs)
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = accentCyan,
                    inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatTime(currentPositionMs), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                Text(formatTime(durationMs), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
            }

            Spacer(modifier = Modifier.weight(1f))

            // Transport Controls Glass Pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(40.dp))
                    .background(glassSurface)
                    .border(1.dp, glassBorder, RoundedCornerShape(40.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier
                        .size(22.dp)
                        .clickable {
                            mediaController?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
                        }
                )
                Icon(
                    Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    tint = Color.White,
                    modifier = Modifier
                        .size(34.dp)
                        .clickable { mediaController?.seekToPreviousMediaItem() }
                )

                // Play / Pause Button
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(accentCyan, accentViolet)))
                        .clickable {
                            mediaController?.let {
                                if (it.isPlaying) it.pause() else it.play()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = Color.Black,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = Color.White,
                    modifier = Modifier
                        .size(34.dp)
                        .clickable { mediaController?.seekToNextMediaItem() }
                )
                Icon(
                    Icons.Rounded.Repeat,
                    contentDescription = "Repeat",
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier
                        .size(22.dp)
                        .clickable {
                            mediaController?.let {
                                it.repeatMode = if (it.repeatMode == Player.REPEAT_MODE_ALL) {
                                    Player.REPEAT_MODE_ONE
                                } else {
                                    Player.REPEAT_MODE_ALL
                                }
                            }
                        }
                )
            }
        }

        // Library Bottom Sheet
        if (showLibrary) {
            ModalBottomSheet(
                onDismissRequest = { showLibrary = false },
                containerColor = Color(0xFF0E0F14),
                contentColor = Color.White
            ) {
                Text(
                    text = "Your Library (${tracks.size})",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
                if (tracks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (hasPermission) "No music files found on device." else "Please allow audio permission to load songs.",
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                    ) {
                        itemsIndexed(tracks) { index, track ->
                            val isCurrent = index == currentTrackIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        currentTrackIndex = index
                                        mediaController?.seekTo(index, 0L)
                                        mediaController?.play()
                                        showLibrary = false
                                    }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isCurrent && isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = if (isCurrent) accentCyan else Color.White.copy(alpha = 0.5f),
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        color = if (isCurrent) accentCyan else Color.White,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        color = Color.White.copy(alpha = 0.55f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = formatTime(track.durationMs),
                                    color = Color.White.copy(alpha = 0.45f),
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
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
        val barCount = 28
        val totalGap = size.width * 0.42f
        val barWidth = (size.width - totalGap) / barCount
        val gapWidth = totalGap / (barCount - 1)
        val brush = Brush.horizontalGradient(listOf(accentStart, accentEnd))

        for (i in 0 until barCount) {
            val wave = if (isPlaying) {
                (sin(phase + i * 0.55f) * 0.5f + 0.5f) * 0.85f + 0.15f
            } else {
                0.15f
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
