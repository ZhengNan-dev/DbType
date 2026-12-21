package com.zhengnan.dbtype.hook

import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlinePresentationSpec
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.hookBefore
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Android 11+ 内嵌自动填充（Inline Autofill）：在输入法顶部展示系统密码本与短信验证码填充胶囊。 */
internal object DbInlineAutofillHooks {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val TAG_INLINE_AUTOFILL_BAR = "dbtype_inline_autofill_bar"
    private val containers = WeakHashMap<InputMethodService, WeakReference<HorizontalScrollView>>()

    fun isBarVisible(service: InputMethodService): Boolean =
        containers[service]?.get()?.visibility == View.VISIBLE

    fun hook() {
        runCatching {
            val imsClass = InputMethodService::class.java
            imsClass.getMethod("onCreateInlineSuggestionsRequest", Bundle::class.java).hookAfter { param ->
                if (!DbTypeSettings.readProfilesXposed().featureInlineAutofill) return@hookAfter
                if (param.result != null) return@hookAfter
                val service = param.thisObject as? InputMethodService ?: return@hookAfter
                param.result = buildInlineSuggestionsRequest(service)
            }

            imsClass.getMethod("onInlineSuggestionsResponse", InlineSuggestionsResponse::class.java).hookBefore { param ->
                if (!DbTypeSettings.readProfilesXposed().featureInlineAutofill) return@hookBefore
                val service = param.thisObject as? InputMethodService ?: return@hookBefore
                val response = param[0] as? InlineSuggestionsResponse ?: return@hookBefore
                handleInlineResponse(service, response)
                param.result = true
            }

            imsClass.getMethod("onFinishInputView", Boolean::class.javaPrimitiveType).hookAfter { param ->
                val service = param.thisObject as? InputMethodService ?: return@hookAfter
                containers[service]?.get()?.visibility = View.GONE
                DbEditPanelHooks.refreshTopInset(service)
            }
            Log.i("Success: Hook Doubao Inline Autofill")
        }.onFailure {
            Log.e("Failed: Hook Doubao Inline Autofill")
            Log.e(it)
        }
    }

    private fun buildInlineSuggestionsRequest(service: InputMethodService): InlineSuggestionsRequest {
        val dm = service.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)
        val styles = Bundle().apply {
            // 声明兼容标准 v1 Inline UI 版本以激活密码本与验证码填充服务
            putStringArrayList("androidx.autofill.inline.ui.version:key", arrayListOf("androidx.autofill.inline.ui.version.v1"))
        }
        val spec = InlinePresentationSpec.Builder(Size(dp(48f), dp(30f)), Size(dp(260f), dp(38f)))
            .setStyle(styles)
            .build()
        return InlineSuggestionsRequest.Builder(listOf(spec, spec, spec, spec))
            .setMaxSuggestionCount(4)
            .build()
    }

    private fun handleInlineResponse(service: InputMethodService, response: InlineSuggestionsResponse) {
        val suggestions = response.inlineSuggestions
        val bar = ensureContainer(service) ?: return
        val row = bar.getChildAt(0) as? LinearLayout ?: return
        row.removeAllViews()
        if (suggestions.isEmpty()) {
            bar.visibility = View.GONE
            DbEditPanelHooks.refreshTopInset(service)
            return
        }
        val dm = service.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)
        val size = Size(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f))
        val executor = service.mainExecutor

        bar.visibility = View.VISIBLE
        DbEditPanelHooks.refreshTopInset(service)
        suggestions.take(4).forEach { suggestion ->
            runCatching {
                suggestion.inflate(service, size, executor) { contentView ->
                    if (contentView != null) {
                        contentView.setZOrderedOnTop(true)
                        val lp = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            dp(36f)
                        ).apply {
                            marginEnd = dp(6f)
                        }
                        row.addView(contentView, lp)
                    }
                }
            }
        }
    }

    private fun ensureContainer(service: InputMethodService): HorizontalScrollView? {
        val decor = service.window?.window?.decorView ?: return null
        val wholeId = service.resources.getIdentifier("keyboard_whole", "id", DOUBAO_PACKAGE)
        val keyboardWhole = if (wholeId != 0) decor.findViewById<ViewGroup>(wholeId) else null
        val imeInputViewId = service.resources.getIdentifier("ime_inputview", "id", DOUBAO_PACKAGE)
        val hostParent = if (imeInputViewId != 0) decor.findViewById<ViewGroup>(imeInputViewId) else null
        val targetGroup = (keyboardWhole as? LinearLayout) ?: hostParent ?: return null

        containers[service]?.get()?.takeIf { it.parent === targetGroup }?.let { return it }
        listOfNotNull(keyboardWhole, hostParent).distinct().forEach { group ->
            for (i in group.childCount - 1 downTo 0) {
                if (group.getChildAt(i).tag == TAG_INLINE_AUTOFILL_BAR) {
                    group.removeViewAt(i)
                }
            }
        }

        val dm = service.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val scroll = HorizontalScrollView(service).apply {
            tag = TAG_INLINE_AUTOFILL_BAR
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            setPadding(dp(10f), dp(4f), dp(10f), dp(2f))
        }
        val row = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scroll.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (targetGroup is LinearLayout) {
            targetGroup.addView(scroll, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            targetGroup.addView(scroll, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        containers[service] = WeakReference(scroll)
        return scroll
    }

    fun prepareForHotReload() {
        containers.values.forEach { ref ->
            ref.get()?.let { v -> (v.parent as? ViewGroup)?.removeView(v) }
        }
        containers.clear()
    }
}
