package com.donghua.cutstudio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.ExportResolution
import com.donghua.cutstudio.data.model.ProjectDocument
import com.donghua.cutstudio.ui.theme.StudioColors

@Composable
fun HomeScreen(
    savedProjects: List<ProjectDocument>,
    corruptWarning: String? = null,
    onDismissCorruptWarning: () -> Unit = {},
    onNewProject: (name: String, ratio: String, fps: Int, resolution: ExportResolution) -> Unit,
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
            modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp)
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
                Text("v10.0.0 Pro • Media3 GPU • FFmpeg 8.1", color = StudioColors.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (!corruptWarning.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioColors.Gold.copy(alpha = 0.14f))
                    .border(1.dp, StudioColors.Gold.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.WarningAmber, contentDescription = "Warning", tint = StudioColors.Gold, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(corruptWarning, color = StudioColors.Gold, fontSize = 11.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismissCorruptWarning) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss warning", tint = StudioColors.Gold, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Primary CTA: New Project
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("new_project_button")
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.horizontalGradient(listOf(StudioColors.Primary, Color(0xFFFF6B4A))))
                .clickable { showNewDialog = true }
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("New Project", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("8-track timeline, live GPU shaders, keyframes & LUTs", color = Color.White.copy(alpha = 0.88f), fontSize = 12.sp)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Secondary CTA: Import JSON Draft
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("import_json_button")
                .clip(RoundedCornerShape(18.dp))
                .background(StudioColors.SurfaceRaised)
                .border(1.dp, StudioColors.Cyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                .clickable { onImportJson() }
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(StudioColors.Cyan.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, tint = StudioColors.Cyan, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Import Draft JSON", color = StudioColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Bi-directional sample-sheet.json / .dcs.json sync", color = StudioColors.TextSecondary, fontSize = 11.sp)
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = StudioColors.Cyan)
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            "Auto-Saved Projects (${savedProjects.size})",
            color = StudioColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 10.dp)
        )

        if (savedProjects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(StudioColors.Surface)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(16.dp))
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = StudioColors.TextSecondary, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("No saved projects yet", color = StudioColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Create a project or import a desktop JSON draft to begin", color = StudioColors.TextSecondary, fontSize = 11.sp)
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
                            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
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
                            Text(proj.config.name, color = StudioColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                            Text(
                                "${proj.config.aspectRatio} • ${proj.config.fps}fps • ${proj.videoClips.size} shots • ${proj.overlayClips.size} cards",
                                color = StudioColors.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                        Text(formatTimeShort(proj.totalDurationMs), color = StudioColors.Gold, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        IconButton(onClick = { onDeleteProject(proj) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete project", tint = StudioColors.TextSecondary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        var projName by remember { mutableStateOf("Donghua Episode") }
        var ratio by remember { mutableStateOf("16:9") }
        var fps by remember { mutableIntStateOf(25) }
        var resolution by remember { mutableStateOf(ExportResolution.FHD_1080P) }

        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            containerColor = StudioColors.SurfaceRaised,
            title = { Text("Create New Project", color = StudioColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = projName,
                        onValueChange = { projName = it },
                        label = { Text("Project Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_project_name_input")
                    )
                    Text("Aspect Ratio", color = StudioColors.TextSecondary, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("16:9", "9:16", "1:1", "4:5").forEach { r ->
                            FilterChip(selected = ratio == r, onClick = { ratio = r }, label = { Text(r) })
                        }
                    }
                    Text("Frame Rate (FPS)", color = StudioColors.TextSecondary, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(24, 25, 30, 50, 60).forEach { f ->
                            FilterChip(selected = fps == f, onClick = { fps = f }, label = { Text("${f}fps") })
                        }
                    }
                    Text("Canvas Resolution", color = StudioColors.TextSecondary, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        ExportResolution.entries.forEach { res ->
                            FilterChip(selected = resolution == res, onClick = { resolution = res }, label = { Text(res.label) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNewDialog = false
                        onNewProject(projName.ifBlank { "Untitled Project" }, ratio, fps, resolution)
                    },
                    modifier = Modifier.testTag("confirm_create_project_button")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

fun formatTimeShort(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format("%02d:%02d", totalSec / 60L, totalSec % 60L)
}
