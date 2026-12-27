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
import com.jaake.lifeapp.data.Item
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
                if (req.getString("action") == "push") res.put("results", push(req.getJSONArray("rows")))
                else {
                    pullOverride?.let { return MockResponse().setBody(it) }
                    res.put("rows", JSONArray(sheet.values.map { JSONObject(it.toString()) }))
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
        Db.get(ctx).writableDatabase.version = 2
        Db.resetForTest()
        assertEquals("舊資料", row("1")!!.item.title)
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
