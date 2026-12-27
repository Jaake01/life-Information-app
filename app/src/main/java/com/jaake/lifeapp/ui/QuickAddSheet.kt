package com.jaake.lifeapp.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.QuickParser
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.ui.theme.LocalAppColors
import java.time.LocalDate

/** 打一句話就新增。認出來的時間、重複、標籤會即時標色並顯示解讀結果。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddSheet(defaultType: String, defaultDate: LocalDate?, onDismiss: () -> Unit, onAdd: (Item) -> Unit, onDetail: (Item) -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        QuickAddContent(defaultType, defaultDate, true, onAdd, onDetail)
    }
}

@Composable
fun QuickAddContent(defaultType: String, defaultDate: LocalDate?, autofocus: Boolean, onAdd: (Item) -> Unit, onDetail: (Item) -> Unit, initialText: String = "") {
    var text by rememberSaveable { mutableStateOf(initialText) }
    var chosenType by rememberSaveable { mutableStateOf<String?>(null) }
    val base = remember { Repo.newItem(defaultType) }
    val focus = remember { FocusRequester() }
    if (autofocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val now = Times.now()
    val parsed = remember(text) { QuickParser.parse(text, now, defaultType) }
    var r = if (chosenType == null) parsed else parsed.copy(type = chosenType!!)
    // 在行事曆選了某一天才按新增：沒寫日期就用那一天；只寫幾點的話也落在那一天
    if (defaultDate != null && r.type != Item.TYPE_NOTE) {
        val s = r.start
        if (s == null) r = r.copy(start = defaultDate.atStartOfDay(Times.zone), allDay = true, type = chosenType ?: defaultType)
        else if (!parsed.mentionsDate && r.repeat.isEmpty() && !r.allDay) {
            val moved = defaultDate.atTime(s.toLocalTime()).atZone(Times.zone)
            r = r.copy(start = moved, end = r.end?.plus(java.time.Duration.between(s, moved)))
        }
    }
    val item = QuickParser.toItem(r, base, AppPrefs.current.eventLeadMinutes)
    // 鬧鐘一定要有幾點，沒有的話不能直接存
    val ready = r.title.isNotBlank() && !(r.type == Item.TYPE_ALARM && !r.hasTime)

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val highlight = SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, background = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
        val spans = if (r.type == Item.TYPE_NOTE) emptyList() else parsed.spans
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus),
            placeholder = { Text("明天下午3點 看牙醫 #健康") },
            textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
            visualTransformation = remember(spans, highlight) { SpanHighlight(spans, highlight) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (ready) onAdd(item) }),
            maxLines = 4, shape = MaterialTheme.shapes.medium,
        )
        if (text.isBlank()) {
            Text("試試看", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("每週一三 早上8點 倒垃圾", "30分鐘後提醒我關火", "週五 14:00-16:00 部門會議", "每月5號 繳房租").forEach { SuggestionChip({ text = it }, { Text(it) }) }
            }
        } else {
            Interpretation(item, r)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Item.TYPE_LABELS.forEach { (type, label) ->
                FilterChip(r.type == type, { chosenType = type }, { Text(label) }, leadingIcon = { Ico(typeIcon(type), tint = LocalAppColors.current.of(type).strong, size = 18.dp) })
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.End, Alignment.CenterVertically) {
            TextButton({ onDetail(item) }) { Text("詳細設定") }
            Button({ onAdd(item) }, Modifier.padding(start = 8.dp), enabled = ready) { Text("新增") }
        }
    }
}

@Composable
private fun Interpretation(item: Item, r: QuickParser.Result) {
    val accent = LocalAppColors.current.of(item.type)
    Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Ico(typeIcon(item.type), tint = accent.strong)
        Column(Modifier.padding(start = 12.dp)) {
            Text(r.title.ifBlank { "還缺標題" }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            val when_ = item.anchor?.let { a -> Times.display(a, item.allDay) + (item.end?.takeIf { r.end != null }?.let { "–${Times.time(it)}" } ?: "") }
            val remind = item.remind?.let { if (it == item.anchor) "準時提醒" else "${Times.time(it)} 提醒" }
            val line = listOfNotNull(when_, RRule.parse(item.repeat)?.label(), remind.takeIf { item.type != Item.TYPE_ALARM }, item.tagList.joinToString(" ") { "#$it" }.ifBlank { null })
            Text(
                if (item.type == Item.TYPE_ALARM && !r.hasTime) "鬧鐘需要時間，例如「早上7點」" else line.joinToString("・").ifBlank { "沒有日期" },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private class SpanHighlight(val spans: List<IntRange>, val style: SpanStyle) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val styles = spans.filter { it.last < text.length }.map { AnnotatedString.Range(style, it.first, it.last + 1) }
        return TransformedText(AnnotatedString(text.text, styles), OffsetMapping.Identity)
    }
}
