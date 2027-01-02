package com.donghua.cutstudio.data.io

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.donghua.cutstudio.data.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * v10.0.0 Bi-Directional sample-sheet.json & native .dcs.json Importer / Storage Helper.
 * Fixes:
 * - Strips UTF-8 BOM before parsing JSON
 * - Takes persistable SAF URI read permissions when possible
 * - Passes parsed KeyframePoint lists (kfs) into VideoClip constructor in deserializeProject()
 * - Rebuilds complete, untruncated serializeProject() preserving every v10 field
 * - Atomic .tmp -> rename writes for crash-safe auto-saves
 * - Explicit Zip-Slip-safe overlay extractor supporting PNG/WebP/JPG/JPEG
 * - Corrupt project reporting instead of silent drops
 */
object SampleSheetImporter {

    private const val TAG = "SampleSheetImporter"
    private val SUPPORTED_IMAGE_EXT = setOf(".png", ".webp", ".jpg", ".jpeg")

    data class LoadProjectsResult(
        val projects: List<ProjectDocument>,
        val corruptFiles: List<String> = emptyList()
    )

    fun stripBom(text: String): String =
        text.removePrefix("\uFEFF").trimStart { it == '\uFEFF' }

    fun takePersistableReadPermission(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }.onFailure { err ->
            Log.w(TAG, "Persistable read permission unavailable for $uri: ${err.message}")
        }
    }

    private fun basename(path: String): String {
        val cleaned = path.replace('\\', '/')
        val idx = cleaned.lastIndexOf('/')
        return if (idx >= 0) cleaned.substring(idx + 1) else cleaned
    }

    private fun parseCrop(obj: JSONObject?, fallback: CropSpec): CropSpec {
        if (obj == null) return fallback
        return CropSpec(
            top = obj.optDouble("top", fallback.top.toDouble()).toFloat(),
            bottom = obj.optDouble("bottom", fallback.bottom.toDouble()).toFloat(),
            left = obj.optDouble("left", fallback.left.toDouble()).toFloat(),
            right = obj.optDouble("right", fallback.right.toDouble()).toFloat()
        )
    }

    private fun mapMotionToAnim(motionMode: String, shotType: String): AnimationPreset = when {
        motionMode.contains("zoom_out", true) -> AnimationPreset.ZOOM_OUT
        motionMode.contains("pan_lr", true) -> AnimationPreset.PAN_LR
        motionMode.contains("pan_rl", true) -> AnimationPreset.PAN_RL
        motionMode.contains("corner", true) || (motionMode == "center" && shotType == "still") -> AnimationPreset.ZOOM_IN
        else -> AnimationPreset.NONE
    }

    fun assignAudioLanes(clips: List<AudioClip>): List<AudioClip> {
        val result = mutableListOf<AudioClip>()
        val laneEndsByType = mutableMapOf<String, MutableList<Long>>()
        val sorted = clips.sortedWith(compareBy({ it.trackType }, { it.startMs }))
        for (c in sorted) {
            val lanes = laneEndsByType.getOrPut(c.trackType) { mutableListOf() }
            var assigned = -1
            for (i in lanes.indices) {
                if (lanes[i] <= c.startMs) {
                    assigned = i
                    lanes[i] = c.startMs + c.durationMs
                    break
                }
            }
            if (assigned == -1) {
                assigned = lanes.size
                lanes.add(c.startMs + c.durationMs)
            }
            result += c.copy(lane = assigned)
        }
        return result
    }

    fun parseSampleSheet(rawJsonText: String): ProjectDocument {
        val cleanJson = stripBom(rawJsonText)
        val root = JSONObject(cleanJson)

        // Support importing either a native v2/v10 .dcs.json draft OR desktop sample-sheet.json
        if (root.has("video_clips") || root.optString("schema_version").isNotBlank()) {
            return ProjectDraftSerializer.fromJson(cleanJson)
        }
        if (root.has("videoClips") && root.has("config")) {
            return deserializeProject(cleanJson)
        }

        val title = root.optString("episode_title", "Imported Donghua Draft")
        val outSpec = root.optJSONObject("output_spec")
        val width = outSpec?.optInt("width", 1920) ?: 1920
        val height = outSpec?.optInt("height", 1080) ?: 1080
        val fps = outSpec?.optDouble("fps", 25.0)?.toInt()?.coerceIn(15, 60) ?: 25
        val ratio = outSpec?.optString("aspect_ratio", "16:9") ?: "16:9"
        val defaultCrop = parseCrop(root.optJSONObject("default_crop"), CropSpec())

        val assetsMap = linkedMapOf<String, MediaAsset>()
        fun getOrCreateAsset(keyPath: String, role: MediaRole, explicitName: String? = null): MediaAsset {
            val fileName = explicitName?.takeIf { it.isNotBlank() } ?: basename(keyPath).ifBlank { role.label }
            val normKey = "${role.name}:${fileName.lowercase()}"
            return assetsMap.getOrPut(normKey) {
                MediaAsset(
                    id = UUID.randomUUID().toString(),
                    role = role,
                    expectedName = fileName,
                    expectedPathHint = keyPath
                )
            }
        }

        val sourceVideoHint = root.optString("source_video", "").ifBlank {
            root.optJSONArray("shots")?.optJSONObject(0)?.optString("asset_id", "") ?: "raw_episode.mp4"
        }
        val primaryRawAsset = getOrCreateAsset(
            keyPath = sourceVideoHint.ifBlank { "raw_episode.mp4" },
            role = MediaRole.RAW_VIDEO,
            explicitName = basename(sourceVideoHint).ifBlank { "RAW Episode Video (.mp4)" }
        )

        val videoClips = mutableListOf<VideoClip>()
        val shotsArr = root.optJSONArray("shots") ?: JSONArray()
        for (i in 0 until shotsArr.length()) {
            val s = shotsArr.optJSONObject(i) ?: continue
            val shotId = s.optString("shot_id", "shot_${i + 1}")
            val shotType = s.optString("shot_type", "moving")
            val srcInMs = (s.optDouble("source_in_sec", 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            val srcOutMs = (s.optDouble("source_out_sec", (srcInMs / 1000.0) + 2.0) * 1000.0).toLong()
            val tlStartMs = (s.optDouble("output_start_sec", 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            val tlDurMs = (s.optDouble("output_duration_sec", 2.0) * 1000.0).toLong().coerceAtLeast(100L)
            val speed = s.optDouble("playback_speed", 1.0).toFloat().coerceIn(0.25f, 4.0f)
            val mirror = s.optBoolean("mirror", true)
            val rotation = s.optDouble("rotation", 0.0).toFloat()
            val opacity = s.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f)
            val crop = parseCrop(s.optJSONObject("crop"), defaultCrop)
            val motionMode = s.optString("motion_mode", if (shotType == "still") "center" else "moving_03x")
            val baseScale = (s.optDouble("base_scale_percent", 100.0).toFloat() / 100f).coerceIn(0.2f, 4.0f)
            val zoomEnd = (s.optDouble("zoom_end_percent", if (shotType == "still") 106.0 else 100.0).toFloat() / 100f).coerceIn(0.2f, 4.0f)
            val voNote = s.optString("vo_note", s.optString("narration_label_bn", ""))
            val filterPreset = runCatching {
                ColorFilterPreset.valueOf(s.optString("filter", "NONE"))
            }.getOrDefault(ColorFilterPreset.NONE)
            val effectPreset = runCatching {
                VideoEffectPreset.valueOf(s.optString("effect", "NONE"))
            }.getOrDefault(VideoEffectPreset.NONE)
            val transitionPreset = runCatching {
                TransitionType.valueOf(s.optString("transition", "NONE"))
            }.getOrDefault(TransitionType.NONE)

            val parsedKfs = parseKeyframeArray(s.optJSONArray("keyframes"))
            val autoKfs = if (parsedKfs.isNotEmpty()) {
                parsedKfs
            } else if (shotType == "still" && zoomEnd > baseScale + 0.01f) {
                listOf(
                    KeyframePoint(0L, scale = 1.0f, opacity = 1.0f, easing = EasingPreset.EASE_IN_OUT),
                    KeyframePoint(tlDurMs, scale = (zoomEnd / baseScale).coerceIn(1.02f, 1.35f), opacity = 1.0f, easing = EasingPreset.EASE_IN_OUT)
                )
            } else {
                emptyList()
            }

            videoClips += VideoClip(
                shotId = shotId,
                shotType = shotType,
                assetId = primaryRawAsset.id,
                sourceInMs = srcInMs,
                sourceOutMs = maxOf(srcOutMs, srcInMs + 100L),
                timelineStartMs = tlStartMs,
                durationMs = tlDurMs,
                speed = if (shotType == "still") 1.0f else speed,
                mirror = mirror,
                rotation = rotation,
                opacity = opacity,
                crop = crop,
                scale = baseScale,
                zoomEndScale = zoomEnd,
                motionMode = motionMode,
                filter = filterPreset,
                effect = effectPreset,
                transition = transitionPreset,
                animation = mapMotionToAnim(motionMode, shotType),
                keyframes = autoKfs,
                isPip = s.optBoolean("is_pip", false),
                voNote = voNote
            )
        }

        val overlayClips = mutableListOf<OverlayClip>()
        val lts = root.optJSONArray("lower_thirds") ?: JSONArray()
        for (i in 0 until lts.length()) {
            val lt = lts.optJSONObject(i) ?: continue
            val ltId = lt.optString("id", "lt_${i + 1}")
            val pngName = lt.optString("file", "$ltId.png").ifBlank { "$ltId.png" }
            val asset = getOrCreateAsset("capcut_cards/$pngName", MediaRole.OVERLAY_CARD, basename(pngName))
            overlayClips += OverlayClip(
                id = ltId,
                kind = "lower_third",
                label = lt.optString("title", ltId),
                category = lt.optString("category", "Character"),
                title = lt.optString("title", ""),
                subtitle = lt.optString("subtitle", ""),
                assetId = asset.id,
                expectedFileName = basename(pngName),
                startMs = (lt.optDouble("start_sec", 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                durationMs = (lt.optDouble("duration_sec", 3.2) * 1000.0).toLong().coerceAtLeast(400L),
                posX = lt.optDouble("pos_x", 0.04).toFloat(),
                posY = lt.optDouble("pos_y", 0.66).toFloat(),
                scale = lt.optDouble("scale", 1.0).toFloat(),
                opacity = lt.optDouble("opacity", 1.0).toFloat(),
                animation = AnimationPreset.SLIDE_IN_LEFT
            )
        }

        val mcs = root.optJSONArray("micro_callouts") ?: JSONArray()
        for (i in 0 until mcs.length()) {
            val mc = mcs.optJSONObject(i) ?: continue
            val mcId = mc.optString("id", "mc_${i + 1}")
            val pngName = mc.optString("file", "$mcId.png").ifBlank { "$mcId.png" }
            val asset = getOrCreateAsset("capcut_cards/$pngName", MediaRole.OVERLAY_CARD, basename(pngName))
            overlayClips += OverlayClip(
                id = mcId,
                kind = "micro_callout",
                label = mc.optString("text", mcId),
                title = mc.optString("text", ""),
                assetId = asset.id,
                expectedFileName = basename(pngName),
                startMs = (mc.optDouble("start_sec", 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                durationMs = (mc.optDouble("duration_sec", 2.2) * 1000.0).toLong().coerceAtLeast(400L),
                posX = mc.optDouble("pos_x", 0.58).toFloat(),
                posY = mc.optDouble("pos_y", 0.16).toFloat(),
                scale = mc.optDouble("scale", 1.0).toFloat(),
                opacity = mc.optDouble("opacity", 1.0).toFloat(),
                animation = AnimationPreset.FADE_IN
            )
        }

        val audioClips = mutableListOf<AudioClip>()
        val audioTracksObj = root.optJSONObject("audio_tracks")
        if (audioTracksObj != null) {
            listOf("vo" to MediaRole.VO_AUDIO, "bgm" to MediaRole.BGM_AUDIO, "sfx" to MediaRole.SFX_AUDIO).forEach { (key, role) ->
                val arr = audioTracksObj.optJSONArray(key) ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val seg = arr.optJSONObject(i) ?: continue
                    val filePath = seg.optString("file", "$key.mp3")
                    val asset = getOrCreateAsset(filePath, role)
                    audioClips += AudioClip(
                        id = seg.optString("id", "${key}_${i + 1}"),
                        trackType = key,
                        label = basename(filePath),
                        assetId = asset.id,
                        startMs = (seg.optDouble("output_start_sec", 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                        durationMs = (seg.optDouble("output_duration_sec", 5.0) * 1000.0).toLong().coerceAtLeast(100L),
                        sourceInMs = (seg.optDouble("source_in_sec", 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                        volume = seg.optDouble("volume", if (key == "bgm") 0.12 else 1.0).toFloat().coerceIn(0f, 2f),
                        pan = seg.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f),
                        pitchLock = seg.optBoolean("pitch_lock", true),
                        muted = seg.optBoolean("muted", false),
                        autoDuck = seg.optBoolean("auto_duck", key == "bgm"),
                        fadeInMs = (seg.optDouble("fade_in", 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                        fadeOutMs = (seg.optDouble("fade_out", 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                    )
                }
            }
        } else {
            val voPath = root.optString("vo_audio", "")
            val voDurMs = (root.optDouble("vo_duration_sec", 0.0) * 1000.0).toLong()
            if (voPath.isNotBlank() || voDurMs > 0L) {
                val voAsset = getOrCreateAsset(voPath.ifBlank { "vo_master.wav" }, MediaRole.VO_AUDIO)
                audioClips += AudioClip(
                    trackType = "vo",
                    label = voAsset.expectedName,
                    assetId = voAsset.id,
                    startMs = 0L,
                    durationMs = if (voDurMs > 0L) voDurMs else 60000L,
                    volume = 1.0f
                )
            }
            val bgmPath = root.optString("bgm_audio", "")
            if (bgmPath.isNotBlank()) {
                val bgmAsset = getOrCreateAsset(bgmPath, MediaRole.BGM_AUDIO)
                audioClips += AudioClip(
                    trackType = "bgm",
                    label = bgmAsset.expectedName,
                    assetId = bgmAsset.id,
                    startMs = 0L,
                    durationMs = if (voDurMs > 0L) voDurMs else 60000L,
                    volume = 0.11f,
                    autoDuck = true,
                    fadeInMs = 800L,
                    fadeOutMs = 1500L
                )
            }
        }

        return ProjectDocument(
            config = ProjectConfig(
                name = title,
                width = width,
                height = height,
                fps = fps,
                aspectRatio = ratio,
                defaultCrop = defaultCrop
            ),
            assets = assetsMap.values.toList(),
            videoClips = videoClips.sortedBy { it.timelineStartMs },
            overlayClips = overlayClips.sortedBy { it.startMs },
            audioClips = assignAudioLanes(audioClips),
            importedFromJson = true
        )
    }

    fun exportSampleSheetJson(project: ProjectDocument): String {
        val root = JSONObject()
        root.put("episode_title", project.config.name)
        root.put("output_spec", JSONObject().apply {
            put("width", project.config.width)
            put("height", project.config.height)
            put("fps", project.config.fps)
            put("aspect_ratio", project.config.aspectRatio)
        })
        root.put("default_crop", JSONObject().apply {
            put("top", project.config.defaultCrop.top.toDouble())
            put("bottom", project.config.defaultCrop.bottom.toDouble())
            put("left", project.config.defaultCrop.left.toDouble())
            put("right", project.config.defaultCrop.right.toDouble())
        })

        val primaryRaw = project.assets.firstOrNull { it.role == MediaRole.RAW_VIDEO }
        root.put("source_video", primaryRaw?.expectedPathHint?.ifBlank { primaryRaw.expectedName } ?: "raw_episode.mp4")

        val shots = JSONArray()
        project.videoClips.forEach { c ->
            val asset = project.assetById(c.assetId)
            shots.put(JSONObject().apply {
                put("shot_id", c.shotId)
                put("shot_type", c.shotType)
                put("asset_id", asset?.expectedName ?: c.assetId)
                put("source_in_sec", c.sourceInMs / 1000.0)
                put("source_out_sec", c.sourceOutMs / 1000.0)
                put("output_start_sec", c.timelineStartMs / 1000.0)
                put("output_duration_sec", c.durationMs / 1000.0)
                put("playback_speed", c.speed.toDouble())
                put("mirror", c.mirror)
                put("rotation", c.rotation.toDouble())
                put("opacity", c.opacity.toDouble())
                put("is_pip", c.isPip)
                put("motion_mode", c.motionMode)
                put("base_scale_percent", (c.scale * 100f).toDouble())
                put("zoom_end_percent", (c.zoomEndScale * 100f).toDouble())
                put("filter", c.filter.name)
                put("effect", c.effect.name)
                put("transition", c.transition.name)
                put("vo_note", c.voNote)
                put("crop", JSONObject().apply {
                    put("top", c.crop.top.toDouble())
                    put("bottom", c.crop.bottom.toDouble())
                    put("left", c.crop.left.toDouble())
                    put("right", c.crop.right.toDouble())
                })
                put("keyframes", encodeKeyframeArray(c.keyframes))
            })
        }
        root.put("shots", shots)

        val lts = JSONArray()
        val mcs = JSONArray()
        project.overlayClips.forEach { ov ->
            val target = if (ov.kind == "micro_callout") mcs else lts
            target.put(JSONObject().apply {
                put("id", ov.id)
                put("file", ov.expectedFileName.ifBlank { "${ov.id}.png" })
                put("title", ov.title)
                put("text", ov.title.ifBlank { ov.label })
                put("subtitle", ov.subtitle)
                put("category", ov.category)
                put("start_sec", ov.startMs / 1000.0)
                put("duration_sec", ov.durationMs / 1000.0)
                put("pos_x", ov.posX.toDouble())
                put("pos_y", ov.posY.toDouble())
                put("scale", ov.scale.toDouble())
                put("opacity", ov.opacity.toDouble())
            })
        }
        root.put("lower_thirds", lts)
        root.put("micro_callouts", mcs)

        val audioObj = JSONObject()
        listOf("vo", "bgm", "sfx").forEach { key ->
            val arr = JSONArray()
            project.audioClips.filter { it.trackType == key }.forEach { a ->
                val asset = project.assetById(a.assetId)
                arr.put(JSONObject().apply {
                    put("id", a.id)
                    put("file", asset?.expectedName ?: a.label)
                    put("output_start_sec", a.startMs / 1000.0)
                    put("output_duration_sec", a.durationMs / 1000.0)
                    put("source_in_sec", a.sourceInMs / 1000.0)
                    put("volume", a.volume.toDouble())
                    put("pan", a.pan.toDouble())
                    put("pitch_lock", a.pitchLock)
                    put("muted", a.muted)
                    put("auto_duck", a.autoDuck)
                    put("fade_in", a.fadeInMs / 1000.0)
                    put("fade_out", a.fadeOutMs / 1000.0)
                })
            }
            audioObj.put(key, arr)
        }
        root.put("audio_tracks", audioObj)

        return root.toString(2)
    }

    fun readTextFromUri(context: Context, uri: Uri): String {
        takePersistableReadPermission(context, uri)
        context.contentResolver.openInputStream(uri)?.use { stream ->
            return stripBom(stream.bufferedReader(Charsets.UTF_8).readText())
        }
        throw IllegalStateException("Could not open selected file.")
    }

    /**
     * Zip-Slip-protected extractor for PNG/WebP/JPG/JPEG overlay card archives.
     * Returns map of lowercase filename -> extracted File.
     */
    fun extractOverlayZipSafe(context: Context, zipUri: Uri, projectId: String): Map<String, File> {
        takePersistableReadPermission(context, zipUri)
        val outDir = File(context.cacheDir, "overlay_cards/$projectId")
        if (outDir.exists()) outDir.deleteRecursively()
        outDir.mkdirs()
        val canonicalRoot = outDir.canonicalPath + File.separator

        val extracted = linkedMapOf<String, File>()
        val buffer = ByteArray(16 * 1024)
        context.contentResolver.openInputStream(zipUri)?.use { raw ->
            ZipInputStream(raw.buffered()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val normalizedName = entry.name.replace('\\', '/')
                        val baseName = normalizedName.substringAfterLast('/')
                        val lower = baseName.lowercase()
                        val dotIdx = lower.lastIndexOf('.')
                        val ext = if (dotIdx >= 0) lower.substring(dotIdx) else ""
                        if (baseName.isNotBlank() &&
                            !lower.startsWith("__macosx") &&
                            !baseName.startsWith(".") &&
                            ext in SUPPORTED_IMAGE_EXT
                        ) {
                            val dest = File(outDir, baseName)
                            val destCanonical = dest.canonicalPath
                            if (!destCanonical.startsWith(canonicalRoot)) {
                                throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                            }
                            FileOutputStream(dest).use { out ->
                                while (true) {
                                    val count = zis.read(buffer)
                                    if (count <= 0) break
                                    out.write(buffer, 0, count)
                                }
                            }
                            extracted[lower] = dest
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: throw IllegalStateException("Unable to open ZIP archive stream.")
        return extracted
    }

    fun deleteOverlayCache(context: Context, projectId: String) {
        val dir = File(context.cacheDir, "overlay_cards/$projectId")
        if (dir.exists()) {
            runCatching { dir.deleteRecursively() }
        }
    }

    fun saveProjectLocally(context: Context, doc: ProjectDocument): File {
        val dir = File(context.filesDir, "projects").apply { mkdirs() }
        val target = File(dir, "${doc.id}.dcs.json")
        val tmp = File(dir, "${doc.id}.dcs.json.tmp")
        val payload = serializeProject(doc)
        tmp.writeText(payload, Charsets.UTF_8)
        if (target.exists() && !target.delete()) {
            target.writeText(payload, Charsets.UTF_8)
            tmp.delete()
            return target
        }
        if (!tmp.renameTo(target)) {
            target.writeText(payload, Charsets.UTF_8)
            tmp.delete()
        }
        return target
    }

    fun deleteSavedProject(context: Context, projectId: String) {
        val dir = File(context.filesDir, "projects")
        val f = File(dir, "$projectId.dcs.json")
        val tmp = File(dir, "$projectId.dcs.json.tmp")
        if (f.exists()) f.delete()
        if (tmp.exists()) tmp.delete()
        deleteOverlayCache(context, projectId)
    }

    fun listSavedProjectsWithReport(context: Context): LoadProjectsResult {
        val dir = File(context.filesDir, "projects")
        if (!dir.exists()) return LoadProjectsResult(emptyList(), emptyList())
        val projects = mutableListOf<ProjectDocument>()
        val corrupt = mutableListOf<String>()
        dir.listFiles { f -> f.name.endsWith(".dcs.json") }?.forEach { file ->
            runCatching {
                val text = stripBom(file.readText(Charsets.UTF_8))
                deserializeProject(text)
            }.onSuccess { projects += it }
                .onFailure { err ->
                    Log.e(TAG, "Corrupt project file ${file.name}: ${err.message}", err)
                    corrupt += file.name
                }
        }
        return LoadProjectsResult(
            projects = projects.sortedByDescending { it.updatedAtMs },
            corruptFiles = corrupt
        )
    }

    fun listSavedProjects(context: Context): List<ProjectDocument> =
        listSavedProjectsWithReport(context).projects

    internal fun encodeBezier(b: CubicBezierSpec?): JSONObject? = b?.let {
        JSONObject().apply {
            put("x1", it.x1.toDouble())
            put("y1", it.y1.toDouble())
            put("x2", it.x2.toDouble())
            put("y2", it.y2.toDouble())
        }
    }

    internal fun parseBezier(obj: JSONObject?): CubicBezierSpec? = obj?.let {
        CubicBezierSpec(
            x1 = it.optDouble("x1", 0.42).toFloat().coerceIn(0f, 1f),
            y1 = it.optDouble("y1", 0.0).toFloat().coerceIn(-0.5f, 1.8f),
            x2 = it.optDouble("x2", 0.58).toFloat().coerceIn(0f, 1f),
            y2 = it.optDouble("y2", 1.0).toFloat().coerceIn(-0.5f, 1.8f)
        )
    }

    internal fun encodeKeyframeArray(list: List<KeyframePoint>): JSONArray = JSONArray().apply {
        list.forEach { kf ->
            put(JSONObject().apply {
                put("t", kf.timeOffsetMs)
                put("s", kf.scale.toDouble())
                put("x", kf.posX.toDouble())
                put("y", kf.posY.toDouble())
                put("r", kf.rotation.toDouble())
                put("o", kf.opacity.toDouble())
                put("ct", kf.cropTop.toDouble())
                put("cb", kf.cropBottom.toDouble())
                put("cl", kf.cropLeft.toDouble())
                put("cr", kf.cropRight.toDouble())
                put("br", kf.brightness.toDouble())
                put("co", kf.contrast.toDouble())
                put("sa", kf.saturation.toDouble())
                put("te", kf.temperature.toDouble())
                put("ti", kf.tint.toDouble())
                put("e", kf.easing.name)
                encodeBezier(kf.customBezier)?.let { put("bz", it) }
            })
        }
    }

    internal fun parseKeyframeArray(arr: JSONArray?): List<KeyframePoint> {
        if (arr == null) return emptyList()
        val kfs = mutableListOf<KeyframePoint>()
        for (k in 0 until arr.length()) {
            val jo = arr.optJSONObject(k) ?: continue
            kfs += KeyframePoint(
                timeOffsetMs = jo.optLong("t", 0L).coerceAtLeast(0L),
                scale = jo.optDouble("s", 1.0).toFloat(),
                posX = jo.optDouble("x", 0.0).toFloat(),
                posY = jo.optDouble("y", 0.0).toFloat(),
                rotation = jo.optDouble("r", 0.0).toFloat(),
                opacity = jo.optDouble("o", 1.0).toFloat().coerceIn(0f, 1f),
                cropTop = jo.optDouble("ct", 0.0).toFloat(),
                cropBottom = jo.optDouble("cb", 0.0).toFloat(),
                cropLeft = jo.optDouble("cl", 0.0).toFloat(),
                cropRight = jo.optDouble("cr", 0.0).toFloat(),
                brightness = jo.optDouble("br", 0.0).toFloat(),
                contrast = jo.optDouble("co", 1.0).toFloat(),
                saturation = jo.optDouble("sa", 1.0).toFloat(),
                temperature = jo.optDouble("te", 0.0).toFloat(),
                tint = jo.optDouble("ti", 0.0).toFloat(),
                easing = runCatching { EasingPreset.valueOf(jo.optString("e", "EASE_IN_OUT")) }.getOrDefault(EasingPreset.EASE_IN_OUT),
                customBezier = parseBezier(jo.optJSONObject("bz"))
            )
        }
        return kfs.sortedBy { it.timeOffsetMs }
    }

    fun serializeProject(doc: ProjectDocument): String {
        val o = JSONObject()
        o.put("schemaVersion", "10.0.0")
        o.put("id", doc.id)
        o.put("importedFromJson", doc.importedFromJson)
        o.put("updatedAtMs", System.currentTimeMillis())
        o.put("config", JSONObject().apply {
            put("name", doc.config.name)
            put("width", doc.config.width)
            put("height", doc.config.height)
            put("fps", doc.config.fps)
            put("aspectRatio", doc.config.aspectRatio)
            put("fitMode", doc.config.fitMode.name)
            put("lutAssetId", doc.config.lutAssetId ?: JSONObject.NULL)
            put("overlayCacheDir", doc.config.overlayCacheDir ?: JSONObject.NULL)
            put("defaultCrop", JSONObject().apply {
                put("top", doc.config.defaultCrop.top.toDouble())
                put("bottom", doc.config.defaultCrop.bottom.toDouble())
                put("left", doc.config.defaultCrop.left.toDouble())
                put("right", doc.config.defaultCrop.right.toDouble())
            })
        })
        o.put("assets", JSONArray().apply {
            doc.assets.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id)
                    put("role", a.role.name)
                    put("expectedName", a.expectedName)
                    put("expectedPathHint", a.expectedPathHint)
                    put("safUri", a.safUri ?: JSONObject.NULL)
                    put("cachedPath", a.cachedPath ?: JSONObject.NULL)
                    put("proxyPath", a.proxyPath ?: JSONObject.NULL)
                    put("durationMs", a.durationMs)
                    put("width", a.width)
                    put("height", a.height)
                })
            }
        })
        o.put("videoClips", JSONArray().apply {
            doc.videoClips.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("shotId", c.shotId)
                    put("shotType", c.shotType)
                    put("assetId", c.assetId)
                    put("sourceInMs", c.sourceInMs)
                    put("sourceOutMs", c.sourceOutMs)
                    put("timelineStartMs", c.timelineStartMs)
                    put("durationMs", c.durationMs)
                    put("speed", c.speed.toDouble())
                    put("speedCurve", JSONArray().apply {
                        c.speedCurve.forEach { sp ->
                            put(JSONObject().apply {
                                put("f", sp.fraction.toDouble())
                                put("s", sp.speed.toDouble())
                            })
                        }
                    })
                    put("mirror", c.mirror)
                    put("cropTop", c.crop.top.toDouble())
                    put("cropBottom", c.crop.bottom.toDouble())
                    put("cropLeft", c.crop.left.toDouble())
                    put("cropRight", c.crop.right.toDouble())
                    put("posX", c.posX.toDouble())
                    put("posY", c.posY.toDouble())
                    put("rotation", c.rotation.toDouble())
                    put("scale", c.scale.toDouble())
                    put("zoomEndScale", c.zoomEndScale.toDouble())
                    put("motionMode", c.motionMode)
                    put("opacity", c.opacity.toDouble())
                    put("brightness", c.brightness.toDouble())
                    put("contrast", c.contrast.toDouble())
                    put("saturation", c.saturation.toDouble())
                    put("exposure", c.exposure.toDouble())
                    put("highlights", c.highlights.toDouble())
                    put("shadows", c.shadows.toDouble())
                    put("temperature", c.temperature.toDouble())
                    put("tint", c.tint.toDouble())
                    put("brilliance", c.brilliance.toDouble())
                    put("sharpen", c.sharpen.toDouble())
                    put("clarity", c.clarity.toDouble())
                    put("whites", c.whites.toDouble())
                    put("blacks", c.blacks.toDouble())
                    put("hue", c.hue.toDouble())
                    put("fade", c.fade.toDouble())
                    put("vignette", c.vignette.toDouble())
                    put("grain", c.grain.toDouble())
                    put("hslHue", c.hslHue.toDouble())
                    put("hslSat", c.hslSat.toDouble())
                    put("hslLum", c.hslLum.toDouble())
                    put("lutAssetId", c.lutAssetId ?: JSONObject.NULL)
                    put("enhanceQuality", c.enhanceQuality)
                    put("reduceVideoNoise", c.reduceVideoNoise)
                    put("stabilize", c.stabilize)
                    put("isReversed", c.isReversed)
                    put("filter", c.filter.name)
                    put("effect", c.effect.name)
                    put("mask", c.mask.name)
                    put("maskInvert", c.maskInvert)
                    put("maskFeather", c.maskFeather.toDouble())
                    put("chromaKeyEnabled", c.chromaKeyEnabled)
                    put("chromaKeyColorHex", c.chromaKeyColorHex)
                    put("chromaKeySimilarity", c.chromaKeySimilarity.toDouble())
                    put("chromaKeySmoothness", c.chromaKeySmoothness.toDouble())
                    put("blendMode", c.blendMode.name)
                    put("animation", c.animation.name)
                    put("animationOut", c.animationOut.name)
                    put("animationCombo", c.animationCombo.name)
                    put("easing", c.easing.name)
                    encodeBezier(c.customBezier)?.let { put("customBezier", it) }
                    put("transition", c.transition.name)
                    put("transitionDurationMs", c.transitionDurationMs)
                    put("keyframes", encodeKeyframeArray(c.keyframes))
                    put("isFrozen", c.isFrozen)
                    put("muteOriginalAudio", c.muteOriginalAudio)
                    put("isPip", c.isPip)
                    put("pipZOrder", c.pipZOrder)
                    put("shadowGlow", c.shadowGlow.toDouble())
                    put("shadowColorHex", c.shadowColorHex)
                    put("voNote", c.voNote)
                })
            }
        })
        o.put("overlayClips", JSONArray().apply {
            doc.overlayClips.forEach { ov ->
                put(JSONObject().apply {
                    put("id", ov.id)
                    put("kind", ov.kind)
                    put("label", ov.label)
                    put("category", ov.category)
                    put("title", ov.title)
                    put("subtitle", ov.subtitle)
                    put("assetId", ov.assetId ?: JSONObject.NULL)
                    put("expectedFileName", ov.expectedFileName)
                    put("startMs", ov.startMs)
                    put("durationMs", ov.durationMs)
                    put("posX", ov.posX.toDouble())
                    put("posY", ov.posY.toDouble())
                    put("scale", ov.scale.toDouble())
                    put("rotation", ov.rotation.toDouble())
                    put("opacity", ov.opacity.toDouble())
                    put("blendMode", ov.blendMode.name)
                    put("shadowGlow", ov.shadowGlow.toDouble())
                    put("shadowColorHex", ov.shadowColorHex)
                    put("animation", ov.animation.name)
                    put("fadeInMs", ov.fadeInMs)
                    put("fadeOutMs", ov.fadeOutMs)
                    put("keyframes", encodeKeyframeArray(ov.keyframes))
                })
            }
        })
        o.put("textClips", JSONArray().apply {
            doc.textClips.forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id)
                    put("text", t.text)
                    put("startMs", t.startMs)
                    put("durationMs", t.durationMs)
                    put("fontSizeSp", t.fontSizeSp.toDouble())
                    put("fontFamily", t.fontFamily)
                    put("bold", t.bold)
                    put("colorHex", t.colorHex)
                    put("strokeWidth", t.strokeWidth.toDouble())
                    put("strokeColorHex", t.strokeColorHex)
                    put("shadowRadius", t.shadowRadius.toDouble())
                    put("shadowColorHex", t.shadowColorHex)
                    put("boxColorHex", t.boxColorHex)
                    put("bgAlpha", t.bgAlpha.toDouble())
                    put("safeZoneWrap", t.safeZoneWrap)
                    put("assStyleName", t.assStyleName)
                    put("posX", t.posX.toDouble())
                    put("posY", t.posY.toDouble())
                    put("scale", t.scale.toDouble())
                    put("animation", t.animation.name)
                })
            }
        })
        o.put("effectLayerClips", JSONArray().apply {
            doc.effectLayerClips.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id)
                    put("label", e.label)
                    put("startMs", e.startMs)
                    put("durationMs", e.durationMs)
                    put("effect", e.effect.name)
                    put("filter", e.filter.name)
                    put("intensity", e.intensity.toDouble())
                    put("brightness", e.brightness.toDouble())
                    put("contrast", e.contrast.toDouble())
                    put("saturation", e.saturation.toDouble())
                    put("exposure", e.exposure.toDouble())
                    put("temperature", e.temperature.toDouble())
                    put("tint", e.tint.toDouble())
                    put("vignette", e.vignette.toDouble())
                    put("grain", e.grain.toDouble())
                    put("lutAssetId", e.lutAssetId ?: JSONObject.NULL)
                })
            }
        })
        o.put("audioClips", JSONArray().apply {
            doc.audioClips.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id)
                    put("trackType", a.trackType)
                    put("lane", a.lane)
                    put("label", a.label)
                    put("assetId", a.assetId)
                    put("startMs", a.startMs)
                    put("durationMs", a.durationMs)
                    put("sourceInMs", a.sourceInMs)
                    put("volume", a.volume.toDouble())
                    put("pan", a.pan.toDouble())
                    put("pitchLock", a.pitchLock)
                    put("muted", a.muted)
                    put("autoDuck", a.autoDuck)
                    put("noiseReduce", a.noiseReduce)
                    put("enhanceVoice", a.enhanceVoice)
                    put("audioEffect", a.audioEffect.name)
                    put("speed", a.speed.toDouble())
                    put("fadeInMs", a.fadeInMs)
                    put("fadeOutMs", a.fadeOutMs)
                    put("volumeKeyframes", JSONArray().apply {
                        a.volumeKeyframes.forEach { vk ->
                            put(JSONObject().apply {
                                put("t", vk.timeOffsetMs)
                                put("v", vk.volume.toDouble())
                                put("e", vk.easing.name)
                                encodeBezier(vk.customBezier)?.let { put("bz", it) }
                            })
                        }
                    })
                })
            }
        })
        o.put("markers", JSONArray().apply {
            doc.markers.forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id)
                    put("timeMs", m.timeMs)
                    put("label", m.label)
                    put("colorHex", m.colorHex)
                })
            }
        })
        return o.toString(2)
    }

    fun deserializeProject(rawText: String): ProjectDocument {
        val o = JSONObject(stripBom(rawText))
        val cfgObj = o.optJSONObject("config") ?: JSONObject()
        val config = ProjectConfig(
            name = cfgObj.optString("name", "Project"),
            width = cfgObj.optInt("width", 1920),
            height = cfgObj.optInt("height", 1080),
            fps = cfgObj.optInt("fps", 25).coerceIn(15, 60),
            aspectRatio = cfgObj.optString("aspectRatio", "16:9"),
            fitMode = runCatching { CanvasFitMode.valueOf(cfgObj.optString("fitMode", "FILL_COVER")) }.getOrDefault(CanvasFitMode.FILL_COVER),
            defaultCrop = parseCrop(cfgObj.optJSONObject("defaultCrop"), CropSpec()),
            lutAssetId = cfgObj.optString("lutAssetId").takeIf { it.isNotBlank() && it != "null" },
            overlayCacheDir = cfgObj.optString("overlayCacheDir").takeIf { it.isNotBlank() && it != "null" }
        )

        val assets = mutableListOf<MediaAsset>()
        val aArr = o.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until aArr.length()) {
            val a = aArr.optJSONObject(i) ?: continue
            assets += MediaAsset(
                id = a.optString("id").ifBlank { UUID.randomUUID().toString() },
                role = runCatching { MediaRole.valueOf(a.optString("role")) }.getOrDefault(MediaRole.RAW_VIDEO),
                expectedName = a.optString("expectedName"),
                expectedPathHint = a.optString("expectedPathHint"),
                safUri = a.optString("safUri").takeIf { it.isNotBlank() && it != "null" },
                cachedPath = a.optString("cachedPath").takeIf { it.isNotBlank() && it != "null" },
                proxyPath = a.optString("proxyPath").takeIf { it.isNotBlank() && it != "null" },
                durationMs = a.optLong("durationMs", 0L),
                width = a.optInt("width", 0),
                height = a.optInt("height", 0)
            )
        }

        val videoClips = mutableListOf<VideoClip>()
        val vArr = o.optJSONArray("videoClips") ?: JSONArray()
        for (i in 0 until vArr.length()) {
            val c = vArr.optJSONObject(i) ?: continue
            val kfs = parseKeyframeArray(c.optJSONArray("keyframes"))
            val speedCurve = mutableListOf<SpeedCurvePoint>()
            val scArr = c.optJSONArray("speedCurve") ?: JSONArray()
            for (j in 0 until scArr.length()) {
                val jo = scArr.optJSONObject(j) ?: continue
                speedCurve += SpeedCurvePoint(
                    fraction = jo.optDouble("f", 0.0).toFloat().coerceIn(0f, 1f),
                    speed = jo.optDouble("s", 1.0).toFloat().coerceIn(0.2f, 6f)
                )
            }
            videoClips += VideoClip(
                id = c.optString("id").ifBlank { UUID.randomUUID().toString() },
                shotId = c.optString("shotId", "shot_${i + 1}"),
                shotType = c.optString("shotType", "moving"),
                assetId = c.optString("assetId"),
                sourceInMs = c.optLong("sourceInMs", 0L),
                sourceOutMs = c.optLong("sourceOutMs", 2000L),
                timelineStartMs = c.optLong("timelineStartMs", 0L),
                durationMs = c.optLong("durationMs", 2000L).coerceAtLeast(100L),
                speed = c.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 4.0f),
                speedCurve = speedCurve,
                mirror = c.optBoolean("mirror", false),
                crop = CropSpec(
                    top = c.optDouble("cropTop", 0.0).toFloat(),
                    bottom = c.optDouble("cropBottom", 0.0).toFloat(),
                    left = c.optDouble("cropLeft", 0.0).toFloat(),
                    right = c.optDouble("cropRight", 0.0).toFloat()
                ),
                posX = c.optDouble("posX", 0.0).toFloat(),
                posY = c.optDouble("posY", 0.0).toFloat(),
                rotation = c.optDouble("rotation", 0.0).toFloat(),
                scale = c.optDouble("scale", 1.0).toFloat(),
                zoomEndScale = c.optDouble("zoomEndScale", 1.0).toFloat(),
                motionMode = c.optString("motionMode", "center"),
                opacity = c.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                brightness = c.optDouble("brightness", 0.0).toFloat(),
                contrast = c.optDouble("contrast", 1.0).toFloat(),
                saturation = c.optDouble("saturation", 1.0).toFloat(),
                exposure = c.optDouble("exposure", 0.0).toFloat(),
                highlights = c.optDouble("highlights", 0.0).toFloat(),
                shadows = c.optDouble("shadows", 0.0).toFloat(),
                temperature = c.optDouble("temperature", 0.0).toFloat(),
                tint = c.optDouble("tint", 0.0).toFloat(),
                brilliance = c.optDouble("brilliance", 0.0).toFloat(),
                sharpen = c.optDouble("sharpen", 0.0).toFloat(),
                clarity = c.optDouble("clarity", 0.0).toFloat(),
                whites = c.optDouble("whites", 0.0).toFloat(),
                blacks = c.optDouble("blacks", 0.0).toFloat(),
                hue = c.optDouble("hue", 0.0).toFloat(),
                fade = c.optDouble("fade", 0.0).toFloat(),
                vignette = c.optDouble("vignette", 0.0).toFloat(),
                grain = c.optDouble("grain", 0.0).toFloat(),
                hslHue = c.optDouble("hslHue", 0.0).toFloat(),
                hslSat = c.optDouble("hslSat", 0.0).toFloat(),
                hslLum = c.optDouble("hslLum", 0.0).toFloat(),
                lutAssetId = c.optString("lutAssetId").takeIf { it.isNotBlank() && it != "null" },
                enhanceQuality = c.optBoolean("enhanceQuality", false),
                reduceVideoNoise = c.optBoolean("reduceVideoNoise", false),
                stabilize = c.optBoolean("stabilize", false),
                isReversed = c.optBoolean("isReversed", false),
                filter = runCatching { ColorFilterPreset.valueOf(c.optString("filter")) }.getOrDefault(ColorFilterPreset.NONE),
                effect = runCatching { VideoEffectPreset.valueOf(c.optString("effect")) }.getOrDefault(VideoEffectPreset.NONE),
                mask = runCatching { MaskPreset.valueOf(c.optString("mask")) }.getOrDefault(MaskPreset.NONE),
                maskInvert = c.optBoolean("maskInvert", false),
                maskFeather = c.optDouble("maskFeather", 0.0).toFloat(),
                chromaKeyEnabled = c.optBoolean("chromaKeyEnabled", false),
                chromaKeyColorHex = c.optString("chromaKeyColorHex", "#00FF00"),
                chromaKeySimilarity = c.optDouble("chromaKeySimilarity", 0.25).toFloat(),
                chromaKeySmoothness = c.optDouble("chromaKeySmoothness", 0.1).toFloat(),
                blendMode = runCatching { BlendModePreset.valueOf(c.optString("blendMode")) }.getOrDefault(BlendModePreset.NORMAL),
                animation = runCatching { AnimationPreset.valueOf(c.optString("animation")) }.getOrDefault(AnimationPreset.NONE),
                animationOut = runCatching { AnimationPreset.valueOf(c.optString("animationOut")) }.getOrDefault(AnimationPreset.NONE),
                animationCombo = runCatching { AnimationPreset.valueOf(c.optString("animationCombo")) }.getOrDefault(AnimationPreset.NONE),
                easing = runCatching { EasingPreset.valueOf(c.optString("easing")) }.getOrDefault(EasingPreset.EASE_IN_OUT),
                customBezier = parseBezier(c.optJSONObject("customBezier")),
                transition = runCatching { TransitionType.valueOf(c.optString("transition")) }.getOrDefault(TransitionType.NONE),
                transitionDurationMs = c.optLong("transitionDurationMs", 280L),
                keyframes = kfs,
                isFrozen = c.optBoolean("isFrozen", false),
                muteOriginalAudio = c.optBoolean("muteOriginalAudio", false),
                isPip = c.optBoolean("isPip", false),
                pipZOrder = c.optInt("pipZOrder", 0),
                shadowGlow = c.optDouble("shadowGlow", 0.0).toFloat(),
                shadowColorHex = c.optString("shadowColorHex", "#00D2FF"),
                voNote = c.optString("voNote", "")
            )
        }

        val overlayClips = mutableListOf<OverlayClip>()
        val ovArr = o.optJSONArray("overlayClips") ?: JSONArray()
        for (i in 0 until ovArr.length()) {
            val ov = ovArr.optJSONObject(i) ?: continue
            overlayClips += OverlayClip(
                id = ov.optString("id").ifBlank { UUID.randomUUID().toString() },
                kind = ov.optString("kind", "lower_third"),
                label = ov.optString("label"),
                category = ov.optString("category"),
                title = ov.optString("title"),
                subtitle = ov.optString("subtitle"),
                assetId = ov.optString("assetId").takeIf { it.isNotBlank() && it != "null" },
                expectedFileName = ov.optString("expectedFileName"),
                startMs = ov.optLong("startMs", 0L),
                durationMs = ov.optLong("durationMs", 2000L).coerceAtLeast(100L),
                posX = ov.optDouble("posX", 0.05).toFloat(),
                posY = ov.optDouble("posY", 0.72).toFloat(),
                scale = ov.optDouble("scale", 1.0).toFloat(),
                rotation = ov.optDouble("rotation", 0.0).toFloat(),
                opacity = ov.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                blendMode = runCatching { BlendModePreset.valueOf(ov.optString("blendMode")) }.getOrDefault(BlendModePreset.NORMAL),
                shadowGlow = ov.optDouble("shadowGlow", 0.0).toFloat(),
                shadowColorHex = ov.optString("shadowColorHex", "#000000"),
                animation = runCatching { AnimationPreset.valueOf(ov.optString("animation")) }.getOrDefault(AnimationPreset.FADE_IN),
                fadeInMs = ov.optLong("fadeInMs", 280L),
                fadeOutMs = ov.optLong("fadeOutMs", 280L),
                keyframes = parseKeyframeArray(ov.optJSONArray("keyframes"))
            )
        }

        val textClips = mutableListOf<TextClip>()
        val tArr = o.optJSONArray("textClips") ?: JSONArray()
        for (i in 0 until tArr.length()) {
            val t = tArr.optJSONObject(i) ?: continue
            textClips += TextClip(
                id = t.optString("id").ifBlank { UUID.randomUUID().toString() },
                text = t.optString("text"),
                startMs = t.optLong("startMs", 0L),
                durationMs = t.optLong("durationMs", 2500L).coerceAtLeast(100L),
                fontSizeSp = t.optDouble("fontSizeSp", 20.0).toFloat(),
                fontFamily = t.optString("fontFamily", "Hind Siliguri"),
                bold = t.optBoolean("bold", true),
                colorHex = t.optString("colorHex", "#FFFFFF"),
                strokeWidth = t.optDouble("strokeWidth", 2.0).toFloat(),
                strokeColorHex = t.optString("strokeColorHex", "#000000"),
                shadowRadius = t.optDouble("shadowRadius", 3.0).toFloat(),
                shadowColorHex = t.optString("shadowColorHex", "#000000"),
                boxColorHex = t.optString("boxColorHex", "#000000"),
                bgAlpha = t.optDouble("bgAlpha", 0.58).toFloat().coerceIn(0f, 1f),
                safeZoneWrap = t.optBoolean("safeZoneWrap", true),
                assStyleName = t.optString("assStyleName", "Default"),
                posX = t.optDouble("posX", 0.0).toFloat(),
                posY = t.optDouble("posY", 0.80).toFloat(),
                scale = t.optDouble("scale", 1.0).toFloat(),
                animation = runCatching { AnimationPreset.valueOf(t.optString("animation")) }.getOrDefault(AnimationPreset.FADE_IN)
            )
        }

        val effectLayerClips = mutableListOf<EffectLayerClip>()
        val elArr = o.optJSONArray("effectLayerClips") ?: JSONArray()
        for (i in 0 until elArr.length()) {
            val e = elArr.optJSONObject(i) ?: continue
            effectLayerClips += EffectLayerClip(
                id = e.optString("id").ifBlank { UUID.randomUUID().toString() },
                label = e.optString("label", "Adjustment"),
                startMs = e.optLong("startMs", 0L),
                durationMs = e.optLong("durationMs", 3000L).coerceAtLeast(100L),
                effect = runCatching { VideoEffectPreset.valueOf(e.optString("effect")) }.getOrDefault(VideoEffectPreset.NONE),
                filter = runCatching { ColorFilterPreset.valueOf(e.optString("filter")) }.getOrDefault(ColorFilterPreset.NONE),
                intensity = e.optDouble("intensity", 1.0).toFloat().coerceIn(0f, 2f),
                brightness = e.optDouble("brightness", 0.0).toFloat(),
                contrast = e.optDouble("contrast", 1.0).toFloat(),
                saturation = e.optDouble("saturation", 1.0).toFloat(),
                exposure = e.optDouble("exposure", 0.0).toFloat(),
                temperature = e.optDouble("temperature", 0.0).toFloat(),
                tint = e.optDouble("tint", 0.0).toFloat(),
                vignette = e.optDouble("vignette", 0.0).toFloat(),
                grain = e.optDouble("grain", 0.0).toFloat(),
                lutAssetId = e.optString("lutAssetId").takeIf { it.isNotBlank() && it != "null" }
            )
        }

        val audioClips = mutableListOf<AudioClip>()
        val auArr = o.optJSONArray("audioClips") ?: JSONArray()
        for (i in 0 until auArr.length()) {
            val a = auArr.optJSONObject(i) ?: continue
            val volKfs = mutableListOf<AudioVolumeKeyframe>()
            val vkArr = a.optJSONArray("volumeKeyframes") ?: JSONArray()
            for (k in 0 until vkArr.length()) {
                val jo = vkArr.optJSONObject(k) ?: continue
                volKfs += AudioVolumeKeyframe(
                    timeOffsetMs = jo.optLong("t", 0L).coerceAtLeast(0L),
                    volume = jo.optDouble("v", 1.0).toFloat().coerceIn(0f, 2f),
                    easing = runCatching { EasingPreset.valueOf(jo.optString("e", "EASE_IN_OUT")) }.getOrDefault(EasingPreset.EASE_IN_OUT),
                    customBezier = parseBezier(jo.optJSONObject("bz"))
                )
            }
            audioClips += AudioClip(
                id = a.optString("id").ifBlank { UUID.randomUUID().toString() },
                trackType = a.optString("trackType", "vo"),
                lane = a.optInt("lane", 0),
                label = a.optString("label"),
                assetId = a.optString("assetId"),
                startMs = a.optLong("startMs", 0L),
                durationMs = a.optLong("durationMs", 1000L).coerceAtLeast(100L),
                sourceInMs = a.optLong("sourceInMs", 0L),
                volume = a.optDouble("volume", 1.0).toFloat().coerceIn(0f, 2f),
                pan = a.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f),
                pitchLock = a.optBoolean("pitchLock", true),
                muted = a.optBoolean("muted", false),
                autoDuck = a.optBoolean("autoDuck", false),
                noiseReduce = a.optBoolean("noiseReduce", false),
                enhanceVoice = a.optBoolean("enhanceVoice", false),
                audioEffect = runCatching { AudioEffectPreset.valueOf(a.optString("audioEffect")) }.getOrDefault(AudioEffectPreset.NONE),
                speed = a.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 4.0f),
                fadeInMs = a.optLong("fadeInMs", 0L),
                fadeOutMs = a.optLong("fadeOutMs", 0L),
                volumeKeyframes = volKfs.sortedBy { it.timeOffsetMs }
            )
        }

        val markers = mutableListOf<TimelineMarker>()
        val mArr = o.optJSONArray("markers") ?: JSONArray()
        for (i in 0 until mArr.length()) {
            val m = mArr.optJSONObject(i) ?: continue
            markers += TimelineMarker(
                id = m.optString("id").ifBlank { UUID.randomUUID().toString() },
                timeMs = m.optLong("timeMs", 0L),
                label = m.optString("label", "Beat"),
                colorHex = m.optString("colorHex", "#F5C542")
            )
        }

        return ProjectDocument(
            id = o.optString("id", UUID.randomUUID().toString()),
            config = config,
            assets = assets,
            videoClips = videoClips,
            overlayClips = overlayClips,
            textClips = textClips,
            effectLayerClips = effectLayerClips,
            audioClips = assignAudioLanes(audioClips),
            markers = markers.sortedBy { it.timeMs },
            importedFromJson = o.optBoolean("importedFromJson", false),
            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
        )
    }
}
