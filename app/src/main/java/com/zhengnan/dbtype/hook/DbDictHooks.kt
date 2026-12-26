package com.zhengnan.dbtype.hook

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.zhengnan.dbtype.dict.DbDictBridge
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 豆包输入法原生用户词库与常用语写入桥接：
 * 通过 RemotePreferences 接收模块发来的导入/同步/清理指令，调用 KeyboardJni 写入并落盘。
 */
internal object DbDictHooks {
    private const val KEYBOARD_JNI_CLASS = "com.bytedance.android.doubaoime.KeyboardJni"
    private const val NONCE_FILE_NAME = "dbtype_dict_last_nonce.txt"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    @Volatile
    private var remotePrefsGroupProvider: ((String) -> SharedPreferences?)? = null

    @Volatile
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    @Volatile
    private var executor: ExecutorService? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    fun hook(context: Context, prefsGroupProvider: (String) -> SharedPreferences?) {
        appContext = context.applicationContext ?: context
        remotePrefsGroupProvider = prefsGroupProvider
        if (executor == null || executor?.isShutdown == true) {
            executor = Executors.newSingleThreadExecutor()
        }
        val prefs = runCatching { prefsGroupProvider(DbDictBridge.PREF_GROUP) }.getOrNull()
        if (prefs == null) {
            // 单包集成模式下无 RemotePreferences，仍保留 executor 供同进程直调 API 使用
            Log.i("Init: DbDictHooks direct-only mode (no RemotePreferences)")
            return
        }
        attachPrefsListener(prefs)
        mainHandler.postDelayed({ processPendingIfAny() }, 2500L)
        Log.i("Success: Hook Doubao dict bridge (sharded)")
    }

    private fun ensureDirectContext(context: Context): Context {
        val ctx = appContext ?: (context.applicationContext ?: context).also { appContext = it }
        if (executor == null || executor?.isShutdown == true) {
            executor = Executors.newSingleThreadExecutor()
        }
        return ctx
    }

    /** 同进程直调：导入词条到豆包原生用户词库（单包集成版专用）。 */
    fun importWordsDirect(context: Context, words: List<String>) {
        val ctx = ensureDirectContext(context)
        val clean = words.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) {
            showToast(ctx, "请先导入或添加词条")
            return
        }
        executor?.execute {
            runCatching {
                val jniClass = loadClassOrNull(KEYBOARD_JNI_CLASS) ?: error("KeyboardJni not found")
                val jni = jniClass.getMethod("getKeyboardJni").invoke(null) ?: error("KeyboardJni instance null")
                val insertMethod = jniClass.getMethod("insertUsrClause", String::class.java)
                var imported = 0
                clean.forEach { w ->
                    insertMethod.invoke(jni, w)
                    imported++
                }
                saveUserDict(jniClass, jni)
                Log.i("DictBridge(direct): imported $imported words")
                showToast(ctx, "DbType：已写入豆包原生词库 $imported 条")
            }.onFailure {
                Log.e(it)
                showToast(ctx, "DbType 词库写入失败，请先唤醒一次输入法键盘后再试")
            }
        }
    }

    /** 同进程直调：同步自定义常用语到豆包原生常用语（单包集成版专用）。 */
    fun syncPhrasesDirect(context: Context, rawPhrases: String) {
        val ctx = ensureDirectContext(context)
        val lines = rawPhrases.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) {
            showToast(ctx, "上方自定义常用语为空")
            return
        }
        executor?.execute {
            runCatching {
                val jniClass = loadClassOrNull(KEYBOARD_JNI_CLASS) ?: error("KeyboardJni not found")
                val jni = jniClass.getMethod("getKeyboardJni").invoke(null) ?: error("KeyboardJni instance null")
                val insertPhraseMethod = jniClass.getMethod("insertCommonPhrase", String::class.java, String::class.java)
                var count = 0
                lines.forEach { line ->
                    val (code, text) = when {
                        '\t' in line -> line.substringBefore('\t').trim() to line.substringAfter('\t').trim()
                        '=' in line -> line.substringBefore('=').trim() to line.substringAfter('=').trim()
                        else -> "" to line
                    }
                    if (text.isNotEmpty()) {
                        insertPhraseMethod.invoke(jni, code, text)
                        count++
                    }
                }
                runCatching { jniClass.getMethod("saveCommonPhraseToDict").invoke(jni) }
                Log.i("DictBridge(direct): synced $count phrases")
                showToast(ctx, "DbType：已同步 $count 条常用语到豆包")
            }.onFailure {
                Log.e(it)
                showToast(ctx, "DbType 常用语同步失败，请先唤醒一次输入法键盘后再试")
            }
        }
    }

    /** 同进程直调：清空豆包原生用户词库（单包集成版专用）。 */
    fun clearUserDictDirect(context: Context) {
        val ctx = ensureDirectContext(context)
        executor?.execute {
            runCatching {
                val jniClass = loadClassOrNull(KEYBOARD_JNI_CLASS) ?: error("KeyboardJni not found")
                val jni = jniClass.getMethod("getKeyboardJni").invoke(null) ?: error("KeyboardJni instance null")
                jniClass.getMethod("ClearUsrDicts").invoke(jni)
                saveUserDict(jniClass, jni)
                Log.i("DictBridge(direct): cleared user dict")
                showToast(ctx, "DbType：已清空豆包用户词库")
            }.onFailure {
                Log.e(it)
                showToast(ctx, "DbType 词库清空失败，请先唤醒一次输入法键盘后再试")
            }
        }
    }

    private fun attachPrefsListener(prefs: SharedPreferences) {
        listener?.let { old -> runCatching { remotePrefs?.unregisterOnSharedPreferenceChangeListener(old) } }
        remotePrefs = prefs
        val nextListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == DbDictBridge.KEY_CMD_NONCE || key == DbDictBridge.KEY_CMD_TYPE) {
                processPendingIfAny()
            }
        }
        listener = nextListener
        runCatching { prefs.registerOnSharedPreferenceChangeListener(nextListener) }
    }

    private fun processPendingIfAny() {
        val prefs = remotePrefs ?: return
        val nonce = runCatching { prefs.getLong(DbDictBridge.KEY_CMD_NONCE, 0L) }.getOrDefault(0L)
        val cmdType = runCatching { prefs.getString(DbDictBridge.KEY_CMD_TYPE, null) }.getOrNull()
        if (nonce <= 0L || cmdType.isNullOrBlank()) return
        val lastNonce = readLastNonce()
        if (nonce <= lastNonce) return

        val exec = executor ?: return
        exec.execute {
            val recheckLast = readLastNonce()
            if (nonce <= recheckLast) return@execute
            val ctx = appContext ?: return@execute
            runCatching {
                val jniClass = loadClassOrNull(KEYBOARD_JNI_CLASS) ?: error("KeyboardJni not found")
                val jni = jniClass.getMethod("getKeyboardJni").invoke(null)
                    ?: error("KeyboardJni instance null")
                when (cmdType) {
                    DbDictBridge.CMD_IMPORT_WORDS -> handleImportWords(ctx, prefs, jniClass, jni)
                    DbDictBridge.CMD_CLEAR_USER_DICT -> handleClearUserDict(ctx, jniClass, jni)
                    DbDictBridge.CMD_SYNC_PHRASES -> handleSyncPhrases(ctx, prefs, jniClass, jni)
                }
                writeLastNonce(nonce)
            }.onFailure {
                Log.e("Failed: DbDictHooks cmd=$cmdType")
                Log.e(it)
                showToast(ctx, "DbType 词库同步失败，请先唤醒一次输入法键盘后再试")
            }
        }
    }

    private fun handleImportWords(
        ctx: Context,
        prefs: SharedPreferences,
        jniClass: Class<*>,
        jni: Any
    ) {
        val insertMethod = jniClass.getMethod("insertUsrClause", String::class.java)
        var imported = 0
        val shardCount = prefs.getInt(DbDictBridge.KEY_SHARD_COUNT, 0)
        if (shardCount > 0) {
            val provider = remotePrefsGroupProvider
            for (i in 0 until shardCount) {
                val shardPrefs = runCatching { provider?.invoke(DbDictBridge.SHARD_PREF_PREFIX + i) }.getOrNull() ?: continue
                val payload = shardPrefs.getString(DbDictBridge.KEY_SHARD_WORDS, "").orEmpty()
                if (payload.isEmpty()) continue
                payload.lineSequence().forEach { line ->
                    val word = line.trim()
                    if (word.isNotEmpty()) {
                        insertMethod.invoke(jni, word)
                        imported++
                    }
                }
            }
        } else {
            val chunkCount = prefs.getInt(DbDictBridge.KEY_CHUNK_COUNT, 0)
            if (chunkCount <= 0) return
            for (i in 0 until chunkCount) {
                val chunk = prefs.getString(DbDictBridge.KEY_CHUNK_PREFIX + i, "").orEmpty()
                if (chunk.isEmpty()) continue
                chunk.lineSequence().forEach { line ->
                    val word = line.trim()
                    if (word.isNotEmpty()) {
                        insertMethod.invoke(jni, word)
                        imported++
                    }
                }
            }
        }
        if (imported <= 0) return
        saveUserDict(jniClass, jni)
        Log.i("DictBridge: imported $imported words into Doubao user dict (shards=$shardCount)")
        showToast(ctx, "DbType：已写入豆包原生词库 $imported 条")
    }

    private fun handleClearUserDict(
        ctx: Context,
        jniClass: Class<*>,
        jni: Any
    ) {
        jniClass.getMethod("ClearUsrDicts").invoke(jni)
        saveUserDict(jniClass, jni)
        Log.i("DictBridge: cleared Doubao user dict")
        showToast(ctx, "DbType：已清空豆包用户词库")
    }

    private fun handleSyncPhrases(
        ctx: Context,
        prefs: SharedPreferences,
        jniClass: Class<*>,
        jni: Any
    ) {
        val payload = prefs.getString(DbDictBridge.KEY_PHRASES_PAYLOAD, "").orEmpty()
        val lines = payload.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return
        val insertPhraseMethod = jniClass.getMethod("insertCommonPhrase", String::class.java, String::class.java)
        var count = 0
        lines.forEach { line ->
            val (code, text) = when {
                '\t' in line -> line.substringBefore('\t').trim() to line.substringAfter('\t').trim()
                '=' in line -> line.substringBefore('=').trim() to line.substringAfter('=').trim()
                else -> "" to line
            }
            if (text.isNotEmpty()) {
                insertPhraseMethod.invoke(jni, code, text)
                count++
            }
        }
        runCatching { jniClass.getMethod("saveCommonPhraseToDict").invoke(jni) }
        Log.i("DictBridge: synced $count phrases into Doubao")
        showToast(ctx, "DbType：已同步 $count 条常用语到豆包")
    }

    private fun saveUserDict(jniClass: Class<*>, jni: Any) {
        runCatching {
            val cbClass = loadClassOrNull("${KEYBOARD_JNI_CLASS}\$DictionaryCallback")
            if (cbClass != null) {
                jniClass.getMethod("saveUsrDicts", Boolean::class.javaPrimitiveType, cbClass)
                    .invoke(jni, true, null)
            }
        }
    }

    private fun readLastNonce(): Long {
        val ctx = appContext ?: return 0L
        return runCatching {
            val file = File(ctx.filesDir, NONCE_FILE_NAME)
            if (!file.exists()) 0L else file.readText().trim().toLongOrNull() ?: 0L
        }.getOrDefault(0L)
    }

    private fun writeLastNonce(nonce: Long) {
        val ctx = appContext ?: return
        runCatching {
            File(ctx.filesDir, NONCE_FILE_NAME).writeText(nonce.toString())
        }
    }

    private fun showToast(ctx: Context, message: String) {
        mainHandler.post {
            runCatching { Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show() }
        }
    }

    fun prepareForHotReload() {
        listener?.let { old -> runCatching { remotePrefs?.unregisterOnSharedPreferenceChangeListener(old) } }
        listener = null
        remotePrefs = null
        remotePrefsGroupProvider = null
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { executor?.shutdownNow() }
        executor = null
        appContext = null
    }
}
