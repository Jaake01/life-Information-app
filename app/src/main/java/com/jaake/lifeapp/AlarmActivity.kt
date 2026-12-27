package com.jaake.lifeapp

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.reminder.ReminderNotifier
import com.jaake.lifeapp.reminder.ReminderScheduler
import com.jaake.lifeapp.reminder.Ringing
import com.jaake.lifeapp.ui.AlarmScreen
import com.jaake.lifeapp.ui.theme.LifeTheme

/** 鎖定畫面上也會顯示的鬧鐘畫面。不用解鎖就能停止或稍後提醒。 */
class AlarmActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_BODY = "body"

        fun intent(context: Context, id: String, title: String, body: String, scheduledAt: Long): Intent =
            Intent(context, AlarmActivity::class.java)
                .setData(Uri.parse("lifeapp://alarm/$id"))
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_BODY, body)
                .putExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false // 三鍵導覽列不要多一條白底
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        AppPrefs.load(this)
        if (savedInstanceState == null) accept(intent)

        setContent {
            val ringing by ReminderNotifier.ringing.collectAsState()
            // 全部停掉（包含從通知按停止）就關閉畫面
            LaunchedEffect(ringing.isEmpty()) { if (ringing.isEmpty()) finish() }
            BackHandler { } // 避免誤觸返回而找不到停止按鈕
            LifeTheme {
                AlarmScreen(
                    ringing = ringing,
                    snoozeDefault = AppPrefs.current.snoozeMinutes,
                    locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true,
                    onStop = { ringing.forEach { ReminderNotifier.dismiss(this, it.id) } },
                    onSnooze = { minutes ->
                        val ids = ringing.map { it.id }
                        ids.forEach { ReminderNotifier.dismiss(this, it) }
                        val app = applicationContext
                        Repo.background { ids.forEach { ReminderScheduler.snooze(app, it, minutes) } }
                    },
                )
            }
        }
    }

    /** 前一個鬧鐘還在響，下一個又到了：加進同一個畫面 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        accept(intent)
    }

    private fun accept(intent: Intent) {
        val id = intent.data?.lastPathSegment ?: return
        ReminderNotifier.addRinging(
            Ringing(
                id, intent.getStringExtra(EXTRA_TITLE) ?: "鬧鐘", intent.getStringExtra(EXTRA_BODY).orEmpty(),
                intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis()),
            )
        )
    }
}
