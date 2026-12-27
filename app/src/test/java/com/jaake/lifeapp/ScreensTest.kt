package com.jaake.lifeapp

import android.app.Application
import android.content.Context
import android.widget.FrameLayout
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.reminder.Ringing
import com.jaake.lifeapp.sync.SyncEngine
import com.jaake.lifeapp.ui.AlarmScreen
import com.jaake.lifeapp.ui.AppActions
import com.jaake.lifeapp.ui.CalMode
import com.jaake.lifeapp.ui.CalendarScreen
import com.jaake.lifeapp.ui.EditorScreen
import com.jaake.lifeapp.ui.FeedScreen
import com.jaake.lifeapp.ui.ItemMenuSheet
import com.jaake.lifeapp.ui.LifeApp
import com.jaake.lifeapp.ui.NotesScreen
import com.jaake.lifeapp.ui.Onboarding
import com.jaake.lifeapp.ui.QuickAddContent
import com.jaake.lifeapp.ui.RepeatContent
import com.jaake.lifeapp.ui.Routes
import com.jaake.lifeapp.ui.SearchScreen
import com.jaake.lifeapp.ui.SettingsRoute
import com.jaake.lifeapp.ui.theme.LifeTheme
import com.jaake.lifeapp.widget.TodayWidget
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * 每個畫面用真實感的資料畫一次，畫不出來就失敗。
 * 要看圖：./gradlew testDebugUnitTest --tests '*ScreensTest*' -Pscreenshots，圖在 app/build/screenshots
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rTW-w393dp-h852dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.now(Times.zone)
    private val now: ZonedDateTime = today.atTime(14, 20).atZone(Times.zone)

    @Before fun setUp() {
        AppPrefs.update(ctx) { AppPrefs(onboarded = true) }
    }


    private fun iso(day: Long, h: Int, m: Int = 0) = Times.format(today.plusDays(day).atTime(h, m).atZone(Times.zone))

    private val items: List<Item> = listOf(
        Item("e1", Item.TYPE_EVENT, "產品設計週會", "帶上季的數據", "工作", iso(0, 10), iso(0, 11), remindAt = iso(0, 9, 50), repeat = "FREQ=WEEKLY"),
        Item("e2", Item.TYPE_EVENT, "和小雯吃晚餐", "信義區，訂位 4 人", "朋友", iso(0, 18, 30), iso(0, 20, 30), remindAt = iso(0, 17, 30)),
        Item("e3", Item.TYPE_EVENT, "看牙醫", tags = "健康", startAt = iso(1, 15, 30), endAt = iso(1, 16, 30), remindAt = iso(1, 15, 20)),
        Item("e4", Item.TYPE_EVENT, "東京旅行", tags = "旅行", startAt = iso(12, 0), endAt = iso(16, 23, 59), allDay = true, pinned = true),
        Item("e5", Item.TYPE_EVENT, "媽媽生日", startAt = iso(5, 0), allDay = true, repeat = "FREQ=YEARLY", pinned = true),
        Item("e6", Item.TYPE_EVENT, "跟客戶視訊", tags = "工作", startAt = iso(0, 10, 30), endAt = iso(0, 11, 30)),
        Item("t0", Item.TYPE_TASK, "回覆房東的訊息", startAt = iso(-1, 20)),
        Item("t1", Item.TYPE_TASK, "繳電話費", tags = "帳單", startAt = iso(0, 17), remindAt = iso(0, 17)),
        Item("t2", Item.TYPE_TASK, "倒垃圾", tags = "家事", startAt = iso(0, 21), remindAt = iso(0, 21), repeat = "FREQ=WEEKLY;BYDAY=" + listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")[today.dayOfWeek.value - 1] + ",WE"),
        Item("t3", Item.TYPE_TASK, "準備簡報", "- [x] 大綱\n- [ ] 圖表\n- [ ] 練習一次", "工作", iso(2, 0), allDay = true),
        Item("t4", Item.TYPE_TASK, "換機車機油"),
        Item("t5", Item.TYPE_TASK, "寄出退貨包裹", done = true, startAt = iso(0, 9)),
        Item("a1", Item.TYPE_ALARM, "起床", remindAt = iso(0, 7, 10), repeat = "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"),
        Item("a2", Item.TYPE_ALARM, "趕高鐵", remindAt = iso(-3, 5, 40)),
        Item("n1", Item.TYPE_NOTE, "Wi-Fi 與門禁", "客房 Wi-Fi：guest-5F\n大門密碼每月更換，問管理室", "家", pinned = true, color = "lemon"),
        Item("n2", Item.TYPE_NOTE, "週末採買", "- [ ] 牛奶\n- [ ] 雞蛋\n- [ ] 洗衣精\n- [x] 咖啡豆\n- [x] 衛生紙", "家事", color = "mint"),
        Item("n3", Item.TYPE_NOTE, "東京想去的地方", "清澄白河的咖啡店、藏前文具、代官山書店。第三天下午留給上野，晚上再看要不要去澀谷。", "旅行", color = "sky"),
        Item("n4", Item.TYPE_NOTE, "", "「把複雜的事拆成今天做得到的一小步。」"),
        Item("n5", Item.TYPE_NOTE, "讀書筆記", "第三章：習慣要跟著既有的動作後面，例如刷牙後做兩個伏地挺身。", "閱讀", color = "lilac"),
        Item("n6", Item.TYPE_NOTE, "公司停車位", "B2-117"),
    ).mapIndexed { i, x -> x.copy(updatedAt = Times.format(now.minusMinutes(i * 97L)), createdAt = iso(-9, 9)) }

    private fun deal(id: String, brand: String, title: String, price: String, from: Long?, to: Long?, source: String, seen: Long) = FeedEntry(
        id, "deal", "deal|$id", title, brand, price = price, url = "https://example.com/$id", sourceName = source, firstSeen = iso(seen, 10, 17),
        dealStart = from?.let { "${today.plusDays(it)}" }.orEmpty(), dealEnd = to?.let { "${today.plusDays(it)}" }.orEmpty(),
    )
    private val deals = listOf(
        deal("f1", "三商巧福", "三商巧福限時降價！半筋半肉牛肉麵 139 元，連賣 6 天", "119元、139元", 1, 6, "聯合新聞網", 0),
        deal("f2", "八方雲集", "八方雲集鍋貼 10 顆 55 元，指定門市外帶限定", "55元", -2, 2, "食尚玩家", -3),
        deal("f3", "路易莎", "路易莎會員日拿鐵買一送一，數量有限售完為止", "", null, null, "自由時報", -1),
        deal("f4", "三商巧福", "三商巧福週年慶套餐優惠", "99元", -20, -13, "聯合新聞網", -21),
    )
    private val dealEvent = Item("d1", Item.TYPE_EVENT, "三商巧福 特價 119元、139元", "", "特價", iso(1, 0), iso(7, 0), allDay = true, remindAt = iso(1, 9), feedId = "f1", updatedAt = iso(0, 10))

    private val noop = object : AppActions {
        override fun open(item: Item) {}
        override fun menu(item: Item) {}
        override fun toggleDone(item: Item) {}
        override fun setAlarm(item: Item, on: Boolean) {}
        override fun delete(items: List<Item>) {}
        override fun postpone(items: List<Item>, to: LocalDate) {}
        override fun update(item: Item, message: String?, transform: (Item) -> Item) {}
        override fun create(item: Item) {}
        override fun quickAdd(type: String, date: LocalDate?) {}
        override fun go(route: String) {}
        override fun share(item: Item) {}
        override fun muteFeed(f: FeedEntry, scope: String) {}
        override fun feedToCalendar(f: FeedEntry) {}
    }

    private fun shot(name: String, dark: Boolean = false, palette: String = "pine", content: @Composable () -> Unit) {
        rule.setContent { LifeTheme(palette, dark) { Surface(color = MaterialTheme.colorScheme.surface) { content() } } }
        rule.waitForIdle()
        if (System.getProperty("lifeapp.screenshots") == "true") {
            System.setProperty("roborazzi.test.record", "true")
            rule.onRoot().captureRoboImage("build/screenshots/$name.png")
        } else assertTrue(rule.onAllNodes(isRoot()).fetchSemanticsNodes().isNotEmpty()) // 底部面板是另一個根節點
    }

    /** 整個 APP：上方列、分頁、底部導覽都在 */
    private fun app(name: String, tab: Int, dark: Boolean = false, palette: String = "pine", items: List<Item> = this.items) {
        AppPrefs.update(ctx) { it.copy(startTab = tab) }
        val db = Db.get(ctx)
        db.all().forEach { db.delete(it.item.id) }
        items.forEach { db.put(it, false, it.updatedAt) }
        Repo.reload(ctx)
        shot(name, dark, palette) { LifeApp() }
    }

    @Test fun today_light() = app("01-today", 0)
    @Test fun today_dark() = app("02-today-dark", 0, dark = true)
    @Test fun notes_grid() = app("03-notes", 1)
    @Test fun todo() = app("04-todo", 2)
    @Test fun calendar() = app("05-calendar", 3)
    @Test fun calendar_dark() = app("06-calendar-dark", 3, dark = true, palette = "ocean")
    @Test fun calendar_titles() { AppPrefs.update(ctx) { it.copy(monthStyle = MonthStyle.TITLES, sundayFirst = true) }; app("07-calendar-titles", 3, palette = "persimmon") }

    @Test fun week() = shot("08-week") { CalendarScreen(items, now, today, {}, noop, CalMode.WEEK) }
    @Test fun day() = shot("09-day") { CalendarScreen(items, now, today, {}, noop, CalMode.DAY) }
    @Test fun notes_list() { AppPrefs.update(ctx) { it.copy(noteLayout = NoteLayout.LIST) }; shot("10-notes-list", palette = "wisteria") { NotesScreen(items, noop) } }
    @Test fun notes_compact() { AppPrefs.update(ctx) { it.copy(noteLayout = NoteLayout.COMPACT) }; shot("11-notes-compact", palette = "ink") { NotesScreen(items, noop) } }
    @Test fun notes_dark() = shot("12-notes-dark", true, "matcha") { NotesScreen(items, noop) }

    private fun editor(id: String, name: String, dark: Boolean = false) =
        shot(name, dark) { EditorScreen(items.first { it.id == id }, listOf("工作", "家事", "健康", "旅行"), {}, {}, {}, {}) }

    @Test fun editor_event() = editor("e2", "13-editor-event")
    @Test fun editor_note() = editor("n2", "14-editor-checklist")
    @Test fun editor_task_dark() = editor("t2", "15-editor-task-dark", true)

    @Test fun quick_add() = shot("16-quick-add") { QuickAddContent(Item.TYPE_TASK, null, false, {}, {}, "每週一三 早上8點 倒垃圾 #家事") }
    @Test fun quick_add_empty() = shot("17-quick-add-empty") { QuickAddContent(Item.TYPE_TASK, null, false, {}, {}) }
    @Test fun repeat() = shot("18-repeat") { RepeatContent("FREQ=MONTHLY;BYDAY=2TU", LocalDate.of(2026, 12, 8)) {} }
    @Test fun menu() = shot("19-menu") { ItemMenuSheet(items.first { it.id == "n2" }, noop) {} }
    @Test fun search() = shot("20-search") { SearchScreen(items, noop, {}, "旅行") }

    @Test fun alarm() = shot("21-alarm") { AlarmScreen(listOf(Ringing("a", "起床", "今天要帶傘", 0)), 10, false, {}, {}) }
    @Test fun alarm_dark() = shot("22-alarm-dark", true) { AlarmScreen(listOf(Ringing("a", "起床", "", 0), Ringing("b", "吃藥", "", 0)), 15, false, {}, {}) }

    @Test fun onboarding_1() = shot("23-welcome") { Onboarding(0) {} }
    @Test fun onboarding_2() = shot("24-pick-style") { Onboarding(1) {} }
    @Test fun onboarding_3() = shot("25-permissions") { Onboarding(2) {} }

    private fun settings(route: String, name: String, dark: Boolean = false) = shot(name, dark) { SettingsRoute(route, noop, {}) {} }
    @Test fun settings_home() = settings(Routes.SETTINGS, "26-settings")
    @Test fun settings_appearance() = settings(Routes.APPEARANCE, "27-appearance")
    @Test fun settings_sync() = settings(Routes.SYNC, "28-sync")
    @Test fun settings_reminders() = settings(Routes.REMINDERS, "29-reminders", true)
    @Test fun settings_backup() = settings(Routes.BACKUP, "30-backup")
    @Test fun settings_logs() = settings(Routes.LOGS, "31-logs")

    @Test fun deals_light() { Db.get(ctx).replaceFeedAndMutes(deals, emptyList()); app("36-deals", 4, items = items + dealEvent) }
    @Test fun deals_dark() = shot("37-deals-dark", true) { FeedScreen(deals, emptyList(), items + dealEvent, today, noop) }
    @Test fun deals_not_connected() = shot("38-deals-empty") { FeedScreen(emptyList(), emptyList(), items, today, noop) }
    @Test fun calendar_with_deal() = shot("39-calendar-deal") { CalendarScreen(items + dealEvent, now, today.plusDays(1), {}, noop, CalMode.MONTH) }
    @Test fun muted_list() {
        Db.get(ctx).replaceFeedAndMutes(deals, listOf(Mute("m1", Mute.SCOPE_BRAND, "三商巧福"), Mute("m2", Mute.SCOPE_EVENT, "deal|f3")))
        Repo.reload(ctx)
        settings(Routes.MUTES, "40-mutes")
    }
    @Test @Config(qualifiers = "zh-rTW-w320dp-h568dp-mdpi", fontScale = 1.5f) fun deals_small_big_text() { Db.get(ctx).replaceFeedAndMutes(deals, emptyList()); app("41-deals-small", 4) }

    @Test fun empty_app() { SyncEngine.loadStatus(ctx); shot("32-empty-notes") { NotesScreen(emptyList(), noop) } }

    @Test fun widget() = shot("33-widget") {
        AndroidView({ c -> FrameLayout(c).apply { addView(TodayWidget.build(c, items).apply(c, this)) } }, Modifier.padding(20.dp))
    }

    @Test @Config(qualifiers = "zh-rTW-w320dp-h568dp-mdpi", fontScale = 1.5f) fun small_phone_big_text() = app("34-small-big-text", 0)
    @Test @Config(qualifiers = "zh-rTW-w320dp-h568dp-mdpi", fontScale = 1.5f) fun small_editor() = editor("e2", "35-small-editor")
}
