package com.jaake.lifeapp.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.jaake.lifeapp.data.Item

@Composable
fun LifeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** 行事曆上依類別區分顏色 */
fun typeColor(type: String): Color = when (type) {
    Item.TYPE_EVENT -> Color(0xFF1E88E5)
    Item.TYPE_TASK -> Color(0xFFFB8C00)
    Item.TYPE_ALARM -> Color(0xFFE53935)
    else -> Color(0xFF8E24AA)
}

/** 特價期間（由資訊消息建立的行程）在行事曆上的顏色 */
val dealColor = Color(0xFF2E7D32)

/** 行事曆上的顏色：特價行程用綠色，其他依類別 */
fun itemColor(item: Item): Color = if (item.feedId.isNotBlank()) dealColor else typeColor(item.type)
