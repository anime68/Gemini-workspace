package com.donghua.cutstudio.data.io

import android.content.Context
import android.net.Uri
import com.donghua.cutstudio.data.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Parses the exact UTF-8 `sample-sheet.json` from `donghua-explanation-studio`
 * (compatible with Desktop CapCut v6.0.0!) and saves/loads native `.dcs.json` projects
 * with auto-save persistence & full animation/filter/effect/keyframe preservation.
 */
object SampleSheetImporter {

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

    private fun mapMotionToAnim(motionMode: String, shotType: String): AnimationPreset {
        return when {
            motionMode.contains("zoom_out", true) -> AnimationPreset.ZOOM_OUT
            motionMode.contains("pan_lr", true) -> AnimationPreset.PAN_LR
            motionMode.contains("pan_rl", true) -> AnimationPreset.PAN_RL
            motionMode.contains("corner", true) || motionMode == "center" && shotType == "still" -> AnimationPreset.ZOOM_IN
            else -> AnimationPreset.NONE
        }
    }

    fun assignAudioLanes(clips: List<AudioClip>): List<AudioClip> {
        val result = mutableListOf<AudioClip>()
        val laneEnds = mutableListOf<Pair<String, Long>>() // trackType + endMs
        val sorted = clips.sortedWith(compareBy({ it.trackType }, { it.startMs }))
        for (c in sorted) {
            var assigned = -1
            for (i in laneEnds.indices) {
                if (laneEnds[i].first == c.trackType && laneEnds[i].second <= c.startMs) {
                    assigned = i
                    laneEnds[i] = c.trackType to (c.startMs + c.durationMs)
                    break
                }
            }
            if (assigned == -1) {
                assigned = laneEnds.size
                laneEnds += (c.trackType to (c.startMs + c.durationMs))
            }
            result += c.copy(lane = assigned)
        }
        return result
    }

    fun parseSampleSheet(jsonText: String): ProjectDocument {
        val root = JSONObject(jsonText)
        val title = root.optString("episode_title", "Imported Donghua Draft")
        val outSpec = root.optJSONObject("output_spec")
        val width = outSpec?.optInt("width", 1920) ?: 1920
        val height = outSpec?.optInt("height", 1080) ?: 1080
        val fps = outSpec?.optDouble("fps", 25.0)?.toInt() ?: 25
        val ratio = outSpec?.optString("aspect_ratio", "16:9") ?: "16:9"
        val defaultCrop = parseCrop(root.optJSONObject("default_crop"), CropSpec())

        val assetsMap = linkedMapOf<String, MediaAsset>()
        fun getOrCreateAsset(keyPath: String, role: MediaRole, explicitName: String? = null): MediaAsset {
            val fileName = explicitName?.takeIf { it.isNotBlank() } ?: basename(keyPath).ifBlank { role.label }
            val normKey = "${role.name}:$fileName"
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
            val srcInMs = (s.optDouble("source_in_sec", 0.0) * 1000.0).toLong()
            val srcOutMs = (s.optDouble("source_out_sec", (srcInMs / 1000.0) + 2.0) * 1000.0).toLong()
            val tlStartMs = (s.optDouble("output_start_sec", 0.0) * 1000.0).toLong()
            val tlDurMs = (s.optDouble("output_duration_sec", 2.0) * 1000.0).toLong().coerceAtLeast(200L)
            val speed = s.optDouble("playback_speed", 1.0).toFloat().coerceIn(0.25f, 4.0f)
            val mirror = s.optBoolean("mirror", true)
            val crop = parseCrop(s.optJSONObject("crop"), defaultCrop)
            val motionMode = s.optString("motion_mode", if (shotType == "still") "center" else "moving_03x")
            val baseScale = (s.optDouble("base_scale_percent", 100.0).toFloat() / 100f).coerceIn(1.0f, 1.8f)
            val zoomEnd = (s.optDouble("zoom_end_percent", if (shotType == "still") 106.0 else 100.0).toFloat() / 100f).coerceIn(1.0f, 1.8f)
            val voNote = s.optString("vo_note", s.optString("narration_label_bn", ""))

            val autoKfs = if (shotType == "still" && zoomEnd > baseScale + 0.01f) {
                listOf(
                    KeyframePoint(0L, scale = 1.0f, opacity = 1.0f),
                    KeyframePoint(tlDurMs, scale = (zoomEnd / baseScale).coerceIn(1.02f, 1.35f), opacity = 1.0f)
                )
            } else emptyList()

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
                crop = crop,
                scale = baseScale,
                zoomEndScale = zoomEnd,
                motionMode = motionMode,
                animation = mapMotionToAnim(motionMode, shotType),
                keyframes = autoKfs,
                voNote = voNote
            )
        }

        val overlayClips = mutableListOf<OverlayClip>()
        val lts = root.optJSONArray("lower_thirds") ?: JSONArray()
        for (i in 0 until lts.length()) {
            val lt = lts.optJSONObject(i) ?: continue
            val ltId = lt.optString("id", "lt_${i + 1}")
            val pngName = "${ltId}.png"
            val asset = getOrCreateAsset("capcut_cards/$pngName", MediaRole.OVERLAY_CARD, pngName)
            overlayClips += OverlayClip(
                id = ltId,
                kind = "lower_third",
                label = lt.optString("title", ltId),
                category = lt.optString("category", "Character"),
                title = lt.optString("title", ""),
                subtitle = lt.optString("subtitle", ""),
                assetId = asset.id,
                expectedFileName = pngName,
                startMs = (lt.optDouble("start_sec", 0.0) * 1000.0).toLong(),
                durationMs = (lt.optDouble("duration_sec", 3.2) * 1000.0).toLong().coerceAtLeast(400L),
                posX = 0.04f,
                posY = 0.66f,
                animation = AnimationPreset.SLIDE_IN_LEFT
            )
        }

        val mcs = root.optJSONArray("micro_callouts") ?: JSONArray()
        for (i in 0 until mcs.length()) {
            val mc = mcs.optJSONObject(i) ?: continue
            val mcId = mc.optString("id", "mc_${i + 1}")
            val pngName = "${mcId}.png"
            val asset = getOrCreateAsset("capcut_cards/$pngName", MediaRole.OVERLAY_CARD, pngName)
            overlayClips += OverlayClip(
                id = mcId,
                kind = "micro_callout",
                label = mc.optString("text", mcId),
                title = mc.optString("text", ""),
                assetId = asset.id,
                expectedFileName = pngName,
                startMs = (mc.optDouble("start_sec", 0.0) * 1000.0).toLong(),
                durationMs = (mc.optDouble("duration_sec", 2.2) * 1000.0).toLong().coerceAtLeast(400L),
                posX = 0.58f,
                posY = 0.16f,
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
                    val filePath = seg.optString("file", "${key}.mp3")
                    val asset = getOrCreateAsset(filePath, role)
                    audioClips += AudioClip(
                        id = seg.optString("id", "${key}_${i + 1}"),
                        trackType = key,
                        label = basename(filePath),
                        assetId = asset.id,
                        startMs = (seg.optDouble("output_start_sec", 0.0) * 1000.0).toLong(),
                        durationMs = (seg.optDouble("output_duration_sec", 5.0) * 1000.0).toLong().coerceAtLeast(100L),
                        sourceInMs = (seg.optDouble("source_in_sec", 0.0) * 1000.0).toLong(),
                        volume = seg.optDouble("volume", if (key == "bgm") 0.12 else 1.0).toFloat(),
                        muted = seg.optBoolean("muted", false),
                        autoDuck = seg.optBoolean("auto_duck", key == "bgm"),
                        fadeInMs = (seg.optDouble("fade_in", 0.0) * 1000.0).toLong(),
                        fadeOutMs = (seg.optDouble("fade_out", 0.0) * 1000.0).toLong()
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

    fun readTextFromUri(context: Context, uri: Uri): String {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            return stream.bufferedReader(Charsets.UTF_8).readText()
        }
        throw IllegalStateException("Could not open selected JSON file.")
    }

    fun saveProjectLocally(context: Context, doc: ProjectDocument): File {
        val dir = File(context.filesDir, "projects").apply { mkdirs() }
        val file = File(dir, "${doc.id}.dcs.json")
        file.writeText(serializeProject(doc), Charsets.UTF_8)
        return file
    }

    fun deleteSavedProject(context: Context, projectId: String) {
        val f = File(File(context.filesDir, "projects"), "$projectId.dcs.json")
        if (f.exists()) f.delete()
    }

    fun listSavedProjects(context: Context): List<ProjectDocument> {
        val dir = File(context.filesDir, "projects")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f -> f.name.endsWith(".dcs.json") }
            ?.mapNotNull { runCatching { deserializeProject(it.readText(Charsets.UTF_8)) }.getOrNull() }
            ?.sortedByDescending { it.updatedAtMs }
            ?: emptyList()
    }

    fun serializeProject(doc: ProjectDocument): String {
        val o = JSONObject()
        o.put("id", doc.id)
        o.put("importedFromJson", doc.importedFromJson)
        o.put("updatedAtMs", System.currentTimeMillis())
        o.put("config", JSONObject().apply {
            put("name", doc.config.name)
            put("width", doc.config.width)
            put("height", doc.config.height)
            put("fps", doc.config.fps)
            put("aspectRatio", doc.config.aspectRatio)
            put("defaultCrop", JSONObject().apply {
                put("top", doc.config.defaultCrop.top)
                put("bottom", doc.config.defaultCrop.bottom)
                put("left", doc.config.defaultCrop.left)
                put("right", doc.config.defaultCrop.right)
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
                    put("speed", c.speed)
                    put("mirror", c.mirror)
                    put("cropTop", c.crop.top)
                    put("cropBottom", c.crop.bottom)
                    put("cropLeft", c.crop.left)
                    put("cropRight", c.crop.right)
                    put("rotation", c.rotation)
                    put("scale", c.scale)
                    put("zoomEndScale", c.zoomEndScale)
                    put("motionMode", c.motionMode)
                    put("opacity", c.opacity)
                    put("brightness", c.brightness)
                    put("contrast", c.contrast)
                    put("saturation", c.saturation)
                    put("filter", c.filter.name)
                    put("effect", c.effect.name)
                    put("animation", c.animation.name)
                    put("transition", c.transition.name)
                    put("voNote", c.voNote)
                    put("keyframes", JSONArray().apply {
                        c.keyframes.forEach { kf ->
                            put(JSONObject().apply {
                                put("t", kf.timeOffsetMs)
                                put("s", kf.scale)
                                put("x", kf.posX)
                                put("y", kf.posY)
                                put("o", kf.opacity)
                            })
                        }
                    })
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
                    put("posX", ov.posX)
                    put("posY", ov.posY)
                    put("scale", ov.scale)
                    put("opacity", ov.opacity)
                    put("animation", ov.animation.name)
                    put("fadeInMs", ov.fadeInMs)
                    put("fadeOutMs", ov.fadeOutMs)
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
                    put("fontSizeSp", t.fontSizeSp)
                    put("colorHex", t.colorHex)
                    put("bgAlpha", t.bgAlpha)
                    put("posY", t.posY)
                    put("animation", t.animation.name)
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
                    put("volume", a.volume)
                    put("muted", a.muted)
                    put("autoDuck", a.autoDuck)
                    put("fadeInMs", a.fadeInMs)
                    put("fadeOutMs", a.fadeOutMs)
                })
            }
        })
        return o.toString(2)
    }

    fun deserializeProject(text: String): ProjectDocument {
        val o = JSONObject(text)
        val cfgObj = o.optJSONObject("config") ?: JSONObject()
        val config = ProjectConfig(
            name = cfgObj.optString("name", "Project"),
            width = cfgObj.optInt("width", 1920),
            height = cfgObj.optInt("height", 1080),
            fps = cfgObj.optInt("fps", 25),
            aspectRatio = cfgObj.optString("aspectRatio", "16:9"),
            defaultCrop = parseCrop(cfgObj.optJSONObject("defaultCrop"), CropSpec())
        )
        val assets = mutableListOf<MediaAsset>()
        val aArr = o.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until aArr.length()) {
            val a = aArr.optJSONObject(i) ?: continue
            assets += MediaAsset(
                id = a.optString("id"),
                role = runCatching { MediaRole.valueOf(a.optString("role")) }.getOrDefault(MediaRole.RAW_VIDEO),
                expectedName = a.optString("expectedName"),
                expectedPathHint = a.optString("expectedPathHint"),
                safUri = a.optString("safUri").takeIf { it.isNotBlank() && it != "null" },
                cachedPath = a.optString("cachedPath").takeIf { it.isNotBlank() && it != "null" },
                durationMs = a.optLong("durationMs", 0L),
                width = a.optInt("width", 0),
                height = a.optInt("height", 0)
            )
        }
        val videoClips = mutableListOf<VideoClip>()
        val vArr = o.optJSONArray("videoClips") ?: JSONArray()
        for (i in 0 until vArr.length()) {
            val c = vArr.optJSONObject(i) ?: continue
            val kfs = mutableListOf<KeyframePoint>()
            val kfArr = c.optJSONArray("keyframes") ?: JSONArray()
            for (k in 0 until kfArr.length()) {
                val jo = kfArr.optJSONObject(k) ?: continue
                kfs += KeyframePoint(
                    timeOffsetMs = jo.optLong("t"),
                    scale = jo.optDouble("s", 1.0).toFloat(),
                    posX = jo.optDouble("x", 0.0).toFloat(),
                    posY = jo.optDouble("y", 0.0).toFloat(),
                    opacity = jo.optDouble("o", 1.0).toFloat()
                )
            }
            videoClips += VideoClip(
                id = c.optString("id"),
                shotId = c.optString("shotId"),
                shotType = c.optString("shotType", "moving"),
                assetId = c.optString("assetId"),
                sourceInMs = c.optLong("sourceInMs"),
                sourceOutMs = c.optLong("sourceOutMs"),
                timelineStartMs = c.optLong("timelineStartMs"),
                durationMs = c.optLong("durationMs"),
                speed = c.optDouble("speed", 1.0).toFloat(),
                mirror = c.optBoolean("mirror", false),
                crop = CropSpec(
                    top = c.optDouble("cropTop", 0.0).toFloat(),
                    bottom = c.optDouble("cropBottom", 0.0).toFloat(),
                    left = c.optDouble("cropLeft", 0.0).toFloat(),
                    right = c.optDouble("cropRight", 0.0).toFloat()
                ),
                rotation = c.optDouble("rotation", 0.0).toFloat(),
                scale = c.optDouble("scale", 1.0).toFloat(),
                zoomEndScale = c.optDouble("zoomEndScale", 1.0).toFloat(),
                motionMode = c.optString("motionMode", "center"),
                opacity = c.optDouble("opacity", 1.0).toFloat(),
                brightness = c.optDouble("brightness", 0.0).toFloat(),
                contrast = c.optDouble("contrast", 1.0).toFloat(),
                saturation = c.optDouble("saturation", 1.0).toFloat(),
                filter = runCatching { ColorFilterPreset.valueOf(c.optString("filter")) }.getOrDefault(ColorFilterPreset.NONE),
                effect = runCatching { VideoEffectPreset.valueOf(c.optString("effect")) }.getOrDefault(VideoEffectPreset.NONE),
                animation = runCatching { AnimationPreset.valueOf(c.optString("animation")) }.getOrDefault(AnimationPreset.NONE),
                transition = runCatching { TransitionType.valueOf(c.optString("transition")) }.getOrDefault(TransitionType.NONE),
                keyframes = kfs,
                voNote = c.optString("voNote", "")
            )
        }
        val overlayClips = mutableListOf<OverlayClip>()
        val ovArr = o.optJSONArray("overlayClips") ?: JSONArray()
        for (i in 0 until ovArr.length()) {
            val ov = ovArr.optJSONObject(i) ?: continue
            overlayClips += OverlayClip(
                id = ov.optString("id"),
                kind = ov.optString("kind", "lower_third"),
                label = ov.optString("label"),
                category = ov.optString("category"),
                title = ov.optString("title"),
                subtitle = ov.optString("subtitle"),
                assetId = ov.optString("assetId").takeIf { it.isNotBlank() && it != "null" },
                expectedFileName = ov.optString("expectedFileName"),
                startMs = ov.optLong("startMs"),
                durationMs = ov.optLong("durationMs"),
                posX = ov.optDouble("posX", 0.05).toFloat(),
                posY = ov.optDouble("posY", 0.72).toFloat(),
                scale = ov.optDouble("scale", 1.0).toFloat(),
                opacity = ov.optDouble("opacity", 1.0).toFloat(),
                animation = runCatching { AnimationPreset.valueOf(ov.optString("animation")) }.getOrDefault(AnimationPreset.FADE_IN),
                fadeInMs = ov.optLong("fadeInMs", 280L),
                fadeOutMs = ov.optLong("fadeOutMs", 280L)
            )
        }
        val textClips = mutableListOf<TextClip>()
        val tArr = o.optJSONArray("textClips") ?: JSONArray()
        for (i in 0 until tArr.length()) {
            val t = tArr.optJSONObject(i) ?: continue
            textClips += TextClip(
                id = t.optString("id"),
                text = t.optString("text"),
                startMs = t.optLong("startMs"),
                durationMs = t.optLong("durationMs"),
                fontSizeSp = t.optDouble("fontSizeSp", 20.0).toFloat(),
                colorHex = t.optString("colorHex", "#FFFFFF"),
                bgAlpha = t.optDouble("bgAlpha", 0.58).toFloat(),
                posY = t.optDouble("posY", 0.80).toFloat(),
                animation = runCatching { AnimationPreset.valueOf(t.optString("animation")) }.getOrDefault(AnimationPreset.FADE_IN)
            )
        }
        val audioClips = mutableListOf<AudioClip>()
        val auArr = o.optJSONArray("audioClips") ?: JSONArray()
        for (i in 0 until auArr.length()) {
            val a = auArr.optJSONObject(i) ?: continue
            audioClips += AudioClip(
                id = a.optString("id"),
                trackType = a.optString("trackType", "vo"),
                lane = a.optInt("lane", 0),
                label = a.optString("label"),
                assetId = a.optString("assetId"),
                startMs = a.optLong("startMs"),
                durationMs = a.optLong("durationMs"),
                sourceInMs = a.optLong("sourceInMs"),
                volume = a.optDouble("volume", 1.0).toFloat(),
                muted = a.optBoolean("muted", false),
                autoDuck = a.optBoolean("autoDuck", false),
                fadeInMs = a.optLong("fadeInMs", 0L),
                fadeOutMs = a.optLong("fadeOutMs", 0L)
            )
        }
        return ProjectDocument(
            id = o.optString("id", UUID.randomUUID().toString()),
            config = config,
            assets = assets,
            videoClips = videoClips,
            overlayClips = overlayClips,
            textClips = textClips,
            audioClips = assignAudioLanes(audioClips),
            importedFromJson = o.optBoolean("importedFromJson", false),
            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
        )
    }
}
