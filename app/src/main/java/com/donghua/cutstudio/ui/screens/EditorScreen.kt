package com.donghua.cutstudio.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.data.model.ExportState
import com.donghua.cutstudio.data.model.ProjectDocument
import com.donghua.cutstudio.data.model.VideoEffectPreset
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.screens.editor.*
import com.donghua.cutstudio.ui.theme.StudioColors

/**
 * v10.0.0 Modularized EditorScreen Shell.
 * Orchestrates PreviewStage, InspectorPanel, MultiTrackTimeline, DockedToolBar,
 * CurveEditorSheet, ExportSheet, MediaBrowserSheet, and QuickJumpDialog.
 */
@Composable
fun EditorScreen(
    vm: EditorViewModel,
    project: ProjectDocument,
    onBack: () -> Unit,
    onOpenRelink: () -> Unit,
    onAddVideo: () -> Unit,
    onAddPipVideo: () -> Unit,
    onAddOverlay: () -> Unit,
    onAddLut: () -> Unit,
    onAddAudio: (String) -> Unit,
    onImportSrt: () -> Unit,
    onExportSrt: () -> Unit,
    onReplaceVideo: () -> Unit,
    onRequestNotifPermission: () -> Unit
) {
    val selected by vm.selected.collectAsState()
    val playheadMs by vm.playheadMs.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val timelineZoom by vm.timelineZoom.collectAsState()
    val timelineExpanded by vm.timelineExpanded.collectAsState()
    val fullscreen by vm.fullscreenPreview.collectAsState()
    val statusMessage by vm.statusMessage.collectAsState()
    val lastSavedLabel by vm.lastSavedLabel.collectAsState()
    val canUndo by vm.canUndoFlow.collectAsState()
    val canRedo by vm.canRedoFlow.collectAsState()
    val activeTab by vm.activeToolTab.collectAsState()
    val exportState by vm.exportState.collectAsState()

    var showCurveSheet by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    var showQuickJump by remember { mutableStateOf(false) }
    var showAddTextDialog by remember { mutableStateOf(false) }
    var newTextDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.Bg)
    ) {
        // Top Studio Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(StudioColors.Surface)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to projects", tint = StudioColors.TextPrimary)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { vm.cycleAspectRatio() }
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = project.config.name,
                    color = StudioColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${project.config.aspectRatio} • ${project.config.fps}fps • $lastSavedLabel",
                    color = StudioColors.TextSecondary,
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }
            IconButton(onClick = { vm.undo() }, enabled = canUndo, modifier = Modifier.testTag("editor_undo_button")) {
                Icon(
                    Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    tint = if (canUndo) StudioColors.TextPrimary else StudioColors.TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = { vm.redo() }, enabled = canRedo, modifier = Modifier.testTag("editor_redo_button")) {
                Icon(
                    Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    tint = if (canRedo) StudioColors.TextPrimary else StudioColors.TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = { showQuickJump = true }, modifier = Modifier.testTag("editor_quick_jump_button")) {
                Icon(Icons.Rounded.Search, contentDescription = "Quick jump", tint = StudioColors.Cyan, modifier = Modifier.size(20.dp))
            }
            Button(
                onClick = { showExportSheet = true },
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Primary),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .height(36.dp)
                    .minimumInteractiveComponentSize()
                    .padding(end = 6.dp)
                    .testTag("editor_export_button")
            ) {
                Text("Export", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }

        // Inline Live Export Banner when sheet is closed
        AnimatedVisibility(visible = exportState is ExportState.Running && !showExportSheet) {
            val running = exportState as? ExportState.Running
            if (running != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF132032))
                        .clickable { showExportSheet = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { running.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.width(64.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = StudioColors.Cyan,
                        trackColor = Color(0xFF0A0F1A)
                    )
                    Text(
                        "${running.phase} • ${(running.progress * 100).toInt()}%",
                        color = StudioColors.Cyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Text("View", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Live GPU Preview Stage
        PreviewStage(
            vm = vm,
            project = project,
            playheadMs = playheadMs,
            isPlaying = isPlaying,
            selected = selected,
            statusMessage = statusMessage,
            fullscreen = fullscreen,
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (fullscreen) 1f else if (timelineExpanded) 0.34f else 0.48f)
        )

        // Bottom Multi-Track Studio Area (hidden in fullscreen preview)
        if (!fullscreen) {
            InspectorPanel(
                vm = vm,
                project = project,
                selected = selected,
                activeTab = activeTab,
                onAddLut = onAddLut,
                onClose = { vm.setActiveToolTab("edit") }
            )

            MultiTrackTimeline(
                vm = vm,
                project = project,
                playheadMs = playheadMs,
                timelineZoom = timelineZoom,
                selected = selected,
                expanded = timelineExpanded,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(if (timelineExpanded) 0.66f else 0.52f)
            )

            DockedToolBar(
                selected = selected,
                activeTab = activeTab,
                onSelectTab = { tab ->
                    vm.setActiveToolTab(if (activeTab == tab) "edit" else tab)
                },
                onSplit = { vm.splitAtPlayhead() },
                onDelete = { vm.deleteSelected() },
                onDuplicate = { vm.duplicateSelectedVideo() },
                onFreeze = { vm.freezeFrameAtPlayhead() },
                onReplace = onReplaceVideo,
                onCopyAttrs = { vm.copyAttributesFromSelected() },
                onPasteAttrs = { vm.pasteAttributesToSelected() },
                onOpenCurve = { showCurveSheet = true },
                onOpenMediaBrowser = { showMediaSheet = true },
                onAddMarker = { vm.addMarkerAtPlayhead() },
                onAddText = { showAddTextDialog = true },
                onAddEffectLayer = { vm.addEffectLayer(VideoEffectPreset.VIGNETTE) },
                onMoveLeft = { vm.moveSelectedVideo(-1) },
                onMoveRight = { vm.moveSelectedVideo(1) }
            )
        }
    }

    // Bottom Sheets & Dialogs
    if (showCurveSheet) {
        CurveEditorSheet(
            vm = vm,
            project = project,
            selected = selected,
            playheadMs = playheadMs,
            onDismiss = { showCurveSheet = false }
        )
    }

    if (showExportSheet) {
        ExportSheet(
            vm = vm,
            project = project,
            onExportSrt = onExportSrt,
            onRequestNotifPermission = onRequestNotifPermission,
            onDismiss = { showExportSheet = false }
        )
    }

    if (showMediaSheet) {
        MediaBrowserSheet(
            vm = vm,
            onAddVideo = onAddVideo,
            onAddPipVideo = onAddPipVideo,
            onAddOverlay = onAddOverlay,
            onAddLut = onAddLut,
            onAddAudio = onAddAudio,
            onImportSrt = onImportSrt,
            onAddTextClick = { showAddTextDialog = true },
            onOpenRelink = onOpenRelink,
            onDismiss = { showMediaSheet = false }
        )
    }

    if (showQuickJump) {
        QuickJumpDialog(
            project = project,
            onJump = { timeMs, sel ->
                vm.setPlayhead(timeMs)
                if (sel != null) vm.selectItem(sel)
            },
            onDismiss = { showQuickJump = false }
        )
    }

    if (showAddTextDialog) {
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            containerColor = StudioColors.Surface,
            titleContentColor = StudioColors.TextPrimary,
            textContentColor = StudioColors.TextPrimary,
            title = { Text("Add Subtitle / Text", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newTextDraft,
                    onValueChange = { newTextDraft = it },
                    label = { Text("Text (UTF-8 / বাংলা)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("add_text_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.addTextClip(newTextDraft.trim())
                        newTextDraft = ""
                        showAddTextDialog = false
                    },
                    modifier = Modifier.testTag("confirm_add_text_button")
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTextDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
