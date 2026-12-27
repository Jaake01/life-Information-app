package com.jaake.lifeapp.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Lunar
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Schedule
import com.jaake.lifeapp.data.Times

/** 桌面小工具：今天的行程與待辦，點一筆直接打開，右上角 ＋ 快速新增。 */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Repo.background {
            try {
                refresh(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val MAX_ROWS = 6

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, build(context, Db.get(context).all().map { it.item }.filter { !it.deleted }))
        }

        internal fun build(context: Context, items: List<Item>): RemoteViews {
            val now = Times.now()
            val today = now.toLocalDate()
            val plan = Schedule.today(items, now)
            val rows = plan.overdue.map { it to "逾期 ${Times.date(it.anchor!!.toLocalDate(), today)}" } +
                plan.occurrences.map { o -> o.item to if (o.item.allDay) "整天" else Times.time(o.start) }

            val root = RemoteViews(context.packageName, R.layout.widget_today)
            root.setTextViewText(R.id.widget_date, "${today.monthValue} 月 ${today.dayOfMonth} 日 ${Times.weekday(today)}")
            val lunar = Lunar.of(today)
            root.setTextViewText(R.id.widget_lunar, lunar.festival ?: lunar.full)
            root.removeAllViews(R.id.widget_rows)
            rows.take(MAX_ROWS).forEach { (item, time) ->
                val row = RemoteViews(context.packageName, R.layout.widget_row)
                row.setTextViewText(R.id.row_time, time)
                row.setTextViewText(R.id.row_title, item.displayTitle)
                row.setInt(R.id.row_bar, "setBackgroundResource", when (item.type) {
                    Item.TYPE_EVENT -> if (item.feedId.isNotBlank()) R.drawable.widget_bar_deal else R.drawable.widget_bar_event
                    Item.TYPE_ALARM -> R.drawable.widget_bar_alarm
                    Item.TYPE_NOTE -> R.drawable.widget_bar_note
                    else -> R.drawable.widget_bar_task
                })
                row.setOnClickPendingIntent(R.id.row_root, activity(context, item.id.hashCode(), Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ID, item.id)))
                root.addView(R.id.widget_rows, row)
            }
            root.setViewVisibility(R.id.widget_empty, if (rows.isEmpty()) View.VISIBLE else View.GONE)
            root.setViewVisibility(R.id.widget_more, if (rows.size > MAX_ROWS) View.VISIBLE else View.GONE)
            root.setTextViewText(R.id.widget_more, "還有 ${rows.size - MAX_ROWS} 件")
            root.setOnClickPendingIntent(R.id.widget_root, activity(context, 1, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 0)))
            root.setOnClickPendingIntent(R.id.widget_add, activity(context, 2, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_QUICK_ADD)))
            return root
        }

        private fun activity(context: Context, code: Int, intent: Intent): PendingIntent = PendingIntent.getActivity(
            context, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
