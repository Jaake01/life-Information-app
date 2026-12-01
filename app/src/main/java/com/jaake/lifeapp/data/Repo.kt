package com.jaake.lifeapp.data

import android.content.Context
import com.jaake.lifeapp.PinNotifier
import com.jaake.lifeapp.reminder.ReminderScheduler
import com.jaake.lifeapp.sync.SyncScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/** 畫面讀寫資料的唯一入口。每次本機修改都標成待同步，並重排提醒與通知欄釘選。 */
object Repo {
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items

    private val _conflicts = MutableStateFlow<List<Db.Conflict>>(emptyList())
    val conflicts: StateFlow<List<Db.Conflict>> = _conflicts

    private val _feed = MutableStateFlow<List<FeedEntry>>(emptyList())
    /** 資訊卡片（特價、之後的演唱會） */
    val feed: StateFlow<List<FeedEntry>> = _feed

    private val _mutes = MutableStateFlow<List<Mute>>(emptyList())
    /** 沒興趣清單：試算表上的，加上還沒送出的 */
    val mutes: StateFlow<List<Mute>> = _mutes

    private val _pending = MutableStateFlow(0)
    /** 還沒同步上去的筆數 */
    val pending: StateFlow<Int> = _pending

    fun reload(context: Context) {
        val db = Db.get(context)
        val rows = db.all()
        _items.value = rows.map { it.item }.filter { !it.deleted }
        _pending.value = rows.count { it.dirty }
        _conflicts.value = db.conflicts()
        _feed.value = db.feed()
        _mutes.value = db.mutes() + db.outbox().map { Mute.fromJson(it) }
    }

    fun newItem(type: String) = Item(id = UUID.randomUUID().toString(), type = type)

    fun get(context: Context, id: String): Item? = Db.get(context).get(id)?.item

    fun save(context: Context, item: Item) {
        saveQuietly(context, item)
        afterChange(context)
    }

    /** 存檔但不重排提醒（一次改很多筆時用，最後自己呼叫 afterChange） */
    fun saveQuietly(context: Context, item: Item) {
        val db = Db.get(context)
        val existing = db.get(item.id)
        val now = Times.nowIso()
        val toSave = item.copy(
            updatedAt = now,
            createdAt = item.createdAt.ifBlank { existing?.item?.createdAt?.ifBlank { null } ?: now },
            source = if (existing == null) "app" else item.source.ifBlank { "app" },
        )
        db.put(toSave, dirty = true, base = existing?.base)
    }

    /** 刪除只設 deleted=TRUE，不真的刪列。 */
    fun delete(context: Context, item: Item) = save(context, item.copy(deleted = true, pinned = false))

    /** 把衝突紀錄裡被蓋掉的版本拿回來，當成一次新的修改。 */
    fun restoreConflict(context: Context, c: Db.Conflict) {
        val db = Db.get(context)
        val current = db.get(c.itemId)
        db.put(c.lost.copy(updatedAt = Times.nowIso()), dirty = true, base = current?.base)
        db.deleteConflict(c.id)
        afterChange(context)
    }

    fun dismissConflict(context: Context, c: Db.Conflict) {
        Db.get(context).deleteConflict(c.id)
        reload(context)
    }

    /** 本機或同步造成資料變動後要做的事 */
    fun afterChange(context: Context, requestSync: Boolean = true) {
        reload(context)
        ReminderScheduler.rescheduleAll(context)
        PinNotifier.refresh(context)
        if (requestSync) SyncScheduler.requestSync(context)
    }
}
