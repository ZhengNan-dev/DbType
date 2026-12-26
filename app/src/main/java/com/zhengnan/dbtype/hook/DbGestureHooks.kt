package com.zhengnan.dbtype.hook

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import com.zhengnan.dbtype.settings.DbKeySwipeConfig
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookBefore
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * 单键上下滑自定义手势 + 德语变音快速输入引擎 + 拼音条编辑拦截分发器。
 * 命中测试依赖 DbKeyboardDrawHooks 实时采集的键帽矩形，零坐标漂移，兼容 26 键/9 键与悬浮模式。
 */
internal object DbGestureHooks {
    private const val KEYBOARD_VIEW_CLASS = "com.bytedance.android.input.keyboard.KeyboardView"
    private const val GERMAN_LONG_PRESS_MS = 360L

    private class Tracker(
        var downX: Float = 0f,
        var downY: Float = 0f,
        var downTime: Long = 0L,
        var pressedKeyId: String? = null,
        var germanEligibleKey: String? = null,
        var germanLongPressTriggered: Boolean = false,
        var consumedGesture: Boolean = false,
        var longPressRunnable: Runnable? = null
    )

    private val trackers = WeakHashMap<View, Tracker>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var activeServiceRef: WeakReference<InputMethodService>? = null

    fun getActiveService(): InputMethodService? = activeServiceRef?.get()

    fun hook() {
        runCatching {
            InputMethodService::class.java.getMethod("onWindowShown").hookBefore { param ->
                (param.thisObject as? InputMethodService)?.let { activeServiceRef = WeakReference(it) }
            }
            val clazz = loadClassOrNull(KEYBOARD_VIEW_CLASS) ?: return
            clazz.getDeclaredMethod("onTouchEvent", MotionEvent::class.java).hookBefore { param ->
                val view = param.thisObject as? View ?: return@hookBefore
                val event = param[0] as? MotionEvent ?: return@hookBefore

                // 拼音编辑确认后的合成触摸回放必须无条件放行
                if (DbPinyinEditHooks.isReplaying) return@hookBefore

                // 拼音编辑条激活时由 DbPinyinEditHooks 接管字母/退格/回车
                if (DbPinyinEditHooks.isEditing()) {
                    if (DbPinyinEditHooks.handleKeyboardTouch(view, event)) {
                        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                        param[0] = cancel
                    }
                    return@hookBefore
                }

                val profiles = DbTypeSettings.readProfilesXposed()
                if (!profiles.featureKeySwipe && !profiles.featureGermanUmlaut) return@hookBefore
                if (handleTouch(view, event, profiles)) {
                    // 将事件替换为 ACTION_CANCEL 传递给宿主，避免抬手时误输入原按键字符
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    param[0] = cancel
                }
            }
            Log.i("Success: Hook Doubao per-key swipe & German umlaut gestures")
        }.onFailure {
            Log.e(it)
        }
    }

    private fun cancelGermanTimer(tracker: Tracker) {
        tracker.longPressRunnable?.let { mainHandler.removeCallbacks(it) }
        tracker.longPressRunnable = null
    }

    private fun handleTouch(view: View, event: MotionEvent, profiles: DbTypeSettings.Profiles): Boolean {
        val tracker = trackers.getOrPut(view) { Tracker() }
        val minDist = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 28f, view.resources.displayMetrics)
        val moveCancelDist = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, view.resources.displayMetrics)

        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelGermanTimer(tracker)
                tracker.downX = event.x
                tracker.downY = event.y
                tracker.downTime = SystemClock.uptimeMillis()
                tracker.consumedGesture = false
                tracker.germanLongPressTriggered = false
                tracker.germanEligibleKey = null
                tracker.pressedKeyId = null

                val hitKey = DbKeyboardDrawHooks.hitTestKey(view, event.x, event.y) ?: return false
                val binding = if (profiles.featureKeySwipe) {
                    DbKeySwipeConfig.getCachedBindings(profiles.keySwipeBindingsJson)[hitKey]
                } else null
                tracker.pressedKeyId = if (binding != null && binding.hasAnyBinding()) hitKey else null

                if (DbGermanUmlaut.isSupportedKey(hitKey) && DbGermanUmlaut.isEnabledForCurrentKeyboard(profiles)) {
                    tracker.germanEligibleKey = hitKey
                    val runnable = Runnable {
                        if (tracker.germanEligibleKey == hitKey && !tracker.consumedGesture) {
                            tracker.germanLongPressTriggered = true
                            tracker.consumedGesture = true
                            DbGermanUmlaut.cancelHostLongPress(view)
                            val shift = DbKeyboardDrawHooks.isShiftActive(view)
                            DbGermanUmlaut.showBubble(view, hitKey, tracker.downX, tracker.downY, shift)
                            // 向宿主补发 ACTION_CANCEL 防止抬手输入原字母
                            val now = SystemClock.uptimeMillis()
                            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, tracker.downX, tracker.downY, 0)
                            runCatching { view.dispatchTouchEvent(cancel) }
                            cancel.recycle()
                        }
                    }
                    tracker.longPressRunnable = runnable
                    mainHandler.postDelayed(runnable, GERMAN_LONG_PRESS_MS)
                }
                false
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracker.germanLongPressTriggered) {
                    DbGermanUmlaut.updateBubbleSelection(view, event.x)
                    return true
                }
                if (tracker.consumedGesture) return true
                val dx = event.x - tracker.downX
                val dy = event.y - tracker.downY
                if (abs(dx) > moveCancelDist || abs(dy) > moveCancelDist) {
                    cancelGermanTimer(tracker)
                }
                val dt = SystemClock.uptimeMillis() - tracker.downTime
                if (dt > 450L) return false
                if (abs(dy) < minDist || abs(dy) <= abs(dx) * 1.55f) return false

                // 优先处理用户自定义单键上下滑绑定
                val keyId = tracker.pressedKeyId
                if (keyId != null) {
                    val binding = DbKeySwipeConfig.getCachedBindings(profiles.keySwipeBindingsJson)[keyId]
                    val targetAction = if (binding != null) {
                        if (dy > 0f) binding.downAction else binding.upAction
                    } else ""
                    if (targetAction.isNotBlank()) {
                        cancelGermanTimer(tracker)
                        tracker.consumedGesture = true
                        val svc = DbEditPanelHooks.getActiveService()
                        if (svc != null && DbEditPanelHooks.executeInputAction(svc, targetAction)) {
                            DbHapticHooks.triggerForKey(view.context, isFuncKey = true)
                        }
                        return true
                    }
                }

                // 若该键上滑未绑定自定义动作，且开启了德语变音，则上滑直出 ä/ö/ü/ß/€
                val germanKey = tracker.germanEligibleKey
                if (germanKey != null && dy < 0f) {
                    val ch = DbGermanUmlaut.resolveChar(germanKey, DbKeyboardDrawHooks.isShiftActive(view))
                    if (ch != null) {
                        cancelGermanTimer(tracker)
                        tracker.consumedGesture = true
                        val svc = DbEditPanelHooks.getActiveService()
                        if (svc != null) {
                            DbAiInspirationPanel.withRealInputConnection(svc) { ic ->
                                ic.commitText(ch, 1)
                            }
                            DbHapticHooks.triggerForKey(view.context, isFuncKey = true)
                        }
                        return true
                    }
                }
                false
            }
            MotionEvent.ACTION_UP -> {
                cancelGermanTimer(tracker)
                if (tracker.germanLongPressTriggered) {
                    val svc = DbEditPanelHooks.getActiveService()
                    DbGermanUmlaut.commitBubbleSelection(svc)
                    tracker.germanLongPressTriggered = false
                    tracker.germanEligibleKey = null
                    tracker.consumedGesture = false
                    tracker.pressedKeyId = null
                    return true
                }
                val wasConsumed = tracker.consumedGesture
                tracker.consumedGesture = false
                tracker.pressedKeyId = null
                tracker.germanEligibleKey = null
                wasConsumed
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelGermanTimer(tracker)
                if (tracker.germanLongPressTriggered) {
                    DbGermanUmlaut.dismissBubble()
                }
                val wasConsumed = tracker.consumedGesture
                tracker.consumedGesture = false
                tracker.pressedKeyId = null
                tracker.germanEligibleKey = null
                tracker.germanLongPressTriggered = false
                wasConsumed
            }
            else -> false
        }
    }

    fun prepareForHotReload() {
        trackers.values.forEach(::cancelGermanTimer)
        trackers.clear()
        DbGermanUmlaut.prepareForHotReload()
        activeServiceRef = null
    }
}
