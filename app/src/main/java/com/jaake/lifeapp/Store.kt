package com.jaake.lifeapp

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 本機小型儲存。放在 device-protected storage（裝置加密儲存區），
 * 這樣重開機後「還沒解鎖」時，BootReceiver 也讀得到要重排的鬧鐘。
 */
object Store {
    // 檔名沿用第 0 階段的 "poc"，改名會讓已安裝的手機遺失排程與同步狀態
    private const val PREFS = "poc"
    const val KEY_ALARM_LOG = "alarm_log"
    const val KEY_SYNC_LOG = "sync_log"
    const val KEY_FCM_LOG = "fcm_log"
    const val KEY_FCM_TOKEN = "fcm_token"
    const val KEY_TOPIC_OK = "topic_ok"
    /** 上次同步時，Apps Script 有沒有特價功能（第 2 階段） */
    const val KEY_FEED_READY = "feed_ready"
    private const val MAX_LOG_LINES = 100

    fun stringSet(context: Context, key: String): Set<String> =
        prefs(context).getStringSet(key, emptySet()).orEmpty().toSet()

    fun putStringSet(context: Context, key: String, value: Set<String>) {
        prefs(context).edit().putStringSet(key, value).apply()
    }

    /** id → 時間（毫秒） */
    fun longMap(context: Context, key: String): Map<String, Long> {
        val o = runCatching { JSONObject(prefs(context).getString(key, null) ?: return emptyMap()) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.getLong(it) }
    }

    fun putLongMap(context: Context, key: String, value: Map<String, Long>) {
        prefs(context).edit().putString(key, JSONObject(value).toString()).apply()
    }

    fun prefs(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun appendLog(context: Context, key: String, line: String) {
        val p = prefs(context)
        val old = p.getString(key, "").orEmpty()
        val lines = (listOf("${fmt(System.currentTimeMillis())}  $line") + old.lines())
            .filter { it.isNotBlank() }
            .take(MAX_LOG_LINES)
        p.edit().putString(key, lines.joinToString("\n")).apply()
    }

    fun log(context: Context, key: String): String = prefs(context).getString(key, "").orEmpty()

    fun clearLogs(context: Context) {
        prefs(context).edit().remove(KEY_ALARM_LOG).remove(KEY_FCM_LOG).remove(KEY_SYNC_LOG).apply()
    }

    private val formatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

    fun fmt(millis: Long): String = formatter.format(Instant.ofEpochMilli(millis))
}
