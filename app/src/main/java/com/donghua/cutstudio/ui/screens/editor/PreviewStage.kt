package com.donghua.cutstudio.ui.screens.editor

import android.graphics.Bitmap
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.donghua.cutstudio.R
import com.donghua.cutstudio.data.model.*
import com.donghua.cutstudio.engine.PreviewFxGlShader
import com.donghua.cutstudio.engine.ThumbnailCache
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.theme.StudioColors
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * v10.0.0 Live GPU Preview Stage.
 * - Real Media3 ExoPlayer inside TextureView with GlEffect / SingleColorLut (API 26+)
 * - Optional API 33+ AGSL RuntimeShader polish (vignette / chromatic / bloom / flash)
 * - Lifecycle-safe ExoPlayer pause & release
 * - Renders active PiP indicator, PNG overlay cards, Bengali captions, and center snap guides
 * - Transport bar with -0.1s / Play / +0.1s, < ◆ > keyframe jump, before/after bypass, fullscreen
 */
@OptIn(UnstableApi::class)
@Composable
fun PreviewStage(
    vm: EditorViewModel,
    project: ProjectDocument,
    playheadMs: Long,
    isPlaying: Boolean,
    selected: SelectedTrackItem?,
    statusMessage: String?,
    fullscreen: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val trackTextHidden by vm.trackTextHidden.collectAsState()
    val trackAudioMuted by vm.trackAudioMuted.collectAsState()
    val showGuides by vm.showGuides.collectAsState()
    val snapCenterX by vm.snapCenterX.collectAsState()
    val snapCenterY by vm.snapCenterY.collectAsState()
    val beforeAfterActive by vm.beforeAfterActive.collectAsState()
    val tier by vm.deviceTier.collectAsState()

    val activeMainClip = remember(project.videoClips, playheadMs) {
        project.mainVideoClips.firstOrNull { playheadMs in it.timelineStartMs until (it.timelineStartMs + it.durationMs) }
    }
    val activeMainAsset = remember(project.assets, activeMainClip) {
        activeMainClip?.let { project.assetById(it.assetId) }
    }
    val activePipClips = remember(project.videoClips, playheadMs) {
        project.pipVideoClips.filter { playheadMs in it.timelineStartMs until (it.timelineStartMs + it.durationMs) }
            .sortedBy { it.pipZOrder }
    }
    val activeOverlays = remember(project.overlayClips, playheadMs) {
        project.overlayClips.filter { playheadMs in it.startMs until (it.startMs + it.durationMs) }
    }
    val activeTexts = remember(project.textClips, playheadMs, trackTextHidden) {
        if (trackTextHidden) emptyList()
        else project.textClips.filter { playheadMs in it.startMs until (it.startMs + it.durationMs) }
    }
    val activeEffectLayer = remember(project.effectLayerClips, playheadMs) {
        project.effectLayerClips.lastOrNull { playheadMs in it.startMs until (it.startMs + it.durationMs) }
    }
    val activeLutAsset = remember(project.assets, activeMainClip, activeEffectLayer, project.config.lutAssetId) {
        val lutId = activeEffectLayer?.lutAssetId ?: activeMainClip?.lutAssetId ?: project.config.lutAssetId
        lutId?.let { project.assetById(it) }
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            setSeekParameters(SeekParameters.CLOSEST_SYNC)
            repeatMode = ExoPlayer.REPEAT_MODE_OFF
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.stop()
            exoPlayer.release()
        }
    }

    // Bind active playable URI to ExoPlayer
    val activePlayableUri = activeMainAsset?.playableUri
    var loadedUri by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(activePlayableUri) {
        if (activePlayableUri != null && activePlayableUri != loadedUri) {
            loadedUri = activePlayableUri
            exoPlayer.setMediaItem(MediaItem.fromUri(activePlayableUri))
            exoPlayer.prepare()
        } else if (activePlayableUri == null && loadedUri != null) {
            loadedUri = null
            exoPlayer.clearMediaItems()
        }
    }

    // Apply real Media3 GL effects (Brightness, Contrast, HSL, RGB, SingleColorLut) live
    val fxKey = remember(activeMainClip, activeEffectLayer, activeLutAsset, beforeAfterActive) {
        Triple(
            "${activeMainClip?.id}_${activeMainClip?.filter}_${activeMainClip?.brightness}_${activeMainClip?.contrast}_${activeMainClip?.saturation}_${activeMainClip?.temperature}_${activeMainClip?.tint}_${activeMainClip?.exposure}_${activeMainClip?.hue}_${activeMainClip?.hslHue}_${activeMainClip?.hslSat}_${activeMainClip?.hslLum}_${activeMainClip?.fade}_${activeMainClip?.brilliance}_${activeMainClip?.whites}_${activeMainClip?.blacks}",
            "${activeEffectLayer?.id}_${activeEffectLayer?.filter}_${activeEffectLayer?.brightness}_${activeEffectLayer?.contrast}_${activeEffectLayer?.saturation}",
            "${activeLutAsset?.id}_$beforeAfterActive"
        )
    }
    LaunchedEffect(fxKey) {
        val effects = PreviewFxGlShader.buildMedia3Effects(
            context = context,
            clip = activeMainClip,
            activeLayer = activeEffectLayer,
            lutAsset = activeLutAsset,
            bypassFx = beforeAfterActive
        )
        exoPlayer.setVideoEffects(effects)
    }

    // Sync volume, speed, play/pause, and seek
    LaunchedEffect(isPlaying, activeMainClip?.id, activeMainClip?.speed, activeMainClip?.muteOriginalAudio, trackAudioMuted) {
        val mute = trackAudioMuted || (activeMainClip?.muteOriginalAudio == true)
        exoPlayer.volume = if (mute) 0f else 1f
        val speed = (activeMainClip?.speed ?: 1f).coerceIn(0.25f, 4f)
        exoPlayer.playbackParameters = PlaybackParameters(speed)
        val shouldPlay = isPlaying && activeMainClip != null && activeMainClip.shotType != "still" && activePlayableUri != null
        exoPlayer.playWhenReady = shouldPlay
    }

    LaunchedEffect(activePlayableUri, activeMainClip?.id, playheadMs, isPlaying) {
        if (activeMainClip != null && activeMainClip.shotType != "still" && activePlayableUri != null) {
            val offset = (playheadMs - activeMainClip.timelineStartMs).coerceAtLeast(0L)
            val targetSrcMs = activeMainClip.sourceInMs + (offset * activeMainClip.speed).toLong()
            val curPos = exoPlayer.currentPosition
            if (!isPlaying || abs(curPos - targetSrcMs) > 350L) {
                exoPlayer.seekTo(targetSrcMs)
            }
        }
    }

    // Advance playhead clock when playing
    LaunchedEffect(isPlaying, project.totalDurationMs, tier.previewTickMs) {
        if (!isPlaying) return@LaunchedEffect
        val tick = tier.previewTickMs.coerceIn(16L, 50L)
        while (isPlaying) {
            delay(tick)
            val next = vm.playheadMs.value + tick
            if (next >= project.totalDurationMs) {
                vm.setPlayhead(0L)
                vm.setPlaying(false)
                break
            }
            vm.setPlayhead(next)
        }
    }

    // Still-frame bitmap cache for crisp STILL/FREEZE playback
    var stillBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(activeMainClip?.id, activeMainClip?.shotType, activePlayableUri) {
        if (activeMainClip != null && activeMainClip.shotType == "still" && activePlayableUri != null) {
            stillBitmap = ThumbnailCache.getCachedStill(activePlayableUri, activeMainClip.sourceInMs)
                ?: ThumbnailCache.loadStillFrame(context, activePlayableUri, activeMainClip.sourceInMs)
        } else {
            stillBitmap = null
        }
    }

    val aspectRatio = remember(project.config.aspectRatio) {
        when (project.config.aspectRatio) {
            "9:16" -> 9f / 16f
            "1:1" -> 1f
            "4:5" -> 4f / 5f
            else -> 16f / 9f
        }
    }

    val interpolated = remember(activeMainClip, playheadMs) {
        activeMainClip?.let { vm.interpolateTransform(it, playheadMs) }
    }

    val agslModifier = PreviewFxGlShader.agslPolishModifier(
        clip = activeMainClip,
        activeLayer = activeEffectLayer,
        bypassFx = beforeAfterActive
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black)
    ) {
        // Video Canvas Container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF06070A)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(vertical = if (fullscreen) 0.dp else 4.dp)
                    .aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(if (fullscreen) 0.dp else 6.dp))
                    .background(Color.Black)
                    .then(agslModifier)
            ) {
                val transformMod = if (interpolated != null && activeMainClip != null) {
                    Modifier.graphicsLayer {
                        scaleX = interpolated.scale * if (activeMainClip.mirror) -1f else 1f
                        scaleY = interpolated.scale
                        rotationZ = interpolated.rotation
                        translationX = interpolated.posX * size.width * 0.5f
                        translationY = interpolated.posY * size.height * 0.5f
                        alpha = interpolated.opacity.coerceIn(0f, 1f)
                    }
                } else {
                    Modifier
                }

                if (activeMainClip?.shotType == "still" && stillBitmap != null) {
                    Image(
                        bitmap = stillBitmap!!.asImageBitmap(),
                        contentDescription = "Still preview frame",
                        contentScale = if (project.config.fitMode == CanvasFitMode.FIT_BLACK) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().then(transformMod)
                    )
                } else if (activePlayableUri != null) {
                    AndroidView(
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView).apply {
                                player = exoPlayer
                                useController = false
                            }
                        },
                        update = { view ->
                            if (view.player !== exoPlayer) view.player = exoPlayer
                        },
                        modifier = Modifier.fillMaxSize().then(transformMod)
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Rounded.MovieFilter,
                            contentDescription = null,
                            tint = StudioColors.TextSecondary.copy(alpha = 0.6f),
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (project.mainVideoClips.isEmpty()) "Add a video or import JSON" else "Media unlinked",
                            color = StudioColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }

                // PiP Video Badges / Thumbnails
                activePipClips.forEach { pip ->
                    val pipAsset = project.assetById(pip.assetId)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .fillMaxWidth(0.28f)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCC1D2230))
                            .border(1.5.dp, StudioColors.Cyan, RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "PiP: ${pip.shotId}",
                            color = StudioColors.Cyan,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        if (pipAsset?.isLinked == true) {
                            Icon(
                                Icons.Rounded.PictureInPictureAlt,
                                contentDescription = "PiP clip",
                                tint = Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp).size(12.dp)
                            )
                        }
                    }
                }

                // PNG Overlay Cards
                activeOverlays.forEach { ov ->
                    val asset = project.assetById(ov.assetId)
                    val model: Any? = when {
                        !asset?.cachedPath.isNullOrBlank() -> File(asset!!.cachedPath!!)
                        !asset?.safUri.isNullOrBlank() -> asset!!.safUri
                        else -> null
                    }
                    if (model != null) {
                        AsyncImage(
                            model = model,
                            contentDescription = ov.label,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth(0.45f * ov.scale.coerceIn(0.4f, 1.8f))
                                .align(Alignment.TopStart)
                                .graphicsLayer {
                                    translationX = ov.posX * size.width
                                    translationY = ov.posY * size.height
                                    rotationZ = ov.rotation
                                    alpha = ov.opacity.coerceIn(0f, 1f)
                                }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xCC1E293B))
                                .border(1.dp, StudioColors.Gold, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(ov.label.ifBlank { ov.expectedFileName }, color = StudioColors.Gold, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Text / Bengali Captions
                activeTexts.forEach { tc ->
                    val fg = parseHexColor(tc.colorHex, Color.White)
                    val boxColor = parseHexColor(tc.boxColorHex, Color.Black).copy(alpha = tc.bgAlpha.coerceIn(0f, 1f))
                    val shadowColor = parseHexColor(tc.shadowColorHex, Color.Black)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth(0.92f)
                            .graphicsLayer {
                                translationX = tc.posX * size.width * 0.4f
                                translationY = tc.posY * size.height * 0.85f
                                scaleX = tc.scale.coerceIn(0.5f, 2.5f)
                                scaleY = tc.scale.coerceIn(0.5f, 2.5f)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tc.text,
                            color = fg,
                            textAlign = TextAlign.Center,
                            fontSize = (tc.fontSizeSp * 0.72f).sp,
                            fontWeight = if (tc.bold) FontWeight.Bold else FontWeight.Normal,
                            style = TextStyle(
                                shadow = if (tc.shadowRadius > 0.1f) {
                                    Shadow(color = shadowColor, offset = Offset(1f, 2f), blurRadius = tc.shadowRadius * 2f)
                                } else null
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(boxColor)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                // Safe-zone & Center Snap Guides
                if (showGuides || snapCenterX || snapCenterY) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val guideColor = StudioColors.Cyan.copy(alpha = 0.65f)
                        if (showGuides || snapCenterX) {
                            drawLine(guideColor, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = 2f)
                        }
                        if (showGuides || snapCenterY) {
                            drawLine(guideColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 2f)
                        }
                    }
                }

                // Active effect badge indicator
                if (activeMainClip != null && (activeMainClip.filter != ColorFilterPreset.NONE || activeMainClip.effect != VideoEffectPreset.NONE || activeEffectLayer != null)) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xB30F172A))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (beforeAfterActive) "ORIGINAL" else "FX ON",
                            color = if (beforeAfterActive) StudioColors.Gold else StudioColors.Cyan,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Transport & Action Popup Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(StudioColors.Surface)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Timecode + inline status popup
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "${fmtTimecode(playheadMs)} / ${fmtTimecode(project.totalDurationMs)}",
                    color = StudioColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                AnimatedVisibility(visible = !statusMessage.isNullOrBlank(), enter = fadeIn(), exit = fadeOut()) {
                    Text(
                        text = " • ${statusMessage ?: ""}",
                        color = StudioColors.Cyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            // Center: -0.1s | Play/Pause | +0.1s
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { vm.nudgePlayhead(-100L) },
                    modifier = Modifier.testTag("nudge_back_button")
                ) {
                    Icon(Icons.Rounded.Replay, contentDescription = "Back 0.1s", tint = StudioColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(StudioColors.Primary)
                        .clickable { vm.togglePlaying() }
                        .testTag("play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = { vm.nudgePlayhead(100L) },
                    modifier = Modifier.testTag("nudge_forward_button")
                ) {
                    Icon(Icons.Rounded.Forward5, contentDescription = "Forward 0.1s", tint = StudioColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }

            // Right: < ◆ > keyframe jump + Before/After hold + Fullscreen
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected is SelectedTrackItem.Video) {
                    IconButton(onClick = { vm.jumpToPrevKeyframe() }) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Prev keyframe", tint = StudioColors.Gold, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { vm.addOrUpdateKeyframeAtPlayhead() }) {
                        Icon(Icons.Rounded.Diamond, contentDescription = "Add keyframe", tint = StudioColors.Gold, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { vm.jumpToNextKeyframe() }) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next keyframe", tint = StudioColors.Gold, modifier = Modifier.size(18.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    vm.setBeforeAfter(true)
                                    tryAwaitRelease()
                                    vm.setBeforeAfter(false)
                                }
                            )
                        }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Compare,
                        contentDescription = "Hold for before/after",
                        tint = if (beforeAfterActive) StudioColors.Gold else StudioColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = { vm.toggleFullscreenPreview() }) {
                    Icon(
                        if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        contentDescription = "Toggle fullscreen preview",
                        tint = StudioColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

private fun parseHexColor(hex: String, fallback: Color): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)

fun fmtTimecode(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val min = safe / 60_000L
    val sec = (safe % 60_000L) / 1_000L
    val tenths = (safe % 1_000L) / 100L
    return String.format(Locale.US, "%02d:%02d.%d", min, sec, tenths)
}
