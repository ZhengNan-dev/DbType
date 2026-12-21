package com.zhengnan.dbtype.hook

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookBefore
import kotlin.math.roundToInt

/** 自定义线性马达触感反馈增强：接管豆包按键 Vibrator / HapticFeedback 波形。 */
internal object DbHapticHooks {
    private val inCustomVibrate = ThreadLocal.withInitial { false }

    fun hook(context: Context) {
        hookVibratorMethods()
        hookViewHapticFeedback()
        Log.i("Success: Hook Doubao custom haptic engine")
    }

    private fun hookVibratorMethods() {
        val vibratorClass = Vibrator::class.java
        // Vibrator.vibrate(VibrationEffect)
        runCatching {
            vibratorClass.getMethod("vibrate", VibrationEffect::class.java).hookBefore { param ->
                if (inCustomVibrate.get() == true) return@hookBefore
                val profiles = DbTypeSettings.readProfilesXposed()
                if (!profiles.featureCustomHaptic) return@hookBefore
                param[0] = buildVibrationEffect(profiles, multiplier = 1f)
            }
        }
        // Vibrator.vibrate(VibrationEffect, AudioAttributes)
        runCatching {
            vibratorClass.getMethod("vibrate", VibrationEffect::class.java, android.media.AudioAttributes::class.java)
                .hookBefore { param ->
                    if (inCustomVibrate.get() == true) return@hookBefore
                    val profiles = DbTypeSettings.readProfilesXposed()
                    if (!profiles.featureCustomHaptic) return@hookBefore
                    param[0] = buildVibrationEffect(profiles, multiplier = 1f)
                }
        }
        // Vibrator.vibrate(VibrationEffect, VibrationAttributes) (API 33+)
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching {
                vibratorClass.getMethod("vibrate", VibrationEffect::class.java, VibrationAttributes::class.java)
                    .hookBefore { param ->
                        if (inCustomVibrate.get() == true) return@hookBefore
                        val profiles = DbTypeSettings.readProfilesXposed()
                        if (!profiles.featureCustomHaptic) return@hookBefore
                        param[0] = buildVibrationEffect(profiles, multiplier = 1f)
                    }
            }
        }
        // Legacy Vibrator.vibrate(long)
        @Suppress("DEPRECATION")
        runCatching {
            vibratorClass.getMethod("vibrate", Long::class.javaPrimitiveType).hookBefore { param ->
                if (inCustomVibrate.get() == true) return@hookBefore
                val profiles = DbTypeSettings.readProfilesXposed()
                if (!profiles.featureCustomHaptic) return@hookBefore
                val vibrator = param.thisObject as? Vibrator ?: return@hookBefore
                triggerCustomVibrate(vibrator, profiles, multiplier = 1f)
                param.result = null
            }
        }
    }

    private fun hookViewHapticFeedback() {
        val keyboardFeedbackCodes = setOf(
            HapticFeedbackConstants.KEYBOARD_TAP,
            HapticFeedbackConstants.VIRTUAL_KEY,
            HapticFeedbackConstants.CLOCK_TICK,
            if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.KEYBOARD_PRESS else HapticFeedbackConstants.KEYBOARD_TAP
        )
        runCatching {
            View::class.java.getMethod("performHapticFeedback", Int::class.javaPrimitiveType).hookBefore { param ->
                val profiles = DbTypeSettings.readProfilesXposed()
                if (!profiles.featureCustomHaptic) return@hookBefore
                val code = param[0] as? Int ?: return@hookBefore
                if (code !in keyboardFeedbackCodes) return@hookBefore
                val view = param.thisObject as? View ?: return@hookBefore
                val vibrator = view.context.getSystemService(Vibrator::class.java) ?: return@hookBefore
                triggerCustomVibrate(vibrator, profiles, multiplier = 1f)
                param.result = true
            }
            View::class.java.getMethod("performHapticFeedback", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .hookBefore { param ->
                    val profiles = DbTypeSettings.readProfilesXposed()
                    if (!profiles.featureCustomHaptic) return@hookBefore
                    val code = param[0] as? Int ?: return@hookBefore
                    if (code !in keyboardFeedbackCodes) return@hookBefore
                    val view = param.thisObject as? View ?: return@hookBefore
                    val vibrator = view.context.getSystemService(Vibrator::class.java) ?: return@hookBefore
                    triggerCustomVibrate(vibrator, profiles, multiplier = 1f)
                    param.result = true
                }
        }
    }

    fun triggerForKey(context: Context, isFuncKey: Boolean = false) {
        val profiles = DbTypeSettings.readProfilesXposed()
        if (!profiles.featureCustomHaptic) return
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        val mult = if (isFuncKey) profiles.hapticFuncMultiplier else 1f
        triggerCustomVibrate(vibrator, profiles, mult)
    }

    fun previewHaptic(context: Context, profiles: DbTypeSettings.Profiles) {
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        triggerCustomVibrate(vibrator, profiles, multiplier = 1f)
    }

    private fun triggerCustomVibrate(vibrator: Vibrator, profiles: DbTypeSettings.Profiles, multiplier: Float) {
        if (!vibrator.hasVibrator()) return
        inCustomVibrate.set(true)
        try {
            val effect = buildVibrationEffect(profiles, multiplier, vibrator)
            vibrator.vibrate(effect)
        } catch (t: Throwable) {
            Log.e(t)
        } finally {
            inCustomVibrate.set(false)
        }
    }

    private fun buildVibrationEffect(
        profiles: DbTypeSettings.Profiles,
        multiplier: Float,
        vibrator: Vibrator? = null
    ): VibrationEffect {
        val amp = (profiles.hapticAmplitude * multiplier).roundToInt().coerceIn(1, 255)
        val dur = (profiles.hapticDurationMs * (0.75f + 0.25f * multiplier)).roundToInt().coerceIn(1, 60).toLong()
        if (profiles.hapticUsePrimitives && Build.VERSION.SDK_INT >= 30) {
            val prim = if (multiplier > 1.05f && Build.VERSION.SDK_INT >= 31) {
                VibrationEffect.Composition.PRIMITIVE_THUD
            } else {
                VibrationEffect.Composition.PRIMITIVE_CLICK
            }
            val supported = vibrator == null || runCatching { vibrator.areAllPrimitivesSupported(prim) }.getOrDefault(false)
            if (supported) {
                val scale = (amp / 255f).coerceIn(0.08f, 1.0f)
                return runCatching {
                    VibrationEffect.startComposition().addPrimitive(prim, scale).compose()
                }.getOrElse {
                    VibrationEffect.createOneShot(dur, amp)
                }
            }
        }
        return VibrationEffect.createOneShot(dur, amp)
    }
}
