package com.donghua.cutstudio.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.donghua.cutstudio.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * v10.0.0 Production FFmpegKit 8.1.9 Full GPL Rendering Engine.
 * Fixes & Upgrades:
 * - AtomicLong session tracking & thread-safe cancelActiveRender()
 * - Restored when(clip.rotation) header & 16-aligned MediaCodec dimensions
 * - Proper ASS subtitle escaping (backslashes, braces, commas, colons, quotes)
 * - Guarded dynamic volume interpolation denominator + stereo pan + pitch-lock
 * - Safe sidechaincompress auto-ducking with apad + amix=duration=first + loudnorm=-14 LUFS
 * - Atomic segment cache (.tmp -> rename) with SHA-256 keys & disk-space preflight
 * - PiP video compositing, chroma key, .cube 3D LUT, adjustment layer, custom Bézier easing
 * - Guaranteed temp cleanup in finally{}
 */
object FFmpegEngine {
    private const val TAG = "FFmpegEngine"
    private const val SEG_CACHE_DIR = "seg_cache_v10"

    private val activeSessionId = AtomicLong(-1L)
    private val cancelRequested = AtomicBoolean(false)

    fun cancelActiveRender() {
        cancelRequested.set(true)
        val sid = activeSessionId.getAndSet(-1L)
        if (sid > 0L) {
            FFmpegKit.cancel(sid)
        } else {
            FFmpegKit.cancel()
        }
    }

    fun probeDurationMs(context: Context, safUriString: String): Triple<Long, Int, Int> {
        return runCatching {
            val uri = Uri.parse(safUriString)
            val param = if (safUriString.startsWith("file://")) {
                uri.path ?: Uri.decode(safUriString.removePrefix("file://"))
            } else {
                FFmpegKitConfig.getSafParameterForRead(context, uri)
            } ?: return Triple(0L, 0, 0)
            val info = FFprobeKit.getMediaInformation(param)?.mediaInformation ?: return Triple(0L, 0, 0)
            val durMs = ((info.duration?.toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
            val vStream = info.streams?.firstOrNull { it.type == "video" }
            Triple(durMs, vStream?.width?.toInt() ?: 0, vStream?.height?.toInt() ?: 0)
        }.getOrDefault(Triple(0L, 0, 0))
    }

    private fun align16(v: Int): Int = ((v.coerceAtLeast(16) + 8) / 16) * 16

    private fun clipCacheKey(
        clip: VideoClip,
        asset: MediaAsset,
        outW: Int,
        outH: Int,
        fps: Int,
        codec: ExportCodec,
        bitrate: Int,
        fitMode: CanvasFitMode,
        lutHash: String
    ): String {
        val raw = buildString {
            append("v10|").append(fitMode).append('|').append(clip.muteOriginalAudio)
            append('|').append(clip.id).append('|').append(clip.shotType)
            append('|').append(clip.sourceInMs).append('|').append(clip.sourceOutMs)
            append('|').append(clip.durationMs).append('|').append(clip.speed)
            append('|').append(clip.speedCurve).append('|').append(clip.mirror)
            append('|').append(clip.isReversed).append('|').append(clip.crop)
            append('|').append(clip.rotation).append('|').append(clip.filter)
            append('|').append(clip.brightness).append('|').append(clip.contrast)
            append('|').append(clip.saturation).append('|').append(clip.exposure)
            append('|').append(clip.highlights).append('|').append(clip.shadows)
            append('|').append(clip.temperature).append('|').append(clip.tint)
            append('|').append(clip.brilliance).append('|').append(clip.sharpen)
            append('|').append(clip.clarity).append('|').append(clip.whites)
            append('|').append(clip.blacks).append('|').append(clip.hue)
            append('|').append(clip.fade).append('|').append(clip.vignette)
            append('|').append(clip.grain).append('|').append(clip.hslHue)
            append('|').append(clip.hslSat).append('|').append(clip.hslLum)
            append('|').append(clip.effect).append('|').append(clip.mask)
            append('|').append(clip.maskInvert).append('|').append(clip.maskFeather)
            append('|').append(clip.chromaKeyEnabled).append('|').append(clip.chromaKeyColorHex)
            append('|').append(clip.animation).append('|').append(clip.animationOut)
            append('|').append(clip.easing).append('|').append(clip.customBezier)
            append('|').append(clip.keyframes).append('|').append(asset.rawExportUri)
            append('|').append(lutHash).append('|').append(outW).append('x').append(outH)
            append('|').append(fps).append('|').append(codec).append('|').append(bitrate)
        }
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun hasAudioStream(inputPath: String): Boolean {
        return runCatching {
            val info = FFprobeKit.getMediaInformation(inputPath)?.mediaInformation ?: return false
            info.streams?.any { it.type == "audio" } == true
        }.getOrDefault(false)
    }

    fun freeDiskMb(context: Context): Long {
        return runCatching {
            val stat = StatFs(context.cacheDir.absolutePath)
            stat.availableBytes / (1024L * 1024L)
        }.getOrDefault(0L)
    }

    fun clearSegmentCache(context: Context): Long {
        val dir = File(context.cacheDir, SEG_CACHE_DIR)
        if (!dir.exists()) return 0L
        val sz = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        runCatching { dir.deleteRecursively() }
        return sz
    }

    fun runPreflight(
        project: ProjectDocument,
        context: Context? = null,
        bitrateMbps: Int = 10
    ): PreflightReport {
        val mainClips = project.mainVideoClips
        val unlinkedVideos = project.videoClips.count { c -> project.assetById(c.assetId)?.isLinked != true }
        val unlinkedOverlays = project.overlayClips.count { o -> o.assetId != null && project.assetById(o.assetId)?.isLinked != true }
        val unlinkedAudios = project.audioClips.count { a -> !a.muted && project.assetById(a.assetId)?.isLinked != true }
        val durSec = (project.totalDurationMs / 1000.0).coerceAtLeast(1.0)
        // Rough estimate: final output + working concat copy (~2.2x bitrate)
        val estimatedMb = (((bitrateMbps.coerceIn(2, 60) * 1024.0 * 1024.0 / 8.0) * durSec * 2.2) / (1024.0 * 1024.0)).toLong().coerceAtLeast(50L)
        val freeMb = context?.let { freeDiskMb(it) } ?: 0L
        val warnings = mutableListOf<String>()

        if (mainClips.isEmpty()) warnings += "Main video timeline has no clips."
        if (unlinkedVideos > 0) warnings += "$unlinkedVideos video clip(s) are unlinked — open Relink first."
        if (unlinkedOverlays > 0) warnings += "$unlinkedOverlays overlay card PNG(s) are unlinked (will be skipped)."
        if (unlinkedAudios > 0) warnings += "$unlinkedAudios audio clip(s) are unlinked (will be skipped)."
        if (freeMb in 1 until (estimatedMb + 250L)) {
            warnings += "Low storage: ${freeMb} MB free, ~${estimatedMb + 250L} MB recommended."
        }
        val revCount = project.videoClips.count { it.isReversed }
        if (revCount > 0) warnings += "$revCount reversed clip(s) use chunked processing."
        val missingFonts = context?.let { FontManager.missingFonts(it) } ?: emptyList()
        if (missingFonts.isNotEmpty() && project.textClips.isNotEmpty()) {
            warnings += "Missing bundled Bengali font(s): ${missingFonts.joinToString(", ")}"
        }
        return PreflightReport(
            unlinkedVideoCount = unlinkedVideos,
            unlinkedOverlayCount = unlinkedOverlays,
            unlinkedAudioCount = unlinkedAudios,
            totalDurationMs = project.totalDurationMs,
            fontsReady = missingFonts.isEmpty(),
            freeDiskMb = freeMb,
            estimatedExportMb = estimatedMb,
            warnings = warnings
        )
    }

    private fun resolveRawInput(context: Context, asset: MediaAsset): String? {
        asset.cachedPath?.let { p -> if (File(p).exists()) return p }
        val uriStr = asset.safUri ?: return null
        if (uriStr.startsWith("file://")) {
            val decoded = Uri.parse(uriStr).path ?: Uri.decode(uriStr.removePrefix("file://"))
            if (File(decoded).exists()) return decoded
        }
        return runCatching { FFmpegKitConfig.getSafParameterForRead(context, Uri.parse(uriStr)) }.getOrNull()
    }

    private fun copyUriToCacheIfNeeded(context: Context, asset: MediaAsset, workDir: File, ext: String): File? {
        asset.cachedPath?.let { p -> File(p).takeIf { it.exists() && it.length() > 0L }?.let { return it } }
        val uriStr = asset.safUri ?: return null
        val target = File(workDir, "asset_${asset.id.take(12)}.$ext")
        if (target.exists() && target.length() > 0L) return target
        return runCatching {
            if (uriStr.startsWith("file://")) {
                val decoded = Uri.parse(uriStr).path ?: Uri.decode(uriStr.removePrefix("file://"))
                File(decoded).copyTo(target, overwrite = true)
            } else {
                context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { input ->
                    target.outputStream().use { out -> input.copyTo(out) }
                }
            }
            target.takeIf { it.exists() && it.length() > 0L }
        }.onFailure { err ->
            Log.w(TAG, "copyUriToCacheIfNeeded failed for ${asset.expectedName}: ${err.message}")
        }.getOrNull()
    }

    private fun encoderArgs(codec: ExportCodec, bitrateMbps: Int, fps: Int = 25): List<String> {
        val br = bitrateMbps.coerceIn(2, 60)
        val gop = (fps * 2).coerceIn(24, 120).toString()
        return when (codec) {
            ExportCodec.HW_H264 -> listOf(
                "-c:v", "h264_mediacodec",
                "-b:v", "${maxOf(br, 10)}M",
                "-g", gop,
                "-pix_fmt", "nv12"
            )
            ExportCodec.FAST_X264 -> listOf(
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "22",
                "-g", gop, "-maxrate", "${br}M", "-bufsize", "${br * 2}M", "-pix_fmt", "yuv420p"
            )
            ExportCodec.HQ_X264 -> listOf(
                "-c:v", "libx264", "-preset", "fast", "-crf", "18",
                "-g", gop, "-maxrate", "${br}M", "-bufsize", "${br * 2}M", "-pix_fmt", "yuv420p"
            )
            ExportCodec.COMPACT_H265 -> listOf(
                "-c:v", "libx265", "-preset", "veryfast", "-crf", "24",
                "-g", gop, "-maxrate", "${br}M", "-bufsize", "${br * 2}M", "-pix_fmt", "yuv420p"
            )
        }
    }

    private fun fmtSec(ms: Long): String = String.format(Locale.US, "%.3f", ms / 1000.0)

    private fun fmtAssTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val h = safe / 3600000L
        val m = (safe % 3600000L) / 60000L
        val s = (safe % 60000L) / 1000L
        val cs = (safe % 1000L) / 10L
        return String.format(Locale.US, "%d:%02d:%02d.%02d", h, m, s, cs)
    }

    /**
     * Converts #RRGGBB hex + alpha [0..1] to ASS &HAABBGGRR format (AA=00 opaque, FF transparent).
     */
    private fun hexToAssColor(hex: String, alpha01: Float = 1.0f): String {
        val clean = hex.removePrefix("#").trim()
        val rgb = if (clean.length == 6) clean else "FFFFFF"
        val r = rgb.substring(0, 2)
        val g = rgb.substring(2, 4)
        val b = rgb.substring(4, 6)
        val aa = ((1f - alpha01.coerceIn(0f, 1f)) * 255f).toInt().coerceIn(0, 255)
        return String.format(Locale.US, "&H%02X%s%s%s", aa, b, g, r)
    }

    /**
     * Escapes FFmpeg filter option path values safely (backslashes, colons, single quotes, commas).
     */
    private fun escapeFilterPath(path: String): String =
        path.replace("\\", "/")
            .replace(":", "\\:")
            .replace("'", "'\\''")
            .replace(",", "\\,")

    /**
     * Escapes ASS dialogue text safely so commas, backslashes, braces, and newlines never break libass.
     */
    private fun escapeAssText(text: String, safeZoneWrap: Boolean): String {
        var cleaned = text
            .replace("\\", "\\\\")
            .replace("\r\n", "\n")
            .replace("{", "&#123;")
            .replace("}", "&#125;")
            .replace(",", "\u201A") // visually identical safe comma inside ASS Dialogue line
            .replace("&#123;", "(")
            .replace("&#125;", ")")
        if (safeZoneWrap && cleaned.length > 34 && !cleaned.contains("\n")) {
            val words = cleaned.split(" ")
            val lines = mutableListOf<String>()
            val cur = StringBuilder()
            for (w in words) {
                if (cur.length + w.length + 1 > 34 && cur.isNotEmpty()) {
                    lines += cur.toString()
                    cur.clear()
                }
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(w)
            }
            if (cur.isNotEmpty()) lines += cur.toString()
            cleaned = lines.joinToString("\n")
        }
        return cleaned.replace("\n", "\\N")
    }

    fun buildAssFile(project: ProjectDocument, outW: Int, outH: Int, workDir: File): File? {
        if (project.textClips.isEmpty()) return null
        val assFile = File(workDir, "captions_utf8.ass")
        val sb = StringBuilder()
        sb.appendLine("[Script Info]")
        sb.appendLine("ScriptType: v4.00+")
        sb.appendLine("PlayResX: $outW")
        sb.appendLine("PlayResY: $outH")
        sb.appendLine("WrapStyle: 0")
        sb.appendLine("ScaledBorderAndShadow: yes")
        sb.appendLine()
        sb.appendLine("[V4+ Styles]")
        sb.appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
        val baseFontSize = (outH * 0.044f).toInt().coerceIn(22, 120)
        val marginH = (outW * 0.06f).toInt().coerceAtLeast(32)
        val marginV = (outH * 0.06f).toInt().coerceAtLeast(32)
        sb.appendLine("Style: HindSiliguri,Hind Siliguri,$baseFontSize,&H00FFFFFF,&H000000FF,&H00000000,&H99000000,-1,0,0,0,100,100,0,0,3,2,1,2,$marginH,$marginH,$marginV,1")
        sb.appendLine("Style: NotoBengali,Noto Sans Bengali,$baseFontSize,&H00FFFFFF,&H000000FF,&H00000000,&H99000000,-1,0,0,0,100,100,0,0,3,2,1,2,$marginH,$marginH,$marginV,1")
        sb.appendLine()
        sb.appendLine("[Events]")
        sb.appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
        project.textClips.sortedBy { it.startMs }.forEach { tc ->
            val st = fmtAssTime(tc.startMs)
            val en = fmtAssTime(tc.startMs + tc.durationMs)
            val safeText = escapeAssText(tc.text, tc.safeZoneWrap)
            val posX = ((0.5f + tc.posX).coerceIn(0.06f, 0.94f) * outW).toInt()
            val posY = (tc.posY.coerceIn(0.08f, 0.94f) * outH).toInt()
            val styleName = if (tc.fontFamily.contains("Noto", ignoreCase = true)) "NotoBengali" else "HindSiliguri"
            val priCol = hexToAssColor(tc.colorHex, 1f)
            val outCol = hexToAssColor(tc.strokeColorHex, 1f)
            val backCol = hexToAssColor(tc.boxColorHex, tc.bgAlpha)
            val bord = tc.strokeWidth.coerceIn(0f, 8f)
            val shad = tc.shadowRadius.coerceIn(0f, 8f)
            val fs = (baseFontSize * (tc.fontSizeSp / 20f).coerceIn(0.6f, 2.5f) * tc.scale.coerceIn(0.5f, 3f)).toInt()
            val boldTag = if (tc.bold) "\\b1" else "\\b0"
            val override = String.format(
                Locale.US,
                "{\\pos(%d,%d)%s\\fs%d\\1c%s\\3c%s\\4c%s\\bord%.1f\\shad%.1f}",
                posX, posY, boldTag, fs, priCol, outCol, backCol, bord, shad
            )
            sb.appendLine("Dialogue: 0,$st,$en,$styleName,,0,0,0,,$override$safeText")
        }
        assFile.writeText(sb.toString(), Charsets.UTF_8)
        return assFile
    }

    private fun buildAtempoChain(speed: Float): String {
        var s = speed.coerceIn(0.25f, 4.0f)
        val parts = mutableListOf<String>()
        while (s > 2.0f) {
            parts += "atempo=2.0"
            s /= 2.0f
        }
        while (s < 0.5f) {
            parts += "atempo=0.5"
            s /= 0.5f
        }
        if (abs(s - 1.0f) > 0.01f) {
            parts += String.format(Locale.US, "atempo=%.3f", s)
        }
        return parts.joinToString(",")
    }

    private fun buildAudioDspChain(au: AudioClip): String {
        val chain = mutableListOf<String>()
        if (au.noiseReduce) chain += "afftdn=nf=-25"
        if (au.enhanceVoice || au.audioEffect == AudioEffectPreset.ENHANCE_VOICE) {
            chain += "highpass=f=85,equalizer=f=2800:width_type=h:width=1000:g=3.5,acompressor=threshold=-18dB:ratio=3:attack=8:release=120"
        }
        when (au.audioEffect) {
            AudioEffectPreset.DEEP -> chain += "equalizer=f=110:width_type=h:width=80:g=6"
            AudioEffectPreset.BRIGHT -> chain += "equalizer=f=4200:width_type=h:width=1200:g=4.5"
            AudioEffectPreset.ECHO -> chain += "aecho=0.8:0.82:350:0.35"
            AudioEffectPreset.RADIO -> chain += "highpass=f=350,lowpass=f=3200"
            else -> Unit
        }
        if (au.pitchLock) {
            val tempo = buildAtempoChain(au.speed)
            if (tempo.isNotBlank()) chain += tempo
        } else if (abs(au.speed - 1.0f) > 0.01f) {
            val sp = au.speed.coerceIn(0.25f, 4.0f)
            chain += String.format(Locale.US, "asetrate=%.0f,aresample=48000", 48000f * sp)
        }
        if (abs(au.pan) > 0.02f) {
            val p = au.pan.coerceIn(-1f, 1f)
            val lGain = (1f - p.coerceAtLeast(0f)).coerceIn(0f, 1f)
            val rGain = (1f + p.coerceAtMost(0f)).coerceIn(0f, 1f)
            chain += String.format(Locale.US, "pan=stereo|c0=%.3f*c0|c1=%.3f*c1", lGain, rGain)
        }
        if (au.volumeKeyframes.size >= 2) {
            val sorted = au.volumeKeyframes.sortedBy { it.timeOffsetMs }
            val exprParts = mutableListOf<String>()
            for (k in 0 until sorted.lastIndex) {
                val p0 = sorted[k]
                val p1 = sorted[k + 1]
                val t0 = p0.timeOffsetMs / 1000.0
                val rawT1 = p1.timeOffsetMs / 1000.0
                val dt = maxOf(0.05, rawT1 - t0) // Guard against zero/negative denominator
                val t1 = t0 + dt
                val v0 = p0.volume.coerceIn(0f, 2f)
                val v1 = p1.volume.coerceIn(0f, 2f)
                exprParts += String.format(
                    Locale.US,
                    "if(between(t,%.3f,%.3f),%.3f+(%.3f)*(t-%.3f)/%.3f,",
                    t0, t1, v0, v1 - v0, t0, dt
                )
            }
            val lastV = String.format(Locale.US, "%.3f", sorted.last().volume.coerceIn(0f, 2f))
            val expr = exprParts.joinToString("") + lastV + ")".repeat(exprParts.size)
            chain += "volume='$expr':eval=frame"
        } else {
            val vol = String.format(Locale.US, "%.3f", au.volume.coerceIn(0f, 2f))
            chain += "volume=$vol"
        }
        if (au.fadeInMs > 50L) chain += "afade=t=in:st=0:d=${fmtSec(au.fadeInMs)}"
        if (au.fadeOutMs > 50L) {
            val foStart = (au.durationMs - au.fadeOutMs).coerceAtLeast(0L)
            chain += "afade=t=out:st=${fmtSec(foStart)}:d=${fmtSec(au.fadeOutMs)}"
        }
        return chain.joinToString(",")
    }

    private fun buildVideoFilter(
        clip: VideoClip,
        outW: Int,
        outH: Int,
        fps: Int,
        fitMode: CanvasFitMode = CanvasFitMode.FILL_COVER,
        lutFile: File? = null
    ): String {
        val filters = mutableListOf<String>()

        // Crop %
        val cL = (clip.crop.left / 100f).coerceIn(0f, 0.45f)
        val cR = (clip.crop.right / 100f).coerceIn(0f, 0.45f)
        val cT = (clip.crop.top / 100f).coerceIn(0f, 0.45f)
        val cB = (clip.crop.bottom / 100f).coerceIn(0f, 0.45f)
        if (cL > 0.001f || cR > 0.001f || cT > 0.001f || cB > 0.001f) {
            filters += String.format(
                Locale.US,
                "crop=iw*%.4f:ih*%.4f:iw*%.4f:ih*%.4f",
                (1f - cL - cR).coerceAtLeast(0.1f),
                (1f - cT - cB).coerceAtLeast(0.1f),
                cL, cT
            )
        }

        // Mirror & Reverse
        if (clip.mirror) filters += "hflip"
        if (clip.isReversed && clip.shotType != "still") filters += "reverse"

        // Rotation (restored explicit when header)
        when (clip.rotation.toInt() % 360) {
            90, -270 -> filters += "transpose=1"
            180, -180 -> filters += "hflip,vflip"
            270, -90 -> filters += "transpose=2"
        }

        // Speed
        if (clip.shotType != "still" && abs(clip.speed - 1.0f) > 0.01f) {
            filters += String.format(Locale.US, "setpts=%.4f*PTS", 1.0f / clip.speed.coerceIn(0.25f, 4.0f))
        }

        // Canvas fit mode
        when (fitMode) {
            CanvasFitMode.FILL_COVER -> {
                filters += "scale=$outW:$outH:force_original_aspect_ratio=increase"
                filters += "crop=$outW:$outH"
            }
            CanvasFitMode.FIT_BLACK -> {
                filters += "scale=$outW:$outH:force_original_aspect_ratio=decrease"
                filters += "pad=$outW:$outH:(ow-iw)/2:(oh-ih)/2:color=black"
            }
            CanvasFitMode.BLUR_BG_FRAME -> {
                val sq = (minOf(outW, outH) * 0.86f).toInt().let { if (it % 2 == 0) it else it - 1 }
                val bd = sq + 8
                filters += "split[v8bg][v8fg];[v8bg]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,boxblur=18:3,eq=brightness=-0.10:saturation=1.15[v8bgs];[v8fg]crop=min(iw\\,ih):min(iw\\,ih):(iw-min(iw\\,ih))/2:(ih-min(iw\\,ih))/2,scale=$sq:$sq,pad=$bd:$bd:4:4:color=#22D3EE[v8fgs];[v8bgs][v8fgs]overlay=(W-w)/2:(H-h)/2"
            }
        }

        // All 16 Color Adjust params + HSL + Filter preset
        val br = (clip.brightness + clip.exposure * 0.6f + clip.whites * 0.15f - clip.blacks * 0.15f + clip.hslLum * 0.25f + clip.filter.brightness).coerceIn(-0.5f, 0.5f)
        val ct = (clip.contrast * (1f + clip.brilliance * 0.2f - clip.fade * 0.25f) * clip.filter.contrast).coerceIn(0.4f, 2.2f)
        val sat = (clip.saturation * (1f + clip.hslSat * 0.5f) * clip.filter.saturation).coerceIn(0.0f, 2.5f)
        val gam = (1.0f + clip.shadows * 0.25f - clip.highlights * 0.2f).coerceIn(0.6f, 1.6f)
        if (abs(br) > 0.01f || abs(ct - 1f) > 0.01f || abs(sat - 1f) > 0.01f || abs(gam - 1f) > 0.01f) {
            filters += String.format(Locale.US, "eq=brightness=%.3f:contrast=%.3f:saturation=%.3f:gamma=%.3f", br, ct, sat, gam)
        }
        if (abs(clip.temperature) > 0.02f || abs(clip.tint) > 0.02f) {
            val rs = (clip.temperature * 0.25f).coerceIn(-0.35f, 0.35f)
            val bs = (-clip.temperature * 0.25f).coerceIn(-0.35f, 0.35f)
            val gs = (-clip.tint * 0.20f).coerceIn(-0.30f, 0.30f)
            filters += String.format(Locale.US, "colorbalance=rs=%.3f:gs=%.3f:bs=%.3f", rs, gs, bs)
        }
        val combinedHue = (clip.hue + clip.hslHue).coerceIn(-180f, 180f)
        if (abs(combinedHue) > 1.0f) {
            filters += String.format(Locale.US, "hue=h=%.1f", combinedHue)
        }
        if (lutFile != null && lutFile.exists()) {
            filters += "lut3d=file='${escapeFilterPath(lutFile.absolutePath)}'"
        }
        if (clip.sharpen > 0.02f || clip.clarity > 0.02f || clip.enhanceQuality) {
            val amt = ((clip.sharpen * 1.4f) + (clip.clarity * 0.9f) + if (clip.enhanceQuality) 0.55f else 0f).coerceIn(0.1f, 2.2f)
            filters += String.format(Locale.US, "unsharp=5:5:%.2f:5:5:0.0", amt)
        }
        if (clip.reduceVideoNoise) filters += "hqdn3d=1.5:1.5:6:6"
        if (clip.vignette > 0.02f) {
            val ang = (Math.PI / 6.0) + (clip.vignette.coerceIn(0f, 1f) * Math.PI / 4.0)
            filters += String.format(Locale.US, "vignette=%.3f", ang)
        }
        if (clip.grain > 0.02f) {
            val strength = (clip.grain.coerceIn(0f, 1f) * 18f).toInt().coerceAtLeast(1)
            filters += "noise=alls=$strength:allf=t+u"
        }

        // Video Effect presets
        appendEffectFilter(clip.effect, outW, outH, filters)

        // Chroma key
        if (clip.chromaKeyEnabled) {
            val hex = clip.chromaKeyColorHex.removePrefix("#").ifBlank { "00FF00" }
            val sim = clip.chromaKeySimilarity.coerceIn(0.01f, 1.0f)
            val blend = clip.chromaKeySmoothness.coerceIn(0.0f, 1.0f)
            filters += String.format(Locale.US, "chromakey=0x%s:%.2f:%.2f", hex, sim, blend)
        }

        // Mask presets with feather support
        val featherPx = (18f + clip.maskFeather.coerceIn(0f, 1f) * 60f).toInt()
        when (clip.mask) {
            MaskPreset.FILMSTRIP -> {
                val bar = (outH * 0.12f).toInt()
                filters += "drawbox=x=0:y=0:w=iw:h=$bar:color=black:t=fill,drawbox=x=0:y=ih-$bar:w=iw:h=$bar:color=black:t=fill"
            }
            MaskPreset.LINEAR -> {
                val xOff = (outW * 0.15f).toInt()
                filters += "drawbox=x=0:y=0:w=$xOff:h=ih:color=black@0.85:t=fill,drawbox=x=iw-$xOff:y=0:w=$xOff:h=ih:color=black@0.85:t=fill"
            }
            MaskPreset.RECTANGLE -> {
                val padX = (outW * 0.08f).toInt()
                val padY = (outH * 0.08f).toInt()
                filters += "drawbox=x=0:y=0:w=iw:h=$padY:color=black:t=fill,drawbox=x=0:y=ih-$padY:w=iw:h=$padY:color=black:t=fill,drawbox=x=0:y=0:w=$padX:h=ih:color=black:t=fill,drawbox=x=iw-$padX:y=0:w=$padX:h=ih:color=black:t=fill"
            }
            MaskPreset.CIRCLE -> {
                val invertExpr = if (clip.maskInvert) "1-" else ""
                filters += "format=rgb24,geq=r='r(X,Y)*(${invertExpr}clip((min(W,H)*0.46-hypot(X-W/2,Y-H/2))/$featherPx,0,1))':g='g(X,Y)*(${invertExpr}clip((min(W,H)*0.46-hypot(X-W/2,Y-H/2))/$featherPx,0,1))':b='b(X,Y)*(${invertExpr}clip((min(W,H)*0.46-hypot(X-W/2,Y-H/2))/$featherPx,0,1))',format=yuv420p"
            }
            else -> Unit
        }

        // Animation / Transition Fades
        val durSec = clip.durationMs / 1000.0
        val td = (clip.transitionDurationMs / 1000.0).coerceAtMost(durSec * 0.4)
        if (clip.transition == TransitionType.FADE || clip.transition == TransitionType.DIP_BLACK || clip.animation == AnimationPreset.FADE_IN) {
            filters += String.format(Locale.US, "fade=t=in:st=0:d=%.3f", td)
        }
        if (clip.transition == TransitionType.FADE || clip.transition == TransitionType.DIP_BLACK || clip.animation == AnimationPreset.FADE_OUT || clip.animationOut == AnimationPreset.FADE_OUT) {
            filters += String.format(Locale.US, "fade=t=out:st=%.3f:d=%.3f", (durSec - td).coerceAtLeast(0.0), td)
        }
        if (clip.transition == TransitionType.DIP_WHITE) {
            filters += String.format(Locale.US, "fade=t=in:st=0:d=%.3f:color=white", td)
        }

        // Universal animations for MOVING clips
        if (clip.shotType != "still") {
            val totalFr = maxOf(1, ((clip.durationMs / 1000.0) * fps).toInt())
            val upW = ((outW * 1.2f).toInt()).let { if (it % 2 == 0) it else it + 1 }
            val upH = ((outH * 1.2f).toInt()).let { if (it % 2 == 0) it else it + 1 }
            val movAnim = when (clip.animation) {
                AnimationPreset.ZOOM_IN -> "scale=$upW:$upH,zoompan=z='1.0+0.12*min(1,on/$totalFr)':d=1:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps"
                AnimationPreset.ZOOM_OUT -> "scale=$upW:$upH,zoompan=z='1.12-0.12*min(1,on/$totalFr)':d=1:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps"
                AnimationPreset.FIT_ZOOM -> "scale=$upW:$upH,zoompan=z='1.08-0.08*min(1,on/$totalFr)':d=1:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps"
                AnimationPreset.PULSE -> "scale=$upW:$upH,zoompan=z='1.04+0.04*sin(on*0.25)':d=1:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps"
                AnimationPreset.PAN_LR -> "scale=$upW:$upH,zoompan=z='1.12':d=1:x='(iw-iw/zoom)*min(1,on/$totalFr)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps"
                AnimationPreset.PAN_RL -> "scale=$upW:$upH,zoompan=z='1.12':d=1:x='(iw-iw/zoom)*(1-min(1,on/$totalFr))':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps"
                AnimationPreset.SLIDE_IN_LEFT -> "scale=$upW:$upH,zoompan=z='1.08':d=1:x='(iw-iw/zoom)*max(0,1-on/12)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps"
                AnimationPreset.SLIDE_IN_RIGHT -> "scale=$upW:$upH,zoompan=z='1.08':d=1:x='(iw-iw/zoom)*min(1,on/12)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps"
                else -> null
            }
            if (movAnim != null) filters += movAnim
        }

        filters += "fps=$fps"
        filters += "setsar=1"
        return filters.joinToString(",")
    }

    private fun appendEffectFilter(effect: VideoEffectPreset, outW: Int, outH: Int, filters: MutableList<String>) {
        when (effect) {
            VideoEffectPreset.VIGNETTE -> filters += "vignette=PI/5"
            VideoEffectPreset.SHARPEN -> filters += "unsharp=5:5:0.8:5:5:0.0"
            VideoEffectPreset.SOFT_BLUR -> filters += "gblur=sigma=1.5"
            VideoEffectPreset.CHROMATIC -> filters += "rgbashift=rh=5:bh=-5"
            VideoEffectPreset.MICRO_SHAKE -> filters += "crop=iw-16:ih-16:8+6*sin(t*35):8+6*cos(t*40),scale=$outW:$outH"
            VideoEffectPreset.GLOW_BLOOM -> filters += "split[gl0][gl1];[gl1]gblur=sigma=8,eq=brightness=0.05:saturation=1.25[gl2];[gl0][gl2]blend=all_mode=screen:all_opacity=0.35"
            VideoEffectPreset.BEAT_FLASH -> filters += "eq=brightness='0.28*gt(mod(t,0.55),0.49)':eval=frame"
            VideoEffectPreset.AMV_GLITCH -> filters += "rgbashift=rh=8:bh=-8,crop=iw-16:ih-16:8+6*sin(t*42):8+6*cos(t*38),scale=$outW:$outH,eq=brightness='0.14*gt(mod(t,0.9),0.82)':eval=frame"
            VideoEffectPreset.NEON_BORDER -> filters += "drawbox=x=6:y=6:w=iw-12:h=ih-12:color=#22D3EE@0.92:t=6,drawbox=x=12:y=12:w=iw-24:h=ih-24:color=#EC4899@0.70:t=3"
            VideoEffectPreset.NONE -> Unit
        }
    }

    suspend fun captureFrameToGallery(
        context: Context,
        project: ProjectDocument,
        playheadMs: Long
    ): String? = withContext(Dispatchers.IO) {
        val clip = project.mainVideoClips.firstOrNull { playheadMs in it.timelineStartMs until (it.timelineStartMs + it.durationMs) }
            ?: project.videoClips.firstOrNull() ?: return@withContext null
        val asset = project.assetById(clip.assetId) ?: return@withContext null
        val input = resolveRawInput(context, asset) ?: return@withContext null
        val offset = (playheadMs - clip.timelineStartMs).coerceAtLeast(0L)
        val srcMs = clip.sourceInMs + (offset * clip.speed).toLong()
        val tmp = File(context.cacheDir, "thumb_cap_${System.currentTimeMillis()}.png")
        try {
            val s = FFmpegKit.executeWithArguments(
                arrayOf("-y", "-ss", fmtSec(srcMs), "-i", input, "-frames:v", "1", tmp.absolutePath)
            )
            if (!ReturnCode.isSuccess(s.returnCode) || !tmp.exists()) return@withContext null
            val name = "DonghuaFrame_${System.currentTimeMillis()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DonghuaCut")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
            resolver.openOutputStream(uri)?.use { out -> FileInputStream(tmp).use { inp -> inp.copyTo(out) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            "Pictures/DonghuaCut/$name"
        } catch (e: Exception) {
            Log.e(TAG, "Frame capture failed: ${e.message}", e)
            null
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun runTracked(args: Array<String>): com.arthenica.ffmpegkit.FFmpegSession {
        val session = FFmpegKit.executeWithArguments(args)
        activeSessionId.set(session.sessionId)
        return session
    }

    private fun commitSegment(tmpSeg: File, finalSeg: File): Boolean {
        if (!tmpSeg.exists() || tmpSeg.length() < 1024L) {
            runCatching { tmpSeg.delete() }
            return false
        }
        if (finalSeg.exists()) finalSeg.delete()
        return if (tmpSeg.renameTo(finalSeg)) {
            true
        } else {
            runCatching {
                tmpSeg.copyTo(finalSeg, overwrite = true)
                tmpSeg.delete()
                true
            }.getOrDefault(false)
        }
    }

    suspend fun renderProject(
        context: Context,
        project: ProjectDocument,
        settings: ExportSettings,
        onProgress: (phase: String, progress: Float, detail: String) -> Unit
    ): ExportState = withContext(Dispatchers.IO) {
        cancelRequested.set(false)
        val startTime = System.currentTimeMillis()
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DonghuaCutStudio:RenderLock")
        wakeLock.acquire(60 * 60 * 1000L)

        val workDir = File(context.cacheDir, "render_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val preflight = runPreflight(project, context, settings.bitrateMbps)
            if (!preflight.hasEnoughDisk) {
                return@withContext ExportState.Error(
                    "Insufficient storage (${preflight.freeDiskMb} MB free, ~${preflight.estimatedExportMb + 250L} MB needed)."
                )
            }

            val mainClips = project.mainVideoClips.sortedBy { it.timelineStartMs }
            if (mainClips.isEmpty()) return@withContext ExportState.Error("Main video track has no clips to export.")

            val rawW = if (settings.resolution == ExportResolution.SOURCE) project.config.width else settings.resolution.width
            val rawH = if (settings.resolution == ExportResolution.SOURCE) project.config.height else settings.resolution.height
            val outW = align16(rawW)
            val outH = align16(rawH)
            val fps = settings.fps.coerceIn(15, 60)
            val enc = encoderArgs(settings.codec, settings.bitrateMbps, fps)

            val segCacheDir = File(context.cacheDir, SEG_CACHE_DIR).apply { mkdirs() }
            val segFiles = mutableListOf<File>()
            val tier = DevicePerf.detectTier(context)

            for ((idx, clip) in mainClips.withIndex()) {
                if (cancelRequested.get()) return@withContext ExportState.Cancelled
                val asset = project.assetById(clip.assetId)
                    ?: return@withContext ExportState.Error("Missing asset for ${clip.shotId}.")
                val fitMode = project.config.fitMode
                val lutAssetId = clip.lutAssetId ?: project.config.lutAssetId
                val lutFile = lutAssetId?.let { project.assetById(it) }?.let { copyUriToCacheIfNeeded(context, it, workDir, "cube") }
                val lutHash = lutFile?.absolutePath ?: "none"

                val cacheKey = clipCacheKey(clip, asset, outW, outH, fps, settings.codec, settings.bitrateMbps, fitMode, lutHash)
                val cachedSeg = File(segCacheDir, "seg_$cacheKey.mp4")
                if (cachedSeg.exists() && cachedSeg.length() > 1024L) {
                    segFiles += cachedSeg
                    onProgress("Phase 1/4: Building shots", ((idx + 1f) / mainClips.size) * 0.55f, "Cached ${idx + 1}/${mainClips.size} (${clip.shotId})")
                    continue
                }

                val input = resolveRawInput(context, asset)
                    ?: return@withContext ExportState.Error("Unlinked video for ${clip.shotId}. Open Relink first.")

                val tmpSeg = File(segCacheDir, "seg_${cacheKey}.tmp.mp4")
                val vf = buildVideoFilter(clip, outW, outH, fps, fitMode, lutFile)

                if (clip.shotType == "still") {
                    val stillPng = File(workDir, String.format(Locale.US, "still_%04d.png", idx))
                    val s1 = runTracked(arrayOf("-y", "-ss", fmtSec(clip.sourceInMs), "-i", input, "-frames:v", "1", "-vf", vf, stillPng.absolutePath))
                    if (ReturnCode.isCancel(s1.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                    if (!ReturnCode.isSuccess(s1.returnCode) || !stillPng.exists()) {
                        return@withContext ExportState.Error("Failed extracting still frame ${clip.shotId}")
                    }
                    val totalFrames = ((clip.durationMs / 1000.0) * fps).toInt().coerceAtLeast(1)
                    val isPortrait = outH > outW
                    val upscale = tier.zoompanUpscale
                    val upscaleW = if (isPortrait) -2 else minOf(outW * upscale, 5120)
                    val upscaleH = if (isPortrait) minOf(outH * upscale, 5120) else -2
                    val nMinus1 = maxOf(1, totalFrames - 1)
                    fun easeExpr(preset: EasingPreset): String = when (preset) {
                        EasingPreset.LINEAR -> "(on/$nMinus1)"
                        EasingPreset.EASE_IN -> "pow(on/$nMinus1,2)"
                        EasingPreset.EASE_OUT -> "(1-pow(1-on/$nMinus1,2))"
                        EasingPreset.CUBIC_OUT -> "(1-pow(1-on/$nMinus1,3))"
                        EasingPreset.BACK_OUT -> "(1+2.70158*pow(on/$nMinus1-1,3)+1.70158*pow(on/$nMinus1-1,2))"
                        EasingPreset.EASE_IN_OUT, EasingPreset.CUSTOM -> "(0.5*(1-cos(PI*on/$nMinus1)))"
                    }
                    val useZoom = clip.keyframes.size >= 2 || clip.animation == AnimationPreset.ZOOM_IN || clip.animation == AnimationPreset.ZOOM_OUT
                    val zoomExpr = when {
                        clip.keyframes.size >= 2 -> {
                            val startS = clip.keyframes.first().scale.coerceIn(1.0f, 1.8f)
                            val endS = clip.keyframes.last().scale.coerceIn(1.0f, 1.8f)
                            val ee = easeExpr(clip.easing)
                            String.format(Locale.US, "scale=%d:%d,zoompan=z='%.3f+(%.3f)*%s':d=%d:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':s=%dx%d:fps=%d,setsar=1", upscaleW, upscaleH, startS, endS - startS, ee, totalFrames, outW, outH, fps)
                        }
                        clip.animation == AnimationPreset.ZOOM_IN -> "scale=$upscaleW:$upscaleH,zoompan=z='1.0+0.12*${easeExpr(clip.easing)}':d=$totalFrames:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps,setsar=1"
                        clip.animation == AnimationPreset.ZOOM_OUT -> "scale=$upscaleW:$upscaleH,zoompan=z='1.12-0.12*${easeExpr(clip.easing)}':d=$totalFrames:x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':s=${outW}x${outH}:fps=$fps,setsar=1"
                        else -> null
                    }
                    val p2 = mutableListOf("-y")
                    if (useZoom && zoomExpr != null) {
                        p2 += listOf("-i", stillPng.absolutePath, "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo", "-vf", zoomExpr, "-t", fmtSec(clip.durationMs))
                    } else {
                        p2 += listOf("-loop", "1", "-framerate", "$fps", "-i", stillPng.absolutePath, "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo", "-t", fmtSec(clip.durationMs))
                    }
                    p2 += enc
                    p2 += listOf("-map", "0:v:0", "-map", "1:a:0", "-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2", "-shortest", "-movflags", "+faststart", tmpSeg.absolutePath)
                    var s2 = runTracked(p2.toTypedArray())
                    if (ReturnCode.isCancel(s2.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                    if (!ReturnCode.isSuccess(s2.returnCode)) {
                        val fb = mutableListOf("-y", "-loop", "1", "-framerate", "$fps", "-i", stillPng.absolutePath, "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo", "-t", fmtSec(clip.durationMs))
                        fb += encoderArgs(ExportCodec.FAST_X264, settings.bitrateMbps, fps)
                        fb += listOf("-map", "0:v:0", "-map", "1:a:0", "-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2", "-shortest", tmpSeg.absolutePath)
                        s2 = runTracked(fb.toTypedArray())
                        if (!ReturnCode.isSuccess(s2.returnCode)) return@withContext ExportState.Error("Still encode failed: ${clip.shotId}")
                    }
                    runCatching { stillPng.delete() }
                } else {
                    val srcDurMs = (clip.sourceOutMs - clip.sourceInMs).coerceAtLeast(100L)
                    if (clip.isReversed && srcDurMs > 10_000L) {
                        val chunkMs = 8_000L
                        val revChunks = mutableListOf<File>()
                        var cursor = clip.sourceInMs
                        var cIdx = 0
                        val chunkVf = vf.split(",").filter { it.isNotBlank() && it != "reverse" }.joinToString(",")
                        val revVf = if (chunkVf.isBlank()) "reverse" else "$chunkVf,reverse"
                        while (cursor < clip.sourceOutMs) {
                            if (cancelRequested.get()) return@withContext ExportState.Cancelled
                            val len = minOf(chunkMs, clip.sourceOutMs - cursor).coerceAtLeast(100L)
                            val chunkFile = File(workDir, "rev_${idx}_${cIdx}.mp4")
                            val chunkInput = resolveRawInput(context, asset) ?: input
                            val cArgs = mutableListOf(
                                "-y", "-ss", fmtSec(cursor), "-t", fmtSec(len),
                                "-i", chunkInput,
                                "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
                                "-vf", revVf, "-t", fmtSec(len),
                                "-map", "0:v:0", "-map", "1:a:0"
                            )
                            cArgs += encoderArgs(ExportCodec.FAST_X264, settings.bitrateMbps, fps)
                            cArgs += listOf("-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2", "-shortest", chunkFile.absolutePath)
                            var cs = runTracked(cArgs.toTypedArray())
                            if (ReturnCode.isCancel(cs.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                            if (!ReturnCode.isSuccess(cs.returnCode) || !chunkFile.exists() || chunkFile.length() == 0L) {
                                val fbInput = resolveRawInput(context, asset) ?: input
                                val fbArgs = mutableListOf(
                                    "-y", "-ss", fmtSec(cursor), "-t", fmtSec(len),
                                    "-i", fbInput,
                                    "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
                                    "-vf", "scale=${outW}:${outH}:force_original_aspect_ratio=increase,crop=${outW}:${outH},setsar=1,reverse",
                                    "-t", fmtSec(len),
                                    "-map", "0:v:0", "-map", "1:a:0"
                                )
                                fbArgs += encoderArgs(ExportCodec.FAST_X264, settings.bitrateMbps, fps)
                                fbArgs += listOf("-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2", "-shortest", chunkFile.absolutePath)
                                cs = runTracked(fbArgs.toTypedArray())
                                if (ReturnCode.isCancel(cs.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                            }
                            if (ReturnCode.isSuccess(cs.returnCode) && chunkFile.exists() && chunkFile.length() > 0L) {
                                revChunks += chunkFile
                            } else {
                                return@withContext ExportState.Error("Reverse chunk failed (${clip.shotId} #$cIdx)")
                            }
                            cursor += len
                            cIdx++
                        }
                        val revList = File(workDir, "rev_list_${idx}.txt")
                        revList.writeText(revChunks.reversed().joinToString("\n") { "file '${it.absolutePath}'" })
                        val rc = runTracked(arrayOf("-y", "-f", "concat", "-safe", "0", "-i", revList.absolutePath, "-c", "copy", tmpSeg.absolutePath))
                        if (!ReturnCode.isSuccess(rc.returnCode)) {
                            return@withContext ExportState.Error("Chunked reverse concat failed (${clip.shotId})")
                        }
                    } else {
                        val wantSrcAudio = settings.includeAudio && !clip.muteOriginalAudio
                        val atempo = buildAtempoChain(clip.speed)
                        val args = mutableListOf("-y", "-ss", fmtSec(clip.sourceInMs), "-t", fmtSec(srcDurMs), "-i", input)
                        if (!wantSrcAudio) args += listOf("-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo")
                        args += listOf("-vf", vf)
                        if (wantSrcAudio && atempo.isNotBlank()) args += listOf("-af", atempo)
                        args += listOf("-t", fmtSec(clip.durationMs))
                        args += if (wantSrcAudio) listOf("-map", "0:v:0", "-map", "0:a:0") else listOf("-map", "0:v:0", "-map", "1:a:0")
                        args += enc
                        args += listOf("-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2", "-shortest", tmpSeg.absolutePath)
                        var s = runTracked(args.toTypedArray())
                        if (ReturnCode.isCancel(s.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                        if (!ReturnCode.isSuccess(s.returnCode)) {
                            val freshInput = resolveRawInput(context, asset) ?: input
                            val fb = mutableListOf(
                                "-y", "-ss", fmtSec(clip.sourceInMs), "-t", fmtSec(srcDurMs),
                                "-i", freshInput,
                                "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
                                "-vf", vf, "-t", fmtSec(clip.durationMs),
                                "-map", "0:v:0", "-map", "1:a:0"
                            )
                            fb += encoderArgs(ExportCodec.FAST_X264, settings.bitrateMbps, fps)
                            fb += listOf("-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2", "-shortest", tmpSeg.absolutePath)
                            s = runTracked(fb.toTypedArray())
                            if (ReturnCode.isCancel(s.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                            if (!ReturnCode.isSuccess(s.returnCode)) {
                                val errTail = s.output?.takeLast(160)?.replace("\n", " ") ?: "unknown"
                                return@withContext ExportState.Error("Clip encode failed (${clip.shotId}): $errTail")
                            }
                        }
                    }
                }
                if (!commitSegment(tmpSeg, cachedSeg)) {
                    return@withContext ExportState.Error("Failed saving segment cache for ${clip.shotId}")
                }
                segFiles += cachedSeg
                onProgress("Phase 1/4: Building shots", ((idx + 1f) / mainClips.size) * 0.55f, "Shot ${idx + 1}/${mainClips.size} (${clip.shotId})")
            }

            // Concat main video segments
            val concatList = File(workDir, "concat.txt")
            concatList.writeText(segFiles.joinToString("\n") { "file '${it.absolutePath}'" })
            val baseVideo = File(workDir, "base_video.mp4")
            onProgress("Phase 2/4: Merging timeline", 0.60f, "Joining ${segFiles.size} clips...")
            val concatRes = runTracked(arrayOf("-y", "-f", "concat", "-safe", "0", "-i", concatList.absolutePath, "-c", "copy", baseVideo.absolutePath))
            if (ReturnCode.isCancel(concatRes.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
            if (!ReturnCode.isSuccess(concatRes.returnCode)) {
                return@withContext ExportState.Error("Concat failed: ${concatRes.output?.takeLast(240)}")
            }

            var currentVideo = baseVideo

            // Composite PiP video track clips if any
            val pipClips = project.pipVideoClips.sortedWith(compareBy({ it.pipZOrder }, { it.timelineStartMs }))
            if (pipClips.isNotEmpty()) {
                val validPips = pipClips.mapNotNull { pip ->
                    val asset = project.assetById(pip.assetId)
                    val file = asset?.let { copyUriToCacheIfNeeded(context, it, workDir, "mp4") }
                    if (file != null) pip to file else null
                }
                if (validPips.isNotEmpty()) {
                    onProgress("Phase 2/4: Compositing PiP", 0.65f, "${validPips.size} PiP clip(s)...")
                    val withPip = File(workDir, "with_pip.mp4")
                    val args = mutableListOf("-y", "-i", currentVideo.absolutePath)
                    validPips.forEach { (_, f) -> args += listOf("-i", f.absolutePath) }
                    val fc = StringBuilder()
                    var last = "[0:v]"
                    validPips.forEachIndexed { i, (pip, _) ->
                        val idx = i + 1
                        val pipScaled = "[pip_s$idx]"
                        val out = "[pip_o$idx]"
                        val pipW = align16((outW * 0.35f * pip.scale.coerceIn(0.2f, 2.5f)).toInt())
                        val st = fmtSec(pip.timelineStartMs)
                        val en = fmtSec(pip.timelineStartMs + pip.durationMs)
                        val x = String.format(Locale.US, "(W*%.3f)", (0.5f + pip.posX).coerceIn(0.0f, 0.9f))
                        val y = String.format(Locale.US, "(H*%.3f)", (0.5f + pip.posY).coerceIn(0.0f, 0.9f))
                        val key = if (pip.chromaKeyEnabled) {
                            ",chromakey=0x${pip.chromaKeyColorHex.removePrefix("#").ifBlank { "00FF00" }}:${pip.chromaKeySimilarity}:${pip.chromaKeySmoothness}"
                        } else ""
                        fc.append("[$idx:v]trim=start=${fmtSec(pip.sourceInMs)}:duration=${fmtSec(pip.durationMs)},setpts=PTS-STARTPTS+${st}/TB,scale=$pipW:-2$key$pipScaled;")
                        fc.append("${last}${pipScaled}overlay=x=$x:y=$y:enable='between(t,$st,$en)'$out;")
                        last = out
                    }
                    args += listOf("-filter_complex", fc.toString().trimEnd(';'), "-map", last)
                    args += encoderArgs(ExportCodec.FAST_X264, settings.bitrateMbps, fps)
                    args += listOf("-map", "0:a?", "-c:a", "copy", withPip.absolutePath)
                    val pipRes = runTracked(args.toTypedArray())
                    if (ReturnCode.isCancel(pipRes.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                    if (ReturnCode.isSuccess(pipRes.returnCode) && withPip.exists()) currentVideo = withPip
                }
            }

            // Composite Adjustment / Effect Layer clips if any
            if (project.effectLayerClips.isNotEmpty()) {
                val fxLayers = project.effectLayerClips.sortedBy { it.startMs }
                val layerFilters = mutableListOf<String>()
                fxLayers.forEach { layer ->
                    val st = fmtSec(layer.startMs)
                    val en = fmtSec(layer.startMs + layer.durationMs)
                    val br = (layer.brightness + layer.exposure * 0.5f + layer.filter.brightness).coerceIn(-0.5f, 0.5f)
                    val ct = (layer.contrast * layer.filter.contrast).coerceIn(0.4f, 2.2f)
                    val sat = (layer.saturation * layer.filter.saturation).coerceIn(0f, 2.5f)
                    if (abs(br) > 0.01f || abs(ct - 1f) > 0.01f || abs(sat - 1f) > 0.01f) {
                        layerFilters += String.format(Locale.US, "eq=brightness=%.3f:contrast=%.3f:saturation=%.3f:enable='between(t,%s,%s)'", br, ct, sat, st, en)
                    }
                    if (layer.vignette > 0.02f || layer.effect == VideoEffectPreset.VIGNETTE) {
                        layerFilters += "vignette=PI/5:enable='between(t,$st,$en)'"
                    }
                    if (layer.grain > 0.02f) {
                        val str = (layer.grain.coerceIn(0f, 1f) * 16f).toInt().coerceAtLeast(1)
                        layerFilters += "noise=alls=$str:allf=t+u:enable='between(t,$st,$en)'"
                    }
                }
                if (layerFilters.isNotEmpty()) {
                    onProgress("Phase 2/4: Applying effect layers", 0.69f, "${fxLayers.size} adjustment layer(s)...")
                    val withFx = File(workDir, "with_fx_layers.mp4")
                    val fxArgs = mutableListOf("-y", "-i", currentVideo.absolutePath, "-vf", layerFilters.joinToString(","))
                    fxArgs += encoderArgs(ExportCodec.FAST_X264, settings.bitrateMbps, fps)
                    fxArgs += listOf("-c:a", "copy", withFx.absolutePath)
                    val fxRes = runTracked(fxArgs.toTypedArray())
                    if (ReturnCode.isCancel(fxRes.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                    if (ReturnCode.isSuccess(fxRes.returnCode) && withFx.exists()) currentVideo = withFx
                }
            }

            // Overlays / PNG Cards
            val linkedOverlays = if (settings.includeOverlays) {
                project.overlayClips.mapNotNull { ov ->
                    val file = project.assetById(ov.assetId)?.let { copyUriToCacheIfNeeded(context, it, workDir, "png") }
                    if (file != null) ov to file else null
                }
            } else emptyList()

            if (linkedOverlays.isNotEmpty()) {
                onProgress("Phase 2/4: Compositing cards", 0.74f, "${linkedOverlays.size} overlay cards...")
                val withOverlays = File(workDir, "with_overlays.mp4")
                val args = mutableListOf("-y", "-i", currentVideo.absolutePath)
                linkedOverlays.forEach { (_, pngFile) -> args += listOf("-i", pngFile.absolutePath) }
                val fc = StringBuilder()
                var last = "[0:v]"
                linkedOverlays.forEachIndexed { i, (ov, _) ->
                    val idx = i + 1
                    val out = "[v$idx]"
                    val st = fmtSec(ov.startMs)
                    val en = fmtSec(ov.startMs + ov.durationMs)
                    val x = "(W*${String.format(Locale.US, "%.3f", ov.posX.coerceIn(0f, 0.95f))})"
                    val y = "(H*${String.format(Locale.US, "%.3f", ov.posY.coerceIn(0f, 0.95f))})"
                    fc.append("${last}[${idx}:v]overlay=x=$x:y=$y:enable='between(t,$st,$en)'$out;")
                    last = out
                }
                args += listOf("-filter_complex", fc.toString().trimEnd(';'), "-map", last)
                args += encoderArgs(ExportCodec.FAST_X264, settings.bitrateMbps, fps)
                args += listOf("-map", "0:a?", "-c:a", "copy", withOverlays.absolutePath)
                val ovRes = runTracked(args.toTypedArray())
                if (ReturnCode.isCancel(ovRes.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                if (ReturnCode.isSuccess(ovRes.returnCode) && withOverlays.exists()) currentVideo = withOverlays
            }

            // Bengali / Unicode Captions Burn-in via libass + explicit fontsdir
            if (settings.includeCaptions && project.textClips.isNotEmpty()) {
                val assFile = buildAssFile(project, outW, outH, workDir)
                if (assFile != null && assFile.exists()) {
                    onProgress("Phase 3/4: Burning captions", 0.82f, "${project.textClips.size} Bangla/Unicode cues...")
                    val withSubs = File(workDir, "with_subs.mp4")
                    val fontsFolder = FontManager.ensureFontsExtracted(context)
                    val escapedAss = escapeFilterPath(assFile.absolutePath)
                    val escapedFonts = escapeFilterPath(fontsFolder.absolutePath)
                    val subArgs = mutableListOf("-y", "-i", currentVideo.absolutePath, "-vf", "ass='$escapedAss':fontsdir='$escapedFonts'")
                    subArgs += encoderArgs(ExportCodec.FAST_X264, settings.bitrateMbps, fps)
                    subArgs += listOf("-c:a", "copy", withSubs.absolutePath)
                    val subRes = runTracked(subArgs.toTypedArray())
                    if (ReturnCode.isCancel(subRes.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                    if (ReturnCode.isSuccess(subRes.returnCode) && withSubs.exists()) currentVideo = withSubs
                }
            }

            // GIF Export
            if (settings.isGif) {
                onProgress("Phase 4/4: Exporting GIF", 0.90f, "Building palette GIF...")
                val gifFile = File(workDir, "final_output.gif")
                val gifRes = runTracked(
                    arrayOf(
                        "-y", "-i", currentVideo.absolutePath,
                        "-vf", "fps=12,scale=${minOf(outW, 720)}:-1:flags=lanczos,split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse",
                        gifFile.absolutePath
                    )
                )
                if (ReturnCode.isCancel(gifRes.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                if (!ReturnCode.isSuccess(gifRes.returnCode) || !gifFile.exists()) {
                    return@withContext ExportState.Error("GIF export failed: ${gifRes.output?.takeLast(220)}")
                }
                val safeName = settings.outputName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "DonghuaCut_v10" }
                val fileName = if (safeName.endsWith(".gif")) safeName else "$safeName.gif"
                val galleryUri = saveGifToMediaStore(context, gifFile, fileName)
                val elapsed = ((System.currentTimeMillis() - startTime) / 1000L).coerceAtLeast(1L)
                onProgress("Done!", 1.0f, "Saved to Pictures/DonghuaCut/$fileName")
                return@withContext ExportState.Success("Pictures/DonghuaCut/$fileName", galleryUri.toString(), elapsed)
            }

            // Multi-lane Audio Mixing with DSP + safe sidechaincompress (apad + amix=duration=first) + loudnorm
            val finalFile = File(workDir, "final_output.mp4")
            val activeAudios = if (settings.includeAudio) {
                project.audioClips.filter { !it.muted }.mapNotNull { au ->
                    val file = project.assetById(au.assetId)?.let { copyUriToCacheIfNeeded(context, it, workDir, "audio") }
                    if (file != null) au to file else null
                }
            } else emptyList()

            onProgress("Phase 4/4: Mixing audio DSP", 0.90f, "Saving to Movies/DonghuaCut/...")
            if (activeAudios.isNotEmpty()) {
                val args = mutableListOf("-y", "-i", currentVideo.absolutePath)
                activeAudios.forEach { (_, af) -> args += listOf("-i", af.absolutePath) }
                val fc = StringBuilder()
                val voLabels = mutableListOf<String>()
                val bgmLabels = mutableListOf<String>()
                val otherLabels = mutableListOf<String>()
                val totalDurSec = fmtSec(project.totalDurationMs)
                if (hasAudioStream(currentVideo.absolutePath)) {
                    fc.append("[0:a]apad=whole_dur=$totalDurSec[base_a];")
                    otherLabels += "[base_a]"
                }

                activeAudios.forEachIndexed { i, (au, _) ->
                    val idx = i + 1
                    val lbl = "[a$idx]"
                    val delay = au.startMs.coerceAtLeast(0L)
                    val dur = fmtSec(au.durationMs)
                    val srcIn = fmtSec(au.sourceInMs)
                    val dsp = buildAudioDspChain(au)
                    fc.append("[$idx:a]atrim=start=$srcIn:duration=$dur,asetpts=PTS-STARTPTS,$dsp,adelay=$delay|$delay,apad=whole_dur=$totalDurSec$lbl;")
                    when {
                        au.trackType == "vo" -> voLabels += lbl
                        au.trackType == "bgm" && (au.autoDuck || settings.autoDuckBgm) -> bgmLabels += lbl
                        else -> otherLabels += lbl
                    }
                }

                if (voLabels.isNotEmpty() && bgmLabels.isNotEmpty()) {
                    val voMix = if (voLabels.size == 1) voLabels[0] else {
                        fc.append("${voLabels.joinToString("")}amix=inputs=${voLabels.size}:duration=first:dropout_transition=0[vomix];")
                        "[vomix]"
                    }
                    val bgmMix = if (bgmLabels.size == 1) bgmLabels[0] else {
                        fc.append("${bgmLabels.joinToString("")}amix=inputs=${bgmLabels.size}:duration=first:dropout_transition=0[bgmmix];")
                        "[bgmmix]"
                    }
                    fc.append("${voMix}asplit=2[vo_main][vo_sc];")
                    fc.append("${bgmMix}[vo_sc]sidechaincompress=threshold=0.04:ratio=6:attack=40:release=450[bgm_ducked];")
                    val finalInputs = mutableListOf("[vo_main]", "[bgm_ducked]") + otherLabels
                    fc.append("${finalInputs.joinToString("")}amix=inputs=${finalInputs.size}:duration=first:dropout_transition=0[aout]")
                } else {
                    val allLabels = voLabels + bgmLabels + otherLabels
                    fc.append("${allLabels.joinToString("")}amix=inputs=${allLabels.size}:duration=first:dropout_transition=0[aout]")
                }

                val outAudioLabel = if (settings.normalizeLoudness) {
                    fc.append(";[aout]loudnorm=I=-14:TP=-1.5:LRA=11[aout_norm]")
                    "[aout_norm]"
                } else {
                    "[aout]"
                }
                args += listOf(
                    "-filter_complex", fc.toString(),
                    "-map", "0:v", "-map", outAudioLabel,
                    "-c:v", "copy", "-c:a", "aac", "-b:a", "192k",
                    "-t", totalDurSec, "-movflags", "+faststart",
                    finalFile.absolutePath
                )
                val auRes = runTracked(args.toTypedArray())
                if (ReturnCode.isCancel(auRes.returnCode) || cancelRequested.get()) return@withContext ExportState.Cancelled
                if (!ReturnCode.isSuccess(auRes.returnCode) || !finalFile.exists()) {
                    Log.w(TAG, "Audio DSP mix failed; falling back to video audio stream: ${auRes.output?.takeLast(200)}")
                    currentVideo.copyTo(finalFile, overwrite = true)
                }
            } else {
                currentVideo.copyTo(finalFile, overwrite = true)
            }

            val safeName = settings.outputName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "DonghuaCut_v10_Export" }
            val fileName = if (safeName.endsWith(".mp4")) safeName else "$safeName.mp4"
            val galleryUri = saveToMediaStore(context, finalFile, fileName)
            val elapsed = ((System.currentTimeMillis() - startTime) / 1000L).coerceAtLeast(1L)
            onProgress("Done!", 1.0f, "Saved to Movies/DonghuaCut/$fileName")
            ExportState.Success("Movies/DonghuaCut/$fileName", galleryUri.toString(), elapsed)
        } catch (e: Exception) {
            Log.e(TAG, "Render error: ${e.message}", e)
            ExportState.Error(e.message ?: "Unexpected render error")
        } finally {
            activeSessionId.set(-1L)
            cancelRequested.set(false)
            runCatching { workDir.deleteRecursively() }
            if (wakeLock.isHeld) runCatching { wakeLock.release() }
        }
    }

    private fun saveToMediaStore(context: Context, file: File, fileName: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/DonghuaCut")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Failed creating output file in Gallery.")
        resolver.openOutputStream(uri)?.use { out ->
            FileInputStream(file).use { input -> input.copyTo(out) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }

    private fun saveGifToMediaStore(context: Context, file: File, fileName: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/gif")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DonghuaCut")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Failed creating GIF in Gallery.")
        resolver.openOutputStream(uri)?.use { out ->
            FileInputStream(file).use { input -> input.copyTo(out) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }
}
