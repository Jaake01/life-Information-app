package com.jaake.lifeapp.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Times
import java.time.ZonedDateTime

/** 標籤篩選列；selected 為 null 代表全部。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagFilterRow(items: List<Item>, selected: String?, onSelect: (String?) -> Unit) {
    val tags = items.flatMap { it.tagList }.distinct().sorted()
    if (tags.isEmpty()) return
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("全部") })
        tags.forEach { t ->
            FilterChip(selected = selected == t, onClick = { onSelect(if (selected == t) null else t) }, label = { Text("#$t") })
        }
    }
}

/** 先選日期，不是整天的話再選時間。 */
fun pickDateTime(
    context: Context,
    initial: ZonedDateTime?,
    dateOnly: Boolean,
    onPicked: (ZonedDateTime) -> Unit,
) {
    val base = initial ?: Times.now().plusHours(1).withMinute(0)
    DatePickerDialog(context, { _, y, m, d ->
        val date = base.withYear(y).withMonth(m + 1).withDayOfMonth(d)
        if (dateOnly) {
            onPicked(date.toLocalDate().atStartOfDay(Times.zone))
        } else {
            TimePickerDialog(context, { _, h, min ->
                onPicked(date.withHour(h).withMinute(min).withSecond(0).withNano(0))
            }, base.hour, base.minute, true).show()
        }
    }, base.year, base.monthValue - 1, base.dayOfMonth).show()
}
