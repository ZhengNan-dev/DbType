package com.zhengnan.dbtype.hook

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.SystemClock
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookBefore
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** 纯 Kotlin 合成低延迟 WAV 按键音效与 SoundPool 替换引擎。 */
internal object DbSoundHooks {
    private const val KEYBOARD_VIEW_CLASS = "com.bytedance.android.input.keyboard.KeyboardView"
    private const val SAMPLE_RATE = 44100

    private var soundPool: SoundPool? = null
    private val loadedIds = HashMap<String, Int>()
    private var loadedCustomSignature: String = ""
    @Volatile private var lastPlayedAtMs: Long = 0L

    fun hook(context: Context) {
        ensureSoundPool(context.applicationContext ?: context)
        hookAudioManager(context.applicationContext ?: context)
        hookKeyboardTouchSound(context.applicationContext ?: context)
        Log.i("Success: Hook Doubao custom key sound engine")
    }

    private fun hookAudioManager(appContext: Context) {
        runCatching {
            AudioManager::class.java.getMethod("playSoundEffect", Int::class.javaPrimitiveType).hookBefore { param ->
                val profiles = DbTypeSettings.readProfilesXposed()
                if (!profiles.featureCustomSound) return@hookBefore
                val fx = param[0] as? Int ?: return@hookBefore
                if (isKeyClickEffect(fx)) {
                    playIfAllowed(appContext, profiles, isFunc = fx != AudioManager.FX_KEY_CLICK)
                    param.result = null
                }
            }
            AudioManager::class.java.getMethod(
                "playSoundEffect",
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType
            ).hookBefore { param ->
                val profiles = DbTypeSettings.readProfilesXposed()
                if (!profiles.featureCustomSound) return@hookBefore
                val fx = param[0] as? Int ?: return@hookBefore
                if (isKeyClickEffect(fx)) {
                    playIfAllowed(appContext, profiles, isFunc = fx != AudioManager.FX_KEY_CLICK)
                    param.result = null
                }
            }
        }
    }

    private fun hookKeyboardTouchSound(appContext: Context) {
        runCatching {
            val clazz = loadClassOrNull(KEYBOARD_VIEW_CLASS) ?: return
            clazz.getDeclaredMethod("onTouchEvent", MotionEvent::class.java).hookBefore { param ->
                val event = param[0] as? MotionEvent ?: return@hookBefore
                if (event.actionMasked != MotionEvent.ACTION_DOWN) return@hookBefore
                val profiles = DbTypeSettings.readProfilesXposed()
                if (!profiles.featureCustomSound) return@hookBefore
                val view = param.thisObject as? View
                val isFunc = view != null && view.width > 0 && view.height > 0 &&
                    (event.y >= view.height * 0.72f || event.x <= view.width * 0.16f || event.x >= view.width * 0.84f)
                playIfAllowed(appContext, profiles, isFunc = isFunc)
            }
        }
    }

    private fun isKeyClickEffect(fx: Int): Boolean =
        fx == AudioManager.FX_KEY_CLICK ||
            fx == AudioManager.FX_KEYPRESS_STANDARD ||
            fx == AudioManager.FX_KEYPRESS_SPACEBAR ||
            fx == AudioManager.FX_KEYPRESS_DELETE ||
            fx == AudioManager.FX_KEYPRESS_RETURN

    fun previewSound(context: Context, profiles: DbTypeSettings.Profiles) {
        val ctx = context.applicationContext ?: context
        ensureSoundPool(ctx)
        playPresetSound(ctx, profiles, isFunc = false, bypassThrottle = true)
    }

    private fun playIfAllowed(context: Context, profiles: DbTypeSettings.Profiles, isFunc: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (now - lastPlayedAtMs < 24L) return
        lastPlayedAtMs = now
        playPresetSound(context, profiles, isFunc, bypassThrottle = false)
    }

    @Synchronized
    private fun ensureSoundPool(context: Context): SoundPool {
        soundPool?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sp = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(attrs)
            .build()
        soundPool = sp
        listOf("clicky", "linear", "droplet", "typewriter").forEach { preset ->
            val file = File(context.cacheDir, "dbtype_snd_$preset.wav")
            if (!file.exists() || file.length() < 64) {
                runCatching { file.writeBytes(synthesizePresetWav(preset)) }
            }
            if (file.exists()) {
                val id = runCatching { sp.load(file.absolutePath, 1) }.getOrDefault(0)
                if (id > 0) loadedIds[preset] = id
            }
        }
        return sp
    }

    private fun playPresetSound(
        context: Context,
        profiles: DbTypeSettings.Profiles,
        isFunc: Boolean,
        bypassThrottle: Boolean
    ) {
        val sp = ensureSoundPool(context)
        val vol = (profiles.soundVolume / 100f).coerceIn(0f, 1f)
        if (vol <= 0.005f) return

        val key = if (profiles.soundPreset == "custom" && profiles.soundCustomBase64.isNotBlank()) {
            ensureCustomSoundLoaded(context, sp, profiles.soundCustomBase64)
        } else {
            profiles.soundPreset
        }
        val soundId = loadedIds[key] ?: loadedIds["clicky"] ?: return
        val baseRate = if (isFunc) 0.90f else 1.0f
        val jitter = if (bypassThrottle) 0f else (Random.nextFloat() - 0.5f) * 0.05f
        val rate = (baseRate + jitter).coerceIn(0.6f, 1.4f)
        sp.play(soundId, vol, vol, 1, 0, rate)
    }

    @Synchronized
    private fun ensureCustomSoundLoaded(context: Context, sp: SoundPool, b64: String): String {
        val sig = b64.hashCode().toString()
        if (sig == loadedCustomSignature && loadedIds.containsKey("custom")) return "custom"
        val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return "clicky"
        val file = File(context.cacheDir, "dbtype_snd_custom.bin")
        runCatching { file.writeBytes(bytes) }.onFailure { return "clicky" }
        loadedIds["custom"]?.let { oldId -> runCatching { sp.unload(oldId) } }
        val newId = runCatching { sp.load(file.absolutePath, 1) }.getOrDefault(0)
        return if (newId > 0) {
            loadedCustomSignature = sig
            loadedIds["custom"] = newId
            "custom"
        } else "clicky"
    }

    fun prepareForHotReload() {
        runCatching { soundPool?.release() }
        soundPool = null
        loadedIds.clear()
        loadedCustomSignature = ""
    }

    /** 合成标准 44.1kHz 16-bit 单声道 PCM WAV 字节数组（用于清脆按键音与单测验证）。 */
    fun synthesizePresetWav(preset: String): ByteArray {
        val durationMs = when (preset) {
            "droplet" -> 24
            "typewriter" -> 22
            "linear" -> 18
            else -> 15
        }
        val numSamples = SAMPLE_RATE * durationMs / 1000
        val pcm = ByteArray(numSamples * 2)
        val rng = Random(preset.hashCode())

        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * when (preset) {
                "linear" -> 210.0
                "droplet" -> 160.0
                else -> 260.0
            })
            val sampleVal = when (preset) {
                "linear" -> {
                    // 红轴低沉触底闷声
                    val body = sin(2.0 * PI * 320.0 * t) * 0.75 + sin(2.0 * PI * 680.0 * t) * 0.35
                    val click = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 900.0) * 0.25
                    (body + click) * env
                }
                "droplet" -> {
                    // 柔和上扬水滴气泡音
                    val freq = 680.0 + (t / (durationMs / 1000.0)) * 900.0
                    sin(2.0 * PI * freq * t) * env * 0.85
                }
                "typewriter" -> {
                    // 机械打字机清脆打击+轻弹簧回响
                    val snap = sin(2.0 * PI * 1950.0 * t) * exp(-t * 600.0) * 0.65
                    val thud = sin(2.0 * PI * 540.0 * t) * env * 0.55
                    val noise = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 700.0) * 0.35
                    snap + thud + noise
                }
                else -> {
                    // clicky 青轴：干脆双频咔哒脉冲
                    val hi = sin(2.0 * PI * 2700.0 * t) * exp(-t * 500.0) * 0.7
                    val mid = sin(2.0 * PI * 1150.0 * t) * env * 0.45
                    val transient = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 1100.0) * 0.35
                    hi + mid + transient
                }
            }
            val s = (sampleVal * 26000.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }

        val dataSize = pcm.size
        val byteRate = SAMPLE_RATE * 2
        val header = ByteArrayOutputStream(44 + dataSize)
        fun writeAscii(str: String) = header.write(str.toByteArray(Charsets.US_ASCII))
        fun writeIntLE(v: Int) {
            header.write(v and 0xFF)
            header.write((v ushr 8) and 0xFF)
            header.write((v ushr 16) and 0xFF)
            header.write((v ushr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            header.write(v and 0xFF)
            header.write((v ushr 8) and 0xFF)
        }
        writeAscii("RIFF")
        writeIntLE(36 + dataSize)
        writeAscii("WAVE")
        writeAscii("fmt ")
        writeIntLE(16)
        writeShortLE(1) // PCM
        writeShortLE(1) // Mono
        writeIntLE(SAMPLE_RATE)
        writeIntLE(byteRate)
        writeShortLE(2) // Block align
        writeShortLE(16) // Bits per sample
        writeAscii("data")
        writeIntLE(dataSize)
        header.write(pcm)
        return header.toByteArray()
    }
}
