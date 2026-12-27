package com.jaake.lifeapp

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class DarkMode(val label: String) { SYSTEM("跟隨系統"), LIGHT("淺色"), DARK("深色") }
enum class NoteLayout(val label: String) { GRID("瀑布流"), LIST("單欄卡片"), COMPACT("精簡清單") }
enum class MonthStyle(val label: String) { AGENDA("圓點＋當日清單"), TITLES("格子內顯示標題") }

/** 使用者可以自己選的外觀與習慣，在「設定 → 外觀」修改，立刻生效。 */
data class AppPrefs(
    val palette: String = "pine",
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val noteLayout: NoteLayout = NoteLayout.GRID,
    val monthStyle: MonthStyle = MonthStyle.AGENDA,
    val sundayFirst: Boolean = false,
    val showLunar: Boolean = true,
    /** 打開 APP 時的分頁：0 今天、1 記事、2 待辦、3 行事曆 */
    val startTab: Int = 0,
    val snoozeMinutes: Int = 10,
    /** 用文字快速新增行程時，提前幾分鐘提醒；-1 不提醒 */
    val eventLeadMinutes: Int = 10,
    val hideOnLockScreen: Boolean = false,
    val onboarded: Boolean = false,
) {
    companion object {
        private val _flow = MutableStateFlow(AppPrefs())
        val flow: StateFlow<AppPrefs> = _flow

        val current: AppPrefs get() = _flow.value

        /** 放在裝置加密儲存區：重開機還沒解鎖時，鬧鐘畫面也要讀得到。 */
        private fun prefs(context: Context): SharedPreferences =
            context.createDeviceProtectedStorageContext().getSharedPreferences("ui", Context.MODE_PRIVATE)

        fun load(context: Context): AppPrefs {
            val p = prefs(context)
            val d = AppPrefs()
            _flow.value = AppPrefs(
                palette = p.getString("palette", d.palette)!!,
                darkMode = enum(p, "darkMode", d.darkMode),
                noteLayout = enum(p, "noteLayout", d.noteLayout),
                monthStyle = enum(p, "monthStyle", d.monthStyle),
                sundayFirst = p.getBoolean("sundayFirst", d.sundayFirst),
                showLunar = p.getBoolean("showLunar", d.showLunar),
                startTab = p.getInt("startTab", d.startTab).coerceIn(0, MainActivity.TAB_FEED),
                snoozeMinutes = p.getInt("snoozeMinutes", d.snoozeMinutes),
                eventLeadMinutes = p.getInt("eventLeadMinutes", d.eventLeadMinutes),
                hideOnLockScreen = p.getBoolean("hideOnLockScreen", d.hideOnLockScreen),
                onboarded = p.getBoolean("onboarded", d.onboarded),
            )
            return _flow.value
        }

        fun update(context: Context, change: (AppPrefs) -> AppPrefs) {
            val n = change(_flow.value)
            _flow.value = n
            prefs(context).edit()
                .putString("palette", n.palette)
                .putString("darkMode", n.darkMode.name)
                .putString("noteLayout", n.noteLayout.name)
                .putString("monthStyle", n.monthStyle.name)
                .putBoolean("sundayFirst", n.sundayFirst)
                .putBoolean("showLunar", n.showLunar)
                .putInt("startTab", n.startTab)
                .putInt("snoozeMinutes", n.snoozeMinutes)
                .putInt("eventLeadMinutes", n.eventLeadMinutes)
                .putBoolean("hideOnLockScreen", n.hideOnLockScreen)
                .putBoolean("onboarded", n.onboarded)
                .apply()
        }

        private inline fun <reified T : Enum<T>> enum(p: SharedPreferences, key: String, default: T): T =
            enumValues<T>().firstOrNull { it.name == p.getString(key, null) } ?: default
    }
}
