package com.jaake.lifeapp.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.FeedNotifier
import com.jaake.lifeapp.LaunchRequest
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Checklist
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.FeedActions
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Recurrence
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.sync.ApiConfig
import com.jaake.lifeapp.sync.SyncEngine
import com.jaake.lifeapp.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.time.LocalDate

private class Tab(val label: String, val icon: Int, val selectedIcon: Int)

private val TABS = listOf(
    Tab("今天", R.drawable.ic_wb_sunny, R.drawable.ic_wb_sunny_fill),
    Tab("記事", R.drawable.ic_sticky_note_2, R.drawable.ic_sticky_note_2_fill),
    Tab("待辦", R.drawable.ic_task_alt, R.drawable.ic_task_alt_fill),
    Tab("行事曆", R.drawable.ic_calendar_month, R.drawable.ic_calendar_month_fill),
    Tab("特價", R.drawable.ic_sell, R.drawable.ic_sell_fill),
)

private const val SEP = "\n"

@Composable
fun LifeApp() {
    val context = LocalContext.current
    val prefs by AppPrefs.flow.collectAsState()
    if (!prefs.onboarded) {
        Onboarding { AppPrefs.update(context) { it.copy(onboarded = true) } }
        return
    }
    val items by Repo.items.collectAsState()
    val loaded by Repo.loaded.collectAsState()
    val request by MainActivity.launchRequest.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var tab by rememberSaveable { mutableIntStateOf(prefs.startTab) }
    // 畫面堆疊用字串存，轉螢幕方向或被系統回收後能還原
    var stackText by rememberSaveable { mutableStateOf("") }
    val stack = stackText.split(SEP).filter { it.isNotEmpty() }
    var editorJson by rememberSaveable { mutableStateOf("") }
    var calendarDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var quickType by rememberSaveable { mutableStateOf<String?>(null) }
    var quickDate by rememberSaveable { mutableStateOf<String?>(null) }
    var menuId by rememberSaveable { mutableStateOf<String?>(null) }

    fun push(route: String) { if (stack.lastOrNull() != route) stackText = (stack + route).joinToString(SEP) }
    fun pop() { stackText = stack.dropLast(1).joinToString(SEP) }

    var messageJob by remember { mutableStateOf<Job?>(null) }
    fun say(text: String, action: String? = null, onAction: () -> Unit = {}) {
        messageJob?.cancel() // 連續操作時只留最新一則
        messageJob = scope.launch {
            val r = snackbar.showSnackbar(text, action, duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) onAction()
        }
    }

    val actions = object : AppActions {
        override fun open(item: Item) { editorJson = item.toJson().toString(); push(Routes.EDITOR) }
        override fun create(item: Item) = open(item)
        override fun menu(item: Item) { menuId = item.id }
        override fun go(route: String) = push(route)
        override fun quickAdd(type: String, date: LocalDate?) { quickType = type; quickDate = date?.toString() }

        override fun toggleDone(item: Item) {
            Repo.toggleDone(context, item)
            if (item.done) return
            val after = Recurrence.complete(item, Times.now())
            val text = if (after.done) "已完成「${item.displayTitle.take(16)}」" else "已完成，下一次：${Times.display(after.anchor, after.allDay)}"
            say(text, "復原") { Repo.revertTo(context, listOf(item)) }
        }

        override fun setAlarm(item: Item, on: Boolean) {
            val now = Times.now()
            if (on) {
                Repo.update(context, item.id) { Repo.wakeAlarm(it, now) }
                Recurrence.nextTrigger(Repo.wakeAlarm(item, now), now)?.let { say("${Times.display(it)} 響鈴") }
            } else Repo.update(context, item.id) { it.copy(done = true) }
        }

        override fun delete(items: List<Item>) {
            Repo.delete(context, items.map { it.id })
            say(if (items.size == 1) "已移到垃圾桶" else "已將 ${items.size} 筆移到垃圾桶", "復原") { Repo.revertTo(context, items) }
        }

        override fun postpone(items: List<Item>, to: LocalDate) {
            val now = Times.now()
            val movable = items.filter { it.repeat.isBlank() }
            if (movable.isEmpty()) { say("重複任務請直接打勾，會自動跳到下一次"); return }
            Repo.update(context, movable.map { it.id }) { Recurrence.postpone(it, to, now) }
            say("已把 ${movable.size} 筆改到${Times.date(to)}", "復原") { Repo.revertTo(context, movable) }
        }

        override fun update(item: Item, message: String?, transform: (Item) -> Item) {
            Repo.update(context, item.id, transform)
            if (message != null) say(message, "復原") { Repo.revertTo(context, listOf(item)) }
        }

        override fun share(item: Item) = shareText(context, item)

        override fun muteFeed(f: FeedEntry, scope: String) {
            val value = if (scope == Mute.SCOPE_BRAND) f.brand else f.dedupeKey
            val app = context.applicationContext
            val removed = FeedActions.relatedItems(Repo.items.value, Repo.feed.value, scope, value, f.id)
            Repo.background { FeedActions.muteNow(app, scope, value, f.id) }
            app.getSystemService(NotificationManager::class.java).cancel(FeedNotifier.notifId(f.id))
            say(if (scope == Mute.SCOPE_BRAND) "不再通知「${f.brand}」" else "已略過這則", "復原") {
                Repo.background { FeedActions.unmuteNow(app, scope, value, removed) }
            }
        }

        override fun feedToCalendar(f: FeedEntry) = open(FeedActions.calendarItemFor(Repo.items.value, f))
    }

    val editing = Routes.EDITOR in stack
    LaunchedEffect(request, editing) {
        // 編輯到一半點了通知：先不要換掉正在寫的內容，等這一筆存好或關掉再打開
        if (editing && request != null && !(request is LaunchRequest.Open && sameItem(editorJson, (request as LaunchRequest.Open).id))) {
            say("存好或關閉目前這一筆後，就會打開")
            return@LaunchedEffect
        }
        when (val r = request) {
            is LaunchRequest.Open -> if (!editing) findOrSync(context, r.id) { say("正在同步這一筆…") }?.let { actions.open(it) }
                ?: say("找不到這一筆，可能已經刪除")
            is LaunchRequest.QuickAdd -> actions.quickAdd(r.type)
            is LaunchRequest.NewNote -> actions.create(r.item)
            // 同步後本機可能已有完整的消息資料（含日期），優先用它
            is LaunchRequest.AddFeed -> actions.feedToCalendar(withContext(Dispatchers.IO) { Db.get(context).feed() }.firstOrNull { it.id == r.entry.id } ?: r.entry)
            is LaunchRequest.Tab -> { stackText = ""; tab = r.index }
            null -> Unit
        }
        MainActivity.launchRequest.value = null
    }

    BackHandler(stack.isNotEmpty()) { pop() }
    // 不在起始分頁時，返回鍵先回到起始分頁
    BackHandler(stack.isEmpty() && tab != prefs.startTab) { tab = prefs.startTab }

    val holder = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = stack,
            transitionSpec = {
                val forward = targetState.size >= initialState.size
                (slideInHorizontally(tween(260)) { if (forward) it / 6 else -it / 6 } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(tween(260)) { if (forward) -it / 6 else it / 6 } + fadeOut(tween(160)))
            },
            label = "route",
        ) { s ->
            when (val route = s.lastOrNull()) {
                null -> holder.SaveableStateProvider("home") {
                    Home(items, loaded, tab, { tab = it }, LocalDate.parse(calendarDate), { calendarDate = it.toString() }, actions)
                }
                Routes.EDITOR -> {
                    val initial = remember(editorJson) { runCatching { Item.fromJson(JSONObject(editorJson)) }.getOrNull() }
                    if (initial == null) LaunchedEffect(Unit) { pop() }
                    else EditorScreen(
                        initial = initial,
                        knownTags = remember(items) { items.flatMap { it.tagList }.distinct().sorted() },
                        onClose = { pop() },
                        onSave = { edited ->
                            Repo.save(context, edited, initial)
                            pop()
                        },
                        onDelete = { pop(); actions.delete(listOf(initial)) },
                        onShare = { actions.share(it) },
                    )
                }
                Routes.SEARCH -> holder.SaveableStateProvider("search") { SearchScreen(items, actions, ::pop) }
                else -> holder.SaveableStateProvider(route) { SettingsRoute(route, actions, ::pop) { text -> say(text) } }
            }
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = if (stack.isEmpty()) 80.dp else 8.dp),
        )
    }

    quickType?.let { type ->
        QuickAddSheet(
            defaultType = type, defaultDate = quickDate?.let(LocalDate::parse),
            onDismiss = { quickType = null },
            onAdd = { item ->
                quickType = null
                Repo.save(context, item)
                val at = (item.remind ?: item.anchor)?.let { "：" + Times.display(item.anchor ?: it, item.allDay) }.orEmpty()
                say("已新增${Item.TYPE_LABELS[item.type]}$at", "查看") { Repo.items.value.firstOrNull { it.id == item.id }?.let(actions::open) }
            },
            onDetail = { quickType = null; actions.create(it) },
        )
    }
    menuId?.let { id ->
        val item = items.firstOrNull { it.id == id }
        if (item == null) menuId = null else ItemMenuSheet(item, actions) { menuId = null }
    }
}

/** 特價通知比同步先到：點「查看行程」時手機可能還沒有這一筆，等同步帶進來 */
private suspend fun findOrSync(context: Context, id: String, onWait: () -> Unit): Item? {
    withContext(Dispatchers.IO) { Db.get(context).get(id)?.item }?.let { return it.takeIf { x -> !x.deleted } }
    if (!ApiConfig.isSet(context)) return null
    onWait()
    SyncScheduler.requestSync(context)
    return withTimeoutOrNull(20_000) { Repo.items.mapNotNull { list -> list.firstOrNull { it.id == id } }.first() }
}

private fun sameItem(json: String, id: String) = runCatching { JSONObject(json).getString("id") == id }.getOrDefault(false)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(
    items: List<Item>, loaded: Boolean, tab: Int, onTab: (Int) -> Unit,
    calendarDate: LocalDate, onCalendarDate: (LocalDate) -> Unit, actions: AppActions,
) {
    val now = rememberNow()
    val tabState = rememberSaveableStateHolder()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(TABS[tab].label, style = MaterialTheme.typography.headlineSmall) },
                actions = {
                    SyncButton { actions.go(Routes.SYNC) }
                    IcoButton(R.drawable.ic_search, "搜尋") { actions.go(Routes.SEARCH) }
                    IcoButton(R.drawable.ic_settings, "設定") { actions.go(Routes.SETTINGS) }
                },
                colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                TABS.forEachIndexed { i, t ->
                    NavigationBarItem(tab == i, { onTab(i) }, { Ico(if (tab == i) t.selectedIcon else t.icon) }, label = { Text(t.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible) })
                }
            }
        },
        floatingActionButton = {
            if (tab != MainActivity.TAB_FEED) FloatingActionButton({
                when (tab) {
                    1 -> actions.create(Repo.newItem(Item.TYPE_NOTE))
                    3 -> actions.quickAdd(Item.TYPE_EVENT, calendarDate)
                    else -> actions.quickAdd(Item.TYPE_TASK)
                }
            }) { Ico(R.drawable.ic_add, "新增") }
        },
    ) { padding ->
        // 還沒讀完資料庫就先留白，不要閃過「沒有資料」
        if (loaded) Crossfade(tab, Modifier.padding(padding), animationSpec = tween(180), label = "tab") { t ->
            tabState.SaveableStateProvider(t) {
                when (t) {
                    0 -> TodayScreen(items, now, actions)
                    1 -> NotesScreen(items, actions)
                    2 -> TodoScreen(items, now, actions)
                    MainActivity.TAB_FEED -> FeedScreen(items, now, actions)
                    else -> CalendarScreen(items, now, calendarDate, onCalendarDate, actions)
                }
            }
        }
    }
}

/** 同步狀態：沒設定就不顯示；一切正常只是一朵打勾的雲，有問題才變色 */
@Composable
private fun SyncButton(onClick: () -> Unit) {
    val s by SyncEngine.status.collectAsState()
    val pending by Repo.pending.collectAsState()
    if (!s.configured) return
    when {
        s.failed -> IcoButton(R.drawable.ic_sync_problem, "同步失敗，點開查看", tint = MaterialTheme.colorScheme.error, onClick = onClick)
        s.running || pending > 0 -> IcoButton(R.drawable.ic_sync, if (s.running) "同步中" else "$pending 筆待同步", tint = MaterialTheme.colorScheme.onSurfaceVariant, onClick = onClick)
        else -> IcoButton(R.drawable.ic_cloud_done, "已同步", tint = MaterialTheme.colorScheme.onSurfaceVariant, onClick = onClick)
    }
}

fun plainText(item: Item): String = buildString {
    if (item.title.isNotBlank()) appendLine(item.title)
    item.anchor?.let { append(Times.display(it, item.allDay)); RRule.parse(item.repeat)?.let { r -> append("（${r.label()}）") }; appendLine() }
    if (item.body.isNotBlank()) appendLine(Checklist.parse(item.body).joinToString("\n") {
        when (it.checked) { null -> it.text; true -> "☑ ${it.text}"; false -> "☐ ${it.text}" }
    })
}.trim()

private fun shareText(context: Context, item: Item) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, plainText(item))
    context.startActivity(Intent.createChooser(send, "分享"))
}
