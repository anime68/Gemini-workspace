package com.donghua.cutstudio.engine

import android.app.ActivityManager
import android.content.Context

enum class DeviceTier(
    val label: String,
    val maxThumbsPerClip: Int,
    val thumbCacheSize: Int,
    val stillCacheSize: Int,
    val previewTickMs: Long
) {
    LOW("Eco (Low-End)", 3, 90, 20, 45L),
    MID("Balanced (Mid)", 6, 180, 40, 33L),
    HIGH("Ultra (High-End)", 10, 320, 72, 16L)
}

/**
 * Adaptive Device Performance Manager (v6.0.0).
 * Zero device locking: runs on Android 8.0+ (API 26+) low-end phones without OOM,
 * and supports manual Eco / Balanced / Ultra override from App Settings.
 */
object DevicePerf {
    private const val PREFS = "donghua_cut_studio_prefs"
    private const val KEY_OVERRIDE = "device_tier_override"

    @Volatile
    private var cachedTier: DeviceTier? = null

    fun getManualOverride(context: Context): DeviceTier? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_OVERRIDE, null) ?: return null
        return runCatching { DeviceTier.valueOf(raw) }.getOrNull()
    }

    fun setManualOverride(context: Context, tier: DeviceTier?) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (tier == null) editor.remove(KEY_OVERRIDE) else editor.putString(KEY_OVERRIDE, tier.name)
        editor.apply()
        cachedTier = null
    }

    fun detectTier(context: Context): DeviceTier {
        getManualOverride(context)?.let { return it }
        cachedTier?.let { return it }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamMb = if (memInfo.totalMem > 0L) memInfo.totalMem / (1024L * 1024L) else 4096L
        val cores = Runtime.getRuntime().availableProcessors()
        val tier = when {
            totalRamMb < 4200L || cores <= 4 -> DeviceTier.LOW
            totalRamMb < 7200L -> DeviceTier.MID
            else -> DeviceTier.HIGH
        }
        cachedTier = tier
        return tier
    }
}
