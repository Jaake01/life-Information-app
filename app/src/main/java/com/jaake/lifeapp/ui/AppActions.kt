package com.jaake.lifeapp.ui

import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import java.time.LocalDate

/** 各畫面共用的動作。畫面只負責呼叫，怎麼存、怎麼顯示「復原」由 LifeApp 決定。 */
interface AppActions {
    fun open(item: Item)
    /** 長按：釘選、換色、分享、刪除…… */
    fun menu(item: Item)
    fun toggleDone(item: Item)
    fun setAlarm(item: Item, on: Boolean)
    fun delete(items: List<Item>)
    fun postpone(items: List<Item>, to: LocalDate)
    fun update(item: Item, message: String? = null, transform: (Item) -> Item)
    /** 打開編輯畫面新增一筆 */
    fun create(item: Item)
    fun quickAdd(type: String, date: LocalDate? = null)
    fun go(route: String)
    fun share(item: Item)
    /** 特價卡片：沒興趣（這則或整個品牌） */
    fun muteFeed(f: FeedEntry, scope: String)
    /** 特價卡片：打開已建好的行程，或用這則消息新增一筆 */
    fun feedToCalendar(f: FeedEntry)
}

object Routes {
    const val EDITOR = "editor"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val APPEARANCE = "settings/appearance"
    const val REMINDERS = "settings/reminders"
    const val SYNC = "settings/sync"
    const val CONFLICTS = "settings/conflicts"
    const val TRASH = "settings/trash"
    const val MUTES = "settings/mutes"
    const val BACKUP = "settings/backup"
    const val LOGS = "settings/logs"
}
