package com.donghua.cutstudio.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.SelectedTrackItem
import com.donghua.cutstudio.ui.theme.StudioColors

data class ToolAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val tint: Color = StudioColors.TextPrimary,
    val onClick: () -> Unit
)

/**
 * v10.0.0 Context-Aware Docked Studio ToolBar.
 * Displays minimum 48dp accessible actions tailored to the active selection.
 */
@Composable
fun DockedToolBar(
    selected: SelectedTrackItem?,
    activeTab: String,
    onSelectTab: (String) -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
    onFreeze: () -> Unit,
    onReplace: () -> Unit,
    onCopyAttrs: () -> Unit,
    onPasteAttrs: () -> Unit,
    onOpenCurve: () -> Unit,
    onOpenMediaBrowser: () -> Unit,
    onAddMarker: () -> Unit,
    onAddText: () -> Unit,
    onAddEffectLayer: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    modifier: Modifier = Modifier
) {
    val actions = when (selected) {
        is SelectedTrackItem.Video -> listOf(
            ToolAction("split", "Split", Icons.Rounded.ContentCut, onClick = onSplit),
            ToolAction("adjust", "Adjust", Icons.Rounded.Tune, if (activeTab == "adjust") StudioColors.Cyan else StudioColors.TextPrimary) { onSelectTab("adjust") },
            ToolAction("filter", "Filters", Icons.Rounded.AutoAwesome, if (activeTab == "filter") StudioColors.Gold else StudioColors.TextPrimary) { onSelectTab("filter") },
            ToolAction("effect", "Effects", Icons.Rounded.Flare, if (activeTab == "effect") StudioColors.Purple else StudioColors.TextPrimary) { onSelectTab("effect") },
            ToolAction("speed", "Speed", Icons.Rounded.Speed, if (activeTab == "speed") StudioColors.Cyan else StudioColors.TextPrimary) { onSelectTab("speed") },
            ToolAction("mask", "Mask", Icons.Rounded.FilterTiltShift, if (activeTab == "mask") StudioColors.Emerald else StudioColors.TextPrimary) { onSelectTab("mask") },
            ToolAction("curve", "Curve", Icons.Rounded.Timeline, StudioColors.Gold, onClick = onOpenCurve),
            ToolAction("transform", "Crop", Icons.Rounded.Crop, if (activeTab == "transform") StudioColors.Cyan else StudioColors.TextPrimary) { onSelectTab("transform") },
            ToolAction("chroma", "Chroma", Icons.Rounded.Colorize, if (activeTab == "chroma") StudioColors.Emerald else StudioColors.TextPrimary) { onSelectTab("chroma") },
            ToolAction("freeze", "Freeze", Icons.Rounded.AcUnit, onClick = onFreeze),
            ToolAction("copy", "Copy FX", Icons.Rounded.ContentCopy, onClick = onCopyAttrs),
            ToolAction("paste", "Paste FX", Icons.Rounded.ContentPaste, onClick = onPasteAttrs),
            ToolAction("dup", "Duplicate", Icons.Rounded.FileCopy, onClick = onDuplicate),
            ToolAction("replace", "Replace", Icons.Rounded.SwapHoriz, onClick = onReplace),
            ToolAction("left", "Move L", Icons.AutoMirrored.Rounded.ArrowBack, onClick = onMoveLeft),
            ToolAction("right", "Move R", Icons.AutoMirrored.Rounded.ArrowForward, onClick = onMoveRight),
            ToolAction("delete", "Delete", Icons.Rounded.DeleteOutline, StudioColors.Primary, onClick = onDelete)
        )
        is SelectedTrackItem.Audio -> listOf(
            ToolAction("split", "Split", Icons.Rounded.ContentCut, onClick = onSplit),
            ToolAction("audio_dsp", "Audio FX", Icons.Rounded.GraphicEq, StudioColors.Emerald) { onSelectTab("audio_dsp") },
            ToolAction("delete", "Delete", Icons.Rounded.DeleteOutline, StudioColors.Primary, onClick = onDelete)
        )
        is SelectedTrackItem.Text -> listOf(
            ToolAction("text_edit", "Style", Icons.Rounded.TextFields, Color(0xFF38BDF8)) { onSelectTab("text_edit") },
            ToolAction("delete", "Delete", Icons.Rounded.DeleteOutline, StudioColors.Primary, onClick = onDelete)
        )
        is SelectedTrackItem.Overlay -> listOf(
            ToolAction("overlay_edit", "Transform", Icons.Rounded.Layers, StudioColors.Gold) { onSelectTab("overlay_edit") },
            ToolAction("delete", "Delete", Icons.Rounded.DeleteOutline, StudioColors.Primary, onClick = onDelete)
        )
        is SelectedTrackItem.EffectLayer -> listOf(
            ToolAction("fx_layer", "Adjust", Icons.Rounded.AutoFixHigh, StudioColors.Purple) { onSelectTab("fx_layer") },
            ToolAction("delete", "Delete", Icons.Rounded.DeleteOutline, StudioColors.Primary, onClick = onDelete)
        )
        null -> listOf(
            ToolAction("add_media", "Media", Icons.Rounded.AddPhotoAlternate, StudioColors.Primary, onClick = onOpenMediaBrowser),
            ToolAction("split", "Split", Icons.Rounded.ContentCut, onClick = onSplit),
            ToolAction("add_text", "Text", Icons.Rounded.Title, Color(0xFF38BDF8), onClick = onAddText),
            ToolAction("add_fx", "FX Layer", Icons.Rounded.AutoFixHigh, StudioColors.Purple, onClick = onAddEffectLayer),
            ToolAction("marker", "Marker", Icons.Rounded.Flag, StudioColors.Gold, onClick = onAddMarker),
            ToolAction("curve", "Curve", Icons.Rounded.Timeline, StudioColors.Cyan, onClick = onOpenCurve)
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .background(StudioColors.Surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        actions.forEach { action ->
            Column(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .widthIn(min = 58.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { action.onClick() }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("tool_${action.id}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(action.icon, contentDescription = action.label, tint = action.tint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.height(2.dp))
                Text(action.label, color = action.tint, fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}
