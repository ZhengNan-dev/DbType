package com.zhengnan.dbtype.hook

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 下方全键盘覆盖式「本地剪贴板 / 常用语」液态玻璃面板：
 * 视觉与挂载位置严格对齐 DbTextEditPanel，彻底解决丝印下滑功能忽上忽下的割裂体验，
 * 并自动复用底部导航避让逻辑兼容三大金刚键。
 */
internal object DbClipboardPanel {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val TAG_CLIPBOARD_PANEL = "dbtype_clipboard_panel"

    enum class Tab { CLIPBOARD, PHRASES }

    private class PanelState(
        val panelRoot: LinearLayout,
        val keyboardWhole: WeakReference<View>,
        val backBtn: TextView,
        val tabClip: TextView,
        val tabPhrases: TextView,
        val countBadge: TextView,
        val listContainer: LinearLayout,
        var activeTab: Tab
    )

    private val panels = WeakHashMap<InputMethodService, PanelState>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clipChangeListener: () -> Unit = {
        mainHandler.post { refreshAll() }
    }
    private val settingsChangeListener: () -> Unit = {
        mainHandler.post { refreshAll() }
    }

    fun hook() {
        runCatching {
            val ims = InputMethodService::class.java
            ims.getMethod("onWindowHidden").hookAfter { param ->
                (param.thisObject as? InputMethodService)?.let { close(it) }
            }
            ims.getMethod("onFinishInputView", Boolean::class.javaPrimitiveType).hookAfter { param ->
                (param.thisObject as? InputMethodService)?.let { close(it) }
            }
            DbClipboardEnhancerHooks.addChangeListener(clipChangeListener)
            DbTypeSettings.addChangeListener(settingsChangeListener)
            Log.i("Success: Hook Doubao bottom-overlay Clipboard/Phrases panel")
        }.onFailure { Log.e(it) }
    }

    fun isOpen(service: InputMethodService, tab: Tab? = null): Boolean {
        val state = panels[service] ?: return false
        if (state.panelRoot.parent == null) return false
        return tab == null || state.activeTab == tab
    }

    fun toggle(service: InputMethodService, tab: Tab) {
        mainHandler.post {
            if (isOpen(service, tab)) {
                close(service)
            } else {
                open(service, tab)
            }
        }
    }

    fun closeAll() {
        panels.keys.toList().forEach { close(it) }
    }

    fun close(service: InputMethodService) {
        val state = panels.remove(service) ?: return
        state.keyboardWhole.get()?.visibility = View.VISIBLE
        (state.panelRoot.parent as? ViewGroup)?.removeView(state.panelRoot)
    }

    fun open(service: InputMethodService, tab: Tab) {
        DbAiInspirationPanel.closeAll()
        DbTextEditPanel.closeAll()
        DbPinyinEditHooks.closeAll()

        if (tab == Tab.CLIPBOARD) {
            DbClipboardEnhancerHooks.refreshFromSystem()
        }

        val existing = panels[service]
        if (existing != null && existing.panelRoot.parent != null) {
            existing.activeTab = tab
            render(service, existing)
            return
        }

        close(service)
        val decor = service.window?.window?.decorView ?: return
        val wholeId = service.resources.getIdentifier("keyboard_whole", "id", DOUBAO_PACKAGE)
        val keyboardWhole = if (wholeId != 0) decor.findViewById<View>(wholeId) else null
        val parent = (keyboardWhole?.parent as? ViewGroup) ?: run {
            val imeId = service.resources.getIdentifier("ime_inputview", "id", DOUBAO_PACKAGE)
            if (imeId != 0) decor.findViewById<ViewGroup>(imeId) else null
        } ?: return

        for (i in parent.childCount - 1 downTo 0) {
            if (parent.getChildAt(i).tag == TAG_CLIPBOARD_PANEL) {
                parent.removeViewAt(i)
            }
        }

        val dm = service.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val bottomInsetPx = DbTextEditPanel.resolveBottomNavigationInsetPx(service, decor)
        val targetHeight = keyboardWhole?.height?.takeIf { it >= dp(200f) } ?: dp(276f)
        val targetWidth = keyboardWhole?.width?.takeIf { it > 0 } ?: ViewGroup.LayoutParams.MATCH_PARENT

        val panelRoot = LinearLayout(service).apply {
            tag = TAG_CLIPBOARD_PANEL
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = false
            setPadding(dp(10f), dp(6f), dp(10f), dp(8f) + bottomInsetPx)
        }

        // 顶栏：返回 + 剪贴板/常用语双标签胶囊 + 条数指示
        val header = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2f), 0, dp(8f))
        }
        val backBtn = TextView(service).apply {
            text = "‹"
            textSize = 22f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setOnClickListener {
                DbHapticHooks.triggerForKey(service, isFuncKey = true)
                close(service)
            }
        }
        header.addView(backBtn, LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { marginEnd = dp(10f) })

        val tabWrap = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
        }
        lateinit var state: PanelState
        fun makeTab(label: String, target: Tab): TextView = TextView(service).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14f), 0, dp(14f), 0)
            setOnClickListener {
                if (state.activeTab != target) {
                    DbHapticHooks.triggerForKey(service, isFuncKey = true)
                    state.activeTab = target
                    if (target == Tab.CLIPBOARD) DbClipboardEnhancerHooks.refreshFromSystem()
                    render(service, state)
                }
            }
        }
        val tabClip = makeTab("剪贴板", Tab.CLIPBOARD)
        val tabPhrases = makeTab("常用语", Tab.PHRASES)
        tabWrap.addView(tabClip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28f)))
        tabWrap.addView(tabPhrases, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28f)))

        val centerBox = FrameLayout(service)
        centerBox.addView(tabWrap, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        header.addView(centerBox, LinearLayout.LayoutParams(0, dp(34f), 1f))

        val countBadge = TextView(service).apply {
            textSize = 11.5f
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(4f), 0, dp(4f), 0)
        }
        header.addView(countBadge, LinearLayout.LayoutParams(dp(42f), dp(34f)))
        panelRoot.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44f)))

        // 主体滚动列表
        val listContainer = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2f), 0, dp(4f))
        }
        val scroll = ScrollView(service).apply {
            isVerticalScrollBarEnabled = false
            addView(listContainer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        panelRoot.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        state = PanelState(panelRoot, WeakReference(keyboardWhole), backBtn, tabClip, tabPhrases, countBadge, listContainer, tab)
        panels[service] = state
        render(service, state)

        val lp = when (parent) {
            is FrameLayout -> FrameLayout.LayoutParams(targetWidth, targetHeight).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
            else -> ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, targetHeight)
        }
        keyboardWhole?.visibility = View.INVISIBLE
        parent.addView(panelRoot, lp)
    }

    private fun refreshAll() {
        panels.forEach { (svc, state) ->
            if (state.panelRoot.parent != null) render(svc, state)
        }
    }

    private fun render(service: InputMethodService, state: PanelState) {
        val profiles = DbTypeSettings.readProfilesXposed()
        val isDark = DbTypeSettings.isHostDarkMode(service.resources)
        val snap = profiles.profile(isDark)
        val brand = snap.appearanceColors.getValue(BRAND_COLOR_ID)
        val textColor = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val subColor = if (isDark) 0x99EBEBF5.toInt() else 0x883C3C43.toInt()
        val cardBg = if (isDark) 0x26FFFFFF else 0xB8FFFFFF.toInt()
        val pillBg = if (isDark) 0x28FFFFFF else 0x8EFFFFFF.toInt()
        val tabTrackBg = if (isDark) 0x1FFFFFFF else 0x1A000000
        val strokeColor = if (isDark) 0x24FFFFFF else 0x18000000
        val dm = service.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        // 透出 DbWindowHooks 的液态玻璃背景
        state.panelRoot.setBackgroundColor(Color.TRANSPARENT)

        state.backBtn.setTextColor(textColor)
        state.backBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(pillBg)
            setStroke(dp(0.75f), strokeColor)
        }
        (state.tabClip.parent as? View)?.background = GradientDrawable().apply {
            cornerRadius = dp(999f).toFloat()
            setColor(tabTrackBg)
        }
        val activeTabBg = if (isDark) 0xFF3A3D45.toInt() else Color.WHITE
        val activeFg = if (isDark) Color.WHITE else 0xFF1C1C1E.toInt()
        fun applyTabStyle(tv: TextView, selected: Boolean) {
            tv.setTextColor(if (selected) activeFg else subColor)
            tv.background = if (selected) GradientDrawable().apply {
                cornerRadius = dp(999f).toFloat()
                setColor(activeTabBg)
            } else null
        }
        applyTabStyle(state.tabClip, state.activeTab == Tab.CLIPBOARD)
        applyTabStyle(state.tabPhrases, state.activeTab == Tab.PHRASES)

        val list = state.listContainer
        list.removeAllViews()

        if (state.activeTab == Tab.CLIPBOARD) {
            val clips = DbClipboardEnhancerHooks.listEntries()
            state.countBadge.text = if (clips.isNotEmpty()) "${clips.size}" else ""
            state.countBadge.setTextColor(subColor)
            if (clips.isEmpty()) {
                list.addView(emptyHint(service, "暂无本地剪贴板记录\n复制任意文本即可自动收录（长按条目可置顶）", subColor, ::dp))
                return
            }
            clips.forEach { entry ->
                val row = LinearLayout(service).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12f), dp(9f), dp(8f), dp(9f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12f).toFloat()
                        setColor(cardBg)
                        setStroke(dp(0.75f), if (entry.pinned) (brand and 0x00FFFFFF) or 0x77000000 else strokeColor)
                    }
                    setOnClickListener {
                        DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                            ic.commitText(entry.text, 1)
                        }
                        DbHapticHooks.triggerForKey(service, isFuncKey = false)
                        close(service)
                    }
                    setOnLongClickListener {
                        DbHapticHooks.triggerForKey(service, isFuncKey = true)
                        DbClipboardEnhancerHooks.togglePin(entry.text)
                        true
                    }
                }
                val tv = TextView(service).apply {
                    text = if (entry.pinned) "📌 ${entry.text}" else entry.text
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    textSize = 13f
                    setTextColor(textColor)
                }
                val delBtn = TextView(service).apply {
                    text = "✕"
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setTextColor(subColor)
                    setOnClickListener {
                        DbHapticHooks.triggerForKey(service, isFuncKey = true)
                        DbClipboardEnhancerHooks.remove(entry.text)
                    }
                }
                row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(delBtn, LinearLayout.LayoutParams(dp(28f), dp(28f)).apply { marginStart = dp(4f) })
                list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6f)
                })
            }
        } else {
            val phrases = profiles.customPhrases.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            state.countBadge.text = if (phrases.isNotEmpty()) "${phrases.size}" else ""
            state.countBadge.setTextColor(subColor)
            if (phrases.isEmpty()) {
                list.addView(emptyHint(service, "暂无自定义常用语\n请在 DbType「功能」页填写并保存即可使用", subColor, ::dp))
                return
            }
            phrases.forEach { line ->
                val itemView = TextView(service).apply {
                    text = line
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    textSize = 13f
                    setTextColor(textColor)
                    setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12f).toFloat()
                        setColor(cardBg)
                        setStroke(dp(0.75f), strokeColor)
                    }
                    setOnClickListener {
                        DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                            ic.commitText(line, 1)
                        }
                        DbHapticHooks.triggerForKey(service, isFuncKey = false)
                        close(service)
                    }
                }
                list.addView(itemView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6f)
                })
            }
        }
    }

    private fun emptyHint(ctx: Context, msg: String, color: Int, dp: (Float) -> Int): TextView =
        TextView(ctx).apply {
            text = msg
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(color)
            setPadding(dp(16f), dp(42f), dp(16f), dp(42f))
        }

    fun prepareForHotReload() {
        DbClipboardEnhancerHooks.removeChangeListener(clipChangeListener)
        DbTypeSettings.removeChangeListener(settingsChangeListener)
        closeAll()
        panels.clear()
    }
}
