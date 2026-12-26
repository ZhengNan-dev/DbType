package com.zhengnan.dbtype

import android.content.Context
import android.content.res.AssetManager
import java.io.File
import java.io.InputStream

object ModuleRuntime {
    const val MODULE_VERSION = "1.4.0"

    @Volatile
    private var configuredModuleApkPath: String? = null

    @Volatile
    var isEmbeddedMode: Boolean = false
        private set

    @Volatile
    private var moduleAssetManagerProvider: (() -> AssetManager)? = null

    fun markEmbeddedMode(embedded: Boolean) {
        isEmbeddedMode = embedded
    }

    fun attachModuleAssetManagerProvider(provider: (() -> AssetManager)?) {
        moduleAssetManagerProvider = provider
    }

    /** 获取模块自身独立 AssetManager（供集成版 ComposeView 隔离 0x7f 资源使用）。 */
    fun getModuleAssetManager(): AssetManager? = runCatching {
        moduleAssetManagerProvider?.invoke()
    }.getOrNull()

    /** 优先从模块自身 AssetManager 读取内置资源，失败时回退宿主 Context.assets（兼容单包集成版与独立模块版）。 */
    fun openModuleAsset(context: Context, path: String): InputStream {
        val provider = moduleAssetManagerProvider
        if (provider != null) {
            runCatching { return provider().open(path) }
        }
        return context.assets.open(path)
    }

    fun updateModuleApkPath(path: String?) {
        if (path.isNullOrBlank()) return
        configuredModuleApkPath = path
    }

    fun resolveModuleApkPath(anchorClass: Class<*> = MainHook::class.java): String? {
        configuredModuleApkPath?.takeIf(::isUsableApkPath)?.let { return it }

        val resolvedFromCodeSource = runCatching {
            anchorClass.protectionDomain?.codeSource?.location?.toURI()?.let { File(it).absolutePath }
        }.getOrNull()
        if (isUsableApkPath(resolvedFromCodeSource)) {
            configuredModuleApkPath = resolvedFromCodeSource
            return resolvedFromCodeSource
        }

        val resolvedFromResource = runCatching {
            anchorClass.getResource("${anchorClass.simpleName}.class")
                ?.toString()
                ?.substringAfter("file:")
                ?.substringBefore("!/")
                ?.takeIf(::isUsableApkPath)
        }.getOrNull()
        if (isUsableApkPath(resolvedFromResource)) {
            configuredModuleApkPath = resolvedFromResource
            return resolvedFromResource
        }

        return null
    }

    private fun isUsableApkPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return runCatching { File(path).exists() && File(path).isFile }.getOrDefault(false)
    }
}
