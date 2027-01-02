package com.donghua.cutstudio.engine

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * v10.0.0 Thread-Safe Bengali Font Manager for libass + HarfBuzz shaping.
 * Extracts bundled Hind Siliguri & Noto Sans Bengali TrueType fonts using
 * synchronized .tmp -> atomic rename writes with SHA-256 integrity validation.
 */
object FontManager {
    private const val TAG = "FontManager"
    const val FONT_HIND_SILIGURI = "Hind Siliguri"
    const val FONT_NOTO_BENGALI = "Noto Sans Bengali"

    private val extractLock = Any()

    private val bundledFonts = listOf(
        "HindSiliguri-Regular.ttf",
        "HindSiliguri-Bold.ttf",
        "NotoSansBengali-Regular.ttf",
        "NotoSansBengali-Bold.ttf"
    )

    private fun sha256(file: File): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        FileInputStream(file).use { inp ->
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.onFailure { err ->
        Log.e(TAG, "SHA-256 failed for ${file.name}: ${err.message}", err)
    }.getOrNull()

    private fun assetSha256(context: Context, assetPath: String): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        context.assets.open(assetPath).use { inp ->
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.onFailure { err ->
        Log.e(TAG, "Asset SHA-256 failed for $assetPath: ${err.message}", err)
    }.getOrNull()

    fun fontsDir(context: Context): File =
        File(context.applicationContext.filesDir, "fonts").apply {
            if (!exists() && !mkdirs()) {
                Log.e(TAG, "Failed to create fonts directory: $absolutePath")
            }
        }

    fun ensureFontsExtracted(context: Context): File {
        val appCtx = context.applicationContext
        synchronized(extractLock) {
            val dir = fontsDir(appCtx)
            val assets = appCtx.assets
            for (name in bundledFonts) {
                val out = File(dir, name)
                val checksumFile = File(dir, "$name.sha256")
                val expectedHash = assetSha256(appCtx, "fonts/$name")
                val alreadyValid = out.exists() && out.length() > 10_000L &&
                    expectedHash != null &&
                    checksumFile.exists() &&
                    runCatching { checksumFile.readText(Charsets.UTF_8).trim() == expectedHash }.getOrDefault(false) &&
                    sha256(out) == expectedHash

                if (alreadyValid) continue

                val tmp = File(dir, "$name.tmp")
                runCatching {
                    assets.open("fonts/$name").use { inp ->
                        tmp.outputStream().use { fos ->
                            inp.copyTo(fos)
                            fos.flush()
                        }
                    }
                    val actualHash = sha256(tmp)
                    if (expectedHash != null && actualHash != expectedHash) {
                        throw IllegalStateException("Checksum mismatch for $name (expected=$expectedHash actual=$actualHash)")
                    }
                    if (out.exists() && !out.delete()) {
                        tmp.copyTo(out, overwrite = true)
                        tmp.delete()
                    } else if (!tmp.renameTo(out)) {
                        tmp.copyTo(out, overwrite = true)
                        tmp.delete()
                    }
                    if (actualHash != null) {
                        checksumFile.writeText(actualHash, Charsets.UTF_8)
                    }
                }.onFailure { err ->
                    Log.e(TAG, "Failed extracting bundled font $name: ${err.message}", err)
                    runCatching { tmp.delete() }
                }
            }
            return dir
        }
    }

    fun verifyFontsReady(context: Context): Boolean {
        val dir = ensureFontsExtracted(context)
        return bundledFonts.all { name ->
            val f = File(dir, name)
            f.exists() && f.length() > 10_000L
        }
    }

    fun missingFonts(context: Context): List<String> {
        val dir = ensureFontsExtracted(context)
        return bundledFonts.filterNot { name ->
            val f = File(dir, name)
            f.exists() && f.length() > 10_000L
        }
    }
}
