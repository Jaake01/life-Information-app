package com.jaake.lifeapp.sync

import android.content.Context
import android.os.UserManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.jaake.lifeapp.AppPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 同步時機：打開 APP、收到 FCM 同步訊號、本機修改後、每 30 分鐘背景一次。
 * 都帶「有網路」條件，所以離線時的修改會在網路恢復後自動送出。
 */
object SyncScheduler {
    const val KEY_REQUESTED_AT = "requested_at"
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun requestSync(context: Context) {
        // 剛開機還沒解鎖時，API 設定和 WorkManager 都還讀不到；解鎖後開機廣播會再同步
        if (context.getSystemService(UserManager::class.java)?.isUserUnlocked == false) return
        if (!ApiConfig.isSet(context)) return // 單機使用，不用同步
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(network)
            .setInputData(workDataOf(KEY_REQUESTED_AT to System.currentTimeMillis()))
            .build()
        // APPEND_OR_REPLACE：同步進行中又有新修改時，排在後面再跑一次，不會中斷正在跑的那次
        WorkManager.getInstance(context).enqueueUniqueWork("sync-now", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    fun ensurePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
            .setConstraints(network)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("sync-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            AppPrefs.load(applicationContext)
            SyncEngine.sync(applicationContext, inputData.getLong(SyncScheduler.KEY_REQUESTED_AT, Long.MAX_VALUE))
            Result.success()
        } catch (e: IOException) {
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        } catch (e: Exception) {
            Result.failure()
        }
    }
}
