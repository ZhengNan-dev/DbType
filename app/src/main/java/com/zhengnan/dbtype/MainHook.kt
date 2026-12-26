package com.zhengnan.dbtype

import android.app.Application
import android.content.Context
import android.content.res.AssetManager
import android.inputmethodservice.InputMethodService
import com.zhengnan.dbtype.dict.DbDictBridge
import com.zhengnan.dbtype.hook.DbAiInspirationPanel
import com.zhengnan.dbtype.hook.DbAiVoicePolishHooks
import com.zhengnan.dbtype.hook.DbClipboardEnhancerHooks
import com.zhengnan.dbtype.hook.DbClipboardPanel
import com.zhengnan.dbtype.hook.DbDictHooks
import com.zhengnan.dbtype.hook.DbEditPanelHooks
import com.zhengnan.dbtype.hook.DbEmbeddedSettingsHost
import com.zhengnan.dbtype.hook.DbGestureHooks
import com.zhengnan.dbtype.hook.DbHapticHooks
import com.zhengnan.dbtype.hook.DbInlineAutofillHooks
import com.zhengnan.dbtype.hook.DbKeyboardDrawHooks
import com.zhengnan.dbtype.hook.DbPinyinEditHooks
import com.zhengnan.dbtype.hook.DbResourceHooks
import com.zhengnan.dbtype.hook.DbSoundHooks
import com.zhengnan.dbtype.hook.DbTextEditPanel
import com.zhengnan.dbtype.hook.DbThemeMode
import com.zhengnan.dbtype.hook.DbWindowHooks
import com.zhengnan.dbtype.hook.LspatchMemoryGuard
import com.zhengnan.dbtype.hook.MiuiBottomBarHooks
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.HookEnvironment
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.clearReflectionCaches
import com.zhengnan.dbtype.xposed.findMethod
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.sameAs
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "DbType"
private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
private const val MIUI_PHRASE_PACKAGE = "com.miui.phrase"

class MainHook : XposedModule() {

    private val installedHookTokens = ConcurrentHashMap.newKeySet<String>()
    private var currentProcessName: String = ""
    private var modulePath: String? = null
    private var moduleAssetManager: AssetManager? = null
    private var addAssetPathMethod: Method? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        currentProcessName = param.processName
        HookEnvironment.attach(this, null, TAG)
        modulePath = moduleApplicationInfo.sourceDir
        ModuleRuntime.updateModuleApkPath(modulePath)
        val embedded = frameworkName.contains("LSPatch", ignoreCase = true) ||
            modulePath.orEmpty().contains("lspatch", ignoreCase = true) ||
            modulePath.orEmpty().contains(DOUBAO_PACKAGE)
        ModuleRuntime.markEmbeddedMode(embedded)
        ModuleRuntime.attachModuleAssetManagerProvider(::getModuleAssetManager)
        Log.i(
            "Loaded in ${param.processName}: $frameworkName $frameworkVersion " +
                "($frameworkVersionCode), API $apiVersion, embedded=$embedded"
        )
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        HookEnvironment.updateClassLoader(param.classLoader)
        HookEnvironment.withHookScope("miui.system") {
            MiuiBottomBarHooks.installSystemServerHook()
        }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        val pkg = param.packageName
        HookEnvironment.updateClassLoader(param.classLoader)

        when (pkg) {
            MIUI_PHRASE_PACKAGE -> {
                HookEnvironment.withHookScope("miui.phrase") {
                    MiuiBottomBarHooks.installPhraseValidationHook(
                        param.applicationInfo.sourceDir,
                        param.classLoader
                    )
                }
            }
            DOUBAO_PACKAGE -> {
                val isMainIme = currentProcessName == DOUBAO_PACKAGE
                val isSetting = currentProcessName.endsWith(":Setting", ignoreCase = true) ||
                    currentProcessName.contains(":setting", ignoreCase = true)
                if (!isMainIme && !isSetting) {
                    Log.i("Skip non-IME Doubao process: $currentProcessName")
                    LspatchMemoryGuard.cleanupStaleLibartMappingsIfNeeded(currentProcessName)
                    return
                }
                if (isSetting) {
                    HookEnvironment.withHookScope("doubao.setting") {
                        DbResourceHooks.hookAboutFragmentEntryOnly()
                        DbEmbeddedSettingsHost.hookSettingProcessEntry()
                    }
                    Log.i("Installed DbType settings entry only in $currentProcessName (embedded=${ModuleRuntime.isEmbeddedMode})")
                    LspatchMemoryGuard.cleanupStaleLibartMappingsIfNeeded(currentProcessName)
                    return
                }
                if (!ModuleRuntime.isEmbeddedMode) {
                    runCatching {
                        DbTypeSettings.attachRemotePreferences(getRemotePreferences(DbTypeSettings.PREF_GROUP))
                    }
                }
                installDoubaoWhenReady(pkg)
                HookEnvironment.withHookScope("miui.ime") {
                    MiuiBottomBarHooks.installDoubaoMiuiHooks(param.classLoader)
                }
            }
        }
    }

    private fun installDoubaoWhenReady(pkg: String) {
        fun install(context: Context) {
            if (context.packageName != pkg) return
            if (!installedHookTokens.add("doubao.ready")) return
            HookEnvironment.updateClassLoader(context.classLoader)
            DbTypeSettings.attachHostContext(context)
            if (!ModuleRuntime.isEmbeddedMode && !DbEmbeddedSettingsHost.isStandaloneModuleInstalled(context)) {
                ModuleRuntime.markEmbeddedMode(true)
                Log.i("Auto-detected embedded mode (standalone module package not installed)")
            }
            if (!ModuleRuntime.isEmbeddedMode) {
                runCatching {
                    DbTypeSettings.attachRemotePreferences(getRemotePreferences(DbTypeSettings.PREF_GROUP))
                }
            }
            DbThemeMode.install(context.classLoader)
            HookEnvironment.withHookScope("doubao.settingshost") {
                DbEmbeddedSettingsHost.hookMainProcess()
            }
            HookEnvironment.withHookScope("doubao.window") {
                DbWindowHooks.hookWindowBlur()
            }
            HookEnvironment.withHookScope("doubao.draw") {
                DbKeyboardDrawHooks.hook(::getModuleAssetManager)
            }
            HookEnvironment.withHookScope("doubao.res") {
                DbResourceHooks.hookAll(context.resources, ::getModuleAssetManager)
            }
            HookEnvironment.withHookScope("doubao.autofill") {
                DbInlineAutofillHooks.hook()
            }
            HookEnvironment.withHookScope("doubao.haptic") {
                DbHapticHooks.hook(context)
            }
            HookEnvironment.withHookScope("doubao.sound") {
                DbSoundHooks.hook(context)
            }
            HookEnvironment.withHookScope("doubao.clipboard") {
                DbClipboardEnhancerHooks.hook(context)
            }
            HookEnvironment.withHookScope("doubao.editpanel") {
                DbEditPanelHooks.hook()
                DbTextEditPanel.hook()
                DbClipboardPanel.hook()
            }
            HookEnvironment.withHookScope("doubao.pinyin") {
                DbPinyinEditHooks.hook()
            }
            HookEnvironment.withHookScope("doubao.gesture") {
                DbGestureHooks.hook()
            }
            HookEnvironment.withHookScope("doubao.ai") {
                DbAiInspirationPanel.hook()
                DbAiVoicePolishHooks.hook(context)
            }
            if (currentProcessName == DOUBAO_PACKAGE) {
                HookEnvironment.withHookScope("doubao.dict") {
                    DbDictHooks.hook(context) { groupName ->
                        if (ModuleRuntime.isEmbeddedMode) null
                        else runCatching { getRemotePreferences(groupName) }.getOrNull()
                    }
                }
            }
            Log.i("Success: All DbType hooks installed for $pkg")
            LspatchMemoryGuard.cleanupStaleLibartMappingsIfNeeded(currentProcessName)
        }

        val app = runCatching {
            Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentApplication")
                .apply { isAccessible = true }
                .invoke(null) as? Context
        }.getOrNull()
        if (app != null) {
            install(app)
            return
        }

        HookEnvironment.withHookScope("doubao.attach") {
            findMethod(Application::class.java.name) {
                name == "attach" && parameterTypes.sameAs(Context::class.java)
            }.hookAfter { param ->
                val ctx = param[0] as? Context ?: return@hookAfter
                install(ctx)
            }
        }
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        HookEnvironment.prepareForHotReload()
        val windowOk = DbWindowHooks.prepareForHotReload()
        DbKeyboardDrawHooks.prepareForHotReload()
        DbResourceHooks.prepareForHotReload()
        DbInlineAutofillHooks.prepareForHotReload()
        DbSoundHooks.prepareForHotReload()
        DbEditPanelHooks.prepareForHotReload()
        DbEmbeddedSettingsHost.prepareForHotReload()
        DbTextEditPanel.prepareForHotReload()
        DbClipboardPanel.prepareForHotReload()
        DbPinyinEditHooks.prepareForHotReload()
        DbAiInspirationPanel.prepareForHotReload()
        DbAiVoicePolishHooks.prepareForHotReload()
        DbGestureHooks.prepareForHotReload()
        DbDictHooks.prepareForHotReload()
        DbClipboardEnhancerHooks.prepareForHotReload()
        DbThemeMode.prepareForHotReload()
        MiuiBottomBarHooks.prepareForHotReload()
        DbTypeSettings.prepareForHotReload()
        installedHookTokens.clear()
        clearReflectionCaches()
        runCatching { moduleAssetManager?.close() }
        moduleAssetManager = null
        return windowOk
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        HookEnvironment.attach(this, null, TAG)
        modulePath = moduleApplicationInfo.sourceDir
        ModuleRuntime.updateModuleApkPath(modulePath)
        HookEnvironment.finishHotReload(param.oldHookHandles)
        val app = runCatching {
            Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentApplication")
                .apply { isAccessible = true }
                .invoke(null) as? Context
        }.getOrNull()
        if (app != null && app.packageName == DOUBAO_PACKAGE) {
            HookEnvironment.updateClassLoader(app.classLoader)
            installDoubaoWhenReady(DOUBAO_PACKAGE)
            HookEnvironment.withHookScope("miui.ime") {
                MiuiBottomBarHooks.installDoubaoMiuiHooks(app.classLoader)
            }
            reconcileActiveImeServices()
        }
        Log.i("Hot reload completed for DbType")
    }

    private fun reconcileActiveImeServices() {
        runCatching {
            val atClass = Class.forName("android.app.ActivityThread")
            val at = atClass.getDeclaredMethod("currentActivityThread").apply { isAccessible = true }.invoke(null) ?: return
            val services = atClass.getDeclaredField("mServices").apply { isAccessible = true }.get(at) as? Map<*, *> ?: return
            services.values.filterIsInstance<InputMethodService>().forEach {
                DbWindowHooks.reconcileCurrentInputMethodService(it)
            }
        }
    }

    private fun getModuleAssetManager(): AssetManager {
        moduleAssetManager?.let { return it }
        val resolvedPath = ModuleRuntime.resolveModuleApkPath()
            ?: modulePath
            ?: error("Module apk path unavailable")
        val am = AssetManager::class.java.getDeclaredConstructor().newInstance()
        val addPath = addAssetPathMethod ?: AssetManager::class.java.getMethod("addAssetPath", String::class.java)
            .also { addAssetPathMethod = it }
        check(addPath.invoke(am, resolvedPath) as Int != 0) {
            "Failed to add module asset path: $resolvedPath"
        }
        moduleAssetManager = am
        return am
    }
}
