package com.jaake.lifeapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.google.firebase.messaging.FirebaseMessaging
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.sync.SyncEngine
import com.jaake.lifeapp.sync.SyncScheduler
import com.jaake.lifeapp.ui.LifeApp
import com.jaake.lifeapp.ui.LifeTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_ID = "open_id"
        const val FCM_TOPIC = "sync"
        private const val REQ_NOTIF = 10

        /** 從通知點進來要打開的那一筆 */
        val openRequest = MutableStateFlow<String?>(null)

        /** 每次回到前景 +1，讓設定頁重新檢查權限狀態 */
        val resumeTick = MutableStateFlow(0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifications.ensureChannels(this)
        Repo.reload(this)
        SyncEngine.loadStatus(this)
        SyncScheduler.ensurePeriodic(this)
        SyncScheduler.requestSync(this)
        initFcm()
        handleIntent(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
        setContent { LifeTheme { LifeApp() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.value++
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_OPEN_ID)?.let { openRequest.value = it }
    }

    private fun initFcm() {
        val fm = FirebaseMessaging.getInstance()
        fm.token.addOnCompleteListener { task ->
            if (task.isSuccessful) Store.prefs(this).edit().putString(Store.KEY_FCM_TOKEN, task.result).apply()
        }
        fm.subscribeToTopic(FCM_TOPIC).addOnCompleteListener { task ->
            Store.prefs(this).edit().putBoolean(Store.KEY_TOPIC_OK, task.isSuccessful).apply()
        }
    }
}
