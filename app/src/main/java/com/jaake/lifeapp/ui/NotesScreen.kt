package com.jaake.lifeapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.NoteLayout
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Checklist
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.ui.theme.noteTint

/** 便條式記事：釘選的排前面，其餘依修改時間由新到舊。版面在「外觀」選。 */
@Composable
fun NotesScreen(all: List<Item>, actions: AppActions) {
    val prefs by AppPrefs.flow.collectAsState()
    val notes = remember(all) { all.filter { it.type == Item.TYPE_NOTE }.sortedByDescending { it.updatedAt } }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val active = tag?.takeIf { t -> notes.any { t in it.tagList } } // 標籤被刪光時回到全部
    val shown = notes.filter { active == null || active in it.tagList }
    val (pinned, others) = shown.partition { it.pinned }

    Column(Modifier.fillMaxSize()) {
        TagFilterRow(notes, active) { tag = it }
        if (shown.isEmpty()) {
            EmptyState(R.drawable.ic_sticky_note_2, "還沒有記事", "想到什麼就先記下來。在其他 APP 選取文字按「分享」，也能直接存到這裡。") {
                Button({ actions.create(Repo.newItem(Item.TYPE_NOTE)) }) { Text("寫一則記事") }
            }
            return@Column
        }
        val compact = prefs.noteLayout == NoteLayout.COMPACT
        LazyVerticalStaggeredGrid(
            columns = if (prefs.noteLayout == NoteLayout.GRID) StaggeredGridCells.Adaptive(160.dp) else StaggeredGridCells.Fixed(1),
            contentPadding = PaddingValues(start = if (compact) 0.dp else 12.dp, end = if (compact) 0.dp else 12.dp, top = 8.dp, bottom = 96.dp),
            verticalItemSpacing = if (compact) 0.dp else 10.dp,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            fun group(title: String, list: List<Item>) {
                if (list.isEmpty()) return
                if (pinned.isNotEmpty()) item(key = title, span = StaggeredGridItemSpan.FullLine) {
                    Text(title, Modifier.padding(start = if (compact) 20.dp else 8.dp, top = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(list, key = { it.id }) {
                    if (compact) NoteLine(it, actions)
                    else NoteCard(it, actions, Modifier.fillMaxWidth(), if (prefs.noteLayout == NoteLayout.GRID) 10 else 6)
                }
            }
            group("釘選", pinned)
            group("其他", others)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteCard(note: Item, actions: AppActions, modifier: Modifier = Modifier, maxLines: Int = 8) {
    Surface(
        modifier.clip(MaterialTheme.shapes.medium)
            .combinedClickable(onClick = { actions.open(note) }, onLongClick = { actions.menu(note) }, onLongClickLabel = "更多動作"),
        shape = MaterialTheme.shapes.medium,
        color = noteTint(note.color, MaterialTheme.colorScheme.surfaceContainer),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (note.title.isNotBlank()) Text(note.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (note.body.isNotBlank()) NoteBody(note.body, maxLines)
            if (note.title.isBlank() && note.body.isBlank()) Text("（空白）", style = MaterialTheme.typography.bodyMedium)
            if (note.tagList.isNotEmpty()) TagText(note.tagList)
        }
    }
}

@Composable
private fun NoteBody(body: String, maxLines: Int) {
    val soft = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
    if (!Checklist.has(body)) {
        Text(body.trim(), maxLines = maxLines, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = soft)
        return
    }
    // 卡片上先列還沒勾的
    val lines = remember(body) { Checklist.parse(body).filter { it.text.isNotBlank() }.sortedBy { it.checked == true } }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.take(maxLines).forEach { l ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (l.checked != null) Ico(if (l.checked) R.drawable.ic_check_box else R.drawable.ic_check_box_outline_blank, tint = soft.copy(alpha = 0.6f), size = 16.dp)
                Text(
                    l.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                    color = if (l.checked == true) soft.copy(alpha = 0.55f) else soft,
                    textDecoration = if (l.checked == true) TextDecoration.LineThrough else null,
                )
            }
        }
        if (lines.size > maxLines) Text("還有 ${lines.size - maxLines} 項", style = MaterialTheme.typography.bodySmall, color = soft)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteLine(note: Item, actions: AppActions) {
    Column(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = { actions.open(note) }, onLongClick = { actions.menu(note) }, onLongClickLabel = "更多動作")
    ) {
        Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // 沒選顏色也留同樣寬度，標題才會對齊
            Surface(Modifier.padding(end = 12.dp), shape = MaterialTheme.shapes.extraSmall, color = if (note.color.isEmpty()) MaterialTheme.colorScheme.surfaceContainerHighest else noteTint(note.color)) {
                Column(Modifier.padding(horizontal = 4.dp, vertical = 14.dp)) {}
            }
            Column(Modifier.weight(1f)) {
                Text(note.displayTitle, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val preview = remember(note.body) { Checklist.toText(note.body).lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it != note.displayTitle }.joinToString(" ").take(80) }
                if (preview.isNotEmpty()) Text(preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                Times.parse(note.updatedAt)?.let { Times.date(it.toLocalDate()) }.orEmpty(), Modifier.padding(start = 12.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}
