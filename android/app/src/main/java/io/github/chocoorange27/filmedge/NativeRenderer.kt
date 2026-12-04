package io.github.chocoorange27.filmedge

import android.content.res.AssetManager
import android.graphics.Bitmap
import io.github.chocoorange27.filmedge.core.FilmLayout
import io.github.chocoorange27.filmedge.core.ImageSize
import io.github.chocoorange27.filmedge.core.MaterialParams
import java.io.File

/**
 * A thin owner of the native engine's lifetime: it unpacks the shader and font
 * assets once, initialises the backend, and renders frames from the core's
 * payload JSON.
 */
class NativeRenderer(private val assets: AssetManager, private val cacheDir: File) {
    @Volatile
    private var initialised = false

    @Volatile
    var initResult: InitResult? = null
        private set

    /** Copies `shaders/` and `fonts/` out of the APK so the engine can read them. */
    private fun unpack(): Pair<String, String> {
        val root = File(cacheDir, "filmedge-native").apply { mkdirs() }
        fun stage(assetDir: String, into: File) {
            into.mkdirs()
            for (name in assets.list(assetDir).orEmpty()) {
                assets.open("$assetDir/$name").use { input ->
                    File(into, name).outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        val shaders = File(root, "shaders")
        val fonts = File(root, "fonts")
        stage("shaders", shaders)
        stage("fonts/spektra", fonts)
        return shaders.absolutePath to fonts.absolutePath
    }

    @Synchronized
    fun init(): InitResult {
        initResult?.let { existing ->
            if (initialised && existing.usable) return existing
        }
        val (shaders, fonts) = unpack()
        val result = NativeBridge.init(shaders, fonts)
        initResult = result
        initialised = result.usable
        return result
    }

    /**
     * Renders [layout] at [output]'s dimensions. Both bitmaps must be software
     * `ARGB_8888`; the native side premultiplies a straight-alpha source.
     */
    fun render(
        layout: FilmLayout,
        source: Bitmap,
        output: Bitmap,
        image: ImageSize,
        opaquePhoto: Boolean = !source.hasAlpha(),
        forceCpu: Boolean = false,
    ): RenderResult {
        if (!initialised) throw IllegalStateException("NativeRenderer.init() has not succeeded")
        require(source.config == Bitmap.Config.ARGB_8888) { "Source bitmap must be ARGB_8888, was ${source.config}" }
        require(output.config == Bitmap.Config.ARGB_8888) { "Output bitmap must be ARGB_8888, was ${output.config}" }
        val request = MaterialParams.nativeRenderRequest(
            L = layout,
            image = image,
            width = output.width,
            height = output.height,
            opaquePhoto = opaquePhoto,
            fullWidth = source.width,
            fullHeight = source.height,
            premultiplyAlpha = true,
        )
        val payload = MaterialParams.toPayloadJson(layout, request)
        return NativeBridge.renderBitmap(payload, source, output, forceCpu = forceCpu)
    }

    @Synchronized
    fun dispose() {
        NativeBridge.nativeDispose()
        initialised = false
        initResult = null
    }
}
