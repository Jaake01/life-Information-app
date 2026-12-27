package com.jaake.lifeapp.data

import android.content.Context
import com.jaake.lifeapp.PinNotifier
import com.jaake.lifeapp.reminder.ReminderScheduler
import com.jaake.lifeapp.sync.SyncScheduler
import com.jaake.lifeapp.widget.TodayWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.util.UUID

/**
 * 畫面讀寫資料的唯一入口。每次本機修改都標成待同步，並重排提醒與通知欄釘選。
 *
 * 名稱沒有 Now 的函式給畫面用，會丟到背景依序執行，不卡畫面；
 * 有 Now 的是同步版本，給背景工作與測試用。
 */
object Repo {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items

    private val _trash = MutableStateFlow<List<Item>>(emptyList())
    /** 已刪除（deleted=TRUE）的資料，可以還原 */
    val trash: StateFlow<List<Item>> = _trash

    private val _conflicts = MutableStateFlow<List<Db.Conflict>>(emptyList())
    val conflicts: StateFlow<List<Db.Conflict>> = _conflicts

    private val _feed = MutableStateFlow<List<FeedEntry>>(emptyList())
    /** 資訊卡片（特價、之後的演唱會） */
    val feed: StateFlow<List<FeedEntry>> = _feed

    private val _mutes = MutableStateFlow<List<Mute>>(emptyList())
    /** 沒興趣清單 */
    val mutes: StateFlow<List<Mute>> = _mutes

    private val _pending = MutableStateFlow(0)
    /** 還沒同步上去的筆數 */
    val pending: StateFlow<Int> = _pending

    private val _loaded = MutableStateFlow(false)
    /** 第一次讀完資料庫之前是 false，避免畫面先閃過「沒有資料」 */
    val loaded: StateFlow<Boolean> = _loaded

    /** 在背景依序執行，給需要「先寫完再做下一步」的地方用 */
    fun background(block: () -> Unit) {
        io.launch { block() }
    }

    fun reload(context: Context) {
        val db = Db.get(context)
        val rows = db.all()
        val (gone, alive) = rows.map { it.item }.partition { it.deleted }
        _items.value = alive
        _trash.value = gone.sortedByDescending { it.updatedAt }
        _pending.value = rows.count { it.dirty } + db.outbox().size
        _conflicts.value = db.conflicts()
        _feed.value = db.feed()
        _mutes.value = db.mutes()
        _loaded.value = true
    }

    fun newItem(type: String) = Item(id = UUID.randomUUID().toString(), type = type)

    fun get(context: Context, id: String): Item? = Db.get(context).get(id)?.item

    // ---------- 寫入 ----------

    /**
     * 儲存編輯結果。original 是打開編輯畫面當下的版本，用來判斷使用者改了哪些欄位；
     * 編輯期間如果同步帶進新版本，只會合併使用者改過的欄位。
     */
    fun save(context: Context, edited: Item, original: Item? = null) = background { saveNow(context, edited, original) }

    fun saveNow(context: Context, edited: Item, original: Item? = null) {
        val db = Db.get(context)
        db.transaction {
            val existing = db.get(edited.id)
            var toSave = edited
            if (existing != null && original != null && existing.item.updatedAt != original.updatedAt) {
                val r = Merge.threeWay(original, edited, existing.item)
                if (r.conflict) db.addConflict(edited.id, existing.item, "local")
                toSave = r.item
            }
            put(db, toSave, existing)
        }
        afterChange(context)
    }

    /** 以目前最新的版本為基礎修改，適合「打勾」「釘選」這種單一動作。 */
    fun update(context: Context, ids: Collection<String>, transform: (Item) -> Item) =
        background { updateNow(context, ids, transform) }

    fun update(context: Context, id: String, transform: (Item) -> Item) = update(context, listOf(id), transform)

    fun updateNow(context: Context, ids: Collection<String>, transform: (Item) -> Item) {
        val db = Db.get(context)
        db.transaction {
            ids.forEach { id ->
                val existing = db.get(id) ?: return@forEach
                val changed = transform(existing.item)
                if (changed != existing.item) put(db, changed, existing)
            }
        }
        afterChange(context)
    }

    private fun put(db: Db, item: Item, existing: Db.Row?) {
        val stamp = nextStamp(existing?.item?.updatedAt)
        db.put(
            item.copy(
                updatedAt = stamp,
                createdAt = item.createdAt.ifBlank { existing?.item?.createdAt?.ifBlank { null } ?: stamp },
                source = if (existing == null) "app" else item.source.ifBlank { "app" },
            ),
            dirty = true, base = existing?.base,
        )
    }

    /**
     * updated_at 只到秒。一秒內改兩次的話，兩個版本時間相同，
     * 同步會誤以為第二次已經上傳過；所以保證每次修改都比前一版晚。
     */
    internal fun nextStamp(previous: String?): String {
        val now = Times.now()
        val prev = Times.parse(previous) ?: return Times.format(now)
        return Times.format(if (now.isAfter(prev)) now else prev.plusSeconds(1))
    }

    /** 刪除只設 deleted=TRUE，不真的刪列。 */
    fun delete(context: Context, ids: Collection<String>) = update(context, ids) { it.copy(deleted = true, pinned = false) }

    fun delete(context: Context, item: Item) = delete(context, listOf(item.id))

    fun restoreFromTrash(context: Context, item: Item) = update(context, item.id) { it.copy(deleted = false) }

    /** 復原（Undo）：把內容改回指定的版本，當成一次新的修改。 */
    fun revertTo(context: Context, versions: List<Item>) {
        val byId = versions.associateBy { it.id }
        update(context, byId.keys) { byId.getValue(it.id) }
    }

    fun toggleDone(context: Context, item: Item) = background { toggleDoneNow(context, item.id) }

    /** 打勾。重複任務會推到下一次；鬧鐘則是開／關。 */
    fun toggleDoneNow(context: Context, id: String, now: ZonedDateTime = Times.now()) = updateNow(context, listOf(id)) {
        when {
            it.done -> if (it.type == Item.TYPE_ALARM) wakeAlarm(it, now) else it.copy(done = false)
            it.type == Item.TYPE_TASK -> Recurrence.complete(it, now)
            else -> it.copy(done = true)
        }
    }

    /** 重新打開鬧鐘：單次鬧鐘的時間已經過了，就排到下一個同樣的鐘點。 */
    fun wakeAlarm(item: Item, now: ZonedDateTime): Item {
        val at = item.remind ?: return item.copy(done = false)
        if (item.repeat.isNotBlank() || at.isAfter(now)) return item.copy(done = false)
        var t = now.toLocalDate().atTime(at.toLocalTime()).atZone(Times.zone)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return item.copy(done = false, remindAt = Times.format(t))
    }

    // ---------- 衝突 ----------

    /** 把衝突紀錄裡被蓋掉的版本拿回來，當成一次新的修改。 */
    fun restoreConflict(context: Context, c: Db.Conflict) = background {
        val db = Db.get(context)
        db.transaction {
            put(db, c.lost, db.get(c.itemId))
            db.deleteConflict(c.id)
        }
        afterChange(context)
    }

    fun dismissConflict(context: Context, c: Db.Conflict) = background {
        Db.get(context).deleteConflict(c.id)
        reload(context)
    }

    // ---------- 匯入 ----------

    /** 匯入備份：手機上沒有的就新增，兩邊都有的留較新的版本。回傳實際寫入的筆數。 */
    fun importNow(context: Context, incoming: List<Item>): Int {
        val db = Db.get(context)
        var n = 0
        db.transaction {
            incoming.filter { it.id.isNotBlank() }.forEach { item ->
                val existing = db.get(item.id)
                val newer = existing == null || (Times.parse(item.updatedAt)?.isAfter(Times.parse(existing.item.updatedAt) ?: return@forEach) == true)
                if (newer) {
                    db.put(item.copy(updatedAt = item.updatedAt.ifBlank { Times.nowIso() }), dirty = true, base = existing?.base)
                    n++
                }
            }
        }
        afterChange(context)
        return n
    }

    /** 本機或同步造成資料變動後要做的事 */
    fun afterChange(context: Context, requestSync: Boolean = true) {
        reload(context)
        ReminderScheduler.rescheduleAll(context)
        PinNotifier.refresh(context)
        TodayWidget.refresh(context)
        if (requestSync) SyncScheduler.requestSync(context)
    }
}
