package com.jaake.lifeapp.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Times
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

@Composable
fun Ico(@DrawableRes id: Int, desc: String? = null, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = 24.dp) =
    Icon(painterResource(id), desc, modifier.size(size), tint)

@Composable
fun IcoButton(@DrawableRes id: Int, desc: String, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = LocalContentColor.current, onClick: () -> Unit) =
    IconButton(onClick, modifier, enabled) { Ico(id, desc, tint = tint) }

@DrawableRes
fun typeIcon(type: String): Int = when (type) {
    Item.TYPE_EVENT -> R.drawable.ic_event
    Item.TYPE_TASK -> R.drawable.ic_task_alt
    Item.TYPE_ALARM -> R.drawable.ic_alarm
    else -> R.drawable.ic_sticky_note_2
}

/** 每分鐘更新一次的現在時間，讓「逾期」「現在」線不用重開畫面就會變 */
@Composable
fun rememberNow(): ZonedDateTime {
    var now by remember { mutableStateOf(Times.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50)
            now = Times.now()
        }
    }
    return now
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, count: Int? = null, color: Color = MaterialTheme.colorScheme.onSurface, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = color)
        if (count != null) Text("$count", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** 沒有資料時，說明這裡會出現什麼、下一步可以做什麼 */
@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, hint: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), Alignment.Center) {
            Ico(icon, tint = MaterialTheme.colorScheme.onSecondaryContainer, size = 34.dp)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        action()
    }
}

/** 圓形打勾鈕；觸控範圍 48dp */
@Composable
fun CheckCircle(checked: Boolean, label: String, color: Color, onToggle: () -> Unit) {
    val scale by animateFloatAsState(if (checked) 1f else 0f, label = "check")
    val border by animateColorAsState(if (checked) color else MaterialTheme.colorScheme.outline, label = "border")
    Box(
        Modifier
            .size(48.dp)
            .clickable(remember { MutableInteractionSource() }, ripple(bounded = false, radius = 24.dp), role = Role.Checkbox, onClick = onToggle)
            .semantics { contentDescription = label; stateDescription = if (checked) "已完成" else "未完成" },
        Alignment.Center,
    ) {
        Box(Modifier.size(22.dp).border(2.dp, border, CircleShape))
        Box(Modifier.size(22.dp).scale(scale).background(color, CircleShape), Alignment.Center) {
            Ico(R.drawable.ic_check, tint = MaterialTheme.colorScheme.surface, size = 16.dp)
        }
    }
}

/** 標籤篩選列；selected 為 null 代表全部。 */
@Composable
fun TagFilterRow(items: List<Item>, selected: String?, onSelect: (String?) -> Unit) {
    val tags = remember(items) { items.flatMap { it.tagList }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    if (tags.isEmpty()) return
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected == null, { onSelect(null) }, { Text("全部") })
        tags.forEach { t -> FilterChip(selected == t, { onSelect(if (selected == t) null else t) }, { Text("#$t") }) }
    }
}

@Composable
fun TagText(tags: List<String>, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Text(tags.joinToString("  ") { "#$it" }, modifier, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
}

/** 小圖示＋文字，用在時間、重複、提醒等附註 */
@Composable
fun MetaText(@DrawableRes icon: Int?, text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Ico(icon, tint = color, size = 14.dp)
            Spacer(Modifier.width(3.dp))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1)
    }
}

// ---------------- 日期時間選擇 ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text("確定") }
        },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
    ) { DatePicker(state, showModeToggle = false, title = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    Dialog(onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(state)
                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                    TextButton(onDismiss) { Text("取消") }
                    TextButton({ onPick(LocalTime.of(state.hour, state.minute)); onDismiss() }) { Text("確定") }
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, destructive: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton({ onDismiss(); onConfirm() }) {
                Text(confirm, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
    )
}

/** 次要的文字膠囊，例如「逾期」「倒數」 */
@Composable
fun Pill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.clip(CircleShape).background(container).padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1,
    )
}
