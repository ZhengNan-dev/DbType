package com.zhengnan.dbtype.hook

import android.inputmethodservice.InputMethodService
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
 * 单键上下滑自定义手势引擎（替代原容易误触的大区域滑动手势）。
 * 命中测试依赖 DbKeyboardDrawHooks 实时采集的键帽矩形，零坐标漂移，兼容 26 键/9 键与悬浮模式。
 */
internal object DbGestureHooks {
    private const val KEYBOARD_VIEW_CLASS = "com.bytedance.android.input.keyboard.KeyboardView"

    private class Tracker(
        var downX: Float = 0f,
        var downY: Float = 0f,
        var downTime: Long = 0L,
        var pressedKeyId: String? = null,
        var consumedGesture: Boolean = false
    )

    private val trackers = WeakHashMap<View, Tracker>()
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
                val profiles = DbTypeSettings.readProfilesXposed()
                if (!profiles.featureKeySwipe) return@hookBefore
                if (handleTouch(view, event, profiles)) {
                    // 将事件替换为 ACTION_CANCEL 传递给宿主，避免抬手时误输入原按键字符
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    param[0] = cancel
                }
            }
            Log.i("Success: Hook Doubao per-key swipe gestures")
        }.onFailure {
            Log.e(it)
        }
    }

    private fun handleTouch(view: View, event: MotionEvent, profiles: DbTypeSettings.Profiles): Boolean {
        val tracker = trackers.getOrPut(view) { Tracker() }
        val minDist = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 28f, view.resources.displayMetrics)

        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracker.downX = event.x
                tracker.downY = event.y
                tracker.downTime = SystemClock.uptimeMillis()
                tracker.consumedGesture = false
                val hitKey = DbKeyboardDrawHooks.hitTestKey(view, event.x, event.y)
                val binding = if (hitKey != null) {
                    DbKeySwipeConfig.getCachedBindings(profiles.keySwipeBindingsJson)[hitKey]
                } else null
                // 无绑定的键位直接放弃追踪，保证零误触
                tracker.pressedKeyId = if (binding != null && binding.hasAnyBinding()) hitKey else null
                false
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracker.consumedGesture) return true
                val keyId = tracker.pressedKeyId ?: return false
                val dt = SystemClock.uptimeMillis() - tracker.downTime
                if (dt > 450L) return false
                val dx = event.x - tracker.downX
                val dy = event.y - tracker.downY
                if (abs(dy) < minDist || abs(dy) <= abs(dx) * 1.55f) return false

                val binding = DbKeySwipeConfig.getCachedBindings(profiles.keySwipeBindingsJson)[keyId]
                    ?: return false
                val targetAction = if (dy > 0f) binding.downAction else binding.upAction
                if (targetAction.isBlank()) return false

                tracker.consumedGesture = true
                val svc = DbEditPanelHooks.getActiveService()
                if (svc != null && DbEditPanelHooks.executeInputAction(svc, targetAction)) {
                    DbHapticHooks.triggerForKey(view.context, isFuncKey = true)
                }
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasConsumed = tracker.consumedGesture
                tracker.consumedGesture = false
                tracker.pressedKeyId = null
                wasConsumed
            }
            else -> false
        }
    }

    fun prepareForHotReload() {
        trackers.clear()
        activeServiceRef = null
    }
}
