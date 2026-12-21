package com.zhengnan.dbtype

import android.app.Application
import android.util.Log
import com.zhengnan.dbtype.settings.DbTypeSettings
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.HotReloadResult
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet

class ModuleApplication : Application(), XposedServiceHelper.OnServiceListener {

    data class FrameworkStatus(
        val connected: Boolean = false,
        val frameworkName: String = "",
        val frameworkVersion: String = "",
        val apiVersion: Int = 0,
        val hostActive: Boolean = false,
        val hostProcess: String = "",
        val scopeGranted: Boolean = false
    )

    companion object {
        private const val TAG = "DbType.Service"
        private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"

        @Volatile
        var xposedService: XposedService? = null
            private set

        @Volatile
        var status: FrameworkStatus = FrameworkStatus()
            private set

        private val statusListeners = CopyOnWriteArraySet<(FrameworkStatus) -> Unit>()

        fun addStatusListener(listener: (FrameworkStatus) -> Unit) {
            statusListeners.add(listener)
            listener(status)
        }

        fun removeStatusListener(listener: (FrameworkStatus) -> Unit) {
            statusListeners.remove(listener)
        }

        private fun updateStatus(next: FrameworkStatus) {
            status = next
            statusListeners.forEach { runCatching { it(next) } }
        }
    }

    override fun onCreate() {
        super.onCreate()
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        xposedService = service
        runCatching {
            val remote = runCatching { service.getRemotePreferences(DbTypeSettings.PREF_GROUP) }.getOrNull()
            if (remote != null) {
                DbTypeSettings.syncLocalToRemoteIfNeeded(this, remote)
            }
            refreshStatus(service)
            service.runningTargets
                .filter { it.state == HookedTarget.State.STALE }
                .forEach { target ->
                    runCatching {
                        service.hotReloadModule(target, null) { reloaded, result ->
                            if (result.status == HotReloadResult.Status.SUCCEEDED) {
                                Log.i(TAG, "Hot reloaded ${reloaded.processName}")
                                refreshStatus(service)
                            }
                        }
                    }
                }
        }.onFailure { error ->
            Log.e(TAG, "Failed to initialize XposedService", error)
        }
    }

    override fun onServiceDied(service: XposedService) {
        if (xposedService !== service) return
        xposedService = null
        updateStatus(FrameworkStatus())
    }

    fun refreshStatus(service: XposedService? = xposedService) {
        if (service == null) {
            updateStatus(FrameworkStatus())
            return
        }
        val targets = runCatching { service.runningTargets }.getOrDefault(emptyList())
        val scope = runCatching { service.scope }.getOrDefault(emptyList())
        val doubaoTarget = targets.firstOrNull {
            it.processName.substringBefore(':') == DOUBAO_PACKAGE
        }
        updateStatus(
            FrameworkStatus(
                connected = true,
                frameworkName = runCatching { service.frameworkName }.getOrDefault("LSPosed"),
                frameworkVersion = runCatching { service.frameworkVersion }.getOrDefault(""),
                apiVersion = runCatching { service.apiVersion }.getOrDefault(0),
                hostActive = doubaoTarget != null,
                hostProcess = doubaoTarget?.processName.orEmpty(),
                scopeGranted = DOUBAO_PACKAGE in scope
            )
        )
    }
}
