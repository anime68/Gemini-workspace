package com.donghua.cutstudio.ui.screens.editor

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.VideoEffectPreset
import com.donghua.cutstudio.engine.DevicePerf
import com.donghua.cutstudio.engine.DeviceTier
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.theme.StudioColors

/**
 * v10.0.0 Media Browser & Studio Utility Sheet.
 * Provides fast access to adding Video, PiP, Overlay PNGs, .cube LUTs, VO/BGM/SFX audio,
 * Bengali captions, Effect Layers, proxy generation, frame capture, relink, and Perf Tier override.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaBrowserSheet(
    vm: EditorViewModel,
    onAddVideo: () -> Unit,
    onAddPipVideo: () -> Unit,
    onAddOverlay: () -> Unit,
    onAddLut: () -> Unit,
    onAddAudio: (String) -> Unit,
    onImportSrt: () -> Unit,
    onAddTextClick: () -> Unit,
    onOpenRelink: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val proxyBusy by vm.proxyBusy.collectAsState()
    val currentTier by vm.deviceTier.collectAsState()
    var manualOverride by remember { mutableStateOf(DevicePerf.getManualOverride(context)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Surface,
        contentColor = StudioColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Media & Studio Tools", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close media browser", tint = StudioColors.TextSecondary)
                }
            }

            // Video & Visual Layers
            SectionLabel("Video & Layers")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Main Video", Icons.Rounded.VideoLibrary, StudioColors.Primary, Modifier.weight(1f), "mb_add_video") {
                    onDismiss(); onAddVideo()
                }
                ActionTile("PiP Video", Icons.Rounded.PictureInPictureAlt, StudioColors.Cyan, Modifier.weight(1f), "mb_add_pip") {
                    onDismiss(); onAddPipVideo()
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Overlay PNG", Icons.Rounded.Layers, StudioColors.Gold, Modifier.weight(1f), "mb_add_overlay") {
                    onDismiss(); onAddOverlay()
                }
                ActionTile("3D LUT (.cube)", Icons.Rounded.Palette, StudioColors.Purple, Modifier.weight(1f), "mb_add_lut") {
                    onDismiss(); onAddLut()
                }
            }

            // Audio Lanes
            SectionLabel("Audio Lanes")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Voice-Over", Icons.Rounded.Mic, StudioColors.Emerald, Modifier.weight(1f), "mb_add_vo") {
                    onDismiss(); onAddAudio("vo")
                }
                ActionTile("BGM Music", Icons.Rounded.MusicNote, Color(0xFF818CF8), Modifier.weight(1f), "mb_add_bgm") {
                    onDismiss(); onAddAudio("bgm")
                }
                ActionTile("SFX", Icons.Rounded.GraphicEq, Color(0xFFFB923C), Modifier.weight(1f), "mb_add_sfx") {
                    onDismiss(); onAddAudio("sfx")
                }
            }

            // Captions & Effects
            SectionLabel("Captions & FX Layer")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Add Text", Icons.Rounded.Title, Color(0xFF38BDF8), Modifier.weight(1f), "mb_add_text") {
                    onDismiss(); onAddTextClick()
                }
                ActionTile("Import SRT/ASS", Icons.Rounded.Subtitles, Color(0xFF38BDF8), Modifier.weight(1f), "mb_import_srt") {
                    onDismiss(); onImportSrt()
                }
                ActionTile("FX Layer", Icons.Rounded.AutoFixHigh, StudioColors.Purple, Modifier.weight(1f), "mb_add_fx") {
                    vm.addEffectLayer(VideoEffectPreset.VIGNETTE)
                    onDismiss()
                }
            }

            // Studio Utilities
            SectionLabel("Studio Utilities")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(
                    if (proxyBusy) "Cancel Proxy" else "Build Proxy",
                    if (proxyBusy) Icons.Rounded.StopCircle else Icons.Rounded.Speed,
                    if (proxyBusy) StudioColors.Primary else StudioColors.Cyan,
                    Modifier.weight(1f),
                    "mb_proxy"
                ) {
                    if (proxyBusy) vm.cancelProxy() else vm.generateProxyForPrimaryVideo()
                    onDismiss()
                }
                ActionTile("Capture PNG", Icons.Rounded.CameraAlt, StudioColors.Gold, Modifier.weight(1f), "mb_capture") {
                    vm.captureCurrentFrame()
                    onDismiss()
                }
                ActionTile("Relink Media", Icons.Rounded.Link, StudioColors.Emerald, Modifier.weight(1f), "mb_relink") {
                    onDismiss(); onOpenRelink()
                }
            }

            // Adaptive Performance Tier Override
            SectionLabel("Performance Tier (Active: ${currentTier.label})")
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = manualOverride == null,
                    onClick = {
                        manualOverride = null
                        vm.setDeviceTierOverride(null)
                    },
                    label = { Text("Auto", fontSize = 11.sp) }
                )
                DeviceTier.entries.forEach { tier ->
                    FilterChip(
                        selected = manualOverride == tier,
                        onClick = {
                            manualOverride = tier
                            vm.setDeviceTierOverride(tier)
                        },
                        label = { Text(tier.label, fontSize = 11.sp) }
                    )
                }
            }

            OutlinedButton(
                onClick = { vm.clearAllCaches() },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("mb_clear_cache")
            ) {
                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Clear Segment, Proxy & Waveform Caches")
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = StudioColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun ActionTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(StudioColors.SurfaceRaised)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = StudioColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
