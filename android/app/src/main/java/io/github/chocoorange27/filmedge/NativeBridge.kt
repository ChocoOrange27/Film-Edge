package io.github.chocoorange27.filmedge

import android.graphics.Bitmap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The engine's reply to [NativeBridge.nativeInit]. */
@Serializable
data class InitResult(
    val backend: String = "",
    val gpu: String = "",
    @SerialName("maxStorageBufferRange") val maxStorageBufferRange: Double = 0.0,
    @SerialName("vulkanError") val vulkanError: String = "",
    val error: String = "",
) {
    val usable: Boolean get() = error.isEmpty() && backend.isNotEmpty()
}

/** The engine's reply to [NativeBridge.nativeRenderBitmap]. */
@Serializable
data class RenderResult(
    val backend: String = "",
    val gpu: String = "",
    val seconds: Double = 0.0,
    @SerialName("fallbackReason") val fallbackReason: String = "",
    val error: String = "",
) {
    val ok: Boolean get() = error.isEmpty()
}

/** Declarations for libfilmedge_native.so. */
object NativeBridge {
    private val json = Json { ignoreUnknownKeys = true }

    init {
        System.loadLibrary("filmedge_native")
    }

    external fun nativeVersion(): String

    external fun nativeParameterCount(): Int

    external fun nativeInit(shaderDir: String, fontDir: String): String

    external fun nativeRenderBitmap(
        payloadJson: String,
        proxyRgba: ByteArray?,
        proxyWidth: Int,
        proxyHeight: Int,
        sourceBitmap: Bitmap,
        outBitmap: Bitmap,
        forceCpu: Boolean,
    ): String

    external fun nativeDispose()

    fun init(shaderDir: String, fontDir: String): InitResult =
        json.decodeFromString(nativeInit(shaderDir, fontDir))

    fun renderBitmap(
        payloadJson: String,
        sourceBitmap: Bitmap,
        outBitmap: Bitmap,
        proxyRgba: ByteArray? = null,
        proxyWidth: Int = 0,
        proxyHeight: Int = 0,
        forceCpu: Boolean = false,
    ): RenderResult = json.decodeFromString(
        nativeRenderBitmap(payloadJson, proxyRgba, proxyWidth, proxyHeight, sourceBitmap, outBitmap, forceCpu)
    )
}
