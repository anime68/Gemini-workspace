package com.donghua.cutstudio.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.donghua.cutstudio.data.io.ProjectDraftSerializer
import com.donghua.cutstudio.data.io.SampleSheetImporter
import com.donghua.cutstudio.data.model.*
import com.donghua.cutstudio.engine.DevicePerf
import com.donghua.cutstudio.engine.DeviceTier
import com.donghua.cutstudio.engine.FFmpegEngine
import com.donghua.cutstudio.engine.FontManager
import com.donghua.cutstudio.engine.ProxyGenerator
import com.donghua.cutstudio.engine.ThumbnailCache
import com.donghua.cutstudio.engine.WaveformCache
import com.donghua.cutstudio.service.ExportForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

sealed class AppScreen {
    data object Home : AppScreen()
    data object Relink : AppScreen()
    data object Editor : AppScreen()
}

data class InterpolatedTransform(
    val scale: Float = 1f,
    val posX: Float = 0f,
    val posY: Float = 0f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val crop: CropSpec = CropSpec()
)

/**
 * v10.0.0 Hardened EditorViewModel.
 * Fixes & Upgrades:
 * - Mutex-serialized disk auto-saves with saveNow() deduplication
 * - Thread-safe bounded Undo/Redo stack (max 30 snapshots) with StateFlow flags
 * - Overlay ZIP & proxy cache cleanup on deleteProject()
 * - Shared ExportState backed by ExportForegroundService (mediaProcessing)
 * - BOM-safe SRT & ASS caption import/export + bi-directional JSON draft/sample-sheet export
 * - PiP video track, Effects/Adjustment layer track, .cube 3D LUT picker
 * - Keyframe interpolation, custom Bézier curve updates, < ◆ > navigation
 * - Corrupt project reporting on Home screen
 */
class EditorViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        private const val TAG = "EditorViewModel"
        private const val MAX_UNDO_HISTORY = 30
    }

    private val saveMutex = Mutex()
    private val undoLock = Any()

    private val _screen = MutableStateFlow<AppScreen>(AppScreen.Home)
    val screen: StateFlow<AppScreen> = _screen.asStateFlow()

    private val _project = MutableStateFlow<ProjectDocument?>(null)
    val project: StateFlow<ProjectDocument?> = _project.asStateFlow()

    private val _savedProjects = MutableStateFlow<List<ProjectDocument>>(emptyList())
    val savedProjects: StateFlow<List<ProjectDocument>> = _savedProjects.asStateFlow()

    private val _corruptProjectsWarning = MutableStateFlow<String?>(null)
    val corruptProjectsWarning: StateFlow<String?> = _corruptProjectsWarning.asStateFlow()

    private val _selected = MutableStateFlow<SelectedTrackItem?>(null)
    val selected: StateFlow<SelectedTrackItem?> = _selected.asStateFlow()

    private val _multiSelectMode = MutableStateFlow(false)
    val multiSelectMode: StateFlow<Boolean> = _multiSelectMode.asStateFlow()

    private val _selectedVideoIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedVideoIds: StateFlow<Set<String>> = _selectedVideoIds.asStateFlow()

    private val _fullscreenPreview = MutableStateFlow(false)
    val fullscreenPreview: StateFlow<Boolean> = _fullscreenPreview.asStateFlow()

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _timelineZoom = MutableStateFlow(1.0f)
    val timelineZoom: StateFlow<Float> = _timelineZoom.asStateFlow()

    private val _timelineExpanded = MutableStateFlow(false)
    val timelineExpanded: StateFlow<Boolean> = _timelineExpanded.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _lastSavedLabel = MutableStateFlow("Saved")
    val lastSavedLabel: StateFlow<String> = _lastSavedLabel.asStateFlow()

    val exportState: StateFlow<ExportState> = ExportForegroundService.exportState

    private val _trackVideoLocked = MutableStateFlow(false)
    val trackVideoLocked: StateFlow<Boolean> = _trackVideoLocked.asStateFlow()

    private val _trackAudioMuted = MutableStateFlow(false)
    val trackAudioMuted: StateFlow<Boolean> = _trackAudioMuted.asStateFlow()

    private val _trackTextHidden = MutableStateFlow(false)
    val trackTextHidden: StateFlow<Boolean> = _trackTextHidden.asStateFlow()

    private val _showGuides = MutableStateFlow(false)
    val showGuides: StateFlow<Boolean> = _showGuides.asStateFlow()

    private val _snapCenterX = MutableStateFlow(false)
    val snapCenterX: StateFlow<Boolean> = _snapCenterX.asStateFlow()

    private val _snapCenterY = MutableStateFlow(false)
    val snapCenterY: StateFlow<Boolean> = _snapCenterY.asStateFlow()

    private val _snapEnabled = MutableStateFlow(true)
    val snapEnabled: StateFlow<Boolean> = _snapEnabled.asStateFlow()

    private val _beforeAfterActive = MutableStateFlow(false)
    val beforeAfterActive: StateFlow<Boolean> = _beforeAfterActive.asStateFlow()

    private val _proxyBusy = MutableStateFlow(false)
    val proxyBusy: StateFlow<Boolean> = _proxyBusy.asStateFlow()

    private val _copiedAttributes = MutableStateFlow<ClipboardAttributes?>(null)
    val copiedAttributes: StateFlow<ClipboardAttributes?> = _copiedAttributes.asStateFlow()

    private val _canUndoFlow = MutableStateFlow(false)
    val canUndoFlow: StateFlow<Boolean> = _canUndoFlow.asStateFlow()

    private val _canRedoFlow = MutableStateFlow(false)
    val canRedoFlow: StateFlow<Boolean> = _canRedoFlow.asStateFlow()

    private val _deviceTier = MutableStateFlow(DevicePerf.detectTier(app))
    val deviceTier: StateFlow<DeviceTier> = _deviceTier.asStateFlow()

    private val _activeToolTab = MutableStateFlow("edit")
    val activeToolTab: StateFlow<String> = _activeToolTab.asStateFlow()

    private val undoStack = ArrayDeque<ProjectDocument>()
    private val redoStack = ArrayDeque<ProjectDocument>()

    @Volatile
    private var lastSavedTimestampMs = 0L

    init {
        viewModelScope.launch(Dispatchers.IO) {
            FontManager.ensureFontsExtracted(getApplication())
            ThumbnailCache.configureForTier(getApplication())
        }
        refreshSavedProjects()
    }

    fun clearMessage() { _statusMessage.value = null }
    fun showMessage(msg: String) { _statusMessage.value = msg }
    fun setScreen(s: AppScreen) { _screen.value = s }
    fun setActiveToolTab(tab: String) { _activeToolTab.value = tab }
    fun toggleTimelineExpanded() { _timelineExpanded.value = !_timelineExpanded.value }
    fun toggleFullscreenPreview() { _fullscreenPreview.value = !_fullscreenPreview.value }
    fun toggleSnap() { _snapEnabled.value = !_snapEnabled.value }
    fun toggleGuides() { _showGuides.value = !_showGuides.value }
    fun setBeforeAfter(active: Boolean) { _beforeAfterActive.value = active }
    fun clearCenterSnapGuides() { _snapCenterX.value = false; _snapCenterY.value = false }
    fun setSnapGuides(centerX: Boolean, centerY: Boolean) { _snapCenterX.value = centerX; _snapCenterY.value = centerY }

    fun setDeviceTierOverride(tier: DeviceTier?) {
        DevicePerf.setManualOverride(getApplication(), tier)
        val effective = DevicePerf.detectTier(getApplication())
        _deviceTier.value = effective
        ThumbnailCache.configureForTier(getApplication())
        _statusMessage.value = "Perf tier: ${effective.label}"
    }

    fun setPlayhead(ms: Long) {
        val maxMs = _project.value?.totalDurationMs ?: 1000L
        _playheadMs.value = ms.coerceIn(0L, maxMs)
    }

    fun nudgePlayhead(deltaMs: Long) {
        setPlayhead(_playheadMs.value + deltaMs)
    }

    fun togglePlaying() { _isPlaying.value = !_isPlaying.value }
    fun setPlaying(playing: Boolean) { _isPlaying.value = playing }
    fun setTimelineZoom(z: Float) { _timelineZoom.value = z.coerceIn(0.2f, 8.0f) }

    fun selectItem(item: SelectedTrackItem?) {
        _selected.value = item
        clearCenterSnapGuides()
    }

    fun toggleMultiSelectMode() {
        val next = !_multiSelectMode.value
        _multiSelectMode.value = next
        if (!next) _selectedVideoIds.value = emptySet()
    }

    fun toggleMultiSelectClip(clipId: String) {
        val cur = _selectedVideoIds.value.toMutableSet()
        if (!cur.add(clipId)) cur.remove(clipId)
        _selectedVideoIds.value = cur
    }

    fun toggleVideoLock() { _trackVideoLocked.value = !_trackVideoLocked.value }
    fun toggleAudioMuteAll() { _trackAudioMuted.value = !_trackAudioMuted.value }
    fun toggleTextHidden() { _trackTextHidden.value = !_trackTextHidden.value }

    private fun syncUndoFlowsLocked() {
        _canUndoFlow.value = undoStack.isNotEmpty()
        _canRedoFlow.value = redoStack.isNotEmpty()
    }

    private fun pushUndo(snapshot: ProjectDocument) {
        synchronized(undoLock) {
            if (undoStack.size >= MAX_UNDO_HISTORY) undoStack.removeFirst()
            undoStack.addLast(snapshot)
            redoStack.clear()
            syncUndoFlowsLocked()
        }
    }

    private fun clearUndoHistory() {
        synchronized(undoLock) {
            undoStack.clear()
            redoStack.clear()
            syncUndoFlowsLocked()
        }
    }

    fun undo() {
        val prev = synchronized(undoLock) {
            if (undoStack.isEmpty()) return
            _project.value?.let { cur ->
                if (redoStack.size >= MAX_UNDO_HISTORY) redoStack.removeFirst()
                redoStack.addLast(cur)
            }
            val p = undoStack.removeLast()
            syncUndoFlowsLocked()
            p
        }
        _project.value = prev
        saveNow(force = true)
        _statusMessage.value = "Undo"
    }

    fun redo() {
        val next = synchronized(undoLock) {
            if (redoStack.isEmpty()) return
            _project.value?.let { cur ->
                if (undoStack.size >= MAX_UNDO_HISTORY) undoStack.removeFirst()
                undoStack.addLast(cur)
            }
            val n = redoStack.removeLast()
            syncUndoFlowsLocked()
            n
        }
        _project.value = next
        saveNow(force = true)
        _statusMessage.value = "Redo"
    }

    fun saveNow(force: Boolean = false) {
        val doc = _project.value ?: return
        if (!force && doc.updatedAtMs == lastSavedTimestampMs) return
        viewModelScope.launch(Dispatchers.IO) {
            saveMutex.withLock {
                val latest = _project.value ?: return@withLock
                if (!force && latest.updatedAtMs == lastSavedTimestampMs) return@withLock
                runCatching {
                    SampleSheetImporter.saveProjectLocally(getApplication(), latest)
                    lastSavedTimestampMs = latest.updatedAtMs
                    val result = SampleSheetImporter.listSavedProjectsWithReport(getApplication())
                    _savedProjects.value = result.projects
                    _lastSavedLabel.value = "Auto-saved"
                }.onFailure { err ->
                    Log.e(TAG, "Auto-save failed: ${err.message}", err)
                    _lastSavedLabel.value = "Save failed"
                }
            }
        }
    }

    private fun updateProject(recordUndo: Boolean = true, transform: (ProjectDocument) -> ProjectDocument) {
        val cur = _project.value ?: return
        if (recordUndo) pushUndo(cur)
        val updated = transform(cur).copy(updatedAtMs = System.currentTimeMillis())
        val withLanes = updated.copy(audioClips = SampleSheetImporter.assignAudioLanes(updated.audioClips))
        _project.value = withLanes
        _lastSavedLabel.value = "Saving..."
        saveNow(force = true)
    }

    fun refreshSavedProjects() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = SampleSheetImporter.listSavedProjectsWithReport(getApplication())
            _savedProjects.value = result.projects
            _corruptProjectsWarning.value = if (result.corruptFiles.isNotEmpty()) {
                "Skipped ${result.corruptFiles.size} corrupt file(s): ${result.corruptFiles.joinToString(", ")}"
            } else {
                null
            }
        }
    }

    fun dismissCorruptWarning() { _corruptProjectsWarning.value = null }

    fun deleteProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val doc = _savedProjects.value.firstOrNull { it.id == projectId }
            doc?.assets?.forEach { asset ->
                asset.proxyPath?.let { p -> runCatching { File(p).delete() } }
            }
            SampleSheetImporter.deleteSavedProject(getApplication(), projectId)
            val result = SampleSheetImporter.listSavedProjectsWithReport(getApplication())
            _savedProjects.value = result.projects
            if (_project.value?.id == projectId) {
                _project.value = null
                _screen.value = AppScreen.Home
            }
        }
    }

    fun createNewProject(
        name: String = "New Donghua Project",
        aspectRatio: String = "16:9",
        fps: Int = 25,
        resolution: ExportResolution = ExportResolution.FHD_1080P
    ) {
        val baseLong = if (resolution == ExportResolution.SOURCE) 1920 else resolution.width
        val baseShort = if (resolution == ExportResolution.SOURCE) 1080 else resolution.height
        val (w, h) = when (aspectRatio) {
            "9:16" -> baseShort to baseLong
            "1:1" -> baseShort to baseShort
            "4:5" -> ((baseShort * 4) / 5).let { it - (it % 2) } to baseShort
            else -> baseLong to baseShort
        }
        val doc = ProjectDocument(
            config = ProjectConfig(
                name = name.trim().ifBlank { "Untitled Project" },
                width = w,
                height = h,
                fps = fps.coerceIn(24, 60),
                aspectRatio = aspectRatio
            )
        )
        clearUndoHistory()
        _project.value = doc
        _playheadMs.value = 0L
        _selected.value = null
        _isPlaying.value = false
        _screen.value = AppScreen.Editor
        saveNow(force = true)
    }

    fun openSavedProject(doc: ProjectDocument) {
        clearUndoHistory()
        _project.value = doc
        _playheadMs.value = 0L
        _selected.value = null
        _isPlaying.value = false
        _screen.value = AppScreen.Editor
    }

    fun importDraftJson(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    SampleSheetImporter.readTextFromUri(getApplication(), uri)
                }
                val parsed = SampleSheetImporter.parseSampleSheet(text)
                clearUndoHistory()
                _project.value = parsed
                _playheadMs.value = 0L
                _selected.value = null
                _isPlaying.value = false
                _screen.value = if (parsed.assets.any { !it.isLinked }) AppScreen.Relink else AppScreen.Editor
                _statusMessage.value = "Loaded ${parsed.videoClips.size} shots, ${parsed.overlayClips.size} cards, ${parsed.audioClips.size} audio."
                saveNow(force = true)
            }.onFailure { err ->
                Log.e(TAG, "JSON import failed: ${err.message}", err)
                _statusMessage.value = "JSON Import Error: ${err.message ?: "Invalid format"}"
            }
        }
    }

    fun exportDraftJsonToDownloads() {
        val doc = _project.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val saved = ProjectDraftSerializer.saveDraftToDownloads(getApplication(), doc)
            _statusMessage.value = if (saved != null) "Draft saved: $saved" else "Failed exporting .dcs.json"
        }
    }

    fun exportSampleSheetToDownloads() {
        val doc = _project.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val saved = ProjectDraftSerializer.saveSampleSheetToDownloads(getApplication(), doc)
            _statusMessage.value = if (saved != null) "Sample sheet saved: $saved" else "Failed exporting sample-sheet.json"
        }
    }

    fun linkAsset(assetId: String, uri: Uri) {
        SampleSheetImporter.takePersistableReadPermission(getApplication(), uri)
        viewModelScope.launch {
            val (dur, w, h) = withContext(Dispatchers.IO) {
                FFmpegEngine.probeDurationMs(getApplication(), uri.toString())
            }
            updateProject(recordUndo = false) { doc ->
                doc.copy(assets = doc.assets.map { a ->
                    if (a.id == assetId) a.copy(safUri = uri.toString(), durationMs = dur, width = w, height = h) else a
                })
            }
            _statusMessage.value = "Media linked!"
        }
    }

    fun bulkLinkCardsFolder(treeUri: Uri) {
        SampleSheetImporter.takePersistableReadPermission(getApplication(), treeUri)
        viewModelScope.launch(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(getApplication(), treeUri) ?: return@launch
            val filesByName = root.listFiles()
                .filter { it.isFile && !it.name.isNullOrBlank() }
                .associateBy { it.name!!.lowercase() }
            var matched = 0
            updateProject(recordUndo = false) { doc ->
                doc.copy(assets = doc.assets.map { a ->
                    if (a.role == MediaRole.OVERLAY_CARD) {
                        val hit = filesByName[a.expectedName.lowercase()]
                        if (hit != null) {
                            matched++
                            a.copy(safUri = hit.uri.toString())
                        } else a
                    } else a
                })
            }
            _statusMessage.value = "Auto-linked $matched overlay card(s) from folder!"
        }
    }

    fun bulkLinkCardsZip(zipUri: Uri) {
        val currentProject = _project.value ?: return
        _statusMessage.value = "Extracting cards ZIP..."
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val extracted = SampleSheetImporter.extractOverlayZipSafe(getApplication(), zipUri, currentProject.id)
                var matched = 0
                updateProject(recordUndo = false) { doc ->
                    doc.copy(
                        config = doc.config.copy(overlayCacheDir = File(getApplication<Application>().cacheDir, "overlay_cards/${doc.id}").absolutePath),
                        assets = doc.assets.map { a ->
                            if (a.role == MediaRole.OVERLAY_CARD) {
                                val hit = extracted[a.expectedName.lowercase()]
                                if (hit != null) {
                                    matched++
                                    a.copy(cachedPath = hit.absolutePath, safUri = null)
                                } else a
                            } else a
                        }
                    )
                }
                val totalCards = currentProject.assets.count { it.role == MediaRole.OVERLAY_CARD }
                _statusMessage.value = "Linked $matched/$totalCards cards from ZIP (${extracted.size} extracted)"
            }.onFailure { err ->
                Log.e(TAG, "ZIP import failed: ${err.message}", err)
                _statusMessage.value = "ZIP Error: ${err.message}"
            }
        }
    }

    private fun resolveDisplayName(uri: Uri, fallback: String): String {
        return runCatching {
            getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun addVideoFromPicker(uri: Uri, asPip: Boolean = false) {
        SampleSheetImporter.takePersistableReadPermission(getApplication(), uri)
        viewModelScope.launch {
            val (dur, w, h) = withContext(Dispatchers.IO) {
                FFmpegEngine.probeDurationMs(getApplication(), uri.toString())
            }
            val safeDur = if (dur > 200L) dur else 5000L
            val name = resolveDisplayName(uri, "video.mp4")
            val asset = MediaAsset(
                role = MediaRole.EXTRA_VIDEO,
                expectedName = name,
                safUri = uri.toString(),
                durationMs = safeDur,
                width = w,
                height = h
            )
            updateProject { doc ->
                val startAt = if (asPip) _playheadMs.value else (doc.mainVideoClips.maxOfOrNull { it.timelineStartMs + it.durationMs } ?: 0L)
                val newClip = VideoClip(
                    shotId = if (asPip) "pip_${doc.pipVideoClips.size + 1}" else "clip_${doc.mainVideoClips.size + 1}",
                    shotType = "moving",
                    assetId = asset.id,
                    sourceInMs = 0L,
                    sourceOutMs = safeDur,
                    timelineStartMs = startAt,
                    durationMs = safeDur,
                    scale = if (asPip) 0.45f else 1.0f,
                    isPip = asPip,
                    pipZOrder = if (asPip) doc.pipVideoClips.size + 1 else 0
                )
                doc.copy(assets = doc.assets + asset, videoClips = doc.videoClips + newClip)
            }
            _statusMessage.value = if (asPip) "Added PiP clip: $name" else "Added video: $name"
        }
    }

    fun replaceSelectedVideoClip(uri: Uri) {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        SampleSheetImporter.takePersistableReadPermission(getApplication(), uri)
        viewModelScope.launch {
            val (dur, w, h) = withContext(Dispatchers.IO) {
                FFmpegEngine.probeDurationMs(getApplication(), uri.toString())
            }
            val safeDur = if (dur > 200L) dur else 5000L
            val name = resolveDisplayName(uri, "replacement.mp4")
            val asset = MediaAsset(
                role = MediaRole.EXTRA_VIDEO,
                expectedName = name,
                safUri = uri.toString(),
                durationMs = safeDur,
                width = w,
                height = h
            )
            updateProject { doc ->
                doc.copy(
                    assets = doc.assets + asset,
                    videoClips = doc.videoClips.map { c ->
                        if (c.id == sel.clipId) c.copy(assetId = asset.id, sourceInMs = 0L, sourceOutMs = minOf(safeDur, c.durationMs)) else c
                    }
                )
            }
            _statusMessage.value = "Replaced clip with $name"
        }
    }

    fun addOverlayImageFromPicker(uri: Uri) {
        SampleSheetImporter.takePersistableReadPermission(getApplication(), uri)
        val name = resolveDisplayName(uri, "overlay.png")
        val asset = MediaAsset(role = MediaRole.OVERLAY_CARD, expectedName = name, safUri = uri.toString())
        updateProject { doc ->
            val ov = OverlayClip(
                kind = "image",
                label = name.substringBeforeLast('.'),
                assetId = asset.id,
                expectedFileName = name,
                startMs = _playheadMs.value,
                durationMs = 3000L
            )
            doc.copy(assets = doc.assets + asset, overlayClips = (doc.overlayClips + ov).sortedBy { it.startMs })
        }
        _statusMessage.value = "Added overlay: $name"
    }

    fun addAudioFromPicker(uri: Uri, trackType: String = "bgm") {
        SampleSheetImporter.takePersistableReadPermission(getApplication(), uri)
        viewModelScope.launch {
            val (dur, _, _) = withContext(Dispatchers.IO) {
                FFmpegEngine.probeDurationMs(getApplication(), uri.toString())
            }
            val safeDur = if (dur > 200L) dur else 10_000L
            val role = when (trackType) {
                "vo" -> MediaRole.VO_AUDIO
                "sfx" -> MediaRole.SFX_AUDIO
                else -> MediaRole.BGM_AUDIO
            }
            val name = resolveDisplayName(uri, "$trackType.mp3")
            val asset = MediaAsset(role = role, expectedName = name, safUri = uri.toString(), durationMs = safeDur)
            updateProject { doc ->
                val clip = AudioClip(
                    trackType = trackType,
                    label = name,
                    assetId = asset.id,
                    startMs = _playheadMs.value,
                    durationMs = safeDur,
                    volume = if (trackType == "bgm") 0.14f else 1.0f,
                    autoDuck = trackType == "bgm"
                )
                doc.copy(assets = doc.assets + asset, audioClips = doc.audioClips + clip)
            }
            _statusMessage.value = "Added ${trackType.uppercase()}: $name"
        }
    }

    fun addLutFromPicker(uri: Uri) {
        SampleSheetImporter.takePersistableReadPermission(getApplication(), uri)
        val name = resolveDisplayName(uri, "look.cube")
        val asset = MediaAsset(role = MediaRole.LUT_CUBE, expectedName = name, safUri = uri.toString())
        val sel = _selected.value as? SelectedTrackItem.Video
        updateProject { doc ->
            if (sel != null) {
                doc.copy(
                    assets = doc.assets + asset,
                    videoClips = doc.videoClips.map { if (it.id == sel.clipId) it.copy(lutAssetId = asset.id) else it }
                )
            } else {
                doc.copy(
                    assets = doc.assets + asset,
                    config = doc.config.copy(lutAssetId = asset.id)
                )
            }
        }
        _statusMessage.value = "Applied LUT: $name"
    }

    fun addEffectLayer(effect: VideoEffectPreset = VideoEffectPreset.VIGNETTE, filter: ColorFilterPreset = ColorFilterPreset.NONE) {
        val label = when {
            effect != VideoEffectPreset.NONE -> effect.label
            filter != ColorFilterPreset.NONE -> filter.label
            else -> "Adjustment"
        }
        val layer = EffectLayerClip(
            label = label,
            startMs = _playheadMs.value,
            durationMs = 4000L,
            effect = effect,
            filter = filter
        )
        updateProject { doc ->
            doc.copy(effectLayerClips = (doc.effectLayerClips + layer).sortedBy { it.startMs })
        }
        _selected.value = SelectedTrackItem.EffectLayer(layer.id)
        _statusMessage.value = "Added Effect Layer: $label"
    }

    fun updateEffectLayer(clipId: String, transform: (EffectLayerClip) -> EffectLayerClip) {
        updateProject { doc ->
            doc.copy(effectLayerClips = doc.effectLayerClips.map { if (it.id == clipId) transform(it) else it })
        }
    }

    fun deleteEffectLayer(clipId: String) {
        updateProject { doc ->
            doc.copy(effectLayerClips = doc.effectLayerClips.filterNot { it.id == clipId })
        }
        if ((_selected.value as? SelectedTrackItem.EffectLayer)?.clipId == clipId) _selected.value = null
    }

    fun addTextClip(text: String) {
        val tc = TextClip(
            text = text.ifBlank { "নতুন সাবটাইটেল" },
            startMs = _playheadMs.value,
            durationMs = 2800L
        )
        updateProject { doc ->
            doc.copy(textClips = (doc.textClips + tc).sortedBy { it.startMs })
        }
        _selected.value = SelectedTrackItem.Text(tc.id)
    }

    fun updateTextClip(clipId: String, transform: (TextClip) -> TextClip) {
        updateProject { doc ->
            doc.copy(textClips = doc.textClips.map { if (it.id == clipId) transform(it) else it })
        }
    }

    fun updateOverlayClip(clipId: String, transform: (OverlayClip) -> OverlayClip) {
        updateProject { doc ->
            doc.copy(overlayClips = doc.overlayClips.map { if (it.id == clipId) transform(it) else it })
        }
    }

    fun updateAudioClip(clipId: String, transform: (AudioClip) -> AudioClip) {
        updateProject { doc ->
            doc.copy(audioClips = doc.audioClips.map { if (it.id == clipId) transform(it) else it })
        }
    }

    fun updateVideoClip(clipId: String, recordUndo: Boolean = true, transform: (VideoClip) -> VideoClip) {
        updateProject(recordUndo = recordUndo) { doc ->
            doc.copy(videoClips = doc.videoClips.map { if (it.id == clipId) transform(it) else it })
        }
    }

    fun updateProjectConfig(transform: (ProjectConfig) -> ProjectConfig) {
        updateProject { doc -> doc.copy(config = transform(doc.config)) }
    }

    // --- SRT & ASS Import / Export ---

    fun importSrtCaptions(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) { SampleSheetImporter.readTextFromUri(getApplication(), uri) }
                val parsed = parseSrtOrAss(raw)
                if (parsed.isEmpty()) {
                    _statusMessage.value = "No caption cues found in file."
                    return@launch
                }
                updateProject { doc ->
                    doc.copy(textClips = (doc.textClips + parsed).sortedBy { it.startMs })
                }
                _statusMessage.value = "Imported ${parsed.size} subtitle cue(s)!"
            }.onFailure { err ->
                _statusMessage.value = "Subtitle Import Error: ${err.message}"
            }
        }
    }

    private fun parseSrtOrAss(raw: String): List<TextClip> {
        val cleaned = SampleSheetImporter.stripBom(raw).replace("\r\n", "\n")
        if (cleaned.contains("[Events]") && cleaned.contains("Dialogue:")) {
            val assRegex = Regex("""Dialogue:\s*\d+,(\d+):(\d{2}):(\d{2})\.(\d{2}),(\d+):(\d{2}):(\d{2})\.(\d{2}),([^,]*),[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,(.*)""")
            fun assToMs(h: String, m: String, s: String, cs: String): Long =
                h.toLong() * 3_600_000L + m.toLong() * 60_000L + s.toLong() * 1_000L + cs.toLong() * 10L
            return cleaned.lines().mapNotNull { line ->
                val m = assRegex.find(line) ?: return@mapNotNull null
                val start = assToMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
                val end = assToMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
                val style = m.groupValues[9]
                val body = m.groupValues[10].replace(Regex("\\{[^}]*\\}"), "").replace("\\N", "\n").trim()
                if (body.isBlank()) null else TextClip(
                    text = body,
                    startMs = start,
                    durationMs = (end - start).coerceAtLeast(300L),
                    fontFamily = if (style.contains("Noto", true)) "Noto Sans Bengali" else "Hind Siliguri"
                )
            }
        }
        val tsRegex = Regex("""(\d{2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{2}):(\d{2}):(\d{2})[,.](\d{3})""")
        fun toMs(h: String, m: String, s: String, ms: String): Long =
            h.toLong() * 3_600_000L + m.toLong() * 60_000L + s.toLong() * 1_000L + ms.toLong()
        val blocks = cleaned.trim().split(Regex("\n\\s*\n"))
        return blocks.mapNotNull { block ->
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val timeIdx = lines.indexOfFirst { tsRegex.containsMatchIn(it) }
            if (timeIdx < 0) return@mapNotNull null
            val m = tsRegex.find(lines[timeIdx]) ?: return@mapNotNull null
            val start = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
            val end = toMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
            val text = lines.drop(timeIdx + 1).joinToString("\n").trim()
            if (text.isBlank()) null else TextClip(
                text = text,
                startMs = start,
                durationMs = (end - start).coerceAtLeast(300L)
            )
        }
    }

    fun exportSrtCaptions(uri: Uri) {
        val doc = _project.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val sb = StringBuilder()
                fun fmtSrt(ms: Long): String {
                    val safe = ms.coerceAtLeast(0L)
                    val h = safe / 3_600_000L
                    val m = (safe % 3_600_000L) / 60_000L
                    val s = (safe % 60_000L) / 1_000L
                    val mil = safe % 1_000L
                    return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, mil)
                }
                doc.textClips.sortedBy { it.startMs }.forEachIndexed { idx, tc ->
                    sb.appendLine(idx + 1)
                    sb.appendLine("${fmtSrt(tc.startMs)} --> ${fmtSrt(tc.startMs + tc.durationMs)}")
                    sb.appendLine(tc.text)
                    sb.appendLine()
                }
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(sb.toString().toByteArray(Charsets.UTF_8))
                }
                _statusMessage.value = "Exported ${doc.textClips.size} SRT cues!"
            }.onFailure { err ->
                _statusMessage.value = "SRT Export Error: ${err.message}"
            }
        }
    }

    fun exportAssCaptionsToDownloads() {
        val doc = _project.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val tmpDir = File(getApplication<Application>().cacheDir, "ass_export").apply { mkdirs() }
            val assFile = FFmpegEngine.buildAssFile(doc, doc.config.width, doc.config.height, tmpDir)
            if (assFile == null) {
                _statusMessage.value = "No caption clips to export."
                return@launch
            }
            val safe = doc.config.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "Project" }
            val saved = ProjectDraftSerializer.saveTextToDownloads(
                getApplication(),
                "${safe}_captions.ass",
                "text/plain",
                assFile.readText(Charsets.UTF_8)
            )
            runCatching { tmpDir.deleteRecursively() }
            _statusMessage.value = if (saved != null) "ASS saved: $saved" else "Failed exporting ASS"
        }
    }

    // --- Markers & Aspect ---

    fun addMarkerAtPlayhead(label: String = "Beat") {
        val ph = _playheadMs.value
        val existing = _project.value?.markers?.firstOrNull { abs(it.timeMs - ph) < 350L }
        if (existing != null) {
            removeMarker(existing.id)
            return
        }
        updateProject { doc ->
            doc.copy(markers = (doc.markers + TimelineMarker(timeMs = ph, label = label)).sortedBy { it.timeMs })
        }
        _statusMessage.value = "Marker added"
    }

    fun removeMarker(markerId: String) {
        updateProject { doc -> doc.copy(markers = doc.markers.filterNot { it.id == markerId }) }
    }

    fun jumpToNextMarker() {
        val ph = _playheadMs.value
        val next = _project.value?.markers?.firstOrNull { it.timeMs > ph + 100L } ?: return
        setPlayhead(next.timeMs)
    }

    fun jumpToPrevMarker() {
        val ph = _playheadMs.value
        val prev = _project.value?.markers?.lastOrNull { it.timeMs < ph - 100L } ?: return
        setPlayhead(prev.timeMs)
    }

    fun cycleAspectRatio() {
        updateProject { doc ->
            val next = when (doc.config.aspectRatio) {
                "16:9" -> Triple("9:16", 1080, 1920)
                "9:16" -> Triple("1:1", 1080, 1080)
                "1:1" -> Triple("4:5", 1080, 1350)
                else -> Triple("16:9", 1920, 1080)
            }
            doc.copy(config = doc.config.copy(aspectRatio = next.first, width = next.second, height = next.third))
        }
    }

    // --- Core Clip Actions (Split, Delete, Ripple, Freeze, Move, Duplicate) ---

    fun splitAtPlayhead() {
        val doc = _project.value ?: return
        val ph = _playheadMs.value
        when (val sel = _selected.value) {
            is SelectedTrackItem.Audio -> {
                val clip = doc.audioClips.find { it.id == sel.clipId } ?: return
                val offset = ph - clip.startMs
                if (offset < 150L || offset > clip.durationMs - 150L) {
                    _statusMessage.value = "Move playhead inside audio clip to split."
                    return
                }
                val right = clip.copy(
                    id = UUID.randomUUID().toString(),
                    startMs = ph,
                    durationMs = clip.durationMs - offset,
                    sourceInMs = clip.sourceInMs + (offset * clip.speed).toLong()
                )
                updateProject { d ->
                    d.copy(audioClips = d.audioClips.flatMap { if (it.id == clip.id) listOf(clip.copy(durationMs = offset), right) else listOf(it) })
                }
                _selected.value = SelectedTrackItem.Audio(right.id)
                _statusMessage.value = "Audio split"
            }
            else -> {
                val target = (sel as? SelectedTrackItem.Video)?.let { s -> doc.videoClips.find { it.id == s.clipId } }
                    ?: doc.mainVideoClips.firstOrNull { ph in (it.timelineStartMs + 120L)..(it.timelineStartMs + it.durationMs - 120L) }
                if (target == null) {
                    _statusMessage.value = "Move playhead inside a video clip to split."
                    return
                }
                val offset = ph - target.timelineStartMs
                if (offset < 120L || offset > target.durationMs - 120L) {
                    _statusMessage.value = "Playhead too close to clip edge."
                    return
                }
                val srcSplit = target.sourceInMs + (offset * target.speed).toLong()
                val left = target.copy(durationMs = offset, sourceOutMs = srcSplit)
                val right = target.copy(
                    id = UUID.randomUUID().toString(),
                    shotId = "${target.shotId}_b",
                    sourceInMs = srcSplit,
                    timelineStartMs = ph,
                    durationMs = target.durationMs - offset
                )
                updateProject { d ->
                    d.copy(videoClips = d.videoClips.flatMap { if (it.id == target.id) listOf(left, right) else listOf(it) })
                }
                _selected.value = SelectedTrackItem.Video(right.id)
                _statusMessage.value = "Split ${target.shotId}"
            }
        }
    }

    fun deleteSelected(ripple: Boolean = true) {
        val sel = _selected.value ?: return
        when (sel) {
            is SelectedTrackItem.Video -> {
                updateProject { doc ->
                    val target = doc.videoClips.find { it.id == sel.clipId } ?: return@updateProject doc
                    val remaining = doc.videoClips.filterNot { it.id == sel.clipId }
                    val adjusted = if (ripple && !target.isPip) {
                        val gap = target.durationMs
                        val cutEnd = target.timelineStartMs
                        remaining.map { c ->
                            if (!c.isPip && c.timelineStartMs > cutEnd) c.copy(timelineStartMs = (c.timelineStartMs - gap).coerceAtLeast(0L)) else c
                        }
                    } else remaining
                    doc.copy(videoClips = adjusted)
                }
            }
            is SelectedTrackItem.Overlay -> updateProject { d -> d.copy(overlayClips = d.overlayClips.filterNot { it.id == sel.clipId }) }
            is SelectedTrackItem.Text -> updateProject { d -> d.copy(textClips = d.textClips.filterNot { it.id == sel.clipId }) }
            is SelectedTrackItem.Audio -> updateProject { d -> d.copy(audioClips = d.audioClips.filterNot { it.id == sel.clipId }) }
            is SelectedTrackItem.EffectLayer -> updateProject { d -> d.copy(effectLayerClips = d.effectLayerClips.filterNot { it.id == sel.clipId }) }
        }
        _selected.value = null
        _statusMessage.value = "Deleted"
    }

    fun duplicateSelectedVideo() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        updateProject { doc ->
            val target = doc.videoClips.find { it.id == sel.clipId } ?: return@updateProject doc
            val copy = target.copy(
                id = UUID.randomUUID().toString(),
                shotId = "${target.shotId}_dup",
                timelineStartMs = target.timelineStartMs + target.durationMs
            )
            val shifted = doc.videoClips.map { c ->
                if (!target.isPip && !c.isPip && c.timelineStartMs >= target.timelineStartMs + target.durationMs) {
                    c.copy(timelineStartMs = c.timelineStartMs + target.durationMs)
                } else c
            }
            doc.copy(videoClips = (shifted + copy).sortedBy { it.timelineStartMs })
        }
        _statusMessage.value = "Duplicated clip"
    }

    fun freezeFrameAtPlayhead() {
        val doc = _project.value ?: return
        val ph = _playheadMs.value
        val target = doc.mainVideoClips.firstOrNull { ph in it.timelineStartMs until (it.timelineStartMs + it.durationMs) } ?: return
        val offset = (ph - target.timelineStartMs).coerceAtLeast(0L)
        val freezeSrc = target.sourceInMs + (offset * target.speed).toLong()
        val freezeClip = target.copy(
            id = UUID.randomUUID().toString(),
            shotId = "${target.shotId}_freeze",
            shotType = "still",
            sourceInMs = freezeSrc,
            sourceOutMs = freezeSrc + 2000L,
            timelineStartMs = target.timelineStartMs + target.durationMs,
            durationMs = 2000L,
            isFrozen = true
        )
        updateProject { d ->
            val shifted = d.videoClips.map { c ->
                if (!c.isPip && c.timelineStartMs >= freezeClip.timelineStartMs) {
                    c.copy(timelineStartMs = c.timelineStartMs + freezeClip.durationMs)
                } else c
            }
            d.copy(videoClips = (shifted + freezeClip).sortedBy { it.timelineStartMs })
        }
        _selected.value = SelectedTrackItem.Video(freezeClip.id)
        _statusMessage.value = "Inserted 2s freeze frame"
    }

    fun moveSelectedVideo(direction: Int) {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        updateProject { doc ->
            val main = doc.mainVideoClips.sortedBy { it.timelineStartMs }.toMutableList()
            val idx = main.indexOfFirst { it.id == sel.clipId }
            if (idx < 0) return@updateProject doc
            val swapIdx = (idx + direction).coerceIn(0, main.lastIndex)
            if (swapIdx == idx) return@updateProject doc
            val tmp = main[idx]
            main[idx] = main[swapIdx]
            main[swapIdx] = tmp
            var cursor = 0L
            val packed = main.map { c ->
                val out = c.copy(timelineStartMs = cursor)
                cursor += c.durationMs
                out
            }
            doc.copy(videoClips = packed + doc.pipVideoClips)
        }
    }

    // --- Copy / Paste Attributes & Batch Edit ---

    fun copyAttributesFromSelected() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val clip = _project.value?.videoClips?.find { it.id == sel.clipId } ?: return
        _copiedAttributes.value = ClipboardAttributes(
            filter = clip.filter,
            brightness = clip.brightness,
            contrast = clip.contrast,
            saturation = clip.saturation,
            temperature = clip.temperature,
            tint = clip.tint,
            highlights = clip.highlights,
            shadows = clip.shadows,
            sharpen = clip.sharpen,
            clarity = clip.clarity,
            vignette = clip.vignette,
            grain = clip.grain,
            hue = clip.hue,
            fade = clip.fade,
            exposure = clip.exposure,
            brilliance = clip.brilliance,
            whites = clip.whites,
            blacks = clip.blacks,
            hslHue = clip.hslHue,
            hslSat = clip.hslSat,
            hslLum = clip.hslLum,
            lutAssetId = clip.lutAssetId,
            crop = clip.crop,
            mirror = clip.mirror,
            mask = clip.mask,
            maskInvert = clip.maskInvert,
            maskFeather = clip.maskFeather,
            blendMode = clip.blendMode,
            effect = clip.effect
        )
        _statusMessage.value = "Copied attributes"
    }

    fun pasteAttributesToSelected() {
        val attrs = _copiedAttributes.value ?: run {
            _statusMessage.value = "Nothing copied yet"
            return
        }
        val targets = if (_multiSelectMode.value && _selectedVideoIds.value.isNotEmpty()) {
            _selectedVideoIds.value
        } else {
            val sel = _selected.value as? SelectedTrackItem.Video ?: return
            setOf(sel.clipId)
        }
        updateProject { doc ->
            doc.copy(videoClips = doc.videoClips.map { c ->
                if (c.id in targets) c.copy(
                    filter = attrs.filter,
                    brightness = attrs.brightness,
                    contrast = attrs.contrast,
                    saturation = attrs.saturation,
                    temperature = attrs.temperature,
                    tint = attrs.tint,
                    highlights = attrs.highlights,
                    shadows = attrs.shadows,
                    sharpen = attrs.sharpen,
                    clarity = attrs.clarity,
                    vignette = attrs.vignette,
                    grain = attrs.grain,
                    hue = attrs.hue,
                    fade = attrs.fade,
                    exposure = attrs.exposure,
                    brilliance = attrs.brilliance,
                    whites = attrs.whites,
                    blacks = attrs.blacks,
                    hslHue = attrs.hslHue,
                    hslSat = attrs.hslSat,
                    hslLum = attrs.hslLum,
                    lutAssetId = attrs.lutAssetId,
                    crop = attrs.crop,
                    mirror = attrs.mirror,
                    mask = attrs.mask,
                    maskInvert = attrs.maskInvert,
                    maskFeather = attrs.maskFeather,
                    blendMode = attrs.blendMode,
                    effect = attrs.effect
                ) else c
            })
        }
        _statusMessage.value = "Pasted to ${targets.size} clip(s)"
    }

    fun batchApplyFilter(preset: ColorFilterPreset) {
        val ids = _selectedVideoIds.value
        if (ids.isEmpty()) return
        updateProject { doc ->
            doc.copy(videoClips = doc.videoClips.map { if (it.id in ids) it.copy(filter = preset) else it })
        }
        _statusMessage.value = "Applied ${preset.label} to ${ids.size} clips"
    }

    // --- Keyframes & Custom Bézier Curve ---

    fun addOrUpdateKeyframeAtPlayhead() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val doc = _project.value ?: return
        val clip = doc.videoClips.find { it.id == sel.clipId } ?: return
        val offset = (_playheadMs.value - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
        val kf = KeyframePoint(
            timeOffsetMs = offset,
            scale = clip.scale,
            posX = clip.posX,
            posY = clip.posY,
            rotation = clip.rotation,
            opacity = clip.opacity,
            cropTop = clip.crop.top,
            cropBottom = clip.crop.bottom,
            cropLeft = clip.crop.left,
            cropRight = clip.crop.right,
            brightness = clip.brightness,
            contrast = clip.contrast,
            saturation = clip.saturation,
            temperature = clip.temperature,
            tint = clip.tint,
            easing = clip.easing,
            customBezier = clip.customBezier
        )
        updateVideoClip(clip.id) { c ->
            val filtered = c.keyframes.filterNot { abs(it.timeOffsetMs - offset) < 120L }
            c.copy(keyframes = (filtered + kf).sortedBy { it.timeOffsetMs })
        }
        _statusMessage.value = "Keyframe ◆ @ ${String.format(Locale.US, "%.2fs", offset / 1000f)}"
    }

    fun removeKeyframeAtPlayhead() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val doc = _project.value ?: return
        val clip = doc.videoClips.find { it.id == sel.clipId } ?: return
        val offset = (_playheadMs.value - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
        updateVideoClip(clip.id) { c ->
            c.copy(keyframes = c.keyframes.filterNot { abs(it.timeOffsetMs - offset) < 160L })
        }
        _statusMessage.value = "Keyframe removed"
    }

    fun jumpToPrevKeyframe() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val clip = _project.value?.videoClips?.find { it.id == sel.clipId } ?: return
        val offset = _playheadMs.value - clip.timelineStartMs
        val prev = clip.keyframes.sortedBy { it.timeOffsetMs }.lastOrNull { it.timeOffsetMs < offset - 60L } ?: return
        setPlayhead(clip.timelineStartMs + prev.timeOffsetMs)
    }

    fun jumpToNextKeyframe() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val clip = _project.value?.videoClips?.find { it.id == sel.clipId } ?: return
        val offset = _playheadMs.value - clip.timelineStartMs
        val next = clip.keyframes.sortedBy { it.timeOffsetMs }.firstOrNull { it.timeOffsetMs > offset + 60L } ?: return
        setPlayhead(clip.timelineStartMs + next.timeOffsetMs)
    }

    fun applyEasingCurveToSelected(preset: EasingPreset, customBezier: CubicBezierSpec? = null) {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        updateVideoClip(sel.clipId) { c ->
            c.copy(
                easing = preset,
                customBezier = customBezier ?: c.customBezier,
                keyframes = c.keyframes.map { it.copy(easing = preset, customBezier = customBezier ?: it.customBezier) }
            )
        }
        _statusMessage.value = "Curve: ${preset.label}"
    }

    fun interpolateTransform(clip: VideoClip, playheadMs: Long): InterpolatedTransform {
        if (clip.keyframes.size < 2) {
            return InterpolatedTransform(
                scale = clip.scale,
                posX = clip.posX,
                posY = clip.posY,
                rotation = clip.rotation,
                opacity = clip.opacity,
                crop = clip.crop
            )
        }
        val t = (playheadMs - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
        val sorted = clip.keyframes.sortedBy { it.timeOffsetMs }
        if (t <= sorted.first().timeOffsetMs) {
            val k = sorted.first()
            return InterpolatedTransform(k.scale, k.posX, k.posY, k.rotation, k.opacity, CropSpec(k.cropTop, k.cropBottom, k.cropLeft, k.cropRight))
        }
        if (t >= sorted.last().timeOffsetMs) {
            val k = sorted.last()
            return InterpolatedTransform(k.scale, k.posX, k.posY, k.rotation, k.opacity, CropSpec(k.cropTop, k.cropBottom, k.cropLeft, k.cropRight))
        }
        val idx = sorted.indexOfLast { it.timeOffsetMs <= t }.coerceIn(0, sorted.lastIndex - 1)
        val a = sorted[idx]
        val b = sorted[idx + 1]
        val span = (b.timeOffsetMs - a.timeOffsetMs).coerceAtLeast(1L).toFloat()
        val rawFrac = ((t - a.timeOffsetMs).toFloat() / span).coerceIn(0f, 1f)
        val f = a.easing.evaluate(rawFrac, a.customBezier)
        fun lerp(x: Float, y: Float) = x + (y - x) * f
        return InterpolatedTransform(
            scale = lerp(a.scale, b.scale),
            posX = lerp(a.posX, b.posX),
            posY = lerp(a.posY, b.posY),
            rotation = lerp(a.rotation, b.rotation),
            opacity = lerp(a.opacity, b.opacity),
            crop = CropSpec(
                top = lerp(a.cropTop, b.cropTop),
                bottom = lerp(a.cropBottom, b.cropBottom),
                left = lerp(a.cropLeft, b.cropLeft),
                right = lerp(a.cropRight, b.cropRight)
            )
        )
    }

    // --- Proxy, Frame Capture, Export Service ---

    fun generateProxyForPrimaryVideo() {
        val doc = _project.value ?: return
        val asset = doc.assets.firstOrNull { (it.role == MediaRole.RAW_VIDEO || it.role == MediaRole.EXTRA_VIDEO) && it.isLinked }
            ?: run {
                _statusMessage.value = "Link a video file first"
                return
            }
        val src = asset.rawExportUri ?: return
        _proxyBusy.value = true
        viewModelScope.launch {
            val out = ProxyGenerator.generateProxy360p(getApplication(), asset.id, src) { status ->
                _statusMessage.value = status
            }
            _proxyBusy.value = false
            if (out != null) {
                updateProject(recordUndo = false) { d ->
                    d.copy(assets = d.assets.map { if (it.id == asset.id) it.copy(proxyPath = out.absolutePath) else it })
                }
                _statusMessage.value = "Proxy ready (${out.length() / (1024 * 1024)} MB)"
            } else {
                _statusMessage.value = "Proxy generation failed"
            }
        }
    }

    fun cancelProxy() {
        ProxyGenerator.cancelActive()
        _proxyBusy.value = false
        _statusMessage.value = "Proxy cancelled"
    }

    fun captureCurrentFrame() {
        val doc = _project.value ?: return
        viewModelScope.launch {
            val saved = FFmpegEngine.captureFrameToGallery(getApplication(), doc, _playheadMs.value)
            _statusMessage.value = if (saved != null) "Saved frame: $saved" else "Frame capture failed"
        }
    }

    fun startExport(settings: ExportSettings) {
        val doc = _project.value ?: return
        ExportForegroundService.startExport(getApplication(), doc, settings)
    }

    fun cancelExport() {
        ExportForegroundService.cancelExport(getApplication())
    }

    fun resetExportState() {
        ExportForegroundService.resetState()
    }

    fun runPreflight(bitrateMbps: Int = 10): PreflightReport {
        val doc = _project.value ?: return PreflightReport()
        return FFmpegEngine.runPreflight(doc, getApplication(), bitrateMbps)
    }

    fun clearAllCaches() {
        viewModelScope.launch(Dispatchers.IO) {
            val seg = FFmpegEngine.clearSegmentCache(getApplication())
            val prx = ProxyGenerator.clearProxies(getApplication())
            WaveformCache.clearCache(getApplication())
            ThumbnailCache.releaseAll()
            val mb = (seg + prx) / (1024L * 1024L)
            _statusMessage.value = "Cleared ~${mb} MB cache"
        }
    }

    override fun onCleared() {
        super.onCleared()
        WaveformCache.cancelActive()
        ProxyGenerator.cancelActive()
    }
}
