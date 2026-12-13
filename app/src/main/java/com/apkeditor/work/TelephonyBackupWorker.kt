package com.apkeditor.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.apkeditor.recovery.TelephonyBackup
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

class TelephonyBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val calls = TelephonyBackup.readCalls(applicationContext)
        val sms = TelephonyBackup.readSms(applicationContext)
        if (calls.isEmpty() && sms.isEmpty() && !TelephonyBackup.canReadCalls(applicationContext) && !TelephonyBackup.canReadSms(applicationContext)) {
            return Result.success()
        }
        TelephonyBackup.export(applicationContext, calls, sms)
        return Result.success()
    }

    companion object {
        private const val NAME = "telephony-backup"

        fun scheduled(context: Context) =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NAME)
                .map { work -> work.any { !it.state.isFinished } }

        fun schedule(context: Context, enabled: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (!enabled) {
                manager.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<TelephonyBackupWorker>(1, TimeUnit.DAYS).build()
            manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
