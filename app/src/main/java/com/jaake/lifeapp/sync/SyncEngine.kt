package com.jaake.lifeapp.sync

import android.content.Context
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * 雙向同步：先把本機改過的推上去，再送出「沒興趣」請求，最後把試算表整份拉下來合併。
 * 衝突規則：同一筆兩邊都改過，以 updated_at 較晚的為準；被蓋掉的版本存進衝突紀錄。
 */
object SyncEngine {
    data class Status(val running: Boolean = false, val lastAt: String = "", val message: String = "尚未同步")

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private val lock = Any()

    fun loadStatus(context: Context) {
        val p = Store.prefs(context)
        _status.value = Status(
            lastAt = p.getString(KEY_LAST_AT, "").orEmpty(),
            message = p.getString(KEY_LAST_MSG, "尚未同步").orEmpty(),
        )
    }

    /** 回傳 true 表示成功。網路類錯誤會丟出 IOException 讓 WorkManager 重試。 */
    fun sync(context: Context): Boolean = synchronized(lock) {
        if (!ApiConfig.isSet(context)) {
            finish(context, "未設定 API 網址與金鑰")
            return false
        }
        _status.value = _status.value.copy(running = true)
        try {
            val api = ApiClient(ApiConfig.url(context), ApiConfig.key(context))
            val db = Db.get(context)
            var pushed = 0
            var conflicts = 0
            // 推送期間如果又有新修改，最多再推兩輪
            repeat(3) {
                val dirty = db.all().filter { it.dirty }
                if (dirty.isEmpty()) return@repeat
                val r = push(api, db, dirty)
                pushed += r.first
                conflicts += r.second
            }
            // 「沒興趣」請求放在 items 之後送：本機先刪掉的行程已經上傳，試算表那邊就不會再刪一次而產生衝突
            val muted = sendOutbox(api, db)
            val pulled = pull(api, db)
            val msg = buildString {
                append("成功：上傳 $pushed 筆，試算表共 $pulled 筆")
                if (muted > 0) append("，送出沒興趣 $muted 筆")
                if (conflicts > 0) append("，衝突 $conflicts 筆（見衝突紀錄）")
            }
            Store.appendLog(context, Store.KEY_SYNC_LOG, msg)
            finish(context, msg)
            Repo.afterChange(context, requestSync = false)
            return true
        } catch (e: Exception) {
            val msg = "失敗：${e.message ?: e.javaClass.simpleName}"
            Store.appendLog(context, Store.KEY_SYNC_LOG, msg)
            finish(context, msg)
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
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            val id = r.getString("id")
            val sent = sentById[id] ?: continue
            val current = db.get(id)
            // 推送途中使用者又改了同一筆：保留本機新版本，下一輪再推
            val unchanged = current != null && current.item.updatedAt == sent.item.updatedAt
            when (r.optString("status")) {
                "inserted", "updated" -> {
                    r.optJSONObject("overwritten")?.let {
                        db.addConflict(id, Item.fromJson(it), "local")
                        conflicts++
                    }
                    if (unchanged) db.put(current!!.item, dirty = false, base = sent.item.updatedAt)
                    else if (current != null) db.put(current.item, dirty = true, base = sent.item.updatedAt)
                }
                "rejected" -> {
                    val server = Item.fromJson(r.getJSONObject("server"))
                    db.addConflict(id, sent.item, "server")
                    conflicts++
                    if (unchanged) db.put(server, dirty = false, base = server.updatedAt)
                }
            }
        }
        return results.length() to conflicts
    }

    private fun sendOutbox(api: ApiClient, db: Db): Int {
        var sent = 0
        db.outbox().forEach { m ->
            api.call("mute") {
                put("id", m.optString("id"))
                put("scope", m.optString("scope"))
                put("value", m.optString("value"))
                put("feed_id", m.optString("feed_id"))
            }
            db.removeOutbox(m.optString("id"))
            sent++
        }
        return sent
    }

    private fun pull(api: ApiClient, db: Db): Int {
        val res = api.call("pull")
        // 第 2 階段的 Apps Script 才有 feed／mutes；舊版沒有就保留本機的
        if (res.has("feed") && res.has("mutes")) {
            val feed = res.getJSONArray("feed").let { a -> (0 until a.length()).map { FeedEntry.fromJson(a.getJSONObject(it)) } }
            val mutes = res.getJSONArray("mutes").let { a -> (0 until a.length()).map { Mute.fromJson(a.getJSONObject(it)) } }
            db.replaceFeedAndMutes(feed.filter { it.id.isNotBlank() }, mutes.filter { it.id.isNotBlank() })
        }
        val arr = res.optJSONArray("rows") ?: JSONArray()
        val serverIds = HashSet<String>()
        for (i in 0 until arr.length()) {
            val s = Item.fromJson(arr.getJSONObject(i))
            if (s.id.isBlank()) continue
            serverIds += s.id
            val local = db.get(s.id)
            if (local == null || !local.dirty) db.put(s, dirty = false, base = s.updatedAt)
        }
        // 試算表上整列被刪掉（不是設 deleted）的資料，本機也拿掉
        db.all().filter { !it.dirty && it.base != null && it.item.id !in serverIds }.forEach { db.delete(it.item.id) }
        return serverIds.size
    }

    private fun finish(context: Context, msg: String) {
        val now = Times.nowIso()
        Store.prefs(context).edit().putString(KEY_LAST_AT, now).putString(KEY_LAST_MSG, msg).apply()
        _status.value = Status(running = false, lastAt = now, message = msg)
    }

    private const val KEY_LAST_AT = "sync_last_at"
    private const val KEY_LAST_MSG = "sync_last_msg"
}
