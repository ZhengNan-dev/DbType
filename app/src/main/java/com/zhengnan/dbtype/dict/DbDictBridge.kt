package com.zhengnan.dbtype.dict

import android.content.SharedPreferences

/**
 * 跨进程词库同步指令桥接（模块 UI -> 多分片 RemotePreferences -> 豆包宿主主进程 DbDictHooks）。
 * 将大词库按 SHARD_WORD_LIMIT 拆分为独立偏好组提交，彻底避免 5 万词撑爆 Android Binder 1MB 限制。
 */
object DbDictBridge {
    const val PREF_GROUP = "dbtype_dict_bridge"
    const val SHARD_PREF_PREFIX = "dbtype_dict_shard_"
    const val KEY_CMD_NONCE = "cmd_nonce"
    const val KEY_CMD_TYPE = "cmd_type"
    const val KEY_CHUNK_COUNT = "chunk_count"
    const val KEY_CHUNK_PREFIX = "chunk_"
    const val KEY_SHARD_COUNT = "shard_count"
    const val KEY_SHARD_WORDS = "words"
    const val KEY_PHRASES_PAYLOAD = "phrases_payload"

    const val CMD_IMPORT_WORDS = "import_words"
    const val CMD_CLEAR_USER_DICT = "clear_user_dict"
    const val CMD_SYNC_PHRASES = "sync_phrases"

    const val SHARD_WORD_LIMIT = 3000

    data class BridgeSendResult(
        val ok: Boolean,
        val errorReason: String = "",
        val count: Int = 0
    )

    fun sendImportWords(
        prefsProvider: (String) -> SharedPreferences?,
        words: List<String>
    ): BridgeSendResult {
        val mainPrefs = prefsProvider(PREF_GROUP)
            ?: return BridgeSendResult(false, "Xposed 远端配置暂未连接，请确认模块已激活")
        val cleanWords = words.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanWords.isEmpty()) {
            return BridgeSendResult(false, "没有可写入的有效词条")
        }
        val shards = cleanWords.chunked(SHARD_WORD_LIMIT)
        shards.forEachIndexed { idx, list ->
            val shardPrefs = prefsProvider(SHARD_PREF_PREFIX + idx)
                ?: return BridgeSendResult(false, "分片配置不可用（shard_$idx），请确认 LSPosed 已激活")
            val ok = runCatching {
                shardPrefs.edit()
                    .clear()
                    .putString(KEY_SHARD_WORDS, list.joinToString("\n"))
                    .commit()
            }.getOrDefault(false)
            if (!ok) {
                return BridgeSendResult(false, "分片传输失败（${idx + 1}/${shards.size}），可精简词库后重试")
            }
        }
        val nonce = System.currentTimeMillis()
        val ok = runCatching {
            mainPrefs.edit()
                .clear()
                .putInt(KEY_SHARD_COUNT, shards.size)
                .putString(KEY_CMD_TYPE, CMD_IMPORT_WORDS)
                .putLong(KEY_CMD_NONCE, nonce)
                .commit()
        }.getOrDefault(false)
        return if (ok) {
            BridgeSendResult(true, count = cleanWords.size)
        } else {
            BridgeSendResult(false, "派发同步指令失败，请重试")
        }
    }

    fun sendClearUserDict(remotePrefs: SharedPreferences?): Boolean {
        val prefs = remotePrefs ?: return false
        val nonce = System.currentTimeMillis()
        return runCatching {
            prefs.edit()
                .clear()
                .putString(KEY_CMD_TYPE, CMD_CLEAR_USER_DICT)
                .putLong(KEY_CMD_NONCE, nonce)
                .commit()
        }.getOrDefault(false)
    }

    fun sendSyncPhrases(remotePrefs: SharedPreferences?, rawPhrases: String): Boolean {
        val prefs = remotePrefs ?: return false
        val nonce = System.currentTimeMillis()
        return runCatching {
            prefs.edit()
                .clear()
                .putString(KEY_PHRASES_PAYLOAD, rawPhrases)
                .putString(KEY_CMD_TYPE, CMD_SYNC_PHRASES)
                .putLong(KEY_CMD_NONCE, nonce)
                .commit()
        }.getOrDefault(false)
    }
}
