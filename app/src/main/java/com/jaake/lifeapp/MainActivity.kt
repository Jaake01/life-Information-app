package com.jaake.lifeapp

import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.google.firebase.messaging.FirebaseMessaging
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.sync.SyncEngine
import com.jaake.lifeapp.sync.SyncScheduler
import com.jaake.lifeapp.ui.LifeApp
import com.jaake.lifeapp.ui.theme.LifeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** 從 APP 外面進來要做的事：點通知、長按圖示的捷徑、小工具、別的 APP 分享文字 */
sealed interface LaunchRequest {
    data class Open(val id: String) : LaunchRequest
    data class QuickAdd(val type: String) : LaunchRequest
    data class NewNote(val item: Item) : LaunchRequest
    data class Tab(val index: Int) : LaunchRequest
    /** 特價通知按「加入行事曆」 */
    data class AddFeed(val entry: FeedEntry) : LaunchRequest
}

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_ID = "open_id"
        const val EXTRA_TAB = "tab"
        const val TAB_FEED = 4
        /** 一則特價消息的 JSON，打開預填好的新行程 */
        const val EXTRA_ADD_FEED = "add_feed"
        const val ACTION_QUICK_ADD = "com.jaake.lifeapp.QUICK_ADD"
        const val ACTION_NEW_NOTE = "com.jaake.lifeapp.NEW_NOTE"
        const val EXTRA_TYPE = "type"
        const val FCM_TOPIC = "sync"

        val launchRequest = MutableStateFlow<LaunchRequest?>(null)

        /** 每次回到前景 +1，讓設定頁重新檢查權限狀態 */
        val resumeTick = MutableStateFlow(0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false // 三鍵導覽列不要多一條白底
        super.onCreate(savedInstanceState)
        AppPrefs.load(this)
        Notifications.ensureChannels(this)
        val app = applicationContext
        Repo.background {
            // 每次打開都重排一次：被系統強制停止後，鬧鐘會被清掉
            Repo.afterChange(app)
            SyncEngine.loadStatus(app)
            SyncScheduler.ensurePeriodic(app)
        }
        initFcm()
        // 轉螢幕方向會重建畫面，不要把同一個要求再做一次
        if (savedInstanceState == null) handleIntent(intent)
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
        intent ?: return
        // 按通知上的按鈕打開 APP 時，系統不會自動收掉通知
        if (intent.hasExtra(FeedNotifier.EXTRA_NOTIF_ID))
            getSystemService(NotificationManager::class.java).cancel(intent.getIntExtra(FeedNotifier.EXTRA_NOTIF_ID, 0))
        val id = intent.getStringExtra(EXTRA_OPEN_ID)
        val request = when {
            id != null -> LaunchRequest.Open(id)
            intent.action == ACTION_QUICK_ADD -> LaunchRequest.QuickAdd(
                intent.getStringExtra(EXTRA_TYPE)?.takeIf { it in Item.TYPE_LABELS } ?: Item.TYPE_TASK
            )
            intent.action == ACTION_NEW_NOTE -> LaunchRequest.NewNote(Repo.newItem(Item.TYPE_NOTE))
            intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                if (text.isBlank() && subject.isBlank()) null
                else LaunchRequest.NewNote(Repo.newItem(Item.TYPE_NOTE).copy(title = subject.take(200), body = text.take(Item.MAX_BODY)))
            }
            intent.hasExtra(EXTRA_ADD_FEED) -> runCatching { FeedEntry.fromJson(JSONObject(intent.getStringExtra(EXTRA_ADD_FEED)!!)) }.getOrNull()?.let { LaunchRequest.AddFeed(it) }
            intent.hasExtra(EXTRA_TAB) -> LaunchRequest.Tab(intent.getIntExtra(EXTRA_TAB, 0).coerceIn(0, TAB_FEED))
            else -> null
        }
        if (request != null) launchRequest.value = request
    }

    private fun initFcm() {
        val app = applicationContext
        val fm = FirebaseMessaging.getInstance()
        fm.token.addOnCompleteListener { task ->
            if (task.isSuccessful) Store.prefs(app).edit().putString(Store.KEY_FCM_TOKEN, task.result).apply()
        }
        fm.subscribeToTopic(FCM_TOPIC).addOnCompleteListener { task ->
            Store.prefs(app).edit().putBoolean(Store.KEY_TOPIC_OK, task.isSuccessful).apply()
        }
    }
}
