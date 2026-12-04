package io.github.chocoorange27.filmedge.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.chocoorange27.filmedge.core.Catalog
import io.github.chocoorange27.filmedge.core.FontSetMeasurer
import io.github.chocoorange27.filmedge.core.OtfTextWidthMeasurer
import java.io.File

data class ExtractedRuntimeAssets(
    val shaderDir: File,
    val fontDir: File,
)

/**
 * Extracts read-only native assets (SPIR-V shader and Nimbus OTF faces) from
 * APK assets into app-private filesDir so C++ volk/edge_raster can read them
 * by normal filesystem paths.
 */
object AssetExtractor {
    private const val RUNTIME_DIR = "filmedge_runtime"
    private const val STAMP_FILE = ".asset_stamp"

    fun ensureExtracted(context: Context): ExtractedRuntimeAssets {
        val root = File(context.filesDir, RUNTIME_DIR)
        val shaderDir = File(root, "shaders")
        val fontDir = File(root, "fonts/spektra")
        val stamp = File(root, STAMP_FILE)
        val expectedStamp = buildStamp(context)

        val shaderFile = File(shaderDir, "fe_surface.spv")
        val allFontsExist = OtfTextWidthMeasurer.ALL_FILES.all { File(fontDir, it).isFile }
        val upToDate = stamp.isFile &&
            runCatching { stamp.readText().trim() == expectedStamp }.getOrDefault(false) &&
            shaderFile.isFile && shaderFile.length() > 0L &&
            allFontsExist

        if (!upToDate) {
            shaderDir.mkdirs()
            fontDir.mkdirs()
            copyAssetFile(context, "shaders/fe_surface.spv", shaderFile)
            val fontEntries = context.assets.list("fonts/spektra").orEmpty()
            for (name in fontEntries) {
                copyAssetFile(context, "fonts/spektra/$name", File(fontDir, name))
            }
            stamp.writeText(expectedStamp)
        }
        return ExtractedRuntimeAssets(shaderDir = shaderDir, fontDir = fontDir)
    }

    fun loadCatalog(context: Context): Catalog {
        val text = context.assets.open("upstream-data.json").bufferedReader().use { it.readText() }
        return Catalog.parse(text)
    }

    fun loadFontMeasurer(context: Context): FontSetMeasurer {
        val fonts = OtfTextWidthMeasurer.ALL_FILES.associateWith { name ->
            val bytes = context.assets.open("fonts/spektra/$name").use { it.readBytes() }
            OtfTextWidthMeasurer.fromBytes(bytes)
        }
        return FontSetMeasurer(fonts)
    }

    fun readDemoBytes(context: Context): ByteArray =
        context.assets.open("demo-street.jpg").use { it.readBytes() }

    fun readLegalText(context: Context, assetPath: String): String =
        runCatching {
            context.assets.open(assetPath).bufferedReader().use { it.readText() }
        }.getOrDefault("")

    private fun copyAssetFile(context: Context, assetPath: String, destination: File) {
        destination.parentFile?.mkdirs()
        val temp = File(destination.parentFile, "${destination.name}.tmp")
        context.assets.open(assetPath).use { input ->
            temp.outputStream().use { output -> input.copyTo(output) }
        }
        if (destination.exists()) destination.delete()
        if (!temp.renameTo(destination)) {
            temp.copyTo(destination, overwrite = true)
            temp.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun buildStamp(context: Context): String {
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        }.getOrNull()
        val versionCode = info?.longVersionCode ?: 0L
        val lastUpdate = info?.lastUpdateTime ?: 0L
        return "$versionCode:$lastUpdate"
    }
}
