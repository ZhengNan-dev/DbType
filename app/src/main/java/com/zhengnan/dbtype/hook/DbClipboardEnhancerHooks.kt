package com.zhengnan.dbtype.hook

import android.content.ClipboardManager
import android.content.Context
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

/** 本地无限扩容剪贴板历史管理器（突破条数/过期限制，支持置顶与持久化）。 */
internal object DbClipboardEnhancerHooks {
    private const val FILE_NAME = "dbtype_clipboard_history.json"

    data class ClipEntry(
        val text: String,
        val pinned: Boolean = false,
        val timestamp: Long = System.currentTimeMillis()
    )

    private val entries = ArrayList<ClipEntry>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private var appContext: Context? = null
    private var clipboardManager: ClipboardManager? = null
    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var diskLoaded = false
    private val settingsListener: () -> Unit = { reconcileListener() }

    fun hook(context: Context) {
        val ctx = context.applicationContext ?: context
        appContext = ctx
        clipboardManager = runCatching { ctx.getSystemService(ClipboardManager::class.java) }.getOrNull()
        // 严格懒注册：不在宿主启动阶段触碰 ClipboardManager 或读取 primaryClip，
        // 避免在 Samsung OneUI / NPatch 环境中与豆包原生剪贴板查询产生竞态报错。
        DbTypeSettings.addChangeListener(settingsListener)
        reconcileListener()
        Log.i("Success: Hook Doubao clipboard enhancer (lazy)")
    }

    private fun reconcileListener() {
        val enabled = DbTypeSettings.readProfilesXposed().featureClipboardEnhancer
        val cm = clipboardManager ?: return
        val ctx = appContext ?: return
        if (enabled) {
            if (!diskLoaded) {
                loadFromDisk(ctx)
                diskLoaded = true
            }
            if (clipListener == null) {
                val listener = ClipboardManager.OnPrimaryClipChangedListener {
                    if (DbTypeSettings.readProfilesXposed().featureClipboardEnhancer) {
                        capturePrimaryClip(cm)
                    }
                }
                runCatching {
                    cm.addPrimaryClipChangedListener(listener)
                    clipListener = listener
                }.onFailure { Log.e(it) }
            }
        } else {
            clipListener?.let { l ->
                runCatching { cm.removePrimaryClipChangedListener(l) }
            }
            clipListener = null
        }
    }

    fun refreshFromSystem() {
        val profiles = DbTypeSettings.readProfilesXposed()
        if (!profiles.featureClipboardEnhancer) return
        val ctx = appContext ?: return
        if (!diskLoaded) {
            loadFromDisk(ctx)
            diskLoaded = true
        }
        val cm = clipboardManager ?: return
        capturePrimaryClip(cm)
    }

    private fun capturePrimaryClip(cm: ClipboardManager) {
        runCatching {
            val clip = cm.primaryClip ?: return
            if (clip.itemCount <= 0) return
            val ctx = appContext ?: return
            val text = clip.getItemAt(0).coerceToText(ctx)?.toString()?.takeIf { it.isNotEmpty() } ?: return
            addOrPromote(text)
        }
    }

    @Synchronized
    fun addOrPromote(text: String) {
        val maxCount = DbTypeSettings.readProfilesXposed().clipboardMaxCount.coerceIn(20, 500)
        val existingIdx = entries.indexOfFirst { it.text == text }
        val wasPinned = if (existingIdx >= 0) entries.removeAt(existingIdx).pinned else false
        val newEntry = ClipEntry(text, pinned = wasPinned, timestamp = System.currentTimeMillis())

        val pinnedCount = entries.count { it.pinned }
        if (wasPinned) {
            entries.add(0, newEntry)
        } else {
            entries.add(pinnedCount, newEntry)
        }
        while (entries.size > maxCount) {
            val removeIdx = entries.indexOfLast { !it.pinned }
            if (removeIdx >= 0) entries.removeAt(removeIdx) else break
        }
        saveToDisk()
        notifyChange()
    }

    @Synchronized
    fun togglePin(text: String) {
        val idx = entries.indexOfFirst { it.text == text }
        if (idx < 0) return
        val item = entries.removeAt(idx).let { it.copy(pinned = !it.pinned) }
        if (item.pinned) {
            entries.add(0, item)
        } else {
            val pinnedCount = entries.count { it.pinned }
            entries.add(pinnedCount, item)
        }
        saveToDisk()
        notifyChange()
    }

    @Synchronized
    fun remove(text: String) {
        if (entries.removeAll { it.text == text }) {
            saveToDisk()
            notifyChange()
        }
    }

    @Synchronized
    fun listEntries(): List<ClipEntry> = entries.toList()

    fun addChangeListener(l: () -> Unit) = listeners.add(l)
    fun removeChangeListener(l: () -> Unit) = listeners.remove(l)
    private fun notifyChange() = listeners.forEach { runCatching(it) }

    private fun loadFromDisk(context: Context) {
        runCatching {
            val file = File(context.filesDir, FILE_NAME)
            if (!file.exists()) return
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            synchronized(this) {
                entries.clear()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val t = obj.optString("text", "")
                    if (t.isNotEmpty()) {
                        entries.add(
                            ClipEntry(
                                text = t,
                                pinned = obj.optBoolean("pinned", false),
                                timestamp = obj.optLong("ts", 0L)
                            )
                        )
                    }
                }
            }
        }
    }

    private fun saveToDisk() {
        val ctx = appContext ?: return
        runCatching {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(JSONObject().apply {
                    put("text", e.text)
                    put("pinned", e.pinned)
                    put("ts", e.timestamp)
                })
            }
            File(ctx.filesDir, FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    fun prepareForHotReload() {
        DbTypeSettings.removeChangeListener(settingsListener)
        clipListener?.let { l -> runCatching { clipboardManager?.removePrimaryClipChangedListener(l) } }
        clipListener = null
        clipboardManager = null
        diskLoaded = false
        listeners.clear()
    }
}
