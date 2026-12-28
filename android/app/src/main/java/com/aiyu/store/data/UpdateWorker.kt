package com.aiyu.store.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aiyu.store.store
import java.util.concurrent.TimeUnit

/** Looks once a day whether installed apps have a new version, and says so. It installs nothing. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = applicationContext.store
        store.refresh()
        if (store.load.value != Load.Ready) return Result.retry()
        val own = store.own(store.catalog.value, store.channels.value)?.takeIf { it.status == Status.Update && it.build?.version != store.skipped }
        val waiting = listOfNotNull(own?.app) + store.catalog.value.filter { it.id != store.self && Store.view(it, store.installed.value[it.id], store.channels.value[it.id]).status == Status.Update }
        if (!store.visible) Notices.updates(applicationContext, waiting.map { it.name })
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val work = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .setInitialDelay(1, TimeUnit.DAYS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("updates", ExistingPeriodicWorkPolicy.KEEP, work)
        }
    }
}
