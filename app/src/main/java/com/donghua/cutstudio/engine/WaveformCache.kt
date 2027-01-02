package com.donghua.cutstudio.engine

import android.content.Context
import android.net.Uri
import android.util.LruCache
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * v6.0.0 Real PCM Audio Waveform Extractor.
 * Decodes audio to tiny mono 8kHz s16le PCM via FFmpegKit into app cache,
 * downsamples into normalized amplitude peaks [0f..1f], and caches in memory + disk
 * so timeline audio clips display real speech/beat waveforms at 60 FPS.
 */
object WaveformCache {
    private val memoryCache = LruCache<String, FloatArray>(32)
    private val semaphore = Semaphore(1)

    private fun hashKey(s: String, buckets: Int): String = "wf_${Integer.toHexString(s.hashCode())}_$buckets"

    fun getCached(uriOrPath: String, buckets: Int = 180): FloatArray? =
        memoryCache.get(hashKey(uriOrPath, buckets))

    private fun diskFile(context: Context, key: String): File {
        val dir = File(context.cacheDir, "waveform_cache_v6")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$key.bin")
    }

    suspend fun loadWaveform(
        context: Context,
        uriOrPath: String,
        buckets: Int = 180
    ): FloatArray? {
        val key = hashKey(uriOrPath, buckets)
        memoryCache.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            val df = diskFile(context, key)
            if (df.exists() && df.length() == (buckets * 4L)) {
                val cached = runCatching {
                    val bytes = df.readBytes()
                    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    FloatArray(buckets) { buf.float.coerceIn(0f, 1f) }
                }.getOrNull()
                if (cached != null) {
                    memoryCache.put(key, cached)
                    return@withContext cached
                }
            }

            semaphore.withPermit {
                memoryCache.get(key)?.let { return@withPermit it }
                val tmpPcm = File(context.cacheDir, "wf_tmp_${System.nanoTime()}.pcm")
                try {
                    val input = if (uriOrPath.startsWith("content://")) {
                        FFmpegKitConfig.getSafParameterForRead(context, Uri.parse(uriOrPath))
                    } else if (uriOrPath.startsWith("file://")) {
                        uriOrPath.removePrefix("file://")
                    } else {
                        uriOrPath
                    } ?: return@withPermit null

                    val session = FFmpegKit.executeWithArguments(
                        arrayOf(
                            "-y", "-i", input,
                            "-vn", "-ac", "1", "-ar", "8000",
                            "-f", "s16le", "-acodec", "pcm_s16le",
                            "-t", "1200", // cap at 20 min for safety on low-end phones
                            tmpPcm.absolutePath
                        )
                    )
                    if (!ReturnCode.isSuccess(session.returnCode) || !tmpPcm.exists() || tmpPcm.length() < 64L) {
                        return@withPermit null
                    }

                    val bytes = tmpPcm.readBytes()
                    val sampleCount = bytes.size / 2
                    if (sampleCount < buckets) return@withPermit null

                    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    val peaks = FloatArray(buckets)
                    val perBucket = (sampleCount / buckets).coerceAtLeast(1)
                    var globalMax = 0.001f

                    for (b in 0 until buckets) {
                        val start = b * perBucket
                        val end = minOf(sampleCount, start + perBucket)
                        var maxAmp = 0f
                        // Stride sampling for ultra-fast extraction
                        val stride = maxOf(1, (end - start) / 64)
                        var i = start
                        while (i < end) {
                            val s = abs(buf.getShort(i * 2).toInt()) / 32768f
                            if (s > maxAmp) maxAmp = s
                            i += stride
                        }
                        peaks[b] = maxAmp
                        if (maxAmp > globalMax) globalMax = maxAmp
                    }

                    val normalized = FloatArray(buckets) { i ->
                        (peaks[i] / globalMax).coerceIn(0.06f, 1.0f)
                    }

                    memoryCache.put(key, normalized)
                    runCatching {
                        val outBuf = ByteBuffer.allocate(buckets * 4).order(ByteOrder.LITTLE_ENDIAN)
                        normalized.forEach { outBuf.putFloat(it) }
                        df.writeBytes(outBuf.array())
                    }
                    normalized
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { tmpPcm.delete() }
                }
            }
        }
    }

    fun clearCache(context: Context) {
        memoryCache.evictAll()
        runCatching { File(context.cacheDir, "waveform_cache_v6").deleteRecursively() }
    }
}
