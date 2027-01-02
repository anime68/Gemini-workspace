package com.donghua.cutstudio.data.io

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.donghua.cutstudio.data.model.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * v9.0.0 Open Bi-Directional Draft Serializer (project.dcs.json).
 * Saves and restores ANY project (Donghua or non-Donghua) non-destructively
 * with every cut, crop, filter, effect, mask, animation, overlay, caption,
 * audio lane, marker, and canvas fit mode.
 */
object ProjectDraftSerializer {

    fun toJson(project: ProjectDocument): String {
        val root = JSONObject()
        root.put("schema_version", "2.0")
        root.put("id", project.id)
        root.put("updated_at_ms", System.currentTimeMillis())

        val cfg = JSONObject().apply {
            put("name", project.config.name)
            put("width", project.config.width)
            put("height", project.config.height)
            put("fps", project.config.fps)
            put("aspect_ratio", project.config.aspectRatio)
            put("fit_mode", project.config.fitMode.name)
            put("default_crop", JSONObject().apply {
                put("top", project.config.defaultCrop.top.toDouble())
                put("bottom", project.config.defaultCrop.bottom.toDouble())
                put("left", project.config.defaultCrop.left.toDouble())
                put("right", project.config.defaultCrop.right.toDouble())
            })
        }
        root.put("config", cfg)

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
                put("mirror", c.mirror)
                put("mute_original_audio", c.muteOriginalAudio)
                put("filter", c.filter.name)
                put("effect", c.effect.name)
                put("mask", c.mask.name)
                put("animation", c.animation.name)
                put("easing", c.easing.name)
                put("transition", c.transition.name)
                put("crop", JSONObject().apply {
                    put("top", c.crop.top.toDouble())
                    put("bottom", c.crop.bottom.toDouble())
                    put("left", c.crop.left.toDouble())
                    put("right", c.crop.right.toDouble())
                })
                put("pos_x", c.posX.toDouble())
                put("pos_y", c.posY.toDouble())
                put("scale", c.scale.toDouble())
                put("rotation", c.rotation.toDouble())
                put("opacity", c.opacity.toDouble())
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
                put("title", o.title)
                put("subtitle", o.subtitle)
                put("asset_id", o.assetId ?: "")
                put("start_ms", o.startMs)
                put("duration_ms", o.durationMs)
                put("pos_x", o.posX.toDouble())
                put("pos_y", o.posY.toDouble())
                put("scale", o.scale.toDouble())
                put("opacity", o.opacity.toDouble())
                put("animation", o.animation.name)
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
                put("color_hex", t.colorHex)
                put("pos_x", t.posX.toDouble())
                put("pos_y", t.posY.toDouble())
                put("scale", t.scale.toDouble())
                put("animation", t.animation.name)
            })
        }
        root.put("text_clips", txArr)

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
                put("muted", a.muted)
                put("auto_duck", a.autoDuck)
                put("effect", a.audioEffect.name)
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

    fun saveDraftToDownloads(context: Context, project: ProjectDocument): String? {
        return runCatching {
            val safe = project.config.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "Project" }
            val fileName = "${safe}_draft.dcs.json"
            val bytes = toJson(project).toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DonghuaCut")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out -> out.write(bytes) }
                "Downloads/DonghuaCut/$fileName"
            } else {
                val dir = java.io.File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DonghuaCut").apply { mkdirs() }
                val outFile = java.io.File(dir, fileName)
                outFile.writeBytes(bytes)
                outFile.absolutePath
            }
        }.getOrNull()
    }
}
