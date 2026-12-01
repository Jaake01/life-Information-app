package com.jaake.lifeapp.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Times
import java.time.ZonedDateTime

/**
 * 所有提醒都在手機本機用精準鬧鐘排程（setAlarmClock）。
 * 重複提醒只排下一次，響完再排下一次。
 */
object ReminderScheduler {
    const val EXTRA_ID = "item_id"
    const val EXTRA_SCHEDULED_AT = "scheduled_at"
    private const val KEY_SCHEDULED = "scheduled_ids"

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    /** 下一次要響的時間；沒有就回傳 null。 */
    fun nextTrigger(item: Item, after: ZonedDateTime): ZonedDateTime? {
        if (item.deleted) return null
        if (item.type == Item.TYPE_TASK && item.done) return null
        val base = item.remind ?: return null
        val rule = RRule.parse(item.repeat)
        return if (rule == null) base.takeIf { it.isAfter(after) } else rule.next(base, after)
    }

    @Synchronized
    fun rescheduleAll(context: Context) {
        val now = Times.now()
        val items = Db.get(context).all().map { it.item }
        val scheduled = HashSet<String>()
        for (item in items) {
            val at = nextTrigger(item, now) ?: continue
            schedule(context, item.id, at.toInstant().toEpochMilli())
            scheduled += item.id
        }
        (Store.stringSet(context, KEY_SCHEDULED) - scheduled).forEach { cancel(context, it) }
        Store.putStringSet(context, KEY_SCHEDULED, scheduled)
    }

    private fun schedule(context: Context, id: String, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val op = operation(context, id, at)
        if (canScheduleExact(context)) {
            val show = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), op)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        }
    }

    private fun cancel(context: Context, id: String) {
        context.getSystemService(AlarmManager::class.java).cancel(operation(context, id, 0L))
    }

    /** 用 data URI 區分每一筆的 PendingIntent */
    private fun operation(context: Context, id: String, at: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ReminderReceiver::class.java)
                .setData(Uri.parse("lifeapp://remind/$id"))
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_SCHEDULED_AT, at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
