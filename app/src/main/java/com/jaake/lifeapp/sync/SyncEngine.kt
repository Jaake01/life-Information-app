package com.jaake.lifeapp.sync

import android.content.Context
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Recurrence
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.reminder.ReminderNotifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * 雙向同步：先把本機改過的推上去，再送出「沒興趣」請求，最後把試算表整份拉下來合併。
 * 衝突規則：同一筆兩邊都改過，以 updated_at 較晚的為準；被蓋掉的版本存進衝突紀錄。
 */
object SyncEngine {
    data class Status(
        val running: Boolean = false,
        val lastAt: String = "",
        val message: String = "尚未同步",
        val failed: Boolean = false,
        val configured: Boolean = false,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private val lock = Any()

    /** 上一次「成功的」同步是什麼時候開始的；在那之前提出的同步要求就不用再跑 */
    @Volatile private var lastSuccessStartedAt = 0L

    fun loadStatus(context: Context) {
        val p = Store.prefs(context)
        _status.value = Status(
            lastAt = p.getString(KEY_LAST_AT, "").orEmpty(),
            message = p.getString(KEY_LAST_MSG, "尚未同步").orEmpty(),
            failed = p.getBoolean(KEY_LAST_FAILED, false),
            configured = ApiConfig.isSet(context),
        )
    }

    /**
     * 回傳 true 表示成功。
     * @param requestedAt 提出要求的時間。連續勾 5 個任務會排 5 次同步，但第一次就全部送完了，後面的直接略過。
     */
    fun sync(context: Context, requestedAt: Long = Long.MAX_VALUE): Boolean = synchronized(lock) {
        if (!ApiConfig.isSet(context)) {
            // 沒設定同步就是單機使用，不是錯誤
            _status.value = Status()
            return false
        }
        if (requestedAt < lastSuccessStartedAt) return true
        val startedAt = System.currentTimeMillis()
        _status.value = _status.value.copy(running = true, configured = true)
        try {
            val api = ApiClient(ApiConfig.url(context), ApiConfig.key(context))
            val db = Db.get(context)
            var pushed = 0
            var conflicts = 0
            // 推送期間如果又有新修改，最多再推兩輪
            for (round in 0 until 3) {
                val dirty = db.all().filter { it.dirty }
                if (dirty.isEmpty()) break
                val r = push(api, db, dirty)
                pushed += r.first
                conflicts += r.second
            }
            // 放在 items 之後送：本機先刪掉的行程已經上傳，試算表那邊就不會再刪一次而產生衝突
            val outboxOk = sendOutbox(context, api, db)
            val pulled = pull(context, api, db)
            val msg = buildString {
                append("上傳 $pushed 筆，試算表共 ${pulled.total} 筆")
                if (conflicts > 0) append("，衝突 $conflicts 筆")
                if (!outboxOk) append("。「沒興趣」還沒送出，請確認 Apps Script 是最新版")
                if (pulled.suspicious) append("。試算表突然變成空的，已保留手機上的資料，請檢查 items 分頁")
            }
            Store.appendLog(context, Store.KEY_SYNC_LOG, msg)
            finish(context, msg, failed = pulled.suspicious)
            Repo.afterChange(context, requestSync = false)
            pulled.justDue.forEach { (item, at) -> ReminderNotifier.show(context, item, at, missed = true) }
            lastSuccessStartedAt = startedAt
            return true
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            Store.appendLog(context, Store.KEY_SYNC_LOG, "失敗：$msg")
            finish(context, msg, failed = true)
            throw e
        }
    }

    private fun push(api: ApiClient, db: Db, dirty: List<Db.Row>): Pair<Int, Int> {
        val rows = JSONArray()
        dirty.forEach { r ->
            rows.put(JSONObject().put("row", r.item.toJson()).put("base_updated_at", r.base ?: JSONObject.NULL))
        }
        val res = api.call("push") { put("rows", rows) }
        val results = res.optJSONArray("results") ?: JSONArray()
        val sentById = dirty.associateBy { it.item.id }
        var conflicts = 0
        db.transaction {
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val id = r.getString("id")
                val sent = sentById[id] ?: continue
                val current = db.get(id) ?: continue
                // 推送途中使用者又改了同一筆：保留本機新版本，下一輪再推
                val unchanged = current.item == sent.item
                when (r.optString("status")) {
                    "inserted", "updated" -> {
                        r.optJSONObject("overwritten")?.let {
                            val lost = fromServer(it, sent.item)
                            if (!lost.sameContent(sent.item)) {
                                db.addConflict(id, lost, "local")
                                conflicts++
                            }
                        }
                        db.put(current.item, dirty = !unchanged, base = sent.item.updatedAt)
                    }
                    "rejected" -> {
                        val server = fromServer(r.getJSONObject("server"), sent.item)
                        if (!server.sameContent(sent.item)) {
                            db.addConflict(id, sent.item, "server")
                            conflicts++
                        }
                        if (unchanged) db.put(server, dirty = false, base = server.updatedAt)
                    }
                }
            }
        }
        return results.length() to conflicts
    }

    /**
     * 送出「沒興趣」與恢復。Apps Script 是舊版或還沒執行 setupPhase2 時會被拒絕，
     * 這不能擋住記事與行程的同步，所以留著下次再送。
     */
    private fun sendOutbox(context: Context, api: ApiClient, db: Db): Boolean {
        db.outbox().forEach { m ->
            try {
                api.call(m.optString("action").ifBlank { "mute" }) {
                    listOf("id", "scope", "value", "feed_id").forEach { put(it, m.optString(it)) }
                }
            } catch (e: ApiClient.RetryableException) {
                Store.appendLog(context, Store.KEY_SYNC_LOG, "沒興趣未送出：${e.message}")
                return false
            }
            db.outboxSent(m)
        }
        return true
    }

    private class Pulled(val total: Int, val suspicious: Boolean, val justDue: List<Pair<Item, Long>>)

    private fun pull(context: Context, api: ApiClient, db: Db): Pulled {
        val res = api.call("pull")
        // 回應缺少 rows 時不能當成「試算表是空的」，否則會把手機資料全刪掉
        val arr = res.optJSONArray("rows") ?: throw ApiClient.RetryableException("回應缺少 rows")
        // 第 2 階段的 Apps Script 才有 feed／mutes；舊版沒有就保留本機的
        val feed = res.optJSONArray("feed")
        val mutes = res.optJSONArray("mutes")
        val hasFeed = feed != null && mutes != null
        if (feed != null && mutes != null) db.replaceFeedAndMutes(
            (0 until feed.length()).map { FeedEntry.fromJson(feed.getJSONObject(it)) }.filter { it.id.isNotBlank() },
            (0 until mutes.length()).map { Mute.fromJson(mutes.getJSONObject(it)) }.filter { it.id.isNotBlank() },
        )
        Store.prefs(context).edit().putBoolean(Store.KEY_FEED_READY, hasFeed).apply()
        val now = Times.now()
        val serverIds = HashSet<String>()
        val justDue = ArrayList<Pair<Item, Long>>()
        var suspicious = false
        db.transaction {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id")
                if (id.isBlank()) continue
                serverIds += id
                val local = db.get(id)
                if (local != null && local.dirty) continue
                val s = fromServer(o, local?.item)
                if (local?.item == s && local.base == s.updatedAt) continue
                db.put(s, dirty = false, base = s.updatedAt)
                // 剛新增或改了提醒時間，但同步到手機時已經過了（例如請 Claude「一分鐘後提醒我」）
                if (local?.item?.remindAt != s.remindAt) {
                    Recurrence.nextTrigger(s, now.minusMinutes(LATE_MINUTES))
                        ?.takeIf { !it.isAfter(now) }
                        ?.let { justDue += s to it.toInstant().toEpochMilli() }
                }
            }
            // 試算表上整列被刪掉（不是設 deleted）的資料，本機也拿掉
            val vanished = db.all().filter { !it.dirty && it.base != null && it.item.id !in serverIds }
            // 整張表突然變空，比較可能是分頁被清空或標題列壞掉，不跟著刪
            suspicious = serverIds.isEmpty() && vanished.size > 1
            if (!suspicious) vanished.forEach { db.delete(it.item.id) }
        }
        return Pulled(serverIds.size, suspicious, justDue)
    }

    /** 試算表還沒有 color 欄位時，保留手機上選的顏色。 */
    private fun fromServer(o: JSONObject, local: Item?): Item =
        Item.fromJson(o).let { if (o.has("color") || local == null) it else it.copy(color = local.color) }

    private fun finish(context: Context, msg: String, failed: Boolean) {
        val now = Times.nowIso()
        // 失敗時保留「上次成功」的時間，使用者才知道資料新到什麼時候
        val lastAt = if (failed) _status.value.lastAt else now
        Store.prefs(context).edit()
            .putString(KEY_LAST_AT, lastAt).putString(KEY_LAST_MSG, msg).putBoolean(KEY_LAST_FAILED, failed).apply()
        _status.value = Status(running = false, lastAt = lastAt, message = msg, failed = failed, configured = true)
    }

    private const val KEY_LAST_AT = "sync_last_at"
    private const val KEY_LAST_MSG = "sync_last_msg"
    private const val KEY_LAST_FAILED = "sync_last_failed"
    private const val LATE_MINUTES = 30L
}
