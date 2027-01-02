package com.donghua.cutstudio.ui.screens.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.ProjectDocument
import com.donghua.cutstudio.data.model.SelectedTrackItem
import com.donghua.cutstudio.ui.theme.StudioColors

private data class JumpEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val timeMs: Long,
    val icon: ImageVector,
    val tint: Color,
    val selection: SelectedTrackItem?
)

/**
 * v10.0.0 Quick Jump Search Dialog.
 * Filters across shots, PiP clips, overlay PNG cards, Bengali captions, and beat markers.
 */
@Composable
fun QuickJumpDialog(
    project: ProjectDocument,
    onJump: (Long, SelectedTrackItem?) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }

    val allEntries = remember(project.videoClips, project.overlayClips, project.textClips, project.markers) {
        buildList {
            project.markers.forEach { m ->
                add(
                    JumpEntry(
                        id = "m_${m.id}",
                        title = "Marker: ${m.label}",
                        subtitle = fmtTimecode(m.timeMs),
                        timeMs = m.timeMs,
                        icon = Icons.Rounded.Flag,
                        tint = StudioColors.Gold,
                        selection = null
                    )
                )
            }
            project.videoClips.sortedBy { it.timelineStartMs }.forEach { c ->
                add(
                    JumpEntry(
                        id = "v_${c.id}",
                        title = "${if (c.isPip) "PiP" else "Shot"} ${c.shotId}",
                        subtitle = "${fmtTimecode(c.timelineStartMs)} • ${c.voNote.ifBlank { c.shotType }}",
                        timeMs = c.timelineStartMs,
                        icon = if (c.isPip) Icons.Rounded.PictureInPictureAlt else Icons.Rounded.Movie,
                        tint = if (c.isPip) StudioColors.Cyan else StudioColors.Primary,
                        selection = SelectedTrackItem.Video(c.id)
                    )
                )
            }
            project.overlayClips.sortedBy { it.startMs }.forEach { ov ->
                add(
                    JumpEntry(
                        id = "o_${ov.id}",
                        title = "Card: ${ov.label.ifBlank { ov.expectedFileName }}",
                        subtitle = fmtTimecode(ov.startMs),
                        timeMs = ov.startMs,
                        icon = Icons.Rounded.Layers,
                        tint = StudioColors.Gold,
                        selection = SelectedTrackItem.Overlay(ov.id)
                    )
                )
            }
            project.textClips.sortedBy { it.startMs }.forEach { tc ->
                add(
                    JumpEntry(
                        id = "t_${tc.id}",
                        title = tc.text,
                        subtitle = "Caption • ${fmtTimecode(tc.startMs)}",
                        timeMs = tc.startMs,
                        icon = Icons.Rounded.Subtitles,
                        tint = Color(0xFF38BDF8),
                        selection = SelectedTrackItem.Text(tc.id)
                    )
                )
            }
        }
    }

    val filtered = remember(allEntries, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) allEntries.take(80)
        else allEntries.filter {
            it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q)
        }.take(80)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Surface,
        titleContentColor = StudioColors.TextPrimary,
        textContentColor = StudioColors.TextPrimary,
        title = { Text("Quick Jump", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search shot, card, caption, marker...", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("quick_jump_search")
                )
                if (filtered.isEmpty()) {
                    Text(
                        "No matching items found.",
                        color = StudioColors.TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filtered, key = { it.id }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onJump(entry.timeMs, entry.selection)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(entry.icon, contentDescription = null, tint = entry.tint, modifier = Modifier.size(18.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.title, color = StudioColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text(entry.subtitle, color = StudioColors.TextSecondary, fontSize = 10.sp, maxLines = 1)
                                }
                                Text(fmtTimecode(entry.timeMs), color = StudioColors.Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
