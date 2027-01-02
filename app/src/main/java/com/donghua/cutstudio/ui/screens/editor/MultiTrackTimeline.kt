package com.donghua.cutstudio.ui.screens.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.*
import com.donghua.cutstudio.engine.ThumbnailCache
import com.donghua.cutstudio.engine.WaveformCache
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.theme.StudioColors
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * v10.0.0 8-Track CapCut-Style Timeline with Viewport Culling.
 * Tracks:
 * 1. Main Video (with filmstrip thumbnails)
 * 2. PiP / Overlay Video
 * 3. Sticker / PNG Cards
 * 4. Text / Bengali Captions
 * 5. Effects / Adjustment Layer
 * 6. Audio VO (with real PCM waveforms)
 * 7. Audio BGM (with waveforms + auto-duck badge)
 * 8. Audio SFX (with waveforms)
 *
 * Features fixed center vertical playhead, pinch-to-zoom (0.2x–8x),
 * viewport culling for 272+ shot episodes, snap haptics, and expandable height.
 */
@Composable
fun MultiTrackTimeline(
    vm: EditorViewModel,
    project: ProjectDocument,
    playheadMs: Long,
    timelineZoom: Float,
    selected: SelectedTrackItem?,
    expanded: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scrollState = rememberScrollState()
    val vScroll = rememberScrollState()
    val snapEnabled by vm.snapEnabled.collectAsState()
    val multiSelect by vm.multiSelectMode.collectAsState()
    val selectedIds by vm.selectedVideoIds.collectAsState()
    val trackVideoLocked by vm.trackVideoLocked.collectAsState()
    val trackAudioMuted by vm.trackAudioMuted.collectAsState()

    val dpPerSec = (68f * timelineZoom).coerceIn(14f, 540f)
    val pxPerMs = with(density) { (dpPerSec.dp.toPx()) / 1000f }
    val totalMs = project.totalDurationMs.coerceAtLeast(10_000L)
    val contentWidthDp = ((totalMs / 1000f) * dpPerSec).dp

    // Sync scroll position from playhead when playing
    val isPlaying by vm.isPlaying.collectAsState()
    LaunchedEffect(playheadMs, isPlaying, pxPerMs) {
        if (isPlaying) {
            val targetPx = (playheadMs * pxPerMs).toInt()
            if (abs(scrollState.value - targetPx) > 4) {
                scrollState.scrollTo(targetPx)
            }
        }
    }

    // Update playhead from manual scroll + haptic snap on clip boundaries
    var lastSnapMs by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(scrollState.value, isPlaying, pxPerMs) {
        if (!isPlaying && pxPerMs > 0f) {
            val ms = (scrollState.value / pxPerMs).toLong().coerceIn(0L, totalMs)
            if (snapEnabled && project.videoClips.size <= 400) {
                val snapHit = project.mainVideoClips.firstOrNull {
                    abs(it.timelineStartMs - ms) < 60L || abs((it.timelineStartMs + it.durationMs) - ms) < 60L
                }
                if (snapHit != null && abs(lastSnapMs - ms) > 120L) {
                    lastSnapMs = ms
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
            vm.setPlayhead(ms)
        }
    }

    // Viewport culling window [visStartMs, visEndMs]
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0C0E14))
    ) {
        val halfW = maxWidth / 2
        val halfWPx = with(density) { halfW.toPx() }
        val visStartMs = (((scrollState.value - halfWPx) / pxPerMs).toLong() - 2000L).coerceAtLeast(0L)
        val visEndMs = (((scrollState.value + halfWPx * 3f) / pxPerMs).toLong() + 2000L).coerceAtMost(totalMs + 2000L)

        val visibleMainClips = remember(project.videoClips, visStartMs, visEndMs) {
            project.mainVideoClips.filter { (it.timelineStartMs + it.durationMs) >= visStartMs && it.timelineStartMs <= visEndMs }
        }
        val visiblePipClips = remember(project.videoClips, visStartMs, visEndMs) {
            project.pipVideoClips.filter { (it.timelineStartMs + it.durationMs) >= visStartMs && it.timelineStartMs <= visEndMs }
        }
        val visibleOverlays = remember(project.overlayClips, visStartMs, visEndMs) {
            project.overlayClips.filter { (it.startMs + it.durationMs) >= visStartMs && it.startMs <= visEndMs }
        }
        val visibleTexts = remember(project.textClips, visStartMs, visEndMs) {
            project.textClips.filter { (it.startMs + it.durationMs) >= visStartMs && it.startMs <= visEndMs }
        }
        val visibleEffects = remember(project.effectLayerClips, visStartMs, visEndMs) {
            project.effectLayerClips.filter { (it.startMs + it.durationMs) >= visStartMs && it.startMs <= visEndMs }
        }
        val visibleVo = remember(project.audioClips, visStartMs, visEndMs) {
            project.audioClips.filter { it.trackType == "vo" && (it.startMs + it.durationMs) >= visStartMs && it.startMs <= visEndMs }
        }
        val visibleBgm = remember(project.audioClips, visStartMs, visEndMs) {
            project.audioClips.filter { it.trackType == "bgm" && (it.startMs + it.durationMs) >= visStartMs && it.startMs <= visEndMs }
        }
        val visibleSfx = remember(project.audioClips, visStartMs, visEndMs) {
            project.audioClips.filter { it.trackType == "sfx" && (it.startMs + it.durationMs) >= visStartMs && it.startMs <= visEndMs }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Compact Timeline Header: Zoom % + Snap + Lock + Expand
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(StudioColors.SurfaceRaised)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "TIMELINE • ${String.format("%.1fx", timelineZoom)}",
                        color = StudioColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${visibleMainClips.size}/${project.mainVideoClips.size} shots",
                        color = StudioColors.Cyan,
                        fontSize = 9.sp
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.toggleSnap() }) {
                        Icon(
                            Icons.Rounded.CenterFocusStrong,
                            contentDescription = "Toggle snap",
                            tint = if (snapEnabled) StudioColors.Gold else StudioColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = { vm.toggleVideoLock() }) {
                        Icon(
                            if (trackVideoLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = "Lock video track",
                            tint = if (trackVideoLocked) StudioColors.Primary else StudioColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = { vm.toggleAudioMuteAll() }) {
                        Icon(
                            if (trackAudioMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                            contentDescription = "Mute all audio",
                            tint = if (trackAudioMuted) StudioColors.Primary else StudioColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = { vm.toggleTimelineExpanded() }) {
                        Icon(
                            if (expanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                            contentDescription = "Expand timeline",
                            tint = StudioColors.TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Scrollable Multi-Track Canvas with Pinch-to-Zoom
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(timelineZoom) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (abs(zoom - 1f) > 0.01f) {
                                vm.setTimelineZoom(timelineZoom * zoom)
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(scrollState)
                ) {
                    Spacer(Modifier.width(halfW))
                    Column(
                        modifier = Modifier
                            .width(contentWidthDp)
                            .verticalScroll(vScroll)
                            .padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Time Ruler & Beat Markers
                        TimeRulerRow(totalMs, dpPerSec, project.markers, onMarkerTap = { vm.setPlayhead(it.timeMs) })

                        // Track 1: Main Video
                        TrackLaneBox(label = "VIDEO", accent = StudioColors.Primary, height = 46.dp) {
                            visibleMainClips.forEach { clip ->
                                val asset = project.assetById(clip.assetId)
                                val isSel = (selected as? SelectedTrackItem.Video)?.clipId == clip.id || (multiSelect && clip.id in selectedIds)
                                VideoClipBar(
                                    clip = clip,
                                    asset = asset,
                                    dpPerSec = dpPerSec,
                                    isSelected = isSel,
                                    accentColor = StudioColors.Primary,
                                    onClick = {
                                        if (trackVideoLocked) return@VideoClipBar
                                        if (multiSelect) vm.toggleMultiSelectClip(clip.id)
                                        else vm.selectItem(SelectedTrackItem.Video(clip.id))
                                    }
                                )
                            }
                        }

                        // Track 2: PiP / Overlay Video
                        TrackLaneBox(label = "PiP", accent = StudioColors.Cyan, height = 30.dp) {
                            visiblePipClips.forEach { clip ->
                                val isSel = (selected as? SelectedTrackItem.Video)?.clipId == clip.id
                                SimpleTimelineChip(
                                    startMs = clip.timelineStartMs,
                                    durationMs = clip.durationMs,
                                    dpPerSec = dpPerSec,
                                    label = "PiP ${clip.shotId}",
                                    color = StudioColors.Cyan,
                                    selected = isSel,
                                    height = 26.dp,
                                    onClick = { vm.selectItem(SelectedTrackItem.Video(clip.id)) }
                                )
                            }
                        }

                        // Track 3: Sticker / PNG Overlay Cards
                        TrackLaneBox(label = "CARDS", accent = StudioColors.Gold, height = 28.dp) {
                            visibleOverlays.forEach { ov ->
                                val isSel = (selected as? SelectedTrackItem.Overlay)?.clipId == ov.id
                                SimpleTimelineChip(
                                    startMs = ov.startMs,
                                    durationMs = ov.durationMs,
                                    dpPerSec = dpPerSec,
                                    label = ov.label.ifBlank { ov.expectedFileName },
                                    color = StudioColors.Gold,
                                    selected = isSel,
                                    height = 24.dp,
                                    onClick = { vm.selectItem(SelectedTrackItem.Overlay(ov.id)) }
                                )
                            }
                        }

                        // Track 4: Text / Bengali Captions
                        TrackLaneBox(label = "TEXT", accent = Color(0xFF38BDF8), height = 26.dp) {
                            visibleTexts.forEach { tc ->
                                val isSel = (selected as? SelectedTrackItem.Text)?.clipId == tc.id
                                SimpleTimelineChip(
                                    startMs = tc.startMs,
                                    durationMs = tc.durationMs,
                                    dpPerSec = dpPerSec,
                                    label = tc.text,
                                    color = Color(0xFF38BDF8),
                                    selected = isSel,
                                    height = 22.dp,
                                    onClick = { vm.selectItem(SelectedTrackItem.Text(tc.id)) }
                                )
                            }
                        }

                        // Track 5: Effects / Adjustment Layer
                        TrackLaneBox(label = "FX", accent = StudioColors.Purple, height = 26.dp) {
                            visibleEffects.forEach { fx ->
                                val isSel = (selected as? SelectedTrackItem.EffectLayer)?.clipId == fx.id
                                SimpleTimelineChip(
                                    startMs = fx.startMs,
                                    durationMs = fx.durationMs,
                                    dpPerSec = dpPerSec,
                                    label = "FX: ${fx.label}",
                                    color = StudioColors.Purple,
                                    selected = isSel,
                                    height = 22.dp,
                                    onClick = { vm.selectItem(SelectedTrackItem.EffectLayer(fx.id)) }
                                )
                            }
                        }

                        // Track 6: Audio VO
                        TrackLaneBox(label = "VO", accent = StudioColors.Emerald, height = 30.dp) {
                            visibleVo.forEach { au ->
                                AudioClipBar(
                                    clip = au,
                                    asset = project.assetById(au.assetId),
                                    dpPerSec = dpPerSec,
                                    color = StudioColors.Emerald,
                                    selected = (selected as? SelectedTrackItem.Audio)?.clipId == au.id,
                                    onClick = { vm.selectItem(SelectedTrackItem.Audio(au.id)) }
                                )
                            }
                        }

                        // Track 7: Audio BGM
                        TrackLaneBox(label = "BGM", accent = Color(0xFF818CF8), height = 30.dp) {
                            visibleBgm.forEach { au ->
                                AudioClipBar(
                                    clip = au,
                                    asset = project.assetById(au.assetId),
                                    dpPerSec = dpPerSec,
                                    color = Color(0xFF818CF8),
                                    selected = (selected as? SelectedTrackItem.Audio)?.clipId == au.id,
                                    onClick = { vm.selectItem(SelectedTrackItem.Audio(au.id)) }
                                )
                            }
                        }

                        // Track 8: Audio SFX
                        TrackLaneBox(label = "SFX", accent = Color(0xFFFB923C), height = 28.dp) {
                            visibleSfx.forEach { au ->
                                AudioClipBar(
                                    clip = au,
                                    asset = project.assetById(au.assetId),
                                    dpPerSec = dpPerSec,
                                    color = Color(0xFFFB923C),
                                    selected = (selected as? SelectedTrackItem.Audio)?.clipId == au.id,
                                    onClick = { vm.selectItem(SelectedTrackItem.Audio(au.id)) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(halfW))
                }

                // Fixed Center Vertical Playhead Line
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(Color.White)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .size(width = 10.dp, height = 8.dp)
                        .clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                        .background(StudioColors.Cyan)
                )
            }
        }
    }
}

@Composable
private fun TimeRulerRow(
    totalMs: Long,
    dpPerSec: Float,
    markers: List<TimelineMarker>,
    onMarkerTap: (TimelineMarker) -> Unit
) {
    val stepSec = when {
        dpPerSec < 24f -> 10
        dpPerSec < 48f -> 5
        dpPerSec < 120f -> 2
        else -> 1
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .background(Color(0xFF11141C))
    ) {
        val totalSec = (totalMs / 1000L).toInt()
        for (sec in 0..totalSec step stepSec) {
            Text(
                text = String.format("%02d:%02d", sec / 60, sec % 60),
                color = StudioColors.TextSecondary,
                fontSize = 8.sp,
                modifier = Modifier
                    .offset(x = (sec * dpPerSec).dp)
                    .padding(top = 2.dp)
            )
        }
        markers.forEach { m ->
            Box(
                modifier = Modifier
                    .offset(x = ((m.timeMs / 1000f) * dpPerSec).dp)
                    .size(width = 10.dp, height = 16.dp)
                    .clickable { onMarkerTap(m) },
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(StudioColors.Gold)
                )
            }
        }
    }
}

@Composable
private fun TrackLaneBox(
    label: String,
    accent: Color,
    height: Dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(StudioColors.Surface.copy(alpha = 0.6f))
    ) {
        content()
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 2.dp, top = 2.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xB3000000))
                .padding(horizontal = 3.dp, vertical = 1.dp)
        ) {
            Text(label, color = accent, fontSize = 7.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun VideoClipBar(
    clip: VideoClip,
    asset: MediaAsset?,
    dpPerSec: Float,
    isSelected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val xDp = ((clip.timelineStartMs / 1000f) * dpPerSec).dp
    val wDp = ((clip.durationMs / 1000f) * dpPerSec).coerceAtLeast(24f).dp
    val playableUri = asset?.playableUri

    var thumb by remember(playableUri, clip.sourceInMs) {
        mutableStateOf<Bitmap?>(playableUri?.let { ThumbnailCache.getCached(it, clip.sourceInMs) })
    }
    LaunchedEffect(playableUri, clip.sourceInMs) {
        if (thumb == null && playableUri != null) {
            delay(40L)
            thumb = ThumbnailCache.loadFrame(context, playableUri, clip.sourceInMs)
        }
    }

    Box(
        modifier = Modifier
            .offset(x = xDp)
            .width(wDp)
            .height(44.dp)
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF1F2433))
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) Color.White else accentColor.copy(alpha = 0.65f),
                shape = RoundedCornerShape(6.dp)
            )
            .clickable { onClick() }
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!.asImageBitmap(),
                contentDescription = clip.shotId,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isSelected) accentColor.copy(alpha = 0.18f) else Color(0x33000000))
        )
        Text(
            text = "${clip.shotId}${if (clip.keyframes.isNotEmpty()) " ◆" else ""}",
            color = Color.White,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun SimpleTimelineChip(
    startMs: Long,
    durationMs: Long,
    dpPerSec: Float,
    label: String,
    color: Color,
    selected: Boolean,
    height: Dp,
    onClick: () -> Unit
) {
    val xDp = ((startMs / 1000f) * dpPerSec).dp
    val wDp = ((durationMs / 1000f) * dpPerSec).coerceAtLeast(22f).dp
    Box(
        modifier = Modifier
            .offset(x = xDp)
            .width(wDp)
            .height(height)
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = if (selected) 0.42f else 0.24f))
            .border(if (selected) 1.5.dp else 1.dp, if (selected) Color.White else color.copy(alpha = 0.8f), RoundedCornerShape(5.dp))
            .clickable { onClick() }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun AudioClipBar(
    clip: AudioClip,
    asset: MediaAsset?,
    dpPerSec: Float,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val xDp = ((clip.startMs / 1000f) * dpPerSec).dp
    val wDp = ((clip.durationMs / 1000f) * dpPerSec).coerceAtLeast(24f).dp
    val uriStr = asset?.rawExportUri

    var peaks by remember(uriStr) { mutableStateOf<FloatArray?>(uriStr?.let { WaveformCache.getCached(it, 96) }) }
    LaunchedEffect(uriStr) {
        if (peaks == null && uriStr != null) {
            peaks = WaveformCache.loadWaveform(context, uriStr, 96)
        }
    }

    Box(
        modifier = Modifier
            .offset(x = xDp)
            .width(wDp)
            .height(28.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = if (clip.muted) 0.08f else 0.22f))
            .border(if (selected) 1.5.dp else 1.dp, if (selected) Color.White else color.copy(alpha = 0.75f), RoundedCornerShape(5.dp))
            .clickable { onClick() }
    ) {
        if (peaks != null && peaks!!.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 3.dp)) {
                val arr = peaks!!
                val step = size.width / arr.size
                val mid = size.height / 2f
                arr.forEachIndexed { i, amp ->
                    val h = (amp * mid).coerceAtLeast(1.5f)
                    val x = i * step
                    drawLine(
                        color = color.copy(alpha = if (clip.muted) 0.25f else 0.85f),
                        start = Offset(x, mid - h),
                        end = Offset(x, mid + h),
                        strokeWidth = maxOf(1f, step * 0.55f)
                    )
                }
            }
        }
        Text(
            text = "${if (clip.muted) "🔇 " else ""}${clip.label}${if (clip.autoDuck) " (Duck)" else ""}",
            color = Color.White,
            fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}
