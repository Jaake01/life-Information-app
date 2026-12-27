package com.jaake.lifeapp.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/**
 * 手機本機的完整資料庫。放在 device-protected storage，
 * 重開機後還沒解鎖時也能讀到提醒並重排鬧鐘。
 *
 * items：每筆資料一列，內容以 JSON 存；dirty=1 代表本機改過還沒同步；
 *        base 是上次從試算表看到的 updated_at，用來判斷衝突。
 * conflicts：被蓋掉的舊版本，可以手動還原。
 * feed、mutes：試算表上資訊卡片與沒興趣清單的副本（第 2 階段），每次同步整份換掉。
 * outbox：還沒送出的「沒興趣」請求（離線時按的，有網路再送）。
 */
class Db private constructor(context: Context) :
    SQLiteOpenHelper(context.createDeviceProtectedStorageContext(), "life.db", null, 2) {

    data class Row(val item: Item, val dirty: Boolean, val base: String?)

    data class Conflict(
        val id: Long,
        val itemId: String,
        val lost: Item,
        val winner: String, // local = 本機版本贏、試算表舊版被蓋掉；server = 試算表版本贏、本機修改被蓋掉
        val recordedAt: String,
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE items (id TEXT PRIMARY KEY, json TEXT NOT NULL, dirty INTEGER NOT NULL DEFAULT 0, base TEXT)")
        db.execSQL(
            "CREATE TABLE conflicts (id INTEGER PRIMARY KEY AUTOINCREMENT, item_id TEXT NOT NULL, " +
                "lost_json TEXT NOT NULL, winner TEXT NOT NULL, recorded_at TEXT NOT NULL)"
        )
        createV2(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createV2(db)
    }

    private fun createV2(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS feed (id TEXT PRIMARY KEY, json TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS mutes (id TEXT PRIMARY KEY, json TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS outbox (id TEXT PRIMARY KEY, json TEXT NOT NULL)")
    }

    // ---------- feed / mutes（試算表副本） ----------

    fun feed(): List<FeedEntry> = jsonRows("feed").map { FeedEntry.fromJson(it) }

    /** 目前有效的沒興趣清單：試算表上的，再套用還沒送出的請求 */
    fun mutes(): List<Mute> {
        var list = jsonRows("mutes").map { Mute.fromJson(it) }
        outbox().forEach { o ->
            val m = Mute.fromJson(o)
            list = list.filterNot { it.scope == m.scope && it.value == m.value } + if (o.optString("action") == "unmute") emptyList() else listOf(m)
        }
        return list
    }

    fun replaceFeedAndMutes(feed: List<FeedEntry>, mutes: List<Mute>) = transaction {
        val w = writableDatabase
        w.delete("feed", null, null)
        feed.forEach { putJson(w, "feed", it.id, it.toJson()) }
        w.delete("mutes", null, null)
        mutes.forEach { putJson(w, "mutes", it.id, it.toJson()) }
    }

    // ---------- outbox（待送出的沒興趣／恢復請求） ----------

    /** 每筆是一個請求：action（mute／unmute，沒寫是 mute）、id、scope、value、feed_id。依加入順序。 */
    fun outbox(): List<JSONObject> = jsonRows("outbox")

    fun addOutbox(id: String, json: JSONObject) = putJson(writableDatabase, "outbox", id, json)

    fun removeOutbox(id: String) {
        writableDatabase.delete("outbox", "id = ?", arrayOf(id))
    }

    /** 已經送到試算表：從待送清單移除，並先更新本機副本，不用等下一次拉取 */
    fun outboxSent(o: JSONObject) = transaction {
        val m = Mute.fromJson(o)
        val w = writableDatabase
        jsonRows("mutes").map { Mute.fromJson(it) }.filter { it.scope == m.scope && it.value == m.value }
            .forEach { w.delete("mutes", "id = ?", arrayOf(it.id)) }
        if (o.optString("action") != "unmute") putJson(w, "mutes", m.id, m.toJson())
        removeOutbox(m.id)
    }

    private fun putJson(db: SQLiteDatabase, table: String, id: String, json: JSONObject) {
        val v = ContentValues().apply {
            put("id", id)
            put("json", json.toString())
        }
        db.insertWithOnConflict(table, null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun jsonRows(table: String): List<JSONObject> =
        readableDatabase.rawQuery("SELECT json FROM $table ORDER BY rowid", null).use { c ->
            buildList { while (c.moveToNext()) add(JSONObject(c.getString(0))) }
        }

    /** 手機裝過較新的測試版再裝回來時，多出來的資料表留著就好；預設行為是直接當掉 */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /**
     * 「先讀再寫」的動作都包在這裡：畫面儲存和背景同步在不同執行緒，
     * 沒有鎖的話，同步剛讀完、使用者剛好存檔，就會被同步寫回的舊資料蓋掉。
     */
    fun <T> transaction(block: () -> T): T = synchronized(this) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val r = block()
            db.setTransactionSuccessful()
            r
        } finally {
            db.endTransaction()
        }
    }

    fun all(): List<Row> = readableDatabase.rawQuery("SELECT json, dirty, base FROM items", null).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(Row(Item.fromJson(JSONObject(c.getString(0))), c.getInt(1) == 1, if (c.isNull(2)) null else c.getString(2)))
            }
        }
    }

    fun get(id: String): Row? =
        readableDatabase.rawQuery("SELECT json, dirty, base FROM items WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) Row(Item.fromJson(JSONObject(c.getString(0))), c.getInt(1) == 1, if (c.isNull(2)) null else c.getString(2))
            else null
        }

    fun put(item: Item, dirty: Boolean, base: String?) {
        val v = ContentValues().apply {
            put("id", item.id)
            put("json", item.toJson().toString())
            put("dirty", if (dirty) 1 else 0)
            if (base == null) putNull("base") else put("base", base)
        }
        writableDatabase.insertWithOnConflict("items", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun delete(id: String) {
        writableDatabase.delete("items", "id = ?", arrayOf(id))
    }

    fun addConflict(itemId: String, lost: Item, winner: String) {
        val v = ContentValues().apply {
            put("item_id", itemId)
            put("lost_json", lost.toJson().toString())
            put("winner", winner)
            put("recorded_at", Times.nowIso())
        }
        writableDatabase.insert("conflicts", null, v)
    }

    fun conflicts(): List<Conflict> =
        readableDatabase.rawQuery("SELECT id, item_id, lost_json, winner, recorded_at FROM conflicts ORDER BY id DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Conflict(c.getLong(0), c.getString(1), Item.fromJson(JSONObject(c.getString(2))), c.getString(3), c.getString(4)))
                }
            }
        }

    fun deleteConflict(id: Long) {
        writableDatabase.delete("conflicts", "id = ?", arrayOf(id.toString()))
    }

    companion object {
        /** 測試用：關掉目前的連線，下次 get 重新開檔 */
        internal fun resetForTest() = synchronized(this) { instance?.close(); instance = null }

        @Volatile private var instance: Db? = null
        fun get(context: Context): Db =
            instance ?: synchronized(this) { instance ?: Db(context.applicationContext).also { instance = it } }
    }
}
