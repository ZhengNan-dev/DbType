package com.zhengnan.dbtype.hook

import android.content.res.Resources
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 读取豆包输入法当前真实皮肤明暗状态与悬浮模式状态。 */
internal object DbThemeMode {
    private const val APP_GLOBALS_CLASS = "com.bytedance.android.input.basic.IAppGlobals"
    private const val KEYBOARD_JNI_CLASS = "com.bytedance.android.doubaoime.KeyboardJni"

    @Volatile
    private var appGlobalsInstance: Any? = null

    @Volatile
    private var darkModeMethod: Method? = null

    @Volatile
    private var floatingModeMethod: Method? = null

    fun install(classLoader: ClassLoader) {
        resolveDarkModeAccessor(classLoader)
        resolveFloatingAccessor(classLoader)
        DbTypeSettings.setHostDarkModeProvider { readHostDarkMode() }
    }

    private fun resolveDarkModeAccessor(classLoader: ClassLoader) {
        runCatching {
            val clazz = loadClassOrNull(APP_GLOBALS_CLASS, classLoader) ?: return
            val companionField = clazz.declaredFields.firstOrNull { field ->
                Modifier.isStatic(field.modifiers) && field.type.name.startsWith(APP_GLOBALS_CLASS)
            }?.apply { isAccessible = true } ?: return
            val instance = companionField.get(null) ?: return
            val darkMethodCandidates = listOf("z", "y")
            val method = darkMethodCandidates.firstNotNullOfOrNull { candidate ->
                companionField.type.declaredMethods.firstOrNull { m ->
                    !Modifier.isStatic(m.modifiers) &&
                        m.parameterCount == 0 &&
                        m.returnType == Boolean::class.javaPrimitiveType &&
                        m.name == candidate
                }
            }?.apply { isAccessible = true } ?: return
            appGlobalsInstance = instance
            darkModeMethod = method
            Log.i("Success: Resolved Doubao dark mode provider (${companionField.type.name}.${method.name})")
        }.onFailure {
            Log.i("Fallback: Doubao dark mode provider unavailable, using Configuration.uiMode")
        }
    }

    private fun resolveFloatingAccessor(classLoader: ClassLoader) {
        runCatching {
            val jni = loadClassOrNull(KEYBOARD_JNI_CLASS, classLoader) ?: return
            floatingModeMethod = jni.getDeclaredMethod("isFloatingMode").apply { isAccessible = true }
            Log.i("Success: Resolved KeyboardJni.isFloatingMode")
        }.onFailure {
            Log.i("Fallback: KeyboardJni.isFloatingMode unavailable")
        }
    }

    fun readHostDarkMode(): Boolean? {
        val instance = appGlobalsInstance ?: return null
        val method = darkModeMethod ?: return null
        return runCatching { method.invoke(instance) as Boolean }.getOrNull()
    }

    fun isFloatingMode(): Boolean {
        val method = floatingModeMethod ?: return false
        return runCatching { method.invoke(null) as Boolean }.getOrDefault(false)
    }

    fun isDark(resources: Resources? = null): Boolean = DbTypeSettings.isHostDarkMode(resources)

    fun prepareForHotReload() {
        DbTypeSettings.setHostDarkModeProvider(null)
        appGlobalsInstance = null
        darkModeMethod = null
        floatingModeMethod = null
    }
}
