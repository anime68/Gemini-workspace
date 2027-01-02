package com.donghua.cutstudio.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * v10.0.0 Byte-Weighted RGB_565 Pooled Thumbnail & Still-Frame Engine.
 * Fixes:
 * - Releases MediaMetadataRetriever immediately on setDataSource failure
 * - Bounds retriever pool & lock maps (LRU eviction, max 6 retrievers)
 * - Uses API 27+ getScaledFrameAtTime() to halve peak decode RAM
 * - Byte-weighted LruCache sized to DevicePerf tier (12 / 24 / 48 MB) using RGB_565
 * - Suspending Mutex instead of blocking synchronized() locks on IO threads
 * - SHA-256 cache keys instead of 32-bit hashCode()
 */
object ThumbnailCache {
    private const val TAG = "ThumbnailCache"
    private const val MAX_RETRIEVER_POOL = 6
    private const val MAX_LOCK_ENTRIES = 32

    @Volatile
    private var configuredThumbMb = 24
    @Volatile
    private var configuredStillMb = 16
    @Volatile
    private var thumbCache: LruCache<String, Bitmap> = createBitmapCache(configuredThumbMb)
    @Volatile
    private var stillCache: LruCache<String, Bitmap> = createBitmapCache(configuredStillMb)
    @Volatile
    private var semaphore = Semaphore(2)
    @Volatile
    private var currentPermits = 2

    private val poolMutex = Mutex()
    private val retrieverPool = object : LinkedHashMap<String, MediaMetadataRetriever>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaMetadataRetriever>?): Boolean {
            if (size > MAX_RETRIEVER_POOL && eldest != null) {
                runCatching { eldest.value.release() }
                return true
            }
            return false
        }
    }
    private val extractLocks = ConcurrentHashMap<String, Mutex>()

    private fun createBitmapCache(maxMb: Int): LruCache<String, Bitmap> {
        val maxKb = (maxMb.coerceAtLeast(4) * 1024)
        return object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    fun configureForTier(context: Context) {
        val tier = DevicePerf.detectTier(context)
        if (tier.thumbCacheMb != configuredThumbMb) {
            configuredThumbMb = tier.thumbCacheMb
            thumbCache = createBitmapCache(configuredThumbMb)
        }
        if (tier.stillCacheMb != configuredStillMb) {
            configuredStillMb = tier.stillCacheMb
            stillCache = createBitmapCache(configuredStillMb)
        }
        if (tier.maxConcurrentDecodes != currentPermits) {
            currentPermits = tier.maxConcurrentDecodes.coerceIn(1, 3)
            semaphore = Semaphore(currentPermits)
        }
    }

    private fun sha256Short(s: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(20)
    }

    fun keyForThumb(uriString: String, timeMs: Long): String {
        val bucket = (timeMs.coerceAtLeast(0L) / 500L) * 500L
        return "t_${sha256Short(uriString)}_$bucket"
    }

    fun keyForStill(uriString: String, timeMs: Long): String {
        val bucket = (timeMs.coerceAtLeast(0L) / 100L) * 100L
        return "s_${sha256Short(uriString)}_$bucket"
    }

    fun getCached(uriString: String, timeMs: Long): Bitmap? =
        thumbCache.get(keyForThumb(uriString, timeMs))

    fun getCachedStill(uriString: String, timeMs: Long): Bitmap? =
        stillCache.get(keyForStill(uriString, timeMs))

    private fun mutexFor(uriString: String): Mutex {
        if (extractLocks.size > MAX_LOCK_ENTRIES) {
            val iter = extractLocks.keys.iterator()
            while (extractLocks.size > MAX_LOCK_ENTRIES / 2 && iter.hasNext()) {
                val k = iter.next()
                val m = extractLocks[k]
                if (m != null && !m.isLocked) iter.remove()
            }
        }
        return extractLocks.getOrPut(uriString) { Mutex() }
    }

    private suspend fun getOrCreateRetriever(context: Context, uriString: String): MediaMetadataRetriever? =
        poolMutex.withLock {
            retrieverPool[uriString]?.let { return@withLock it }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context.applicationContext, Uri.parse(uriString))
                retrieverPool[uriString] = retriever
                retriever
            } catch (e: Exception) {
                Log.w(TAG, "setDataSource failed for $uriString: ${e.message}")
                runCatching { retriever.release() }
                null
            }
        }

    private suspend fun evictRetriever(uriString: String) = poolMutex.withLock {
        retrieverPool.remove(uriString)?.let { runCatching { it.release() } }
    }

    private fun diskFile(context: Context, key: String): File {
        val dir = File(context.applicationContext.cacheDir, "frame_cache_v10")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$key.jpg")
    }

    private fun toRgb565(src: Bitmap): Bitmap {
        if (src.config == Bitmap.Config.RGB_565) return src
        return runCatching {
            src.copy(Bitmap.Config.RGB_565, false).also {
                if (it != src) src.recycle()
            }
        }.getOrDefault(src)
    }

    private suspend fun extractScaledFrame(
        context: Context,
        uriString: String,
        timeMs: Long,
        targetW: Int,
        targetH: Int,
        exact: Boolean
    ): Bitmap? {
        val lock = mutexFor(uriString)
        return lock.withLock {
            val opt = if (exact) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            val timeUs = timeMs.coerceAtLeast(0L) * 1000L

            suspend fun attempt(): Bitmap? {
                val r = getOrCreateRetriever(context, uriString) ?: return null
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    r.getScaledFrameAtTime(timeUs, opt, targetW, targetH)
                } else {
                    r.getFrameAtTime(timeUs, opt)
                }
            }

            val bmp = try {
                attempt()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                evictRetriever(uriString)
                try {
                    attempt()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Exception) {
                    Log.w(TAG, "Frame retry failed for $uriString @ ${timeMs}ms: ${err.message}")
                    null
                }
            } ?: return@withLock null

            // Preserve exact source aspect ratio
            val scaleFactor = minOf(
                targetW.toFloat() / bmp.width.coerceAtLeast(1),
                targetH.toFloat() / bmp.height.coerceAtLeast(1),
                1f
            )
            val newW = (bmp.width * scaleFactor).toInt().coerceAtLeast(1)
            val newH = (bmp.height * scaleFactor).toInt().coerceAtLeast(1)
            val scaled = if (newW != bmp.width || newH != bmp.height) {
                Bitmap.createScaledBitmap(bmp, newW, newH, true).also {
                    if (it != bmp) bmp.recycle()
                }
            } else {
                bmp
            }
            toRgb565(scaled)
        }
    }

    private fun decodeDiskRgb565(file: File): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    suspend fun loadFrame(context: Context, uriString: String, timeMs: Long): Bitmap? {
        configureForTier(context)
        val k = keyForThumb(uriString, timeMs)
        thumbCache.get(k)?.let { return it }

        return withContext(Dispatchers.IO) {
            val df = diskFile(context, k)
            if (df.exists() && df.length() > 100L) {
                decodeDiskRgb565(df)?.let { diskBmp ->
                    thumbCache.put(k, diskBmp)
                    return@withContext diskBmp
                }
            }

            semaphore.withPermit {
                thumbCache.get(k)?.let { return@withPermit it }
                val bmp = extractScaledFrame(context, uriString, timeMs, 144, 81, exact = false)
                    ?: return@withPermit null
                thumbCache.put(k, bmp)
                runCatching {
                    FileOutputStream(df).use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 72, out)
                    }
                }
                bmp
            }
        }
    }

    suspend fun loadStillFrame(context: Context, uriString: String, timeMs: Long): Bitmap? {
        configureForTier(context)
        val k = keyForStill(uriString, timeMs)
        stillCache.get(k)?.let { return it }

        return withContext(Dispatchers.IO) {
            val df = diskFile(context, k)
            if (df.exists() && df.length() > 200L) {
                decodeDiskRgb565(df)?.let { diskBmp ->
                    stillCache.put(k, diskBmp)
                    return@withContext diskBmp
                }
            }

            semaphore.withPermit {
                stillCache.get(k)?.let { return@withPermit it }
                val bmp = extractScaledFrame(context, uriString, timeMs, 640, 360, exact = false)
                    ?: return@withPermit null
                stillCache.put(k, bmp)
                runCatching {
                    FileOutputStream(df).use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    }
                }
                bmp
            }
        }
    }

    suspend fun releaseAll() {
        poolMutex.withLock {
            retrieverPool.values.forEach { runCatching { it.release() } }
            retrieverPool.clear()
        }
        extractLocks.clear()
        thumbCache.evictAll()
        stillCache.evictAll()
    }
}
