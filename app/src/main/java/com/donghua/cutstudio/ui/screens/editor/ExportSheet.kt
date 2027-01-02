package com.donghua.cutstudio.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.*
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.theme.StudioColors

/**
 * v10.0.0 Export & Bi-Directional Sync Sheet.
 * Runs preflight validation (missing links, fonts, StatFs disk space),
 * launches Foreground mediaProcessing FFmpeg export, and provides quick
 * .dcs.json / sample-sheet.json / .srt / .ass export actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    vm: EditorViewModel,
    project: ProjectDocument,
    onExportSrt: () -> Unit,
    onRequestNotifPermission: () -> Unit,
    onDismiss: () -> Unit
) {
    val exportState by vm.exportState.collectAsState()

    var outputName by remember(project.id) {
        mutableStateOf(project.config.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "Donghua_Export" })
    }
    var resolution by remember { mutableStateOf(ExportResolution.FHD_1080P) }
    var fps by remember(project.id) { mutableIntStateOf(project.config.fps) }
    var codec by remember { mutableStateOf(ExportCodec.HW_H264) }
    var bitrateMbps by remember { mutableFloatStateOf(10f) }
    var isGif by remember { mutableStateOf(false) }
    var includeOverlays by remember { mutableStateOf(true) }
    var includeCaptions by remember { mutableStateOf(true) }
    var includeAudio by remember { mutableStateOf(true) }
    var autoDuckBgm by remember { mutableStateOf(true) }
    var normalizeLoudness by remember { mutableStateOf(true) }

    val preflight = remember(project.id, project.updatedAtMs, bitrateMbps.toInt()) {
        vm.runPreflight(bitrateMbps.toInt())
    }

    val isRunning = exportState is ExportState.Running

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
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Export & Sync", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${fmtTimecode(project.totalDurationMs)} • ${project.config.aspectRatio} • Est. ~${preflight.estimatedExportMb} MB",
                        color = StudioColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close export sheet", tint = StudioColors.TextSecondary)
                }
            }

            // Live Export Status Cards
            when (val state = exportState) {
                is ExportState.Running -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF132032))
                            .border(1.dp, StudioColors.Cyan.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(state.phase, color = StudioColors.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("${(state.progress * 100).toInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = StudioColors.Cyan,
                            trackColor = Color(0xFF0A0F1A)
                        )
                        if (state.detail.isNotBlank()) {
                            Text(state.detail, color = StudioColors.TextSecondary, fontSize = 10.sp)
                        }
                        OutlinedButton(
                            onClick = { vm.cancelExport() },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("cancel_export_button")
                        ) {
                            Icon(Icons.Rounded.StopCircle, contentDescription = null, tint = StudioColors.Primary)
                            Spacer(Modifier.width(6.dp))
                            Text("Cancel Export", color = StudioColors.Primary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                is ExportState.Success -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF10281F))
                            .border(1.dp, StudioColors.Emerald, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Export Complete (${state.elapsedSec}s)", color = StudioColors.Emerald, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(state.galleryUri.ifBlank { state.outputPath }, color = Color.White, fontSize = 11.sp)
                        TextButton(onClick = { vm.resetExportState() }, modifier = Modifier.align(Alignment.End)) {
                            Text("Dismiss", color = StudioColors.Emerald)
                        }
                    }
                }
                is ExportState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF2B1418))
                            .border(1.dp, StudioColors.Primary, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Export Failed", color = StudioColors.Primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(state.message, color = Color.White, fontSize = 11.sp)
                        TextButton(onClick = { vm.resetExportState() }, modifier = Modifier.align(Alignment.End)) {
                            Text("Dismiss", color = StudioColors.Primary)
                        }
                    }
                }
                is ExportState.Cancelled -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF252014))
                            .border(1.dp, StudioColors.Gold, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Export cancelled", color = StudioColors.Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { vm.resetExportState() }) {
                            Text("OK", color = StudioColors.Gold)
                        }
                    }
                }
                ExportState.Idle -> Unit
            }

            // Preflight Report Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioColors.SurfaceRaised)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Preflight Check", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioColors.Gold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    PreflightBadge("Video Links", preflight.unlinkedVideoCount == 0, "${preflight.unlinkedVideoCount} missing")
                    PreflightBadge("Cards", preflight.unlinkedOverlayCount == 0, "${preflight.unlinkedOverlayCount} missing")
                    PreflightBadge("Audio", preflight.unlinkedAudioCount == 0, "${preflight.unlinkedAudioCount} missing")
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    PreflightBadge("Bengali Fonts", preflight.fontsReady, if (preflight.fontsReady) "Ready" else "Missing")
                    PreflightBadge(
                        "Disk Space",
                        preflight.hasEnoughDisk,
                        if (preflight.freeDiskMb > 0) "${preflight.freeDiskMb} MB free" else "OK"
                    )
                }
                preflight.warnings.forEach { w ->
                    Text("• $w", color = StudioColors.Gold, fontSize = 10.sp)
                }
            }

            // Output Filename
            OutlinedTextField(
                value = outputName,
                onValueChange = { outputName = it },
                label = { Text("Output Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("export_filename_input")
            )

            // Codec Selector
            Text("Encoder / Codec", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextSecondary)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportCodec.entries.forEach { c ->
                    FilterChip(
                        selected = codec == c && !isGif,
                        onClick = { codec = c; isGif = false },
                        label = { Text(c.label, fontSize = 11.sp) }
                    )
                }
                FilterChip(
                    selected = isGif,
                    onClick = { isGif = !isGif },
                    label = { Text("Animated GIF", fontSize = 11.sp) }
                )
            }

            // Resolution Selector
            Text("Resolution", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextSecondary)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportResolution.entries.forEach { r ->
                    FilterChip(
                        selected = resolution == r,
                        onClick = { resolution = r },
                        label = { Text(r.label, fontSize = 11.sp) }
                    )
                }
            }

            // FPS Selector
            Text("Frame Rate (FPS)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextSecondary)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(24, 25, 30, 50, 60).forEach { f ->
                    FilterChip(
                        selected = fps == f,
                        onClick = { fps = f },
                        label = { Text("$f fps", fontSize = 11.sp) }
                    )
                }
            }

            // Bitrate Slider
            if (!isGif) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Bitrate: ${bitrateMbps.toInt()} Mbps", fontSize = 11.sp, color = StudioColors.TextSecondary, modifier = Modifier.width(120.dp))
                    Slider(
                        value = bitrateMbps,
                        onValueChange = { bitrateMbps = it },
                        valueRange = 4f..40f,
                        steps = 35,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Pipeline Toggles
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = includeOverlays, onClick = { includeOverlays = !includeOverlays }, label = { Text("Overlays", fontSize = 10.sp) })
                FilterChip(selected = includeCaptions, onClick = { includeCaptions = !includeCaptions }, label = { Text("Captions", fontSize = 10.sp) })
                FilterChip(selected = includeAudio, onClick = { includeAudio = !includeAudio }, label = { Text("Audio", fontSize = 10.sp) })
                FilterChip(selected = autoDuckBgm, onClick = { autoDuckBgm = !autoDuckBgm }, label = { Text("Auto-Duck BGM", fontSize = 10.sp) })
                FilterChip(selected = normalizeLoudness, onClick = { normalizeLoudness = !normalizeLoudness }, label = { Text("-14 LUFS", fontSize = 10.sp) })
            }

            // Primary Render Button
            Button(
                onClick = {
                    onRequestNotifPermission()
                    vm.startExport(
                        ExportSettings(
                            outputName = outputName.trim().ifBlank { "Donghua_Export" },
                            resolution = resolution,
                            fps = fps,
                            codec = codec,
                            bitrateMbps = bitrateMbps.toInt(),
                            isGif = isGif,
                            includeOverlays = includeOverlays,
                            includeCaptions = includeCaptions,
                            includeAudio = includeAudio,
                            autoDuckBgm = autoDuckBgm,
                            normalizeLoudness = normalizeLoudness
                        )
                    )
                },
                enabled = !isRunning && !preflight.hasBlockers,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("start_export_button"),
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Primary)
            ) {
                Icon(Icons.Rounded.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (isGif) "Render Animated GIF" else "Start Video Render", fontWeight = FontWeight.Bold)
            }

            HorizontalDivider(color = StudioColors.TextSecondary.copy(alpha = 0.2f))

            // Bi-Directional Project & Caption Exports
            Text("Project & Caption Sync", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextSecondary)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { vm.exportDraftJsonToDownloads() }, modifier = Modifier.height(48.dp).testTag("export_dcs_json")) {
                    Text(".dcs.json", fontSize = 11.sp)
                }
                FilledTonalButton(onClick = { vm.exportSampleSheetToDownloads() }, modifier = Modifier.height(48.dp).testTag("export_sample_sheet")) {
                    Text("sample-sheet.json", fontSize = 11.sp)
                }
                FilledTonalButton(onClick = onExportSrt, modifier = Modifier.height(48.dp).testTag("export_srt")) {
                    Text("Export .srt", fontSize = 11.sp)
                }
                FilledTonalButton(onClick = { vm.exportAssCaptionsToDownloads() }, modifier = Modifier.height(48.dp).testTag("export_ass")) {
                    Text("Export .ass", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun PreflightBadge(title: String, ok: Boolean, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(title, color = StudioColors.TextSecondary, fontSize = 9.sp)
        Text(
            value,
            color = if (ok) StudioColors.Emerald else StudioColors.Primary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
