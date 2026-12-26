package com.zhengnan.dbtype.hook

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.settings.FUNC_KEY_COLOR_ID
import com.zhengnan.dbtype.settings.KEY_COLOR_ID
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 全键盘「文字编辑」专属面板。
 * 布局：顶栏（返回 / 标题 / 撤销 重做 空格 换行）+ 4x4 大按钮方向与编辑网格，支持选择模式与长按连发。
 */
internal object DbTextEditPanel {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val TAG_TEXT_EDIT_PANEL = "dbtype_text_edit_panel"

    private class PanelState(
        val panelRoot: LinearLayout,
        val keyboardWhole: WeakReference<View>,
        val selectBtn: TextView,
        var selectMode: Boolean = false,
        var selectionAnchor: Int = -1
    )

    private val panels = WeakHashMap<InputMethodService, PanelState>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    fun hook() {
        runCatching {
            val ims = InputMethodService::class.java
            ims.getMethod("onWindowHidden").hookAfter { param ->
                (param.thisObject as? InputMethodService)?.let { close(it) }
            }
            ims.getMethod("onFinishInputView", Boolean::class.javaPrimitiveType).hookAfter { param ->
                (param.thisObject as? InputMethodService)?.let { close(it) }
            }
            DbTypeSettings.addChangeListener {
                mainHandler.post {
                    panels.forEach { (svc, state) ->
                        if (state.panelRoot.isAttachedToWindow) {
                            stylePanel(svc, state)
                        }
                    }
                }
            }
            Log.i("Success: Hook Doubao full-keyboard TextEditPanel")
        }.onFailure { Log.e(it) }
    }

    fun isOpen(service: InputMethodService): Boolean =
        panels[service]?.panelRoot?.parent != null

    fun toggle(service: InputMethodService) {
        mainHandler.post {
            if (isOpen(service)) {
                close(service)
            } else {
                open(service)
            }
        }
    }

    fun closeAll() {
        stopRepeat()
        panels.keys.toList().forEach { close(it) }
    }

    fun close(service: InputMethodService) {
        stopRepeat()
        val state = panels.remove(service) ?: return
        state.selectMode = false
        state.selectionAnchor = -1
        state.keyboardWhole.get()?.visibility = View.VISIBLE
        (state.panelRoot.parent as? ViewGroup)?.removeView(state.panelRoot)
    }

    /** 动态计算底部导航栏避让高度（兼容安卓三大金刚键与全面屏手势条，悬浮模式为 0）。 */
    fun resolveBottomNavigationInsetPx(service: InputMethodService, decor: View): Int {
        if (DbThemeMode.isFloatingMode()) return 0
        val dm = service.resources.displayMetrics
        val maxReasonable = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 76f, dm).toInt()
        val naviId = service.resources.getIdentifier("keyboard_navi_padding_bottom", "id", DOUBAO_PACKAGE)
        val naviViewHeight = if (naviId != 0) {
            decor.findViewById<View>(naviId)?.takeIf { it.isShown && it.height > 0 }?.height ?: 0
        } else 0
        val insetBottom = decor.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
        return maxOf(naviViewHeight, insetBottom).coerceIn(0, maxReasonable)
    }

    private fun open(service: InputMethodService) {
        // 与 AI 灵感面板、剪贴板/常用语面板保持全局互斥
        DbAiInspirationPanel.closeAll()
        DbClipboardPanel.closeAll()
        close(service)

        val decor = service.window?.window?.decorView ?: return
        val wholeId = service.resources.getIdentifier("keyboard_whole", "id", DOUBAO_PACKAGE)
        val keyboardWhole = if (wholeId != 0) decor.findViewById<View>(wholeId) else null
        val parent = (keyboardWhole?.parent as? ViewGroup) ?: run {
            val imeId = service.resources.getIdentifier("ime_inputview", "id", DOUBAO_PACKAGE)
            if (imeId != 0) decor.findViewById<ViewGroup>(imeId) else null
        } ?: return
        for (i in parent.childCount - 1 downTo 0) {
            if (parent.getChildAt(i).tag == TAG_TEXT_EDIT_PANEL) {
                parent.removeViewAt(i)
            }
        }

        val dm = service.resources.displayMetrics
        fun dp(v: Float): Int =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val bottomInsetPx = resolveBottomNavigationInsetPx(service, decor)
        val targetHeight = (keyboardWhole?.height?.takeIf { it >= dp(200f) } ?: dp(276f))
        val targetWidth = (keyboardWhole?.width?.takeIf { it > 0 } ?: ViewGroup.LayoutParams.MATCH_PARENT)

        val panelRoot = LinearLayout(service).apply {
            tag = TAG_TEXT_EDIT_PANEL
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = false
            setPadding(dp(8f), dp(6f), dp(8f), dp(8f) + bottomInsetPx)
        }

        // 顶栏：返回按钮 + 标题 + 撤销/重做/空格/换行
        val header = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(2f), dp(2f), dp(8f))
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
        header.addView(backBtn, LinearLayout.LayoutParams(dp(36f), dp(36f)).apply {
            marginEnd = dp(10f)
        })

        val titleView = TextView(service).apply {
            text = "文字编辑"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, dp(36f), 1f))

        fun addTopPill(label: String, onClick: () -> Unit): TextView {
            val tv = TextView(service).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(dp(10f), 0, dp(10f), 0)
                setOnClickListener {
                    DbHapticHooks.triggerForKey(service, isFuncKey = false)
                    onClick()
                }
            }
            header.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f)).apply {
                marginStart = dp(6f)
            })
            return tv
        }

        val topPills = listOf(
            addTopPill("撤销") { runAction(service) { it.performContextMenuAction(android.R.id.undo) } },
            addTopPill("重做") { runAction(service) { it.performContextMenuAction(android.R.id.redo) } },
            addTopPill("空格") { runAction(service) { it.commitText(" ", 1) } },
            addTopPill("换行") { runAction(service) { it.commitText("\n", 1) } }
        )
        panelRoot.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46f)))

        // 主体 4x4 网格
        val grid = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
        }
        val normalButtons = ArrayList<TextView>()
        val funcButtons = ArrayList<TextView>()
        lateinit var state: PanelState

        fun makeCell(
            label: String,
            textSizeSp: Float = 16f,
            isFunc: Boolean = false,
            repeatable: Boolean = false,
            onTrigger: () -> Unit
        ): TextView {
            val btn = TextView(service).apply {
                text = label
                textSize = textSizeSp
                gravity = Gravity.CENTER
                if (repeatable) {
                    bindRepeatTouch(this, service, onTrigger)
                } else {
                    setOnClickListener {
                        DbHapticHooks.triggerForKey(service, isFuncKey = isFunc)
                        onTrigger()
                    }
                }
            }
            if (isFunc) funcButtons.add(btn) else normalButtons.add(btn)
            return btn
        }

        fun addRow(cells: List<View?>) {
            val row = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            cells.forEachIndexed { idx, child ->
                val v = child ?: View(service)
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (idx > 0) marginStart = dp(7f)
                }
                row.addView(v, lp)
            }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(7f)
            })
        }

        val selectBtn = makeCell("选择", textSizeSp = 15.5f) {
            state.selectMode = !state.selectMode
            if (state.selectMode) {
                DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                    val et = ic.getExtractedText(ExtractedTextRequest(), 0)
                    state.selectionAnchor = et?.selectionStart ?: -1
                }
            } else {
                state.selectionAnchor = -1
            }
            stylePanel(service, state)
        }

        addRow(
            listOf(
                null,
                makeCell("▲", textSizeSp = 18f) { moveVertical(service, state, up = true) },
                null,
                makeCell("⌫", textSizeSp = 18f, isFunc = true, repeatable = true) {
                    sendBackspace(service)
                }
            )
        )
        addRow(
            listOf(
                makeCell("◀", textSizeSp = 18f, repeatable = true) { moveHorizontal(service, state, left = true) },
                selectBtn,
                makeCell("▶", textSizeSp = 18f, repeatable = true) { moveHorizontal(service, state, left = false) },
                makeCell("复制", textSizeSp = 15.5f, isFunc = true) {
                    runAction(service) { it.performContextMenuAction(android.R.id.copy) }
                    clearSelectionMode(service, state)
                }
            )
        )
        addRow(
            listOf(
                null,
                makeCell("▼", textSizeSp = 18f) { moveVertical(service, state, up = false) },
                null,
                makeCell("剪切", textSizeSp = 15.5f, isFunc = true) {
                    runAction(service) { it.performContextMenuAction(android.R.id.cut) }
                    clearSelectionMode(service, state)
                }
            )
        )
        addRow(
            listOf(
                makeCell("开头", textSizeSp = 15.5f) { moveEdge(service, state, toStart = true) },
                makeCell("全选", textSizeSp = 15.5f) {
                    runAction(service) { it.performContextMenuAction(android.R.id.selectAll) }
                },
                makeCell("结尾", textSizeSp = 15.5f) { moveEdge(service, state, toStart = false) },
                makeCell("粘贴", textSizeSp = 15.5f, isFunc = true) {
                    runAction(service) { it.performContextMenuAction(android.R.id.paste) }
                    clearSelectionMode(service, state)
                }
            )
        )

        panelRoot.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        panelRoot.tag = PanelStyleRefs(backBtn, titleView, topPills, normalButtons, funcButtons)
        state = PanelState(panelRoot, WeakReference(keyboardWhole), selectBtn)
        panels[service] = state
        stylePanel(service, state)

        val lp = when (parent) {
            is FrameLayout -> FrameLayout.LayoutParams(targetWidth, targetHeight).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
            else -> ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, targetHeight)
        }
        keyboardWhole?.visibility = View.INVISIBLE
        parent.addView(panelRoot, lp)
    }

    private class PanelStyleRefs(
        val backBtn: TextView,
        val titleView: TextView,
        val topPills: List<TextView>,
        val normalButtons: List<TextView>,
        val funcButtons: List<TextView>
    )

    private fun stylePanel(context: Context, state: PanelState) {
        val refs = state.panelRoot.tag as? PanelStyleRefs ?: return
        val isDark = DbTypeSettings.isHostDarkMode(context.resources)
        val snap = DbTypeSettings.readProfilesXposed().profile(isDark)
        val dm = context.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm)

        val textColor = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val keyBg = snap.appearanceColors.getValue(KEY_COLOR_ID)
        val funcBg = snap.appearanceColors.getValue(FUNC_KEY_COLOR_ID)
        val brand = snap.appearanceColors.getValue(BRAND_COLOR_ID)
        val brandFg = DbKeyboardDrawClassifier.contrastingActionForeground(brand, 255)
        val pillBg = if (isDark) 0x28FFFFFF else 0x9EFFFFFF.toInt()
        val strokeColor = if (isDark) 0x24FFFFFF else 0x1A000000
        val btnRadius = dp(10f)
        val strokePx = dp(0.75f).toInt().coerceAtLeast(1)

        // 面板底色透明，直接透出 DbWindowHooks 提供的液态玻璃模糊底板
        state.panelRoot.setBackgroundColor(Color.TRANSPARENT)

        refs.backBtn.setTextColor(textColor)
        refs.backBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(pillBg)
            setStroke(strokePx, strokeColor)
        }
        refs.titleView.setTextColor(textColor)

        refs.topPills.forEach { pill ->
            pill.setTextColor(textColor)
            pill.background = GradientDrawable().apply {
                cornerRadius = dp(16f)
                setColor(pillBg)
                setStroke(strokePx, strokeColor)
            }
        }

        refs.normalButtons.forEach { btn ->
            val isActiveSelect = btn === state.selectBtn && state.selectMode
            btn.setTextColor(if (isActiveSelect) brandFg else textColor)
            btn.background = GradientDrawable().apply {
                cornerRadius = btnRadius
                setColor(if (isActiveSelect) brand else keyBg)
                if (!isActiveSelect) setStroke(strokePx, strokeColor)
            }
        }
        refs.funcButtons.forEach { btn ->
            btn.setTextColor(textColor)
            btn.background = GradientDrawable().apply {
                cornerRadius = btnRadius
                setColor(funcBg)
                setStroke(strokePx, strokeColor)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindRepeatTouch(view: View, service: InputMethodService, action: () -> Unit) {
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopRepeat()
                    DbHapticHooks.triggerForKey(service, isFuncKey = false)
                    action()
                    val r = object : Runnable {
                        override fun run() {
                            action()
                            mainHandler.postDelayed(this, 65L)
                        }
                    }
                    repeatRunnable = r
                    mainHandler.postDelayed(r, 380L)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopRepeat()
                    true
                }
                else -> false
            }
        }
    }

    private fun stopRepeat() {
        repeatRunnable?.let { mainHandler.removeCallbacks(it) }
        repeatRunnable = null
    }

    private fun clearSelectionMode(context: Context, state: PanelState) {
        if (state.selectMode) {
            state.selectMode = false
            state.selectionAnchor = -1
            stylePanel(context, state)
        }
    }

    private fun runAction(service: InputMethodService, block: (InputConnection) -> Unit) {
        DbAiInspirationPanel.withRealInputConnection(service) { ic ->
            runCatching { block(ic) }
        }
    }

    private fun sendKey(ic: InputConnection, keyCode: Int, metaState: Int = 0) {
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        ic.sendKeyEvent(KeyEvent(now, now + 8, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    }

    private fun sendBackspace(service: InputMethodService) {
        runAction(service) { ic ->
            val selected = ic.getSelectedText(0)
            if (!selected.isNullOrEmpty()) {
                ic.commitText("", 1)
            } else {
                sendKey(ic, KeyEvent.KEYCODE_DEL)
            }
        }
    }

    private fun moveHorizontal(service: InputMethodService, state: PanelState, left: Boolean) {
        val delta = if (left) -1 else 1
        val keyCode = if (left) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        runAction(service) { ic ->
            if (!state.selectMode) {
                sendKey(ic, keyCode)
                return@runAction
            }
            val et = ic.getExtractedText(ExtractedTextRequest(), 0)
            if (et?.text != null) {
                val len = et.text.length
                val anchor = if (state.selectionAnchor in 0..len) state.selectionAnchor else et.selectionStart.coerceIn(0, len)
                state.selectionAnchor = anchor
                val currentEnd = if (et.selectionEnd == anchor) et.selectionStart else et.selectionEnd
                val nextPos = (currentEnd + delta).coerceIn(0, len)
                ic.setSelection(anchor, nextPos)
            } else {
                sendKey(ic, keyCode, KeyEvent.META_SHIFT_ON)
            }
        }
    }

    private fun moveVertical(service: InputMethodService, state: PanelState, up: Boolean) {
        val keyCode = if (up) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
        val meta = if (state.selectMode) KeyEvent.META_SHIFT_ON else 0
        runAction(service) { ic -> sendKey(ic, keyCode, meta) }
    }

    private fun moveEdge(service: InputMethodService, state: PanelState, toStart: Boolean) {
        runAction(service) { ic ->
            val et = ic.getExtractedText(ExtractedTextRequest(), 0)
            if (et?.text != null) {
                val len = et.text.length
                if (state.selectMode) {
                    val anchor = if (state.selectionAnchor in 0..len) state.selectionAnchor else et.selectionStart.coerceIn(0, len)
                    state.selectionAnchor = anchor
                    if (toStart) ic.setSelection(0, anchor) else ic.setSelection(anchor, len)
                } else {
                    val target = if (toStart) 0 else len
                    ic.setSelection(target, target)
                }
            } else {
                val keyCode = if (toStart) KeyEvent.KEYCODE_MOVE_HOME else KeyEvent.KEYCODE_MOVE_END
                val meta = if (state.selectMode) KeyEvent.META_SHIFT_ON else 0
                sendKey(ic, keyCode, meta)
            }
        }
    }

    fun prepareForHotReload() {
        closeAll()
        panels.clear()
    }
}
