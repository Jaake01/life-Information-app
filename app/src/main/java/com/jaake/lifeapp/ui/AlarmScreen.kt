package com.jaake.lifeapp.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.reminder.Ringing

/** 鬧鐘響起的全螢幕畫面。半睡半醒也按得到：停止鈕最大，稍後提醒可選幾分鐘。 */
@Composable
fun AlarmScreen(ringing: List<Ringing>, snoozeDefault: Int, locked: Boolean, onStop: () -> Unit, onSnooze: (Int) -> Unit) {
    val now = rememberNow()
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(1f, 1.18f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "scale")
    val hide = locked && AppPrefs.current.hideOnLockScreen
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.7f))
            Box(Modifier.size(112.dp), Alignment.Center) {
                Box(Modifier.size(88.dp).scale(pulse).background(MaterialTheme.colorScheme.primaryContainer, CircleShape))
                Ico(R.drawable.ic_alarm, tint = MaterialTheme.colorScheme.onPrimaryContainer, size = 44.dp)
            }
            Spacer(Modifier.height(20.dp))
            Text(Times.time(now), style = MaterialTheme.typography.displayLarge.copy(fontSize = MaterialTheme.typography.displayLarge.fontSize * 1.4f, lineHeight = MaterialTheme.typography.displayLarge.lineHeight * 1.4f))
            Text("${now.monthValue} 月 ${now.dayOfMonth} 日 ${Times.weekday(now.toLocalDate())}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            ringing.take(3).forEach { r ->
                Text(if (hide) "鬧鐘" else r.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!hide && r.body.isNotBlank() && ringing.size == 1) Text(
                    r.body, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            Text("稍後提醒", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                (listOf(5, 10, 30) + snoozeDefault).distinct().sorted().forEach { m ->
                    FilledTonalButton({ onSnooze(m) }, Modifier.weight(1f).height(56.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) { Text("$m 分鐘", maxLines = 1) }
                }
            }
            Button(onStop, Modifier.fillMaxWidth().height(72.dp), shape = MaterialTheme.shapes.extraLarge) { Text("停止", style = MaterialTheme.typography.headlineSmall) }
        }
    }
}
