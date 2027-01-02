package com.donghua.cutstudio.engine

import android.content.Context
import java.io.File

/**
 * v7.0.0 Bengali Font Manager for libass + HarfBuzz shaping.
 * Extracts bundled Hind Siliguri & Noto Sans Bengali TrueType fonts from APK assets
 * into app-private filesDir/fonts/ so FFmpeg libass always renders crisp Bengali
 * conjuncts (juktakkhor) and vowel signs (kar) on every Android device.
 */
object FontManager {
    const val FONT_HIND_SILIGURI = "Hind Siliguri"
    const val FONT_NOTO_BENGALI = "Noto Sans Bengali"

    private val bundledFonts = listOf(
        "HindSiliguri-Regular.ttf",
        "HindSiliguri-Bold.ttf",
        "NotoSansBengali-Regular.ttf",
        "NotoSansBengali-Bold.ttf"
    )

    fun fontsDir(context: Context): File =
        File(context.filesDir, "fonts").apply { if (!exists()) mkdirs() }

    fun ensureFontsExtracted(context: Context): File {
        val dir = fontsDir(context)
        val assets = context.assets
        for (name in bundledFonts) {
            val out = File(dir, name)
            if (out.exists() && out.length() > 10_000L) continue
            runCatching {
                assets.open("fonts/$name").use { inp ->
                    out.outputStream().use { fos -> inp.copyTo(fos) }
                }
            }
        }
        return dir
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
