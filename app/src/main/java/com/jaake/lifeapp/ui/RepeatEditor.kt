package com.jaake.lifeapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Times
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepeatRow(item: Item, onChange: (Item) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Ico(R.drawable.ic_repeat, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 22.dp)
        Text("重複", Modifier.width(76.dp).padding(start = 14.dp), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.weight(1f))
        TextButton({ open = true }) { Text(RRule.parse(item.repeat)?.label() ?: "不重複", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End) }
    }
    if (open) ModalBottomSheet({ open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        RepeatContent(item.repeat, (item.anchor ?: item.remind ?: Times.now()).toLocalDate()) { onChange(item.copy(repeat = it)); open = false }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RepeatContent(initial: String, date: LocalDate, onDone: (String) -> Unit) {
    var rule by remember { mutableStateOf(initial) }
    var pickUntil by remember { mutableStateOf(false) }
    val r = RRule.parse(rule)
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("重複", style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RRule.PRESETS.forEach { (preset, label) ->
                val on = if (preset.isEmpty()) r == null else r != null && r.label().substringBefore("，").substringBefore(" ") == label
                FilterChip(on, { rule = preset }, { Text(label) })
            }
        }
        if (r != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val unit = when (r.freq) { "DAILY" -> "天"; "WEEKLY" -> "週"; "MONTHLY" -> "個月"; else -> "年" }
                Text("間隔", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                IcoButton(R.drawable.ic_remove, "減少", enabled = r.interval > 1) { rule = RRule.with(rule, "INTERVAL", (r.interval - 1).takeIf { it > 1 }?.toString()) }
                Text("每 ${r.interval} $unit", Modifier.width(80.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IcoButton(R.drawable.ic_add, "增加", enabled = r.interval < 99) { rule = RRule.with(rule, "INTERVAL", "${r.interval + 1}") }
            }
            if (r.freq == "WEEKLY") {
                val days = r.byDay.ifEmpty { listOf(date.dayOfWeek) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.entries.forEach { d ->
                        FilterChip(d in days, {
                            val n = if (d in days) days - d else days + d
                            if (n.isNotEmpty()) rule = RRule.with(rule, "BYDAY", n.sortedBy { it.value }.joinToString(",") { RRule.code(it) })
                        }, { Text(RRule.DAY_LABEL.getValue(d)) })
                    }
                }
            }
            if (r.freq == "MONTHLY") {
                val nth = (date.dayOfMonth - 1) / 7 + 1
                val byDate = RRule.with(RRule.with(rule, "BYDAY", null), "BYSETPOS", null)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(r.nthDays.isEmpty() && r.byMonthDay.firstOrNull() != -1, { rule = RRule.with(byDate, "BYMONTHDAY", null) }, { Text("每月 ${date.dayOfMonth} 日") })
                    FilterChip(r.nthDays.isNotEmpty(), { rule = RRule.with(RRule.with(byDate, "BYMONTHDAY", null), "BYDAY", (if (nth == 5) "-1" else "$nth") + RRule.code(date.dayOfWeek)) }, {
                        Text(if (nth == 5) "最後一個${Times.weekday(date)}" else "第 $nth 個${Times.weekday(date)}")
                    })
                    FilterChip(r.byMonthDay.firstOrNull() == -1, { rule = RRule.with(byDate, "BYMONTHDAY", "-1") }, { Text("月底") })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("結束", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                TextButton({ pickUntil = true }) { Text(r.until?.let { "到 ${Times.date(it.toLocalDate())}" } ?: r.count?.let { "共 $it 次" } ?: "一直重複") }
                if (r.until != null || r.count != null) IcoButton(R.drawable.ic_close, "取消結束日期") { rule = RRule.with(RRule.with(rule, "UNTIL", null), "COUNT", null) }
            }
        }
        Button({ onDone(rule) }, Modifier.fillMaxWidth()) { Text("完成") }
    }
    if (pickUntil) DateDialog(r?.until?.toLocalDate() ?: date.plus(3, ChronoUnit.MONTHS), { pickUntil = false }) {
        rule = RRule.with(RRule.with(rule, "COUNT", null), "UNTIL", it.toString().replace("-", ""))
    }
}
