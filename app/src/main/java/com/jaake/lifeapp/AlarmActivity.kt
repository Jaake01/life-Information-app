package com.jaake.lifeapp

import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.jaake.lifeapp.reminder.ReminderScheduler

/** 鎖定畫面上也會顯示的鬧鐘畫面，按「停止」關掉鈴聲。 */
class AlarmActivity : Activity() {
    companion object {
        const val EXTRA_FIRED_AT = "fired_at"
        const val EXTRA_TITLE = "title"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val scheduled = intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, 0L)
        val fired = intent.getLongExtra(EXTRA_FIRED_AT, 0L)
        val diff = (fired - scheduled) / 1000.0

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        root.addView(TextView(this).apply {
            text = "⏰ " + (intent.getStringExtra(EXTRA_TITLE) ?: "鬧鐘")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "排定：${Store.fmt(scheduled)}\n實際：${Store.fmt(fired)}\n誤差：${"%+.1f".format(diff)} 秒"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 48)
        })
        root.addView(Button(this).apply {
            text = "停止"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setOnClickListener {
                getSystemService(NotificationManager::class.java)
                    .cancel(intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0))
                finish()
            }
        })
        setContentView(root)
    }
}
