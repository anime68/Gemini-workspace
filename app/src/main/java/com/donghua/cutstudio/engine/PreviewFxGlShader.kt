package com.donghua.cutstudio.engine

import android.content.Context
import android.graphics.RuntimeShader
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.SingleColorLut
import com.donghua.cutstudio.data.model.ColorFilterPreset
import com.donghua.cutstudio.data.model.EffectLayerClip
import com.donghua.cutstudio.data.model.MediaAsset
import com.donghua.cutstudio.data.model.VideoClip
import com.donghua.cutstudio.data.model.VideoEffectPreset
import java.io.File
import kotlin.math.abs

/**
 * v10.0.0 Live GPU Preview Shader Engine.
 * - Primary path (API 26+): Media3 ExoPlayer GlEffect list (Brightness, Contrast,
 *   HslAdjustment, RgbAdjustment, SingleColorLut from .cube 3D LUT files).
 * - Optional API 33+ polish: AGSL RuntimeShader RenderEffect for vignette, chromatic
 *   RGB split, and glow bloom overlay inside PreviewStage.
 */
object PreviewFxGlShader {
    private const val TAG = "PreviewFxGlShader"

    private const val AGSL_POLISH_SHADER = """
        uniform shader contents;
        uniform float2 resolution;
        uniform float vignetteAmount;
        uniform float chromaticAmount;
        uniform float bloomAmount;
        uniform float flashAmount;

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / max(resolution, float2(1.0));
            half4 col = contents.eval(fragCoord);

            if (chromaticAmount > 0.001) {
                float shift = chromaticAmount * 5.0;
                half r = contents.eval(fragCoord + float2(shift, 0.0)).r;
                half b = contents.eval(fragCoord - float2(shift, 0.0)).b;
                col = half4(r, col.g, b, col.a);
            }

            if (bloomAmount > 0.001) {
                half luma = dot(col.rgb, half3(0.299, 0.587, 0.114));
                half boost = max(luma - 0.55, 0.0) * bloomAmount * 0.9;
                col.rgb += half3(boost);
            }

            if (vignetteAmount > 0.001) {
                float2 centered = uv - 0.5;
                float dist = length(centered) * 1.45;
                float vig = 1.0 - clamp(dist * dist * vignetteAmount * 0.85, 0.0, 0.82);
                col.rgb *= half(vig);
            }

            if (flashAmount > 0.001) {
                col.rgb = mix(col.rgb, half3(1.0), half(clamp(flashAmount, 0.0, 0.55)));
            }

            return col;
        }
    """

    @OptIn(UnstableApi::class)
    fun buildMedia3Effects(
        context: Context,
        clip: VideoClip?,
        activeLayer: EffectLayerClip?,
        lutAsset: MediaAsset?,
        bypassFx: Boolean
    ): List<Effect> {
        if (bypassFx || (clip == null && activeLayer == null)) return emptyList()

        val effects = mutableListOf<Effect>()
        val filter = activeLayer?.filter?.takeIf { it != ColorFilterPreset.NONE }
            ?: clip?.filter ?: ColorFilterPreset.NONE

        val brightness = ((clip?.brightness ?: 0f) +
            (clip?.exposure ?: 0f) * 0.55f +
            (clip?.whites ?: 0f) * 0.15f -
            (clip?.blacks ?: 0f) * 0.15f +
            (activeLayer?.brightness ?: 0f) +
            (activeLayer?.exposure ?: 0f) * 0.5f +
            filter.brightness).coerceIn(-0.85f, 0.85f)

        val contrastRaw = ((clip?.contrast ?: 1f) *
            (1f + (clip?.brilliance ?: 0f) * 0.2f - (clip?.fade ?: 0f) * 0.25f) *
            (activeLayer?.contrast ?: 1f) *
            filter.contrast).coerceIn(0.25f, 2.5f)
        // Media3 Contrast takes [-1f..1f] where 0f is identity
        val contrastDelta = (contrastRaw - 1.0f).coerceIn(-0.85f, 0.95f)

        val satRaw = ((clip?.saturation ?: 1f) *
            (1f + (clip?.hslSat ?: 0f) * 0.5f) *
            (activeLayer?.saturation ?: 1f) *
            filter.saturation).coerceIn(0f, 2.5f)
        // Media3 HslAdjustment saturation is [-100..100]
        val satDelta = ((satRaw - 1.0f) * 100f).coerceIn(-100f, 100f)
        val hueShift = ((clip?.hue ?: 0f) + (clip?.hslHue ?: 0f)).coerceIn(-180f, 180f)
        val lumDelta = ((clip?.hslLum ?: 0f) * 50f).coerceIn(-100f, 100f)

        if (abs(brightness) > 0.01f) {
            effects += Brightness(brightness)
        }
        if (abs(contrastDelta) > 0.01f) {
            effects += Contrast(contrastDelta)
        }
        if (abs(satDelta) > 1.0f || abs(hueShift) > 1.0f || abs(lumDelta) > 1.0f) {
            effects += HslAdjustment.Builder()
                .adjustHue(hueShift)
                .adjustSaturation(satDelta)
                .adjustLightness(lumDelta)
                .build()
        }

        val temp = ((clip?.temperature ?: 0f) + (activeLayer?.temperature ?: 0f)).coerceIn(-1f, 1f)
        val tint = ((clip?.tint ?: 0f) + (activeLayer?.tint ?: 0f)).coerceIn(-1f, 1f)
        if (abs(temp) > 0.02f || abs(tint) > 0.02f) {
            val rScale = (1f + temp * 0.28f).coerceIn(0.4f, 1.8f)
            val gScale = (1f - tint * 0.24f).coerceIn(0.4f, 1.8f)
            val bScale = (1f - temp * 0.28f).coerceIn(0.4f, 1.8f)
            effects += RgbAdjustment.Builder()
                .setRedScale(rScale)
                .setGreenScale(gScale)
                .setBlueScale(bScale)
                .build()
        }

        if (lutAsset != null && lutAsset.isLinked) {
            loadCubeLutEffect(context, lutAsset)?.let { effects += it }
        }

        return effects
    }

    /**
     * Parses a standard Adobe .cube 3D LUT file into a Media3 SingleColorLut.
     */
    @OptIn(UnstableApi::class)
    private fun loadCubeLutEffect(context: Context, asset: MediaAsset): SingleColorLut? {
        return runCatching {
            val rawText = when {
                !asset.cachedPath.isNullOrBlank() && File(asset.cachedPath).exists() ->
                    File(asset.cachedPath).readText(Charsets.UTF_8)
                !asset.safUri.isNullOrBlank() ->
                    context.contentResolver.openInputStream(Uri.parse(asset.safUri))?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                else -> null
            } ?: return null

            var lutSize = 0
            val rgbRows = mutableListOf<Triple<Float, Float, Float>>()
            for (line in rawText.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                if (trimmed.startsWith("LUT_3D_SIZE", ignoreCase = true)) {
                    lutSize = trimmed.substringAfterLast(" ").trim().toIntOrNull() ?: 0
                    continue
                }
                if (trimmed.startsWith("TITLE", true) ||
                    trimmed.startsWith("DOMAIN_MIN", true) ||
                    trimmed.startsWith("DOMAIN_MAX", true)
                ) continue
                val parts = trimmed.split(Regex("\\s+"))
                if (parts.size >= 3) {
                    val r = parts[0].toFloatOrNull() ?: continue
                    val g = parts[1].toFloatOrNull() ?: continue
                    val b = parts[2].toFloatOrNull() ?: continue
                    rgbRows += Triple(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
                }
            }
            if (lutSize !in 2..64 || rgbRows.size < lutSize * lutSize * lutSize) return null
            val cube = Array(lutSize) { Array(lutSize) { IntArray(lutSize) } }
            var idx = 0
            for (b in 0 until lutSize) {
                for (g in 0 until lutSize) {
                    for (r in 0 until lutSize) {
                        val (rf, gf, bf) = rgbRows[idx++]
                        val ri = (rf * 255f).toInt().coerceIn(0, 255)
                        val gi = (gf * 255f).toInt().coerceIn(0, 255)
                        val bi = (bf * 255f).toInt().coerceIn(0, 255)
                        cube[r][g][b] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                    }
                }
            }
            SingleColorLut.createFromCube(cube)
        }.onFailure { err ->
            Log.w(TAG, "Failed parsing .cube LUT ${asset.expectedName}: ${err.message}")
        }.getOrNull()
    }

    /**
     * Optional API 33+ AGSL RuntimeShader Modifier for vignette / chromatic / bloom / flash polish.
     * Falls back cleanly to no-op on API 26–32.
     */
    fun agslPolishModifier(
        clip: VideoClip?,
        activeLayer: EffectLayerClip?,
        bypassFx: Boolean
    ): Modifier {
        if (bypassFx || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return Modifier
        val effect = activeLayer?.effect?.takeIf { it != VideoEffectPreset.NONE }
            ?: clip?.effect ?: VideoEffectPreset.NONE
        val vignette = ((clip?.vignette ?: 0f) + (activeLayer?.vignette ?: 0f) +
            if (effect == VideoEffectPreset.VIGNETTE) 0.55f else 0f).coerceIn(0f, 1f)
        val chromatic = when (effect) {
            VideoEffectPreset.CHROMATIC -> 0.85f
            VideoEffectPreset.AMV_GLITCH -> 1.0f
            else -> 0f
        }
        val bloom = when (effect) {
            VideoEffectPreset.GLOW_BLOOM -> 0.8f
            VideoEffectPreset.SOFT_BLUR -> 0.4f
            else -> 0f
        }
        val flash = if (effect == VideoEffectPreset.BEAT_FLASH) 0.2f else 0f

        if (vignette < 0.01f && chromatic < 0.01f && bloom < 0.01f && flash < 0.01f) {
            return Modifier
        }

        return Modifier.graphicsLayer {
            val shaderEffect = runCatching {
                val shader = RuntimeShader(AGSL_POLISH_SHADER)
                shader.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                shader.setFloatUniform("vignetteAmount", vignette)
                shader.setFloatUniform("chromaticAmount", chromatic)
                shader.setFloatUniform("bloomAmount", bloom)
                shader.setFloatUniform("flashAmount", flash)
                android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "contents")
                    .asComposeRenderEffect()
            }.getOrNull()
            renderEffect = shaderEffect as ComposeRenderEffect?
        }
    }
}
