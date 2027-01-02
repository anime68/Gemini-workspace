package com.donghua.cutstudio.engine

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * v7.0.0 In-App 368p Proxy Video Generator (multiple-of-16 aligned!).
 * Uses 640x368 (both divisible by 16) so hardware MediaCodec encoders never fail
 * alignment checks, and falls back gracefully to libx264 ultrafast.
 * Final export ALWAYS renders from the original full-resolution RAW source file.
 */
object ProxyGenerator {
    @Volatile
    private var activeSessionId: Long? = null

    fun cancelActive() {
        activeSessionId?.let { FFmpegKit.cancel(it) }
        activeSessionId = null
    }

    fun proxyFileFor(context: Context, assetId: String): File {
        val dir = File(context.cacheDir, "proxies_v9")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "proxy_${assetId.take(12)}_368p.mp4")
    }

    suspend fun generateProxy360p(
        context: Context,
        assetId: String,
        safUriOrPath: String,
        onStatus: (String) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val out = proxyFileFor(context, assetId)
        val tmp = File(out.parentFile, "${out.name}.tmp.mp4")
        try {
            val input = if (safUriOrPath.startsWith("content://")) {
                FFmpegKitConfig.getSafParameterForRead(context, Uri.parse(safUriOrPath))
            } else if (safUriOrPath.startsWith("file://")) {
                safUriOrPath.removePrefix("file://")
            } else {
                safUriOrPath
            } ?: return@withContext null

            onStatus("Generating 640x368 smooth proxy...")
            val session = FFmpegKit.executeWithArguments(
                arrayOf(
                    "-y", "-i", input,
                    "-vf", "scale=640:368:force_original_aspect_ratio=increase,crop=640:368,setsar=1",
                    "-c:v", "libx264", "-preset", "ultrafast", "-crf", "29",
                    "-g", "15", "-keyint_min", "15", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-b:a", "96k", "-ar", "44100", "-ac", "2", "-movflags", "+faststart",
                    tmp.absolutePath
                )
            )
            activeSessionId = session.sessionId
            if (!ReturnCode.isSuccess(session.returnCode) || !tmp.exists() || tmp.length() < 1024L) {
                runCatching { tmp.delete() }
                return@withContext null
            }
            if (out.exists()) out.delete()
            if (tmp.renameTo(out)) out else null
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            null
        } finally {
            activeSessionId = null
        }
    }

    fun clearProxies(context: Context): Long {
        val dir = File(context.cacheDir, "proxies_v9")
        if (!dir.exists()) return 0L
        val size = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        runCatching { dir.deleteRecursively() }
        return size
    }
}
