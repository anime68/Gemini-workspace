package com.donghua.cutstudio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.ProjectDocument
import com.donghua.cutstudio.ui.theme.StudioColors

@Composable
fun HomeScreen(
    savedProjects: List<ProjectDocument>,
    onNewProject: (name: String, ratio: String) -> Unit,
    onImportJson: () -> Unit,
    onOpenProject: (ProjectDocument) -> Unit,
    onDeleteProject: (ProjectDocument) -> Unit
) {
    var showNewDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.Bg)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(StudioColors.Primary, StudioColors.Gold, StudioColors.Cyan))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.MovieCreation, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Donghua Cut Studio", color = StudioColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("v9.2.1 Pro • FFmpeg 8.1 • Auto-Save", color = StudioColors.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(StudioColors.Primary, Color(0xFF9B1B48))))
                .clickable { showNewDialog = true }
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("New Project", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Multi-track timeline, filmstrips, keyframes & effects", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(StudioColors.SurfaceRaised)
                .border(1.dp, StudioColors.Cyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                .clickable { onImportJson() }
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(StudioColors.Cyan.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, tint = StudioColors.Cyan, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Import Draft JSON", color = StudioColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Load sample-sheet.json, relink RAW video & cards folder", color = StudioColors.TextSecondary, fontSize = 11.sp)
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = StudioColors.Cyan)
            }
        }

        Spacer(Modifier.height(20.dp))
        Text("Auto-Saved Projects", color = StudioColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))

        if (savedProjects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(StudioColors.Surface)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(16.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = StudioColors.TextSecondary, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("No saved projects yet", color = StudioColors.TextSecondary, fontSize = 13.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(savedProjects, key = { it.id }) { proj ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(StudioColors.Surface)
                            .border(1.dp, StudioColors.Border, RoundedCornerShape(14.dp))
                            .clickable { onOpenProject(proj) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(StudioColors.SurfaceRaised),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (proj.importedFromJson) Icons.Rounded.DataObject else Icons.Rounded.Movie,
                                contentDescription = null,
                                tint = if (proj.importedFromJson) StudioColors.Gold else StudioColors.Primary
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(proj.config.name, color = StudioColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                "${proj.videoClips.size} shots • ${proj.overlayClips.size} cards • ${proj.audioClips.size} audio",
                                color = StudioColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Text(formatTimeShort(proj.totalDurationMs), color = StudioColors.Gold, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        IconButton(onClick = { onDeleteProject(proj) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = StudioColors.TextSecondary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        var projName by remember { mutableStateOf("Donghua Episode") }
        var ratio by remember { mutableStateOf("16:9") }
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Create New Project", color = StudioColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(value = projName, onValueChange = { projName = it }, label = { Text("Project Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Aspect Ratio", color = StudioColors.TextSecondary, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("16:9", "9:16", "1:1").forEach { r ->
                            FilterChip(selected = ratio == r, onClick = { ratio = r }, label = { Text(r) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showNewDialog = false; onNewProject(projName.ifBlank { "Untitled Project" }, ratio) }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewDialog = false }) { Text("Cancel") } }
        )
    }
}

fun formatTimeShort(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format("%02d:%02d", totalSec / 60L, totalSec % 60L)
}
