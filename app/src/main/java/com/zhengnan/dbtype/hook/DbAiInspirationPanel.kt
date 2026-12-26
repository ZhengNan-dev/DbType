package com.zhengnan.dbtype.hook

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.Selection
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.SurroundingText
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.zhengnan.dbtype.ai.DbAiClient
import com.zhengnan.dbtype.ai.DbAiPresetStore
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.hookBefore
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors

/**
 * 「✨ AI 灵感」面板：挂载于 keyboard_whole（垂直 LinearLayout）顶部 index 0，零遮挡下方键盘。
 * 微调输入框采用无焦点 InputConnection 代理模式，点击后直接用豆包自身键盘输入，不弹系统键盘。
 */
internal object DbAiInspirationPanel {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val DOUBAO_KEYBOARD_JNI = "com.bytedance.android.doubaoime.KeyboardJni"
    private const val TAG_AI_INSPIRATION_PANEL = "dbtype_ai_inspiration_panel"
    private val SYSTEM_IC_CLASSES = listOf(
        "android.inputmethodservice.RemoteInputConnection",
        "com.android.internal.view.InputConnectionWrapper"
    )
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private class PanelState(
        val root: LinearLayout,
        var promptInput: EditText? = null,
        var promptInputActive: Boolean = false,
        var cachedInputConnection: PromptInputConnection? = null,
        var savedExtra: String = "",
        var lastStylePrompt: String = "",
        var lastResult: String = "",
        var lastDebugLog: String = "",
        var isErrorState: Boolean = false,
        var isGenerating: Boolean = false,
        var requestToken: Int = 0
    )

    private val panels = WeakHashMap<InputMethodService, PanelState>()
    @Volatile private var activePromptStateRef: WeakReference<PanelState>? = null
    @Volatile private var activePromptServiceRef: WeakReference<InputMethodService>? = null
    @Volatile private var bypassPromptProxy = false

    fun hook() {
        runCatching {
            var hookedClassCount = 0
            SYSTEM_IC_CLASSES.forEach { className ->
                val cls = runCatching { Class.forName(className) }.getOrNull() ?: return@forEach
                val count = hookSystemInputConnection(cls)
                if (count > 0) {
                    hookedClassCount++
                    Log.i("Success: Hook $className ($count methods) for AI prompt input")
                }
            }
            if (hookedClassCount == 0) {
                Log.e("Failed: No system InputConnection implementation found to hook")
            }

            val ims = InputMethodService::class.java
            ims.getMethod("onWindowHidden").hookAfter { param ->
                val svc = param.thisObject as? InputMethodService ?: return@hookAfter
                deactivatePromptInput(svc)
            }
            ims.getMethod("onFinishInputView", Boolean::class.javaPrimitiveType).hookAfter { param ->
                val svc = param.thisObject as? InputMethodService ?: return@hookAfter
                deactivatePromptInput(svc)
            }
            Log.i("Success: Hook Doubao AI Inspiration Panel")
        }.onFailure { Log.e(it) }
    }

    private fun resolveActivePromptConnection(targetInstance: Any?): PromptInputConnection? {
        if (bypassPromptProxy || targetInstance == null) return null
        val svc = activePromptServiceRef?.get() ?: return null
        val state = activePromptStateRef?.get() ?: return null
        if (!state.promptInputActive || !state.root.isAttachedToWindow) return null
        if (svc.currentInputConnection !== targetInstance) return null
        return getOrCreatePromptConnection(state, svc)
    }

    /**
     * 透明拦截系统 RemoteInputConnection / InputConnectionWrapper：
     * 不改变 getCurrentInputConnection() / getCommonPhraseIC() 返回引用，
     * 从而让豆包 ImeService.l/m/n 与 w6.c/w6.d 校验器 100% 通过。
     */
    private fun hookSystemInputConnection(cls: Class<*>): Int {
        var hooked = 0
        cls.declaredMethods.forEach { method ->
            val name = method.name
            val p = method.parameterTypes
            val matched = when (name) {
                "commitText" -> (p.size == 2 && p[1] == Int::class.javaPrimitiveType) ||
                    (p.size == 3 && p[1] == Int::class.javaPrimitiveType)
                "setComposingText" -> (p.size == 2 && p[1] == Int::class.javaPrimitiveType) ||
                    (p.size == 3 && p[1] == Int::class.javaPrimitiveType)
                "setComposingRegion" -> (p.size == 2 && p[0] == Int::class.javaPrimitiveType && p[1] == Int::class.javaPrimitiveType) ||
                    (p.size == 3 && p[0] == Int::class.javaPrimitiveType && p[1] == Int::class.javaPrimitiveType)
                "finishComposingText" -> p.isEmpty()
                "deleteSurroundingText" -> p.size == 2 && p[0] == Int::class.javaPrimitiveType && p[1] == Int::class.javaPrimitiveType
                "deleteSurroundingTextInCodePoints" -> p.size == 2 && p[0] == Int::class.javaPrimitiveType && p[1] == Int::class.javaPrimitiveType
                "sendKeyEvent" -> p.size == 1 && p[0] == KeyEvent::class.java
                "performEditorAction" -> p.size == 1 && p[0] == Int::class.javaPrimitiveType
                "beginBatchEdit" -> p.isEmpty()
                "endBatchEdit" -> p.isEmpty()
                "setSelection" -> p.size == 2 && p[0] == Int::class.javaPrimitiveType && p[1] == Int::class.javaPrimitiveType
                "getTextBeforeCursor" -> p.size == 2 && p[0] == Int::class.javaPrimitiveType && p[1] == Int::class.javaPrimitiveType
                "getTextAfterCursor" -> p.size == 2 && p[0] == Int::class.javaPrimitiveType && p[1] == Int::class.javaPrimitiveType
                "getSelectedText" -> p.size == 1 && p[0] == Int::class.javaPrimitiveType
                "getExtractedText" -> p.size == 2 && p[0] == ExtractedTextRequest::class.java && p[1] == Int::class.javaPrimitiveType
                "getSurroundingText" -> p.size == 3 &&
                    p[0] == Int::class.javaPrimitiveType &&
                    p[1] == Int::class.javaPrimitiveType &&
                    p[2] == Int::class.javaPrimitiveType
                "replaceText" -> p.size == 5 &&
                    p[0] == Int::class.javaPrimitiveType &&
                    p[1] == Int::class.javaPrimitiveType &&
                    p[3] == Int::class.javaPrimitiveType
                else -> false
            }
            if (!matched) return@forEach

            val ok = runCatching {
                method.isAccessible = true
                method.hookBefore { param ->
                    val ic = resolveActivePromptConnection(param.thisObject) ?: return@hookBefore
                    param.result = when (name) {
                        "commitText" -> ic.commitText(param[0] as? CharSequence, param[1] as Int)
                        "setComposingText" -> ic.setComposingText(param[0] as? CharSequence, param[1] as Int)
                        "setComposingRegion" -> ic.setComposingRegion(param[0] as Int, param[1] as Int)
                        "finishComposingText" -> ic.finishComposingText()
                        "deleteSurroundingText" -> ic.deleteSurroundingText(param[0] as Int, param[1] as Int)
                        "deleteSurroundingTextInCodePoints" -> ic.deleteSurroundingTextInCodePoints(param[0] as Int, param[1] as Int)
                        "sendKeyEvent" -> ic.sendKeyEvent(param[0] as? KeyEvent)
                        "performEditorAction" -> ic.performEditorAction(param[0] as Int)
                        "beginBatchEdit" -> ic.beginBatchEdit()
                        "endBatchEdit" -> ic.endBatchEdit()
                        "setSelection" -> ic.setSelection(param[0] as Int, param[1] as Int)
                        "getTextBeforeCursor" -> ic.getTextBeforeCursor(param[0] as Int, param[1] as Int)
                        "getTextAfterCursor" -> ic.getTextAfterCursor(param[0] as Int, param[1] as Int)
                        "getSelectedText" -> ic.getSelectedText(param[0] as Int)
                        "getExtractedText" -> ic.getExtractedText(param[0] as? ExtractedTextRequest, param[1] as Int)
                        "getSurroundingText" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            ic.getSurroundingText(param[0] as Int, param[1] as Int, param[2] as Int)
                        } else {
                            null
                        }
                        "replaceText" -> ic.replaceTextRange(
                            param[0] as Int,
                            param[1] as Int,
                            param[2] as? CharSequence,
                            param[3] as Int
                        )
                        else -> return@hookBefore
                    }
                }
                true
            }.getOrDefault(false)
            if (ok) hooked++
        }
        return hooked
    }

    private fun getOrCreatePromptConnection(
        state: PanelState,
        service: InputMethodService
    ): PromptInputConnection? {
        val editText = state.promptInput ?: return null
        val cached = state.cachedInputConnection
        if (cached != null && cached.target === editText) return cached
        return PromptInputConnection(editText, state) {
            // 点击微调框内回车/发送时直接触发一次生成
            generate(service, state, stylePrompt = "")
        }.also {
            state.cachedInputConnection = it
        }
    }

    /** 清理豆包原生拼音组字缓冲与候选栏，防止切换微调框或关闭面板时残留拼音。 */
    private fun clearDoubaoPreedit() {
        runCatching {
            val jniClass = Class.forName(DOUBAO_KEYBOARD_JNI)
            val jni = runCatching {
                jniClass.getMethod("getKeyboardJni").invoke(null)
            }.getOrNull()
            val finishMethod = jniClass.declaredMethods.firstOrNull {
                it.name == "finishPreedit" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }?.apply { isAccessible = true }
            if (finishMethod != null) {
                val target = if (java.lang.reflect.Modifier.isStatic(finishMethod.modifiers)) null else jni
                if (target != null || java.lang.reflect.Modifier.isStatic(finishMethod.modifiers)) {
                    runCatching { finishMethod.invoke(target, true) }
                }
            }
            val clearMethod = jniClass.declaredMethods.firstOrNull {
                it.name == "clearCompStr" && it.parameterCount == 0
            }?.apply { isAccessible = true }
            if (clearMethod != null) {
                val target = if (java.lang.reflect.Modifier.isStatic(clearMethod.modifiers)) null else jni
                if (target != null || java.lang.reflect.Modifier.isStatic(clearMethod.modifiers)) {
                    runCatching { clearMethod.invoke(target) }
                }
            }
        }
    }

    /** 绕过微调框输入代理，临时访问原应用真实的 InputConnection。 */
    fun <T> withRealInputConnection(service: InputMethodService, block: (InputConnection) -> T): T? {
        val prev = bypassPromptProxy
        bypassPromptProxy = true
        return try {
            val ic = service.currentInputConnection ?: return null
            block(ic)
        } finally {
            bypassPromptProxy = prev
        }
    }

    fun isOpen(service: InputMethodService): Boolean =
        panels[service]?.root?.parent != null

    fun toggle(service: InputMethodService) {
        mainHandler.post {
            if (isOpen(service)) close(service) else open(service)
        }
    }

    fun closeAll() {
        panels.keys.toList().forEach { close(it) }
    }

    fun close(service: InputMethodService) {
        val state = panels.remove(service) ?: return
        val wasActive = state.promptInputActive || activePromptStateRef?.get() === state
        if (wasActive) {
            runCatching { state.cachedInputConnection?.finishComposingText() }
        }
        state.requestToken++
        state.isGenerating = false
        state.promptInputActive = false
        state.cachedInputConnection = null
        if (activePromptStateRef?.get() === state) {
            activePromptStateRef = null
            activePromptServiceRef = null
        }
        (state.root.parent as? ViewGroup)?.removeView(state.root)
        clearDoubaoPreedit()
    }

    private fun deactivatePromptInput(service: InputMethodService) {
        val state = panels[service] ?: return
        val wasActive = state.promptInputActive || activePromptStateRef?.get() === state
        if (wasActive) {
            runCatching { state.cachedInputConnection?.finishComposingText() }
        }
        state.promptInputActive = false
        if (activePromptStateRef?.get() === state) {
            activePromptStateRef = null
            activePromptServiceRef = null
        }
        state.promptInput?.let { et ->
            et.isCursorVisible = false
            updateInputRowBorder(service, et.parent as? View, active = false)
        }
        if (wasActive) {
            clearDoubaoPreedit()
        }
    }

    private fun open(service: InputMethodService) {
        val profiles = DbTypeSettings.readProfilesXposed()
        if (!profiles.aiInspirationEnabled) {
            Toast.makeText(service, "请在 DbType「功能」页开启 AI 灵感面板", Toast.LENGTH_SHORT).show()
            return
        }
        // 与全键盘文字编辑面板、底部剪贴板/常用语面板、拼音编辑条互斥
        DbTextEditPanel.closeAll()
        DbClipboardPanel.closeAll()
        DbPinyinEditHooks.closeAll()
        close(service)

        val host = findKeyboardWholeHost(service) ?: run {
            Toast.makeText(service, "未找到 keyboard_whole 挂载点", Toast.LENGTH_SHORT).show()
            return
        }
        for (i in host.childCount - 1 downTo 0) {
            if (host.getChildAt(i).tag == TAG_AI_INSPIRATION_PANEL) {
                host.removeViewAt(i)
            }
        }

        val dm = service.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val root = LinearLayout(service).apply {
            tag = TAG_AI_INSPIRATION_PANEL
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        val state = PanelState(root)
        panels[service] = state

        showInputView(service, state)

        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = dp(8f)
            rightMargin = dp(8f)
            topMargin = dp(6f)
            bottomMargin = dp(4f)
        }
        host.addView(root, 0, lp)
    }

    private fun findKeyboardWholeHost(service: InputMethodService): LinearLayout? {
        val decor = service.window?.window?.decorView ?: return null
        val wholeId = service.resources.getIdentifier("keyboard_whole", "id", DOUBAO_PACKAGE)
        if (wholeId != 0) {
            (decor.findViewById<View>(wholeId) as? LinearLayout)?.let { return it }
        }
        val imeId = service.resources.getIdentifier("ime_inputview", "id", DOUBAO_PACKAGE)
        val imeRoot = if (imeId != 0) decor.findViewById<ViewGroup>(imeId) else null
        return imeRoot?.let { if (wholeId != 0) it.findViewById<View>(wholeId) as? LinearLayout else null }
    }

    private fun showInputView(service: InputMethodService, state: PanelState) {
        val profiles = DbTypeSettings.readProfilesXposed()
        val isDark = DbTypeSettings.isHostDarkMode(service.resources)
        val snap = profiles.profile(isDark)
        val brand = snap.appearanceColors.getValue(BRAND_COLOR_ID)
        val brandFg = DbKeyboardDrawClassifier.contrastingActionForeground(brand, 255)
        val textColor = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val subColor = if (isDark) 0x99EBEBF5.toInt() else 0x8A3C3C43.toInt()
        val panelBg = if (isDark) 0xE6222429.toInt() else 0xF5FFFFFF.toInt()
        val chipBg = if (isDark) 0x29FFFFFF else 0xFFF1F3F7.toInt()
        val inputBg = if (isDark) 0x1FFFFFFF else 0xFFFFFFFF.toInt()
        val strokeColor = if (isDark) 0x28FFFFFF else 0x22000000
        val dm = service.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val root = state.root
        root.removeAllViews()
        root.background = GradientDrawable().apply {
            cornerRadius = dp(16f).toFloat()
            setColor(panelBg)
            setStroke(dp(0.75f), strokeColor)
        }

        // 标题行
        val header = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(service).apply {
            text = "✨ AI 灵感"
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(brand)
        }
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val closeBtn = TextView(service).apply {
            text = "✕"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(subColor)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(chipBg)
            }
            setOnClickListener {
                DbHapticHooks.triggerForKey(service, isFuncKey = true)
                close(service)
            }
        }
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(28f), dp(28f)))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8f)
        })

        // 微调输入行：无焦点 EditText + 清空 ✕ + 生成按钮
        val inputRow = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val inputWrap = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), 0, dp(6f), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(10f).toFloat()
                setColor(inputBg)
                setStroke(dp(1f), strokeColor)
            }
        }
        val editText = EditText(service).apply {
            hint = "微调要求（点击激活输入，长按粘贴）"
            textSize = 12.5f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            background = null
            setTextColor(textColor)
            setHintTextColor(subColor)
            setText(state.savedExtra)
            setSelection(text?.length ?: 0)
            isFocusable = false
            isFocusableInTouchMode = false
            isCursorVisible = false
            showSoftInputOnFocus = false
            setOnClickListener {
                state.promptInputActive = !state.promptInputActive
                if (state.promptInputActive) {
                    // 先清空宿主输入框可能未上屏的拼音残留，再切到微调框代理
                    clearDoubaoPreedit()
                    activePromptStateRef = WeakReference(state)
                    activePromptServiceRef = WeakReference(service)
                    getOrCreatePromptConnection(state, service)
                    isCursorVisible = true
                    setSelection(text?.length ?: 0)
                    updateInputRowBorder(service, inputWrap, active = true)
                    Toast.makeText(service, "已激活微调输入，可直接用下方键盘输入", Toast.LENGTH_SHORT).show()
                } else {
                    deactivatePromptInput(service)
                }
            }
            setOnLongClickListener {
                pasteClipboardIntoEditText(service, this, state)
                true
            }
        }
        state.promptInput = editText
        inputWrap.addView(editText, LinearLayout.LayoutParams(0, dp(36f), 1f))

        val clearBtn = TextView(service).apply {
            text = "✕"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(subColor)
            setOnClickListener {
                editText.setText("")
                state.savedExtra = ""
                DbHapticHooks.triggerForKey(service, isFuncKey = false)
            }
        }
        inputWrap.addView(clearBtn, LinearLayout.LayoutParams(dp(26f), dp(28f)))
        inputRow.addView(inputWrap, LinearLayout.LayoutParams(0, dp(38f), 1f).apply {
            marginEnd = dp(8f)
        })

        val genBtn = TextView(service).apply {
            text = "生成"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(brandFg)
            background = GradientDrawable().apply {
                cornerRadius = dp(10f).toFloat()
                setColor(brand)
            }
            setOnClickListener {
                DbHapticHooks.triggerForKey(service, isFuncKey = true)
                state.savedExtra = editText.text?.toString().orEmpty()
                generate(service, state, stylePrompt = "")
            }
        }
        inputRow.addView(genBtn, LinearLayout.LayoutParams(dp(64f), dp(38f)))
        root.addView(inputRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8f)
        })

        // 预设风格胶囊流式布局
        val flow = SimpleFlowLayout(service, dp(6f), dp(6f))
        val presets = DbAiPresetStore.decode(profiles.aiPresetsJson).filter { it.enabled }
        presets.forEach { preset ->
            val chip = TextView(service).apply {
                text = preset.name
                textSize = 12.5f
                gravity = Gravity.CENTER
                setTextColor(textColor)
                setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(999f).toFloat()
                    setColor(chipBg)
                }
                setOnClickListener {
                    DbHapticHooks.triggerForKey(service, isFuncKey = false)
                    state.savedExtra = editText.text?.toString().orEmpty()
                    generate(service, state, stylePrompt = preset.prompt)
                }
            }
            flow.addView(chip, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(flow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun updateInputRowBorder(context: Context, wrap: View?, active: Boolean) {
        val bg = wrap?.background as? GradientDrawable ?: return
        val isDark = DbTypeSettings.isHostDarkMode(context.resources)
        val brand = DbTypeSettings.readProfilesXposed().profile(isDark).appearanceColors.getValue(BRAND_COLOR_ID)
        val strokeColor = if (active) brand else (if (isDark) 0x28FFFFFF else 0x22000000)
        val widthPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            if (active) 1.5f else 1f,
            context.resources.displayMetrics
        ).toInt().coerceAtLeast(1)
        bg.setStroke(widthPx, strokeColor)
    }

    private fun pasteClipboardIntoEditText(context: Context, editText: EditText, state: PanelState) {
        runCatching {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (text.isNotEmpty()) {
                editText.setText(text)
                editText.setSelection(text.length)
                state.savedExtra = text
                Toast.makeText(context, "已粘贴微调要求", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun generate(service: InputMethodService, state: PanelState, stylePrompt: String) {
        val profiles = DbTypeSettings.readProfilesXposed()
        deactivatePromptInput(service)
        state.lastStylePrompt = stylePrompt

        val sourceText = withRealInputConnection(service) { ic ->
            val sel = ic.getSelectedText(0)?.toString().orEmpty()
            if (sel.isNotBlank()) sel else ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString().orEmpty()
        }.orEmpty()

        val composed = DbAiClient.composeInspirationPrompt(sourceText, stylePrompt, state.savedExtra)
        if (composed is DbAiClient.ComposedPrompt.Hint) {
            Toast.makeText(service, composed.message, Toast.LENGTH_SHORT).show()
            return
        }
        composed as DbAiClient.ComposedPrompt.Ready

        val logBuf = StringBuilder()
        if (profiles.aiDebugLogEnabled) {
            logBuf.append("API: ").append(DbAiClient.buildEndpointUrl(profiles.aiApiUrl)).append('\n')
            logBuf.append("Model: ").append(profiles.aiModel).append('\n')
            logBuf.append("System: ").append(composed.systemPrompt).append('\n')
            logBuf.append("User: ").append(composed.userContent.take(300)).append('\n')
        }

        val token = ++state.requestToken
        state.isGenerating = true
        showLoadingView(service, state)

        executor.execute {
            val result = DbAiClient.chatCompletion(
                apiUrl = profiles.aiApiUrl,
                apiKey = profiles.aiApiKey,
                model = profiles.aiModel,
                reasoningEffort = profiles.aiReasoningEffort,
                systemPrompt = composed.systemPrompt,
                userContent = composed.userContent
            )
            mainHandler.post {
                if (state.requestToken != token || !state.root.isAttachedToWindow) return@post
                state.isGenerating = false
                result.onSuccess { text ->
                    state.isErrorState = false
                    state.lastResult = text
                    if (profiles.aiDebugLogEnabled) {
                        logBuf.append("Status: OK\nOutput: ").append(text.take(400))
                    }
                    state.lastDebugLog = logBuf.toString()
                    showResultView(service, state)
                }.onFailure { err ->
                    state.isErrorState = true
                    val msg = err.message ?: err.javaClass.simpleName
                    state.lastResult = msg
                    logBuf.append("Status: ERROR\nDetail: ").append(msg)
                    state.lastDebugLog = logBuf.toString()
                    showResultView(service, state)
                }
            }
        }
    }

    private fun showLoadingView(service: InputMethodService, state: PanelState) {
        val isDark = DbTypeSettings.isHostDarkMode(service.resources)
        val textColor = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val subColor = if (isDark) 0x99EBEBF5.toInt() else 0x8A3C3C43.toInt()
        val chipBg = if (isDark) 0x29FFFFFF else 0xFFF1F3F7.toInt()
        val dm = service.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val root = state.root
        root.removeAllViews()
        val row = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(12f), dp(4f), dp(12f))
        }
        row.addView(TextView(service).apply {
            text = "✨ AI 思考生成中..."
            textSize = 14f
            setTextColor(textColor)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(service).apply {
            text = "返回"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(subColor)
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            background = GradientDrawable().apply {
                cornerRadius = dp(999f).toFloat()
                setColor(chipBg)
            }
            setOnClickListener {
                state.requestToken++
                state.isGenerating = false
                showInputView(service, state)
            }
        })
        root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun showResultView(service: InputMethodService, state: PanelState) {
        val isDark = DbTypeSettings.isHostDarkMode(service.resources)
        val snap = DbTypeSettings.readProfilesXposed().profile(isDark)
        val brand = snap.appearanceColors.getValue(BRAND_COLOR_ID)
        val brandFg = DbKeyboardDrawClassifier.contrastingActionForeground(brand, 255)
        val textColor = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val subColor = if (isDark) 0x99EBEBF5.toInt() else 0x8A3C3C43.toInt()
        val chipBg = if (isDark) 0x29FFFFFF else 0xFFF1F3F7.toInt()
        val dm = service.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val root = state.root
        root.removeAllViews()

        val header = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(service).apply {
            text = if (state.isErrorState) "⚠️ 调试/异常反馈" else "✨ AI 建议"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (state.isErrorState) 0xFFFF453A.toInt() else brand)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(TextView(service).apply {
            text = "✕"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(subColor)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(chipBg)
            }
            setOnClickListener { close(service) }
        }, LinearLayout.LayoutParams(dp(28f), dp(28f)))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(6f)
        })

        val scroll = ScrollView(service).apply {
            addView(TextView(service).apply {
                text = state.lastResult
                textSize = 13f
                setTextColor(textColor)
                setLineSpacing(dp(2f).toFloat(), 1.0f)
                setPadding(dp(2f), dp(2f), dp(2f), dp(4f))
            })
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8f)
        })
        // 限制最大高度避免撑爆屏幕
        scroll.post {
            val maxH = dp(128f)
            if (scroll.height > maxH) {
                scroll.layoutParams = scroll.layoutParams.apply { height = maxH }
            }
        }

        val btnRow = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addAction(label: String, primary: Boolean = false, onClick: () -> Unit) {
            val btn = TextView(service).apply {
                text = label
                textSize = 12f
                typeface = if (primary) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                gravity = Gravity.CENTER
                setTextColor(if (primary) brandFg else textColor)
                background = GradientDrawable().apply {
                    cornerRadius = dp(10f).toFloat()
                    setColor(if (primary) brand else chipBg)
                }
                setOnClickListener {
                    DbHapticHooks.triggerForKey(service, isFuncKey = primary)
                    onClick()
                }
            }
            btnRow.addView(btn, LinearLayout.LayoutParams(0, dp(34f), 1f).apply {
                if (btnRow.childCount > 0) marginStart = dp(6f)
            })
        }

        addAction("换一个") { generate(service, state, state.lastStylePrompt) }
        addAction("仅复制") {
            copyToClipboard(service, state.lastResult)
            Toast.makeText(service, "已复制建议内容", Toast.LENGTH_SHORT).show()
        }
        addAction("返回微调") { showInputView(service, state) }
        if (state.isErrorState) {
            addAction("复制日志", primary = true) {
                copyToClipboard(service, state.lastDebugLog.ifBlank { state.lastResult })
                Toast.makeText(service, "已复制调试日志", Toast.LENGTH_SHORT).show()
            }
        } else {
            addAction("采用上屏", primary = true) {
                applyResultToTarget(service, state.lastResult)
                close(service)
            }
        }
        root.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun applyResultToTarget(service: InputMethodService, result: String) {
        withRealInputConnection(service) { ic ->
            ic.beginBatchEdit()
            try {
                val sel = ic.getSelectedText(0)
                if (!sel.isNullOrEmpty()) {
                    ic.commitText(result, 1)
                } else {
                    val full = ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString()
                    if (!full.isNullOrEmpty()) {
                        ic.setSelection(0, full.length)
                    }
                    ic.commitText(result, 1)
                }
            } finally {
                ic.endBatchEdit()
            }
        }
    }

    private fun copyToClipboard(context: Context, text: String) {
        runCatching {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return
            cm.setPrimaryClip(ClipData.newPlainText("DbType AI", text))
        }
    }

    /** 轻量自定义流式换行布局，用于渲染 AI 风格预设胶囊。 */
    private class SimpleFlowLayout(
        context: Context,
        private val hGap: Int,
        private val vGap: Int
    ) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxW = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            var lineW = 0
            var lineH = 0
            var totalH = paddingTop + paddingBottom
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                measureChild(child, widthMeasureSpec, heightMeasureSpec)
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (lineW > 0 && lineW + hGap + cw > maxW) {
                    totalH += lineH + vGap
                    lineW = cw
                    lineH = ch
                } else {
                    lineW = if (lineW == 0) cw else lineW + hGap + cw
                    lineH = maxOf(lineH, ch)
                }
            }
            if (lineH > 0) totalH += lineH
            setMeasuredDimension(resolveSize(MeasureSpec.getSize(widthMeasureSpec), widthMeasureSpec), resolveSize(totalH, heightMeasureSpec))
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val maxW = r - l - paddingRight
            var x = paddingLeft
            var y = paddingTop
            var lineH = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (x > paddingLeft && x + cw > maxW) {
                    x = paddingLeft
                    y += lineH + vGap
                    lineH = 0
                }
                child.layout(x, y, x + cw, y + ch)
                x += cw + hGap
                lineH = maxOf(lineH, ch)
            }
        }
    }

    /** 将豆包输入法按键直接重定向至「微调要求」EditText（完整实现 BaseInputConnection 与批编辑返回值）。 */
    private class PromptInputConnection(
        val target: EditText,
        private val state: PanelState,
        private val onEnter: () -> Unit
    ) : BaseInputConnection(target, true) {

        private inline fun runOnMain(crossinline block: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                block()
            } else {
                mainHandler.post { block() }
            }
        }

        private fun ensureSelectionValid(): Editable? {
            val ed = target.editableText ?: return null
            val len = ed.length
            val start = Selection.getSelectionStart(ed)
            val end = Selection.getSelectionEnd(ed)
            if (start !in 0..len || end !in 0..len) {
                Selection.setSelection(ed, len, len)
            }
            return ed
        }

        private fun syncSavedExtra() {
            state.savedExtra = target.text?.toString().orEmpty()
            target.isCursorVisible = state.promptInputActive
        }

        override fun getEditable(): Editable = target.editableText

        override fun beginBatchEdit(): Boolean {
            runOnMain { target.beginBatchEdit() }
            return true
        }

        override fun endBatchEdit(): Boolean {
            runOnMain { target.endBatchEdit() }
            return true
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val payload = text ?: ""
            runOnMain {
                ensureSelectionValid()
                super.commitText(payload, newCursorPosition)
                syncSavedExtra()
            }
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val payload = text ?: ""
            runOnMain {
                ensureSelectionValid()
                super.setComposingText(payload, newCursorPosition)
                syncSavedExtra()
            }
            return true
        }

        override fun setComposingRegion(start: Int, end: Int): Boolean {
            runOnMain {
                val ed = ensureSelectionValid() ?: return@runOnMain
                val s = start.coerceIn(0, ed.length)
                val e = end.coerceIn(s, ed.length)
                super.setComposingRegion(s, e)
            }
            return true
        }

        override fun finishComposingText(): Boolean {
            runOnMain {
                ensureSelectionValid()
                super.finishComposingText()
                syncSavedExtra()
            }
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            runOnMain {
                val ed = ensureSelectionValid() ?: return@runOnMain
                val before = beforeLength.coerceAtLeast(0)
                val after = afterLength.coerceAtLeast(0)
                val ok = super.deleteSurroundingText(before, after)
                if (!ok && before > 0) {
                    val start = Selection.getSelectionStart(ed).coerceIn(0, ed.length)
                    val end = Selection.getSelectionEnd(ed).coerceIn(0, ed.length)
                    val selMin = minOf(start, end)
                    val selMax = maxOf(start, end)
                    val delFrom = (selMin - before).coerceAtLeast(0)
                    val delTo = (selMax + after).coerceAtMost(ed.length)
                    if (delTo > delFrom) {
                        ed.delete(delFrom, delTo)
                    }
                }
                syncSavedExtra()
            }
            return true
        }

        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
            runOnMain {
                ensureSelectionValid()
                super.deleteSurroundingTextInCodePoints(beforeLength.coerceAtLeast(0), afterLength.coerceAtLeast(0))
                syncSavedExtra()
            }
            return true
        }

        fun replaceTextRange(start: Int, end: Int, text: CharSequence?, newCursorPosition: Int): Boolean {
            val payload = text ?: ""
            runOnMain {
                val ed = ensureSelectionValid() ?: return@runOnMain
                val s = minOf(start, end).coerceIn(0, ed.length)
                val e = maxOf(start, end).coerceIn(s, ed.length)
                ed.replace(s, e, payload)
                val cursor = if (newCursorPosition > 0) {
                    (s + payload.length + newCursorPosition - 1).coerceIn(0, ed.length)
                } else {
                    (s + newCursorPosition).coerceIn(0, ed.length)
                }
                Selection.setSelection(ed, cursor, cursor)
                syncSavedExtra()
            }
            return true
        }

        override fun setSelection(start: Int, end: Int): Boolean {
            runOnMain {
                val ed = ensureSelectionValid() ?: return@runOnMain
                val len = ed.length
                val s = start.coerceIn(0, len)
                val e = end.coerceIn(0, len)
                Selection.setSelection(ed, s, e)
            }
            return true
        }

        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText {
            val ed = ensureSelectionValid()
            val len = ed?.length ?: 0
            val start = if (ed != null) Selection.getSelectionStart(ed).coerceIn(0, len) else 0
            val end = if (ed != null) Selection.getSelectionEnd(ed).coerceIn(0, len) else 0
            return ExtractedText().apply {
                text = ed?.toString().orEmpty()
                startOffset = 0
                partialStartOffset = -1
                partialEndOffset = -1
                selectionStart = start
                selectionEnd = end
            }
        }

        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
            ensureSelectionValid()
            return super.getSurroundingText(beforeLength.coerceAtLeast(0), afterLength.coerceAtLeast(0), flags)
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
            val ed = ensureSelectionValid() ?: return ""
            val end = minOf(Selection.getSelectionStart(ed), Selection.getSelectionEnd(ed)).coerceIn(0, ed.length)
            return ed.subSequence((end - n.coerceAtLeast(0)).coerceAtLeast(0), end)
        }

        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence {
            val ed = ensureSelectionValid() ?: return ""
            val start = maxOf(Selection.getSelectionStart(ed), Selection.getSelectionEnd(ed)).coerceIn(0, ed.length)
            return ed.subSequence(start, (start + n.coerceAtLeast(0)).coerceAtMost(ed.length))
        }

        override fun getSelectedText(flags: Int): CharSequence? {
            val ed = ensureSelectionValid() ?: return null
            val s = Selection.getSelectionStart(ed).coerceIn(0, ed.length)
            val e = Selection.getSelectionEnd(ed).coerceIn(0, ed.length)
            val min = minOf(s, e)
            val max = maxOf(s, e)
            return if (max > min) ed.subSequence(min, max) else null
        }

        override fun sendKeyEvent(event: KeyEvent?): Boolean {
            if (event?.action == KeyEvent.ACTION_DOWN) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> {
                        runOnMain {
                            val ed = ensureSelectionValid() ?: return@runOnMain
                            val s = Selection.getSelectionStart(ed).coerceIn(0, ed.length)
                            val e = Selection.getSelectionEnd(ed).coerceIn(0, ed.length)
                            if (s != e) {
                                ed.delete(minOf(s, e), maxOf(s, e))
                                syncSavedExtra()
                            } else {
                                deleteSurroundingText(1, 0)
                            }
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_ENTER -> {
                        mainHandler.post(onEnter)
                        return true
                    }
                }
            }
            return true
        }

        override fun performEditorAction(editorAction: Int): Boolean {
            mainHandler.post(onEnter)
            return true
        }
    }

    fun prepareForHotReload() {
        closeAll()
        panels.clear()
        activePromptStateRef = null
        activePromptServiceRef = null
    }
}
