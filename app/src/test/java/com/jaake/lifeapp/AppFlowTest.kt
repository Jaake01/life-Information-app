package com.jaake.lifeapp

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.jaake.lifeapp.data.Backup
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.FeedActions
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.reminder.ReminderNotifier
import com.jaake.lifeapp.reminder.ReminderReceiver
import com.jaake.lifeapp.reminder.ReminderScheduler
import com.jaake.lifeapp.sync.ApiClient
import com.jaake.lifeapp.sync.ApiConfig
import com.jaake.lifeapp.sync.SyncEngine
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZonedDateTime

/** 儲存、排提醒、同步串起來的測試；伺服器用本機假的，規則和 Api.gs 相同。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppFlowTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val sheet = LinkedHashMap<String, JSONObject>()
    private var beforeReply: (String) -> Unit = {}
    private var pullOverride: String? = null
    /** null＝Apps Script 還是舊版，沒有特價功能 */
    private var feed: List<FeedEntry>? = null
    private val mutes = LinkedHashMap<String, JSONObject>()
    private val actions = ArrayList<String>()

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx)
        Db.resetForTest()
        ctx.createDeviceProtectedStorageContext().deleteDatabase("life.db")
        Store.prefs(ctx).edit().clear().commit()
        ApiConfig.save(ctx, "", "")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val req = JSONObject(request.body.readUtf8())
                val res = JSONObject().put("ok", true)
                val action = req.getString("action")
                actions += action
                if (action == "mute" || action == "unmute") {
                    if (feed == null) return MockResponse().setBody("""{"ok":false,"error":"不認得的 action：$action"}""")
                    if (action == "mute") mutes[req.getString("id")] = req
                    else mutes.values.removeAll { it.getString("scope") == req.getString("scope") && it.getString("value") == req.getString("value") }
                } else if (action == "push") res.put("results", push(req.getJSONArray("rows")))
                else {
                    pullOverride?.let { return MockResponse().setBody(it) }
                    res.put("rows", JSONArray(sheet.values.map { JSONObject(it.toString()) }))
                    feed?.let { f -> res.put("feed", JSONArray(f.map { it.toJson() })).put("mutes", JSONArray(mutes.values.toList())) }
                }
                beforeReply(req.getString("action"))
                return MockResponse().setBody(res.toString())
            }
        }
        server.start()
    }

    @After fun tearDown() { server.shutdown() }

    private fun connect() = ApiConfig.save(ctx, server.url("/exec").toString(), "k")

    private fun push(rows: JSONArray) = JSONArray((0 until rows.length()).map { i ->
        val row = rows.getJSONObject(i).getJSONObject("row")
        val base = rows.getJSONObject(i).optString("base_updated_at")
        val id = row.getString("id")
        val cur = sheet[id]
        val r = JSONObject().put("id", id)
        when {
            cur == null -> { sheet[id] = row; r.put("status", "inserted") }
            cur.getString("updated_at") == row.getString("updated_at") -> r.put("status", "updated")
            cur.getString("updated_at") == base -> { sheet[id] = row; r.put("status", "updated") }
            Times.parse(row.getString("updated_at"))!!.isAfter(Times.parse(cur.getString("updated_at"))) -> { sheet[id] = row; r.put("status", "updated").put("overwritten", cur) }
            else -> r.put("status", "rejected").put("server", cur)
        }
    })

    private fun row(id: String) = Db.get(ctx).get(id)
    private fun editSheet(id: String, change: (Item) -> Item) { sheet[id] = change(Item.fromJson(sheet.getValue(id))).toJson() }
    private fun alarms() = shadowOf(ctx.getSystemService(AlarmManager::class.java)).scheduledAlarms
    private fun notifications() = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications
    private fun title(n: android.app.Notification) = n.extras.getString("android.title")
    private fun inFuture(min: Long): ZonedDateTime = Times.now().plusMinutes(min)

    // ---------- 儲存 ----------

    @Test fun two_edits_in_one_second_get_different_versions() {
        Repo.saveNow(ctx, Item("1", title = "a"))
        val first = row("1")!!.item.updatedAt
        Repo.saveNow(ctx, row("1")!!.item.copy(title = "b"))
        assertTrue(Times.parse(row("1")!!.item.updatedAt)!!.isAfter(Times.parse(first)))
    }

    @Test fun editing_while_synced_change_arrives_keeps_both() {
        connect()
        Repo.saveNow(ctx, Item("1", Item.TYPE_EVENT, "會議", startAt = "2027-01-01T09:00:00+08:00"))
        SyncEngine.sync(ctx)
        val opened = row("1")!!.item // 使用者打開編輯畫面
        editSheet("1") { it.copy(startAt = "2027-01-01T10:00:00+08:00", updatedAt = Times.format(inFuture(1))) } // Claude 改了時間
        SyncEngine.sync(ctx)
        Repo.saveNow(ctx, opened.copy(title = "週會"), opened)
        SyncEngine.sync(ctx)
        val s = Item.fromJson(sheet.getValue("1"))
        assertEquals("週會", s.title)
        assertEquals("2027-01-01T10:00:00+08:00", s.startAt)
    }

    @Test fun repeating_task_checked_off_stays_open() {
        Repo.saveNow(ctx, Item("1", Item.TYPE_TASK, "吃藥", startAt = Times.format(inFuture(-60)), repeat = "FREQ=DAILY"))
        Repo.toggleDoneNow(ctx, "1")
        assertFalse(row("1")!!.item.done)
        assertTrue(row("1")!!.item.start!!.isAfter(Times.now()))
    }

    @Test fun backup_round_trip_restores_missing_and_keeps_newer() {
        Repo.saveNow(ctx, Item("1", title = "舊", color = "mint"))
        Repo.saveNow(ctx, Item("2", title = "二"))
        val text = Backup.export(Db.get(ctx).all().map { it.item })
        Repo.saveNow(ctx, row("1")!!.item.copy(title = "新"))
        Db.get(ctx).delete("2")
        assertEquals(1, Repo.importNow(ctx, Backup.parse(text)))
        assertEquals("新", row("1")!!.item.title)
        assertEquals("二", row("2")!!.item.title)
        assertThrows(IllegalArgumentException::class.java) { Backup.parse("{}") }
    }

    @Test fun database_from_newer_build_still_opens() {
        Repo.saveNow(ctx, Item("1", title = "舊資料"))
        Db.get(ctx).writableDatabase.version = 99
        Db.resetForTest()
        assertEquals("舊資料", row("1")!!.item.title)
    }

    @Test fun upgrading_from_version_1_keeps_data() {
        val dir = ctx.createDeviceProtectedStorageContext()
        dir.openOrCreateDatabase("life.db", Context.MODE_PRIVATE, null).use {
            it.execSQL("CREATE TABLE items (id TEXT PRIMARY KEY, json TEXT NOT NULL, dirty INTEGER NOT NULL DEFAULT 0, base TEXT)")
            it.execSQL("CREATE TABLE conflicts (id INTEGER PRIMARY KEY AUTOINCREMENT, item_id TEXT NOT NULL, lost_json TEXT NOT NULL, winner TEXT NOT NULL, recorded_at TEXT NOT NULL)")
            it.execSQL("INSERT INTO items VALUES ('1', ?, 1, NULL)", arrayOf(Item("1", title = "0.1 版的資料").toJson().toString()))
            it.version = 1
        }
        assertEquals("0.1 版的資料", row("1")!!.item.title)
        assertTrue(row("1")!!.dirty)
        assertTrue(Db.get(ctx).feed().isEmpty() && Db.get(ctx).outbox().isEmpty())
    }

    // ---------- 特價 ----------

    private val today = Times.now().toLocalDate()
    private fun deal(id: String, brand: String = "三商巧福") = FeedEntry(id, "deal", "deal|$id", "半筋半肉 139 元", brand, price = "139元", url = "https://x", dealStart = "$today", dealEnd = "${today.plusDays(4)}", firstSeen = Times.nowIso())
    private fun dealItem(id: String, feedId: String, endInMin: Long = 5000) =
        Item(id, Item.TYPE_EVENT, "特價", startAt = Times.format(inFuture(-9000)), endAt = Times.format(inFuture(endInMin)), allDay = true, feedId = feedId, updatedAt = Times.nowIso())

    private fun syncDeals() {
        feed = listOf(deal("f1"), deal("f2"), deal("f3", "八方雲集"))
        listOf(dealItem("i1", "f1"), dealItem("i2", "f2", -100), dealItem("i3", "f3")).forEach { sheet[it.id] = it.toJson() }
        connect()
        SyncEngine.sync(ctx)
    }

    @Test fun muting_a_brand_offline_then_syncing() {
        syncDeals()
        assertEquals(3, Repo.feed.value.size)
        FeedActions.muteNow(ctx, Mute.SCOPE_BRAND, "三商巧福", "f1")
        // 還沒連網就有反應：行程拿掉（已結束的留著）、卡片隱藏、算進待同步
        assertTrue(row("i1")!!.item.deleted); assertFalse(row("i2")!!.item.deleted); assertFalse(row("i3")!!.item.deleted)
        assertEquals(1, Repo.feed.value.count { f -> Repo.mutes.value.none { it.matches(f) } })
        assertEquals(2, Repo.pending.value)
        actions.clear()
        SyncEngine.sync(ctx)
        assertEquals(listOf("push", "mute", "pull"), actions) // 行程先送，試算表才不會重複刪
        assertTrue(sheet.getValue("i1").getBoolean("deleted"))
        assertEquals("三商巧福", mutes.values.single().getString("value"))
        assertEquals(0, Repo.pending.value); assertEquals(1, Repo.mutes.value.size)
        assertTrue(Repo.conflicts.value.isEmpty())
    }

    @Test fun undoing_a_mute_restores_the_event() {
        syncDeals()
        val before = FeedActions.relatedItems(Repo.items.value, Repo.feed.value, Mute.SCOPE_EVENT, "deal|f1", "f1")
        assertEquals(listOf("i1"), before.map { it.id })
        FeedActions.muteNow(ctx, Mute.SCOPE_EVENT, "deal|f1", "f1")
        SyncEngine.sync(ctx) // 已經送到試算表才按復原
        assertEquals(1, mutes.size)
        FeedActions.unmuteNow(ctx, Mute.SCOPE_EVENT, "deal|f1", before)
        assertTrue(Repo.mutes.value.isEmpty()); assertFalse(row("i1")!!.item.deleted)
        SyncEngine.sync(ctx)
        assertTrue(mutes.isEmpty() && Repo.mutes.value.isEmpty())
        assertFalse(sheet.getValue("i1").getBoolean("deleted"))
    }

    @Test fun old_apps_script_does_not_block_sync_or_lose_the_mute() {
        syncDeals()
        feed = null
        FeedActions.muteNow(ctx, Mute.SCOPE_EVENT, "deal|f1", "f1")
        Repo.saveNow(ctx, Item("n", title = "記事"))
        SyncEngine.sync(ctx)
        assertTrue("n" in sheet)
        assertEquals(3, Repo.feed.value.size) // 舊版沒回 feed，手機上的留著
        assertEquals(1, Db.get(ctx).outbox().size)
        feed = listOf(deal("f1"))
        SyncEngine.sync(ctx)
        assertEquals(1, mutes.size); assertEquals(0, Repo.pending.value)
    }

    private val push = mapOf("feed_id" to "f9", "dedupe_key" to "deal|f9", "brand" to "三商巧福", "item_id" to "", "url" to "https://x", "title" to "🏷 三商巧福 特價 139元", "body" to "11/17–11/21｜半筋半肉 139 元")

    @Test fun deal_notification_shows_once_and_respects_mutes() {
        FeedNotifier.show(ctx, push)
        FeedNotifier.show(ctx, push)
        val n = notifications().single()
        assertEquals("三商巧福 特價 139元", title(n))
        assertEquals(listOf("沒興趣這則", "不再通知三商巧福", "加入行事曆"), n.actions.map { it.title.toString() })
        FeedActions.muteNow(ctx, Mute.SCOPE_BRAND, "三商巧福", "f9")
        FeedNotifier.show(ctx, push + ("feed_id" to "f10"))
        assertEquals(1, notifications().size)
    }

    @Test fun deal_event_shows_the_real_last_day() {
        val e = FeedActions.calendarItemFor(emptyList(), deal("x"), today)
        assertEquals(today.plusDays(4), e.lastDay!!.toLocalDate())
        assertEquals(today, Item("1", startAt = "${today}T00:00:00+08:00", endAt = "${today}T23:59:59+08:00").lastDay!!.toLocalDate())
    }

    @Test fun feed_status_text() {
        val f = deal("x")
        assertEquals("今天開始", f.status(today)); assertEquals("剩 2 天", f.status(today.plusDays(2)))
        assertEquals("最後一天", f.status(today.plusDays(4))); assertEquals("已結束", f.status(today.plusDays(5)))
        assertEquals("明天開始", f.status(today.minusDays(1))); assertEquals("3 天後開始", f.status(today.minusDays(3)))
        val open = f.copy(dealEnd = "")
        assertEquals("進行中", open.status(today.plusDays(7))); assertTrue(open.isOver(today.plusDays(8)))
        assertEquals("日期未定", f.copy(dealStart = "", dealEnd = "").status(today))
    }

    // ---------- 提醒 ----------

    @Test fun no_more_than_100_alarms() {
        val db = Db.get(ctx)
        repeat(600) { db.put(Item("$it", Item.TYPE_TASK, "t", remindAt = Times.format(inFuture(10L + it))), true, null) }
        ReminderScheduler.rescheduleAll(ctx)
        assertEquals(100, alarms().size)
    }

    @Test fun missed_while_phone_was_off_is_reported_once_after_boot() {
        val at = inFuture(-30)
        Db.get(ctx).put(Item("1", Item.TYPE_ALARM, "起床", remindAt = Times.format(at)), true, null)
        Store.putLongMap(ctx, "alarms", mapOf("1" to at.toInstant().toEpochMilli()))
        ReminderScheduler.rescheduleAll(ctx, afterBoot = true)
        assertEquals(listOf("起床"), notifications().map(::title))
        ctx.getSystemService(NotificationManager::class.java).cancelAll()
        ReminderScheduler.rescheduleAll(ctx, afterBoot = true)
        assertTrue(notifications().isEmpty())
    }

    @Test fun alarm_about_to_fire_is_not_cancelled_by_reschedule() {
        val at = Times.now().minusSeconds(1)
        Db.get(ctx).put(Item("1", Item.TYPE_ALARM, "起床", remindAt = Times.format(at)), true, null)
        Store.putLongMap(ctx, "alarms", mapOf("1" to at.toInstant().toEpochMilli()))
        ReminderScheduler.rescheduleAll(ctx)
        assertTrue(notifications().isEmpty())
        assertEquals(setOf("1"), Store.longMap(ctx, "alarms").keys)
    }

    @Test fun fire_snooze_and_fire_again() {
        val at = inFuture(0)
        Db.get(ctx).put(Item("1", Item.TYPE_ALARM, "起床", remindAt = Times.format(at)), true, null)
        val intent = Intent(ctx, ReminderReceiver::class.java).setData(Uri.parse("lifeapp://remind/1")).putExtra(ReminderScheduler.EXTRA_ID, "1")
        ReminderReceiver().onReceive(ctx, intent)
        assertEquals(1, ReminderNotifier.ringing.value.size)
        val n = notifications().single()
        assertEquals(listOf("停止", "10 分鐘後再提醒"), n.actions.map { it.title.toString() })
        ReminderNotifier.dismiss(ctx, "1")
        assertTrue(ReminderNotifier.ringing.value.isEmpty())
        ReminderScheduler.snooze(ctx, "1", 5)
        val wait = alarms().single().triggerAtTime - System.currentTimeMillis()
        assertTrue("$wait", wait in 290_000L..300_000L)
        assertEquals(at, row("1")!!.item.remind) // 不改原本的時間
    }

    // ---------- 同步 ----------

    @Test fun offline_items_are_uploaded_and_conflict_is_kept() {
        repeat(3) { Repo.saveNow(ctx, Item("$it", title = "t$it")) }
        connect()
        SyncEngine.sync(ctx)
        assertEquals(3, sheet.size)
        assertEquals(0, Repo.pending.value)
        Repo.saveNow(ctx, row("0")!!.item.copy(title = "手機版"))
        editSheet("0") { it.copy(title = "試算表版", updatedAt = Times.format(inFuture(5))) }
        SyncEngine.sync(ctx)
        assertEquals("試算表版", row("0")!!.item.title)
        assertEquals("手機版", Repo.conflicts.value.single().lost.title)
    }

    @Test fun edit_made_during_push_is_not_lost() {
        Repo.saveNow(ctx, Item("1", title = "第一版"))
        connect()
        var once = true
        beforeReply = { if (it == "push" && once) { once = false; Repo.saveNow(ctx, row("1")!!.item.copy(title = "第二版")) } }
        SyncEngine.sync(ctx)
        assertEquals("第二版", row("1")!!.item.title)
        assertEquals("第二版", sheet.getValue("1").getString("title"))
    }

    @Test fun empty_or_broken_sheet_does_not_wipe_phone() {
        repeat(3) { Repo.saveNow(ctx, Item("$it", title = "t")) }
        connect()
        SyncEngine.sync(ctx)
        sheet.clear()
        SyncEngine.sync(ctx)
        assertEquals(3, Repo.items.value.size)
        assertTrue(SyncEngine.status.value.failed)
        pullOverride = """{"ok":true}"""
        assertThrows(ApiClient.RetryableException::class.java) { SyncEngine.sync(ctx) }
        assertEquals(3, Repo.items.value.size)
    }

    @Test fun row_removed_from_sheet_is_removed_from_phone() {
        repeat(3) { Repo.saveNow(ctx, Item("$it", title = "t")) }
        connect()
        SyncEngine.sync(ctx)
        sheet.remove("1")
        SyncEngine.sync(ctx)
        assertNull(row("1")); assertNotNull(row("2"))
    }

    @Test fun color_survives_when_sheet_has_no_color_column() {
        Repo.saveNow(ctx, Item("1", title = "t", color = "mint"))
        connect()
        SyncEngine.sync(ctx)
        sheet.values.forEach { it.remove("color") }
        editSheetRaw("1") { it.put("title", "改").put("updated_at", Times.format(inFuture(1))) }
        SyncEngine.sync(ctx)
        assertEquals("改", row("1")!!.item.title); assertEquals("mint", row("1")!!.item.color)
    }

    private fun editSheetRaw(id: String, f: (JSONObject) -> Unit) = f(sheet.getValue(id))

    @Test fun reminder_that_arrives_late_still_notifies() {
        connect()
        sheet["1"] = Item("1", Item.TYPE_TASK, "關火", remindAt = Times.format(inFuture(-2)), updatedAt = Times.nowIso()).toJson()
        SyncEngine.sync(ctx)
        SyncEngine.sync(ctx)
        assertEquals(listOf("關火"), notifications().map(::title))
    }

    @Test fun queued_request_already_covered_is_skipped() {
        connect()
        val before = System.currentTimeMillis() - 1000
        SyncEngine.sync(ctx)
        val n = server.requestCount
        SyncEngine.sync(ctx, requestedAt = before)
        assertEquals(n, server.requestCount)
    }
}
