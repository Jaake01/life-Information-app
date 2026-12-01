package com.jaake.lifeapp.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.data.FeedActions
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import org.json.JSONObject
import java.time.LocalDate

private data class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val TABS = listOf(
    Tab("記事", Icons.Filled.Edit),
    Tab("待辦", Icons.Filled.CheckCircle),
    Tab("行事曆", Icons.Filled.DateRange),
    Tab("資訊", Icons.Filled.Notifications),
    Tab("設定", Icons.Filled.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifeApp() {
    val context = LocalContext.current
    val items by Repo.items.collectAsState()
    val pending by Repo.pending.collectAsState()
    val feed by Repo.feed.collectAsState()
    val mutes by Repo.mutes.collectAsState()
    val openRequest by MainActivity.openRequest.collectAsState()
    val tabRequest by MainActivity.tabRequest.collectAsState()
    val addFeedRequest by MainActivity.addFeedRequest.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Item?>(null) }
    var calendarDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }

    LaunchedEffect(openRequest) {
        openRequest?.let { id ->
            Repo.get(context, id)?.let { editing = it }
            MainActivity.openRequest.value = null
        }
    }
    LaunchedEffect(tabRequest) {
        tabRequest?.let { tab = it.coerceIn(0, TABS.lastIndex); MainActivity.tabRequest.value = null }
    }
    LaunchedEffect(addFeedRequest) {
        addFeedRequest?.let { json ->
            runCatching { FeedEntry.fromJson(JSONObject(json)) }.getOrNull()?.let { f ->
                // 同步後本機可能已有完整的消息資料（含日期），優先用它
                editing = FeedActions.calendarItemFor(context, feed.firstOrNull { it.id == f.id } ?: f)
            }
            MainActivity.addFeedRequest.value = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Text(TABS[tab].label + if (pending > 0) "（$pending 筆待同步）" else "")
            })
        },
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab < 3) {
                FloatingActionButton(onClick = {
                    editing = when (tab) {
                        0 -> Repo.newItem(Item.TYPE_NOTE)
                        1 -> Repo.newItem(Item.TYPE_TASK)
                        else -> {
                            val start = LocalDate.parse(calendarDate).atTime(9, 0).atZone(Times.zone)
                            Repo.newItem(Item.TYPE_EVENT).copy(
                                startAt = Times.format(start),
                                endAt = Times.format(start.plusHours(1)),
                            )
                        }
                    }
                }) { Icon(Icons.Filled.Add, contentDescription = "新增") }
            }
        },
    ) { padding ->
        val m = Modifier.padding(padding)
        when (tab) {
            0 -> NotesScreen(items, m) { editing = it }
            1 -> TodoScreen(items, m, onOpen = { editing = it }, onToggleDone = {
                Repo.save(context, it.copy(done = !it.done))
            })
            2 -> CalendarScreen(
                items, m,
                selected = LocalDate.parse(calendarDate),
                onSelect = { calendarDate = it.toString() },
                onOpen = { editing = it },
            )
            3 -> FeedScreen(feed, mutes, items, m, onOpenItem = { editing = it })
            else -> SettingsScreen(m)
        }
    }

    editing?.let { item ->
        ItemEditor(
            initial = item,
            onDismiss = { editing = null },
            onSave = { Repo.save(context, it); editing = null },
            onDelete = { Repo.delete(context, it); editing = null },
        )
    }
}
