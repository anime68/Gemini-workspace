package com.donghua.cutstudio.engine

import android.content.Context
import android.net.Uri
import android.util.Log
import android.util.LruCache
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * v10.0.0 Streaming PCM Audio Waveform Extractor.
 * Fixes:
 * - Streams PCM in fixed 64 KB chunks instead of loading 19 MB+ into RAM via readBytes()
 * - Replaces 32-bit hashCode() keys with SHA-256
 * - Uses executeWithArgumentsAsync() with AtomicLong session ID
 * - Re-throws CancellationException and cancels native FFmpeg session immediately
 */
object WaveformCache {
    private const val TAG = "WaveformCache"
    private val memoryCache = LruCache<String, FloatArray>(32)
    private val semaphore = Semaphore(1)
    private val activeSessionId = AtomicLong(-1L)

    fun cancelActive() {
        val sid = activeSessionId.getAndSet(-1L)
        if (sid > 0L) FFmpegKit.cancel(sid)
    }

    private fun hashKey(s: String, buckets: Int): String {
        val md = MessageDigest.getInstance("SHA-256")
        val hex = md.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(20)
        return "wf_${hex}_$buckets"
    }

    fun getCached(uriOrPath: String, buckets: Int = 180): FloatArray? =
        memoryCache.get(hashKey(uriOrPath, buckets))

    private fun diskFile(context: Context, key: String): File {
        val dir = File(context.applicationContext.cacheDir, "waveform_cache_v10")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$key.bin")
    }

    private fun decodeFileUri(uriOrPath: String): String =
        if (uriOrPath.startsWith("file://")) {
            Uri.parse(uriOrPath).path ?: Uri.decode(uriOrPath.removePrefix("file://"))
        } else {
            uriOrPath
        }

    private suspend fun executeFfmpegCancelable(args: Array<String>): Boolean =
        suspendCancellableCoroutine { cont ->
            val session = FFmpegKit.executeWithArgumentsAsync(args) { completed ->
                activeSessionId.compareAndSet(completed.sessionId, -1L)
                if (cont.isActive) {
                    cont.resume(ReturnCode.isSuccess(completed.returnCode))
                }
            }
            activeSessionId.set(session.sessionId)
            cont.invokeOnCancellation {
                val sid = session.sessionId
                FFmpegKit.cancel(sid)
                activeSessionId.compareAndSet(sid, -1L)
            }
        }

    private fun streamPeaksFromPcm(pcmFile: File, buckets: Int): FloatArray? {
        val totalSamples = pcmFile.length() / 2L
        if (totalSamples < buckets) return null
        val samplesPerBucket = (totalSamples / buckets.toLong()).coerceAtLeast(1L)

        val peaks = FloatArray(buckets)
        var globalMax = 0.001f
        val readBuf = ByteArray(64 * 1024) // Fixed 64 KB streaming buffer
        var sampleIndex = 0L

        FileInputStream(pcmFile).use { inp ->
            while (true) {
                val bytesRead = inp.read(readBuf)
                if (bytesRead <= 1) break
                val usable = bytesRead - (bytesRead % 2)
                var offset = 0
                while (offset < usable) {
                    val lo = readBuf[offset].toInt() and 0xFF
                    val hi = readBuf[offset + 1].toInt()
                    val sample = (hi shl 8) or lo
                    val amp = abs(sample) / 32768f
                    val bucket = ((sampleIndex / samplesPerBucket).toInt()).coerceIn(0, buckets - 1)
                    if (amp > peaks[bucket]) peaks[bucket] = amp
                    if (amp > globalMax) globalMax = amp
                    sampleIndex++
                    offset += 2
                }
            }
        }

        return FloatArray(buckets) { i ->
            (peaks[i] / globalMax).coerceIn(0.06f, 1.0f)
        }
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
                val tmpPcm = File(context.applicationContext.cacheDir, "wf_tmp_${System.nanoTime()}.pcm")
                try {
                    val input = if (uriOrPath.startsWith("content://")) {
                        FFmpegKitConfig.getSafParameterForRead(context.applicationContext, Uri.parse(uriOrPath))
                    } else {
                        decodeFileUri(uriOrPath)
                    } ?: return@withPermit null

                    val ok = executeFfmpegCancelable(
                        arrayOf(
                            "-y", "-i", input,
                            "-vn", "-ac", "1", "-ar", "8000",
                            "-f", "s16le", "-acodec", "pcm_s16le",
                            "-t", "1200",
                            tmpPcm.absolutePath
                        )
                    )
                    if (!ok || !tmpPcm.exists() || tmpPcm.length() < 64L) {
                        return@withPermit null
                    }

                    val normalized = streamPeaksFromPcm(tmpPcm, buckets) ?: return@withPermit null
                    memoryCache.put(key, normalized)
                    runCatching {
                        val outBuf = ByteBuffer.allocate(buckets * 4).order(ByteOrder.LITTLE_ENDIAN)
                        normalized.forEach { outBuf.putFloat(it) }
                        df.writeBytes(outBuf.array())
                    }
                    normalized
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(TAG, "Waveform extraction failed for $uriOrPath: ${e.message}")
                    null
                } finally {
                    runCatching { tmpPcm.delete() }
                }
            }
        }
    }

    fun clearCache(context: Context) {
        cancelActive()
        memoryCache.evictAll()
        runCatching { File(context.applicationContext.cacheDir, "waveform_cache_v10").deleteRecursively() }
    }
}
