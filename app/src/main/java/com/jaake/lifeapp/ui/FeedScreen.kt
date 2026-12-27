package com.jaake.lifeapp.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.R
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.sync.SyncEngine
import com.jaake.lifeapp.ui.theme.LocalAppColors
import java.time.LocalDate
import java.time.ZonedDateTime

/** 特價卡片：GitHub Actions 每天抓到的消息。點卡片看新聞原文。 */
@Composable
fun FeedScreen(items: List<Item>, now: ZonedDateTime, actions: AppActions) {
    val feed by Repo.feed.collectAsState()
    val mutes by Repo.mutes.collectAsState()
    FeedScreen(feed, mutes, items, now.toLocalDate(), actions)
}

@Composable
fun FeedScreen(feed: List<FeedEntry>, mutes: List<Mute>, items: List<Item>, today: LocalDate, actions: AppActions) {
    var showOver by rememberSaveable { mutableStateOf(false) }
    var confirmBrand by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = remember(feed, mutes) { feed.filter { f -> mutes.none { it.matches(f) } }.sortedByDescending { it.firstSeen } }
    val (over, current) = visible.partition { it.isOver(today) }
    val linked = remember(items) { items.filter { it.feedId.isNotBlank() }.map { it.feedId }.toSet() }
    val card: @Composable (FeedEntry, Modifier) -> Unit = { f, m -> DealCard(f, today, f.id in linked, actions, m) { confirmBrand = f.id } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)) {
        if (current.isEmpty()) item(key = "empty") { NoDeals(actions) }
        items(current, key = { it.id }) { card(it, Modifier.animateItem()) }
        if (over.isNotEmpty()) {
            item(key = "over") {
                SectionTitle("已結束", count = over.size) { TextButton({ showOver = !showOver }) { Text(if (showOver) "收合" else "展開") } }
            }
            if (showOver) items(over, key = { it.id }) { card(it, Modifier.animateItem()) }
        }
    }
    confirmBrand?.let { id ->
        val f = visible.firstOrNull { it.id == id }
        if (f == null) confirmBrand = null
        else ConfirmDialog(
            "不再通知「${f.brand}」？", "這個品牌之後的特價都不會通知，還沒結束的特價行程也會從行事曆移除。可以在「設定 → 沒興趣清單」恢復。",
            "不再通知", true, { confirmBrand = null },
        ) { actions.muteFeed(f, Mute.SCOPE_BRAND) }
    }
}

/** 沒有卡片有三種原因，下一步都不一樣 */
@Composable
private fun NoDeals(actions: AppActions) {
    val context = LocalContext.current
    val s by SyncEngine.status.collectAsState()
    val ready = remember(s) { Store.prefs(context).getBoolean(Store.KEY_FEED_READY, false) }
    when {
        !s.configured -> EmptyState(R.drawable.ic_sell, "特價通知需要先連接同步", "特價由你自己的 Google 試算表和 GitHub Actions 每天抓取，再送到手機。") {
            FilledTonalButton({ actions.go(Routes.SYNC) }) { Text("設定同步") }
        }
        !ready -> EmptyState(R.drawable.ic_sell, "還差一步", "試算表的 Apps Script 還沒有特價功能。請照專案裡的 docs/PHASE2_SETUP.md 更新，再同步一次。")
        else -> EmptyState(R.drawable.ic_sell, "目前沒有特價", "每天早上會自動查一次，有新消息就通知你。想多追幾家店，在試算表的 watch 分頁加一列。")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DealCard(f: FeedEntry, today: LocalDate, inCalendar: Boolean, actions: AppActions, modifier: Modifier, onMuteBrand: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalAppColors.current.deal
    val over = f.isOver(today)
    Surface(
        { openUrl(context, f.url) }, modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).alpha(if (over) 0.6f else 1f), enabled = f.url.isNotBlank(),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.brand, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Pill(f.status(today), accent.container, accent.onContainer)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (f.price.isNotBlank()) Text(f.price, Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.headlineSmall, color = accent.strong)
                // 沒有日期時，右上角已經寫了「日期未定」
                if (f.start != null || f.end != null) Text(f.periodLabel, Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(f.title, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val seen = Times.parse(f.firstSeen)?.let { "收到：${Times.date(it.toLocalDate())}" }
                Text(listOfNotNull(f.sourceName.ifBlank { null }, seen).joinToString("・"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (f.url.isNotBlank()) Ico(R.drawable.ic_open_in_new, "打開新聞", tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 14.dp)
            }
            if (!over) FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton({ actions.feedToCalendar(f) }) { Text(if (inCalendar) "查看行程" else "加入行事曆") }
                TextButton({ actions.muteFeed(f, Mute.SCOPE_EVENT) }) { Text("沒興趣") }
                TextButton(onMuteBrand) { Text("不再通知這家") }
            }
        }
    }
}

private fun openUrl(context: Context, url: String) {
    // 網址來自試算表，只開網頁，不開其他類型的連結
    val uri = Uri.parse(url)
    if (uri.scheme == "https" || uri.scheme == "http") runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}
