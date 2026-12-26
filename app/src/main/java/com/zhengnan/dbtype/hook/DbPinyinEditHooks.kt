package com.zhengnan.dbtype.hook

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * 拼音条点击编辑修改功能：
 * 点击候选栏上方拼音串（如 wo'zin'qing'bu'tao'hao）即可弹出原位单行编辑条并把光标落到点击字符处，
 * 支持手指按住左右拖动光标精准定位、仅修改错拼的字母，点确认/回车后调用豆包原生
 * KeyboardJni.handleJavaBackspaceClickEvent() 清空 C++ 引擎内部拼音缓冲，再合成键位触摸回放重新出词。
 */
internal object DbPinyinEditHooks {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val DOUBAO_KEYBOARD_JNI = "com.bytedance.android.doubaoime.KeyboardJni"
    private const val TAG_PINYIN_EDIT_BAR = "dbtype_pinyin_edit_bar"

    private val attachedViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private class EditState(
        val barRoot: LinearLayout,
        val scrubView: PinyinScrubView,
        val originalPure: String,
        val hlViewRef: WeakReference<TextView>,
        val nmViewRef: WeakReference<TextView>,
        val serviceRef: WeakReference<InputMethodService>
    )

    @Volatile private var activeState: EditState? = null
    @Volatile var isReplaying: Boolean = false
        private set

    private var deleteRepeatRunnable: Runnable? = null

    /**
     * 自定义拼音编辑视图：常显品牌色竖线光标与底部圆点，支持按住拖动流畅定位字符间隙。
     */
    @SuppressLint("ViewConstructor")
    private class PinyinScrubView(
        context: Context,
        private val brandColor: Int,
        textColor: Int
    ) : TextView(context) {
        private val buffer = StringBuilder()
        var cursorIndex: Int = 0
            private set

        private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = brandColor
            style = Paint.Style.FILL
        }
        private val cursorRect = RectF()
        private val density = context.resources.displayMetrics.density
        private val cursorHalfWidthPx = 1.1f * density
        private val cursorMarginVPx = 5f * density
        private val cursorDotRadiusPx = 3.2f * density

        init {
            textSize = 16f
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.08f
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            includeFontPadding = false
            setTextColor(textColor)
            val padH = dp(12f)
            setPadding(padH, 0, padH, 0)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
        }

        private fun dp(v: Float): Int =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt().coerceAtLeast(1)

        fun setPinyin(value: String, cursor: Int) {
            buffer.setLength(0)
            buffer.append(value)
            cursorIndex = cursor.coerceIn(0, buffer.length)
            text = buffer.toString()
            post { ensureCursorVisible() }
            invalidate()
        }

        fun insertAtCursor(ch: String) {
            val idx = cursorIndex.coerceIn(0, buffer.length)
            buffer.insert(idx, ch)
            cursorIndex = (idx + ch.length).coerceIn(0, buffer.length)
            text = buffer.toString()
            ensureCursorVisible()
            invalidate()
        }

        fun deleteBeforeCursor() {
            if (cursorIndex <= 0 || buffer.isEmpty()) return
            val removeAt = (cursorIndex - 1).coerceIn(0, buffer.length - 1)
            buffer.deleteCharAt(removeAt)
            cursorIndex = removeAt
            text = buffer.toString()
            ensureCursorVisible()
            invalidate()
        }

        fun currentText(): String = buffer.toString()

        private fun measureCharPositions(): FloatArray {
            val len = buffer.length
            val positions = FloatArray(len + 1)
            val curLayout = layout
            val textStr = buffer.toString()
            if (curLayout != null && curLayout.text?.length == len) {
                for (i in 0..len) {
                    positions[i] = curLayout.getPrimaryHorizontal(i)
                }
            } else {
                for (i in 0..len) {
                    positions[i] = paint.measureText(textStr, 0, i)
                }
            }
            return positions
        }

        private fun getCursorDrawX(): Float {
            val len = buffer.length
            val idx = cursorIndex.coerceIn(0, len)
            val localX = if (layout != null && layout.text?.length == len) {
                layout.getPrimaryHorizontal(idx)
            } else {
                paint.measureText(buffer.toString(), 0, idx)
            }
            return totalPaddingLeft + localX
        }

        private fun ensureCursorVisible() {
            val viewW = width
            if (viewW <= 0) return
            val visibleW = (viewW - totalPaddingLeft - totalPaddingRight).coerceAtLeast(1)
            val textTotalW = (getTextRightEdge() - totalPaddingLeft).coerceAtLeast(0f)
            val maxScroll = (textTotalW - visibleW + cursorDotRadiusPx * 2f).toInt().coerceAtLeast(0)
            val cursorLocalX = getCursorDrawX() - totalPaddingLeft
            var targetScroll = scrollX
            val safePad = dp(18f).toFloat()
            if (cursorLocalX - targetScroll < safePad) {
                targetScroll = (cursorLocalX - safePad).toInt()
            } else if (cursorLocalX - targetScroll > visibleW - safePad) {
                targetScroll = (cursorLocalX - visibleW + safePad).toInt()
            }
            targetScroll = targetScroll.coerceIn(0, maxScroll)
            if (targetScroll != scrollX) {
                scrollTo(targetScroll, 0)
            }
        }

        private fun getTextRightEdge(): Float {
            val len = buffer.length
            val localX = if (layout != null && layout.text?.length == len) {
                layout.getPrimaryHorizontal(len)
            } else {
                paint.measureText(buffer.toString(), 0, len)
            }
            return totalPaddingLeft + localX
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = getCursorDrawX()
            val top = cursorMarginVPx
            val bottom = (height - cursorMarginVPx - cursorDotRadiusPx * 0.7f).coerceAtLeast(top + dp(12f))
            cursorRect.set(cx - cursorHalfWidthPx, top, cx + cursorHalfWidthPx, bottom)
            canvas.drawRoundRect(cursorRect, cursorHalfWidthPx, cursorHalfWidthPx, cursorPaint)
            canvas.drawCircle(cx, bottom + cursorDotRadiusPx * 0.2f, cursorDotRadiusPx, cursorPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    updateCursorByTouchX(event.x)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    updateCursorByTouchX(event.x)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return true
        }

        private fun updateCursorByTouchX(touchX: Float) {
            val localX = touchX + scrollX - totalPaddingLeft
            val nearest = findNearestCursorIndex(localX, measureCharPositions())
            if (nearest != cursorIndex) {
                cursorIndex = nearest
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                ensureCursorVisible()
                invalidate()
            }
        }
    }

    /** 根据触摸点横坐标与各字符间隙位置数组，返回最近的合法光标索引。 */
    internal fun findNearestCursorIndex(localX: Float, charPositions: FloatArray): Int {
        if (charPositions.isEmpty()) return 0
        var bestIdx = 0
        var bestDist = abs(localX - charPositions[0])
        for (i in 1 until charPositions.size) {
            val dist = abs(localX - charPositions[i])
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun hook() {
        runCatching {
            val ims = InputMethodService::class.java
            ims.getMethod("onWindowHidden").hookAfter { closeAll() }
            ims.getMethod("onFinishInputView", Boolean::class.javaPrimitiveType).hookAfter { closeAll() }
            Log.i("Success: Hook Doubao inline pinyin edit bar")
        }.onFailure { Log.e(it) }
    }

    fun isEditing(): Boolean = activeState?.barRoot?.parent != null

    fun closeAll() {
        stopDeleteRepeat()
        val state = activeState ?: return
        activeState = null
        mainHandler.post {
            (state.barRoot.parent as? ViewGroup)?.removeView(state.barRoot)
        }
    }

    /** 为 CandidateListView 内的拼音高亮/普通文本视图挂载点击编辑检测（不破坏横向滚动）。 */
    @SuppressLint("ClickableViewAccessibility")
    fun attachToCandidateListView(root: ViewGroup) {
        val hlId = root.resources.getIdentifier("candidate_pinyin_highlight_text", "id", DOUBAO_PACKAGE)
        val nmId = root.resources.getIdentifier("candidate_pinyin_normal_text", "id", DOUBAO_PACKAGE)
        val hlView = if (hlId != 0) root.findViewById<TextView>(hlId) else null
        val nmView = if (nmId != 0) root.findViewById<TextView>(nmId) else null
        if (hlView == null && nmView == null) return

        val touchSlop = ViewConfiguration.get(root.context).scaledTouchSlop.toFloat()

        fun bindTarget(tv: TextView, isHighlight: Boolean) {
            if (tv in attachedViews) return
            attachedViews.add(tv)
            // 豆包原生将拼音 TextView 设为不可点击，补开 isClickable 确保短按能收到 ACTION_UP
            tv.isClickable = true
            var downX = 0f
            var downY = 0f
            var downTime = 0L
            tv.setOnTouchListener { v, ev ->
                if (!DbTypeSettings.readProfilesXposed().featurePinyinEdit) return@setOnTouchListener false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.x
                        downY = ev.y
                        downTime = SystemClock.uptimeMillis()
                    }
                    MotionEvent.ACTION_UP -> {
                        val dt = SystemClock.uptimeMillis() - downTime
                        if (dt < 400L && abs(ev.x - downX) < touchSlop && abs(ev.y - downY) < touchSlop) {
                            val hlText = hlView?.text?.toString().orEmpty()
                            val nmText = nmView?.text?.toString().orEmpty()
                            val fullRaw = hlText + nmText
                            val pure = extractPurePinyin(fullRaw)
                            if (pure.length >= 2) {
                                val localOffset = (v as? TextView)?.getOffsetForPosition(ev.x, ev.y) ?: 0
                                val rawOffset = if (isHighlight) localOffset else hlText.length + localOffset
                                val pureCursor = mapRawOffsetToPure(fullRaw, rawOffset).coerceIn(0, pure.length)
                                val svc = DbEditPanelHooks.getActiveService()
                                if (svc != null) {
                                    openEditBar(svc, pure, pureCursor, hlView, nmView)
                                    return@setOnTouchListener true
                                }
                            }
                        }
                    }
                }
                false
            }
        }

        hlView?.let { bindTarget(it, true) }
        nmView?.let { bindTarget(it, false) }
    }

    internal fun extractPurePinyin(raw: String): String =
        raw.filter { it in 'a'..'z' || it in 'A'..'Z' }.lowercase()

    /** 将带分词分隔符 `'` 的拼音字符串偏移映射为纯字母串的光标位置。 */
    internal fun mapRawOffsetToPure(rawWithSeparators: String, rawOffset: Int): Int {
        val limit = rawOffset.coerceIn(0, rawWithSeparators.length)
        var count = 0
        for (i in 0 until limit) {
            val ch = rawWithSeparators[i]
            if (ch in 'a'..'z' || ch in 'A'..'Z') count++
        }
        return count
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun openEditBar(
        service: InputMethodService,
        purePinyin: String,
        cursorPos: Int,
        hlView: TextView?,
        nmView: TextView?
    ) {
        DbAiInspirationPanel.closeAll()
        DbTextEditPanel.closeAll()
        DbClipboardPanel.closeAll()
        closeAll()

        val decor = service.window?.window?.decorView ?: return
        val wholeId = service.resources.getIdentifier("keyboard_whole", "id", DOUBAO_PACKAGE)
        val host = (if (wholeId != 0) decor.findViewById<View>(wholeId) else null) as? LinearLayout ?: return
        for (i in host.childCount - 1 downTo 0) {
            if (host.getChildAt(i).tag == TAG_PINYIN_EDIT_BAR) {
                host.removeViewAt(i)
            }
        }

        val isDark = DbTypeSettings.isHostDarkMode(service.resources)
        val snap = DbTypeSettings.readProfilesXposed().profile(isDark)
        val brand = snap.appearanceColors.getValue(BRAND_COLOR_ID)
        val brandFg = DbKeyboardDrawClassifier.contrastingActionForeground(brand, 255)
        val textColor = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val subColor = if (isDark) 0x99EBEBF5.toInt() else 0x8A3C3C43.toInt()
        val barBg = if (isDark) 0xE6222429.toInt() else 0xF5FFFFFF.toInt()
        val inputBg = if (isDark) 0x1FFFFFFF else 0xFFFFFFFF.toInt()
        val strokeColor = if (isDark) 0x2AFFFFFF else 0x22000000
        val dm = service.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val barRoot = LinearLayout(service).apply {
            tag = TAG_PINYIN_EDIT_BAR
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setPadding(dp(8f), dp(5f), dp(8f), dp(5f))
            background = GradientDrawable().apply {
                cornerRadius = dp(12f).toFloat()
                setColor(barBg)
                setStroke(dp(0.75f), strokeColor)
            }
        }

        val tagTv = TextView(service).apply {
            text = "拼音"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(brand)
            setPadding(dp(4f), 0, dp(6f), 0)
        }

        val scrubView = PinyinScrubView(service, brand, textColor).apply {
            setPinyin(purePinyin, cursorPos)
            background = GradientDrawable().apply {
                cornerRadius = dp(9f).toFloat()
                setColor(inputBg)
                setStroke(dp(1f), (brand and 0x00FFFFFF) or 0xAA000000.toInt())
            }
        }

        val okBtn = TextView(service).apply {
            text = "✓"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(brandFg)
            background = GradientDrawable().apply {
                cornerRadius = dp(9f).toFloat()
                setColor(brand)
            }
            setOnClickListener {
                DbHapticHooks.triggerForKey(service, isFuncKey = true)
                confirmAndReplay()
            }
        }

        val cancelBtn = TextView(service).apply {
            text = "✕"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(subColor)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isDark) 0x26FFFFFF else 0x14000000)
            }
            setOnClickListener {
                DbHapticHooks.triggerForKey(service, isFuncKey = true)
                closeAll()
            }
        }

        barRoot.addView(tagTv)
        barRoot.addView(scrubView, LinearLayout.LayoutParams(0, dp(38f), 1f))
        barRoot.addView(okBtn, LinearLayout.LayoutParams(dp(38f), dp(38f)).apply { marginStart = dp(6f) })
        barRoot.addView(cancelBtn, LinearLayout.LayoutParams(dp(32f), dp(32f)).apply { marginStart = dp(6f) })

        activeState = EditState(
            barRoot = barRoot,
            scrubView = scrubView,
            originalPure = purePinyin,
            hlViewRef = WeakReference(hlView),
            nmViewRef = WeakReference(nmView),
            serviceRef = WeakReference(service)
        )
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(8f)
            rightMargin = dp(8f)
            topMargin = dp(4f)
            bottomMargin = dp(3f)
        }
        host.addView(barRoot, 0, lp)
        DbHapticHooks.triggerForKey(service, isFuncKey = true)
    }

    /** 拦截编辑态下的键盘触摸：字母插入光标、退格删除、回车/空格确认回放。 */
    fun handleKeyboardTouch(view: View, event: MotionEvent): Boolean {
        val state = activeState ?: return false
        if (state.barRoot.parent == null) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = event.x
                val y = event.y
                val w = view.width.toFloat()
                val h = view.height.toFloat()
                if (isBackspaceArea(x, y, w, h)) {
                    deleteOneChar(state)
                    DbHapticHooks.triggerForKey(view.context, isFuncKey = true)
                    startDeleteRepeat(state, view)
                    return true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isBackspaceArea(event.x, event.y, view.width.toFloat(), view.height.toFloat())) {
                    stopDeleteRepeat()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                stopDeleteRepeat()
                val x = event.x
                val y = event.y
                val w = view.width.toFloat()
                val h = view.height.toFloat()
                if (isBackspaceArea(x, y, w, h)) return true

                val actionRect = DbKeyboardDrawHooks.getBottomRightActionRect(view)
                val isEnter = (actionRect != null && actionRect.contains(x.toInt(), y.toInt())) ||
                    (x >= w * 0.76f && y >= h * 0.76f)
                if (isEnter) {
                    DbHapticHooks.triggerForKey(view.context, isFuncKey = true)
                    confirmAndReplay()
                    return true
                }

                val isSpace = DbKeyboardDrawClassifier.isSpacebarRect(
                    left = (x - w * 0.05f).toInt(),
                    top = y.toInt(),
                    width = (w * 0.30f).toInt(),
                    height = (h * 0.16f).toInt(),
                    viewWidth = view.width,
                    viewHeight = view.height
                ) && y >= h * 0.74f && x in (w * 0.25f)..(w * 0.72f)
                if (isSpace) {
                    confirmAndReplay()
                    return true
                }

                val hitKey = DbKeyboardDrawHooks.hitTestKey(view, x, y)
                if (hitKey != null && hitKey.length == 1 && hitKey[0] in 'A'..'Z') {
                    insertChar(state, hitKey.lowercase())
                    DbHapticHooks.triggerForKey(view.context, isFuncKey = false)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                stopDeleteRepeat()
                return true
            }
        }
        return true
    }

    private fun isBackspaceArea(x: Float, y: Float, w: Float, h: Float): Boolean =
        w > 0f && h > 0f && x >= w * 0.83f && y in (h * 0.46f)..(h * 0.74f)

    private fun insertChar(state: EditState, ch: String) {
        state.scrubView.insertAtCursor(ch)
    }

    private fun deleteOneChar(state: EditState) {
        state.scrubView.deleteBeforeCursor()
    }

    private fun startDeleteRepeat(state: EditState, view: View) {
        stopDeleteRepeat()
        val runnable = object : Runnable {
            override fun run() {
                if (activeState !== state) return
                deleteOneChar(state)
                DbHapticHooks.triggerForKey(view.context, isFuncKey = false)
                mainHandler.postDelayed(this, 65L)
            }
        }
        deleteRepeatRunnable = runnable
        mainHandler.postDelayed(runnable, 360L)
    }

    private fun stopDeleteRepeat() {
        deleteRepeatRunnable?.let { mainHandler.removeCallbacks(it) }
        deleteRepeatRunnable = null
    }

    /**
     * 清空旧组字（精确调用原生 handleJavaBackspaceClickEvent() + 复检残余兜底退格触摸），
     * 再将修正后的拼音串按键帽中心坐标合成回放给豆包键盘引擎。
     */
    private fun confirmAndReplay() {
        val state = activeState ?: return
        val corrected = extractPurePinyin(state.scrubView.currentText())
        val originalPure = state.originalPure
        val hlRef = state.hlViewRef
        val nmRef = state.nmViewRef
        closeAll()

        if (corrected == originalPure) return
        val kbView = DbKeyboardDrawHooks.getActiveKeyboardView()
        isReplaying = true

        try {
            // 步骤 A：精确调用豆包原生 C++ 引擎退格事件清空拼音缓冲（不多删，避免误删已上屏文本）
            invokeNativeBackspace(originalPure.length)

            // 步骤 B：延时 75ms 复检拼音条残余，若有残余则兜底合成退格键触摸
            mainHandler.postDelayed({
                try {
                    val currentRaw = hlRef.get()?.text?.toString().orEmpty() + nmRef.get()?.text?.toString().orEmpty()
                    val remain = extractPurePinyin(currentRaw).length.coerceAtMost(originalPure.length)
                    if (remain > 0 && kbView != null && kbView.width > 0 && kbView.height > 0) {
                        val bsX = kbView.width * 0.91f
                        val bsY = kbView.height * 0.60f
                        for (i in 0 until remain) {
                            mainHandler.postDelayed({
                                dispatchSyntheticTap(kbView, bsX, bsY)
                            }, i * 12L)
                        }
                        mainHandler.postDelayed({
                            replayCorrected(kbView, corrected)
                        }, remain * 12L + 75L)
                    } else {
                        mainHandler.postDelayed({
                            replayCorrected(kbView, corrected)
                        }, 20L)
                    }
                } catch (t: Throwable) {
                    isReplaying = false
                    Log.e(t)
                }
            }, 75L)
        } catch (t: Throwable) {
            isReplaying = false
            Log.e(t)
        }
    }

    private fun replayCorrected(kbView: View?, corrected: String) {
        if (kbView == null || corrected.isEmpty()) {
            isReplaying = false
            return
        }
        try {
            corrected.forEachIndexed { idx, ch ->
                val delayMs = idx * 14L
                mainHandler.postDelayed({
                    try {
                        val center = DbKeyboardDrawHooks.getKeyCenter(kbView, ch.uppercase())
                        if (center != null) {
                            dispatchSyntheticTap(kbView, center.first, center.second)
                        }
                    } finally {
                        if (idx == corrected.lastIndex) {
                            mainHandler.postDelayed({ isReplaying = false }, 60L)
                        }
                    }
                }, delayMs)
            }
        } catch (t: Throwable) {
            isReplaying = false
            Log.e(t)
        }
    }

    private fun dispatchSyntheticTap(target: View, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 4L, MotionEvent.ACTION_UP, x, y, 0)
        try {
            runCatching {
                target.dispatchTouchEvent(down)
                target.dispatchTouchEvent(up)
            }
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun invokeNativeBackspace(count: Int) {
        if (count <= 0) return
        runCatching {
            val jniClass = Class.forName(DOUBAO_KEYBOARD_JNI)
            val jni = runCatching { jniClass.getMethod("getKeyboardJni").invoke(null) }.getOrNull() ?: return
            val backspaceMethod = jniClass.declaredMethods.firstOrNull {
                it.name == "handleJavaBackspaceClickEvent" && it.parameterCount == 0
            }?.apply { isAccessible = true } ?: return
            repeat(count) {
                runCatching { backspaceMethod.invoke(jni) }
            }
        }.onFailure { Log.e(it) }
    }

    fun prepareForHotReload() {
        closeAll()
        attachedViews.clear()
        isReplaying = false
    }
}
