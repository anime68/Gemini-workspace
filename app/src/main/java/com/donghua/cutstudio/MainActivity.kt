package com.donghua.cutstudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.donghua.cutstudio.ui.AppScreen
import com.donghua.cutstudio.ui.EditorViewModel
import com.donghua.cutstudio.ui.screens.EditorScreen
import com.donghua.cutstudio.ui.screens.HomeScreen
import com.donghua.cutstudio.ui.screens.RelinkScreen
import com.donghua.cutstudio.ui.theme.DonghuaCutStudioTheme
import com.donghua.cutstudio.ui.theme.StudioColors
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DonghuaCutStudioTheme {
                DonghuaCutStudioRoot(vm)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        vm.saveNow()
    }

    override fun onStop() {
        super.onStop()
        vm.saveNow()
    }
}

@Composable
private fun DonghuaCutStudioRoot(vm: EditorViewModel) {
    val screen by vm.screen.collectAsState()
    val project by vm.project.collectAsState()
    val savedProjects by vm.savedProjects.collectAsState()
    val msg by vm.statusMessage.collectAsState()

    LaunchedEffect(msg) {
        if (msg != null) {
            delay(1150L)
            vm.clearMessage()
        }
    }

    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importDraftJson(uri)
    }

    var pendingAssetId by remember { mutableStateOf<String?>(null) }
    val assetFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = pendingAssetId
        if (uri != null && id != null) vm.linkAsset(id, uri)
        pendingAssetId = null
    }

    val cardsFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.bulkLinkCardsFolder(uri)
    }

    val cardsZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.bulkLinkCardsZip(uri)
    }

    val srtImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importSrtCaptions(uri)
    }

    val srtExportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        if (uri != null) vm.exportSrtCaptions(uri)
    }

    val replaceVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.replaceSelectedVideoClip(uri)
    }

    val addVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addVideoFromPicker(uri)
    }

    val addOverlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addOverlayImageFromPicker(uri)
    }

    var pendingAudioType by remember { mutableStateOf("bgm") }
    val addAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addAudioFromPicker(uri, pendingAudioType)
    }

    Scaffold(
        containerColor = StudioColors.Bg,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (screen) {
                AppScreen.Home -> HomeScreen(
                    savedProjects = savedProjects,
                    onNewProject = { name, ratio -> vm.createNewProject(name, ratio) },
                    onImportJson = { jsonPicker.launch(arrayOf("application/json", "*/*")) },
                    onOpenProject = { vm.openSavedProject(it) },
                    onDeleteProject = { vm.deleteProject(it.id) }
                )

                AppScreen.Relink -> project?.let { doc ->
                    BackHandler { vm.setScreen(AppScreen.Home) }
                    RelinkScreen(
                        project = doc,
                        onBack = { vm.setScreen(AppScreen.Home) },
                        onPickAsset = { asset ->
                            pendingAssetId = asset.id
                            val mime = when {
                                asset.expectedName.endsWith(".mp4", true) || asset.expectedName.endsWith(".mkv", true) -> arrayOf("video/*")
                                asset.expectedName.endsWith(".png", true) || asset.expectedName.endsWith(".jpg", true) -> arrayOf("image/*")
                                else -> arrayOf("audio/*", "*/*")
                            }
                            assetFilePicker.launch(mime)
                        },
                        onPickCardsFolder = { cardsFolderPicker.launch(null) },
                        onPickCardsZip = { cardsZipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                        onContinueToEditor = { vm.setScreen(AppScreen.Editor) }
                    )
                }

                AppScreen.Editor -> project?.let { doc ->
                    BackHandler {
                        vm.saveNow()
                        vm.setScreen(AppScreen.Home)
                    }
                    EditorScreen(
                        vm = vm,
                        project = doc,
                        onBack = {
                            vm.saveNow()
                            vm.setScreen(AppScreen.Home)
                        },
                        onOpenRelink = { vm.setScreen(AppScreen.Relink) },
                        onAddVideo = { addVideoPicker.launch(arrayOf("video/*")) },
                        onAddOverlay = { addOverlayPicker.launch(arrayOf("image/*")) },
                        onAddAudio = { type ->
                            pendingAudioType = type
                            addAudioPicker.launch(arrayOf("audio/*"))
                        },
                        onImportSrt = { srtImportPicker.launch(arrayOf("application/x-subrip", "text/*", "*/*")) },
                        onExportSrt = { srtExportPicker.launch("${doc.config.name.replace(" ", "_")}_captions.srt") },
                        onReplaceVideo = { replaceVideoPicker.launch(arrayOf("video/*")) }
                    )
                }
            }

            // v9.2.0 Action popup only shown here outside Editor (Editor displays it in the bar below preview!)
            AnimatedVisibility(
                visible = !msg.isNullOrBlank() && screen != AppScreen.Editor,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 56.dp, start = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xE60F172A))
                        .border(1.dp, StudioColors.Cyan.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = msg ?: "",
                        color = StudioColors.Cyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
