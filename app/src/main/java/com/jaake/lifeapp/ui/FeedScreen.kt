package com.jaake.lifeapp.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.data.FeedActions
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Times
import java.time.LocalDate

/**
 * 資訊卡片：GitHub Actions 抓到的特價消息（之後加演唱會）。
 * 每張卡片三個按鈕：沒興趣這則、不再通知這個品牌、加入行事曆。點卡片打開新聞原文。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    feed: List<FeedEntry>,
    mutes: List<Mute>,
    allItems: List<Item>,
    modifier: Modifier,
    onOpenItem: (Item) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now(Times.zone)
    var showOver by rememberSaveable { mutableStateOf(false) }
    var confirmBrand by remember { mutableStateOf<FeedEntry?>(null) }

    val visible = feed.filter { f -> mutes.none { it.matches(f) } }
    val shown = visible
        .filter { showOver || !it.isOver(today) }
        .sortedWith(compareBy<FeedEntry> { it.isOver(today) }.thenByDescending { it.firstSeen })
    val overCount = visible.count { it.isOver(today) }
    val linked = allItems.filter { it.feedId.isNotBlank() && !it.deleted }.associateBy { it.feedId }

    Column(modifier.fillMaxSize()) {
        if (overCount > 0) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                FilterChip(selected = showOver, onClick = { showOver = !showOver }, label = { Text("顯示已結束（$overCount）") })
            }
        }
        if (shown.isEmpty()) {
            EmptyHint("目前沒有特價消息。GitHub Actions 每天會抓一次，有新消息會通知你。")
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { f ->
                val over = f.isOver(today)
                Card(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = f.url.isNotBlank()) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(f.url))) }
                        }
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "🏷 ${f.brand}" + if (f.price.isNotBlank()) "　${f.price}" else "",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (over) "已結束" else f.periodLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (over) MaterialTheme.colorScheme.outline else dealColor,
                            )
                        }
                        Text(f.title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            listOf(f.sourceName, Times.display(Times.parse(f.firstSeen), allDay = true).let { if (it.isBlank()) "" else "$it 收到" })
                                .filter { it.isNotBlank() }.joinToString("・"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!over) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { FeedActions.mute(context, Mute.SCOPE_EVENT, f.dedupeKey, f.id) }) {
                                    Text("沒興趣這則")
                                }
                                OutlinedButton(onClick = { confirmBrand = f }) { Text("不再通知這個品牌") }
                                val item = linked[f.id]
                                TextButton(onClick = { onOpenItem(item ?: FeedActions.calendarItemFor(context, f)) }) {
                                    Text(if (item != null) "查看行程" else "加入行事曆")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmBrand?.let { f ->
        AlertDialog(
            onDismissRequest = { confirmBrand = null },
            title = { Text("不再通知「${f.brand}」？") },
            text = { Text("之後這個品牌的特價都不會通知，還沒結束的特價行程也會從行事曆移除。要恢復，請到試算表 mutes 分頁把那一列的 deleted 改成 TRUE。") },
            confirmButton = {
                TextButton(onClick = {
                    FeedActions.mute(context, Mute.SCOPE_BRAND, f.brand, f.id)
                    confirmBrand = null
                }) { Text("不再通知") }
            },
            dismissButton = { TextButton(onClick = { confirmBrand = null }) { Text("取消") } },
        )
    }
}
