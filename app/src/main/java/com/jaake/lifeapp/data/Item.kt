package com.jaake.lifeapp.data

import org.json.JSONObject
import java.time.ZonedDateTime

/** 對應 Google Sheets 的 items 分頁一列。欄位名稱與試算表標題列相同。 */
data class Item(
    val id: String,
    val type: String = TYPE_NOTE,
    val title: String = "",
    val body: String = "",
    val tags: String = "",
    val startAt: String = "",
    val endAt: String = "",
    val allDay: Boolean = false,
    val remindAt: String = "",
    val repeat: String = "",
    val done: Boolean = false,
    val pinned: Boolean = false,
    val source: String = "app",
    val feedId: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val deleted: Boolean = false,
) {
    val tagList: List<String>
        get() = tags.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }

    val start: ZonedDateTime? get() = Times.parse(startAt)
    val end: ZonedDateTime? get() = Times.parse(endAt)
    val remind: ZonedDateTime? get() = Times.parse(remindAt)

    /** 放在行事曆上的時間點：行程看開始時間，任務看到期（開始）或提醒，鬧鐘看提醒。 */
    val anchor: ZonedDateTime?
        get() = when (type) {
            TYPE_ALARM -> remind
            TYPE_TASK -> start ?: remind
            else -> start
        }

    val displayTitle: String get() = title.ifBlank { body.lineSequence().firstOrNull().orEmpty().take(40) }.ifBlank { "（無標題）" }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("type", type)
        .put("title", title)
        .put("body", body)
        .put("tags", tags)
        .put("start_at", startAt)
        .put("end_at", endAt)
        .put("all_day", allDay)
        .put("remind_at", remindAt)
        .put("repeat", repeat)
        .put("done", done)
        .put("pinned", pinned)
        .put("source", source)
        .put("feed_id", feedId)
        .put("created_at", createdAt)
        .put("updated_at", updatedAt)
        .put("deleted", deleted)

    companion object {
        const val TYPE_NOTE = "note"
        const val TYPE_TASK = "task"
        const val TYPE_EVENT = "event"
        const val TYPE_ALARM = "alarm"

        val TYPE_LABELS = linkedMapOf(
            TYPE_NOTE to "記事",
            TYPE_TASK to "任務",
            TYPE_EVENT to "行程",
            TYPE_ALARM to "鬧鐘",
        )

        fun fromJson(o: JSONObject) = Item(
            id = o.optString("id"),
            type = o.optString("type").ifBlank { TYPE_NOTE }.lowercase(),
            title = o.optString("title"),
            body = o.optString("body"),
            tags = o.optString("tags"),
            startAt = o.optString("start_at"),
            endAt = o.optString("end_at"),
            allDay = bool(o.opt("all_day")),
            remindAt = o.optString("remind_at"),
            repeat = o.optString("repeat"),
            done = bool(o.opt("done")),
            pinned = bool(o.opt("pinned")),
            source = o.optString("source"),
            feedId = o.optString("feed_id"),
            createdAt = o.optString("created_at"),
            updatedAt = o.optString("updated_at"),
            deleted = bool(o.opt("deleted")),
        )

        private fun bool(v: Any?): Boolean = when (v) {
            is Boolean -> v
            is String -> v.trim().equals("TRUE", ignoreCase = true) || v.trim() == "1"
            is Number -> v.toInt() != 0
            else -> false
        }
    }
}
