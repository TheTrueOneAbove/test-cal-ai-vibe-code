package com.mcpegsr.app

import android.content.pm.PackageManager
import android.os.Build
import com.mcpegsr.core.GameFiles
import java.io.File

/** Finds the installed Minecraft and reads `Upscaling.material.bin` out of its own APK files. */
object MinecraftLocator {
    const val PACKAGE = "com.mojang.minecraftpe"

    data class Installed(val packageName: String, val versionName: String?, val apks: List<File>)

    fun find(pm: PackageManager): Installed? = try {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION") pm.getPackageInfo(PACKAGE, 0)
        }
        val app = info.applicationInfo ?: return null
        val apks = (listOf(app.sourceDir) + (app.splitSourceDirs?.toList() ?: emptyList()))
            .filterNotNull().map(::File)
        Installed(PACKAGE, info.versionName, apks)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Base APK first, then split APKs (asset packs may carry the renderer files). */
    fun readMaterial(installed: Installed): ByteArray? =
        installed.apks.filter { it.canRead() }.firstNotNullOfOrNull { apk ->
            runCatching { GameFiles.fromApk(apk) }.getOrNull()
        }
}
