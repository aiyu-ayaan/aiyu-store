package com.aiyu.store.data

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.aiyu.store.R
import com.aiyu.store.store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Keeps the store alive while it downloads and shows how far it is. The work itself is in [Store]. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, Notices.PROGRESS, Notices.progress(this, getString(R.string.downloading), 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        watching?.cancel()
        watching = scope.launch {
            combine(store.jobs, store.catalog) { jobs, apps ->
                val running = jobs.filterValues { it.active }
                val names = apps.filter { it.id in running }.joinToString { it.name }
                if (running.isEmpty()) null else names to (running.values.map { it.done }.average() * 100).toInt()
            }.distinctUntilChanged().collect { shown ->
                if (shown != null) {
                    Notices.show(this@DownloadService, Notices.PROGRESS, Notices.progress(this@DownloadService, shown.first, shown.second))
                } else {
                    ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 ends this kind of service after six hours a day. The download goes on as long as the app lives. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() = scope.cancel()
}
