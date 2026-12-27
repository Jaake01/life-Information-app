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
import com.jaake.lifeapp.data.Recurrence
import com.jaake.lifeapp.data.Times
import java.time.Instant
import java.time.ZonedDateTime

/**
 * 所有提醒都在手機本機用精準鬧鐘排程（setAlarmClock）。
 * 重複提醒只排下一次，響完再排下一次。
 */
object ReminderScheduler {
    const val EXTRA_ID = "item_id"
    const val EXTRA_SCHEDULED_AT = "scheduled_at"

    /** 舊版只記 id；新版記「id → 時間」，才知道哪些該響卻沒響 */
    private const val KEY_SCHEDULED_LEGACY = "scheduled_ids"
    private const val KEY_ALARMS = "alarms"
    private const val KEY_SNOOZES = "snoozes"

    /** 系統限制每個 APP 最多 500 個鬧鐘，超過會直接當掉。只排最近的，每次響完或同步後再補。 */
    private const val MAX_ALARMS = 100

    /** 時間剛過這麼久以內，鬧鐘可能還在路上，先不當成漏掉 */
    private const val GRACE_MS = 3 * 60_000L

    /** 漏掉太久的就不補通知了 */
    private const val MISSED_MAX_MS = 3 * 24 * 3600_000L

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    /** 下一次要響的時間，包含「稍後提醒」。 */
    fun nextTrigger(context: Context, item: Item, after: ZonedDateTime): ZonedDateTime? {
        val regular = Recurrence.nextTrigger(item, after)
        val snoozed = Store.longMap(context, KEY_SNOOZES)[item.id]
            ?.let { Instant.ofEpochMilli(it).atZone(Times.zone) }
            ?.takeIf { it.isAfter(after) && !item.deleted && !item.isFinished }
        return listOfNotNull(regular, snoozed).minOrNull()
    }

    /**
     * 依目前的資料重排全部提醒。
     * @param afterBoot 剛開機：系統已清掉所有鬧鐘，時間過了的一定沒響，不用等緩衝時間
     */
    @Synchronized
    fun rescheduleAll(context: Context, afterBoot: Boolean = false) {
        val now = Times.now()
        val nowMs = System.currentTimeMillis()
        val items = Db.get(context).all().map { it.item }
        val byId = items.associateBy { it.id }
        val previous = Store.longMap(context, KEY_ALARMS)
        val snoozes = Store.longMap(context, KEY_SNOOZES)

        val inFlight = HashMap<String, Long>()
        val missed = ArrayList<Pair<Item, Long>>()
        for ((id, at) in previous) {
            if (at > nowMs) continue
            val item = byId[id] ?: continue
            if (item.deleted || item.isFinished) continue
            val before = Instant.ofEpochMilli(at - 1000).atZone(Times.zone)
            val stillWanted = snoozes[id] == at || Recurrence.nextTrigger(item, before)?.toInstant()?.toEpochMilli() == at
            if (!stillWanted) continue
            if (!afterBoot && nowMs - at < GRACE_MS) inFlight[id] = at
            else if (nowMs - at < MISSED_MAX_MS) missed += item to at
        }

        val upcoming = items.asSequence()
            .filter { it.id !in inFlight }
            .mapNotNull { item -> nextTrigger(context, item, now)?.let { item.id to it.toInstant().toEpochMilli() } }
            .sortedBy { it.second }
            .take(MAX_ALARMS)
            .toList()
        upcoming.forEach { (id, at) -> schedule(context, id, at) }

        val keep = inFlight + upcoming.toMap()
        (previous.keys + Store.stringSet(context, KEY_SCHEDULED_LEGACY) - keep.keys).forEach { cancel(context, it) }
        Store.putLongMap(context, KEY_ALARMS, keep)
        Store.putLongMap(context, KEY_SNOOZES, snoozes.filterValues { it > nowMs - GRACE_MS })
        Store.putStringSet(context, KEY_SCHEDULED_LEGACY, emptySet())

        missed.forEach { (item, at) ->
            Store.appendLog(context, Store.KEY_ALARM_LOG, "⚠ 補發錯過的提醒：${item.displayTitle}（原定 ${Store.fmt(at)}）")
            ReminderNotifier.show(context, item, at, missed = true)
        }
    }

    /** 提醒已經響了：從待響清單拿掉，避免之後被當成漏掉。 */
    @Synchronized
    fun markFired(context: Context, id: String) {
        Store.putLongMap(context, KEY_ALARMS, Store.longMap(context, KEY_ALARMS) - id)
        val nowMs = System.currentTimeMillis()
        Store.putLongMap(context, KEY_SNOOZES, Store.longMap(context, KEY_SNOOZES).filter { it.key != id || it.value > nowMs })
    }

    /** 稍後提醒：只存在手機上，不改試算表裡的時間。 */
    fun snooze(context: Context, id: String, minutes: Int) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        synchronized(this) { Store.putLongMap(context, KEY_SNOOZES, Store.longMap(context, KEY_SNOOZES) + (id to at)) }
        Store.appendLog(context, Store.KEY_ALARM_LOG, "💤 稍後提醒：$minutes 分鐘後")
        rescheduleAll(context)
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
