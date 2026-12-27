package com.jaake.lifeapp.data

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/** 資訊卡片上的按鈕：沒興趣這則、不再通知這個品牌、加入行事曆。 */
object FeedActions {

    /** 這次「沒興趣」會一起拿掉的行程：單則只拿那一則的，品牌只拿還沒結束的 */
    fun relatedItems(items: List<Item>, feed: List<FeedEntry>, scope: String, value: String, feedId: String): List<Item> {
        val ids = (if (scope == Mute.SCOPE_BRAND) feed.filter { it.brand == value }.map { it.id } + feedId else listOf(feedId)).filter { it.isNotBlank() }.toSet()
        val now = Times.now()
        return items.filter { !it.deleted && it.feedId in ids }.filter { scope != Mute.SCOPE_BRAND || it.end?.isAfter(now) != false }
    }

    /**
     * 記一筆「沒興趣」：先存進 outbox（離線也能按），同步時送到試算表 mutes 分頁。
     * 本機同時把相關的特價行程刪掉，畫面馬上反應。
     */
    fun muteNow(context: Context, scope: String, value: String, feedId: String) {
        if (value.isBlank()) return
        val db = Db.get(context)
        val id = UUID.randomUUID().toString()
        db.addOutbox(id, JSONObject().put("action", "mute").put("id", id).put("scope", scope).put("value", value).put("feed_id", feedId))
        val gone = relatedItems(db.all().map { it.item }, db.feed(), scope, value, feedId).map { it.id }
        Repo.updateNow(context, gone) { it.copy(deleted = true, pinned = false) }
    }

    /** 恢復通知；restore 是按「復原」時要一起放回來的行程 */
    fun unmuteNow(context: Context, scope: String, value: String, restore: List<Item> = emptyList()) {
        val db = Db.get(context)
        db.transaction {
            // 還沒送出的「沒興趣」直接拿掉；可能已經送出（或正在送），所以仍要送一筆恢復
            db.outbox().filter { it.optString("scope") == scope && it.optString("value") == value }.forEach { db.removeOutbox(it.optString("id")) }
            val id = UUID.randomUUID().toString()
            db.addOutbox(id, JSONObject().put("action", "unmute").put("id", id).put("scope", scope).put("value", value))
        }
        val byId = restore.associateBy { it.id }
        Repo.updateNow(context, byId.keys) { byId.getValue(it.id) }
    }

    /** 已有連到這則消息的行程就回傳它；沒有就建一筆整天行程（日期先放開始日或今天），交給編輯畫面。 */
    fun calendarItemFor(items: List<Item>, f: FeedEntry, today: LocalDate = LocalDate.now(Times.zone)): Item {
        items.firstOrNull { it.feedId == f.id && !it.deleted }?.let { return it }
        val first = f.start ?: today
        val last = f.end?.takeIf { !it.isBefore(first) } ?: first
        val remind = first.atTime(9, 0).atZone(Times.zone)
        return Repo.newItem(Item.TYPE_EVENT).copy(
            title = "${f.brand} 特價" + if (f.price.isNotBlank()) " ${f.price}" else "",
            body = listOf(f.title, f.url).filter { it.isNotBlank() }.joinToString("\n"),
            tags = "特價",
            startAt = Times.format(first.atStartOfDay(Times.zone)),
            endAt = Times.format(last.plusDays(1).atStartOfDay(Times.zone)),
            allDay = true,
            remindAt = if (f.start != null && remind.isAfter(Times.now())) Times.format(remind) else "",
            feedId = f.id,
        )
    }
}
