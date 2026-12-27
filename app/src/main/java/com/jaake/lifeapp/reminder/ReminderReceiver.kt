package com.jaake.lifeapp.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.Repo

/** 提醒時間到：跳通知（鬧鐘類全螢幕響鈴），之後排下一次。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val id = intent.getStringExtra(ReminderScheduler.EXTRA_ID) ?: intent.data?.lastPathSegment ?: return
        val scheduled = intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, now)
        AppPrefs.load(context)
        ReminderScheduler.markFired(context, id)
        val item = Db.get(context).get(id)?.item
        if (item != null && !item.deleted && !item.isFinished) {
            val diffSec = (now - scheduled) / 1000.0
            Store.appendLog(
                context, Store.KEY_ALARM_LOG,
                "🔔 ${item.displayTitle}：排定 ${Store.fmt(scheduled)}，誤差 ${"%+.1f".format(diffSec)} 秒" +
                    if (kotlin.math.abs(diffSec) > 60) "  ❌ 超過 1 分鐘" else ""
            )
            ReminderNotifier.show(context, item, scheduled)
        }
        ReminderScheduler.rescheduleAll(context)
    }
}

/** 通知上的按鈕：完成、稍後提醒、停止鬧鐘。 */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment ?: return
        AppPrefs.load(context)
        ReminderNotifier.dismiss(context, id)
        val action = intent.action
        val pending = goAsync()
        Repo.background {
            try {
                when (action) {
                    ACTION_DONE -> if (Repo.get(context, id)?.done == false) Repo.toggleDoneNow(context, id)
                    ACTION_SNOOZE -> ReminderScheduler.snooze(context, id, AppPrefs.current.snoozeMinutes)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DONE = "com.jaake.lifeapp.DONE"
        const val ACTION_SNOOZE = "com.jaake.lifeapp.SNOOZE"
        const val ACTION_STOP = "com.jaake.lifeapp.STOP"
    }
}
