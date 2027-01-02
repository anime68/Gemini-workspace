package com.donghua.cutstudio.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.gestures.detectDragGestures
import android.media.MediaMetadataRetriever
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.net.Uri
import android.view.LayoutInflater
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.donghua.cutstudio.R
import androidx.compose.ui.graphics.Brush
import com.donghua.cutstudio.data.model.*
import com.donghua.cutstudio.engine.PreviewFxMapper
import com.donghua.cutstudio.engine.DevicePerf
import com.donghua.cutstudio.engine.DeviceTier
import com.donghua.cutstudio.engine.FFmpegEngine
import com.donghua.cutstudio.engine.ThumbnailCache
import com.donghua.cutstudio.engine.WaveformCache
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.theme.StudioColors
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun EditorScreen(
    vm: EditorViewModel,
    project: ProjectDocument,
    onBack: () -> Unit,
    onOpenRelink: () -> Unit,
    onAddVideo: () -> Unit,
    onAddOverlay: () -> Unit,
    onAddAudio: (String) -> Unit,
    onImportSrt: () -> Unit = {},
    onExportSrt: () -> Unit = {},
    onReplaceVideo: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val deviceTier = remember(context) { DevicePerf.detectTier(context) }
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val halfScreenDp = screenWidthDp / 2f

    val playheadMs by vm.playheadMs.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val selected by vm.selected.collectAsState()
    val zoom by vm.timelineZoom.collectAsState()
    val exportState by vm.exportState.collectAsState()
    val lastSaved by vm.lastSavedLabel.collectAsState()

    var showExportSheet by remember { mutableStateOf(false) }
    var showAddTextDialog by remember { mutableStateOf(false) }
    var showEditTextDialog by remember { mutableStateOf(false) }
    var showCropDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAdjustDialog by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var showEffectDialog by remember { mutableStateOf(false) }
    var showAnimDialog by remember { mutableStateOf(false) }
    var showTransitionDialog by remember { mutableStateOf(false) }
    var showVolumeDialog by remember { mutableStateOf(false) }
    var showKeyframeDialog by remember { mutableStateOf(false) }
    var showAudioTypeMenu by remember { mutableStateOf(false) }
    var showOverlayAnimDialog by remember { mutableStateOf(false) }
    var showMaskDialog by remember { mutableStateOf(false) }
    var showBlendDialog by remember { mutableStateOf(false) }
    val videoLocked by vm.trackVideoLocked.collectAsState()
    val audioMutedAll by vm.trackAudioMuted.collectAsState()
    val textHidden by vm.trackTextHidden.collectAsState()
    val multiSelectMode by vm.multiSelectMode.collectAsState()
    val selectedVideoIds by vm.selectedVideoIds.collectAsState()
    val isFullscreen by vm.fullscreenPreview.collectAsState()
    val showGuides by vm.showGuides.collectAsState()
    val snapCenterX by vm.snapCenterX.collectAsState()
    val snapCenterY by vm.snapCenterY.collectAsState()
    val snapEnabled by vm.snapEnabled.collectAsState()
    val beforeAfterActive by vm.beforeAfterActive.collectAsState()
    val defaultCropTop by vm.defaultCropTop.collectAsState()
    val defaultCropBottom by vm.defaultCropBottom.collectAsState()
    val undoHistoryCount by vm.undoHistoryCount.collectAsState()
    val proxyBusy by vm.proxyBusy.collectAsState()
    var showSearchDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAudioFxDialog by remember { mutableStateOf(false) }
    var timelineExpanded by remember { mutableStateOf(false) }
    var adjustGroup by remember { mutableStateOf(0) } // 0=Basic, 1=Light, 2=Color, 3=Detail
    var activeDockedPanel by remember { mutableStateOf<String?>(null) }
    val statusMsg by vm.statusMessage.collectAsState()
    val haptic = LocalHapticFeedback.current
    var prevSnapX by remember { mutableStateOf(false) }
    var prevSnapY by remember { mutableStateOf(false) }
    LaunchedEffect(snapCenterX, snapCenterY) {
        if ((snapCenterX && !prevSnapX) || (snapCenterY && !prevSnapY)) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        prevSnapX = snapCenterX
        prevSnapY = snapCenterY
    }
    LaunchedEffect(selected, activeDockedPanel) {
        vm.clearCenterSnapGuides()
    }

    val activeVideoClip = remember(project.videoClips, playheadMs) {
        project.videoClips.firstOrNull { playheadMs in it.timelineStartMs until (it.timelineStartMs + it.durationMs) }
            ?: project.videoClips.firstOrNull()
    }
    val activeVideoUri = remember(activeVideoClip?.assetId, project.assets) {
        project.assetById(activeVideoClip?.assetId)?.playableUri
    }
    val activeOverlays = remember(project.overlayClips, playheadMs) {
        project.overlayClips.filter { playheadMs in it.startMs until (it.startMs + it.durationMs) }
    }
    val activeTexts = remember(project.textClips, playheadMs) {
        project.textClips.filter { playheadMs in it.startMs until (it.startMs + it.durationMs) }
    }

    // Live ExoPlayer preview (muted source video, hardware-friendly CLOSEST_SYNC scrubbing)
    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            setSeekParameters(SeekParameters.CLOSEST_SYNC)
        }
    }
    // Live Voice-Over preview player (plays linked VO synced to timeline!)
    val voPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            volume = 1f
            setSeekParameters(SeekParameters.CLOSEST_SYNC)
        }
    }
    // Live BGM preview player (auto-ducks under VO in real time!)
    val bgmPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            volume = 0.14f
            setSeekParameters(SeekParameters.CLOSEST_SYNC)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            exoPlayer.release()
            voPlayer.release()
            bgmPlayer.release()
        }
    }

    val activeVoClip = remember(project.audioClips, playheadMs) {
        project.audioClips.firstOrNull {
            it.trackType == "vo" && !it.muted && playheadMs in it.startMs until (it.startMs + it.durationMs)
        }
    }
    val activeVoUri = remember(activeVoClip?.assetId, project.assets) {
        project.assetById(activeVoClip?.assetId)?.playableUri
    }
    val activeBgmClip = remember(project.audioClips, playheadMs) {
        project.audioClips.firstOrNull {
            it.trackType == "bgm" && !it.muted && playheadMs in it.startMs until (it.startMs + it.durationMs)
        }
    }
    val activeBgmUri = remember(activeBgmClip?.assetId, project.assets) {
        project.assetById(activeBgmClip?.assetId)?.playableUri
    }

    LaunchedEffect(activeVideoUri) {
        if (!activeVideoUri.isNullOrBlank()) {
            val currentTag = exoPlayer.currentMediaItem?.mediaId
            if (currentTag != activeVideoUri) {
                exoPlayer.setMediaItem(MediaItem.Builder().setUri(Uri.parse(activeVideoUri)).setMediaId(activeVideoUri).build())
                exoPlayer.prepare()
            }
        }
    }

    LaunchedEffect(activeVoUri) {
        if (!activeVoUri.isNullOrBlank()) {
            val currentTag = voPlayer.currentMediaItem?.mediaId
            if (currentTag != activeVoUri) {
                voPlayer.setMediaItem(MediaItem.Builder().setUri(Uri.parse(activeVoUri)).setMediaId(activeVoUri).build())
                voPlayer.prepare()
            }
        }
    }

    LaunchedEffect(activeBgmUri) {
        if (!activeBgmUri.isNullOrBlank()) {
            val currentTag = bgmPlayer.currentMediaItem?.mediaId
            if (currentTag != activeBgmUri) {
                bgmPlayer.setMediaItem(MediaItem.Builder().setUri(Uri.parse(activeBgmUri)).setMediaId(activeBgmUri).build())
                bgmPlayer.prepare()
            }
        }
    }

    LaunchedEffect(audioMutedAll, activeVoClip?.volume, activeBgmClip?.volume, activeBgmClip?.autoDuck, activeVoClip != null) {
        voPlayer.volume = if (audioMutedAll) 0f else (activeVoClip?.volume ?: 1f).coerceIn(0f, 1.5f)
        val rawBgm = (activeBgmClip?.volume ?: 0.14f).coerceIn(0f, 1.5f)
        val duckMult = if (activeBgmClip?.autoDuck == true && activeVoClip != null) 0.42f else 1.0f
        bgmPlayer.volume = if (audioMutedAll) 0f else rawBgm * duckMult
    }

    // STILL shot instant Bitmap frame (ZERO ExoPlayer seek lag!)
    val isCurrentStill = activeVideoClip?.shotType == "still"
    var activeStillBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(activeVideoUri, activeVideoClip?.id, isCurrentStill) {
        val clip = activeVideoClip
        if (!isCurrentStill || clip == null || activeVideoUri.isNullOrBlank()) {
            activeStillBitmap = null
            return@LaunchedEffect
        }
        ThumbnailCache.getCachedStill(activeVideoUri, clip.sourceInMs)?.let {
            activeStillBitmap = it
            return@LaunchedEffect
        }
        activeStillBitmap = ThumbnailCache.loadStillFrame(context, activeVideoUri, clip.sourceInMs)
    }

    // Only seek ExoPlayer on shot changes or large drifts during MOVING shots (fixes stutter!)
    LaunchedEffect(activeVideoClip?.id, isCurrentStill, isPlaying) {
        val clip = activeVideoClip ?: return@LaunchedEffect
        if (isCurrentStill) {
            exoPlayer.playWhenReady = false
            return@LaunchedEffect
        }
        exoPlayer.playbackParameters = PlaybackParameters(clip.speed.coerceIn(0.25f, 4.0f))
        val offset = (vm.playheadMs.value - clip.timelineStartMs).coerceAtLeast(0L)
        val targetSrcMs = clip.sourceInMs + (offset * clip.speed).toLong()
        if (kotlin.math.abs(exoPlayer.currentPosition - targetSrcMs) > 450L) {
            exoPlayer.seekTo(targetSrcMs)
        }
        exoPlayer.playWhenReady = isPlaying
    }

    // Scrub sync when paused
    LaunchedEffect(playheadMs, isPlaying) {
        if (!isPlaying) {
            val clip = activeVideoClip
            if (clip != null && !isCurrentStill) {
                val offset = (playheadMs - clip.timelineStartMs).coerceAtLeast(0L)
                val targetSrcMs = clip.sourceInMs + (offset * clip.speed).toLong()
                if (kotlin.math.abs(exoPlayer.currentPosition - targetSrcMs) > 280L) {
                    exoPlayer.seekTo(targetSrcMs)
                }
            }
            if (activeVoClip != null && !activeVoUri.isNullOrBlank()) {
                val targetVoMs = activeVoClip.sourceInMs + (playheadMs - activeVoClip.startMs).coerceAtLeast(0L)
                if (kotlin.math.abs(voPlayer.currentPosition - targetVoMs) > 350L) {
                    voPlayer.seekTo(targetVoMs)
                }
            }
        }
    }

    // Smooth playback clock using wall-clock delta
    val pxPerSec = 64f * zoom
    val pxPerSecPx = with(density) { pxPerSec.dp.toPx() }
    val scrollState = rememberScrollState()

    LaunchedEffect(isPlaying) {
        exoPlayer.playWhenReady = isPlaying && !isCurrentStill
        voPlayer.playWhenReady = isPlaying && !activeVoUri.isNullOrBlank() && !audioMutedAll
        bgmPlayer.playWhenReady = isPlaying && !activeBgmUri.isNullOrBlank() && !audioMutedAll
        if (isPlaying && activeVoClip != null && !activeVoUri.isNullOrBlank()) {
            val targetVoMs = activeVoClip.sourceInMs + (vm.playheadMs.value - activeVoClip.startMs).coerceAtLeast(0L)
            if (kotlin.math.abs(voPlayer.currentPosition - targetVoMs) > 300L) voPlayer.seekTo(targetVoMs)
        }
        if (isPlaying && activeBgmClip != null && !activeBgmUri.isNullOrBlank()) {
            val targetBgmMs = activeBgmClip.sourceInMs + (vm.playheadMs.value - activeBgmClip.startMs).coerceAtLeast(0L)
            if (kotlin.math.abs(bgmPlayer.currentPosition - targetBgmMs) > 400L) bgmPlayer.seekTo(targetBgmMs)
        }
        var lastTick = System.nanoTime()
        while (isPlaying) {
            delay(33L)
            val now = System.nanoTime()
            val dtMs = ((now - lastTick) / 1_000_000L).coerceIn(1L, 120L)
            lastTick = now
            val next = vm.playheadMs.value + dtMs
            if (next >= project.totalDurationMs) {
                vm.setPlayhead(0L)
                vm.setPlaying(false)
            } else {
                vm.setPlayhead(next)
            }
        }
        voPlayer.playWhenReady = false
        bgmPlayer.playWhenReady = false
        exoPlayer.playWhenReady = false
    }

    // Sync timeline scroll -> playhead when user drags manually
    LaunchedEffect(scrollState.value, isPlaying) {
        if (!isPlaying && scrollState.isScrollInProgress && pxPerSecPx > 0f) {
            val targetMs = ((scrollState.value / pxPerSecPx) * 1000f).toLong()
            vm.setPlayhead(targetMs)
        }
    }

    // Sync playhead -> timeline scroll when playing or nudging
    LaunchedEffect(playheadMs, isPlaying) {
        if (isPlaying && !scrollState.isScrollInProgress) {
            val targetPx = ((playheadMs / 1000f) * pxPerSecPx).toInt()
            scrollState.scrollTo(targetPx)
        }
    }

    // Compute live keyframe + animation scale for active clip
    val previewScale = remember(activeVideoClip, playheadMs) {
        val c = activeVideoClip ?: return@remember 1f
        val local = (playheadMs - c.timelineStartMs).coerceIn(0L, c.durationMs).toFloat()
        val rawFrac = if (c.durationMs > 0L) local / c.durationMs else 0f
        val frac = c.easing.evaluate(rawFrac)
        val kfScale = if (c.keyframes.size >= 2) {
            val first = c.keyframes.first()
            val last = c.keyframes.last()
            first.scale + (last.scale - first.scale) * frac
        } else if (c.animation == AnimationPreset.ZOOM_IN) {
            1f + 0.08f * frac
        } else if (c.animation == AnimationPreset.ZOOM_OUT) {
            1.08f - 0.08f * frac
        } else 1f
        c.scale * kfScale
    }

    Column(
        modifier = Modifier.fillMaxSize().background(StudioColors.Bg)
    ) {
        // 1. TOP BAR
        Row(
            modifier = Modifier.fillMaxWidth().background(StudioColors.Surface).padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Home", tint = StudioColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(project.config.name, color = StudioColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${project.videoClips.size} shots • ${deviceTier.label} • $lastSaved", color = StudioColors.Emerald, fontSize = 10.sp)
            }
            IconButton(onClick = { showSearchDialog = true }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Search, contentDescription = "Jump", tint = StudioColors.TextPrimary, modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = { showSettingsDialog = true }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = StudioColors.TextSecondary, modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = onOpenRelink, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Link, contentDescription = "Relink", tint = StudioColors.Cyan, modifier = Modifier.size(19.dp))
            }
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = StudioColors.SurfaceRaised,
                modifier = Modifier.clickable { vm.cycleAspectRatio() }.padding(end = 6.dp)
            ) {
                Text(project.config.aspectRatio, color = StudioColors.Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
            }
            Button(
                onClick = { showExportSheet = true },
                shape = RoundedCornerShape(9.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Primary),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("Export", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 2. LIVE TEXTUREVIEW PREVIEW STAGE (SUPPORTS FULLSCREEN + LIVE CROP + DIRECT DRAG/PINCH)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (isFullscreen) 1f else if (timelineExpanded) 0.25f else if (activeDockedPanel != null) 0.34f else 0.40f)
                .background(Color.Black)
                .padding(if (isFullscreen) 0.dp else 6.dp),
            contentAlignment = Alignment.Center
        ) {
            val ratio = when (project.config.aspectRatio) {
                "9:16" -> 9f / 16f
                "1:1" -> 1f
                else -> 16f / 9f
            }
            val liveCrop = if (beforeAfterActive) CropSpec() else (activeVideoClip?.crop ?: CropSpec())
            val cropVisW = (1f - (liveCrop.left + liveCrop.right) / 100f).coerceIn(0.3f, 1f)
            val cropVisH = (1f - (liveCrop.top + liveCrop.bottom) / 100f).coerceIn(0.3f, 1f)
            val cropZoom = maxOf(1f / cropVisW, 1f / cropVisH)
            val cropShiftX = ((liveCrop.left - liveCrop.right) / 200f)
            val cropShiftY = ((liveCrop.top - liveCrop.bottom) / 200f)

            Box(
                modifier = Modifier
                    .aspectRatio(ratio)
                    .fillMaxHeight()
                    .background(Color(0xFF0A0C10))
                    .clip(RoundedCornerShape(if (isFullscreen) 0.dp else 6.dp))
                    .clipToBounds()
                    .pointerInput(activeVideoClip?.id, selected) {
                        awaitEachGesture {
                            try {
                                do {
                                    val event = awaitPointerEvent()
                                    val pan = event.calculatePan()
                                    val zoomChange = event.calculateZoom()
                                    if (pan != Offset.Zero || zoomChange != 1f) {
                                        val sel = selected
                                        val w = size.width.coerceAtLeast(1)
                                        val h = size.height.coerceAtLeast(1)
                                        if (sel is SelectedTrackItem.Video) {
                                            vm.updateVideoTransformLive(sel.clipId, pan.x / w, pan.y / h, zoomChange)
                                        } else if (sel is SelectedTrackItem.Overlay) {
                                            vm.updateOverlayTransformLive(sel.clipId, pan.x / w, pan.y / h, zoomChange)
                                        } else if (sel is SelectedTrackItem.Text) {
                                            vm.updateTextTransformLive(sel.clipId, pan.x / w, pan.y / h, zoomChange)
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            } finally {
                                vm.clearCenterSnapGuides()
                            }
                        }
                    }
            ) {
                if (!activeVideoUri.isNullOrBlank()) {
                    val clip = activeVideoClip
                    val colorMat = remember(clip?.filter, clip?.brightness, clip?.contrast, clip?.saturation) {
                        val c = clip
                        val sat = ((c?.filter?.saturation ?: 1f) * (c?.saturation ?: 1f)).coerceIn(0f, 2.5f)
                        val con = ((c?.filter?.contrast ?: 1f) * (c?.contrast ?: 1f)).coerceIn(0.4f, 2.0f)
                        val bri = ((c?.filter?.brightness ?: 0f) + (c?.brightness ?: 0f)) * 255f
                        ColorMatrix().apply {
                            setToSaturation(sat)
                            val scale = con
                            val t = (1f - con) * 128f + bri
                            val adj = ColorMatrix(floatArrayOf(
                                scale, 0f, 0f, 0f, t,
                                0f, scale, 0f, 0f, t,
                                0f, 0f, scale, 0f, t,
                                0f, 0f, 0f, 1f, 0f
                            ))
                            timesAssign(adj)
                        }
                    }

                    AndroidView(
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView).apply {
                                player = exoPlayer
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (clip != null) {
                                    val effScale = previewScale * cropZoom
                                    scaleX = (if (clip.mirror) -1f else 1f) * effScale
                                    scaleY = effScale
                                    translationX = (clip.posX + if (clip.mirror) -cropShiftX else cropShiftX) * size.width
                                    translationY = (clip.posY + cropShiftY) * size.height
                                    rotationZ = clip.rotation
                                    alpha = if (isCurrentStill && activeStillBitmap != null) 0f else clip.opacity
                                }
                            }
                    )

                    if (isCurrentStill && activeStillBitmap != null) {
                        Image(
                            bitmap = activeStillBitmap!!.asImageBitmap(),
                            contentDescription = clip?.shotId,
                            contentScale = ContentScale.Fit,
                            colorFilter = ColorFilter.colorMatrix(colorMat),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    if (clip != null) {
                                        val effScale = previewScale * cropZoom
                                        scaleX = (if (clip.mirror) -1f else 1f) * effScale
                                        scaleY = effScale
                                        translationX = (clip.posX + if (clip.mirror) -cropShiftX else cropShiftX) * size.width
                                        translationY = (clip.posY + cropShiftY) * size.height
                                        rotationZ = clip.rotation
                                        alpha = clip.opacity
                                    }
                                }
                        )
                    }

                    if (selected is SelectedTrackItem.Video && (selected as SelectedTrackItem.Video).clipId == clip?.id) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(2.dp)
                                .border(1.5.dp, StudioColors.Cyan.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.VideoFile, contentDescription = null, tint = StudioColors.TextSecondary, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(if (project.videoClips.isEmpty()) "Tap + Video to start" else "Link RAW video to preview", color = StudioColors.TextSecondary, fontSize = 11.sp)
                    }
                }

                // Active Overlay Cards (Tap to select, drag/pinch on canvas!)
                activeOverlays.forEach { ov ->
                    val ovUri = project.assetById(ov.assetId)?.playableUri
                    val isOvSel = selected is SelectedTrackItem.Overlay && (selected as SelectedTrackItem.Overlay).clipId == ov.id
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = ov.opacity
                                scaleX = ov.scale
                                scaleY = ov.scale
                                translationX = (ov.posX - if (ov.kind == "micro_callout") 0.58f else 0.04f) * size.width
                                translationY = (ov.posY - if (ov.kind == "micro_callout") 0.16f else 0.66f) * size.height
                            }
                            .clickable { vm.selectItem(SelectedTrackItem.Overlay(ov.id)) }
,
                        contentAlignment = if (ov.kind == "micro_callout") Alignment.TopEnd else Alignment.BottomStart
                    ) {
                        if (!ovUri.isNullOrBlank()) {
                            AsyncImage(
                                model = Uri.parse(ovUri),
                                contentDescription = ov.label,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.padding(8.dp).fillMaxWidth(if (ov.kind == "micro_callout") 0.36f else 0.44f)
                            )
                        } else {
                            Box(
                                modifier = Modifier.padding(8.dp).clip(RoundedCornerShape(7.dp))
                                    .background(Color(0xDD0B1020))
                                    .border(1.dp, if (ov.kind == "micro_callout") StudioColors.Cyan else StudioColors.Gold, RoundedCornerShape(7.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(ov.title.ifBlank { ov.label }, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Active Text
                activeTexts.forEach { tc ->
                    Box(modifier = Modifier.fillMaxSize().padding(bottom = 12.dp), contentAlignment = Alignment.BottomCenter) {
                        Box(modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = tc.bgAlpha)).padding(horizontal = 9.dp, vertical = 3.dp)) {
                            Text(tc.text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // v9.2.0 CapCut-style Clipped Dynamic Center-Snap Crosshair Lines (ONLY visible while dragging!)
                if (snapCenterX || snapCenterY) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val snapColor = StudioColors.Cyan
                        if (snapCenterX) {
                            drawLine(snapColor, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = 2.5f)
                        }
                        if (snapCenterY) {
                            drawLine(snapColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 2.5f)
                        }
                    }
                }
            }

            // Fullscreen toggle button (bottom-right of preview canvas, CapCut style!)
            IconButton(
                onClick = { vm.toggleFullscreenPreview() },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
            ) {
                Icon(
                    if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = "Fullscreen",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }

            // Smart Guides / Rule of Thirds / YouTube Safe Zone
            if (showGuides) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    val gColor = Color.White.copy(alpha = 0.45f)
                    drawLine(gColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), strokeWidth = 1.5f, pathEffect = dash)
                    drawLine(gColor, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), strokeWidth = 1.5f, pathEffect = dash)
                    drawLine(gColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), strokeWidth = 1.5f, pathEffect = dash)
                    drawLine(gColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), strokeWidth = 1.5f, pathEffect = dash)
                    val mx = size.width * 0.08f
                    val my = size.height * 0.10f
                    drawRect(
                        color = Color(0x8822D3EE),
                        topLeft = Offset(mx, my),
                        size = Size(size.width - mx * 2f, size.height - my * 2f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f, pathEffect = dash)
                    )
                }
            }



            // Quick Top-Right Preview Tools: Before/After & Thumbnail Frame Capture
            Row(
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (beforeAfterActive) StudioColors.Gold else Color.Black.copy(alpha = 0.6f))
                        .clickable { vm.setBeforeAfterActive(!beforeAfterActive) }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(if (beforeAfterActive) "RAW" else "B/A", color = if (beforeAfterActive) Color.Black else Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .clickable { vm.captureCurrentFrameToGallery() }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = "Capture Frame", tint = StudioColors.Cyan, modifier = Modifier.size(12.dp))
                }
            }

            // Shot / Keyframe HUD pill
            activeVideoClip?.let { c ->
                Box(
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        "${c.shotId} • ${c.shotType.uppercase()}${if (c.mirror) " • M" else ""}${if (c.keyframes.isNotEmpty()) " • ◆${c.keyframes.size}" else ""}",
                        color = StudioColors.Gold,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // v9.2.0 Dedicated Action Popup Bar (between Preview Box and Transport Bar — never blocks tools!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = !statusMsg.isNullOrBlank(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0F172A))
                        .border(1.dp, StudioColors.Cyan.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = statusMsg ?: "",
                        color = StudioColors.Cyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 3. TRANSPORT BAR WITH FRAME NUDGE (-0.1s / +0.1s) & FULLSCREEN
        Row(
            modifier = Modifier.fillMaxWidth().background(StudioColors.Surface).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTimePrecise(playheadMs), color = StudioColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(" / ${formatTimePrecise(project.totalDurationMs)}", color = StudioColors.TextSecondary, fontSize = 10.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.nudgePlayhead(-40L) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "-0.1s", tint = StudioColors.TextSecondary)
                }
                FilledIconButton(
                    onClick = { vm.togglePlaying() },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = StudioColors.SurfaceRaised),
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { vm.nudgePlayhead(40L) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "+0.1s", tint = StudioColors.TextSecondary)
                }
            }
            Row {
                IconButton(onClick = { vm.undo() }, enabled = vm.canUndo, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Undo, contentDescription = "Undo", tint = if (vm.canUndo) StudioColors.TextPrimary else StudioColors.Border, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { vm.redo() }, enabled = vm.canRedo, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Redo, contentDescription = "Redo", tint = if (vm.canRedo) StudioColors.TextPrimary else StudioColors.Border, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { vm.setTimelineZoom(zoom + 0.35f) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom+", tint = StudioColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { vm.setTimelineZoom(zoom - 0.35f) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom-", tint = StudioColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { timelineExpanded = !timelineExpanded }, modifier = Modifier.size(30.dp)) {
                    Icon(
                        if (timelineExpanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                        contentDescription = "Expand Timeline",
                        tint = if (timelineExpanded) StudioColors.Gold else StudioColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 4. CAPCUT-STYLE MULTI-TRACK TIMELINE WITH FIXED CENTER PLAYHEAD LINE
        val totalTimelineWidthDp = ((project.totalDurationMs / 1000f) * pxPerSec).coerceAtLeast(180f).dp
        val audioLanes = remember(project.audioClips) {
            project.audioClips.groupBy { it.lane }.toSortedMap()
        }

        if (!isFullscreen) Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (timelineExpanded) 0.56f else if (activeDockedPanel != null) 0.25f else 0.43f)
                .background(Color(0xFF0D1017))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount == 0) break
                            if (pressedCount < 2) continue
                            val zoomChange = event.calculateZoom()
                            if (kotlin.math.abs(zoomChange - 1f) > 0.015f) {
                                vm.setTimelineZoom(vm.timelineZoom.value * zoomChange)
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
        ) {
            // Horizontally scrollable tracks with half-screen start/end padding so 00:00 hits the center playhead!
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(scrollState)
                    .verticalScroll(rememberScrollState())
            ) {
                Spacer(Modifier.width(halfScreenDp))
                Column(
                    modifier = Modifier.width(totalTimelineWidthDp).padding(top = 4.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // TIME RULER
                    TimeRulerRow(totalDurationMs = project.totalDurationMs, pxPerSec = pxPerSec)

                    // Viewport window for 60 FPS culling on 272+ shot episodes
                    val viewWidthPx = with(density) { screenWidthDp.toPx() }
                    val visStartMs = (((scrollState.value - viewWidthPx * 1.2f) / pxPerSecPx.coerceAtLeast(1f)) * 1000f).toLong().coerceAtLeast(0L)
                    val visEndMs = (((scrollState.value + viewWidthPx * 2.5f) / pxPerSecPx.coerceAtLeast(1f)) * 1000f).toLong()

                    // MARKER DIAMONDS
                    if (project.markers.isNotEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().height(12.dp)) {
                            project.markers.filter { it.timeMs in visStartMs..visEndMs }.forEach { mk ->
                                val leftDp = ((mk.timeMs / 1000f) * pxPerSec).dp
                                Box(
                                    modifier = Modifier
                                        .offset(x = leftDp - 4.dp)
                                        .size(8.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(StudioColors.Gold)
                                        .clickable { if (kotlin.math.abs(playheadMs - mk.timeMs) < 350L) vm.removeMarker(mk.id) else vm.setPlayhead(mk.timeMs) }
                                )
                            }
                        }
                    }

                    // MAIN VIDEO TRACK (VIEWPORT-CULLED FILMSTRIP + TRIM HANDLES)
                    TimelineTrackLabel("VIDEO (${project.videoClips.size})${if (videoLocked) " • LOCKED" else ""}", Color(0xFF3B82F6))
                    Box(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                        project.videoClips.filter { (it.timelineStartMs + it.durationMs) >= visStartMs && it.timelineStartMs <= visEndMs }.forEach { clip ->
                            val isSel = (selected is SelectedTrackItem.Video && (selected as SelectedTrackItem.Video).clipId == clip.id) || (multiSelectMode && clip.id in selectedVideoIds)
                            val leftDp = ((clip.timelineStartMs / 1000f) * pxPerSec).dp
                            val wDp = ((clip.durationMs / 1000f) * pxPerSec).coerceAtLeast(28f).dp
                            val uriStr = project.assetById(clip.assetId)?.playableUri
                            VideoClipStrip(
                                clip = clip,
                                uriString = uriStr,
                                isSelected = isSel,
                                pxPerSec = pxPerSec,
                                modifier = Modifier.offset(x = leftDp).width(wDp).fillMaxHeight(),
                                onSelect = {
                                    if (multiSelectMode) vm.toggleVideoSelection(clip.id)
                                    else vm.selectItem(SelectedTrackItem.Video(clip.id))
                                },
                                onTrimLeft = { dxPx ->
                                    val dMs = ((dxPx / pxPerSecPx) * 1000f).toLong()
                                    if (kotlin.math.abs(dMs) >= 40L) vm.trimSelectedVideoEdge(clip.id, dMs, 0L)
                                },
                                onReorder = { dir -> vm.reorderVideoClip(clip.id, dir) },
                                onTrimRight = { dxPx ->
                                    val dMs = ((dxPx / pxPerSecPx) * 1000f).toLong()
                                    if (kotlin.math.abs(dMs) >= 40L) vm.trimSelectedVideoEdge(clip.id, 0L, dMs)
                                }
                            )
                        }
                    }

                    // OVERLAY / LOWER-THIRD & MICRO-CALLOUT TRACK
                    TimelineTrackLabel("OVERLAY CARDS (${project.overlayClips.size})", StudioColors.Cyan)
                    Box(modifier = Modifier.fillMaxWidth().height(28.dp)) {
                        project.overlayClips.filter { (it.startMs + it.durationMs) >= visStartMs && it.startMs <= visEndMs }.forEach { ov ->
                            val isSel = selected is SelectedTrackItem.Overlay && (selected as SelectedTrackItem.Overlay).clipId == ov.id
                            val leftDp = ((ov.startMs / 1000f) * pxPerSec).dp
                            val wDp = ((ov.durationMs / 1000f) * pxPerSec).coerceAtLeast(30f).dp
                            Box(
                                modifier = Modifier
                                    .offset(x = leftDp).width(wDp).fillMaxHeight()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (ov.kind == "micro_callout") Color(0xFF0C4A6E) else Color(0xFF5C4212))
                                    .border(if (isSel) 2.dp else 1.dp, if (isSel) Color.White else if (ov.kind == "micro_callout") StudioColors.Cyan else StudioColors.Gold, RoundedCornerShape(5.dp))
                                    .clickable { vm.selectItem(SelectedTrackItem.Overlay(ov.id)) }
                                    .pointerInput(ov.id) {
                                        var acc = 0f
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { acc = 0f; vm.selectItem(SelectedTrackItem.Overlay(ov.id)) },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                acc += dragAmount.x
                                                val dMs = ((acc / pxPerSecPx.coerceAtLeast(1f)) * 1000f).toLong()
                                                if (kotlin.math.abs(dMs) >= 80L) {
                                                    vm.shiftOverlayTimeMs(ov.id, dMs)
                                                    acc = 0f
                                                }
                                            }
                                        )
                                    }
                                    .padding(horizontal = 5.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(ov.label, color = Color.White, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    // TEXT TRACK
                    if (project.textClips.isNotEmpty() && !textHidden) {
                        TimelineTrackLabel("TEXT (${project.textClips.size})", StudioColors.Gold)
                        Box(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                            project.textClips.filter { (it.startMs + it.durationMs) >= visStartMs && it.startMs <= visEndMs }.forEach { tc ->
                                val isSel = selected is SelectedTrackItem.Text && (selected as SelectedTrackItem.Text).clipId == tc.id
                                val leftDp = ((tc.startMs / 1000f) * pxPerSec).dp
                                val wDp = ((tc.durationMs / 1000f) * pxPerSec).coerceAtLeast(30f).dp
                                Box(
                                    modifier = Modifier
                                        .offset(x = leftDp).width(wDp).fillMaxHeight()
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xFF6B4E16))
                                        .border(if (isSel) 2.dp else 1.dp, StudioColors.Gold, RoundedCornerShape(5.dp))
                                        .clickable { vm.selectItem(SelectedTrackItem.Text(tc.id)) }
                                        .pointerInput(tc.id) {
                                            var acc = 0f
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { acc = 0f; vm.selectItem(SelectedTrackItem.Text(tc.id)) },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    acc += dragAmount.x
                                                    val dMs = ((acc / pxPerSecPx.coerceAtLeast(1f)) * 1000f).toLong()
                                                    if (kotlin.math.abs(dMs) >= 80L) {
                                                        vm.shiftTextTimeMs(tc.id, dMs)
                                                        acc = 0f
                                                    }
                                                }
                                            )
                                        }
                                        .padding(horizontal = 5.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(tc.text, color = Color.White, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    // SEPARATE MULTI-LANE AUDIO TRACKS (fixes overlap bug!)
                    if (audioLanes.isEmpty()) {
                        TimelineTrackLabel("AUDIO (0)", StudioColors.Emerald)
                        Box(modifier = Modifier.fillMaxWidth().height(24.dp))
                    } else {
                        audioLanes.forEach { (laneIdx, clipsInLane) ->
                            val firstType = clipsInLane.firstOrNull()?.trackType?.uppercase() ?: "AUDIO"
                            val laneColor = when (firstType) {
                                "VO" -> StudioColors.Emerald
                                "BGM" -> StudioColors.Purple
                                else -> StudioColors.Gold
                            }
                            TimelineTrackLabel("$firstType LANE ${laneIdx + 1} (${clipsInLane.size})", laneColor)
                            Box(modifier = Modifier.fillMaxWidth().height(28.dp)) {
                                clipsInLane.forEach { au ->
                                    val isSel = selected is SelectedTrackItem.Audio && (selected as SelectedTrackItem.Audio).clipId == au.id
                                    val leftDp = ((au.startMs / 1000f) * pxPerSec).dp
                                    val wDp = ((au.durationMs / 1000f) * pxPerSec).coerceAtLeast(40f).dp
                                    val bg = when (au.trackType) {
                                        "vo" -> Color(0xFF065F46)
                                        "bgm" -> Color(0xFF581C87)
                                        else -> Color(0xFF78350F)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .offset(x = leftDp).width(wDp).fillMaxHeight()
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (au.muted) Color(0xFF2B2F3A) else bg)
                                            .border(if (isSel) 2.dp else 1.dp, if (isSel) Color.White else laneColor, RoundedCornerShape(5.dp))
                                            .clickable { vm.selectItem(SelectedTrackItem.Audio(au.id)) }
                                            .pointerInput(au.id) {
                                                var acc = 0f
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { acc = 0f; vm.selectItem(SelectedTrackItem.Audio(au.id)) },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        acc += dragAmount.x
                                                        val dMs = ((acc / pxPerSecPx.coerceAtLeast(1f)) * 1000f).toLong()
                                                        if (kotlin.math.abs(dMs) >= 100L) {
                                                            vm.shiftAudioTimeMs(au.id, dMs)
                                                            acc = 0f
                                                        }
                                                    }
                                                )
                                            }
                                            .padding(horizontal = 6.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        val auUri = project.assetById(au.assetId)?.playableUri
                                        var peaks by remember(auUri) { mutableStateOf<FloatArray?>(auUri?.let { WaveformCache.getCached(it, 120) }) }
                                        LaunchedEffect(auUri) {
                                            if (!auUri.isNullOrBlank() && peaks == null) {
                                                peaks = WaveformCache.loadWaveform(context, auUri, 120)
                                            }
                                        }
                                        if (peaks != null && !au.muted) {
                                            Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 2.dp)) {
                                                val p = peaks!!
                                                val barW = (size.width / p.size).coerceAtLeast(1.5f)
                                                val midY = size.height / 2f
                                                val barColor = Color.White.copy(alpha = 0.42f)
                                                for (i in p.indices) {
                                                    val h = (p[i] * size.height * 0.85f).coerceAtLeast(2f)
                                                    val x = i * barW
                                                    if (x < size.width) {
                                                        drawRect(
                                                            color = barColor,
                                                            topLeft = Offset(x, midY - h / 2f),
                                                            size = Size((barW * 0.65f).coerceAtLeast(1f), h)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (au.volumeKeyframes.size >= 2 && !au.muted) {
                                            Canvas(modifier = Modifier.fillMaxSize()) {
                                                val sorted = au.volumeKeyframes.sortedBy { it.timeOffsetMs }
                                                val path = Path()
                                                sorted.forEachIndexed { idx, kf ->
                                                    val fx = (kf.timeOffsetMs.toFloat() / au.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f) * size.width
                                                    val fy = (1f - (kf.volume / 2.0f).coerceIn(0f, 1f)) * size.height
                                                    if (idx == 0) path.moveTo(fx, fy) else path.lineTo(fx, fy)
                                                    drawCircle(color = StudioColors.Gold, radius = 3.5f, center = Offset(fx, fy))
                                                }
                                                drawPath(path, color = StudioColors.Gold, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
                                            }
                                        }
                                        Text("${au.trackType.uppercase()}: ${au.label}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(halfScreenDp))
            }

            // FIXED CENTER VERTICAL PLAYHEAD CUT LINE (CapCut signature!)
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .width(2.dp)
                    .background(Color.White)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .size(width = 10.dp, height = 8.dp)
                    .clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                    .background(StudioColors.Primary)
            )
        }

        // 4B. SLEEK DOCKED LIVE-PREVIEW TOOL PANEL (Replaces blocking center AlertDialogs!)
        val activeBatchCount = if (multiSelectMode && selectedVideoIds.isNotEmpty()) selectedVideoIds.size else if (selected is SelectedTrackItem.Video) 1 else 0
        if (!isFullscreen && activeDockedPanel != null && activeBatchCount > 0) {
            val activeClipForUi = project.videoClips.find { it.id == (selected as? SelectedTrackItem.Video)?.clipId }
                ?: project.videoClips.firstOrNull { it.id in selectedVideoIds }
            Surface(
                color = StudioColors.SurfaceRaised,
                modifier = Modifier.fillMaxWidth().height(126.dp).border(0.5.dp, StudioColors.Border)
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${activeDockedPanel!!.uppercase()}  •  ${if (activeBatchCount > 1) "$activeBatchCount clips selected" else activeClipForUi?.shotId ?: ""}",
                            color = StudioColors.Gold,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(
                            onClick = { activeDockedPanel = null },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(24.dp)
                        ) {
                            Text("Done", color = StudioColors.Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    when (activeDockedPanel) {
                        "anim" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(AnimationPreset.entries) { anim ->
                                val on = activeClipForUi?.animation == anim
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(66.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (on) Color(0xFF1E3A5F) else Color(0xFF161B26))
                                        .border(if (on) 1.5.dp else 1.dp, if (on) StudioColors.Cyan else Color(0xFF2B3447), RoundedCornerShape(8.dp))
                                        .clickable { vm.applyToSelectedVideos { it.copy(animation = anim) } }
                                        .padding(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF0F172A)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(PreviewFxMapper.animBadge(anim), color = if (on) StudioColors.Cyan else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(anim.label, color = Color.White, fontSize = 9.sp, maxLines = 1)
                                }
                            }
                        }
                        "effect" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(VideoEffectPreset.entries) { fx ->
                                val on = activeClipForUi?.effect == fx
                                val acc = PreviewFxMapper.effectAccent(fx)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(66.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (on) Color(0xFF1E3A5F) else Color(0xFF161B26))
                                        .border(if (on) 1.5.dp else 1.dp, if (on) acc else Color(0xFF2B3447), RoundedCornerShape(8.dp))
                                        .clickable { vm.applyToSelectedVideos { it.copy(effect = fx) } }
                                        .padding(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(6.dp)).background(Brush.linearGradient(listOf(acc.copy(alpha = 0.55f), Color(0xFF0F172A)))),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(PreviewFxMapper.effectBadge(fx), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(fx.label, color = Color.White, fontSize = 9.sp, maxLines = 1)
                                }
                            }
                        }
                        "filter" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ColorFilterPreset.entries) { flt ->
                                val on = activeClipForUi?.filter == flt
                                val grad = PreviewFxMapper.filterGradient(flt)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(66.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (on) Color(0xFF1E3A5F) else Color(0xFF161B26))
                                        .border(if (on) 1.5.dp else 1.dp, if (on) StudioColors.Gold else Color(0xFF2B3447), RoundedCornerShape(8.dp))
                                        .clickable { vm.applyToSelectedVideos { it.copy(filter = flt) } }
                                        .padding(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(6.dp)).background(Brush.linearGradient(grad))
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(flt.label, color = Color.White, fontSize = 9.sp, maxLines = 1)
                                }
                            }
                        }
                        "mask" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(MaskPreset.entries) { m ->
                                val on = activeClipForUi?.mask == m
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(66.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (on) Color(0xFF1E3A5F) else Color(0xFF161B26))
                                        .border(if (on) 1.5.dp else 1.dp, if (on) StudioColors.Cyan else Color(0xFF2B3447), RoundedCornerShape(8.dp))
                                        .clickable { vm.applyToSelectedVideos { it.copy(mask = m) } }
                                        .padding(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF0F172A)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(PreviewFxMapper.maskBadge(m), color = if (on) StudioColors.Cyan else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(m.label, color = Color.White, fontSize = 9.sp, maxLines = 1)
                                }
                            }
                        }
                        "blend" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(BlendModePreset.entries) { bm ->
                                val on = activeClipForUi?.blendMode == bm
                                FilterChip(
                                    selected = on,
                                    onClick = { vm.applyToSelectedVideos { it.copy(blendMode = bm) } },
                                    label = { Text(bm.label, fontSize = 11.sp) }
                                )
                            }
                        }
                        "speed" -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(0.3f, 0.5f, 0.75f, 1.0f, 1.5f, 2.0f).forEach { sp ->
                                val on = kotlin.math.abs((activeClipForUi?.speed ?: 1f) - sp) < 0.05f
                                FilterChip(
                                    selected = on,
                                    onClick = { vm.applyToSelectedVideos { it.copy(speed = sp) } },
                                    label = { Text("${sp}x", fontSize = 11.sp) }
                                )
                            }
                        }
                        "crop" -> {
                            val top = activeClipForUi?.crop?.top ?: 0f
                            val bot = activeClipForUi?.crop?.bottom ?: 0f
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Top ${top.toInt()}%", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(58.dp))
                                    Slider(
                                        value = top,
                                        onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(crop = it.crop.copy(top = v)) } },
                                        valueRange = 0f..30f,
                                        modifier = Modifier.weight(1f).height(26.dp)
                                    )
                                    TextButton(onClick = {
                                        vm.applyToSelectedVideos { it.copy(crop = CropSpec(top = 9f, bottom = 19f, left = 0f, right = 0f)) }
                                    }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                        Text("9/19%", color = StudioColors.Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Bot ${bot.toInt()}%", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(58.dp))
                                    Slider(
                                        value = bot,
                                        onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(crop = it.crop.copy(bottom = v)) } },
                                        valueRange = 0f..35f,
                                        modifier = Modifier.weight(1f).height(26.dp)
                                    )
                                    TextButton(onClick = {
                                        vm.applyToSelectedVideos { it.copy(crop = CropSpec()) }
                                    }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                        Text("Reset", color = StudioColors.TextSecondary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        "adjust" -> {
                            val bri = activeClipForUi?.brightness ?: 0f
                            val con = activeClipForUi?.contrast ?: 1f
                            val sat = activeClipForUi?.saturation ?: 1f
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Bri ${(bri * 100).toInt()}", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(48.dp))
                                    Slider(
                                        value = bri,
                                        onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(brightness = v) } },
                                        valueRange = -0.4f..0.4f,
                                        modifier = Modifier.weight(1f).height(24.dp)
                                    )
                                    Text("Con ${String.format(Locale.US, "%.1f", con)}", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(50.dp))
                                    Slider(
                                        value = con,
                                        onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(contrast = v) } },
                                        valueRange = 0.5f..1.8f,
                                        modifier = Modifier.weight(1f).height(24.dp)
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Sat ${String.format(Locale.US, "%.1f", sat)}", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(48.dp))
                                    Slider(
                                        value = sat,
                                        onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(saturation = v) } },
                                        valueRange = 0f..2.0f,
                                        modifier = Modifier.weight(1f).height(24.dp)
                                    )
                                    TextButton(onClick = {
                                        activeClipForUi?.let { vm.copyGradeToAll(it.id) }
                                    }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                        Text("All", color = StudioColors.Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                    TextButton(onClick = {
                                        vm.applyToSelectedVideos {
                                            it.copy(
                                                brightness = 0f, contrast = 1f, saturation = 1f, exposure = 0f,
                                                brilliance = 0f, highlights = 0f, shadows = 0f, whites = 0f,
                                                blacks = 0f, temperature = 0f, tint = 0f, hue = 0f,
                                                sharpen = 0f, clarity = 0f, fade = 0f, vignette = 0f, grain = 0f
                                            )
                                        }
                                    }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                        Text("Reset", color = StudioColors.TextSecondary, fontSize = 10.sp)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    val temp = activeClipForUi?.temperature ?: 0f
                                    val shp = activeClipForUi?.sharpen ?: 0f
                                    val vig = activeClipForUi?.vignette ?: 0f
                                    val grn = activeClipForUi?.grain ?: 0f
                                    Text("Tmp ${(temp * 100).toInt()}", color = StudioColors.Cyan, fontSize = 9.sp)
                                    Slider(value = temp, onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(temperature = v) } }, valueRange = -1f..1f, modifier = Modifier.weight(1f).height(20.dp))
                                    Text("Shp ${(shp * 100).toInt()}", color = StudioColors.Cyan, fontSize = 9.sp)
                                    Slider(value = shp, onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(sharpen = v) } }, valueRange = 0f..1f, modifier = Modifier.weight(1f).height(20.dp))
                                    Text("Vig ${(vig * 100).toInt()}", color = StudioColors.Cyan, fontSize = 9.sp)
                                    Slider(value = vig, onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(vignette = v) } }, valueRange = 0f..1f, modifier = Modifier.weight(1f).height(20.dp))
                                    Text("Grn ${(grn * 100).toInt()}", color = StudioColors.Cyan, fontSize = 9.sp)
                                    Slider(value = grn, onValueChange = { v -> vm.applyToSelectedVideos(recordUndo = false) { it.copy(grain = v) } }, valueRange = 0f..1f, modifier = Modifier.weight(1f).height(20.dp))
                                }
                            }
                        }
                        "quality" -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = activeClipForUi?.enhanceQuality == true,
                                onClick = { vm.applyToSelectedVideos { it.copy(enhanceQuality = !it.enhanceQuality) } },
                                label = { Text("Enhance HD", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = activeClipForUi?.reduceVideoNoise == true,
                                onClick = { vm.applyToSelectedVideos { it.copy(reduceVideoNoise = !it.reduceVideoNoise) } },
                                label = { Text("Denoise", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = activeClipForUi?.stabilize == true,
                                onClick = { vm.applyToSelectedVideos { it.copy(stabilize = !it.stabilize) } },
                                label = { Text("Stabilize", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }

        // 5. CONTEXT-AWARE PRO TRACK TOOLBARS
        if (!isFullscreen) Surface(
            color = StudioColors.Surface,
            modifier = Modifier.fillMaxWidth().height(70.dp)
        ) {
            when (val sel = selected) {
                null -> ToolStrip(
                    listOf(
                        ToolItem("Video", Icons.Rounded.VideoLibrary) { onAddVideo() },
                        ToolItem("Overlay", Icons.Rounded.Layers) { onAddOverlay() },
                        ToolItem("Text", Icons.Rounded.TextFields) { showAddTextDialog = true },
                        ToolItem("Audio", Icons.Rounded.MusicNote) { showAudioTypeMenu = true },
                        ToolItem(if (multiSelectMode) "Multi (${selectedVideoIds.size})" else "Multi", Icons.Rounded.Checklist) { vm.toggleMultiSelectMode() },
                        ToolItem("Select All", Icons.Rounded.SelectAll) { vm.selectAllVideos() },
                        ToolItem("Template", Icons.Rounded.AutoAwesome) { vm.applyDonghuaTemplatePreset() },
                        ToolItem("Import SRT", Icons.Rounded.Subtitles) { onImportSrt() },
                        ToolItem("Export SRT", Icons.Rounded.Download) { onExportSrt() },
                        ToolItem(if (showGuides) "Guides ON" else "Guides", Icons.Rounded.GridOn) { vm.toggleGuides() },
                        ToolItem(
                            when (project.config.fitMode) {
                                CanvasFitMode.FILL_COVER -> "Fill"
                                CanvasFitMode.FIT_BLACK -> "Fit"
                                CanvasFitMode.BLUR_BG_FRAME -> "AMV Blur"
                            },
                            Icons.Rounded.AspectRatio
                        ) {
                            val next = when (project.config.fitMode) {
                                CanvasFitMode.FILL_COVER -> CanvasFitMode.BLUR_BG_FRAME
                                CanvasFitMode.BLUR_BG_FRAME -> CanvasFitMode.FIT_BLACK
                                CanvasFitMode.FIT_BLACK -> CanvasFitMode.FILL_COVER
                            }
                            vm.setCanvasFitMode(next)
                        },
                        ToolItem("Sub 25%", Icons.Rounded.Crop) { vm.applySmartSubCropPreset() },
                        ToolItem("Auto Beat", Icons.Rounded.GraphicEq) { vm.generateAutoBeatMarkers(128) },
                        ToolItem("Save JSON", Icons.Rounded.Save) { vm.exportDraftJson() },
                        ToolItem(if (snapEnabled) "Snap ON" else "Snap", Icons.Rounded.Straighten) { vm.toggleSnap() },
                        ToolItem("Jump", Icons.Rounded.Search) { showSearchDialog = true },
                        ToolItem(
                            if (project.markers.any { kotlin.math.abs(it.timeMs - playheadMs) < 350L }) "Del Mark" else "Marker",
                            if (project.markers.any { kotlin.math.abs(it.timeMs - playheadMs) < 350L }) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd
                        ) { vm.addMarkerAtPlayhead() },
                        ToolItem(if (videoLocked) "Unlock" else "Lock", if (videoLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen) { vm.toggleVideoLock() },
                        ToolItem(if (audioMutedAll) "Unmute" else "Mute", if (audioMutedAll) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp) { vm.toggleAudioMuteAll() },
                        ToolItem("Relink", Icons.Rounded.Link) { onOpenRelink() },
                        ToolItem("Ratio", Icons.Rounded.AspectRatio) { vm.cycleAspectRatio() }
                    )
                )
                is SelectedTrackItem.Video -> {
                    val clip = project.videoClips.find { it.id == sel.clipId }
                    ToolStrip(
                        listOf(
                            ToolItem("Back", Icons.Rounded.ChevronLeft) { vm.selectItem(null) },
                            ToolItem("Split", Icons.Rounded.ContentCut) { vm.splitSelectedVideoAtPlayhead() },
                        ToolItem("Freeze", Icons.Rounded.AcUnit) { vm.freezeFrameAtPlayhead() },
                        ToolItem("Mask", Icons.Rounded.FilterTiltShift) { activeDockedPanel = if (activeDockedPanel == "mask") null else "mask" },
                        ToolItem("Blend", Icons.Rounded.Layers) { activeDockedPanel = if (activeDockedPanel == "blend") null else "blend" },
                        ToolItem("Extract", Icons.Rounded.AudioFile) { vm.extractAudioFromSelectedVideo() },
                        ToolItem("Reverse", Icons.Rounded.FastRewind) { vm.applyToSelectedVideos { it.copy(isReversed = !it.isReversed) } },
                            ToolItem("Del Left", Icons.Rounded.FirstPage) { vm.deleteLeftAtPlayhead() },
                            ToolItem("Del Right", Icons.Rounded.LastPage) { vm.deleteRightAtPlayhead() },
                            ToolItem("Move ◀", Icons.Rounded.ArrowBack) { vm.moveSelectedVideo(-1) },
                            ToolItem("Move ▶", Icons.Rounded.ArrowForward) { vm.moveSelectedVideo(1) },
                            ToolItem("Speed", Icons.Rounded.Speed) { activeDockedPanel = if (activeDockedPanel == "speed") null else "speed" },
                            ToolItem("Anim", Icons.Rounded.Animation) { activeDockedPanel = if (activeDockedPanel == "anim") null else "anim" },
                            ToolItem("Filter", Icons.Rounded.FilterVintage) { activeDockedPanel = if (activeDockedPanel == "filter") null else "filter" },
                            ToolItem("Effect", Icons.Rounded.AutoFixHigh) { activeDockedPanel = if (activeDockedPanel == "effect") null else "effect" },
                            ToolItem("Adjust", Icons.Rounded.Tune) { activeDockedPanel = if (activeDockedPanel == "adjust") null else "adjust" },
                            ToolItem("Crop", Icons.Rounded.Crop) { vm.clearCenterSnapGuides(); showCropDialog = true },
                            ToolItem("Rotate", Icons.Rounded.RotateRight) {
                                vm.updateVideoClip(sel.clipId) { it.copy(rotation = (it.rotation + 90f) % 360f) }
                            },
                            ToolItem(if (clip?.mirror == true) "Unmirror" else "Mirror", Icons.Rounded.Flip) {
                                vm.updateVideoClip(sel.clipId) { it.copy(mirror = !it.mirror) }
                            },
                            ToolItem("Quality", Icons.Rounded.HighQuality) { activeDockedPanel = if (activeDockedPanel == "quality") null else "quality" },
                            ToolItem("Replace", Icons.Rounded.SwapHoriz) { onReplaceVideo() },
                            ToolItem("Copy Attr", Icons.Rounded.ContentCopy) { vm.copyAttributesFromSelected() },
                            ToolItem("Paste Attr", Icons.Rounded.ContentPaste) { vm.pasteAttributesToSelected() },
                            ToolItem("Frame PNG", Icons.Rounded.CameraAlt) { vm.captureCurrentFrameToGallery() },
                            ToolItem("Keyframe", Icons.Rounded.Adjust) { showKeyframeDialog = true },
                            ToolItem("Fade/Tr", Icons.Rounded.Gradient) { showTransitionDialog = true },
                            ToolItem("Copy", Icons.Rounded.FileCopy) { vm.duplicateSelectedVideo() },
                            ToolItem("Delete", Icons.Rounded.DeleteOutline) { vm.deleteSelectedItem() }
                        )
                    )
                }
                is SelectedTrackItem.Overlay -> ToolStrip(
                    listOf(
                        ToolItem("Back", Icons.Rounded.ChevronLeft) { vm.selectItem(null) },
                        ToolItem("Anim", Icons.Rounded.Animation) { showOverlayAnimDialog = true },
                        ToolItem("Opacity", Icons.Rounded.Opacity) {
                            vm.updateOverlayClip(sel.clipId) { it.copy(opacity = if (it.opacity > 0.7f) 0.5f else 1.0f) }
                        },
                        ToolItem("+0.5s", Icons.Rounded.Add) {
                            vm.updateOverlayClip(sel.clipId) { it.copy(durationMs = it.durationMs + 500L) }
                        },
                        ToolItem("-0.5s", Icons.Rounded.Remove) {
                            vm.updateOverlayClip(sel.clipId) { it.copy(durationMs = (it.durationMs - 500L).coerceAtLeast(400L)) }
                        },
                        ToolItem("Copy", Icons.Rounded.FileCopy) { vm.duplicateSelectedOverlay() },
                        ToolItem("Delete", Icons.Rounded.DeleteOutline) { vm.deleteSelectedItem() }
                    )
                )
                is SelectedTrackItem.Text -> ToolStrip(
                    listOf(
                        ToolItem("Back", Icons.Rounded.ChevronLeft) { vm.selectItem(null) },
                        ToolItem("Edit", Icons.Rounded.Edit) { showEditTextDialog = true },
                        ToolItem("Split", Icons.Rounded.ContentCut) { vm.splitSelectedTextAtPlayhead() },
                        ToolItem("Extend", Icons.Rounded.LastPage) { vm.extendTextToProjectEnd(sel.clipId) },
                        ToolItem("Copy", Icons.Rounded.FileCopy) { vm.duplicateSelectedText() },
                        ToolItem("Save SRT", Icons.Rounded.Download) { onExportSrt() },
                        ToolItem("+0.5s", Icons.Rounded.Add) {
                            vm.updateTextClip(sel.clipId) { it.copy(durationMs = it.durationMs + 500L) }
                        },
                        ToolItem("-0.5s", Icons.Rounded.Remove) {
                            vm.updateTextClip(sel.clipId) { it.copy(durationMs = (it.durationMs - 500L).coerceAtLeast(400L)) }
                        },
                        ToolItem("Delete", Icons.Rounded.DeleteOutline) { vm.deleteSelectedItem() }
                    )
                )
                is SelectedTrackItem.Audio -> {
                    val au = project.audioClips.find { it.id == sel.clipId }
                    ToolStrip(
                        listOf(
                            ToolItem("Back", Icons.Rounded.ChevronLeft) { vm.selectItem(null) },
                            ToolItem("Split", Icons.Rounded.ContentCut) { vm.splitSelectedAudioAtPlayhead() },
                            ToolItem("Volume", Icons.Rounded.VolumeUp) { showVolumeDialog = true },
                            ToolItem("Audio FX", Icons.Rounded.Equalizer) { showAudioFxDialog = true },
                            ToolItem(if (au?.noiseReduce == true) "Denoise ON" else "Denoise", Icons.Rounded.CleaningServices) {
                                vm.updateAudioClip(sel.clipId) { it.copy(noiseReduce = !it.noiseReduce) }
                            },
                            ToolItem(if (au?.enhanceVoice == true) "Voice+ ON" else "Voice+", Icons.Rounded.RecordVoiceOver) {
                                vm.updateAudioClip(sel.clipId) { it.copy(enhanceVoice = !it.enhanceVoice) }
                            },
                            ToolItem(if (au?.autoDuck == true) "Duck ON" else "Auto-Duck", Icons.Rounded.TrendingDown) {
                                vm.updateAudioClip(sel.clipId) { it.copy(autoDuck = !it.autoDuck) }
                            },
                            ToolItem(if (au?.fadeInMs ?: 0L > 0L) "No Fade" else "Fade", Icons.Rounded.GraphicEq) {
                                vm.updateAudioClip(sel.clipId) {
                                    if (it.fadeInMs > 0L) it.copy(fadeInMs = 0L, fadeOutMs = 0L) else it.copy(fadeInMs = 600L, fadeOutMs = 1000L)
                                }
                            },
                            ToolItem(if (au?.muted == true) "Unmute" else "Mute", Icons.Rounded.VolumeOff) {
                                vm.updateAudioClip(sel.clipId) { it.copy(muted = !it.muted) }
                            },
                            ToolItem("Copy", Icons.Rounded.FileCopy) { vm.duplicateSelectedAudio() },
                            ToolItem("Delete", Icons.Rounded.DeleteOutline) { vm.deleteSelectedItem() }
                        )
                    )
                }
            }
        }
    }

    // ---- DIALOGS ----
    if (showAudioTypeMenu) {
        AlertDialog(
            onDismissRequest = { showAudioTypeMenu = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Add Audio Lane", color = StudioColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showAudioTypeMenu = false; onAddAudio("vo") }, modifier = Modifier.fillMaxWidth()) { Text("Voice-Over (VO)") }
                    Button(onClick = { showAudioTypeMenu = false; onAddAudio("bgm") }, modifier = Modifier.fillMaxWidth()) { Text("Background Music (BGM)") }
                    Button(onClick = { showAudioTypeMenu = false; onAddAudio("sfx") }, modifier = Modifier.fillMaxWidth()) { Text("Sound Effect (SFX)") }
                }
            },
            confirmButton = { TextButton(onClick = { showAudioTypeMenu = false }) { Text("Close") } }
        )
    }

    if (showAddTextDialog) {
        var txt by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Add Text / Caption", color = StudioColors.TextPrimary) },
            text = { OutlinedTextField(value = txt, onValueChange = { txt = it }, label = { Text("Enter caption") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { Button(onClick = { vm.addTextClip(txt); showAddTextDialog = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { showAddTextDialog = false }) { Text("Cancel") } }
        )
    }

    if (showEditTextDialog && selected is SelectedTrackItem.Text) {
        val id = (selected as SelectedTrackItem.Text).clipId
        val cur = project.textClips.find { it.id == id }
        if (cur != null) {
            var txt by remember { mutableStateOf(cur.text) }
            AlertDialog(
                onDismissRequest = { showEditTextDialog = false },
                containerColor = StudioColors.SurfaceRaised,
                title = { Text("Edit Text", color = StudioColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = txt, onValueChange = { txt = it }, modifier = Modifier.fillMaxWidth())
                        Text("Bengali Font (libass fontsdir)", color = StudioColors.TextSecondary, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Hind Siliguri", "Noto Sans Bengali").forEach { fam ->
                                FilterChip(
                                    selected = cur.fontFamily == fam,
                                    onClick = { vm.setTextFontFamily(id, fam) },
                                    label = { Text(fam, fontSize = 10.sp) }
                                )
                            }
                        }
                    }
                },
                confirmButton = { Button(onClick = { vm.updateTextClip(id) { it.copy(text = txt) }; showEditTextDialog = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { showEditTextDialog = false }) { Text("Cancel") } }
            )
        }
    }

    if (showFilterDialog && selected is SelectedTrackItem.Video) {
        val id = (selected as SelectedTrackItem.Video).clipId
        AlertDialog(
            onDismissRequest = { showFilterDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Color Filters", color = StudioColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ColorFilterPreset.entries.forEach { f ->
                        Button(onClick = { vm.updateVideoClip(id) { it.copy(filter = f) }; showFilterDialog = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(f.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFilterDialog = false }) { Text("Close") } }
        )
    }

    if (showEffectDialog && selected is SelectedTrackItem.Video) {
        val id = (selected as SelectedTrackItem.Video).clipId
        AlertDialog(
            onDismissRequest = { showEffectDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Video Effects", color = StudioColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoEffectPreset.entries.forEach { ef ->
                        Button(onClick = { vm.updateVideoClip(id) { it.copy(effect = ef) }; showEffectDialog = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(ef.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showEffectDialog = false }) { Text("Close") } }
        )
    }

    if (showAnimDialog && selected is SelectedTrackItem.Video) {
        val id = (selected as SelectedTrackItem.Video).clipId
        AlertDialog(
            onDismissRequest = { showAnimDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Clip Animation", color = StudioColors.TextPrimary) },
            text = {
                Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AnimationPreset.entries.forEach { a ->
                        Button(onClick = { vm.updateVideoClip(id) { it.copy(animation = a) }; showAnimDialog = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(a.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAnimDialog = false }) { Text("Close") } }
        )
    }

    if (showOverlayAnimDialog && selected is SelectedTrackItem.Overlay) {
        val id = (selected as SelectedTrackItem.Overlay).clipId
        AlertDialog(
            onDismissRequest = { showOverlayAnimDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Card Animation", color = StudioColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(AnimationPreset.NONE, AnimationPreset.FADE_IN, AnimationPreset.SLIDE_IN_LEFT, AnimationPreset.SLIDE_IN_RIGHT, AnimationPreset.PULSE).forEach { a ->
                        Button(onClick = { vm.updateOverlayClip(id) { it.copy(animation = a) }; showOverlayAnimDialog = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(a.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showOverlayAnimDialog = false }) { Text("Close") } }
        )
    }

    if (showTransitionDialog && selected is SelectedTrackItem.Video) {
        val id = (selected as SelectedTrackItem.Video).clipId
        AlertDialog(
            onDismissRequest = { showTransitionDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Transition", color = StudioColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransitionType.entries.forEach { t ->
                        Button(onClick = { vm.updateVideoClip(id) { it.copy(transition = t) }; showTransitionDialog = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(t.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTransitionDialog = false }) { Text("Close") } }
        )
    }

    if (showKeyframeDialog && selected is SelectedTrackItem.Video) {
        val id = (selected as SelectedTrackItem.Video).clipId
        val clip = project.videoClips.find { it.id == id }
        var scale by remember { mutableStateOf(1.12f) }
        val activeEasing = clip?.easing ?: EasingPreset.EASE_IN_OUT
        AlertDialog(
            onDismissRequest = { showKeyframeDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Keyframes & Curve (${clip?.keyframes?.size ?: 0})", color = StudioColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // < ◆ > Keyframe Jump Navigation
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { vm.jumpToPrevKeyframe() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                            Text("◀ Prev ◆", fontSize = 10.sp)
                        }
                        OutlinedButton(onClick = { vm.jumpToNextKeyframe() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                            Text("Next ◆ ▶", fontSize = 10.sp)
                        }
                    }
                    Text("Zoom Scale: ${String.format(Locale.US, "%.2fx", scale)}", color = StudioColors.TextPrimary, fontSize = 12.sp)
                    Slider(value = scale, onValueChange = { scale = it }, valueRange = 1.0f..1.8f)
                    // Live Easing Curve Graph
                    Box(modifier = Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(8.dp)).background(StudioColors.Surface).border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp)).padding(8.dp)) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val path = Path()
                            val steps = 36
                            for (s in 0..steps) {
                                val t = s.toFloat() / steps
                                val yVal = activeEasing.evaluate(t).coerceIn(-0.25f, 1.25f)
                                val px = t * size.width
                                val py = (1f - yVal) * size.height * 0.8f + size.height * 0.1f
                                if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
                            }
                            drawLine(StudioColors.Border, Offset(0f, size.height * 0.9f), Offset(size.width, size.height * 0.9f), strokeWidth = 1f)
                            drawLine(StudioColors.Border, Offset(0f, size.height * 0.1f), Offset(size.width, size.height * 0.1f), strokeWidth = 1f)
                            drawPath(path, color = StudioColors.Cyan, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(EasingPreset.entries) { ep ->
                            FilterChip(
                                selected = activeEasing == ep,
                                onClick = { vm.setVideoEasing(id, ep) },
                                label = { Text(ep.label, fontSize = 10.sp) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.addKeyframeAtPlayhead(id, scale); showKeyframeDialog = false }, modifier = Modifier.weight(1f)) { Text("Add ◆") }
                        OutlinedButton(onClick = { vm.clearKeyframes(id); showKeyframeDialog = false }, modifier = Modifier.weight(1f)) { Text("Clear") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showKeyframeDialog = false }) { Text("Close") } }
        )
    }

    if (showCropDialog && selected is SelectedTrackItem.Video) {
        val id = (selected as SelectedTrackItem.Video).clipId
        val clip = project.videoClips.find { it.id == id }
        if (clip != null) {
            val clipUri = project.assetById(clip.assetId)?.playableUri
            CapCutCropScreen(
                clip = clip,
                videoUri = clipUri,
                fallbackBitmap = activeStillBitmap,
                onDismiss = { showCropDialog = false },
                onApply = { newCrop, newRotation ->
                    vm.applyToSelectedVideos {
                        it.copy(crop = newCrop, rotation = newRotation)
                    }
                    showCropDialog = false
                }
            )
        }
    }

    if (showSpeedDialog && selected is SelectedTrackItem.Video) {
        val id = (selected as SelectedTrackItem.Video).clipId
        val clip = project.videoClips.find { it.id == id }
        if (clip != null) {
            var spd by remember { mutableStateOf(clip.speed) }
            AlertDialog(
                onDismissRequest = { showSpeedDialog = false },
                containerColor = StudioColors.SurfaceRaised,
                title = { Text("Speed (${String.format(Locale.US, "%.2fx", spd)})", color = StudioColors.TextPrimary) },
                text = { Slider(value = spd, onValueChange = { spd = it }, valueRange = 0.3f..3.0f) },
                confirmButton = { Button(onClick = { vm.updateVideoClip(id) { it.copy(speed = spd) }; showSpeedDialog = false }) { Text("Apply") } },
                dismissButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Cancel") } }
            )
        }
    }

    if (showAdjustDialog && selected is SelectedTrackItem.Video) {
        val id = (selected as SelectedTrackItem.Video).clipId
        val clip = project.videoClips.find { it.id == id }
        if (clip != null) {
            var br by remember { mutableStateOf(clip.brightness) }
            var ct by remember { mutableStateOf(clip.contrast) }
            var st by remember { mutableStateOf(clip.saturation) }
            AlertDialog(
                onDismissRequest = { showAdjustDialog = false },
                containerColor = StudioColors.SurfaceRaised,
                title = { Text("Color Adjust", color = StudioColors.TextPrimary) },
                text = {
                    Column {
                        Text("Brightness: ${String.format(Locale.US, "%.2f", br)}", color = StudioColors.TextPrimary, fontSize = 11.sp)
                        Slider(value = br, onValueChange = { br = it }, valueRange = -0.35f..0.35f)
                        Text("Contrast: ${String.format(Locale.US, "%.2f", ct)}", color = StudioColors.TextPrimary, fontSize = 11.sp)
                        Slider(value = ct, onValueChange = { ct = it }, valueRange = 0.6f..1.6f)
                        Text("Saturation: ${String.format(Locale.US, "%.2f", st)}", color = StudioColors.TextPrimary, fontSize = 11.sp)
                        Slider(value = st, onValueChange = { st = it }, valueRange = 0.0f..2.0f)
                    }
                },
                confirmButton = { Button(onClick = { vm.updateVideoClip(id) { it.copy(brightness = br, contrast = ct, saturation = st) }; showAdjustDialog = false }) { Text("Apply") } },
                dismissButton = { TextButton(onClick = { showAdjustDialog = false }) { Text("Cancel") } }
            )
        }
    }

    if (showVolumeDialog && selected is SelectedTrackItem.Audio) {
        val id = (selected as SelectedTrackItem.Audio).clipId
        val clip = project.audioClips.find { it.id == id }
        if (clip != null) {
            var vol by remember { mutableStateOf(clip.volume) }
            AlertDialog(
                onDismissRequest = { showVolumeDialog = false },
                containerColor = StudioColors.SurfaceRaised,
                title = { Text("Volume (${(vol * 100).toInt()}%) • ◆${clip.volumeKeyframes.size}", color = StudioColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Slider(value = vol, onValueChange = { vol = it }, valueRange = 0f..1.8f)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { vm.addAudioVolumeKeyframeAtPlayhead(id, vol) }, modifier = Modifier.weight(1f)) {
                                Text("Add Vol ◆", fontSize = 10.sp)
                            }
                            if (clip.volumeKeyframes.isNotEmpty()) {
                                OutlinedButton(onClick = { vm.clearAudioVolumeKeyframes(id) }, modifier = Modifier.weight(1f)) {
                                    Text("Clear ◆", fontSize = 10.sp, color = StudioColors.Primary)
                                }
                            }
                        }
                    }
                },
                confirmButton = { Button(onClick = { vm.updateAudioClip(id) { it.copy(volume = vol) }; showVolumeDialog = false }) { Text("Apply") } },
                dismissButton = { TextButton(onClick = { showVolumeDialog = false }) { Text("Cancel") } }
            )
        }
    }


    if (showMaskDialog && selected is SelectedTrackItem.Video) {
        val cid = (selected as SelectedTrackItem.Video).clipId
        val clip = project.videoClips.find { it.id == cid }
        AlertDialog(
            onDismissRequest = { showMaskDialog = false },
            containerColor = StudioColors.Surface,
            title = { Text("Mask Preset", color = StudioColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MaskPreset.entries.forEach { m ->
                        val active = clip?.mask == m
                        Surface(
                            color = if (active) StudioColors.Primary.copy(alpha = 0.25f) else StudioColors.SurfaceRaised,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                vm.updateVideoClip(cid) { it.copy(mask = m) }
                                showMaskDialog = false
                            }
                        ) {
                            Text(m.label, color = if (active) StudioColors.Gold else StudioColors.TextPrimary, modifier = Modifier.padding(10.dp), fontSize = 13.sp)
                        }
                    }
                    HorizontalDivider(color = StudioColors.Border)
                    TextButton(onClick = {
                        vm.copyGradeToAll(cid)
                        showMaskDialog = false
                    }) {
                        Text("Copy Grade & Crop to All Shots", color = StudioColors.Cyan, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMaskDialog = false }) { Text("Close") } }
        )
    }

    if (showBlendDialog && selected is SelectedTrackItem.Video) {
        val cid = (selected as SelectedTrackItem.Video).clipId
        val clip = project.videoClips.find { it.id == cid }
        AlertDialog(
            onDismissRequest = { showBlendDialog = false },
            containerColor = StudioColors.Surface,
            title = { Text("Blend Mode", color = StudioColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BlendModePreset.entries.forEach { bm ->
                        val active = clip?.blendMode == bm
                        Surface(
                            color = if (active) StudioColors.Primary.copy(alpha = 0.25f) else StudioColors.SurfaceRaised,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                vm.updateVideoClip(cid) { it.copy(blendMode = bm) }
                                showBlendDialog = false
                            }
                        ) {
                            Text(bm.label, color = if (active) StudioColors.Gold else StudioColors.TextPrimary, modifier = Modifier.padding(10.dp), fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBlendDialog = false }) { Text("Close") } }
        )
    }

    if (showSearchDialog) {
        var q by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Quick Jump / Search", color = StudioColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("shot_142, card, or marker...") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Column(modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        project.videoClips.filter { q.isBlank() || it.shotId.contains(q, ignoreCase = true) }.take(25).forEach { c ->
                            Surface(
                                color = StudioColors.Surface,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    vm.setPlayhead(c.timelineStartMs)
                                    vm.selectItem(SelectedTrackItem.Video(c.id))
                                    showSearchDialog = false
                                }
                            ) {
                                Text("VIDEO • ${c.shotId} (${formatTimePrecise(c.timelineStartMs)})", color = StudioColors.TextPrimary, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
                            }
                        }
                        project.overlayClips.filter { q.isBlank() || it.label.contains(q, ignoreCase = true) }.take(15).forEach { ov ->
                            Surface(
                                color = StudioColors.Surface,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    vm.setPlayhead(ov.startMs)
                                    vm.selectItem(SelectedTrackItem.Overlay(ov.id))
                                    showSearchDialog = false
                                }
                            ) {
                                Text("CARD • ${ov.label} (${formatTimePrecise(ov.startMs)})", color = StudioColors.Cyan, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSearchDialog = false }) { Text("Close") } }
        )
    }

    if (showSettingsDialog) {
        var topC by remember { mutableStateOf(defaultCropTop) }
        var botC by remember { mutableStateOf(defaultCropBottom) }
        val rawAsset = project.assets.firstOrNull { it.role == MediaRole.RAW_VIDEO }
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Studio Settings (v6.0)", color = StudioColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Default Subtitle Crop: Top ${topC.toInt()}% / Bot ${botC.toInt()}%", color = StudioColors.TextPrimary, fontSize = 12.sp)
                    Slider(value = topC, onValueChange = { topC = it; vm.setDefaultCrop(it, botC) }, valueRange = 0f..25f)
                    Slider(value = botC, onValueChange = { botC = it; vm.setDefaultCrop(topC, it) }, valueRange = 0f..30f)
                    Button(onClick = { vm.applyDefaultCropToAll() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Apply Default Crop to All Shots", fontSize = 11.sp)
                    }
                    HorizontalDivider(color = StudioColors.Border)
                    Text("Performance Tier Override", color = StudioColors.TextSecondary, fontSize = 11.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { FilterChip(selected = false, onClick = { vm.setDeviceTierOverride(null) }, label = { Text("Auto", fontSize = 10.sp) }) }
                        items(DeviceTier.entries) { t ->
                            FilterChip(selected = deviceTier == t, onClick = { vm.setDeviceTierOverride(t) }, label = { Text(t.name, fontSize = 10.sp) })
                        }
                    }
                    HorizontalDivider(color = StudioColors.Border)
                    if (rawAsset != null) {
                        Button(
                            onClick = { vm.generateProxyForAsset(rawAsset.id) },
                            enabled = !proxyBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (proxyBusy) "Generating 360p Proxy..." else if (rawAsset.proxyPath != null) "Regenerate 360p Proxy" else "Generate 360p Smooth Proxy", fontSize = 11.sp)
                        }
                    }
                    OutlinedButton(onClick = { vm.clearAppCache() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Clean Cache & Proxies", fontSize = 11.sp, color = StudioColors.Cyan)
                    }
                    if (undoHistoryCount > 0) {
                        OutlinedButton(onClick = { vm.undoSteps(3); showSettingsDialog = false }, modifier = Modifier.fillMaxWidth()) {
                            Text("Undo 3 Steps ($undoHistoryCount saved)", fontSize = 11.sp, color = StudioColors.Gold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSettingsDialog = false }) { Text("Done") } }
        )
    }

    if (showAudioFxDialog && selected is SelectedTrackItem.Audio) {
        val aid = (selected as SelectedTrackItem.Audio).clipId
        val au = project.audioClips.find { it.id == aid }
        AlertDialog(
            onDismissRequest = { showAudioFxDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Audio Effects & DSP", color = StudioColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AudioEffectPreset.entries.forEach { fx ->
                        val active = au?.audioEffect == fx
                        Surface(
                            color = if (active) StudioColors.Primary.copy(alpha = 0.25f) else StudioColors.Surface,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                vm.updateAudioClip(aid) { it.copy(audioEffect = fx) }
                                showAudioFxDialog = false
                            }
                        ) {
                            Text(fx.label, color = if (active) StudioColors.Gold else StudioColors.TextPrimary, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAudioFxDialog = false }) { Text("Close") } }
        )
    }

    if (showExportSheet || exportState !is ExportState.Idle) {
        val preflight = remember(project) { vm.runPreflightCheck() }
        ExportDialog(
            projectName = project.config.name,
            preflight = preflight,
            exportState = exportState,
            onStart = { vm.startExport(it) },
            onCancel = { vm.cancelExport() },
            onDismiss = { showExportSheet = false; vm.dismissExportState() }
        )
    }
}

@Composable
private fun TimeRulerRow(totalDurationMs: Long, pxPerSec: Float) {
    val totalSec = ((totalDurationMs / 1000L) + 1L).toInt()
    val stepSec = if (pxPerSec < 45f) 5 else 2
    Box(modifier = Modifier.fillMaxWidth().height(18.dp)) {
        for (s in 0..totalSec step stepSec) {
            val leftDp = (s * pxPerSec).dp
            Column(modifier = Modifier.offset(x = leftDp)) {
                Text(formatTimeShort(s * 1000L), color = StudioColors.TextSecondary, fontSize = 8.sp)
                Box(modifier = Modifier.width(1.dp).height(5.dp).background(StudioColors.Border))
            }
        }
    }
}

@Composable
private fun VideoClipStrip(
    clip: VideoClip,
    uriString: String?,
    isSelected: Boolean,
    pxPerSec: Float,
    modifier: Modifier,
    onSelect: () -> Unit,
    onTrimLeft: (Float) -> Unit,
    onTrimRight: (Float) -> Unit,
    onReorder: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val thumbCount = ((clip.durationMs / 1000f) * (pxPerSec / 56f)).toInt().coerceIn(1, 10)
    val bitmaps = remember(uriString, clip.sourceInMs, clip.durationMs, thumbCount) {
        mutableStateListOf<Bitmap?>().apply { repeat(thumbCount) { add(null) } }
    }

    LaunchedEffect(uriString, clip.sourceInMs, thumbCount) {
        if (uriString.isNullOrBlank()) return@LaunchedEffect
        val srcSpan = (clip.sourceOutMs - clip.sourceInMs).coerceAtLeast(100L)
        for (i in 0 until thumbCount) {
            val tMs = clip.sourceInMs + ((srcSpan * i) / thumbCount.coerceAtLeast(1))
            bitmaps[i] = ThumbnailCache.loadFrame(context, uriString, tMs)
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF1A2A40))
            .border(width = if (isSelected) 2.5.dp else 1.dp, color = if (isSelected) Color.White else Color(0xFF3E5E82), shape = RoundedCornerShape(6.dp))
            .clickable { onSelect() }
            .pointerInput(clip.id) {
                var accum = 0f
                detectDragGesturesAfterLongPress(
                    onDragStart = { accum = 0f; onSelect() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        accum += dragAmount.x
                        if (accum > 65f) { onReorder(1); accum = 0f }
                        else if (accum < -65f) { onReorder(-1); accum = 0f }
                    }
                )
            }
    ) {
        // Real Filmstrip Thumbnails Row
        Row(modifier = Modifier.fillMaxSize()) {
            bitmaps.forEach { bmp ->
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (bmp != null) {
                        Image(bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        // Subtle label scrim
        Box(
            modifier = Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(
                "${clip.shotId}${if (clip.shotType == "still") " ST" else " MV"}${if (clip.keyframes.isNotEmpty()) " ◆" else ""}",
                color = Color.White,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        // Left & Right White Drag-Trim Handles (when selected)
        if (isSelected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(10.dp)
                    .background(Color.White)
                    .pointerInput(clip.id) {
                        detectHorizontalDragGestures { _, dragAmount -> onTrimLeft(dragAmount) }
                    }
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(10.dp)
                    .background(Color.White)
                    .pointerInput(clip.id) {
                        detectHorizontalDragGestures { _, dragAmount -> onTrimRight(dragAmount) }
                    }
            )
        }
    }
}

private data class ToolItem(val label: String, val icon: ImageVector, val onClick: () -> Unit)

@Composable
private fun ToolStrip(items: List<ToolItem>) {
    LazyRow(
        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(items) { item ->
            Column(
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { item.onClick() }.padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(item.icon, contentDescription = item.label, tint = StudioColors.TextPrimary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.height(2.dp))
                Text(item.label, color = StudioColors.TextSecondary, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun TimelineTrackLabel(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(text, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ExportDialog(
    projectName: String,
    preflight: PreflightReport,
    exportState: ExportState,
    onStart: (ExportSettings) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    var fileName by remember { mutableStateOf(projectName.replace(" ", "_")) }
    var res by remember { mutableStateOf(ExportResolution.FHD_1080P) }
    var codec by remember { mutableStateOf(ExportCodec.FAST_X264) }
    var fps by remember { mutableStateOf(25) }
    var bitrate by remember { mutableStateOf(10f) }
    var normLoudness by remember { mutableStateOf(true) }
    var isGif by remember { mutableStateOf(false) }
    var burnCaptions by remember { mutableStateOf(true) }
    var duckBgm by remember { mutableStateOf(true) }
    val estMb = ((preflight.totalDurationMs / 1000.0) * (bitrate * 0.125)).toInt().coerceAtLeast(1)

    AlertDialog(
        onDismissRequest = { if (exportState !is ExportState.Running) onDismiss() },
        containerColor = StudioColors.SurfaceRaised,
        title = {
            Text(
                when (exportState) {
                    is ExportState.Running -> "Rendering with FFmpeg 8.1..."
                    is ExportState.Success -> "Export Complete!"
                    is ExportState.Error -> "Export Failed"
                    else -> "Export Studio (v7.0)"
                },
                color = StudioColors.TextPrimary
            )
        },
        text = {
            when (exportState) {
                is ExportState.Running -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(exportState.phase, color = StudioColors.Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    LinearProgressIndicator(progress = { exportState.progress }, modifier = Modifier.fillMaxWidth())
                    Text(exportState.detail, color = StudioColors.TextSecondary, fontSize = 12.sp)
                }
                is ExportState.Success -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Saved to: ${exportState.outputPath}", color = StudioColors.Emerald, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Render time: ${exportState.elapsedSec}s", color = StudioColors.TextSecondary, fontSize = 12.sp)
                }
                is ExportState.Error -> Text(exportState.message, color = StudioColors.Primary, fontSize = 12.sp)
                else -> Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (preflight.warnings.isNotEmpty()) {
                        Surface(
                            color = if (preflight.hasBlockers) Color(0x44EF4444) else Color(0x33F5C542),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(if (preflight.hasBlockers) "Preflight Blocker" else "Preflight Notes", color = if (preflight.hasBlockers) Color(0xFFFF8080) else StudioColors.Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                preflight.warnings.forEach { w ->
                                    Text("• $w", color = StudioColors.TextPrimary, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = !isGif, onClick = { isGif = false }, label = { Text("Video MP4", fontSize = 11.sp) })
                        FilterChip(selected = isGif, onClick = { isGif = true }, label = { Text("Animated GIF", fontSize = 11.sp) })
                    }
                    OutlinedTextField(value = fileName, onValueChange = { fileName = it }, label = { Text(if (isGif) "Output filename (.gif)" else "Output filename (.mp4)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Resolution", color = StudioColors.TextSecondary, fontSize = 11.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ExportResolution.entries) { r ->
                            FilterChip(selected = res == r, onClick = { res = r }, label = { Text(r.label, fontSize = 11.sp) })
                        }
                    }
                    if (!isGif) {
                        Text("Frame Rate (FPS)", color = StudioColors.TextSecondary, fontSize = 11.sp)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf(24, 25, 30, 50, 60)) { f ->
                                FilterChip(selected = fps == f, onClick = { fps = f }, label = { Text("${f}fps", fontSize = 11.sp) })
                            }
                        }
                        Text("Bitrate: ${bitrate.toInt()} Mbps  •  Est. ~${estMb} MB", color = StudioColors.Cyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Slider(value = bitrate, onValueChange = { bitrate = it }, valueRange = 2f..35f)
                        Text("Encoder", color = StudioColors.TextSecondary, fontSize = 11.sp)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ExportCodec.entries.forEach { c ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                        .background(if (codec == c) StudioColors.Primary.copy(alpha = 0.2f) else StudioColors.Surface)
                                        .clickable { codec = c }.padding(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = codec == c, onClick = { codec = c })
                                    Column {
                                        Text(c.label, color = StudioColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(c.subtitle, color = StudioColors.TextSecondary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = burnCaptions, onClick = { burnCaptions = !burnCaptions }, label = { Text("Bangla Subs", fontSize = 10.sp) })
                            FilterChip(selected = duckBgm, onClick = { duckBgm = !duckBgm }, label = { Text("Duck BGM", fontSize = 10.sp) })
                            FilterChip(selected = normLoudness, onClick = { normLoudness = !normLoudness }, label = { Text("-14 LUFS", fontSize = 10.sp) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (exportState) {
                is ExportState.Running -> TextButton(onClick = onCancel) { Text("Cancel", color = StudioColors.Primary) }
                is ExportState.Success, is ExportState.Error, ExportState.Cancelled -> Button(onClick = onDismiss) { Text("Done") }
                else -> Button(
                    onClick = {
                        onStart(
                            ExportSettings(
                                outputName = fileName,
                                resolution = res,
                                fps = fps,
                                codec = codec,
                                bitrateMbps = bitrate.toInt(),
                                isGif = isGif,
                                includeCaptions = burnCaptions,
                                autoDuckBgm = duckBgm,
                                normalizeLoudness = normLoudness
                            )
                        )
                    },
                    enabled = !preflight.hasBlockers,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Primary)
                ) { Text(if (isGif) "Export GIF" else "Start Render") }
            }
        },
        dismissButton = { if (exportState is ExportState.Idle) TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

fun formatTimePrecise(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSec = safe / 1000L
    return String.format(Locale.US, "%02d:%02d.%02d", totalSec / 60L, totalSec % 60L, (safe % 1000L) / 10L)
}


// ---- v9.2.0 CapCut-Style Interactive Crop / Resize Full-Screen Editor ----
@Composable
private fun CapCutCropScreen(
    clip: VideoClip,
    videoUri: String?,
    fallbackBitmap: Bitmap?,
    onDismiss: () -> Unit,
    onApply: (CropSpec, Float) -> Unit
) {
    val context = LocalContext.current
    var cropTop by remember(clip.id) { mutableStateOf(clip.crop.top / 100f) }
    var cropBottom by remember(clip.id) { mutableStateOf(clip.crop.bottom / 100f) }
    var cropLeft by remember(clip.id) { mutableStateOf(clip.crop.left / 100f) }
    var cropRight by remember(clip.id) { mutableStateOf(clip.crop.right / 100f) }
    var rotation by remember(clip.id) { mutableStateOf(clip.rotation.coerceIn(-45f, 45f)) }
    var selectedRatio by remember { mutableStateOf("Custom") }
    var scrubMs by remember(clip.id) { mutableStateOf(clip.sourceInMs) }
    var previewBmp by remember(clip.id) { mutableStateOf<Bitmap?>(fallbackBitmap) }

    val durMs = (clip.sourceOutMs - clip.sourceInMs).coerceAtLeast(1000L)

    LaunchedEffect(videoUri, scrubMs / 250L) {
        if (!videoUri.isNullOrBlank()) {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    val mmr = MediaMetadataRetriever()
                    mmr.setDataSource(context, Uri.parse(videoUri))
                    val bmp = mmr.getFrameAtTime(scrubMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    mmr.release()
                    bmp
                } catch (_: Throwable) {
                    null
                }
            }
            if (loaded != null) previewBmp = loaded
        }
    }

    fun applyAspectPreset(label: String, targetRatio: Float?) {
        selectedRatio = label
        if (targetRatio == null) return
        val srcBmp = previewBmp
        val srcRatio = if (srcBmp != null && srcBmp.height > 0) srcBmp.width.toFloat() / srcBmp.height.toFloat() else (16f / 9f)
        if (targetRatio >= srcRatio) {
            val keepH = (srcRatio / targetRatio).coerceIn(0.25f, 1f)
            val cut = (1f - keepH) / 2f
            cropTop = cut; cropBottom = cut; cropLeft = 0f; cropRight = 0f
        } else {
            val keepW = (targetRatio / srcRatio).coerceIn(0.25f, 1f)
            val cut = (1f - keepW) / 2f
            cropLeft = cut; cropRight = cut; cropTop = 0f; cropBottom = 0f
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0C10))
                .padding(top = 12.dp, bottom = 10.dp)
        ) {
            // Top bar: X  |  Resize  |  Checkmark
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = Color.White)
                }
                Text("Resize / Crop", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = {
                    onApply(
                        CropSpec(
                            top = (cropTop * 100f).coerceIn(0f, 45f),
                            bottom = (cropBottom * 100f).coerceIn(0f, 45f),
                            left = (cropLeft * 100f).coerceIn(0f, 45f),
                            right = (cropRight * 100f).coerceIn(0f, 45f)
                        ),
                        rotation
                    )
                }) {
                    Icon(Icons.Rounded.Check, contentDescription = "Apply", tint = StudioColors.Cyan)
                }
            }

            // Interactive Frame Preview with Draggable 3x3 Crop Box + Corner/Edge Handles
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = previewBmp
                val srcAspect = if (bmp != null && bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else (16f / 9f)
                Box(
                    modifier = Modifier
                        .aspectRatio(srcAspect.coerceIn(0.45f, 2.5f))
                        .fillMaxWidth()
                        .clipToBounds()
                ) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Crop preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = rotation }
                        )
                    } else {
                        Box(Modifier.fillMaxSize().background(Color(0xFF1E293B)), contentAlignment = Alignment.Center) {
                            Text("No frame preview", color = StudioColors.TextSecondary, fontSize = 12.sp)
                        }
                    }

                    // Draggable crop overlay (4 edges + 4 corners + move inside)
                    var dragMode by remember { mutableStateOf("none") }
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(clip.id) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        val l = cropLeft * w
                                        val r = (1f - cropRight) * w
                                        val t = cropTop * h
                                        val b = (1f - cropBottom) * h
                                        val tol = 56f
                                        val nearL = kotlin.math.abs(start.x - l) < tol
                                        val nearR = kotlin.math.abs(start.x - r) < tol
                                        val nearT = kotlin.math.abs(start.y - t) < tol
                                        val nearB = kotlin.math.abs(start.y - b) < tol
                                        dragMode = when {
                                            nearL && nearT -> "tl"
                                            nearR && nearT -> "tr"
                                            nearL && nearB -> "bl"
                                            nearR && nearB -> "br"
                                            nearT -> "t"
                                            nearB -> "b"
                                            nearL -> "l"
                                            nearR -> "r"
                                            start.x in l..r && start.y in t..b -> "move"
                                            else -> "none"
                                        }
                                    },
                                    onDragEnd = { dragMode = "none" },
                                    onDragCancel = { dragMode = "none" },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        val dx = dragAmount.x / w
                                        val dy = dragAmount.y / h
                                        val minKeep = 0.22f
                                        when (dragMode) {
                                            "t" -> { selectedRatio = "Custom"; cropTop = (cropTop + dy).coerceIn(0f, 1f - cropBottom - minKeep) }
                                            "b" -> { selectedRatio = "Custom"; cropBottom = (cropBottom - dy).coerceIn(0f, 1f - cropTop - minKeep) }
                                            "l" -> { selectedRatio = "Custom"; cropLeft = (cropLeft + dx).coerceIn(0f, 1f - cropRight - minKeep) }
                                            "r" -> { selectedRatio = "Custom"; cropRight = (cropRight - dx).coerceIn(0f, 1f - cropLeft - minKeep) }
                                            "tl" -> {
                                                selectedRatio = "Custom"
                                                cropTop = (cropTop + dy).coerceIn(0f, 1f - cropBottom - minKeep)
                                                cropLeft = (cropLeft + dx).coerceIn(0f, 1f - cropRight - minKeep)
                                            }
                                            "tr" -> {
                                                selectedRatio = "Custom"
                                                cropTop = (cropTop + dy).coerceIn(0f, 1f - cropBottom - minKeep)
                                                cropRight = (cropRight - dx).coerceIn(0f, 1f - cropLeft - minKeep)
                                            }
                                            "bl" -> {
                                                selectedRatio = "Custom"
                                                cropBottom = (cropBottom - dy).coerceIn(0f, 1f - cropTop - minKeep)
                                                cropLeft = (cropLeft + dx).coerceIn(0f, 1f - cropRight - minKeep)
                                            }
                                            "br" -> {
                                                selectedRatio = "Custom"
                                                cropBottom = (cropBottom - dy).coerceIn(0f, 1f - cropTop - minKeep)
                                                cropRight = (cropRight - dx).coerceIn(0f, 1f - cropLeft - minKeep)
                                            }
                                            "move" -> {
                                                val boxH = 1f - cropTop - cropBottom
                                                val boxW = 1f - cropLeft - cropRight
                                                val newTop = (cropTop + dy).coerceIn(0f, (1f - boxH).coerceAtLeast(0f))
                                                val newLeft = (cropLeft + dx).coerceIn(0f, (1f - boxW).coerceAtLeast(0f))
                                                cropTop = newTop
                                                cropBottom = (1f - boxH - newTop).coerceAtLeast(0f)
                                                cropLeft = newLeft
                                                cropRight = (1f - boxW - newLeft).coerceAtLeast(0f)
                                            }
                                        }
                                    }
                                )
                            }
                    ) {
                        val w = size.width
                        val h = size.height
                        val l = cropLeft * w
                        val r = (1f - cropRight) * w
                        val t = cropTop * h
                        val b = (1f - cropBottom) * h
                        val cw = (r - l).coerceAtLeast(1f)
                        val ch = (b - t).coerceAtLeast(1f)

                        // Dim scrim outside crop box
                        val scrim = Color.Black.copy(alpha = 0.62f)
                        if (t > 0f) drawRect(scrim, Offset(0f, 0f), Size(w, t))
                        if (b < h) drawRect(scrim, Offset(0f, b), Size(w, h - b))
                        if (l > 0f) drawRect(scrim, Offset(0f, t), Size(l, ch))
                        if (r < w) drawRect(scrim, Offset(r, t), Size(w - r, ch))

                        // Outer white border
                        drawRect(Color.White, Offset(l, t), Size(cw, ch), style = Stroke(width = 3f))

                        // Rule of thirds 3x3 grid
                        val gridCol = Color.White.copy(alpha = 0.7f)
                        drawLine(gridCol, Offset(l + cw / 3f, t), Offset(l + cw / 3f, b), strokeWidth = 1.5f)
                        drawLine(gridCol, Offset(l + cw * 2f / 3f, t), Offset(l + cw * 2f / 3f, b), strokeWidth = 1.5f)
                        drawLine(gridCol, Offset(l, t + ch / 3f), Offset(r, t + ch / 3f), strokeWidth = 1.5f)
                        drawLine(gridCol, Offset(l, t + ch * 2f / 3f), Offset(r, t + ch * 2f / 3f), strokeWidth = 1.5f)

                        // Thick CapCut L-corner handles & edge-center bars
                        val hl = 28f
                        val hw = 7f
                        // TL
                        drawLine(Color.White, Offset(l, t), Offset(l + hl, t), strokeWidth = hw)
                        drawLine(Color.White, Offset(l, t), Offset(l, t + hl), strokeWidth = hw)
                        // TR
                        drawLine(Color.White, Offset(r, t), Offset(r - hl, t), strokeWidth = hw)
                        drawLine(Color.White, Offset(r, t), Offset(r, t + hl), strokeWidth = hw)
                        // BL
                        drawLine(Color.White, Offset(l, b), Offset(l + hl, b), strokeWidth = hw)
                        drawLine(Color.White, Offset(l, b), Offset(l, b - hl), strokeWidth = hw)
                        // BR
                        drawLine(Color.White, Offset(r, b), Offset(r - hl, b), strokeWidth = hw)
                        drawLine(Color.White, Offset(r, b), Offset(r, b - hl), strokeWidth = hw)
                        // Edge center bars
                        val eb = 20f
                        drawLine(Color.White, Offset(l + cw / 2f - eb, t), Offset(l + cw / 2f + eb, t), strokeWidth = hw)
                        drawLine(Color.White, Offset(l + cw / 2f - eb, b), Offset(l + cw / 2f + eb, b), strokeWidth = hw)
                        drawLine(Color.White, Offset(l, t + ch / 2f - eb), Offset(l, t + ch / 2f + eb), strokeWidth = hw)
                        drawLine(Color.White, Offset(r, t + ch / 2f - eb), Offset(r, t + ch / 2f + eb), strokeWidth = hw)
                    }
                }

                // Live crop % badge at top-center
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        "T:${(cropTop * 100).toInt()}%  B:${(cropBottom * 100).toInt()}%  L:${(cropLeft * 100).toInt()}%  R:${(cropRight * 100).toInt()}%",
                        color = StudioColors.Cyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Timeline frame scrubber
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(formatTimePrecise(scrubMs - clip.sourceInMs), color = Color.White, fontSize = 11.sp)
                Slider(
                    value = (scrubMs - clip.sourceInMs).toFloat().coerceIn(0f, durMs.toFloat()),
                    onValueChange = { scrubMs = clip.sourceInMs + it.toLong() },
                    valueRange = 0f..durMs.toFloat(),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White)
                )
                Text(formatTimePrecise(durMs), color = StudioColors.TextSecondary, fontSize = 11.sp)
            }

            Spacer(Modifier.height(6.dp))

            // Rotate slider
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Rotate", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("${rotation.toInt()}°", color = StudioColors.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = rotation,
                    onValueChange = { rotation = if (kotlin.math.abs(it) < 1.2f) 0f else it },
                    valueRange = -45f..45f,
                    colors = SliderDefaults.colors(thumbColor = StudioColors.Cyan, activeTrackColor = StudioColors.Cyan)
                )
            }

            // Aspect ratio presets (Custom, 9:16, 16:9, 1:1, 4:3, 2.35:1)
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text("Aspect ratio", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "Custom" to null,
                        "9:16" to (9f / 16f),
                        "16:9" to (16f / 9f),
                        "1:1" to 1f,
                        "4:3" to (4f / 3f),
                        "2.35:1" to 2.35f
                    ).forEach { (label, rVal) ->
                        val active = selectedRatio == label
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0xFF1E293B) else Color(0xFF141820))
                                .border(1.5.dp, if (active) Color.White else Color.White.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                                .clickable { applyAspectPreset(label, rVal) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(label, color = Color.White, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }

            // Reset button
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.Start
            ) {
                OutlinedButton(
                    onClick = {
                        cropTop = 0f; cropBottom = 0f; cropLeft = 0f; cropRight = 0f
                        rotation = 0f
                        selectedRatio = "Custom"
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset", color = Color.White, fontSize = 11.sp)
                }
            }
        }
    }
}
