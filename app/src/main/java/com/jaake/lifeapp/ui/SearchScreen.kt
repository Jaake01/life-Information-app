package com.jaake.lifeapp.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Checklist
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Search

/** 搜尋全部類別（包含已完成的）。空白隔開多個詞代表都要符合，#標籤 只找標籤。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(all: List<Item>, actions: AppActions, onBack: () -> Unit, initialQuery: String = "") {
    var q by rememberSaveable { mutableStateOf(initialQuery) }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val now = rememberNow()
    var asked by rememberSaveable { mutableStateOf(false) }
    // 只在第一次進來時跳鍵盤，從結果返回時不要再跳
    LaunchedEffect(Unit) { if (!asked && q.isEmpty()) runCatching { focus.requestFocus() }; asked = true }
    val hits = remember(all, q) { Search.find(all, q) }
    val shown = hits.filter { type == null || it.type == type }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                PlainField(
                    q, { q = it }, "搜尋標題、內容、標籤", MaterialTheme.typography.titleMedium, Modifier.fillMaxWidth().focusRequester(focus),
                    KeyboardOptions(imeAction = ImeAction.Search), KeyboardActions(onSearch = { focusManager.clearFocus() }), singleLine = true,
                )
            },
            navigationIcon = { IcoButton(R.drawable.ic_arrow_back, "返回", onClick = onBack) },
            actions = { if (q.isNotEmpty()) IcoButton(R.drawable.ic_close, "清除") { q = "" } },
        )
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            if (q.isBlank()) {
                val tags = remember(all) { all.flatMap { it.tagList }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(12).map { it.key } }
                if (tags.isNotEmpty()) {
                    SectionTitle("常用標籤")
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        tags.forEach { t -> SuggestionChip({ q = "#$t" }, { Text("#$t") }) }
                    }
                }
                return@Column
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(type == null, { type = null }, { Text("全部 ${hits.size}") })
                Item.TYPE_LABELS.forEach { (t, label) ->
                    val n = hits.count { it.type == t }
                    if (n > 0) FilterChip(type == t, { type = if (type == t) null else t }, { Text("$label $n") })
                }
            }
            if (shown.isEmpty()) EmptyState(R.drawable.ic_search, "找不到「${q.trim()}」", "換個短一點的詞試試，或用 #標籤 搜尋。")
            LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(shown, key = { it.id }) { item ->
                    Column {
                        TaskRow(item, now, actions)
                        val snippet = remember(item, q) { Search.snippet(Checklist.toText(item.body), q) }
                        if (snippet != null && item.title.isNotBlank()) Text(
                            snippet, Modifier.padding(start = 60.dp, end = 20.dp, bottom = 8.dp), maxLines = 2,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
