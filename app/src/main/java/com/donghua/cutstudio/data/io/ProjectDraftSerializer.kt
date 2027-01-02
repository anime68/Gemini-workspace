package com.donghua.cutstudio.data.io

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.donghua.cutstudio.data.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * v10.0.0 Open Bi-Directional Draft Serializer (project.dcs.json).
 * Saves and restores ANY project non-destructively with every cut, source_out_ms,
 * speed, speed_curve, rotation, crop, opacity, color adjust, HSL, LUT, mask,
 * chroma key, blend mode, overlay, caption styling, effect layer, audio lane
 * (pan, pitch-lock, volume keyframes), marker, and asset reference.
 */
object ProjectDraftSerializer {

    private const val SCHEMA_VERSION = "10.0"

    fun toJson(project: ProjectDocument): String {
        val root = JSONObject()
        root.put("schema_version", SCHEMA_VERSION)
        root.put("id", project.id)
        root.put("imported_from_json", project.importedFromJson)
        root.put("updated_at_ms", System.currentTimeMillis())

        val cfg = JSONObject().apply {
            put("name", project.config.name)
            put("width", project.config.width)
            put("height", project.config.height)
            put("fps", project.config.fps)
            put("aspect_ratio", project.config.aspectRatio)
            put("fit_mode", project.config.fitMode.name)
            put("lut_asset_id", project.config.lutAssetId ?: JSONObject.NULL)
            put("overlay_cache_dir", project.config.overlayCacheDir ?: JSONObject.NULL)
            put("default_crop", JSONObject().apply {
                put("top", project.config.defaultCrop.top.toDouble())
                put("bottom", project.config.defaultCrop.bottom.toDouble())
                put("left", project.config.defaultCrop.left.toDouble())
                put("right", project.config.defaultCrop.right.toDouble())
            })
        }
        root.put("config", cfg)

        val assetsArr = JSONArray()
        project.assets.forEach { a ->
            assetsArr.put(JSONObject().apply {
                put("id", a.id)
                put("role", a.role.name)
                put("expected_name", a.expectedName)
                put("expected_path_hint", a.expectedPathHint)
                put("saf_uri", a.safUri ?: JSONObject.NULL)
                put("cached_path", a.cachedPath ?: JSONObject.NULL)
                put("proxy_path", a.proxyPath ?: JSONObject.NULL)
                put("duration_ms", a.durationMs)
                put("width", a.width)
                put("height", a.height)
            })
        }
        root.put("assets", assetsArr)

        val clipsArr = JSONArray()
        project.videoClips.forEach { c ->
            clipsArr.put(JSONObject().apply {
                put("id", c.id)
                put("shot_id", c.shotId)
                put("shot_type", c.shotType)
                put("asset_id", c.assetId)
                put("source_in_ms", c.sourceInMs)
                put("source_out_ms", c.sourceOutMs)
                put("timeline_start_ms", c.timelineStartMs)
                put("duration_ms", c.durationMs)
                put("speed", c.speed.toDouble())
                put("speed_curve", JSONArray().apply {
                    c.speedCurve.forEach { sp ->
                        put(JSONObject().apply {
                            put("f", sp.fraction.toDouble())
                            put("s", sp.speed.toDouble())
                        })
                    }
                })
                put("mirror", c.mirror)
                put("is_reversed", c.isReversed)
                put("is_frozen", c.isFrozen)
                put("is_pip", c.isPip)
                put("pip_z_order", c.pipZOrder)
                put("mute_original_audio", c.muteOriginalAudio)
                put("enhance_quality", c.enhanceQuality)
                put("reduce_video_noise", c.reduceVideoNoise)
                put("stabilize", c.stabilize)
                put("filter", c.filter.name)
                put("effect", c.effect.name)
                put("mask", c.mask.name)
                put("mask_invert", c.maskInvert)
                put("mask_feather", c.maskFeather.toDouble())
                put("chroma_key_enabled", c.chromaKeyEnabled)
                put("chroma_key_color_hex", c.chromaKeyColorHex)
                put("chroma_key_similarity", c.chromaKeySimilarity.toDouble())
                put("chroma_key_smoothness", c.chromaKeySmoothness.toDouble())
                put("blend_mode", c.blendMode.name)
                put("animation", c.animation.name)
                put("animation_out", c.animationOut.name)
                put("animation_combo", c.animationCombo.name)
                put("easing", c.easing.name)
                SampleSheetImporter.encodeBezier(c.customBezier)?.let { put("custom_bezier", it) }
                put("transition", c.transition.name)
                put("transition_duration_ms", c.transitionDurationMs)
                put("crop", JSONObject().apply {
                    put("top", c.crop.top.toDouble())
                    put("bottom", c.crop.bottom.toDouble())
                    put("left", c.crop.left.toDouble())
                    put("right", c.crop.right.toDouble())
                })
                put("pos_x", c.posX.toDouble())
                put("pos_y", c.posY.toDouble())
                put("scale", c.scale.toDouble())
                put("zoom_end_scale", c.zoomEndScale.toDouble())
                put("motion_mode", c.motionMode)
                put("rotation", c.rotation.toDouble())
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
                put("hsl_hue", c.hslHue.toDouble())
                put("hsl_sat", c.hslSat.toDouble())
                put("hsl_lum", c.hslLum.toDouble())
                put("lut_asset_id", c.lutAssetId ?: JSONObject.NULL)
                put("shadow_glow", c.shadowGlow.toDouble())
                put("shadow_color_hex", c.shadowColorHex)
                put("keyframes", SampleSheetImporter.encodeKeyframeArray(c.keyframes))
                put("vo_note", c.voNote)
            })
        }
        root.put("video_clips", clipsArr)

        val ovArr = JSONArray()
        project.overlayClips.forEach { o ->
            ovArr.put(JSONObject().apply {
                put("id", o.id)
                put("kind", o.kind)
                put("label", o.label)
                put("category", o.category)
                put("title", o.title)
                put("subtitle", o.subtitle)
                put("asset_id", o.assetId ?: JSONObject.NULL)
                put("expected_file_name", o.expectedFileName)
                put("start_ms", o.startMs)
                put("duration_ms", o.durationMs)
                put("pos_x", o.posX.toDouble())
                put("pos_y", o.posY.toDouble())
                put("scale", o.scale.toDouble())
                put("rotation", o.rotation.toDouble())
                put("opacity", o.opacity.toDouble())
                put("blend_mode", o.blendMode.name)
                put("shadow_glow", o.shadowGlow.toDouble())
                put("shadow_color_hex", o.shadowColorHex)
                put("animation", o.animation.name)
                put("fade_in_ms", o.fadeInMs)
                put("fade_out_ms", o.fadeOutMs)
                put("keyframes", SampleSheetImporter.encodeKeyframeArray(o.keyframes))
            })
        }
        root.put("overlay_clips", ovArr)

        val txArr = JSONArray()
        project.textClips.forEach { t ->
            txArr.put(JSONObject().apply {
                put("id", t.id)
                put("text", t.text)
                put("start_ms", t.startMs)
                put("duration_ms", t.durationMs)
                put("font_family", t.fontFamily)
                put("font_size_sp", t.fontSizeSp.toDouble())
                put("bold", t.bold)
                put("color_hex", t.colorHex)
                put("stroke_width", t.strokeWidth.toDouble())
                put("stroke_color_hex", t.strokeColorHex)
                put("shadow_radius", t.shadowRadius.toDouble())
                put("shadow_color_hex", t.shadowColorHex)
                put("box_color_hex", t.boxColorHex)
                put("bg_alpha", t.bgAlpha.toDouble())
                put("safe_zone_wrap", t.safeZoneWrap)
                put("ass_style_name", t.assStyleName)
                put("pos_x", t.posX.toDouble())
                put("pos_y", t.posY.toDouble())
                put("scale", t.scale.toDouble())
                put("animation", t.animation.name)
            })
        }
        root.put("text_clips", txArr)

        val elArr = JSONArray()
        project.effectLayerClips.forEach { e ->
            elArr.put(JSONObject().apply {
                put("id", e.id)
                put("label", e.label)
                put("start_ms", e.startMs)
                put("duration_ms", e.durationMs)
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
                put("lut_asset_id", e.lutAssetId ?: JSONObject.NULL)
            })
        }
        root.put("effect_layer_clips", elArr)

        val auArr = JSONArray()
        project.audioClips.forEach { a ->
            auArr.put(JSONObject().apply {
                put("id", a.id)
                put("track_type", a.trackType)
                put("lane", a.lane)
                put("label", a.label)
                put("asset_id", a.assetId)
                put("start_ms", a.startMs)
                put("duration_ms", a.durationMs)
                put("source_in_ms", a.sourceInMs)
                put("volume", a.volume.toDouble())
                put("pan", a.pan.toDouble())
                put("pitch_lock", a.pitchLock)
                put("muted", a.muted)
                put("auto_duck", a.autoDuck)
                put("noise_reduce", a.noiseReduce)
                put("enhance_voice", a.enhanceVoice)
                put("effect", a.audioEffect.name)
                put("speed", a.speed.toDouble())
                put("fade_in_ms", a.fadeInMs)
                put("fade_out_ms", a.fadeOutMs)
                put("volume_keyframes", JSONArray().apply {
                    a.volumeKeyframes.forEach { vk ->
                        put(JSONObject().apply {
                            put("t", vk.timeOffsetMs)
                            put("v", vk.volume.toDouble())
                            put("e", vk.easing.name)
                            SampleSheetImporter.encodeBezier(vk.customBezier)?.let { put("bz", it) }
                        })
                    }
                })
            })
        }
        root.put("audio_clips", auArr)

        val mkArr = JSONArray()
        project.markers.forEach { m ->
            mkArr.put(JSONObject().apply {
                put("id", m.id)
                put("time_ms", m.timeMs)
                put("label", m.label)
                put("color_hex", m.colorHex)
            })
        }
        root.put("markers", mkArr)

        return root.toString(2)
    }

    fun fromJson(rawJsonText: String): ProjectDocument {
        val root = JSONObject(SampleSheetImporter.stripBom(rawJsonText))
        val cfgObj = root.optJSONObject("config") ?: JSONObject()
        val cropObj = cfgObj.optJSONObject("default_crop")
        val config = ProjectConfig(
            name = cfgObj.optString("name", "Imported Draft"),
            width = cfgObj.optInt("width", 1920),
            height = cfgObj.optInt("height", 1080),
            fps = cfgObj.optInt("fps", 25).coerceIn(15, 60),
            aspectRatio = cfgObj.optString("aspect_ratio", "16:9"),
            fitMode = runCatching { CanvasFitMode.valueOf(cfgObj.optString("fit_mode", "FILL_COVER")) }.getOrDefault(CanvasFitMode.FILL_COVER),
            defaultCrop = CropSpec(
                top = cropObj?.optDouble("top", 0.0)?.toFloat() ?: 0f,
                bottom = cropObj?.optDouble("bottom", 0.0)?.toFloat() ?: 0f,
                left = cropObj?.optDouble("left", 0.0)?.toFloat() ?: 0f,
                right = cropObj?.optDouble("right", 0.0)?.toFloat() ?: 0f
            ),
            lutAssetId = cfgObj.optString("lut_asset_id").takeIf { it.isNotBlank() && it != "null" },
            overlayCacheDir = cfgObj.optString("overlay_cache_dir").takeIf { it.isNotBlank() && it != "null" }
        )

        val assets = mutableListOf<MediaAsset>()
        val aArr = root.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until aArr.length()) {
            val a = aArr.optJSONObject(i) ?: continue
            assets += MediaAsset(
                id = a.optString("id").ifBlank { UUID.randomUUID().toString() },
                role = runCatching { MediaRole.valueOf(a.optString("role")) }.getOrDefault(MediaRole.RAW_VIDEO),
                expectedName = a.optString("expected_name"),
                expectedPathHint = a.optString("expected_path_hint"),
                safUri = a.optString("saf_uri").takeIf { it.isNotBlank() && it != "null" },
                cachedPath = a.optString("cached_path").takeIf { it.isNotBlank() && it != "null" },
                proxyPath = a.optString("proxy_path").takeIf { it.isNotBlank() && it != "null" },
                durationMs = a.optLong("duration_ms", 0L),
                width = a.optInt("width", 0),
                height = a.optInt("height", 0)
            )
        }

        val videoClips = mutableListOf<VideoClip>()
        val vArr = root.optJSONArray("video_clips") ?: JSONArray()
        for (i in 0 until vArr.length()) {
            val c = vArr.optJSONObject(i) ?: continue
            val cCrop = c.optJSONObject("crop")
            val srcIn = c.optLong("source_in_ms", 0L)
            val dur = c.optLong("duration_ms", 2000L).coerceAtLeast(100L)
            val speedCurve = mutableListOf<SpeedCurvePoint>()
            val scArr = c.optJSONArray("speed_curve") ?: JSONArray()
            for (j in 0 until scArr.length()) {
                val sp = scArr.optJSONObject(j) ?: continue
                speedCurve += SpeedCurvePoint(
                    fraction = sp.optDouble("f", 0.0).toFloat().coerceIn(0f, 1f),
                    speed = sp.optDouble("s", 1.0).toFloat().coerceIn(0.2f, 6f)
                )
            }
            videoClips += VideoClip(
                id = c.optString("id").ifBlank { UUID.randomUUID().toString() },
                shotId = c.optString("shot_id", "shot_${i + 1}"),
                shotType = c.optString("shot_type", "moving"),
                assetId = c.optString("asset_id"),
                sourceInMs = srcIn,
                sourceOutMs = c.optLong("source_out_ms", srcIn + dur),
                timelineStartMs = c.optLong("timeline_start_ms", 0L),
                durationMs = dur,
                speed = c.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 4.0f),
                speedCurve = speedCurve,
                mirror = c.optBoolean("mirror", false),
                isReversed = c.optBoolean("is_reversed", false),
                isFrozen = c.optBoolean("is_frozen", false),
                isPip = c.optBoolean("is_pip", false),
                pipZOrder = c.optInt("pip_z_order", 0),
                muteOriginalAudio = c.optBoolean("mute_original_audio", false),
                enhanceQuality = c.optBoolean("enhance_quality", false),
                reduceVideoNoise = c.optBoolean("reduce_video_noise", false),
                stabilize = c.optBoolean("stabilize", false),
                filter = runCatching { ColorFilterPreset.valueOf(c.optString("filter")) }.getOrDefault(ColorFilterPreset.NONE),
                effect = runCatching { VideoEffectPreset.valueOf(c.optString("effect")) }.getOrDefault(VideoEffectPreset.NONE),
                mask = runCatching { MaskPreset.valueOf(c.optString("mask")) }.getOrDefault(MaskPreset.NONE),
                maskInvert = c.optBoolean("mask_invert", false),
                maskFeather = c.optDouble("mask_feather", 0.0).toFloat(),
                chromaKeyEnabled = c.optBoolean("chroma_key_enabled", false),
                chromaKeyColorHex = c.optString("chroma_key_color_hex", "#00FF00"),
                chromaKeySimilarity = c.optDouble("chroma_key_similarity", 0.25).toFloat(),
                chromaKeySmoothness = c.optDouble("chroma_key_smoothness", 0.1).toFloat(),
                blendMode = runCatching { BlendModePreset.valueOf(c.optString("blend_mode")) }.getOrDefault(BlendModePreset.NORMAL),
                animation = runCatching { AnimationPreset.valueOf(c.optString("animation")) }.getOrDefault(AnimationPreset.NONE),
                animationOut = runCatching { AnimationPreset.valueOf(c.optString("animation_out")) }.getOrDefault(AnimationPreset.NONE),
                animationCombo = runCatching { AnimationPreset.valueOf(c.optString("animation_combo")) }.getOrDefault(AnimationPreset.NONE),
                easing = runCatching { EasingPreset.valueOf(c.optString("easing")) }.getOrDefault(EasingPreset.EASE_IN_OUT),
                customBezier = SampleSheetImporter.parseBezier(c.optJSONObject("custom_bezier")),
                transition = runCatching { TransitionType.valueOf(c.optString("transition")) }.getOrDefault(TransitionType.NONE),
                transitionDurationMs = c.optLong("transition_duration_ms", 280L),
                crop = CropSpec(
                    top = cCrop?.optDouble("top", 0.0)?.toFloat() ?: 0f,
                    bottom = cCrop?.optDouble("bottom", 0.0)?.toFloat() ?: 0f,
                    left = cCrop?.optDouble("left", 0.0)?.toFloat() ?: 0f,
                    right = cCrop?.optDouble("right", 0.0)?.toFloat() ?: 0f
                ),
                posX = c.optDouble("pos_x", 0.0).toFloat(),
                posY = c.optDouble("pos_y", 0.0).toFloat(),
                scale = c.optDouble("scale", 1.0).toFloat(),
                zoomEndScale = c.optDouble("zoom_end_scale", 1.0).toFloat(),
                motionMode = c.optString("motion_mode", "center"),
                rotation = c.optDouble("rotation", 0.0).toFloat(),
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
                hslHue = c.optDouble("hsl_hue", 0.0).toFloat(),
                hslSat = c.optDouble("hsl_sat", 0.0).toFloat(),
                hslLum = c.optDouble("hsl_lum", 0.0).toFloat(),
                lutAssetId = c.optString("lut_asset_id").takeIf { it.isNotBlank() && it != "null" },
                shadowGlow = c.optDouble("shadow_glow", 0.0).toFloat(),
                shadowColorHex = c.optString("shadow_color_hex", "#00D2FF"),
                keyframes = SampleSheetImporter.parseKeyframeArray(c.optJSONArray("keyframes")),
                voNote = c.optString("vo_note", "")
            )
        }

        val overlayClips = mutableListOf<OverlayClip>()
        val ovArr = root.optJSONArray("overlay_clips") ?: JSONArray()
        for (i in 0 until ovArr.length()) {
            val o = ovArr.optJSONObject(i) ?: continue
            overlayClips += OverlayClip(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                kind = o.optString("kind", "lower_third"),
                label = o.optString("label"),
                category = o.optString("category"),
                title = o.optString("title"),
                subtitle = o.optString("subtitle"),
                assetId = o.optString("asset_id").takeIf { it.isNotBlank() && it != "null" },
                expectedFileName = o.optString("expected_file_name"),
                startMs = o.optLong("start_ms", 0L),
                durationMs = o.optLong("duration_ms", 2000L).coerceAtLeast(100L),
                posX = o.optDouble("pos_x", 0.04).toFloat(),
                posY = o.optDouble("pos_y", 0.66).toFloat(),
                scale = o.optDouble("scale", 1.0).toFloat(),
                rotation = o.optDouble("rotation", 0.0).toFloat(),
                opacity = o.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                blendMode = runCatching { BlendModePreset.valueOf(o.optString("blend_mode")) }.getOrDefault(BlendModePreset.NORMAL),
                shadowGlow = o.optDouble("shadow_glow", 0.0).toFloat(),
                shadowColorHex = o.optString("shadow_color_hex", "#000000"),
                animation = runCatching { AnimationPreset.valueOf(o.optString("animation")) }.getOrDefault(AnimationPreset.FADE_IN),
                fadeInMs = o.optLong("fade_in_ms", 280L),
                fadeOutMs = o.optLong("fade_out_ms", 280L),
                keyframes = SampleSheetImporter.parseKeyframeArray(o.optJSONArray("keyframes"))
            )
        }

        val textClips = mutableListOf<TextClip>()
        val txArr = root.optJSONArray("text_clips") ?: JSONArray()
        for (i in 0 until txArr.length()) {
            val t = txArr.optJSONObject(i) ?: continue
            textClips += TextClip(
                id = t.optString("id").ifBlank { UUID.randomUUID().toString() },
                text = t.optString("text"),
                startMs = t.optLong("start_ms", 0L),
                durationMs = t.optLong("duration_ms", 2500L).coerceAtLeast(100L),
                fontFamily = t.optString("font_family", "Hind Siliguri"),
                fontSizeSp = t.optDouble("font_size_sp", 20.0).toFloat(),
                bold = t.optBoolean("bold", true),
                colorHex = t.optString("color_hex", "#FFFFFF"),
                strokeWidth = t.optDouble("stroke_width", 2.0).toFloat(),
                strokeColorHex = t.optString("stroke_color_hex", "#000000"),
                shadowRadius = t.optDouble("shadow_radius", 3.0).toFloat(),
                shadowColorHex = t.optString("shadow_color_hex", "#000000"),
                boxColorHex = t.optString("box_color_hex", "#000000"),
                bgAlpha = t.optDouble("bg_alpha", 0.58).toFloat().coerceIn(0f, 1f),
                safeZoneWrap = t.optBoolean("safe_zone_wrap", true),
                assStyleName = t.optString("ass_style_name", "Default"),
                posX = t.optDouble("pos_x", 0.0).toFloat(),
                posY = t.optDouble("pos_y", 0.80).toFloat(),
                scale = t.optDouble("scale", 1.0).toFloat(),
                animation = runCatching { AnimationPreset.valueOf(t.optString("animation")) }.getOrDefault(AnimationPreset.FADE_IN)
            )
        }

        val effectLayerClips = mutableListOf<EffectLayerClip>()
        val elArr = root.optJSONArray("effect_layer_clips") ?: JSONArray()
        for (i in 0 until elArr.length()) {
            val e = elArr.optJSONObject(i) ?: continue
            effectLayerClips += EffectLayerClip(
                id = e.optString("id").ifBlank { UUID.randomUUID().toString() },
                label = e.optString("label", "Adjustment"),
                startMs = e.optLong("start_ms", 0L),
                durationMs = e.optLong("duration_ms", 3000L).coerceAtLeast(100L),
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
                lutAssetId = e.optString("lut_asset_id").takeIf { it.isNotBlank() && it != "null" }
            )
        }

        val audioClips = mutableListOf<AudioClip>()
        val auArr = root.optJSONArray("audio_clips") ?: JSONArray()
        for (i in 0 until auArr.length()) {
            val a = auArr.optJSONObject(i) ?: continue
            val volKfs = mutableListOf<AudioVolumeKeyframe>()
            val vkArr = a.optJSONArray("volume_keyframes") ?: JSONArray()
            for (k in 0 until vkArr.length()) {
                val jo = vkArr.optJSONObject(k) ?: continue
                volKfs += AudioVolumeKeyframe(
                    timeOffsetMs = jo.optLong("t", 0L).coerceAtLeast(0L),
                    volume = jo.optDouble("v", 1.0).toFloat().coerceIn(0f, 2f),
                    easing = runCatching { EasingPreset.valueOf(jo.optString("e", "EASE_IN_OUT")) }.getOrDefault(EasingPreset.EASE_IN_OUT),
                    customBezier = SampleSheetImporter.parseBezier(jo.optJSONObject("bz"))
                )
            }
            audioClips += AudioClip(
                id = a.optString("id").ifBlank { UUID.randomUUID().toString() },
                trackType = a.optString("track_type", "vo"),
                lane = a.optInt("lane", 0),
                label = a.optString("label"),
                assetId = a.optString("asset_id"),
                startMs = a.optLong("start_ms", 0L),
                durationMs = a.optLong("duration_ms", 1000L).coerceAtLeast(100L),
                sourceInMs = a.optLong("source_in_ms", 0L),
                volume = a.optDouble("volume", 1.0).toFloat().coerceIn(0f, 2f),
                pan = a.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f),
                pitchLock = a.optBoolean("pitch_lock", true),
                muted = a.optBoolean("muted", false),
                autoDuck = a.optBoolean("auto_duck", false),
                noiseReduce = a.optBoolean("noise_reduce", false),
                enhanceVoice = a.optBoolean("enhance_voice", false),
                audioEffect = runCatching { AudioEffectPreset.valueOf(a.optString("effect")) }.getOrDefault(AudioEffectPreset.NONE),
                speed = a.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 4.0f),
                fadeInMs = a.optLong("fade_in_ms", 0L),
                fadeOutMs = a.optLong("fade_out_ms", 0L),
                volumeKeyframes = volKfs.sortedBy { it.timeOffsetMs }
            )
        }

        val markers = mutableListOf<TimelineMarker>()
        val mkArr = root.optJSONArray("markers") ?: JSONArray()
        for (i in 0 until mkArr.length()) {
            val m = mkArr.optJSONObject(i) ?: continue
            markers += TimelineMarker(
                id = m.optString("id").ifBlank { UUID.randomUUID().toString() },
                timeMs = m.optLong("time_ms", 0L),
                label = m.optString("label", "Beat"),
                colorHex = m.optString("color_hex", "#F5C542")
            )
        }

        return ProjectDocument(
            id = root.optString("id", UUID.randomUUID().toString()),
            config = config,
            assets = assets,
            videoClips = videoClips,
            overlayClips = overlayClips,
            textClips = textClips,
            effectLayerClips = effectLayerClips,
            audioClips = SampleSheetImporter.assignAudioLanes(audioClips),
            markers = markers.sortedBy { it.timeMs },
            importedFromJson = root.optBoolean("imported_from_json", false),
            updatedAtMs = root.optLong("updated_at_ms", System.currentTimeMillis())
        )
    }

    /**
     * Unified API 26–36 Downloads/DonghuaCut writer.
     */
    fun saveTextToDownloads(context: Context, fileName: String, mimeType: String, content: String): String? {
        return runCatching {
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DonghuaCut")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out -> out.write(bytes) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Downloads/DonghuaCut/$fileName"
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DonghuaCut").apply { mkdirs() }
                val outFile = File(dir, fileName)
                outFile.writeBytes(bytes)
                outFile.absolutePath
            }
        }.getOrNull()
    }

    fun saveDraftToDownloads(context: Context, project: ProjectDocument): String? {
        val safe = project.config.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "Project" }
        return saveTextToDownloads(context, "${safe}_draft.dcs.json", "application/json", toJson(project))
    }

    fun saveSampleSheetToDownloads(context: Context, project: ProjectDocument): String? {
        val safe = project.config.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "Project" }
        return saveTextToDownloads(context, "${safe}_sample-sheet.json", "application/json", SampleSheetImporter.exportSampleSheetJson(project))
    }
}
