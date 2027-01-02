package com.donghua.cutstudio.engine

import android.content.Context
import android.net.Uri
import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

/**
 * v10.0.0 Aspect-Preserving Hardware-Accelerated Proxy Generator.
 * Fixes:
 * - Uses executeWithArgumentsAsync() so cancellation stops native encoding immediately
 * - Uses h264_mediacodec (-pix_fmt nv12, 16-aligned dimensions) with libx264 ultrafast fallback
 * - Preserves source aspect ratio (NO destructive crop!)
 * - URL-decodes file:// URIs safely
 * - Uses DevicePerf tier proxyMaxDim (640 / 640 / 960)
 */
object ProxyGenerator {
    private const val TAG = "ProxyGenerator"
    private val activeSessionId = AtomicLong(-1L)

    fun cancelActive() {
        val sid = activeSessionId.getAndSet(-1L)
        if (sid > 0L) FFmpegKit.cancel(sid)
    }

    fun proxyFileFor(context: Context, assetId: String, maxDim: Int = 640): File {
        val dir = File(context.applicationContext.cacheDir, "proxies_v10")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "proxy_${assetId.take(12)}_${maxDim}p.mp4")
    }

    private fun resolveInput(context: Context, safUriOrPath: String): String? = when {
        safUriOrPath.startsWith("content://") ->
            FFmpegKitConfig.getSafParameterForRead(context.applicationContext, Uri.parse(safUriOrPath))
        safUriOrPath.startsWith("file://") ->
            Uri.parse(safUriOrPath).path ?: Uri.decode(safUriOrPath.removePrefix("file://"))
        else -> safUriOrPath
    }

    private suspend fun executeAsync(args: Array<String>): Boolean =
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

    suspend fun generateProxy360p(
        context: Context,
        assetId: String,
        safUriOrPath: String,
        onStatus: (String) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val tier = DevicePerf.detectTier(context)
        val maxDim = (tier.proxyMaxDim / 16) * 16 // Strictly 16-aligned for MediaCodec
        val out = proxyFileFor(context, assetId, maxDim)
        val tmp = File(out.parentFile, "${out.name}.tmp.mp4")
        try {
            // Preserve source aspect ratio & round both dimensions down to multiple of 16
            val scaleFilter = "scale='if(gte(iw,ih),min($maxDim,trunc(iw/16)*16),-16)':'if(gte(iw,ih),-16,min($maxDim,trunc(ih/16)*16))':force_original_aspect_ratio=decrease,scale='trunc(iw/16)*16':'trunc(ih/16)*16',setsar=1"

            // Pass 1: Hardware MediaCodec H.264 (nv12)
            val hwInput = resolveInput(context, safUriOrPath) ?: return@withContext null
            onStatus("Generating ${maxDim}p HW proxy...")
            val hwOk = executeAsync(
                arrayOf(
                    "-y", "-i", hwInput,
                    "-vf", scaleFilter,
                    "-c:v", "h264_mediacodec", "-b:v", "2200k",
                    "-g", "15", "-pix_fmt", "nv12",
                    "-c:a", "aac", "-b:a", "96k", "-ar", "44100", "-ac", "2",
                    "-movflags", "+faststart",
                    tmp.absolutePath
                )
            )
            if (hwOk && tmp.exists() && tmp.length() > 1024L) {
                return@withContext commitProxy(tmp, out)
            }
            runCatching { tmp.delete() }

            // Pass 2: Software libx264 ultrafast fallback (fresh SAF FD!)
            val swInput = resolveInput(context, safUriOrPath) ?: return@withContext null
            onStatus("Generating ${maxDim}p smooth proxy...")
            val swOk = executeAsync(
                arrayOf(
                    "-y", "-i", swInput,
                    "-vf", scaleFilter,
                    "-c:v", "libx264", "-preset", "ultrafast", "-crf", "28",
                    "-g", "15", "-keyint_min", "15", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-b:a", "96k", "-ar", "44100", "-ac", "2",
                    "-movflags", "+faststart",
                    tmp.absolutePath
                )
            )
            if (swOk && tmp.exists() && tmp.length() > 1024L) {
                return@withContext commitProxy(tmp, out)
            }
            runCatching { tmp.delete() }
            null
        } catch (ce: CancellationException) {
            runCatching { tmp.delete() }
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Proxy generation failed for $assetId: ${e.message}", e)
            runCatching { tmp.delete() }
            null
        } finally {
            activeSessionId.set(-1L)
        }
    }

    private fun commitProxy(tmp: File, out: File): File? {
        if (out.exists()) out.delete()
        return if (tmp.renameTo(out)) out else {
            runCatching {
                tmp.copyTo(out, overwrite = true)
                tmp.delete()
                out
            }.getOrNull()
        }
    }

    fun clearProxies(context: Context): Long {
        cancelActive()
        val dir = File(context.applicationContext.cacheDir, "proxies_v10")
        if (!dir.exists()) return 0L
        val size = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        runCatching { dir.deleteRecursively() }
        return size
    }
}
