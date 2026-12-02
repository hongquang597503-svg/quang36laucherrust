package dev.quang36.laucherrust.runtime

import java.io.File

data class RuntimeStatus(
    val hasJre: Boolean = false,
    val hasNativeBridge: Boolean = false,
    val jrePath: String = "",
    val nativeBridgePath: String = ""
) {
    val readyForJvmLaunch: Boolean
        get() = hasJre && hasNativeBridge
}

object RuntimeManager {
    /**
     * Checks whether the ARM64 OpenJDK runtime and Pojav/Zalith-compatible native LWJGL/renderer
     * shared libraries have been installed into the app's runtime directory.
     */
    fun inspectRuntime(dataDir: File): RuntimeStatus {
        val jreDir = File(dataDir, "runtime/jre-arm64")
        val libJava = File(jreDir, "lib/server/libjvm.so")
        val nativeBridge = File(dataDir, "runtime/native/libpojavexec.so")

        return RuntimeStatus(
            hasJre = libJava.exists(),
            hasNativeBridge = nativeBridge.exists(),
            jrePath = jreDir.absolutePath,
            nativeBridgePath = nativeBridge.absolutePath
        )
    }
}
