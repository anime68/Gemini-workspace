package com.donghua.cutstudio.ui.screens.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.*
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.theme.StudioColors
import java.util.Locale
import kotlin.math.hypot

/**
 * v10.0.0 Keyframe & Custom Cubic-Bézier Curve Editor Sheet.
 * Supports draggable P1/P2 control handles, VN/CapCut easing presets,
 * < ◆ > keyframe jump navigation, and + ◆ / − ◆ keyframe editing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CurveEditorSheet(
    vm: EditorViewModel,
    project: ProjectDocument,
    selected: SelectedTrackItem?,
    playheadMs: Long,
    onDismiss: () -> Unit
) {
    val selectedClip = remember(project.videoClips, selected) {
        val vid = selected as? SelectedTrackItem.Video
        vid?.let { s -> project.videoClips.find { it.id == s.clipId } }
    }

    var preset by remember(selectedClip?.id) {
        mutableStateOf(selectedClip?.easing ?: EasingPreset.EASE_IN_OUT)
    }
    var x1 by remember(selectedClip?.id) {
        mutableFloatStateOf(selectedClip?.customBezier?.x1 ?: preset.x1)
    }
    var y1 by remember(selectedClip?.id) {
        mutableFloatStateOf(selectedClip?.customBezier?.y1 ?: preset.y1)
    }
    var x2 by remember(selectedClip?.id) {
        mutableFloatStateOf(selectedClip?.customBezier?.x2 ?: preset.x2)
    }
    var y2 by remember(selectedClip?.id) {
        mutableFloatStateOf(selectedClip?.customBezier?.y2 ?: preset.y2)
    }

    val currentBezier = CubicBezierSpec(x1, y1, x2, y2)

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
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Keyframe status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Keyframe Curve Editor",
                        color = StudioColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (selectedClip != null) {
                            val offset = (playheadMs - selectedClip.timelineStartMs).coerceIn(0L, selectedClip.durationMs)
                            "${selectedClip.shotId} • ${selectedClip.keyframes.size} keyframe(s) • @ ${String.format(Locale.US, "%.2fs", offset / 1000f)}"
                        } else {
                            "Select a video clip on the timeline to edit keyframes"
                        },
                        color = StudioColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close curve editor", tint = StudioColors.TextSecondary)
                }
            }

            // Keyframe Jump & Add/Remove Controls (< ◆ > | + ◆ | − ◆)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { vm.jumpToPrevKeyframe() },
                    enabled = selectedClip != null && selectedClip.keyframes.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(48.dp).testTag("curve_prev_kf")
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous keyframe", modifier = Modifier.size(18.dp))
                    Text("Prev", fontSize = 11.sp)
                }
                FilledTonalButton(
                    onClick = { vm.addOrUpdateKeyframeAtPlayhead() },
                    enabled = selectedClip != null,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(48.dp).weight(1f).testTag("curve_add_kf")
                ) {
                    Text("+ ◆ Keyframe", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioColors.Gold)
                }
                OutlinedButton(
                    onClick = { vm.removeKeyframeAtPlayhead() },
                    enabled = selectedClip != null && selectedClip.keyframes.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(48.dp).testTag("curve_remove_kf")
                ) {
                    Text("− ◆", fontSize = 11.sp, color = StudioColors.Primary)
                }
                OutlinedButton(
                    onClick = { vm.jumpToNextKeyframe() },
                    enabled = selectedClip != null && selectedClip.keyframes.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(48.dp).testTag("curve_next_kf")
                ) {
                    Text("Next", fontSize = 11.sp)
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next keyframe", modifier = Modifier.size(18.dp))
                }
            }

            // Interactive Cubic-Bézier Graph Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0A0D14))
                    .border(1.dp, StudioColors.TextSecondary.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                    .padding(16.dp)
            ) {
                var activeHandle by remember { mutableIntStateOf(0) } // 1 = P1, 2 = P2
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val padY = h * 0.18f
                                    val graphH = (h - padY * 2f).coerceAtLeast(1f)
                                    val p1 = Offset(x1 * w, padY + (1f - y1) * graphH)
                                    val p2 = Offset(x2 * w, padY + (1f - y2) * graphH)
                                    val d1 = hypot(start.x - p1.x, start.y - p1.y)
                                    val d2 = hypot(start.x - p2.x, start.y - p2.y)
                                    activeHandle = when {
                                        d1 <= d2 && d1 < 96f -> 1
                                        d2 < 96f -> 2
                                        d1 <= d2 -> 1
                                        else -> 2
                                    }
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val padY = h * 0.18f
                                    val graphH = (h - padY * 2f).coerceAtLeast(1f)
                                    val nx = (change.position.x / w).coerceIn(0f, 1f)
                                    val ny = (1f - (change.position.y - padY) / graphH).coerceIn(-0.4f, 1.6f)
                                    if (activeHandle == 1) {
                                        x1 = nx
                                        y1 = ny
                                        preset = EasingPreset.CUSTOM
                                    } else if (activeHandle == 2) {
                                        x2 = nx
                                        y2 = ny
                                        preset = EasingPreset.CUSTOM
                                    }
                                },
                                onDragEnd = { activeHandle = 0 },
                                onDragCancel = { activeHandle = 0 }
                            )
                        }
                ) {
                    val w = size.width
                    val h = size.height
                    val padY = h * 0.18f
                    val graphH = (h - padY * 2f).coerceAtLeast(1f)

                    fun toScreen(nx: Float, ny: Float) = Offset(nx * w, padY + (1f - ny) * graphH)

                    // Subtle grid lines
                    val gridColor = Color.White.copy(alpha = 0.08f)
                    for (i in 0..4) {
                        val f = i / 4f
                        drawLine(gridColor, toScreen(f, 0f), toScreen(f, 1f), strokeWidth = 1f)
                        drawLine(gridColor, toScreen(0f, f), toScreen(1f, f), strokeWidth = 1f)
                    }

                    // Diagonal linear reference
                    drawLine(
                        color = StudioColors.TextSecondary.copy(alpha = 0.25f),
                        start = toScreen(0f, 0f),
                        end = toScreen(1f, 1f),
                        strokeWidth = 2f
                    )

                    val p0 = toScreen(0f, 0f)
                    val p1 = toScreen(x1, y1)
                    val p2 = toScreen(x2, y2)
                    val p3 = toScreen(1f, 1f)

                    // Tangent handles
                    drawLine(StudioColors.Gold.copy(alpha = 0.65f), p0, p1, strokeWidth = 2.5f)
                    drawLine(StudioColors.Cyan.copy(alpha = 0.65f), p3, p2, strokeWidth = 2.5f)

                    // Curve glow + main stroke
                    val path = Path().apply {
                        moveTo(p0.x, p0.y)
                        val steps = 48
                        for (s in 1..steps) {
                            val t = s / steps.toFloat()
                            val yVal = if (preset == EasingPreset.CUSTOM) currentBezier.evaluate(t)
                            else preset.evaluate(t, currentBezier)
                            val pt = toScreen(t, yVal)
                            lineTo(pt.x, pt.y)
                        }
                    }
                    drawPath(path, color = StudioColors.Cyan.copy(alpha = 0.22f), style = Stroke(width = 12f, cap = StrokeCap.Round))
                    drawPath(path, color = StudioColors.Cyan, style = Stroke(width = 4f, cap = StrokeCap.Round))

                    // Endpoints & draggable control handles
                    drawCircle(Color.White, radius = 6f, center = p0)
                    drawCircle(Color.White, radius = 6f, center = p3)
                    drawCircle(StudioColors.Gold, radius = 14f, center = p1)
                    drawCircle(Color.Black, radius = 5f, center = p1)
                    drawCircle(StudioColors.Cyan, radius = 14f, center = p2)
                    drawCircle(Color.Black, radius = 5f, center = p2)
                }
            }

            // Coordinate readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    String.format(Locale.US, "P1 (%.2f, %.2f)", x1, y1),
                    color = StudioColors.Gold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Drag handles to customize curve",
                    color = StudioColors.TextSecondary,
                    fontSize = 10.sp
                )
                Text(
                    String.format(Locale.US, "P2 (%.2f, %.2f)", x2, y2),
                    color = StudioColors.Cyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Easing Preset Chips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EasingPreset.entries.forEach { p ->
                    FilterChip(
                        selected = preset == p,
                        onClick = {
                            preset = p
                            if (p != EasingPreset.CUSTOM) {
                                x1 = p.x1
                                y1 = p.y1
                                x2 = p.x2
                                y2 = p.y2
                            }
                        },
                        label = { Text(p.label, fontSize = 11.sp) },
                        modifier = Modifier.testTag("easing_chip_${p.name.lowercase(Locale.US)}")
                    )
                }
            }

            // Apply Action
            Button(
                onClick = {
                    vm.applyEasingCurveToSelected(
                        preset = preset,
                        customBezier = if (preset == EasingPreset.CUSTOM) currentBezier else null
                    )
                    onDismiss()
                },
                enabled = selectedClip != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("apply_curve_button"),
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Primary)
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Apply Curve to Clip", fontWeight = FontWeight.Bold)
            }
        }
    }
}
