package com.jaake.lifeapp

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.sync.ApiConfig
import com.jaake.lifeapp.ui.LifeApp
import com.jaake.lifeapp.ui.theme.LifeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 照使用者的操作點一遍整個 APP */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rTW-w393dp-h852dp-xhdpi")
class InteractionTest {
    @get:Rule val rule = createComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx)
        ApiConfig.save(ctx, "", "")
        AppPrefs.update(ctx) { AppPrefs(onboarded = true) }
        MainActivity.launchRequest.value = null
        val db = Db.get(ctx)
        db.all().forEach { db.delete(it.item.id) }
        db.outbox().forEach { db.removeOutbox(it.getString("id")) }
        db.replaceFeedAndMutes(emptyList(), emptyList())
        Repo.reload(ctx)
    }

    private fun items() = Repo.items.value
    private fun waitFor(what: String, f: () -> Boolean) = rule.waitUntil(what, 5000, f)
    private fun waitText(t: String) = waitFor("看到「$t」") { rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty() }
    private fun start() = rule.setContent { LifeTheme("pine", false) { LifeApp() } }

    @Test fun add_by_sentence_then_check_off_and_undo() {
        start()
        rule.onNodeWithContentDescription("新增").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("明天下午3點 交報告 #工作")
        rule.onNodeWithText("新增").performClick()
        waitFor("存檔") { items().size == 1 }
        val it = items().single()
        assertEquals("交報告", it.title); assertEquals("工作", it.tags); assertEquals(15, it.start!!.hour)
        rule.onNodeWithText("待辦").performClick()
        waitText("交報告")
        rule.onNodeWithContentDescription("完成「交報告」").performClick()
        waitFor("完成") { items().single().done }
        waitText("復原")
        rule.onNodeWithText("復原").performClick()
        waitFor("復原") { !items().single().done }
    }

    private fun openDeals() {
        val d = Times.now().toLocalDate()
        val f = FeedEntry("f", "deal", "deal|f", "半筋半肉麵限時 139 元", "三商巧福", price = "139元", url = "https://x", dealStart = "$d", dealEnd = "${d.plusDays(4)}", firstSeen = Times.nowIso())
        Db.get(ctx).replaceFeedAndMutes(listOf(f), emptyList())
        Repo.saveNow(ctx, Item("d", Item.TYPE_EVENT, "三商巧福 特價", startAt = Times.format(Times.now()), allDay = true, feedId = "f"))
        AppPrefs.update(ctx) { it.copy(startTab = MainActivity.TAB_FEED) }
        start()
        waitText("半筋半肉麵限時 139 元")
    }

    @Test fun dismiss_a_deal_and_undo() {
        openDeals()
        rule.onNodeWithText("沒興趣").performClick()
        waitFor("卡片與行程消失") { rule.onAllNodesWithText("半筋半肉麵限時 139 元").fetchSemanticsNodes().isEmpty() && items().isEmpty() }
        rule.onNodeWithText("復原").performClick()
        waitText("半筋半肉麵限時 139 元")
        waitFor("行程回來") { items().size == 1 }
    }

    @Test fun block_a_brand_then_restore_in_settings() {
        openDeals()
        rule.onNodeWithText("不再通知這家").performClick()
        assertTrue(Repo.mutes.value.isEmpty()) // 先問過才封鎖
        rule.onNodeWithText("不再通知").performClick()
        waitFor("封鎖") { Repo.mutes.value.singleOrNull()?.let { it.scope == Mute.SCOPE_BRAND && it.value == "三商巧福" } == true }
        rule.onNodeWithContentDescription("設定").performClick()
        rule.onNodeWithText("沒興趣清單").performScrollTo().performClick()
        waitText("整個品牌")
        rule.onNodeWithText("恢復").performClick()
        waitFor("恢復") { Repo.mutes.value.isEmpty() }
    }

    @Test fun add_dateless_deal_from_notification() {
        start()
        MainActivity.launchRequest.value = LaunchRequest.AddFeed(FeedEntry("g", "deal", "k", "買一送一", "八方雲集", url = "https://x"))
        waitText("八方雲集 特價")
        rule.onNodeWithText("儲存").performClick()
        waitFor("存檔") { items().singleOrNull()?.feedId == "g" }
    }

    @Test fun leaving_editor_asks_before_discarding() {
        Repo.saveNow(ctx, Item("n", Item.TYPE_NOTE, "原標題"))
        AppPrefs.update(ctx) { it.copy(startTab = 1) }
        start()
        waitText("原標題")
        rule.onNodeWithText("原標題").performClick()
        waitText("儲存")
        rule.onNode(hasSetTextAction() and hasText("原標題")).performTextReplacement("新標題")
        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()
        assertEquals("原標題", items().single().title)
        waitText("要儲存修改嗎？") // 有問，不是默默丟掉
        rule.onAllNodesWithText("儲存")[1].performClick()
        waitFor("存檔") { items().single().title == "新標題" }
    }

    @Test fun rotating_keeps_unsaved_text() {
        Repo.saveNow(ctx, Item("n", Item.TYPE_NOTE, "原標題"))
        AppPrefs.update(ctx) { it.copy(startTab = 1) }
        val restore = StateRestorationTester(rule)
        restore.setContent { LifeTheme("pine", false) { LifeApp() } }
        waitText("原標題")
        rule.onNodeWithText("原標題").performClick()
        waitText("儲存")
        rule.onNode(hasSetTextAction() and hasText("原標題")).performTextReplacement("寫到一半")
        restore.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("寫到一半").assertIsDisplayed()
    }

    @Test fun tapping_notification_while_writing_keeps_draft() {
        Repo.saveNow(ctx, Item("n", Item.TYPE_NOTE, "原標題"))
        Repo.saveNow(ctx, Item("e", Item.TYPE_EVENT, "牙醫", startAt = Times.format(Times.now().plusDays(1))))
        AppPrefs.update(ctx) { it.copy(startTab = 1) }
        start()
        waitText("原標題")
        rule.onNodeWithText("原標題").performClick()
        waitText("儲存")
        rule.onNode(hasSetTextAction() and hasText("原標題")).performTextReplacement("寫到一半")
        MainActivity.launchRequest.value = LaunchRequest.Open("e")
        rule.waitForIdle()
        rule.onNodeWithText("寫到一半").assertIsDisplayed()
        rule.onNodeWithText("儲存").performClick()
        waitText("牙醫")
        assertEquals("寫到一半", items().first { it.id == "n" }.title)
    }

    @Test fun every_settings_page_opens_and_goes_back() {
        start()
        rule.onNodeWithContentDescription("設定").performClick()
        listOf("外觀與習慣" to "配色", "提醒" to "習慣", "同步" to "連線設定", "垃圾桶" to "垃圾桶是空的", "備份與還原" to "匯出備份", "診斷紀錄" to "複製").forEach { (row, inside) ->
            waitText(row)
            rule.onNodeWithText(row).performClick()
            waitText(inside)
            rule.onNodeWithContentDescription("返回").performClick()
            waitText("外觀與習慣")
        }
        assertTrue(rule.onAllNodesWithText("設定").fetchSemanticsNodes().isNotEmpty())
    }
}
