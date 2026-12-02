package dev.quang36.laucherrust.runtime

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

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
        val libJava17 = File(jreDir, "lib/server/libjvm.so")
        val libJava8 = File(jreDir, "lib/aarch64/server/libjvm.so")
        val nativeBridge = File(dataDir, "runtime/native/libpojavexec.so")

        return RuntimeStatus(
            hasJre = libJava17.exists() || libJava8.exists(),
            hasNativeBridge = nativeBridge.exists(),
            jrePath = jreDir.absolutePath,
            nativeBridgePath = nativeBridge.absolutePath
        )
    }

    fun copySafUriToCache(context: Context, uri: Uri, cacheDir: File): File? {
        cacheDir.mkdirs()
        val displayName = queryDisplayName(context, uri) ?: "runtime_import.zip"
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dest = File(cacheDir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        } ?: return null
        return dest
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }
}
