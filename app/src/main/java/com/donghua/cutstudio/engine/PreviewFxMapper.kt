package com.donghua.cutstudio.engine

import androidx.compose.ui.graphics.Color
import com.donghua.cutstudio.data.model.AnimationPreset
import com.donghua.cutstudio.data.model.ColorFilterPreset
import com.donghua.cutstudio.data.model.MaskPreset
import com.donghua.cutstudio.data.model.VideoEffectPreset

/**
 * v9.0.0 Visual Preview Parity Mapper.
 * Supplies clean swatch gradients, badge icons, and accent colors for docked
 * tool preview cards (Filter / Effect / Animation / Mask) so users preview
 * the visual style before applying it.
 */
object PreviewFxMapper {

    fun filterGradient(preset: ColorFilterPreset): List<Color> = when (preset) {
        ColorFilterPreset.NONE -> listOf(Color(0xFF475569), Color(0xFF1E293B))
        ColorFilterPreset.CINEMATIC -> listOf(Color(0xFF0F766E), Color(0xFFD97706))
        ColorFilterPreset.ANIME_VIVID -> listOf(Color(0xFFEC4899), Color(0xFF38BDF8))
        ColorFilterPreset.WARM_GLOW -> listOf(Color(0xFFF59E0B), Color(0xFF9A3412))
        ColorFilterPreset.COOL_NIGHT -> listOf(Color(0xFF1D4ED8), Color(0xFF0F172A))
        ColorFilterPreset.DRAMATIC_BW -> listOf(Color(0xFFE5E7EB), Color(0xFF111827))
        ColorFilterPreset.FLASHBACK -> listOf(Color(0xFFA8A29E), Color(0xFF57534E))
        ColorFilterPreset.HIGH_CONTRAST -> listOf(Color(0xFFF43F5E), Color(0xFF09090B))
    }

    fun effectAccent(preset: VideoEffectPreset): Color = when (preset) {
        VideoEffectPreset.NONE -> Color(0xFF64748B)
        VideoEffectPreset.VIGNETTE -> Color(0xFF334155)
        VideoEffectPreset.SHARPEN -> Color(0xFF38BDF8)
        VideoEffectPreset.SOFT_BLUR -> Color(0xFFA78BFA)
        VideoEffectPreset.MICRO_SHAKE -> Color(0xFFF97316)
        VideoEffectPreset.CHROMATIC -> Color(0xFFEC4899)
        VideoEffectPreset.GLOW_BLOOM -> Color(0xFFFDE047)
        VideoEffectPreset.BEAT_FLASH -> Color(0xFFFFFFFF)
        VideoEffectPreset.AMV_GLITCH -> Color(0xFF22D3EE)
        VideoEffectPreset.NEON_BORDER -> Color(0xFFEC4899)
    }

    fun effectBadge(preset: VideoEffectPreset): String = when (preset) {
        VideoEffectPreset.NONE -> "OFF"
        VideoEffectPreset.VIGNETTE -> "VIG"
        VideoEffectPreset.SHARPEN -> "HD"
        VideoEffectPreset.SOFT_BLUR -> "BLR"
        VideoEffectPreset.MICRO_SHAKE -> "SHK"
        VideoEffectPreset.CHROMATIC -> "RGB"
        VideoEffectPreset.GLOW_BLOOM -> "GLM"
        VideoEffectPreset.BEAT_FLASH -> "FLS"
        VideoEffectPreset.AMV_GLITCH -> "GLT"
        VideoEffectPreset.NEON_BORDER -> "NEO"
    }

    fun maskBadge(preset: MaskPreset): String = when (preset) {
        MaskPreset.NONE -> "FULL"
        MaskPreset.LINEAR -> "||"
        MaskPreset.CIRCLE -> "●"
        MaskPreset.RECTANGLE -> "▭"
        MaskPreset.FILMSTRIP -> "═"
    }

    fun animBadge(preset: AnimationPreset): String = when (preset) {
        AnimationPreset.NONE -> "—"
        AnimationPreset.FADE_IN -> "◐"
        AnimationPreset.FADE_OUT -> "◑"
        AnimationPreset.ZOOM_IN -> "⊕"
        AnimationPreset.ZOOM_OUT -> "⊖"
        AnimationPreset.FIT_ZOOM -> "⊡"
        AnimationPreset.PAN_LR -> "→"
        AnimationPreset.PAN_RL -> "←"
        AnimationPreset.SLIDE_IN_LEFT -> "⇥"
        AnimationPreset.SLIDE_IN_RIGHT -> "⇤"
        AnimationPreset.PULSE -> "◈"
    }
}
