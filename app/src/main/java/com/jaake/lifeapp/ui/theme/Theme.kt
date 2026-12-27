package com.jaake.lifeapp.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.DarkMode
import com.jaake.lifeapp.data.Item

/** 一種類別的顏色：strong 給圖示與色條，container／onContainer 給色塊與上面的字 */
@Immutable
data class Accent(val strong: Color, val container: Color, val onContainer: Color)

@Immutable
data class AppColors(
    val dark: Boolean,
    val event: Accent,
    val task: Accent,
    val alarm: Accent,
    val note: Accent,
    val deal: Accent,
    val holiday: Color,
) {
    /** 特價消息建立的行程用綠色，其他依類別 */
    fun of(item: Item): Accent = if (item.feedId.isNotBlank()) deal else of(item.type)

    fun of(type: String): Accent = when (type) {
        Item.TYPE_EVENT -> event
        Item.TYPE_TASK -> task
        Item.TYPE_ALARM -> alarm
        else -> note
    }
}

private val LightColors = AppColors(
    dark = false,
    event = Accent(Color(0xFF2F6BC4), Color(0xFFDCE8FB), Color(0xFF17407D)),
    task = Accent(Color(0xFFB26A00), Color(0xFFFCE9CB), Color(0xFF6B3F00)),
    alarm = Accent(Color(0xFFC23B4B), Color(0xFFFBDFE1), Color(0xFF7D1826)),
    note = Accent(Color(0xFF7A55B0), Color(0xFFEBE2F8), Color(0xFF4A2B78)),
    deal = Accent(Color(0xFF2E7D4F), Color(0xFFD9F0DF), Color(0xFF14502E)),
    holiday = Color(0xFFC23B4B),
)

private val DarkColors = AppColors(
    dark = true,
    event = Accent(Color(0xFF8DB6F5), Color(0xFF203A60), Color(0xFFD5E4FC)),
    task = Accent(Color(0xFFF0B45E), Color(0xFF4D3410), Color(0xFFFCE3BC)),
    alarm = Accent(Color(0xFFF2929C), Color(0xFF58252D), Color(0xFFFBD9DC)),
    note = Accent(Color(0xFFC3A6EE), Color(0xFF3E2D5C), Color(0xFFE9DDFB)),
    deal = Accent(Color(0xFF8BD3A3), Color(0xFF1D4730), Color(0xFFCFF1DA)),
    holiday = Color(0xFFF2929C),
)

val LocalAppColors = staticCompositionLocalOf { LightColors }

/** 便條底色。代號存進資料，實際顏色依淺色／深色模式決定。 */
class NoteTint(val id: String, val label: String, val light: Color, val dark: Color)

val NOTE_TINTS = listOf(
    NoteTint("", "預設", Color.Unspecified, Color.Unspecified),
    NoteTint("lemon", "檸檬", Color(0xFFFBF0B8), Color(0xFF4A4216)),
    NoteTint("peach", "蜜桃", Color(0xFFFCE0CC), Color(0xFF55351F)),
    NoteTint("rose", "玫瑰", Color(0xFFFADBE2), Color(0xFF56293A)),
    NoteTint("lilac", "丁香", Color(0xFFE9DFF7), Color(0xFF3D3156)),
    NoteTint("sky", "天空", Color(0xFFD6E7F9), Color(0xFF213C57)),
    NoteTint("mint", "薄荷", Color(0xFFD2EFE0), Color(0xFF1E4536)),
    NoteTint("sand", "砂岩", Color(0xFFE9E4DA), Color(0xFF413C33)),
)

@Composable
fun noteTint(id: String, default: Color = MaterialTheme.colorScheme.surfaceContainerLow): Color {
    val t = NOTE_TINTS.firstOrNull { it.id == id && id.isNotEmpty() } ?: return default
    return if (LocalAppColors.current.dark) t.dark else t.light
}

private val centered = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** 中文字比英文方正、筆畫多，行高放寬、字距不加 */
private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, lineHeightStyle = centered)

private val AppTypography = Typography(
    displayLarge = style(56, 62, FontWeight.Light),
    displayMedium = style(44, 50, FontWeight.Light),
    displaySmall = style(34, 42, FontWeight.Medium),
    headlineLarge = style(28, 38, FontWeight.Bold),
    headlineMedium = style(24, 34, FontWeight.Bold),
    headlineSmall = style(21, 30, FontWeight.Bold),
    titleLarge = style(20, 28, FontWeight.Bold),
    titleMedium = style(16, 24, FontWeight.Bold),
    titleSmall = style(14, 20, FontWeight.Bold),
    bodyLarge = style(16, 25),
    bodyMedium = style(14, 22),
    bodySmall = style(12, 18),
    labelLarge = style(14, 20, FontWeight.Medium),
    labelMedium = style(12, 16, FontWeight.Medium),
    labelSmall = style(11, 14, FontWeight.Medium),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun isDark(mode: DarkMode): Boolean = when (mode) {
    DarkMode.SYSTEM -> isSystemInDarkTheme()
    DarkMode.LIGHT -> false
    DarkMode.DARK -> true
}

@Composable
fun schemeOf(palette: String, dark: Boolean): ColorScheme {
    if (palette == PALETTE_DYNAMIC && Build.VERSION.SDK_INT >= 31) {
        val ctx = LocalContext.current
        return if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    }
    val p = PALETTES.firstOrNull { it.id == palette } ?: PALETTES.first()
    return if (dark) p.dark else p.light
}

@Composable
fun LifeTheme(content: @Composable () -> Unit) {
    val prefs by AppPrefs.flow.collectAsState()
    LifeTheme(prefs.palette, isDark(prefs.darkMode), content)
}

@Composable
fun LifeTheme(palette: String, dark: Boolean, content: @Composable () -> Unit) {
    val view = LocalView.current
    // APP 內的深淺色可以和系統不同，狀態列圖示的顏色要跟著 APP
    (view.context as? Activity)?.window?.let { window ->
        SideEffect {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalAppColors provides if (dark) DarkColors else LightColors) {
        MaterialTheme(colorScheme = schemeOf(palette, dark), typography = AppTypography, shapes = AppShapes, content = content)
    }
}
