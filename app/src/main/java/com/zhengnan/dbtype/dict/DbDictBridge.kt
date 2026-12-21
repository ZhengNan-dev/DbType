package com.zhengnan.dbtype.dict

import android.content.SharedPreferences

/**
 * 跨进程词库同步指令桥接（模块 UI -> RemotePreferences -> 豆包宿主主进程 DbDictHooks）。
 */
object DbDictBridge {
    const val PREF_GROUP = "dbtype_dict_bridge"
    const val KEY_CMD_NONCE = "cmd_nonce"
    const val KEY_CMD_TYPE = "cmd_type"
    const val KEY_CHUNK_COUNT = "chunk_count"
    const val KEY_CHUNK_PREFIX = "chunk_"
    const val KEY_PHRASES_PAYLOAD = "phrases_payload"

    const val CMD_IMPORT_WORDS = "import_words"
    const val CMD_CLEAR_USER_DICT = "clear_user_dict"
    const val CMD_SYNC_PHRASES = "sync_phrases"

    const val CHUNK_WORD_LIMIT = 4000

    fun sendImportWords(remotePrefs: SharedPreferences?, words: List<String>): Boolean {
        val prefs = remotePrefs ?: return false
        val cleanWords = words.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanWords.isEmpty()) return false
        val chunks = cleanWords.chunked(CHUNK_WORD_LIMIT)
        val nonce = System.currentTimeMillis()
        val editor = prefs.edit().clear()
        editor.putInt(KEY_CHUNK_COUNT, chunks.size)
        chunks.forEachIndexed { idx, list ->
            editor.putString(KEY_CHUNK_PREFIX + idx, list.joinToString("\n"))
        }
        editor.putString(KEY_CMD_TYPE, CMD_IMPORT_WORDS)
        editor.putLong(KEY_CMD_NONCE, nonce)
        return editor.commit()
    }

    fun sendClearUserDict(remotePrefs: SharedPreferences?): Boolean {
        val prefs = remotePrefs ?: return false
        val nonce = System.currentTimeMillis()
        return prefs.edit()
            .clear()
            .putString(KEY_CMD_TYPE, CMD_CLEAR_USER_DICT)
            .putLong(KEY_CMD_NONCE, nonce)
            .commit()
    }

    fun sendSyncPhrases(remotePrefs: SharedPreferences?, rawPhrases: String): Boolean {
        val prefs = remotePrefs ?: return false
        val nonce = System.currentTimeMillis()
        return prefs.edit()
            .clear()
            .putString(KEY_PHRASES_PAYLOAD, rawPhrases)
            .putString(KEY_CMD_TYPE, CMD_SYNC_PHRASES)
            .putLong(KEY_CMD_NONCE, nonce)
            .commit()
    }
}
