package com.jaake.lifeapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.data.Item

/** 便條式記事（類似 Google Keep）：釘選的排前面，其餘依修改時間由新到舊。 */
@Composable
fun NotesScreen(all: List<Item>, modifier: Modifier, onOpen: (Item) -> Unit) {
    val notes = all.filter { it.type == Item.TYPE_NOTE }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = notes
        .filter { tag == null || tag in it.tagList }
        .sortedWith(compareByDescending<Item> { it.pinned }.thenByDescending { it.updatedAt })

    Column(modifier.fillMaxSize()) {
        TagFilterRow(notes, tag) { tag = it }
        if (shown.isEmpty()) {
            EmptyHint("還沒有記事，按右下角 ＋ 新增")
            return@Column
        }
        LazyColumn(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(shown, key = { it.id }) { note ->
                Card(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(note) }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (note.pinned) Text("📌 ")
                            if (note.title.isNotBlank()) {
                                Text(note.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        if (note.body.isNotBlank()) {
                            Text(note.body, maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (note.tagList.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(note.tagList.joinToString(" ") { "#$it" }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyHint(text: String) {
    Text(
        text,
        Modifier
            .fillMaxWidth()
            .padding(32.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
