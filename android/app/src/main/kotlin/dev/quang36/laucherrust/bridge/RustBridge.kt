package dev.quang36.laucherrust.bridge

import kotlinx.serialization.json.Json

fun interface ProgressCallback {
    fun onProgress(stage: String, completed: Int, total: Int, message: String)
}

object RustBridge {
    init {
        System.loadLibrary("quang36_launcher_core")
    }

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    external fun nativeInit(dataDir: String): String

    external fun nativeDetectHardware(
        socModel: String,
        hardware: String,
        glRenderer: String,
        totalRamMb: Long,
        cpuCores: Int
    ): String

    external fun nativeSearchModrinth(
        query: String,
        projectType: String,
        loader: String,
        mcVersion: String,
        limit: Int
    ): String

    external fun nativeListMinecraftVersions(includeSnapshots: Boolean): String

    external fun nativeListInstances(dataDir: String): String

    external fun nativeCreateInstance(
        dataDir: String,
        name: String,
        mcVersion: String,
        loader: String,
        loaderVersion: String
    ): String

    external fun nativeInstallVanillaVersion(
        dataDir: String,
        versionId: String,
        callback: ProgressCallback
    ): String

    external fun nativeInstallMrpack(
        dataDir: String,
        instanceId: String,
        mrpackPath: String,
        callback: ProgressCallback
    ): String

    external fun nativeInstallModrinthProject(
        dataDir: String,
        projectSlug: String,
        projectType: String,
        targetInstanceId: String,
        loader: String,
        callback: ProgressCallback
    ): String

    external fun nativeListInstanceMods(
        dataDir: String,
        instanceId: String
    ): String

    external fun nativeToggleInstanceMod(
        dataDir: String,
        instanceId: String,
        filename: String
    ): String

    external fun nativeCreateOfflineProfile(username: String): String

    external fun nativeBuildLaunchSpec(
        dataDir: String,
        instanceId: String,
        socModel: String,
        hardware: String,
        glRenderer: String,
        totalRamMb: Long,
        cpuCores: Int,
        username: String,
        uuid: String,
        accessToken: String
    ): String

    external fun nativeInstallFabric(
        dataDir: String,
        mcVersion: String,
        loaderVersion: String,
        callback: ProgressCallback
    ): String

    external fun nativeInstallFullPackAndShader(
        dataDir: String,
        instanceId: String,
        mcVersion: String,
        shaderSlug: String,
        callback: ProgressCallback
    ): String

    external fun nativeInstallOpenJdkArm64(
        dataDir: String,
        jreKind: String,
        callback: ProgressCallback
    ): String

    external fun nativeImportRuntimeArchive(
        dataDir: String,
        archivePath: String
    ): String

    external fun nativeListInstancePacks(
        dataDir: String,
        instanceId: String,
        subdir: String
    ): String

    external fun nativeDeleteInstancePack(
        dataDir: String,
        instanceId: String,
        subdir: String,
        filename: String
    ): String

    inline fun <reified T> unwrap(rawJson: String): Result<T> {
        return try {
            val env = json.decodeFromString<RustEnvelope<T>>(rawJson)
            if (env.ok && env.data != null) {
                Result.success(env.data)
            } else {
                Result.failure(IllegalStateException(env.error ?: "Unknown Rust bridge error"))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
