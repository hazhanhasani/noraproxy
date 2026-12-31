package com.v2ray.ang.handler

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig

/** Upgrade compatibility with WorkManager rows created by older releases. */
object SubscriptionUpdater {
    fun sync(context: Context = AngApplication.application) {
        RemoteWorkManager.getInstance(context).cancelAllWorkByTag(AppConfig.SUBSCRIPTION_UPDATE_TASK_NAME)
    }

    fun syncOne(context: Context = AngApplication.application, subId: String) = cancelOne(context, subId)

    fun cancelOne(context: Context = AngApplication.application, subId: String) {
        RemoteWorkManager.getInstance(context).cancelUniqueWork("${AppConfig.SUBSCRIPTION_UPDATE_TASK_NAME}_$subId")
    }

    // WorkManager may start an old row before the first activity or boot receiver.
    class UpdateTask(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            sync(applicationContext)
            return Result.success()
        }
    }
}
