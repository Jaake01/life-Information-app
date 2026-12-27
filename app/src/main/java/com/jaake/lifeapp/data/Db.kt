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
 */
class Db private constructor(context: Context) :
    SQLiteOpenHelper(context.createDeviceProtectedStorageContext(), "life.db", null, 1) {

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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** 手機裝過較新的測試版（例如第 2 階段）再裝回來時，多出來的資料表留著就好；預設行為是直接當掉 */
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
