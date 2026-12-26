package com.zhengnan.dbtype.hook

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.loadClassOrNull

/**
 * 德语变音字母极速输入（方式 A：上滑直出 + 长按变音气泡）。
 * 映射：A→ä/Ä、O→ö/Ö、U→ü/Ü、S→ß/ẞ、E→€，自动跟随 Shift 状态。
 */
internal object DbGermanUmlaut {
    private const val DOUBAO_KEYBOARD_JNI = "com.bytedance.android.doubaoime.KeyboardJni"

    private val SUPPORTED_KEYS = setOf("A", "O", "U", "S", "E")

    private var activePopup: PopupWindow? = null
    private var activeOptions: List<String> = emptyList()
    private var activeOptionViews: List<TextView> = emptyList()
    private var activeIndex: Int = 0
    private var anchorX: Float = 0f

    fun isSupportedKey(keyId: String?): Boolean = keyId != null && keyId in SUPPORTED_KEYS

    /** 纯函数：根据 keyId 和大小写状态返回主德语变音字符。 */
    fun resolveChar(keyId: String, uppercase: Boolean): String? = when (keyId) {
        "A" -> if (uppercase) "Ä" else "ä"
        "O" -> if (uppercase) "Ö" else "ö"
        "U" -> if (uppercase) "Ü" else "ü"
        "S" -> "ß"
        "E" -> "€"
        else -> null
    }

    /** 返回长按气泡中展示的候选字符列表（首项自动跟随当前 Shift 状态）。 */
    fun resolveBubbleOptions(keyId: String, uppercase: Boolean): List<String> = when (keyId) {
        "A" -> if (uppercase) listOf("Ä", "ä") else listOf("ä", "Ä")
        "O" -> if (uppercase) listOf("Ö", "ö") else listOf("ö", "Ö")
        "U" -> if (uppercase) listOf("Ü", "ü") else listOf("ü", "Ü")
        "S" -> listOf("ß", "ẞ")
        "E" -> listOf("€")
        else -> emptyList()
    }

    fun isEnabledForCurrentKeyboard(profiles: DbTypeSettings.Profiles): Boolean {
        if (!profiles.featureGermanUmlaut) return false
        if (!profiles.germanUmlautEnglishOnly) return true
        return isEnglishKeyboard()
    }

    /** 调用豆包实测签名 KeyboardJni.IsEnglishKeyboard()（注意首字母大写 I）。 */
    fun isEnglishKeyboard(): Boolean = runCatching {
        val jniClass = loadClassOrNull(DOUBAO_KEYBOARD_JNI) ?: return false
        val jni = jniClass.getMethod("getKeyboardJni").invoke(null) ?: return false
        val method = jniClass.getMethod("IsEnglishKeyboard")
        method.invoke(jni) as? Boolean ?: false
    }.getOrDefault(false)

    fun isBubbleShowing(): Boolean = activePopup?.isShowing == true

    fun showBubble(anchorView: View, keyId: String, touchX: Float, touchY: Float, uppercase: Boolean) {
        dismissBubble()
        val options = resolveBubbleOptions(keyId, uppercase)
        if (options.isEmpty()) return

        val ctx = anchorView.context
        val isDark = DbTypeSettings.isHostDarkMode(ctx.resources)
        val snap = DbTypeSettings.readProfilesXposed().profile(isDark)
        val brand = snap.appearanceColors.getValue(BRAND_COLOR_ID)
        val dm = ctx.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5f), dp(5f), dp(5f), dp(5f))
            background = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                setColor(if (isDark) 0xF02A2D34.toInt() else 0xF8FFFFFF.toInt())
                setStroke(dp(1f), if (isDark) 0x33FFFFFF else 0x22000000)
            }
            elevation = dp(10f).toFloat()
        }

        val views = options.map { ch ->
            TextView(ctx).apply {
                text = ch
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minWidth = dp(40f)
                height = dp(42f)
                setPadding(dp(10f), 0, dp(10f), 0)
            }
        }
        views.forEach { v ->
            container.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42f)).apply {
                marginStart = dp(2f)
                marginEnd = dp(2f)
            })
        }

        container.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val popupW = container.measuredWidth
        val popupH = container.measuredHeight

        val loc = IntArray(2)
        anchorView.getLocationInWindow(loc)
        val center = DbKeyboardDrawHooks.getKeyCenter(anchorView, keyId)
        val keyCenterX = center?.first ?: touchX
        val keyCenterY = center?.second ?: touchY
        val screenW = dm.widthPixels
        val popupX = (loc[0] + keyCenterX - popupW / 2f).toInt().coerceIn(dp(6f), (screenW - popupW - dp(6f)).coerceAtLeast(dp(6f)))
        val popupY = (loc[1] + keyCenterY - popupH - dp(44f)).toInt().coerceAtLeast(dp(12f))

        val popup = PopupWindow(container, popupW, popupH, false).apply {
            isOutsideTouchable = false
            isTouchable = false
            setBackgroundDrawable(null)
            elevation = dp(10f).toFloat()
        }
        activePopup = popup
        activeOptions = options
        activeOptionViews = views
        activeIndex = 0
        anchorX = keyCenterX
        applyHighlight(isDark, brand)
        runCatching { popup.showAtLocation(anchorView, Gravity.TOP or Gravity.START, popupX, popupY) }
        DbHapticHooks.triggerForKey(ctx, isFuncKey = true)
    }

    fun updateBubbleSelection(anchorView: View, currentX: Float) {
        if (activeOptions.size <= 1) return
        val stepPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 32f, anchorView.resources.displayMetrics)
        val dx = currentX - anchorX
        val nextIdx = if (dx > stepPx * 0.55f) 1 else if (dx < -stepPx * 0.55f) 0 else activeIndex
        if (nextIdx != activeIndex && nextIdx in activeOptions.indices) {
            activeIndex = nextIdx
            val isDark = DbTypeSettings.isHostDarkMode(anchorView.resources)
            val brand = DbTypeSettings.readProfilesXposed().profile(isDark).appearanceColors.getValue(BRAND_COLOR_ID)
            applyHighlight(isDark, brand)
            DbHapticHooks.triggerForKey(anchorView.context, isFuncKey = false)
        }
    }

    fun commitBubbleSelection(service: InputMethodService?): String? {
        val selected = activeOptions.getOrNull(activeIndex)
        dismissBubble()
        if (selected != null && service != null) {
            DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                ic.commitText(selected, 1)
            }
        }
        return selected
    }

    fun dismissBubble() {
        runCatching { activePopup?.dismiss() }
        activePopup = null
        activeOptions = emptyList()
        activeOptionViews = emptyList()
        activeIndex = 0
    }

    private fun applyHighlight(isDark: Boolean, brandColor: Int) {
        val normalFg = if (isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()
        val selectedFg = DbKeyboardDrawClassifier.contrastingActionForeground(brandColor, 255)
        activeOptionViews.forEachIndexed { idx, tv ->
            val selected = idx == activeIndex
            tv.setTextColor(if (selected) selectedFg else normalFg)
            tv.background = if (selected) {
                GradientDrawable().apply {
                    cornerRadius = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10f, tv.resources.displayMetrics)
                    setColor(brandColor)
                }
            } else {
                null
            }
        }
    }

    fun cancelHostLongPress(keyboardView: View) {
        runCatching {
            keyboardView.javaClass.getMethod("removeLongPressMessage").invoke(keyboardView)
        }
    }

    fun prepareForHotReload() {
        dismissBubble()
    }
}
