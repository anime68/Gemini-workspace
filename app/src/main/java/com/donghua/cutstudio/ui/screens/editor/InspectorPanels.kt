package com.donghua.cutstudio.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.*
import com.donghua.cutstudio.engine.PreviewFxMapper
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.theme.StudioColors
import java.util.Locale

/**
 * v10.0.0 Context Inspector Panels.
 * Covers Color Adjust (16 params + HSL + LUT), Filters, Video Effects, Masks + Feather/Invert,
 * Chroma Key, Speed/Reverse, Crop/Rotate/Mirror, Audio DSP, Bengali Text Styling, Overlay, EffectLayer.
 */
@Composable
fun InspectorPanel(
    vm: EditorViewModel,
    project: ProjectDocument,
    selected: SelectedTrackItem?,
    activeTab: String,
    onAddLut: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selected == null || activeTab == "edit") return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .background(StudioColors.SurfaceRaised)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                activeTab.replace("_", " ").uppercase(Locale.US),
                color = StudioColors.Cyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close inspector", tint = StudioColors.TextSecondary, modifier = Modifier.size(18.dp))
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (selected) {
                is SelectedTrackItem.Video -> {
                    val clip = project.videoClips.find { it.id == selected.clipId } ?: return@Column
                    when (activeTab) {
                        "adjust" -> VideoColorAdjustPanel(vm, clip, onAddLut)
                        "filter" -> VideoFilterPanel(vm, clip)
                        "effect" -> VideoEffectPanel(vm, clip)
                        "mask" -> VideoMaskPanel(vm, clip)
                        "chroma" -> VideoChromaPanel(vm, clip)
                        "speed" -> VideoSpeedPanel(vm, clip)
                        "transform" -> VideoTransformPanel(vm, clip)
                    }
                }
                is SelectedTrackItem.Audio -> {
                    val au = project.audioClips.find { it.id == selected.clipId } ?: return@Column
                    AudioDspPanel(vm, au)
                }
                is SelectedTrackItem.Text -> {
                    val tc = project.textClips.find { it.id == selected.clipId } ?: return@Column
                    TextStylePanel(vm, tc)
                }
                is SelectedTrackItem.Overlay -> {
                    val ov = project.overlayClips.find { it.id == selected.clipId } ?: return@Column
                    OverlayInspectorPanel(vm, ov)
                }
                is SelectedTrackItem.EffectLayer -> {
                    val fx = project.effectLayerClips.find { it.id == selected.clipId } ?: return@Column
                    EffectLayerPanel(vm, fx)
                }
            }
        }
    }
}

@Composable
private fun VideoColorAdjustPanel(vm: EditorViewModel, clip: VideoClip, onAddLut: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = onAddLut, modifier = Modifier.height(48.dp)) {
            Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (clip.lutAssetId != null) "Replace .cube LUT" else "Import .cube LUT", fontSize = 11.sp)
        }
        if (clip.lutAssetId != null) {
            TextButton(onClick = { vm.updateVideoClip(clip.id) { it.copy(lutAssetId = null) } }) {
                Text("Clear LUT", fontSize = 11.sp, color = StudioColors.Primary)
            }
        }
    }
    CompactSlider("Brightness", clip.brightness, -0.5f..0.5f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(brightness = v) } }
    CompactSlider("Contrast", clip.contrast, 0.4f..2.2f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(contrast = v) } }
    CompactSlider("Saturation", clip.saturation, 0f..2.5f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(saturation = v) } }
    CompactSlider("Exposure", clip.exposure, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(exposure = v) } }
    CompactSlider("Temperature", clip.temperature, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(temperature = v) } }
    CompactSlider("Tint", clip.tint, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(tint = v) } }
    CompactSlider("Highlights", clip.highlights, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(highlights = v) } }
    CompactSlider("Shadows", clip.shadows, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(shadows = v) } }
    CompactSlider("Whites", clip.whites, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(whites = v) } }
    CompactSlider("Blacks", clip.blacks, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(blacks = v) } }
    CompactSlider("Brilliance", clip.brilliance, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(brilliance = v) } }
    CompactSlider("Clarity", clip.clarity, 0f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(clarity = v) } }
    CompactSlider("Sharpen", clip.sharpen, 0f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(sharpen = v) } }
    CompactSlider("Hue", clip.hue, -180f..180f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(hue = v) } }
    CompactSlider("Vignette", clip.vignette, 0f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(vignette = v) } }
    CompactSlider("Grain", clip.grain, 0f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(grain = v) } }
    CompactSlider("Fade", clip.fade, 0f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(fade = v) } }
    CompactSlider("HSL Hue", clip.hslHue, -180f..180f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(hslHue = v) } }
    CompactSlider("HSL Sat", clip.hslSat, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(hslSat = v) } }
    CompactSlider("HSL Lum", clip.hslLum, -1f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(hslLum = v) } }
}

@Composable
private fun VideoFilterPanel(vm: EditorViewModel, clip: VideoClip) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        ColorFilterPreset.entries.forEach { preset ->
            val sel = clip.filter == preset
            Box(
                modifier = Modifier
                    .width(74.dp)
                    .height(54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(PreviewFxMapper.filterGradient(preset)))
                    .border(if (sel) 2.dp else 1.dp, if (sel) Color.White else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { vm.updateVideoClip(clip.id) { it.copy(filter = preset) } }
                    .padding(6.dp),
                contentAlignment = Alignment.BottomStart
            ) {
                Text(preset.label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun VideoEffectPanel(vm: EditorViewModel, clip: VideoClip) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        VideoEffectPreset.entries.forEach { fx ->
            val sel = clip.effect == fx
            FilterChip(
                selected = sel,
                onClick = { vm.updateVideoClip(clip.id) { it.copy(effect = fx) } },
                label = { Text(fx.label, fontSize = 11.sp) }
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = clip.enhanceQuality,
            onClick = { vm.updateVideoClip(clip.id) { it.copy(enhanceQuality = !it.enhanceQuality) } },
            label = { Text("Enhance HD", fontSize = 10.sp) }
        )
        FilterChip(
            selected = clip.reduceVideoNoise,
            onClick = { vm.updateVideoClip(clip.id) { it.copy(reduceVideoNoise = !it.reduceVideoNoise) } },
            label = { Text("Denoise", fontSize = 10.sp) }
        )
    }
}

@Composable
private fun VideoMaskPanel(vm: EditorViewModel, clip: VideoClip) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        MaskPreset.entries.forEach { m ->
            FilterChip(
                selected = clip.mask == m,
                onClick = { vm.updateVideoClip(clip.id) { it.copy(mask = m) } },
                label = { Text(m.label, fontSize = 11.sp) }
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(
            selected = clip.maskInvert,
            onClick = { vm.updateVideoClip(clip.id) { it.copy(maskInvert = !it.maskInvert) } },
            label = { Text("Invert Mask", fontSize = 10.sp) }
        )
    }
    CompactSlider("Mask Feather", clip.maskFeather, 0f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(maskFeather = v) } }
}

@Composable
private fun VideoChromaPanel(vm: EditorViewModel, clip: VideoClip) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(
            selected = clip.chromaKeyEnabled,
            onClick = { vm.updateVideoClip(clip.id) { it.copy(chromaKeyEnabled = !it.chromaKeyEnabled) } },
            label = { Text(if (clip.chromaKeyEnabled) "Chroma Key ON" else "Enable Chroma Key", fontSize = 11.sp) }
        )
        listOf("#00FF00" to "Green", "#0000FF" to "Blue", "#FF00FF" to "Magenta").forEach { (hex, lbl) ->
            FilterChip(
                selected = clip.chromaKeyColorHex.equals(hex, ignoreCase = true),
                onClick = { vm.updateVideoClip(clip.id) { it.copy(chromaKeyColorHex = hex, chromaKeyEnabled = true) } },
                label = { Text(lbl, fontSize = 10.sp) }
            )
        }
    }
    CompactSlider("Similarity", clip.chromaKeySimilarity, 0.01f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(chromaKeySimilarity = v) } }
    CompactSlider("Smoothness", clip.chromaKeySmoothness, 0f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(chromaKeySmoothness = v) } }
}

@Composable
private fun VideoSpeedPanel(vm: EditorViewModel, clip: VideoClip) {
    CompactSlider("Speed (${String.format(Locale.US, "%.2fx", clip.speed)})", clip.speed, 0.25f..4.0f) { v ->
        vm.updateVideoClip(clip.id, false) { it.copy(speed = v) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        FilterChip(
            selected = clip.isReversed,
            onClick = { vm.updateVideoClip(clip.id) { it.copy(isReversed = !it.isReversed) } },
            label = { Text("Reverse (Chunked)", fontSize = 11.sp) }
        )
        listOf(0.5f, 1.0f, 1.5f, 2.0f).forEach { sp ->
            FilterChip(
                selected = kotlin.math.abs(clip.speed - sp) < 0.05f,
                onClick = { vm.updateVideoClip(clip.id) { it.copy(speed = sp) } },
                label = { Text("${sp}x", fontSize = 10.sp) }
            )
        }
    }
}

@Composable
private fun VideoTransformPanel(vm: EditorViewModel, clip: VideoClip) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        FilterChip(
            selected = clip.mirror,
            onClick = { vm.updateVideoClip(clip.id) { it.copy(mirror = !it.mirror) } },
            label = { Text("Mirror", fontSize = 10.sp) }
        )
        FilterChip(
            selected = false,
            onClick = { vm.updateVideoClip(clip.id) { it.copy(rotation = (it.rotation + 90f) % 360f) } },
            label = { Text("Rotate +90°", fontSize = 10.sp) }
        )
        FilterChip(
            selected = clip.muteOriginalAudio,
            onClick = { vm.updateVideoClip(clip.id) { it.copy(muteOriginalAudio = !it.muteOriginalAudio) } },
            label = { Text("Mute Source", fontSize = 10.sp) }
        )
    }
    CompactSlider("Scale", clip.scale, 0.4f..2.5f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(scale = v) } }
    CompactSlider("Opacity", clip.opacity, 0f..1f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(opacity = v) } }
    CompactSlider("Crop Top %", clip.crop.top, 0f..40f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(crop = it.crop.copy(top = v)) } }
    CompactSlider("Crop Bottom %", clip.crop.bottom, 0f..40f) { v -> vm.updateVideoClip(clip.id, false) { it.copy(crop = it.crop.copy(bottom = v)) } }
}

@Composable
private fun AudioDspPanel(vm: EditorViewModel, au: AudioClip) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        FilterChip(selected = au.noiseReduce, onClick = { vm.updateAudioClip(au.id) { it.copy(noiseReduce = !it.noiseReduce) } }, label = { Text("Denoise", fontSize = 10.sp) })
        FilterChip(selected = au.enhanceVoice, onClick = { vm.updateAudioClip(au.id) { it.copy(enhanceVoice = !it.enhanceVoice) } }, label = { Text("Enhance Voice", fontSize = 10.sp) })
        FilterChip(selected = au.autoDuck, onClick = { vm.updateAudioClip(au.id) { it.copy(autoDuck = !it.autoDuck) } }, label = { Text("Auto-Duck", fontSize = 10.sp) })
        FilterChip(selected = au.pitchLock, onClick = { vm.updateAudioClip(au.id) { it.copy(pitchLock = !it.pitchLock) } }, label = { Text("Pitch Lock", fontSize = 10.sp) })
        FilterChip(selected = au.muted, onClick = { vm.updateAudioClip(au.id) { it.copy(muted = !it.muted) } }, label = { Text("Mute", fontSize = 10.sp) })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        AudioEffectPreset.entries.forEach { preset ->
            FilterChip(
                selected = au.audioEffect == preset,
                onClick = { vm.updateAudioClip(au.id) { it.copy(audioEffect = preset) } },
                label = { Text(preset.label, fontSize = 10.sp) }
            )
        }
    }
    CompactSlider("Volume", au.volume, 0f..2f) { v -> vm.updateAudioClip(au.id) { it.copy(volume = v) } }
    CompactSlider("Pan (L/R)", au.pan, -1f..1f) { v -> vm.updateAudioClip(au.id) { it.copy(pan = v) } }
    CompactSlider("Speed", au.speed, 0.5f..2.5f) { v -> vm.updateAudioClip(au.id) { it.copy(speed = v) } }
}

@Composable
private fun TextStylePanel(vm: EditorViewModel, tc: TextClip) {
    var draftText by remember(tc.id) { mutableStateOf(tc.text) }
    OutlinedTextField(
        value = draftText,
        onValueChange = {
            draftText = it
            vm.updateTextClip(tc.id) { c -> c.copy(text = it) }
        },
        label = { Text("Caption Text (Bengali / UTF-8)", fontSize = 10.sp) },
        singleLine = false,
        maxLines = 2,
        modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        listOf("Hind Siliguri", "Noto Sans Bengali").forEach { font ->
            FilterChip(
                selected = tc.fontFamily == font,
                onClick = { vm.updateTextClip(tc.id) { it.copy(fontFamily = font) } },
                label = { Text(font, fontSize = 10.sp) }
            )
        }
        FilterChip(
            selected = tc.safeZoneWrap,
            onClick = { vm.updateTextClip(tc.id) { it.copy(safeZoneWrap = !it.safeZoneWrap) } },
            label = { Text("Safe Wrap", fontSize = 10.sp) }
        )
    }
    CompactSlider("Size (sp)", tc.fontSizeSp, 12f..44f) { v -> vm.updateTextClip(tc.id) { it.copy(fontSizeSp = v) } }
    CompactSlider("Vertical Pos", tc.posY, 0.08f..0.92f) { v -> vm.updateTextClip(tc.id) { it.copy(posY = v) } }
    CompactSlider("Stroke Width", tc.strokeWidth, 0f..6f) { v -> vm.updateTextClip(tc.id) { it.copy(strokeWidth = v) } }
    CompactSlider("Box Opacity", tc.bgAlpha, 0f..1f) { v -> vm.updateTextClip(tc.id) { it.copy(bgAlpha = v) } }
}

@Composable
private fun OverlayInspectorPanel(vm: EditorViewModel, ov: OverlayClip) {
    CompactSlider("Scale", ov.scale, 0.4f..2.0f) { v -> vm.updateOverlayClip(ov.id) { it.copy(scale = v) } }
    CompactSlider("Opacity", ov.opacity, 0f..1f) { v -> vm.updateOverlayClip(ov.id) { it.copy(opacity = v) } }
    CompactSlider("Pos X", ov.posX, -0.4f..0.8f) { v -> vm.updateOverlayClip(ov.id) { it.copy(posX = v) } }
    CompactSlider("Pos Y", ov.posY, 0f..0.9f) { v -> vm.updateOverlayClip(ov.id) { it.copy(posY = v) } }
    CompactSlider("Rotation", ov.rotation, -180f..180f) { v -> vm.updateOverlayClip(ov.id) { it.copy(rotation = v) } }
}

@Composable
private fun EffectLayerPanel(vm: EditorViewModel, fx: EffectLayerClip) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        VideoEffectPreset.entries.forEach { preset ->
            FilterChip(
                selected = fx.effect == preset,
                onClick = { vm.updateEffectLayer(fx.id) { it.copy(effect = preset, label = preset.label) } },
                label = { Text(preset.label, fontSize = 10.sp) }
            )
        }
    }
    CompactSlider("Brightness", fx.brightness, -0.5f..0.5f) { v -> vm.updateEffectLayer(fx.id) { it.copy(brightness = v) } }
    CompactSlider("Contrast", fx.contrast, 0.4f..2.2f) { v -> vm.updateEffectLayer(fx.id) { it.copy(contrast = v) } }
    CompactSlider("Vignette", fx.vignette, 0f..1f) { v -> vm.updateEffectLayer(fx.id) { it.copy(vignette = v) } }
    CompactSlider("Grain", fx.grain, 0f..1f) { v -> vm.updateEffectLayer(fx.id) { it.copy(grain = v) } }
}

@Composable
private fun CompactSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = StudioColors.TextSecondary, fontSize = 10.sp, modifier = Modifier.width(86.dp), maxLines = 1)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f).height(28.dp)
        )
        Text(
            String.format(Locale.US, "%.2f", value),
            color = StudioColors.TextPrimary,
            fontSize = 10.sp,
            modifier = Modifier.width(38.dp)
        )
    }
}
