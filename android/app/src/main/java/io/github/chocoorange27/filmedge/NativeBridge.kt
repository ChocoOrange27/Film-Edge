package io.github.chocoorange27.filmedge

/** Declarations for libfilmedge_native.so. */
object NativeBridge {
    init {
        System.loadLibrary("filmedge_native")
    }

    external fun nativeVersion(): String

    external fun nativeParameterCount(): Int
}
