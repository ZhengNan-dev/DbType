package com.zhengnan.dbtype.hook

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.ExtractedTextRequest
import android.widget.Toast
import com.zhengnan.dbtype.ai.DbAiClient
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.hookBefore
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.lang.reflect.Method
import java.util.ArrayDeque
import java.util.concurrent.Executors

/**
 * 语音识别自动 AI 润色 Hook（兼容豆包输入法 1.5.10 / 1.5.11）。
 * 使用线程局部调用栈严格隔离语音整理路径，仅在语音自动整理时接管并抑制原生整理。
 */
internal object DbAiVoicePolishHooks {
    private val SPEECH_ENTRY_CANDIDATES = listOf(
        "com.bytedance.android.input.speech.y1\$a",
        "com.bytedance.android.input.speech.w1\$a"
    )
    private val ORGANIZE_SWITCH_CANDIDATES = listOf(
        "com.bytedance.android.input.smart_organize.n1",
        "com.bytedance.android.input.smart_organize.o1"
    )
    private const val ORGANIZE_WORKER_CLASS = "com.bytedance.android.input.smart_organize.y3"
    private const val ORGANIZE_RESULT_CLASS = "com.bytedance.android.input.smart_organize.z3\$a"
    private const val FALLBACK_REASON_ENUM = "com.bytedance.android.input.smart_organize.SmartOrganizeFallbackReason"

    private val inVoiceOrganizeStack = ThreadLocal.withInitial { ArrayDeque<Boolean>() }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile private var appContext: Context? = null
    @Volatile private var disabledFallbackInstance: Any? = null

    fun hook(context: Context) {
        appContext = context.applicationContext ?: context
        disabledFallbackInstance = buildDisabledFallback()

        var hookedCount = 0
        val workerClass = loadClassOrNull(ORGANIZE_WORKER_CLASS)
        val workerMethod = workerClass?.declaredMethods?.firstOrNull {
            it.name == "g" && it.parameterCount == 7
        }

        runCatching {
            val entryClass = resolveSpeechEntryClass(workerMethod) ?: error("speech entry not found")
            val invokeMethod = entryClass.getDeclaredMethod("invokeSuspend", Any::class.java)
            invokeMethod.hookBefore {
                inVoiceOrganizeStack.get()?.addLast(true)
            }
            invokeMethod.hookAfter {
                val stack = inVoiceOrganizeStack.get()
                if (stack != null && stack.isNotEmpty()) stack.removeLast()
            }
            Log.i("Success: Resolved voice polish entry (${entryClass.name}.invokeSuspend)")
            hookedCount++
        }.onFailure {
            Log.i("Skip: Doubao voice polish entry hook mismatch (${it.message})")
        }

        runCatching {
            val method = resolveOrganizeSwitchMethod() ?: error("organize switch b()Z not found")
            method.hookBefore { param ->
                if (isInVoiceOrganizeStack() && isVoicePolishActive()) {
                    param.result = true
                }
            }
            Log.i("Success: Resolved voice polish switch (${method.declaringClass.name}.${method.name})")
            hookedCount++
        }.onFailure {
            Log.i("Skip: Doubao voice polish switch hook mismatch (${it.message})")
        }

        runCatching {
            val wm = workerMethod ?: error("y3.g(7 params) not found")
            wm.hookBefore { param ->
                if (!isInVoiceOrganizeStack() || !isVoicePolishActive()) return@hookBefore
                val voiceText = extractVoiceText(param.args)
                if (voiceText.isNullOrBlank()) return@hookBefore
                if (launchVoicePolish(voiceText)) {
                    disabledFallbackInstance?.let { fallback ->
                        param.result = fallback
                        Log.i("Voice polish intercepted native smart organize (${voiceText.length} chars)")
                    }
                }
            }
            hookedCount++
        }.onFailure {
            Log.i("Skip: Doubao voice polish worker hook mismatch (${it.message})")
        }

        Log.i("Success: Installed $hookedCount/3 Doubao voice auto-polish hooks")
    }

    private fun resolveSpeechEntryClass(workerMethod: Method?): Class<*>? {
        val paramClass = workerMethod?.parameterTypes?.getOrNull(6)
        if (paramClass != null) {
            val derived = runCatching { paramClass.enclosingClass }.getOrNull()
                ?: paramClass.name.takeIf { it.endsWith("\$a") }
                    ?.removeSuffix("\$a")
                    ?.let { loadClassOrNull(it) }
            if (derived != null && hasInvokeSuspend(derived)) {
                return derived
            }
        }
        return SPEECH_ENTRY_CANDIDATES.firstNotNullOfOrNull { name ->
            loadClassOrNull(name)?.takeIf(::hasInvokeSuspend)
        }
    }

    private fun hasInvokeSuspend(cls: Class<*>): Boolean =
        runCatching { cls.getDeclaredMethod("invokeSuspend", Any::class.java) }.isSuccess

    private fun resolveOrganizeSwitchMethod(): Method? {
        for (name in ORGANIZE_SWITCH_CANDIDATES) {
            val cls = loadClassOrNull(name) ?: continue
            // 严格校验结构指纹（0 字段 + a(String, List)Z + b()Z），防止误命中 1.5.11 的新版 o1
            if (cls.declaredFields.isNotEmpty()) continue
            val hasA = cls.declaredMethods.any { m ->
                m.name == "a" &&
                    m.parameterCount == 2 &&
                    m.parameterTypes[0] == String::class.java &&
                    List::class.java.isAssignableFrom(m.parameterTypes[1]) &&
                    m.returnType == Boolean::class.javaPrimitiveType
            }
            val methodB = cls.declaredMethods.firstOrNull { m ->
                m.name == "b" &&
                    m.parameterCount == 0 &&
                    m.returnType == Boolean::class.javaPrimitiveType
            }
            if (hasA && methodB != null) return methodB
        }
        return null
    }

    private fun isInVoiceOrganizeStack(): Boolean {
        val stack = inVoiceOrganizeStack.get()
        return stack != null && stack.isNotEmpty() && stack.peekLast() == true
    }

    private fun isVoicePolishActive(): Boolean {
        val profiles = DbTypeSettings.readProfilesXposed()
        return profiles.aiVoicePolishEnabled &&
            profiles.aiVoicePrompt.isNotBlank() &&
            profiles.aiApiUrl.isNotBlank() &&
            profiles.aiModel.isNotBlank()
    }

    private fun extractVoiceText(args: Array<Any?>): String? {
        for (arg in args) {
            if (arg is String && arg.isNotBlank()) return arg
        }
        return null
    }

    private fun buildDisabledFallback(): Any? = runCatching {
        val enumClass = loadClassOrNull(FALLBACK_REASON_ENUM) ?: return null
        val disabledConst = enumClass.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == "DISABLED" }
            ?: return null
        val resultClass = loadClassOrNull(ORGANIZE_RESULT_CLASS) ?: return null
        val ctor = resultClass.declaredConstructors.firstOrNull { c ->
            c.parameterCount == 5 && c.parameterTypes[0].isAssignableFrom(enumClass)
        } ?: resultClass.declaredConstructors.firstOrNull { c ->
            c.parameterCount >= 1 && c.parameterTypes[0].isAssignableFrom(enumClass)
        } ?: return null
        ctor.isAccessible = true
        val args = arrayOfNulls<Any?>(ctor.parameterCount)
        args[0] = disabledConst
        ctor.newInstance(*args)
    }.onFailure {
        Log.i("Skip: Unable to construct SmartOrganizeFallbackReason.DISABLED (${it.message})")
    }.getOrNull()

    private fun launchVoicePolish(voiceText: String): Boolean {
        val service: InputMethodService = DbEditPanelHooks.getActiveService() ?: return false
        val profiles = DbTypeSettings.readProfilesXposed()
        val ctx = appContext ?: service

        // 计算原文在当前输入框里的待替换区间，防止误覆盖已有内容
        var selStart = -1
        var selEnd = -1
        var hadMatch = false
        var origFullLen = 0
        DbAiInspirationPanel.withRealInputConnection(service) { ic ->
            val full = ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString()
            if (full != null) {
                origFullLen = full.length
                if (full == voiceText) {
                    selStart = 0
                    selEnd = full.length
                    hadMatch = true
                } else {
                    val idx = full.lastIndexOf(voiceText)
                    if (idx >= 0) {
                        selStart = idx
                        selEnd = idx + voiceText.length
                        hadMatch = true
                    }
                }
            }
        }

        if (profiles.aiClipBackup) {
            mainHandler.post {
                runCatching {
                    val cm = ctx.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("DbType 语音原文备份", voiceText))
                }
            }
        }

        mainHandler.post {
            Toast.makeText(ctx, "✨ 正在 AI 润色...", Toast.LENGTH_SHORT).show()
        }

        executor.execute {
            val result = DbAiClient.chatCompletion(
                apiUrl = profiles.aiApiUrl,
                apiKey = profiles.aiApiKey,
                model = profiles.aiModel,
                reasoningEffort = profiles.aiReasoningEffort,
                systemPrompt = profiles.aiVoicePrompt,
                userContent = voiceText
            )
            mainHandler.post {
                result.onSuccess { polished ->
                    DbAiInspirationPanel.withRealInputConnection(service) { ic ->
                        ic.beginBatchEdit()
                        try {
                            if (hadMatch && selStart >= 0 && selEnd >= selStart) {
                                ic.setSelection(selStart, selEnd)
                                ic.commitText(polished, 1)
                            } else if (origFullLen > 0) {
                                // 未定位到唯一原文片段时仅全选提示，避免误删用户已有文本
                                ic.setSelection(0, origFullLen)
                                Toast.makeText(ctx, "AI 润色完成（未精准定位原文，已仅复制结果）", Toast.LENGTH_SHORT).show()
                                val cm = ctx.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("DbType 润色结果", polished))
                            }
                        } finally {
                            ic.endBatchEdit()
                        }
                    }
                }.onFailure { err ->
                    Toast.makeText(ctx, "语音润色失败：${err.message?.take(48) ?: "请求异常"}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        return true
    }

    fun prepareForHotReload() {
        inVoiceOrganizeStack.remove()
        disabledFallbackInstance = null
        appContext = null
    }
}
