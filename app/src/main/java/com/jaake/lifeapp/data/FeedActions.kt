package com.jaake.lifeapp.data

import android.content.Context
import org.json.JSONObject
import java.util.UUID

/** 資訊卡片上的按鈕：沒興趣這則、不再通知這個品牌、加入行事曆。 */
object FeedActions {

    /**
     * 記一筆「沒興趣」：先存進 outbox（離線也能按），同步時送到試算表 mutes 分頁。
     * 本機同時把相關的特價行程刪掉（品牌封鎖只刪還沒結束的），畫面馬上反應。
     */
    fun mute(context: Context, scope: String, value: String, feedId: String) {
        if (value.isBlank()) return
        val db = Db.get(context)
        val id = UUID.randomUUID().toString()
        db.addOutbox(id, JSONObject().put("id", id).put("scope", scope).put("value", value).put("feed_id", feedId))

        val feedIds = when (scope) {
            Mute.SCOPE_BRAND -> db.feed().filter { it.brand == value }.map { it.id }.toSet() + feedId
            else -> setOf(feedId)
        }.filter { it.isNotBlank() }.toSet()
        val now = Times.now()
        db.all().map { it.item }
            .filter { !it.deleted && it.feedId in feedIds }
            .filter { scope != Mute.SCOPE_BRAND || it.end?.isAfter(now) != false }
            .forEach { Repo.saveQuietly(context, it.copy(deleted = true, pinned = false)) }
        Repo.afterChange(context)
    }

    /** 已有連到這則消息的行程就回傳它；沒有就建一筆整天行程（日期先放開始日或今天），交給編輯畫面。 */
    fun calendarItemFor(context: Context, f: FeedEntry): Item {
        Db.get(context).all().map { it.item }.firstOrNull { it.feedId == f.id && !it.deleted }?.let { return it }
        val start = (f.start ?: java.time.LocalDate.now(Times.zone)).atStartOfDay(Times.zone)
        val last = f.end ?: start.toLocalDate()
        return Repo.newItem(Item.TYPE_EVENT).copy(
            title = "${f.brand} 特價" + if (f.price.isNotBlank()) " ${f.price}" else "",
            body = listOf(f.title, f.url).filter { it.isNotBlank() }.joinToString("\n"),
            tags = "特價",
            startAt = Times.format(start),
            endAt = Times.format(last.plusDays(1).atStartOfDay(Times.zone)),
            allDay = true,
            feedId = f.id,
        )
    }
}
