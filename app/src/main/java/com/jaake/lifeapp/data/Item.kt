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
    /** 便條底色的代號（見 ui/theme）；空字串代表預設。試算表沒有 color 欄位時只存在手機上。 */
    val color: String = "",
) {
    val tagList: List<String>
        get() = tags.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }

    val start: ZonedDateTime? get() = Times.parse(startAt)
    val end: ZonedDateTime? get() = Times.parse(endAt)

    /** 顯示用的結束日：整天行程的結尾常存成隔天 00:00（特價、Claude 寫入的都是），最後一天其實是前一天 */
    val lastDay: ZonedDateTime? get() = end?.let { e -> if (e.toLocalTime() == java.time.LocalTime.MIDNIGHT && start?.isBefore(e) == true) e.minusSeconds(1) else e }
    val remind: ZonedDateTime? get() = Times.parse(remindAt)

    /** 放在行事曆上的時間點：行程看開始時間，任務看到期（開始）或提醒，鬧鐘看提醒。 */
    val anchor: ZonedDateTime?
        get() = when (type) {
            TYPE_ALARM -> remind
            TYPE_TASK -> start ?: remind
            else -> start
        }

    val displayTitle: String
        get() = title.ifBlank {
            body.lineSequence().map { Checklist.stripMarker(it).trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(40)
        }.ifBlank { "（無標題）" }

    /** 只有任務和鬧鐘有「完成／關閉」的概念。 */
    val isFinished: Boolean get() = done && (type == TYPE_TASK || type == TYPE_ALARM)

    /** 逾期：時間已過還沒完成的任務；整天的任務要到隔天才算逾期。 */
    fun isOverdue(now: ZonedDateTime): Boolean {
        if (type != TYPE_TASK || done) return false
        val a = anchor ?: return false
        return if (allDay) a.toLocalDate().isBefore(now.toLocalDate()) else a.isBefore(now)
    }

    /** 內容是否相同（不看修改時間）。 */
    fun sameContent(o: Item): Boolean = copy(updatedAt = "", createdAt = "", source = "") == o.copy(updatedAt = "", createdAt = "", source = "")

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
        .put("color", color)

    companion object {
        /** 試算表一格最多 50,000 字，超過整批都寫不進去，留一點餘裕 */
        const val MAX_BODY = 45_000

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
            // 看不懂的類別（例如打錯字）當成記事，否則這筆在任何畫面都不會出現
            type = o.optString("type").trim().lowercase().takeIf { it in TYPE_LABELS } ?: TYPE_NOTE,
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
            color = o.optString("color"),
        )

        private fun bool(v: Any?): Boolean = when (v) {
            is Boolean -> v
            is String -> v.trim().equals("TRUE", ignoreCase = true) || v.trim() == "1"
            is Number -> v.toInt() != 0
            else -> false
        }
    }
}
