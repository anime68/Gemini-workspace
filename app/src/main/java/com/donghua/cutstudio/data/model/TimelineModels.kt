package com.donghua.cutstudio.data.model

import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow

enum class MediaRole(val label: String) {
    RAW_VIDEO("RAW Video"),
    VO_AUDIO("Voice-Over Audio"),
    BGM_AUDIO("Background Music"),
    SFX_AUDIO("Sound Effect"),
    OVERLAY_CARD("Overlay Card PNG"),
    EXTRA_VIDEO("Video / B-Roll"),
    EXTRA_IMAGE("Image"),
    LUT_CUBE("3D LUT (.cube)")
}

data class CropSpec(
    val top: Float = 0f,
    val bottom: Float = 0f,
    val left: Float = 0f,
    val right: Float = 0f
)

enum class TransitionType(val label: String) {
    NONE("None"),
    FADE("Fade In/Out"),
    DISSOLVE("Dissolve"),
    DIP_BLACK("Dip Black"),
    DIP_WHITE("Dip White"),
    SLIDE_LEFT("Slide Left"),
    SLIDE_RIGHT("Slide Right"),
    ZOOM_FLASH("Zoom Flash")
}

enum class AnimationPreset(val label: String) {
    NONE("None"),
    FADE_IN("Fade In"),
    FADE_OUT("Fade Out"),
    ZOOM_IN("Zoom In"),
    ZOOM_OUT("Zoom Out"),
    FIT_ZOOM("Fit Zoom"),
    PAN_LR("Pan L→R"),
    PAN_RL("Pan R→L"),
    SLIDE_IN_LEFT("Slide In L"),
    SLIDE_IN_RIGHT("Slide In R"),
    PULSE("Pulse")
}

/**
 * Custom cubic-Bézier curve parameters (x1, y1, x2, y2) with x in [0, 1] and y in [-0.5, 1.8].
 */
data class CubicBezierSpec(
    val x1: Float = 0.42f,
    val y1: Float = 0.0f,
    val x2: Float = 0.58f,
    val y2: Float = 1.0f
) {
    fun evaluate(tRaw: Float): Float {
        val xTarget = tRaw.coerceIn(0f, 1f)
        if (xTarget <= 0f) return 0f
        if (xTarget >= 1f) return 1f
        val cx1 = x1.coerceIn(0f, 1f)
        val cx2 = x2.coerceIn(0f, 1f)
        // Binary search u such that B_x(u) ≈ xTarget
        var lo = 0f
        var hi = 1f
        var u = xTarget
        for (i in 0 until 14) {
            u = 0.5f * (lo + hi)
            val bx = cubic(u, cx1, cx2)
            if (abs(bx - xTarget) < 1e-4f) break
            if (bx < xTarget) lo = u else hi = u
        }
        return cubic(u, y1.coerceIn(-0.5f, 1.8f), y2.coerceIn(-0.5f, 1.8f))
    }

    private fun cubic(u: Float, p1: Float, p2: Float): Float {
        val inv = 1f - u
        return 3f * inv * inv * u * p1 + 3f * inv * u * u * p2 + u * u * u
    }
}

/**
 * v10.0.0 Keyframe Easing Curves (inspired by VN / DaVinci Resolve / CapCut).
 */
enum class EasingPreset(val label: String, val x1: Float, val y1: Float, val x2: Float, val y2: Float) {
    LINEAR("Linear", 0.0f, 0.0f, 1.0f, 1.0f),
    EASE_IN_OUT("Ease In/Out", 0.42f, 0.0f, 0.58f, 1.0f),
    EASE_IN("Ease In", 0.42f, 0.0f, 1.0f, 1.0f),
    EASE_OUT("Ease Out", 0.0f, 0.0f, 0.58f, 1.0f),
    CUBIC_OUT("Cubic Out", 0.22f, 1.0f, 0.36f, 1.0f),
    BACK_OUT("Back Pop", 0.34f, 1.56f, 0.64f, 1.0f),
    CUSTOM("Custom", 0.25f, 0.1f, 0.25f, 1.0f);

    fun toBezier(): CubicBezierSpec = CubicBezierSpec(x1, y1, x2, y2)

    fun evaluate(tRaw: Float, customBezier: CubicBezierSpec? = null): Float {
        val t = tRaw.coerceIn(0f, 1f)
        return when (this) {
            LINEAR -> t
            EASE_IN_OUT -> (0.5f * (1f - cos(Math.PI * t))).toFloat()
            EASE_IN -> t * t
            EASE_OUT -> 1f - (1f - t) * (1f - t)
            CUBIC_OUT -> 1f - (1f - t).pow(3)
            BACK_OUT -> {
                val c1 = 1.70158f
                val c3 = c1 + 1f
                1f + c3 * (t - 1f).pow(3) + c1 * (t - 1f).pow(2)
            }
            CUSTOM -> (customBezier ?: toBezier()).evaluate(t)
        }
    }
}

enum class ColorFilterPreset(
    val label: String,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float
) {
    NONE("Normal", 0f, 1.0f, 1.0f),
    CINEMATIC("Cinematic", -0.02f, 1.15f, 1.08f),
    ANIME_VIVID("Anime Vivid", 0.03f, 1.10f, 1.32f),
    WARM_GLOW("Warm Glow", 0.04f, 1.06f, 1.18f),
    COOL_NIGHT("Cool Night", -0.05f, 1.18f, 0.85f),
    DRAMATIC_BW("Dramatic B&W", 0f, 1.28f, 0.0f),
    FLASHBACK("Flashback", 0.02f, 0.94f, 0.45f),
    HIGH_CONTRAST("Punchy", 0.0f, 1.35f, 1.15f)
}

enum class CanvasFitMode(val label: String) {
    FILL_COVER("Fill (No Bars)"),
    FIT_BLACK("Fit (Letterbox)"),
    BLUR_BG_FRAME("AMV Blur Frame")
}

enum class VideoEffectPreset(val label: String) {
    NONE("None"),
    VIGNETTE("Vignette"),
    SHARPEN("Crisp Sharpen"),
    SOFT_BLUR("Soft Glow"),
    MICRO_SHAKE("Impact Shake"),
    CHROMATIC("RGB Edge"),
    GLOW_BLOOM("Glow Bloom"),
    BEAT_FLASH("Beat Flash"),
    AMV_GLITCH("RGB Glitch"),
    NEON_BORDER("Neon Border")
}

enum class MaskPreset(val label: String) {
    NONE("None"),
    LINEAR("Linear Split"),
    CIRCLE("Circle"),
    RECTANGLE("Rectangle"),
    FILMSTRIP("Cinema Bar")
}

enum class AudioEffectPreset(val label: String) {
    NONE("Normal"),
    ENHANCE_VOICE("Enhance Voice"),
    DEEP("Deep Bass"),
    BRIGHT("Bright Crisp"),
    ECHO("Hall Echo"),
    RADIO("Radio")
}

enum class BlendModePreset(val label: String) {
    NORMAL("Normal"),
    MULTIPLY("Multiply"),
    SCREEN("Screen"),
    OVERLAY("Overlay")
}

/**
 * Speed curve ramp node: fraction [0f..1f] along clip duration mapped to speed multiplier [0.2f..6f].
 */
data class SpeedCurvePoint(
    val fraction: Float,
    val speed: Float = 1.0f
)

/**
 * v10.0.0 Expanded Keyframe covering transform, rotation, opacity, crop, color, and custom Bézier curve.
 */
data class KeyframePoint(
    val timeOffsetMs: Long,
    val scale: Float = 1.0f,
    val posX: Float = 0.0f,
    val posY: Float = 0.0f,
    val rotation: Float = 0.0f,
    val opacity: Float = 1.0f,
    val cropTop: Float = 0.0f,
    val cropBottom: Float = 0.0f,
    val cropLeft: Float = 0.0f,
    val cropRight: Float = 0.0f,
    val brightness: Float = 0.0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val temperature: Float = 0.0f,
    val tint: Float = 0.0f,
    val easing: EasingPreset = EasingPreset.EASE_IN_OUT,
    val customBezier: CubicBezierSpec? = null
)

data class AudioVolumeKeyframe(
    val timeOffsetMs: Long,
    val volume: Float = 1.0f,
    val easing: EasingPreset = EasingPreset.EASE_IN_OUT,
    val customBezier: CubicBezierSpec? = null
)

data class TimelineMarker(
    val id: String = UUID.randomUUID().toString(),
    val timeMs: Long,
    val label: String = "Beat",
    val colorHex: String = "#F5C542"
)

enum class ExportCodec(val label: String, val subtitle: String, val ffmpegCodec: String) {
    HW_H264("Hardware H.264", "Fastest (phone chip MediaCodec, ≥10 Mbps)", "h264_mediacodec"),
    FAST_X264("Fast libx264", "Fast & universal (CRF 22)", "libx264"),
    HQ_X264("HQ YouTube libx264", "Best quality (CRF 18)", "libx264"),
    COMPACT_H265("Compact H.265", "Smaller size (CRF 24)", "libx265")
}

enum class ExportResolution(val label: String, val width: Int, val height: Int) {
    SD_480P("480p", 854, 480),
    HD_720P("720p", 1280, 720),
    FHD_1080P("1080p", 1920, 1080),
    QHD_2K("2K", 2560, 1440),
    UHD_4K("4K", 3840, 2160),
    SOURCE("Source", 0, 0)
}

data class MediaAsset(
    val id: String = UUID.randomUUID().toString(),
    val role: MediaRole,
    val expectedName: String,
    val expectedPathHint: String = "",
    val safUri: String? = null,
    val cachedPath: String? = null,
    val proxyPath: String? = null,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0
) {
    val isLinked: Boolean get() = !safUri.isNullOrBlank() || !cachedPath.isNullOrBlank()
    val playableUri: String?
        get() = when {
            !proxyPath.isNullOrBlank() -> "file://$proxyPath"
            !cachedPath.isNullOrBlank() -> "file://$cachedPath"
            !safUri.isNullOrBlank() -> safUri
            else -> null
        }
    val rawExportUri: String?
        get() = when {
            !cachedPath.isNullOrBlank() -> cachedPath
            !safUri.isNullOrBlank() -> safUri
            else -> null
        }
}

data class VideoClip(
    val id: String = UUID.randomUUID().toString(),
    val shotId: String,
    val shotType: String = "moving", // "still" or "moving"
    val assetId: String,
    val sourceInMs: Long,
    val sourceOutMs: Long,
    val timelineStartMs: Long,
    val durationMs: Long,
    val speed: Float = 1.0f,
    val speedCurve: List<SpeedCurvePoint> = emptyList(),
    val mirror: Boolean = false,
    val crop: CropSpec = CropSpec(),
    val posX: Float = 0f,
    val posY: Float = 0f,
    val rotation: Float = 0f,
    val scale: Float = 1.0f,
    val zoomEndScale: Float = 1.0f,
    val motionMode: String = "center",
    val opacity: Float = 1.0f,
    val brightness: Float = 0.0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val exposure: Float = 0.0f,
    val highlights: Float = 0.0f,
    val shadows: Float = 0.0f,
    val temperature: Float = 0.0f,
    val tint: Float = 0.0f,
    val brilliance: Float = 0.0f,
    val sharpen: Float = 0.0f,
    val clarity: Float = 0.0f,
    val whites: Float = 0.0f,
    val blacks: Float = 0.0f,
    val hue: Float = 0.0f,
    val fade: Float = 0.0f,
    val vignette: Float = 0.0f,
    val grain: Float = 0.0f,
    val hslHue: Float = 0.0f,
    val hslSat: Float = 0.0f,
    val hslLum: Float = 0.0f,
    val lutAssetId: String? = null,
    val enhanceQuality: Boolean = false,
    val reduceVideoNoise: Boolean = false,
    val stabilize: Boolean = false,
    val isReversed: Boolean = false,
    val filter: ColorFilterPreset = ColorFilterPreset.NONE,
    val effect: VideoEffectPreset = VideoEffectPreset.NONE,
    val mask: MaskPreset = MaskPreset.NONE,
    val maskInvert: Boolean = false,
    val maskFeather: Float = 0.0f,
    val chromaKeyEnabled: Boolean = false,
    val chromaKeyColorHex: String = "#00FF00",
    val chromaKeySimilarity: Float = 0.25f,
    val chromaKeySmoothness: Float = 0.1f,
    val blendMode: BlendModePreset = BlendModePreset.NORMAL,
    val animation: AnimationPreset = AnimationPreset.NONE,
    val animationOut: AnimationPreset = AnimationPreset.NONE,
    val animationCombo: AnimationPreset = AnimationPreset.NONE,
    val easing: EasingPreset = EasingPreset.EASE_IN_OUT,
    val customBezier: CubicBezierSpec? = null,
    val transition: TransitionType = TransitionType.NONE,
    val transitionDurationMs: Long = 280L,
    val keyframes: List<KeyframePoint> = emptyList(),
    val isFrozen: Boolean = false,
    val muteOriginalAudio: Boolean = false,
    val isPip: Boolean = false,
    val pipZOrder: Int = 0,
    val shadowGlow: Float = 0.0f,
    val shadowColorHex: String = "#00D2FF",
    val voNote: String = ""
)

data class ClipboardAttributes(
    val filter: ColorFilterPreset,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val temperature: Float,
    val tint: Float,
    val highlights: Float,
    val shadows: Float,
    val sharpen: Float,
    val clarity: Float,
    val vignette: Float,
    val grain: Float,
    val hue: Float,
    val fade: Float,
    val exposure: Float = 0f,
    val brilliance: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val hslHue: Float = 0f,
    val hslSat: Float = 0f,
    val hslLum: Float = 0f,
    val lutAssetId: String? = null,
    val crop: CropSpec,
    val mirror: Boolean,
    val mask: MaskPreset,
    val maskInvert: Boolean = false,
    val maskFeather: Float = 0f,
    val blendMode: BlendModePreset,
    val effect: VideoEffectPreset
)

data class OverlayClip(
    val id: String = UUID.randomUUID().toString(),
    val kind: String = "lower_third", // "lower_third", "micro_callout", "image"
    val label: String,
    val category: String = "",
    val title: String = "",
    val subtitle: String = "",
    val assetId: String? = null,
    val expectedFileName: String = "",
    val startMs: Long,
    val durationMs: Long,
    val posX: Float = 0.04f,
    val posY: Float = 0.66f,
    val scale: Float = 1.0f,
    val rotation: Float = 0f,
    val opacity: Float = 1.0f,
    val blendMode: BlendModePreset = BlendModePreset.NORMAL,
    val shadowGlow: Float = 0f,
    val shadowColorHex: String = "#000000",
    val animation: AnimationPreset = AnimationPreset.FADE_IN,
    val fadeInMs: Long = 280L,
    val fadeOutMs: Long = 280L,
    val keyframes: List<KeyframePoint> = emptyList()
)

data class TextClip(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val startMs: Long,
    val durationMs: Long = 2500L,
    val fontSizeSp: Float = 20f,
    val fontFamily: String = "Hind Siliguri",
    val bold: Boolean = true,
    val colorHex: String = "#FFFFFF",
    val strokeWidth: Float = 2.0f,
    val strokeColorHex: String = "#000000",
    val shadowRadius: Float = 3.0f,
    val shadowColorHex: String = "#000000",
    val boxColorHex: String = "#000000",
    val bgAlpha: Float = 0.58f,
    val safeZoneWrap: Boolean = true,
    val assStyleName: String = "Default",
    val posX: Float = 0.0f,
    val posY: Float = 0.80f,
    val scale: Float = 1.0f,
    val animation: AnimationPreset = AnimationPreset.FADE_IN
)

data class EffectLayerClip(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "Adjustment",
    val startMs: Long,
    val durationMs: Long = 3000L,
    val effect: VideoEffectPreset = VideoEffectPreset.NONE,
    val filter: ColorFilterPreset = ColorFilterPreset.NONE,
    val intensity: Float = 1.0f,
    val brightness: Float = 0.0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val exposure: Float = 0.0f,
    val temperature: Float = 0.0f,
    val tint: Float = 0.0f,
    val vignette: Float = 0.0f,
    val grain: Float = 0.0f,
    val lutAssetId: String? = null
)

data class AudioClip(
    val id: String = UUID.randomUUID().toString(),
    val trackType: String = "vo", // "vo", "bgm", "sfx"
    val lane: Int = 0,
    val label: String,
    val assetId: String,
    val startMs: Long,
    val durationMs: Long,
    val sourceInMs: Long = 0L,
    val volume: Float = 1.0f,
    val pan: Float = 0.0f, // -1f (Left) .. 0f (Center) .. 1f (Right)
    val pitchLock: Boolean = true,
    val muted: Boolean = false,
    val autoDuck: Boolean = false,
    val noiseReduce: Boolean = false,
    val enhanceVoice: Boolean = false,
    val audioEffect: AudioEffectPreset = AudioEffectPreset.NONE,
    val speed: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val volumeKeyframes: List<AudioVolumeKeyframe> = emptyList()
)

data class ProjectConfig(
    val name: String = "Untitled Project",
    val width: Int = 1920,
    val height: Int = 1080,
    val fps: Int = 25,
    val aspectRatio: String = "16:9",
    val fitMode: CanvasFitMode = CanvasFitMode.FILL_COVER,
    val defaultCrop: CropSpec = CropSpec(),
    val lutAssetId: String? = null,
    val overlayCacheDir: String? = null
)

data class ProjectDocument(
    val id: String = UUID.randomUUID().toString(),
    val config: ProjectConfig = ProjectConfig(),
    val assets: List<MediaAsset> = emptyList(),
    val videoClips: List<VideoClip> = emptyList(),
    val overlayClips: List<OverlayClip> = emptyList(),
    val textClips: List<TextClip> = emptyList(),
    val effectLayerClips: List<EffectLayerClip> = emptyList(),
    val audioClips: List<AudioClip> = emptyList(),
    val markers: List<TimelineMarker> = emptyList(),
    val importedFromJson: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val mainVideoClips: List<VideoClip> get() = videoClips.filterNot { it.isPip }
    val pipVideoClips: List<VideoClip> get() = videoClips.filter { it.isPip }

    val totalDurationMs: Long
        get() {
            val vEnd = videoClips.maxOfOrNull { it.timelineStartMs + it.durationMs } ?: 0L
            val oEnd = overlayClips.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
            val aEnd = audioClips.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
            val tEnd = textClips.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
            val eEnd = effectLayerClips.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
            return maxOf(vEnd, oEnd, aEnd, tEnd, eEnd, 1000L)
        }

    fun assetById(id: String?): MediaAsset? = if (id == null) null else assets.find { it.id == id }
}

sealed class SelectedTrackItem {
    data class Video(val clipId: String) : SelectedTrackItem()
    data class Overlay(val clipId: String) : SelectedTrackItem()
    data class Text(val clipId: String) : SelectedTrackItem()
    data class Audio(val clipId: String) : SelectedTrackItem()
    data class EffectLayer(val clipId: String) : SelectedTrackItem()
}

data class ExportSettings(
    val outputName: String = "Donghua_Export",
    val resolution: ExportResolution = ExportResolution.FHD_1080P,
    val fps: Int = 25,
    val codec: ExportCodec = ExportCodec.HW_H264,
    val bitrateMbps: Int = 10,
    val isGif: Boolean = false,
    val includeOverlays: Boolean = true,
    val includeCaptions: Boolean = true,
    val includeAudio: Boolean = true,
    val autoDuckBgm: Boolean = true,
    val normalizeLoudness: Boolean = true
)

data class PreflightReport(
    val unlinkedVideoCount: Int = 0,
    val unlinkedOverlayCount: Int = 0,
    val unlinkedAudioCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val fontsReady: Boolean = true,
    val freeDiskMb: Long = 0L,
    val estimatedExportMb: Long = 0L,
    val warnings: List<String> = emptyList()
) {
    val hasEnoughDisk: Boolean get() = freeDiskMb == 0L || freeDiskMb >= (estimatedExportMb + 250L)
    val hasBlockers: Boolean get() = unlinkedVideoCount > 0 || !hasEnoughDisk
}

sealed class ExportState {
    data object Idle : ExportState()
    data class Running(val phase: String, val progress: Float, val detail: String = "") : ExportState()
    data class Success(val outputPath: String, val galleryUri: String, val elapsedSec: Long) : ExportState()
    data class Error(val message: String) : ExportState()
    data object Cancelled : ExportState()
}
