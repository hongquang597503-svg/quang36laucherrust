package dev.quang36.laucherrust.runtime

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

data class RuntimeStatus(
    val hasJre: Boolean = false,
    val jreMajorVersion: Int = 0,
    val hasNativeBridge: Boolean = false,
    val hasComponents: Boolean = false,
    val jrePath: String = "",
    val nativeBridgePath: String = ""
) {
    val readyForJvmLaunch: Boolean
        get() = hasJre && hasNativeBridge

    fun matchesRequiredJava(requiredMajor: Int): Boolean {
        if (!hasJre) return false
        if (jreMajorVersion <= 0) return true
        if (requiredMajor <= 8) return jreMajorVersion == 8
        return jreMajorVersion >= requiredMajor
    }
}

object RuntimeManager {
    private val COMPONENT_ASSET_DIRS = listOf(
        "components/caciocavallo",
        "components/caciocavallo17",
        "components/lwjgl3",
        "components/security",
        "components/arc_dns_injector"
    )

    /**
     * Checks whether the ARM64 OpenJDK runtime, major Java version, and bundled/imported Pojav + MobileGlues
     * native libraries are present.
     */
    fun inspectRuntime(context: Context, dataDir: File): RuntimeStatus {
        val jreDir = File(dataDir, "runtime/jre-arm64")
        val libJava17 = File(jreDir, "lib/server/libjvm.so")
        val libJava8 = File(jreDir, "lib/aarch64/server/libjvm.so")
        val libArm64 = File(jreDir, "lib/arm64/server/libjvm.so")
        val hasJre = libJava17.exists() || libJava8.exists() || libArm64.exists()
        val jreMajor = if (hasJre) detectJreMajorVersion(jreDir, libJava8.exists()) else 0

        val apkNativeDir = File(context.applicationInfo.nativeLibraryDir)
        val bundledBridge = File(apkNativeDir, "libpojavexec.so")
        val importedBridge = File(dataDir, "runtime/native/libpojavexec.so")
        val hasBridge = bundledBridge.exists() || importedBridge.exists()
        val bridgePath = if (bundledBridge.exists()) bundledBridge.absolutePath else importedBridge.absolutePath

        val lwjglJar = File(dataDir, "components/lwjgl3/lwjgl-glfw-classes.jar")
        val cacio17Dir = File(dataDir, "components/caciocavallo17")
        val hasComponents = lwjglJar.exists() && cacio17Dir.isDirectory

        return RuntimeStatus(
            hasJre = hasJre,
            jreMajorVersion = jreMajor,
            hasNativeBridge = hasBridge,
            hasComponents = hasComponents,
            jrePath = jreDir.absolutePath,
            nativeBridgePath = bridgePath
        )
    }

    private fun detectJreMajorVersion(jreDir: File, isLegacyAarch64Layout: Boolean): Int {
        val releaseFile = File(jreDir, "release")
        if (releaseFile.isFile) {
            val content = runCatching { releaseFile.readText() }.getOrDefault("")
            val line = content.lineSequence().firstOrNull { it.startsWith("JAVA_VERSION=") }
            if (line != null) {
                val ver = line.substringAfter('=').trim().trim('"')
                return when {
                    ver.startsWith("1.8") -> 8
                    else -> ver.substringBefore('.').toIntOrNull() ?: 17
                }
            }
        }
        if (isLegacyAarch64Layout || File(jreDir, "lib/rt.jar").exists()) return 8
        return if (File(jreDir, "lib/modules").exists()) 17 else 0
    }

    /**
     * Unpacks bundled Pojav components (caciocavallo, lwjgl-glfw-classes.jar, security policies,
     * arc_dns_injector, resolv.conf) from APK assets into [dataDir].
     */
    fun ensureBundledComponents(context: Context, dataDir: File): Boolean {
        return runCatching {
            dataDir.mkdirs()
            val lwjglMarker = File(dataDir, "components/lwjgl3/lwjgl-glfw-classes.jar")
            val resolvDest = File(dataDir, "resolv.conf")
            if (!resolvDest.exists()) {
                copySingleAssetIfPresent(context, "resolv.conf", resolvDest)
            }
            if (!lwjglMarker.exists()) {
                for (dir in COMPONENT_ASSET_DIRS) {
                    copyAssetTree(context, dir, File(dataDir, dir))
                }
            }
            lwjglMarker.exists()
        }.getOrDefault(false)
    }

    private fun copyAssetTree(context: Context, assetPath: String, destDir: File) {
        val entries = context.assets.list(assetPath) ?: return
        if (entries.isEmpty()) {
            copySingleAssetIfPresent(context, assetPath, destDir)
            return
        }
        destDir.mkdirs()
        for (entry in entries) {
            val childAsset = "$assetPath/$entry"
            val subEntries = context.assets.list(childAsset)
            if (subEntries != null && subEntries.isNotEmpty()) {
                copyAssetTree(context, childAsset, File(destDir, entry))
            } else {
                copySingleAssetIfPresent(context, childAsset, File(destDir, entry))
            }
        }
    }

    private fun copySingleAssetIfPresent(context: Context, assetPath: String, destFile: File) {
        destFile.parentFile?.mkdirs()
        context.assets.open(assetPath).use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        }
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
