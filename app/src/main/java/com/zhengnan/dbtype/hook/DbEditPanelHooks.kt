package com.zhengnan.dbtype.hook

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import java.util.WeakHashMap

/** 快捷文字编辑栏 + 剪贴板历史 / 常用语悬浮展开面板（基于标准 InputConnection，并优先直达豆包原生面板）。 */
internal object DbEditPanelHooks {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val DOUBAO_INPUT_VIEW_ROOT = "com.bytedance.android.input.keyboard.areacontrol.InputViewRoot"
    private const val TAG_QUICK_EDIT_BAR = "dbtype_quick_edit_bar"
    private enum class DrawerMode { NONE, CLIPBOARD, PHRASES }

    private class PanelHolder(
        val container: LinearLayout,
        val scrollActions: HorizontalScrollView,
        val standaloneHeader: LinearLayout,
        val standaloneTitle: TextView,
        val standaloneClose: TextView,
        val clipButton: TextView,
        val drawerScroll: ScrollView,
        val drawerList: LinearLayout,
        var drawerMode: DrawerMode = DrawerMode.NONE
    )

    private val panels = WeakHashMap<InputMethodService, WeakReference<PanelHolder>>()
    @Volatile private var forceToolbarExpanded = false
    @Volatile private var activeServiceRef: WeakReference<InputMethodService>? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun getActiveService(): InputMethodService? {
        activeServiceRef?.get()?.let { return it }
        return runCatching {
            val jni = Class.forName("com.bytedance.android.input.core.KeyboardJni")
            jni.getMethod("getService").invoke(null) as? InputMethodService
        }.getOrNull()
    }

    fun hook() {
        runCatching {
            val ims = InputMethodService::class.java
            ims.getMethod("onWindowShown").hookAfter { param ->
                val svc = param.thisObject as? InputMethodService ?: return@hookAfter
                activeServiceRef = WeakReference(svc)
                reconcilePanel(svc)
            }
            ims.getMethod("onWindowHidden").hookAfter { param ->
                val svc = param.thisObject as? InputMethodService ?: return@hookAfter
                dismissTransientDrawer(svc)
            }
            ims.getMethod("onFinishInputView", Boolean::class.javaPrimitiveType).hookAfter { param ->
                val svc = param.thisObject as? InputMethodService ?: return@hookAfter
                dismissTransientDrawer(svc)
            }
            DbTypeSettings.addChangeListener {
                mainHandler.post {
                    if (!DbTypeSettings.readProfilesXposed().featureQuickEditBar) {
                        forceToolbarExpanded = false
                    }
                    refreshAllPanels()
                }
            }
            DbClipboardEnhancerHooks.addChangeListener {
                mainHandler.post { refreshAllPanels() }
            }
            Log.i("Success: Hook Doubao quick edit & clipboard/phrase panel")
        }.onFailure {
            Log.e(it)
        }
    }

    fun togglePanel(service: InputMethodService) {
        forceToolbarExpanded = !forceToolbarExpanded
        reconcilePanel(service)
    }

    fun executeInputAction(service: InputMethodService, rawAction: String): Boolean {
        val action = rawAction.trim()
        if (action.isEmpty() || action == "none") return false
        if (action.startsWith("text:")) {
            val text = action.removePrefix("text:")
            if (text.isEmpty()) return false
            return DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.commitText(text, 1)
            } == true
        }
        val key = action.removePrefix("action:")
        return when (key) {
            "hide" -> {
                service.requestHideSelf(0)
                true
            }
            "enter" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                sendKey(ic, KeyEvent.KEYCODE_ENTER)
            } == true
            "edit_panel" -> {
                togglePanel(service)
                true
            }
            "text_edit_panel" -> {
                DbTextEditPanel.toggle(service)
                true
            }
            "ai_panel" -> {
                DbAiInspirationPanel.toggle(service)
                true
            }
            "clipboard" -> {
                val profiles = DbTypeSettings.readProfilesXposed()
                // 未开启 DbType 本地剪贴板增强时优先直达豆包原生剪贴板面板（绝不强行呼出顶部快捷栏）
                if (!profiles.featureClipboardEnhancer && openNativeDoubaoPanel(service, isPhrases = false)) {
                    dismissTransientDrawer(service)
                    return true
                }
                val holder = ensurePanel(service) ?: return false
                DbClipboardEnhancerHooks.refreshFromSystem()
                holder.drawerMode = if (holder.drawerMode == DrawerMode.CLIPBOARD) DrawerMode.NONE else DrawerMode.CLIPBOARD
                reconcilePanel(service)
                true
            }
            "phrases" -> {
                val profiles = DbTypeSettings.readProfilesXposed()
                // 未填写 DbType 自定义常用语时优先直达豆包原生常用语面板（绝不强行呼出顶部快捷栏）
                if (profiles.customPhrases.isBlank() && openNativeDoubaoPanel(service, isPhrases = true)) {
                    dismissTransientDrawer(service)
                    return true
                }
                val holder = ensurePanel(service) ?: return false
                holder.drawerMode = if (holder.drawerMode == DrawerMode.PHRASES) DrawerMode.NONE else DrawerMode.PHRASES
                reconcilePanel(service)
                true
            }
            "dbtype_settings" -> {
                DbEmbeddedSettingsHost.openSettings(service)
                true
            }
            "select_all" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.performContextMenuAction(android.R.id.selectAll)
            } == true
            "copy" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.performContextMenuAction(android.R.id.copy)
            } == true
            "copy_all" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.performContextMenuAction(android.R.id.selectAll)
                ic.performContextMenuAction(android.R.id.copy)
            } == true
            "cut_all" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.performContextMenuAction(android.R.id.selectAll)
                ic.performContextMenuAction(android.R.id.cut)
            } == true
            "paste" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.performContextMenuAction(android.R.id.paste)
            } == true
            "cut" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.performContextMenuAction(android.R.id.cut)
            } == true
            "undo" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.performContextMenuAction(android.R.id.undo)
            } == true
            "redo" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.performContextMenuAction(android.R.id.redo)
            } == true
            "cursor_left" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                sendKey(ic, KeyEvent.KEYCODE_DPAD_LEFT)
            } == true
            "cursor_right" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                sendKey(ic, KeyEvent.KEYCODE_DPAD_RIGHT)
            } == true
            "cursor_home" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                if (et != null) ic.setSelection(0, 0) else sendKey(ic, KeyEvent.KEYCODE_MOVE_HOME)
            } == true
            "cursor_end" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                if (et?.text != null) ic.setSelection(et.text.length, et.text.length) else sendKey(ic, KeyEvent.KEYCODE_MOVE_END)
            } == true
            "select_before" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                if (et != null) ic.setSelection(0, et.selectionEnd.coerceAtLeast(0)) else false
            } == true
            "select_after" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                if (et?.text != null) ic.setSelection(et.selectionStart.coerceAtLeast(0), et.text.length) else false
            } == true
            "delete_word" -> DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                deleteWordBackward(ic)
            } == true
            else -> false
        }
    }

    private fun sendKey(ic: InputConnection?, keyCode: Int): Boolean {
        if (ic == null) return false
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        ic.sendKeyEvent(KeyEvent(now, now + 10, KeyEvent.ACTION_UP, keyCode, 0))
        return true
    }

    private fun deleteWordBackward(ic: InputConnection?): Boolean {
        if (ic == null) return false
        val before = ic.getTextBeforeCursor(32, 0)?.toString() ?: return ic.deleteSurroundingText(1, 0)
        if (before.isEmpty()) return false
        var count = 0
        var i = before.length - 1
        while (i >= 0 && before[i].isWhitespace()) { count++; i-- }
        if (i >= 0) {
            val isAsciiWord = before[i].isLetterOrDigit() && before[i].code < 128
            if (isAsciiWord) {
                while (i >= 0 && before[i].isLetterOrDigit() && before[i].code < 128) { count++; i-- }
            } else {
                // 中文一次退删除 2 个字或当前结尾字
                count += minOf(2, i + 1)
            }
        }
        return ic.deleteSurroundingText(count.coerceAtLeast(1), 0)
    }

    private fun refreshAllPanels() {
        val targets = LinkedHashSet<InputMethodService>(panels.keys)
        getActiveService()?.let { targets.add(it) }
        targets.forEach { svc ->
            reconcilePanel(svc)
        }
    }

    private fun removeTaggedPanelsFromWindow(service: InputMethodService) {
        val decor = service.window?.window?.decorView ?: return
        val wholeId = service.resources.getIdentifier("keyboard_whole", "id", DOUBAO_PACKAGE)
        val imeId = service.resources.getIdentifier("ime_inputview", "id", DOUBAO_PACKAGE)
        val containers = listOfNotNull(
            if (wholeId != 0) decor.findViewById<ViewGroup>(wholeId) else null,
            if (imeId != 0) decor.findViewById<ViewGroup>(imeId) else null
        )
        containers.forEach { group ->
            for (i in group.childCount - 1 downTo 0) {
                val child = group.getChildAt(i)
                if (child.tag == TAG_QUICK_EDIT_BAR) {
                    group.removeViewAt(i)
                }
            }
        }
    }

    fun refreshTopInset(service: InputMethodService) {
        // 顶部扩展条现已直接挂载至 keyboard_whole（垂直 LinearLayout），不再污染 ime_inputview.paddingTop
        val decor = service.window?.window?.decorView ?: return
        val imeInputViewId = service.resources.getIdentifier("ime_inputview", "id", DOUBAO_PACKAGE)
        val inputView = if (imeInputViewId != 0) decor.findViewById<ViewGroup>(imeInputViewId) else null
        if (inputView != null && inputView.paddingTop != 0) {
            inputView.setPadding(inputView.paddingLeft, 0, inputView.paddingRight, inputView.paddingBottom)
        }
        panels[service]?.get()?.container?.let { bar ->
            if (bar.translationY != 0f) bar.translationY = 0f
        }
    }

    private fun dismissTransientDrawer(service: InputMethodService) {
        panels[service]?.get()?.let {
            it.drawerMode = DrawerMode.NONE
            it.drawerScroll.visibility = View.GONE
        }
        val profiles = DbTypeSettings.readProfilesXposed()
        if (!profiles.featureQuickEditBar && !forceToolbarExpanded) {
            removeTaggedPanelsFromWindow(service)
            panels.remove(service)
            refreshTopInset(service)
        }
    }

    private fun openNativeDoubaoPanel(service: InputMethodService, isPhrases: Boolean): Boolean = runCatching {
        val decor = service.window?.window?.decorView as? ViewGroup ?: return false
        val root = findInputViewRoot(decor) ?: return false
        val rootClass = root.javaClass
        if (isPhrases) {
            val m = rootClass.declaredMethods.firstOrNull {
                it.name == "P0" && it.parameterCount == 3 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                    Runnable::class.java.isAssignableFrom(it.parameterTypes[2])
            } ?: return false
            m.isAccessible = true
            m.invoke(root, true, true, null)
            return true
        }
        val n0 = rootClass.declaredMethods.firstOrNull {
            it.name == "N0" && it.parameterCount == 4 &&
                it.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                it.parameterTypes[1] == Int::class.javaPrimitiveType &&
                it.parameterTypes[2] == Boolean::class.javaPrimitiveType
        } ?: return false
        n0.isAccessible = true
        val callbackType = n0.parameterTypes[3]
        val callback: Any? = runCatching {
            val u0 = Class.forName("$DOUBAO_INPUT_VIEW_ROOT\$u0", false, rootClass.classLoader)
            val ctor = u0.getDeclaredConstructor(Runnable::class.java).apply { isAccessible = true }
            ctor.newInstance(null)
        }.getOrElse {
            if (callbackType.isInterface) {
                Proxy.newProxyInstance(rootClass.classLoader, arrayOf(callbackType)) { _, _, _ -> null }
            } else null
        }
        callback ?: return false
        // index 0 = 剪贴板 tab，index 1 = 常用语 tab
        n0.invoke(root, true, 0, true, callback)
        true
    }.onFailure {
        Log.i("Fallback to DbType standalone drawer: native panel open failed (${it.message})")
    }.getOrDefault(false)

    private fun findInputViewRoot(container: ViewGroup): ViewGroup? {
        if (container.javaClass.name == DOUBAO_INPUT_VIEW_ROOT) return container
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child.javaClass.name == DOUBAO_INPUT_VIEW_ROOT) return child as? ViewGroup
            if (child is ViewGroup) {
                findInputViewRoot(child)?.let { return it }
            }
        }
        return null
    }

    private fun reconcilePanel(service: InputMethodService) {
        val profiles = DbTypeSettings.readProfilesXposed()
        val showToolbar = profiles.featureQuickEditBar || forceToolbarExpanded
        val holder = panels[service]?.get()
        val hasActiveDrawer = holder != null && holder.drawerMode != DrawerMode.NONE
        if (!showToolbar && !hasActiveDrawer) {
            removeTaggedPanelsFromWindow(service)
            panels.remove(service)
            refreshTopInset(service)
            return
        }
        val activeHolder = holder?.takeIf { it.container.parent != null } ?: ensurePanel(service) ?: return
        activeHolder.container.visibility = View.VISIBLE
        styleHolder(service, activeHolder, profiles)
        if (activeHolder.drawerMode != DrawerMode.NONE) {
            populateDrawer(service, activeHolder, profiles)
        }
        refreshTopInset(service)
    }

    private fun ensurePanel(service: InputMethodService): PanelHolder? {
        val decor = service.window?.window?.decorView ?: return null
        val wholeId = service.resources.getIdentifier("keyboard_whole", "id", DOUBAO_PACKAGE)
        val keyboardWhole = if (wholeId != 0) decor.findViewById<ViewGroup>(wholeId) else null
        val imeInputViewId = service.resources.getIdentifier("ime_inputview", "id", DOUBAO_PACKAGE)
        val inputView = if (imeInputViewId != 0) decor.findViewById<ViewGroup>(imeInputViewId) else null
        // 优先挂载至 keyboard_whole（垂直 LinearLayout）的 index 0，自然下推豆包工具栏零重叠
        val host = (keyboardWhole as? LinearLayout) ?: inputView ?: return null

        // 直接检查父节点而非瞬态 isAttachedToWindow，防止切输入法回到豆包时误判缺失重复 addView
        panels[service]?.get()?.takeIf { it.container.parent === host }?.let { return it }
        // 添加前强制清理容器内残留的任何旧快捷编辑栏，保证全局最多只有 1 行
        removeTaggedPanelsFromWindow(service)

        val dp = { v: Float ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, service.resources.displayMetrics).toInt().coerceAtLeast(1)
        }

        val container = LinearLayout(service).apply {
            tag = TAG_QUICK_EDIT_BAR
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8f), dp(4f), dp(8f), dp(2f))
        }
        val scrollActions = HorizontalScrollView(service).apply {
            isHorizontalScrollBarEnabled = false
        }
        val actionRow = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scrollActions.addView(actionRow, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f)))
        container.addView(scrollActions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34f)))

        // 仅在未开启顶部快捷栏、但单独打开本地剪贴板/常用语抽屉时显示紧凑标题行
        val standaloneTitle = TextView(service).apply {
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }
        val standaloneClose = TextView(service).apply {
            text = "✕"
            textSize = 12f
            gravity = Gravity.CENTER
            setOnClickListener {
                DbHapticHooks.triggerForKey(service, isFuncKey = true)
                dismissTransientDrawer(service)
            }
        }
        val standaloneHeader = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(4f), dp(2f), dp(4f), dp(4f))
            addView(standaloneTitle, LinearLayout.LayoutParams(0, dp(26f), 1f))
            addView(standaloneClose, LinearLayout.LayoutParams(dp(26f), dp(26f)))
        }
        container.addView(standaloneHeader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val drawerList = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val drawerScroll = ScrollView(service).apply {
            visibility = View.GONE
            addView(drawerList, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        container.addView(drawerScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(148f)))

        lateinit var holder: PanelHolder
        fun addActionChip(label: String, onClick: () -> Unit): TextView {
            val tv = TextView(service).apply {
                text = label
                textSize = 11.5f
                gravity = Gravity.CENTER
                setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
                setOnClickListener {
                    DbHapticHooks.triggerForKey(service, isFuncKey = true)
                    onClick()
                }
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26f)).apply {
                marginEnd = dp(6f)
            }
            actionRow.addView(tv, lp)
            return tv
        }

        addActionChip("文字编辑") { DbTextEditPanel.toggle(service) }
        addActionChip("✨AI灵感") { DbAiInspirationPanel.toggle(service) }
        addActionChip("全选") { executeInputAction(service, "select_all") }
        addActionChip("复制") { executeInputAction(service, "copy") }
        addActionChip("粘贴") { executeInputAction(service, "paste") }
        addActionChip("剪切") { executeInputAction(service, "cut") }
        addActionChip("撤销") { executeInputAction(service, "undo") }
        addActionChip("重做") { executeInputAction(service, "redo") }
        addActionChip("◀") { executeInputAction(service, "cursor_left") }
        addActionChip("▶") { executeInputAction(service, "cursor_right") }

        val clipBtn = addActionChip("剪贴板") {
            if (holder.drawerMode != DrawerMode.CLIPBOARD) {
                DbClipboardEnhancerHooks.refreshFromSystem()
            }
            holder.drawerMode = if (holder.drawerMode == DrawerMode.CLIPBOARD) DrawerMode.NONE else DrawerMode.CLIPBOARD
            reconcilePanel(service)
        }
        addActionChip("常用语") {
            holder.drawerMode = if (holder.drawerMode == DrawerMode.PHRASES) DrawerMode.NONE else DrawerMode.PHRASES
            reconcilePanel(service)
        }
        addActionChip("收起") {
            if (holder.drawerMode != DrawerMode.NONE) {
                holder.drawerMode = DrawerMode.NONE
                reconcilePanel(service)
            } else {
                forceToolbarExpanded = false
                if (!DbTypeSettings.readProfilesXposed().featureQuickEditBar) {
                    container.visibility = View.GONE
                } else {
                    service.requestHideSelf(0)
                }
            }
        }

        holder = PanelHolder(container, scrollActions, standaloneHeader, standaloneTitle, standaloneClose, clipBtn, drawerScroll, drawerList)
        if (host is LinearLayout) {
            host.addView(container, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP
            }
            host.addView(container, lp)
        }
        panels[service] = WeakReference(holder)
        return holder
    }

    private fun styleHolder(context: Context, holder: PanelHolder, profiles: DbTypeSettings.Profiles) {
        val isDark = DbTypeSettings.isHostDarkMode(context.resources)
        val snap = profiles.profile(isDark)
        val textColor = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val chipBg = if (isDark) 0x33FFFFFF else 0x99FFFFFF.toInt()
        val accent = snap.appearanceColors.getValue(BRAND_COLOR_ID)
        val r = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 13f, context.resources.displayMetrics)

        val showToolbar = profiles.featureQuickEditBar || forceToolbarExpanded
        holder.scrollActions.visibility = if (showToolbar) View.VISIBLE else View.GONE
        val showStandaloneHeader = !showToolbar && holder.drawerMode != DrawerMode.NONE
        holder.standaloneHeader.visibility = if (showStandaloneHeader) View.VISIBLE else View.GONE
        if (showStandaloneHeader) {
            holder.standaloneTitle.text = if (holder.drawerMode == DrawerMode.CLIPBOARD) "本地剪贴板" else "自定义常用语"
            holder.standaloneTitle.setTextColor(textColor)
            holder.standaloneClose.setTextColor(textColor)
            holder.standaloneClose.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(chipBg)
            }
        }

        val row = holder.scrollActions.getChildAt(0) as? LinearLayout ?: return
        for (i in 0 until row.childCount) {
            val tv = row.getChildAt(i) as? TextView ?: continue
            val isClipActive = tv === holder.clipButton && holder.drawerMode == DrawerMode.CLIPBOARD
            val isPhraseActive = tv.text == "常用语" && holder.drawerMode == DrawerMode.PHRASES
            val active = isClipActive || isPhraseActive
            tv.setTextColor(if (active) Color.WHITE else textColor)
            tv.background = GradientDrawable().apply {
                cornerRadius = r
                setColor(if (active) accent else chipBg)
            }
        }
        val clipCount = DbClipboardEnhancerHooks.listEntries().size
        holder.clipButton.text = if (clipCount > 0) "剪贴板($clipCount)" else "剪贴板"
        holder.drawerScroll.visibility = if (holder.drawerMode == DrawerMode.NONE) View.GONE else View.VISIBLE
    }

    private fun populateDrawer(service: InputMethodService, holder: PanelHolder, profiles: DbTypeSettings.Profiles) {
        val list = holder.drawerList
        list.removeAllViews()
        val isDark = DbTypeSettings.isHostDarkMode(service.resources)
        val textColor = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val subColor = if (isDark) 0xAAFFFFFF.toInt() else 0x88000000.toInt()
        val cardColor = if (isDark) 0x26FFFFFF else 0xB8FFFFFF.toInt()
        val dm = service.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        if (holder.drawerMode == DrawerMode.CLIPBOARD) {
            val clips = DbClipboardEnhancerHooks.listEntries()
            if (clips.isEmpty()) {
                list.addView(emptyHintView(service, "暂无本地剪贴板记录，复制任意内容即可自动收录", subColor, ::dp))
                return
            }
            clips.forEach { entry ->
                val itemView = TextView(service).apply {
                    text = if (entry.pinned) "📌 ${entry.text}" else entry.text
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    textSize = 12.5f
                    setTextColor(textColor)
                    setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10f).toFloat()
                        setColor(cardColor)
                    }
                    setOnClickListener {
                        DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                            ic.commitText(entry.text, 1)
                        }
                        DbHapticHooks.triggerForKey(service, isFuncKey = false)
                        if (!profiles.featureQuickEditBar && !forceToolbarExpanded) {
                            dismissTransientDrawer(service)
                        }
                    }
                    setOnLongClickListener {
                        DbClipboardEnhancerHooks.togglePin(entry.text)
                        true
                    }
                }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(5f)
                }
                list.addView(itemView, lp)
            }
        } else if (holder.drawerMode == DrawerMode.PHRASES) {
            val phrases = profiles.customPhrases.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            if (phrases.isEmpty()) {
                list.addView(emptyHintView(service, "暂无常用语，请在 DbType「功能」页填写保存即可使用", subColor, ::dp))
                return
            }
            phrases.forEach { line ->
                val itemView = TextView(service).apply {
                    text = line
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    textSize = 12.5f
                    setTextColor(textColor)
                    setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10f).toFloat()
                        setColor(cardColor)
                    }
                    setOnClickListener {
                        DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                            ic.commitText(line, 1)
                        }
                        DbHapticHooks.triggerForKey(service, isFuncKey = false)
                        if (!profiles.featureQuickEditBar && !forceToolbarExpanded) {
                            dismissTransientDrawer(service)
                        }
                    }
                }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(5f)
                }
                list.addView(itemView, lp)
            }
        }
    }

    private fun emptyHintView(ctx: Context, msg: String, color: Int, dp: (Float) -> Int): TextView =
        TextView(ctx).apply {
            text = msg
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(color)
            setPadding(dp(12f), dp(24f), dp(12f), dp(24f))
        }

    fun prepareForHotReload() {
        panels.values.forEach { ref ->
            ref.get()?.container?.let { v -> (v.parent as? ViewGroup)?.removeView(v) }
        }
        panels.clear()
        forceToolbarExpanded = false
        activeServiceRef = null
    }
}
