package com.donghua.cutstudio.engine

import android.app.ActivityManager
import android.content.Context
import android.util.Log

enum class DeviceTier(
    val label: String,
    val maxThumbsPerClip: Int,
    val thumbCacheMb: Int,
    val stillCacheMb: Int,
    val proxyMaxDim: Int,
    val zoompanUpscale: Int,
    val previewFpsCap: Int,
    val maxConcurrentDecodes: Int,
    val previewTickMs: Long
) {
    LOW(
        label = "Eco (Low-End)",
        maxThumbsPerClip = 3,
        thumbCacheMb = 12,
        stillCacheMb = 8,
        proxyMaxDim = 640,
        zoompanUpscale = 2,
        previewFpsCap = 24,
        maxConcurrentDecodes = 1,
        previewTickMs = 42L
    ),
    MID(
        label = "Balanced (Mid)",
        maxThumbsPerClip = 6,
        thumbCacheMb = 24,
        stillCacheMb = 16,
        proxyMaxDim = 640,
        zoompanUpscale = 3,
        previewFpsCap = 30,
        maxConcurrentDecodes = 2,
        previewTickMs = 33L
    ),
    HIGH(
        label = "Ultra (High-End)",
        maxThumbsPerClip = 10,
        thumbCacheMb = 48,
        stillCacheMb = 24,
        proxyMaxDim = 960,
        zoompanUpscale = 4,
        previewFpsCap = 60,
        maxConcurrentDecodes = 3,
        previewTickMs = 16L
    )
}

/**
 * v10.0.0 Adaptive Device Performance Manager.
 * Fixes RAM fallback bug (uses CPU core count instead of hardcoded 4096 MB)
 * and synchronizes tier detection safely across threads.
 */
object DevicePerf {
    private const val TAG = "DevicePerf"
    private const val PREFS = "donghua_cut_studio_prefs"
    private const val KEY_OVERRIDE = "device_tier_override"
    private val lock = Any()

    @Volatile
    private var cachedTier: DeviceTier? = null

    fun getManualOverride(context: Context): DeviceTier? {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_OVERRIDE, null) ?: return null
        return runCatching { DeviceTier.valueOf(raw) }.getOrNull()
    }

    fun setManualOverride(context: Context, tier: DeviceTier?) {
        synchronized(lock) {
            val editor = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
            if (tier == null) editor.remove(KEY_OVERRIDE) else editor.putString(KEY_OVERRIDE, tier.name)
            editor.apply()
            cachedTier = tier
        }
    }

    fun detectTier(context: Context): DeviceTier {
        getManualOverride(context)?.let { return it }
        cachedTier?.let { return it }
        synchronized(lock) {
            getManualOverride(context)?.let { return it }
            cachedTier?.let { return it }

            val appCtx = context.applicationContext
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val totalRamMb: Long? = runCatching {
                val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val memInfo = ActivityManager.MemoryInfo()
                if (am != null) {
                    am.getMemoryInfo(memInfo)
                    if (memInfo.totalMem > 0L) memInfo.totalMem / (1024L * 1024L) else null
                } else {
                    null
                }
            }.onFailure { err ->
                Log.w(TAG, "Unable to query MemoryInfo, falling back to CPU cores ($cores): ${err.message}")
            }.getOrNull()

            val tier = if (totalRamMb != null) {
                when {
                    totalRamMb <= 4199L || cores <= 4 -> DeviceTier.LOW
                    totalRamMb <= 7199L -> DeviceTier.MID
                    else -> DeviceTier.HIGH
                }
            } else {
                // CPU core-based fallback instead of hardcoded 4096 MB (which misclassified as LOW)
                when {
                    cores <= 4 -> DeviceTier.LOW
                    cores <= 6 -> DeviceTier.MID
                    else -> DeviceTier.HIGH
                }
            }

            cachedTier = tier
            return tier
        }
    }

    fun totalRamMb(context: Context): Long {
        return runCatching {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            if (memInfo.totalMem > 0L) memInfo.totalMem / (1024L * 1024L) else 0L
        }.getOrDefault(0L)
    }
}
