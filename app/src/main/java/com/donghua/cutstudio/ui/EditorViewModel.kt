package com.donghua.cutstudio.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.donghua.cutstudio.data.io.ProjectDraftSerializer
import com.donghua.cutstudio.data.io.SampleSheetImporter
import com.donghua.cutstudio.data.model.*
import com.donghua.cutstudio.engine.DevicePerf
import com.donghua.cutstudio.engine.DeviceTier
import com.donghua.cutstudio.engine.FFmpegEngine
import com.donghua.cutstudio.engine.ProxyGenerator
import com.donghua.cutstudio.engine.ThumbnailCache
import com.donghua.cutstudio.engine.WaveformCache
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

sealed class AppScreen {
    data object Home : AppScreen()
    data object Relink : AppScreen()
    data object Editor : AppScreen()
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val _screen = MutableStateFlow<AppScreen>(AppScreen.Home)
    val screen: StateFlow<AppScreen> = _screen.asStateFlow()

    private val _project = MutableStateFlow<ProjectDocument?>(null)
    val project: StateFlow<ProjectDocument?> = _project.asStateFlow()

    private val _savedProjects = MutableStateFlow<List<ProjectDocument>>(emptyList())
    val savedProjects: StateFlow<List<ProjectDocument>> = _savedProjects.asStateFlow()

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

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _lastSavedLabel = MutableStateFlow("Saved")
    val lastSavedLabel: StateFlow<String> = _lastSavedLabel.asStateFlow()

    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _exportState.asStateFlow()

    private val _trackVideoLocked = MutableStateFlow(false)
    val trackVideoLocked: StateFlow<Boolean> = _trackVideoLocked.asStateFlow()

    private val _trackAudioMuted = MutableStateFlow(false)
    val trackAudioMuted: StateFlow<Boolean> = _trackAudioMuted.asStateFlow()

    private val _trackTextHidden = MutableStateFlow(false)
    val trackTextHidden: StateFlow<Boolean> = _trackTextHidden.asStateFlow()

    private val _showGuides = MutableStateFlow(false)
    val showGuides: StateFlow<Boolean> = _showGuides
    private val _snapCenterX = MutableStateFlow(false)
    val snapCenterX: StateFlow<Boolean> = _snapCenterX.asStateFlow()
    private val _snapCenterY = MutableStateFlow(false)
    val snapCenterY: StateFlow<Boolean> = _snapCenterY.asStateFlow()
    fun clearCenterSnapGuides() { _snapCenterX.value = false; _snapCenterY.value = false }

    private val _snapEnabled = MutableStateFlow(true)
    val snapEnabled: StateFlow<Boolean> = _snapEnabled.asStateFlow()

    private val _beforeAfterActive = MutableStateFlow(false)
    val beforeAfterActive: StateFlow<Boolean> = _beforeAfterActive.asStateFlow()

    private val _proxyBusy = MutableStateFlow(false)
    val proxyBusy: StateFlow<Boolean> = _proxyBusy.asStateFlow()

    private val _defaultCropTop = MutableStateFlow(9f)
    val defaultCropTop: StateFlow<Float> = _defaultCropTop.asStateFlow()

    private val _defaultCropBottom = MutableStateFlow(19f)
    val defaultCropBottom: StateFlow<Float> = _defaultCropBottom.asStateFlow()

    private val _copiedAttributes = MutableStateFlow<ClipboardAttributes?>(null)
    val copiedAttributes: StateFlow<ClipboardAttributes?> = _copiedAttributes.asStateFlow()

    private val _undoHistoryCount = MutableStateFlow(0)
    val undoHistoryCount: StateFlow<Int> = _undoHistoryCount.asStateFlow()

    private val undoStack = ArrayDeque<ProjectDocument>()
    private val redoStack = ArrayDeque<ProjectDocument>()

    init { refreshSavedProjects() }

    fun clearMessage() { _statusMessage.value = null }
    fun setScreen(s: AppScreen) { _screen.value = s }
    fun setPlayhead(ms: Long) {
        val maxMs = _project.value?.totalDurationMs ?: 1000L
        _playheadMs.value = ms.coerceIn(0L, maxMs)
    }
    fun nudgePlayhead(deltaMs: Long) { setPlayhead(_playheadMs.value + deltaMs) }
    fun togglePlaying() { _isPlaying.value = !_isPlaying.value }
    fun setPlaying(playing: Boolean) { _isPlaying.value = playing }
    fun setTimelineZoom(z: Float) { _timelineZoom.value = z.coerceIn(0.2f, 8.0f) }
    fun selectItem(item: SelectedTrackItem?) { _selected.value = item; clearCenterSnapGuides() }
    fun toggleVideoLock() { _trackVideoLocked.value = !_trackVideoLocked.value }
    fun toggleAudioMuteAll() { _trackAudioMuted.value = !_trackAudioMuted.value }
    fun toggleTextHidden() { _trackTextHidden.value = !_trackTextHidden.value }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    private fun pushUndo() {
        _project.value?.let {
            if (undoStack.size >= 40) undoStack.removeFirst()
            undoStack.addLast(it)
            redoStack.clear()
            _undoHistoryCount.value = undoStack.size
        }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        _project.value?.let { redoStack.addLast(it) }
        _project.value = undoStack.removeLast()
        _undoHistoryCount.value = undoStack.size
        saveNow()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        _project.value?.let { undoStack.addLast(it) }
        _project.value = redoStack.removeLast()
        _undoHistoryCount.value = undoStack.size
        saveNow()
    }

    fun saveNow() {
        val doc = _project.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                SampleSheetImporter.saveProjectLocally(getApplication(), doc)
                _savedProjects.value = SampleSheetImporter.listSavedProjects(getApplication())
                _lastSavedLabel.value = "Auto-saved"
            }
        }
    }

    private fun updateProject(recordUndo: Boolean = true, transform: (ProjectDocument) -> ProjectDocument) {
        val cur = _project.value ?: return
        if (recordUndo) pushUndo()
        val updated = transform(cur).copy(updatedAtMs = System.currentTimeMillis())
        val withLanes = updated.copy(audioClips = SampleSheetImporter.assignAudioLanes(updated.audioClips))
        _project.value = withLanes
        _lastSavedLabel.value = "Saving..."
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                SampleSheetImporter.saveProjectLocally(getApplication(), withLanes)
                _savedProjects.value = SampleSheetImporter.listSavedProjects(getApplication())
                _lastSavedLabel.value = "Auto-saved"
            }
        }
    }

    fun refreshSavedProjects() {
        viewModelScope.launch(Dispatchers.IO) {
            _savedProjects.value = SampleSheetImporter.listSavedProjects(getApplication())
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            SampleSheetImporter.deleteSavedProject(getApplication(), projectId)
            _savedProjects.value = SampleSheetImporter.listSavedProjects(getApplication())
        }
    }

    fun createNewProject(name: String = "New Donghua Project", aspectRatio: String = "16:9") {
        val (w, h) = when (aspectRatio) {
            "9:16" -> 1080 to 1920
            "1:1" -> 1080 to 1080
            else -> 1920 to 1080
        }
        val doc = ProjectDocument(
            config = ProjectConfig(name = name, width = w, height = h, fps = 25, aspectRatio = aspectRatio)
        )
        undoStack.clear()
        redoStack.clear()
        _project.value = doc
        _playheadMs.value = 0L
        _selected.value = null
        _screen.value = AppScreen.Editor
        saveNow()
    }

    fun openSavedProject(doc: ProjectDocument) {
        undoStack.clear()
        redoStack.clear()
        _project.value = doc
        _playheadMs.value = 0L
        _selected.value = null
        _screen.value = AppScreen.Editor
    }

    fun importDraftJson(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    SampleSheetImporter.readTextFromUri(getApplication(), uri)
                }
                val parsed = SampleSheetImporter.parseSampleSheet(text)
                undoStack.clear()
                redoStack.clear()
                _project.value = parsed
                _playheadMs.value = 0L
                _selected.value = null
                _screen.value = AppScreen.Relink
                _statusMessage.value = "Loaded ${parsed.videoClips.size} shots, ${parsed.overlayClips.size} cards, ${parsed.audioClips.size} audio clips."
                saveNow()
            }.onFailure { err ->
                _statusMessage.value = "JSON Import Error: ${err.message}"
            }
        }
    }

    private fun takePersistableReadPermission(uri: Uri) {
        runCatching {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    fun linkAsset(assetId: String, uri: Uri) {
        takePersistableReadPermission(uri)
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
        takePersistableReadPermission(treeUri)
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
                        if (hit != null) { matched++; a.copy(safUri = hit.uri.toString()) } else a
                    } else a
                })
            }
            _statusMessage.value = "Auto-linked $matched overlay card PNG(s) from folder!"
        }
    }

    /**
     * One-tap Overlay Cards ZIP auto-importer.
     * Extracts PNG/WebP/JPG entries safely into app-private storage (zip-slip protected),
     * strips any nested subfolder path, and matches filenames case-insensitively to timeline cards.
     */
    fun bulkLinkCardsZip(zipUri: Uri) {
        val currentProject = _project.value ?: return
        _statusMessage.value = "Extracting cards ZIP..."
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val outDir = File(getApplication<Application>().cacheDir, "overlay_cards/${currentProject.id}")
                if (outDir.exists()) outDir.deleteRecursively()
                outDir.mkdirs()
                val canonicalRoot = outDir.canonicalPath + File.separator

                val extractedByName = mutableMapOf<String, File>()
                val buffer = ByteArray(16 * 1024)

                getApplication<Application>().contentResolver.openInputStream(zipUri)?.use { raw ->
                    ZipInputStream(raw.buffered()).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                val baseName = entry.name.replace('\\', '/').substringAfterLast('/')
                                val lower = baseName.lowercase()
                                if (baseName.isNotBlank() &&
                                    !lower.startsWith("__macosx") &&
                                    (lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg") || lower.endsWith(".jpeg"))
                                ) {
                                    val dest = File(outDir, baseName)
                                    if (dest.canonicalPath.startsWith(canonicalRoot)) {
                                        FileOutputStream(dest).use { fos ->
                                            var len = zis.read(buffer)
                                            while (len > 0) {
                                                fos.write(buffer, 0, len)
                                                len = zis.read(buffer)
                                            }
                                        }
                                        extractedByName[lower] = dest
                                    }
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                } ?: throw IllegalStateException("Could not open ZIP file.")

                var matched = 0
                updateProject(recordUndo = false) { doc ->
                    doc.copy(assets = doc.assets.map { a ->
                        if (a.role == MediaRole.OVERLAY_CARD) {
                            val hit = extractedByName[a.expectedName.lowercase()]
                            if (hit != null) {
                                matched++
                                a.copy(cachedPath = hit.absolutePath, safUri = Uri.fromFile(hit).toString())
                            } else a
                        } else a
                    })
                }
                val totalCards = currentProject.assets.count { it.role == MediaRole.OVERLAY_CARD }
                _statusMessage.value = "ZIP imported! Auto-linked $matched/$totalCards overlay cards."
            }.onFailure { err ->
                _statusMessage.value = "ZIP Import Error: ${err.message}"
            }
        }
    }

    /**
     * Imports Unicode / Bengali .srt captions directly onto the TEXT track.
     */
    fun importSrtCaptions(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val raw = SampleSheetImporter.readTextFromUri(getApplication(), uri)
                val tsRegex = Regex("""(\d{2}):(\d{2}):(\d{2}),(\d{3})\s*-->\s*(\d{2}):(\d{2}):(\d{2}),(\d{3})""")
                fun toMs(h: String, m: String, s: String, ms: String): Long =
                    h.toLong() * 3600000L + m.toLong() * 60000L + s.toLong() * 1000L + ms.toLong()

                val parsed = mutableListOf<TextClip>()
                val blocks = raw.replace("\r\n", "\n").trim().split(Regex("\n\\s*\n"))
                for (b in blocks) {
                    val lines = b.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    val timeIdx = lines.indexOfFirst { tsRegex.containsMatchIn(it) }
                    if (timeIdx >= 0 && timeIdx + 1 < lines.size) {
                        val m = tsRegex.find(lines[timeIdx]) ?: continue
                        val start = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
                        val end = toMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
                        val text = lines.drop(timeIdx + 1).joinToString(" ").trim()
                        if (text.isNotEmpty() && end > start) {
                            parsed += TextClip(
                                text = text,
                                startMs = start,
                                durationMs = (end - start).coerceAtLeast(300L),
                                fontSizeSp = 18f
                            )
                        }
                    }
                }
                if (parsed.isEmpty()) throw IllegalStateException("No valid SRT cues found.")
                updateProject { doc -> doc.copy(textClips = (doc.textClips + parsed).sortedBy { it.startMs }) }
                _statusMessage.value = "Imported ${parsed.size} SRT caption cues!"
            }.onFailure { err ->
                _statusMessage.value = "SRT Import Error: ${err.message}"
            }
        }
    }

    private fun resolveDisplayName(uri: Uri, fallback: String): String {
        return runCatching {
            DocumentFile.fromSingleUri(getApplication(), uri)?.name?.takeIf { it.isNotBlank() } ?: fallback
        }.getOrDefault(fallback)
    }

    fun addVideoFromPicker(uri: Uri) {
        takePersistableReadPermission(uri)
        viewModelScope.launch {
            val (dur, w, h) = withContext(Dispatchers.IO) {
                FFmpegEngine.probeDurationMs(getApplication(), uri.toString())
            }
            val safeDur = if (dur > 200L) dur else 5000L
            val name = resolveDisplayName(uri, "video.mp4")
            val asset = MediaAsset(role = MediaRole.EXTRA_VIDEO, expectedName = name, safUri = uri.toString(), durationMs = safeDur, width = w, height = h)
            updateProject { doc ->
                val appendAt = doc.videoClips.maxOfOrNull { it.timelineStartMs + it.durationMs } ?: 0L
                val newClip = VideoClip(
                    shotId = "clip_${doc.videoClips.size + 1}",
                    shotType = "moving",
                    assetId = asset.id,
                    sourceInMs = 0L,
                    sourceOutMs = safeDur,
                    timelineStartMs = appendAt,
                    durationMs = safeDur
                )
                doc.copy(assets = doc.assets + asset, videoClips = doc.videoClips + newClip)
            }
            _statusMessage.value = "Added video: $name"
        }
    }

    fun addOverlayImageFromPicker(uri: Uri) {
        takePersistableReadPermission(uri)
        val name = resolveDisplayName(uri, "overlay.png")
        val asset = MediaAsset(role = MediaRole.OVERLAY_CARD, expectedName = name, safUri = uri.toString())
        updateProject { doc ->
            val ov = OverlayClip(
                kind = "image",
                label = name,
                assetId = asset.id,
                expectedFileName = name,
                startMs = _playheadMs.value,
                durationMs = 3000L
            )
            doc.copy(assets = doc.assets + asset, overlayClips = doc.overlayClips + ov)
        }
        _statusMessage.value = "Added overlay: $name"
    }

    fun addAudioFromPicker(uri: Uri, trackType: String = "bgm") {
        takePersistableReadPermission(uri)
        viewModelScope.launch {
            val (dur, _, _) = withContext(Dispatchers.IO) {
                FFmpegEngine.probeDurationMs(getApplication(), uri.toString())
            }
            val safeDur = if (dur > 200L) dur else 10000L
            val role = when (trackType) {
                "vo" -> MediaRole.VO_AUDIO
                "sfx" -> MediaRole.SFX_AUDIO
                else -> MediaRole.BGM_AUDIO
            }
            val name = resolveDisplayName(uri, "${trackType}.mp3")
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

    fun addTextClip(text: String) {
        updateProject { doc ->
            val tc = TextClip(text = text.ifBlank { "New Caption" }, startMs = _playheadMs.value, durationMs = 2500L)
            doc.copy(textClips = doc.textClips + tc)
        }
    }

    fun addMarkerAtPlayhead(label: String = "Beat") {
        val ph = _playheadMs.value
        val existing = _project.value?.markers?.firstOrNull { kotlin.math.abs(it.timeMs - ph) < 350L }
        if (existing != null) {
            removeMarker(existing.id)
            return
        }
        updateProject { doc ->
            val m = TimelineMarker(timeMs = ph, label = label)
            doc.copy(markers = (doc.markers + m).sortedBy { it.timeMs })
        }
        _statusMessage.value = "Marker +${String.format(java.util.Locale.US, "%.1f", ph / 1000.0)}s"
    }

    fun removeMarker(markerId: String) {
        updateProject { doc -> doc.copy(markers = doc.markers.filterNot { it.id == markerId }) }
        _statusMessage.value = "Marker removed"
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
                else -> Triple("16:9", 1920, 1080)
            }
            doc.copy(config = doc.config.copy(aspectRatio = next.first, width = next.second, height = next.third))
        }
    }

    // ---- ONE-TAP DONGHUA TEMPLATE PRESET ----
    fun applyDonghuaTemplatePreset() {
        updateProject { doc ->
            val updatedVideos = doc.videoClips.map { c ->
                c.copy(
                    mirror = true,
                    crop = CropSpec(top = 9f, bottom = 19f, left = 0f, right = 0f),
                    filter = ColorFilterPreset.ANIME_VIVID,
                    animation = if (c.shotType == "still") AnimationPreset.ZOOM_IN else c.animation
                )
            }
            val updatedAudios = doc.audioClips.map { a ->
                if (a.trackType == "bgm") a.copy(volume = 0.12f, autoDuck = true, fadeInMs = 800L, fadeOutMs = 1500L) else a
            }
            doc.copy(videoClips = updatedVideos, audioClips = updatedAudios)
        }
        _statusMessage.value = "Applied Donghua Template (Mirror, 9%/19% Crop, Vivid, BGM 12% Duck)!"
    }

    fun copyGradeToAll(sourceClipId: String) {
        updateProject { doc ->
            val src = doc.videoClips.find { it.id == sourceClipId } ?: return@updateProject doc
            doc.copy(videoClips = doc.videoClips.map { c ->
                c.copy(
                    filter = src.filter,
                    brightness = src.brightness,
                    contrast = src.contrast,
                    saturation = src.saturation,
                    exposure = src.exposure,
                    temperature = src.temperature,
                    tint = src.tint,
                    mirror = src.mirror,
                    crop = src.crop
                )
            })
        }
        _statusMessage.value = "Copied color grade & crop to all shots!"
    }

    // ---- VIDEO PRECISION CUTTING ----
    private fun repackTimeline(clips: List<VideoClip>): List<VideoClip> {
        var cursor = 0L
        return clips.map { c ->
            val updated = c.copy(timelineStartMs = cursor)
            cursor += c.durationMs
            updated
        }
    }

    fun updateVideoClip(clipId: String, updater: (VideoClip) -> VideoClip) {
        if (_trackVideoLocked.value) {
            _statusMessage.value = "Video track is locked."
            return
        }
        updateProject { doc ->
            doc.copy(videoClips = doc.videoClips.map { if (it.id == clipId) updater(it) else it })
        }
    }

    fun splitSelectedVideoAtPlayhead() {
        if (_trackVideoLocked.value) { _statusMessage.value = "Video track is locked."; return }
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val ph = _playheadMs.value
        updateProject { doc ->
            val idx = doc.videoClips.indexOfFirst { it.id == sel.clipId }
            if (idx < 0) return@updateProject doc
            val c = doc.videoClips[idx]
            val offset = ph - c.timelineStartMs
            if (offset < 200L || offset > c.durationMs - 200L) {
                _statusMessage.value = "Scroll playhead line inside the clip to split."
                return@updateProject doc
            }
            val srcSplit = c.sourceInMs + (offset * c.speed).toLong()
            val left = c.copy(durationMs = offset, sourceOutMs = srcSplit)
            val right = c.copy(
                id = UUID.randomUUID().toString(),
                shotId = "${c.shotId}_b",
                sourceInMs = srcSplit,
                timelineStartMs = ph,
                durationMs = c.durationMs - offset
            )
            val list = doc.videoClips.toMutableList()
            list.removeAt(idx)
            list.add(idx, right)
            list.add(idx, left)
            doc.copy(videoClips = list)
        }
        _statusMessage.value = "Split clip at playhead!"
    }

    fun freezeFrameAtPlayhead() {
        if (_trackVideoLocked.value) { _statusMessage.value = "Video track is locked."; return }
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val ph = _playheadMs.value
        updateProject { doc ->
            val idx = doc.videoClips.indexOfFirst { it.id == sel.clipId }
            if (idx < 0) return@updateProject doc
            val c = doc.videoClips[idx]
            val offset = (ph - c.timelineStartMs).coerceIn(0L, c.durationMs)
            val srcFrame = c.sourceInMs + (offset * c.speed).toLong()
            val frozen = c.copy(
                id = UUID.randomUUID().toString(),
                shotId = "${c.shotId}_frz",
                shotType = "still",
                sourceInMs = srcFrame,
                sourceOutMs = srcFrame + 80L,
                durationMs = 3000L,
                speed = 1.0f,
                isFrozen = true,
                animation = AnimationPreset.ZOOM_IN
            )
            val list = doc.videoClips.toMutableList()
            list.add(idx + 1, frozen)
            doc.copy(videoClips = repackTimeline(list))
        }
        _statusMessage.value = "Inserted 3.0s Freeze Frame!"
    }

    fun deleteLeftAtPlayhead() {
        if (_trackVideoLocked.value) { _statusMessage.value = "Video track is locked."; return }
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val ph = _playheadMs.value
        updateProject { doc ->
            val idx = doc.videoClips.indexOfFirst { it.id == sel.clipId }
            if (idx < 0) return@updateProject doc
            val c = doc.videoClips[idx]
            val offset = ph - c.timelineStartMs
            if (offset < 150L || offset >= c.durationMs - 150L) {
                _statusMessage.value = "Move playhead inside the clip first."
                return@updateProject doc
            }
            val newSrcIn = c.sourceInMs + (offset * c.speed).toLong()
            val trimmed = c.copy(sourceInMs = newSrcIn, durationMs = c.durationMs - offset)
            val list = doc.videoClips.toMutableList()
            list[idx] = trimmed
            _playheadMs.value = trimmed.timelineStartMs
            doc.copy(videoClips = repackTimeline(list))
        }
        _statusMessage.value = "Deleted left side (ripple cut)!"
    }

    fun deleteRightAtPlayhead() {
        if (_trackVideoLocked.value) { _statusMessage.value = "Video track is locked."; return }
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val ph = _playheadMs.value
        updateProject { doc ->
            val idx = doc.videoClips.indexOfFirst { it.id == sel.clipId }
            if (idx < 0) return@updateProject doc
            val c = doc.videoClips[idx]
            val offset = ph - c.timelineStartMs
            if (offset < 150L || offset >= c.durationMs - 150L) {
                _statusMessage.value = "Move playhead inside the clip first."
                return@updateProject doc
            }
            val newSrcOut = c.sourceInMs + (offset * c.speed).toLong()
            val trimmed = c.copy(sourceOutMs = newSrcOut, durationMs = offset)
            val list = doc.videoClips.toMutableList()
            list[idx] = trimmed
            doc.copy(videoClips = repackTimeline(list))
        }
        _statusMessage.value = "Deleted right side!"
    }

    fun trimSelectedVideoEdge(clipId: String, deltaStartMs: Long, deltaEndMs: Long) {
        if (_trackVideoLocked.value) return
        updateProject(recordUndo = false) { doc ->
            val list = doc.videoClips.map { c ->
                if (c.id != clipId) return@map c
                val newDur = (c.durationMs - deltaStartMs + deltaEndMs).coerceAtLeast(300L)
                val newSrcIn = (c.sourceInMs + (deltaStartMs * c.speed).toLong()).coerceAtLeast(0L)
                val newSrcOut = maxOf(newSrcIn + 200L, c.sourceOutMs + (deltaEndMs * c.speed).toLong())
                c.copy(sourceInMs = newSrcIn, sourceOutMs = newSrcOut, durationMs = newDur)
            }
            doc.copy(videoClips = repackTimeline(list))
        }
    }

    fun moveSelectedVideo(direction: Int) {
        if (_trackVideoLocked.value) { _statusMessage.value = "Video track is locked."; return }
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        updateProject { doc ->
            val list = doc.videoClips.toMutableList()
            val idx = list.indexOfFirst { it.id == sel.clipId }
            val target = idx + direction
            if (idx < 0 || target !in list.indices) return@updateProject doc
            val tmp = list[idx]
            list[idx] = list[target]
            list[target] = tmp
            doc.copy(videoClips = repackTimeline(list))
        }
    }

    fun addKeyframeAtPlayhead(clipId: String, scale: Float = 1.15f) {
        val ph = _playheadMs.value
        updateVideoClip(clipId) { c ->
            val offset = (ph - c.timelineStartMs).coerceIn(0L, c.durationMs)
            val newList = (c.keyframes.filterNot { kotlin.math.abs(it.timeOffsetMs - offset) < 120L } +
                KeyframePoint(timeOffsetMs = offset, scale = scale, opacity = c.opacity)).sortedBy { it.timeOffsetMs }
            c.copy(keyframes = newList)
        }
        _statusMessage.value = "Keyframe added (scale ${scale}x)"
    }

    fun clearKeyframes(clipId: String) {
        updateVideoClip(clipId) { it.copy(keyframes = emptyList()) }
        _statusMessage.value = "Keyframes cleared."
    }

    fun duplicateSelectedVideo() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        updateProject { doc ->
            val c = doc.videoClips.find { it.id == sel.clipId } ?: return@updateProject doc
            val copy = c.copy(id = UUID.randomUUID().toString(), shotId = "${c.shotId}_copy")
            val list = doc.videoClips.toMutableList()
            val idx = list.indexOfFirst { it.id == sel.clipId }
            list.add(idx + 1, copy)
            doc.copy(videoClips = repackTimeline(list))
        }
    }

    fun splitSelectedAudioAtPlayhead() {
        val sel = _selected.value as? SelectedTrackItem.Audio ?: return
        val ph = _playheadMs.value
        updateProject { doc ->
            val idx = doc.audioClips.indexOfFirst { it.id == sel.clipId }
            if (idx < 0) return@updateProject doc
            val a = doc.audioClips[idx]
            val offset = ph - a.startMs
            if (offset < 200L || offset > a.durationMs - 200L) {
                _statusMessage.value = "Move playhead inside audio clip to split."
                return@updateProject doc
            }
            val left = a.copy(durationMs = offset)
            val right = a.copy(
                id = UUID.randomUUID().toString(),
                startMs = ph,
                durationMs = a.durationMs - offset,
                sourceInMs = a.sourceInMs + offset
            )
            val list = doc.audioClips.toMutableList()
            list.removeAt(idx)
            list.add(idx, right)
            list.add(idx, left)
            doc.copy(audioClips = list)
        }
    }

    fun deleteSelectedItem() {
        val sel = _selected.value ?: return
        updateProject { doc ->
            when (sel) {
                is SelectedTrackItem.Video -> doc.copy(videoClips = repackTimeline(doc.videoClips.filterNot { it.id == sel.clipId }))
                is SelectedTrackItem.Overlay -> doc.copy(overlayClips = doc.overlayClips.filterNot { it.id == sel.clipId })
                is SelectedTrackItem.Text -> doc.copy(textClips = doc.textClips.filterNot { it.id == sel.clipId })
                is SelectedTrackItem.Audio -> doc.copy(audioClips = doc.audioClips.filterNot { it.id == sel.clipId })
            }
        }
        _selected.value = null
    }

    fun updateOverlayClip(clipId: String, updater: (OverlayClip) -> OverlayClip) {
        updateProject { doc -> doc.copy(overlayClips = doc.overlayClips.map { if (it.id == clipId) updater(it) else it }) }
    }

    fun duplicateSelectedOverlay() {
        val sel = _selected.value as? SelectedTrackItem.Overlay ?: return
        updateProject { doc ->
            val ov = doc.overlayClips.find { it.id == sel.clipId } ?: return@updateProject doc
            doc.copy(overlayClips = doc.overlayClips + ov.copy(id = UUID.randomUUID().toString(), startMs = ov.startMs + ov.durationMs))
        }
    }

    fun updateTextClip(clipId: String, updater: (TextClip) -> TextClip) {
        updateProject { doc -> doc.copy(textClips = doc.textClips.map { if (it.id == clipId) updater(it) else it }) }
    }

    fun updateAudioClip(clipId: String, updater: (AudioClip) -> AudioClip) {
        updateProject { doc -> doc.copy(audioClips = doc.audioClips.map { if (it.id == clipId) updater(it) else it }) }
    }

    fun duplicateSelectedAudio() {
        val sel = _selected.value as? SelectedTrackItem.Audio ?: return
        updateProject { doc ->
            val a = doc.audioClips.find { it.id == sel.clipId } ?: return@updateProject doc
            doc.copy(audioClips = doc.audioClips + a.copy(id = UUID.randomUUID().toString(), startMs = a.startMs + a.durationMs))
        }
    }

    fun startExport(settings: ExportSettings) {
        val doc = _project.value ?: return
        _exportState.value = ExportState.Running("Preparing render...", 0.02f, "Starting FFmpegKit 8.1...")
        viewModelScope.launch {
            _exportState.value = FFmpegEngine.renderProject(getApplication(), doc, settings) { phase, prog, detail ->
                _exportState.value = ExportState.Running(phase, prog, detail)
            }
        }
    }


    fun toggleFullscreenPreview() { _fullscreenPreview.value = !_fullscreenPreview.value }
    fun setFullscreenPreview(full: Boolean) { _fullscreenPreview.value = full }

    fun toggleMultiSelectMode() {
        val next = !_multiSelectMode.value
        _multiSelectMode.value = next
        if (!next) {
            _selectedVideoIds.value = emptySet()
        } else {
            val selId = (_selected.value as? SelectedTrackItem.Video)?.clipId
            _selectedVideoIds.value = if (selId != null) setOf(selId) else emptySet()
        }
    }

    fun toggleVideoSelection(clipId: String) {
        val cur = _selectedVideoIds.value.toMutableSet()
        if (!cur.add(clipId)) cur.remove(clipId)
        _selectedVideoIds.value = cur
        if (cur.isNotEmpty()) _selected.value = SelectedTrackItem.Video(clipId)
    }

    fun selectAllVideos() {
        val allIds = _project.value?.videoClips?.map { it.id }?.toSet() ?: emptySet()
        if (allIds.isEmpty()) return
        _multiSelectMode.value = true
        _selectedVideoIds.value = allIds
        _selected.value = SelectedTrackItem.Video(allIds.first())
        _statusMessage.value = "Selected ALL ${allIds.size} video clips!"
    }

    fun clearMultiSelection() {
        _multiSelectMode.value = false
        _selectedVideoIds.value = emptySet()
    }

    /**
     * Batch-applies any edit tool (Filter, Anim, Effect, Adjust, Crop, Mirror, Mask, Blend, Speed)
     * to ALL multi-selected video clips — or to the single active clip if not in multi-select mode.
     */
    fun applyToSelectedVideos(recordUndo: Boolean = true, updater: (VideoClip) -> VideoClip) {
        if (_trackVideoLocked.value) {
            _statusMessage.value = "Video track is locked."
            return
        }
        val batchIds = if (_multiSelectMode.value && _selectedVideoIds.value.isNotEmpty()) {
            _selectedVideoIds.value
        } else {
            val single = (_selected.value as? SelectedTrackItem.Video)?.clipId ?: return
            setOf(single)
        }
        updateProject(recordUndo = recordUndo) { doc ->
            doc.copy(videoClips = doc.videoClips.map { c ->
                if (c.id in batchIds) updater(c) else c
            })
        }
    }

    fun deleteSelectedVideosBatch() {
        if (_trackVideoLocked.value) { _statusMessage.value = "Video track is locked."; return }
        if (_multiSelectMode.value && _selectedVideoIds.value.isNotEmpty()) {
            val toDelete = _selectedVideoIds.value
            updateProject { doc ->
                doc.copy(videoClips = repackTimeline(doc.videoClips.filterNot { it.id in toDelete }))
            }
            _selectedVideoIds.value = emptySet()
            _multiSelectMode.value = false
            _selected.value = null
            _statusMessage.value = "Deleted ${toDelete.size} selected clips!"
        } else {
            deleteSelectedItem()
        }
    }

    /**
     * Drag-to-reorder: moves clip left (-1) or right (+1) cleanly in timeline sequence.
     */
    fun reorderVideoClip(clipId: String, direction: Int) {
        if (_trackVideoLocked.value) { _statusMessage.value = "Video track is locked."; return }
        updateProject(recordUndo = true) { doc ->
            val list = doc.videoClips.toMutableList()
            val idx = list.indexOfFirst { it.id == clipId }
            val target = (idx + direction).coerceIn(0, list.lastIndex)
            if (idx < 0 || target == idx) return@updateProject doc
            val item = list.removeAt(idx)
            list.add(target, item)
            doc.copy(videoClips = repackTimeline(list))
        }
    }

    fun updateVideoTransformLive(clipId: String, dxNorm: Float, dyNorm: Float, scaleFactor: Float) {
        if (_trackVideoLocked.value) return
        updateProject(recordUndo = false) { doc ->
            doc.copy(videoClips = doc.videoClips.map { c ->
                if (c.id == clipId) {
                    val rawX = (c.posX + dxNorm).coerceIn(-0.8f, 0.8f)
                    val rawY = (c.posY + dyNorm).coerceIn(-0.8f, 0.8f)
                    val hitX = _snapEnabled.value && kotlin.math.abs(rawX) < 0.025f
                    val hitY = _snapEnabled.value && kotlin.math.abs(rawY) < 0.025f
                    _snapCenterX.value = hitX
                    _snapCenterY.value = hitY
                    c.copy(
                        posX = if (hitX) 0f else rawX,
                        posY = if (hitY) 0f else rawY,
                        scale = (c.scale * scaleFactor).coerceIn(0.4f, 3.0f)
                    )
                } else c
            })
        }
    }

    fun updateOverlayTransformLive(clipId: String, dxNorm: Float, dyNorm: Float, scaleFactor: Float) {
        updateProject(recordUndo = false) { doc ->
            doc.copy(overlayClips = doc.overlayClips.map { ov ->
                if (ov.id == clipId) {
                    val rawX = (ov.posX + dxNorm).coerceIn(-0.4f, 0.9f)
                    val rawY = (ov.posY + dyNorm).coerceIn(-0.2f, 0.95f)
                    val hitX = _snapEnabled.value && kotlin.math.abs(rawX - 0.5f) < 0.03f
                    val hitY = _snapEnabled.value && kotlin.math.abs(rawY - 0.5f) < 0.03f
                    _snapCenterX.value = hitX
                    _snapCenterY.value = hitY
                    ov.copy(
                        posX = if (hitX) 0.5f else rawX,
                        posY = if (hitY) 0.5f else rawY,
                        scale = (ov.scale * scaleFactor).coerceIn(0.4f, 2.5f)
                    )
                } else ov
            })
        }
    }

    fun updateTextTransformLive(clipId: String, dxNorm: Float, dyNorm: Float, scaleFactor: Float) {
        updateProject(recordUndo = false) { doc ->
            doc.copy(textClips = doc.textClips.map { tc ->
                if (tc.id == clipId) {
                    val rawX = (tc.posX + dxNorm).coerceIn(-0.45f, 0.45f)
                    val rawY = (tc.posY + dyNorm).coerceIn(0.05f, 0.95f)
                    val hitX = _snapEnabled.value && kotlin.math.abs(rawX) < 0.03f
                    val hitY = _snapEnabled.value && kotlin.math.abs(rawY - 0.5f) < 0.03f
                    _snapCenterX.value = hitX
                    _snapCenterY.value = hitY
                    tc.copy(
                        posX = if (hitX) 0f else rawX,
                        posY = if (hitY) 0.5f else rawY,
                        scale = (tc.scale * scaleFactor).coerceIn(0.5f, 2.5f)
                    )
                } else tc
            })
        }
    }


    // ---- UNIVERSAL ALL-TRACK DRAG / SLIDE / REORDER (Video, Overlay, Text, Audio) ----
    fun shiftOverlayTimeMs(clipId: String, deltaMs: Long) {
        updateProject(recordUndo = false) { doc ->
            doc.copy(overlayClips = doc.overlayClips.map { ov ->
                if (ov.id == clipId) ov.copy(startMs = (ov.startMs + deltaMs).coerceAtLeast(0L)) else ov
            }.sortedBy { it.startMs })
        }
    }

    fun shiftTextTimeMs(clipId: String, deltaMs: Long) {
        updateProject(recordUndo = false) { doc ->
            doc.copy(textClips = doc.textClips.map { tc ->
                if (tc.id == clipId) tc.copy(startMs = (tc.startMs + deltaMs).coerceAtLeast(0L)) else tc
            }.sortedBy { it.startMs })
        }
    }

    fun shiftAudioTimeMs(clipId: String, deltaMs: Long) {
        updateProject(recordUndo = false) { doc ->
            doc.copy(audioClips = doc.audioClips.map { au ->
                if (au.id == clipId) au.copy(startMs = (au.startMs + deltaMs).coerceAtLeast(0L)) else au
            })
        }
    }

    fun splitSelectedTextAtPlayhead() {
        val sel = _selected.value as? SelectedTrackItem.Text ?: return
        val ph = _playheadMs.value
        updateProject { doc ->
            val idx = doc.textClips.indexOfFirst { it.id == sel.clipId }
            if (idx < 0) return@updateProject doc
            val tc = doc.textClips[idx]
            val offset = ph - tc.startMs
            if (offset < 200L || offset > tc.durationMs - 200L) {
                _statusMessage.value = "Move playhead inside the text clip to split."
                return@updateProject doc
            }
            val left = tc.copy(durationMs = offset)
            val right = tc.copy(id = UUID.randomUUID().toString(), startMs = ph, durationMs = tc.durationMs - offset)
            val list = doc.textClips.toMutableList()
            list.removeAt(idx); list.add(idx, right); list.add(idx, left)
            doc.copy(textClips = list)
        }
    }

    fun extendTextToProjectEnd(clipId: String) {
        updateProject { doc ->
            val total = doc.totalDurationMs
            doc.copy(textClips = doc.textClips.map { tc ->
                if (tc.id == clipId) tc.copy(durationMs = (total - tc.startMs).coerceAtLeast(500L)) else tc
            })
        }
        _statusMessage.value = "Text extended to end of timeline!"
    }

    fun duplicateSelectedText() {
        val sel = _selected.value as? SelectedTrackItem.Text ?: return
        updateProject { doc ->
            val tc = doc.textClips.find { it.id == sel.clipId } ?: return@updateProject doc
            doc.copy(textClips = (doc.textClips + tc.copy(id = UUID.randomUUID().toString(), startMs = tc.startMs + tc.durationMs)).sortedBy { it.startMs })
        }
    }

    fun extractAudioFromSelectedVideo() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        updateProject { doc ->
            val c = doc.videoClips.find { it.id == sel.clipId } ?: return@updateProject doc
            val srcAsset = doc.assetById(c.assetId) ?: return@updateProject doc
            val extracted = AudioClip(
                trackType = "sfx",
                label = "Extracted: ${srcAsset.expectedName}",
                assetId = srcAsset.id,
                startMs = c.timelineStartMs,
                durationMs = c.durationMs,
                sourceInMs = c.sourceInMs,
                volume = 1.0f
            )
            doc.copy(audioClips = doc.audioClips + extracted)
        }
        _statusMessage.value = "Audio extracted to new lane!"
    }

    // ---- v6.0.0 PRECISION, PROXY, SRT EXPORT, PREFLIGHT, SETTINGS ----
    fun toggleGuides() { _showGuides.value = !_showGuides.value }

    fun setCanvasFitMode(mode: CanvasFitMode) {
        updateProject { doc -> doc.copy(config = doc.config.copy(fitMode = mode)) }
        _statusMessage.value = "Canvas fit: ${mode.label}"
    }

    fun toggleClipOriginalAudio(clipId: String) {
        updateProject { doc ->
            doc.copy(videoClips = doc.videoClips.map { c ->
                if (c.id == clipId) c.copy(muteOriginalAudio = !c.muteOriginalAudio) else c
            })
        }
        _statusMessage.value = "Toggled source video audio"
    }

    fun applySmartSubCropPreset() {
        _defaultCropTop.value = 9f
        _defaultCropBottom.value = 25f
        applyDefaultCropToAll()
        _statusMessage.value = "Applied 9% top / 25% bottom dual-sub crop!"
    }

    // ---- v9.0.0 OPEN STUDIO: DRAFT JSON, AUTO BEAT MARKERS & MULTI-TRACK Z-ORDER ----
    fun exportDraftJson() {
        val proj = _project.value ?: run {
            _statusMessage.value = "No active project to save"
            return
        }
        val saved = ProjectDraftSerializer.saveDraftToDownloads(getApplication(), proj)
        _statusMessage.value = if (saved != null) "Draft saved: $saved" else "Failed saving draft JSON"
    }

    fun generateAutoBeatMarkers(bpm: Int = 128) {
        val safeBpm = bpm.coerceIn(60, 220)
        val stepMs = (60_000L / safeBpm).coerceAtLeast(250L)
        val totalMs = _project.value?.totalDurationMs ?: return
        if (totalMs <= 0L) return
        val newMarkers = mutableListOf<TimelineMarker>()
        var t = 0L
        var idx = 1
        while (t < totalMs && newMarkers.size < 200) {
            newMarkers += TimelineMarker(timeMs = t, label = "B$idx", colorHex = "#22D3EE")
            t += stepMs
            idx++
        }
        updateProject { doc -> doc.copy(markers = newMarkers) }
        _statusMessage.value = "Added ${newMarkers.size} beat markers ($safeBpm BPM)"
    }

    fun moveOverlayZOrder(clipId: String, dir: Int) {
        updateProject { doc ->
            val list = doc.overlayClips.toMutableList()
            val idx = list.indexOfFirst { it.id == clipId }
            if (idx < 0) return@updateProject doc
            val target = (idx + dir).coerceIn(0, list.lastIndex)
            if (idx == target) return@updateProject doc
            val item = list.removeAt(idx)
            list.add(target, item)
            doc.copy(overlayClips = list)
        }
        _statusMessage.value = "Overlay Z-order updated"
    }

    fun moveAudioLane(clipId: String, deltaLane: Int) {
        updateProject { doc ->
            doc.copy(audioClips = doc.audioClips.map { a ->
                if (a.id == clipId) a.copy(lane = (a.lane + deltaLane).coerceIn(0, 5)) else a
            })
        }
        _statusMessage.value = "Audio lane moved"
    }
    fun toggleSnap() { _snapEnabled.value = !_snapEnabled.value }
    fun setBeforeAfterActive(active: Boolean) { _beforeAfterActive.value = active }

    fun setDefaultCrop(top: Float, bottom: Float) {
        _defaultCropTop.value = top.coerceIn(0f, 35f)
        _defaultCropBottom.value = bottom.coerceIn(0f, 35f)
    }

    fun applyDefaultCropToAll() {
        val top = _defaultCropTop.value
        val bot = _defaultCropBottom.value
        updateProject { doc ->
            doc.copy(videoClips = doc.videoClips.map { it.copy(crop = CropSpec(top = top, bottom = bot)) })
        }
        _statusMessage.value = "Applied default crop ${top.toInt()}%/${bot.toInt()}% to all shots!"
    }

    fun setDeviceTierOverride(tier: DeviceTier?) {
        DevicePerf.setManualOverride(getApplication(), tier)
        _statusMessage.value = if (tier == null) "Performance tier: Auto" else "Performance tier: ${tier.label}"
    }

    fun clearAppCache() {
        viewModelScope.launch(Dispatchers.IO) {
            ThumbnailCache.releaseAll()
            WaveformCache.clearCache(getApplication())
            val proxyBytes = ProxyGenerator.clearProxies(getApplication()) + FFmpegEngine.clearSegmentCache(getApplication())
            val mb = proxyBytes / (1024L * 1024L)
            _statusMessage.value = "Cleared cache & proxies (freed ~${mb} MB)."
        }
    }

    fun runPreflightCheck(): PreflightReport {
        val doc = _project.value ?: return PreflightReport(warnings = listOf("No project loaded."))
        return FFmpegEngine.runPreflight(doc, getApplication())
    }

    fun captureCurrentFrameToGallery() {
        val doc = _project.value ?: return
        val ph = _playheadMs.value
        _statusMessage.value = "Capturing frame..."
        viewModelScope.launch {
            val savedPath = FFmpegEngine.captureFrameToGallery(getApplication(), doc, ph)
            _statusMessage.value = if (savedPath != null) "Saved thumbnail frame: $savedPath" else "Could not capture frame (check linked video)."
        }
    }

    fun generateProxyForAsset(assetId: String) {
        val doc = _project.value ?: return
        val asset = doc.assetById(assetId) ?: return
        val src = asset.rawExportUri ?: run {
            _statusMessage.value = "Link the video file before generating a proxy."
            return
        }
        if (_proxyBusy.value) {
            _statusMessage.value = "Proxy generation already running."
            return
        }
        _proxyBusy.value = true
        viewModelScope.launch {
            try {
                val proxyFile = ProxyGenerator.generateProxy360p(getApplication(), assetId, src) { st ->
                    _statusMessage.value = st
                }
                if (proxyFile != null) {
                    updateProject(recordUndo = false) { d ->
                        d.copy(assets = d.assets.map { if (it.id == assetId) it.copy(proxyPath = proxyFile.absolutePath) else it })
                    }
                    _statusMessage.value = "360p proxy ready! Smooth preview enabled (export stays RAW)."
                } else {
                    _statusMessage.value = "Proxy generation failed."
                }
            } finally {
                _proxyBusy.value = false
            }
        }
    }

    fun replaceSelectedVideoClip(uri: Uri) {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        takePersistableReadPermission(uri)
        viewModelScope.launch {
            val (dur, w, h) = withContext(Dispatchers.IO) {
                FFmpegEngine.probeDurationMs(getApplication(), uri.toString())
            }
            val safeDur = if (dur > 200L) dur else 5000L
            val name = resolveDisplayName(uri, "replacement.mp4")
            val asset = MediaAsset(role = MediaRole.EXTRA_VIDEO, expectedName = name, safUri = uri.toString(), durationMs = safeDur, width = w, height = h)
            updateProject { doc ->
                doc.copy(
                    assets = doc.assets + asset,
                    videoClips = doc.videoClips.map { c ->
                        if (c.id == sel.clipId) c.copy(assetId = asset.id, sourceInMs = 0L, sourceOutMs = minOf(safeDur, c.durationMs)) else c
                    }
                )
            }
            _statusMessage.value = "Replaced clip media with $name"
        }
    }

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
            crop = clip.crop,
            mirror = clip.mirror,
            mask = clip.mask,
            blendMode = clip.blendMode,
            effect = clip.effect
        )
        _statusMessage.value = "Copied attributes from ${clip.shotId}!"
    }

    fun pasteAttributesToSelected() {
        val attrs = _copiedAttributes.value ?: run {
            _statusMessage.value = "Copy attributes from a clip first."
            return
        }
        applyToSelectedVideos { c ->
            c.copy(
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
                crop = attrs.crop,
                mirror = attrs.mirror,
                mask = attrs.mask,
                blendMode = attrs.blendMode,
                effect = attrs.effect
            )
        }
        _statusMessage.value = "Pasted attributes to selected clip(s)!"
    }

    fun exportSrtCaptions(uri: Uri) {
        val doc = _project.value ?: return
        if (doc.textClips.isEmpty()) {
            _statusMessage.value = "No text/caption cues to export."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                fun fmtSrt(ms: Long): String {
                    val safe = ms.coerceAtLeast(0L)
                    val h = safe / 3600000L
                    val m = (safe % 3600000L) / 60000L
                    val s = (safe % 60000L) / 1000L
                    val rem = safe % 1000L
                    return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, rem)
                }
                val content = doc.textClips.sortedBy { it.startMs }.mapIndexed { idx, tc ->
                    "${idx + 1}\n${fmtSrt(tc.startMs)} --> ${fmtSrt(tc.startMs + tc.durationMs)}\n${tc.text}\n"
                }.joinToString("\n")
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Could not open output file.")
                _statusMessage.value = "Exported ${doc.textClips.size} captions to SRT!"
            }.onFailure { err ->
                _statusMessage.value = "SRT Export Error: ${err.message}"
            }
        }
    }

    fun undoSteps(steps: Int) {
        repeat(steps.coerceAtLeast(1)) {
            if (undoStack.isNotEmpty()) {
                _project.value?.let { redoStack.addLast(it) }
                _project.value = undoStack.removeLast()
            }
        }
        _undoHistoryCount.value = undoStack.size
        saveNow()
    }

    // ---- v7.0.0 EASING, KEYFRAME JUMP, AUDIO VOLUME KEYFRAMES & BENGALI FONT SWITCH ----
    fun setVideoEasing(clipId: String, easing: EasingPreset) {
        applyToSelectedVideos { it.copy(easing = easing) }
        _statusMessage.value = "Easing: ${easing.label}"
    }

    fun jumpToNextKeyframe() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val clip = _project.value?.videoClips?.find { it.id == sel.clipId } ?: return
        val local = _playheadMs.value - clip.timelineStartMs
        val next = clip.keyframes.firstOrNull { it.timeOffsetMs > local + 60L } ?: return
        setPlayhead(clip.timelineStartMs + next.timeOffsetMs)
    }

    fun jumpToPrevKeyframe() {
        val sel = _selected.value as? SelectedTrackItem.Video ?: return
        val clip = _project.value?.videoClips?.find { it.id == sel.clipId } ?: return
        val local = _playheadMs.value - clip.timelineStartMs
        val prev = clip.keyframes.lastOrNull { it.timeOffsetMs < local - 60L } ?: return
        setPlayhead(clip.timelineStartMs + prev.timeOffsetMs)
    }

    fun addAudioVolumeKeyframeAtPlayhead(clipId: String, vol: Float) {
        val ph = _playheadMs.value
        updateAudioClip(clipId) { a ->
            val offset = (ph - a.startMs).coerceIn(0L, a.durationMs)
            val list = (a.volumeKeyframes.filterNot { kotlin.math.abs(it.timeOffsetMs - offset) < 120L } +
                AudioVolumeKeyframe(timeOffsetMs = offset, volume = vol.coerceIn(0f, 2f))).sortedBy { it.timeOffsetMs }
            a.copy(volumeKeyframes = list)
        }
        _statusMessage.value = "Audio volume keyframe added (${(vol * 100).toInt()}%)"
    }

    fun clearAudioVolumeKeyframes(clipId: String) {
        updateAudioClip(clipId) { it.copy(volumeKeyframes = emptyList()) }
        _statusMessage.value = "Audio volume keyframes cleared."
    }

    fun setTextFontFamily(clipId: String, fontFamily: String) {
        updateTextClip(clipId) { it.copy(fontFamily = fontFamily) }
        _statusMessage.value = "Caption font: $fontFamily"
    }

    fun cancelExport() = FFmpegEngine.cancelActiveRender()
    fun dismissExportState() { _exportState.value = ExportState.Idle }
}
