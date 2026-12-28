package com.aiyu.store.data

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aiyu.store.MainActivity
import com.aiyu.store.R

/** Everything the store puts into the notification shade. */
object Notices {
    const val PROGRESS = 1
    private const val UPDATES = 2
    private const val DOWNLOADS = "downloads"
    private const val NEWS = "updates"

    fun createChannels(context: Context) = NotificationManagerCompat.from(context).createNotificationChannelsCompat(
        listOf(
            NotificationChannelCompat.Builder(DOWNLOADS, NotificationManagerCompat.IMPORTANCE_LOW).setName(context.getString(R.string.channel_downloads)).build(),
            NotificationChannelCompat.Builder(NEWS, NotificationManagerCompat.IMPORTANCE_DEFAULT).setName(context.getString(R.string.channel_updates)).build(),
        ),
    )

    fun allowed(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @Suppress("MissingPermission") // allowed() is the check
    fun show(context: Context, id: Int, notice: Notification) {
        if (allowed(context)) NotificationManagerCompat.from(context).notify(id, notice)
    }

    fun progress(context: Context, names: String, percent: Int): Notification = NotificationCompat.Builder(context, DOWNLOADS)
        .setSmallIcon(R.drawable.ic_notice)
        .setContentTitle(names)
        .setSubText("$percent %")
        .setProgress(100, percent, false)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(open(context))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    /** Android wants the person to agree, and the store is not on the screen to ask. */
    fun confirm(context: Context, id: String, name: String, ask: Intent) {
        val tap = PendingIntent.getActivity(context, id.hashCode(), ask, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice = NotificationCompat.Builder(context, NEWS).setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(context.getString(R.string.notice_confirm, name)).setContentText(context.getString(R.string.notice_confirm_text))
            .setContentIntent(tap).setAutoCancel(true).build()
        show(context, id.hashCode(), notice)
    }

    fun clear(context: Context, id: String) = NotificationManagerCompat.from(context).cancel(id.hashCode())

    fun updates(context: Context, names: List<String>) {
        val manager = NotificationManagerCompat.from(context)
        if (names.isEmpty()) return manager.cancel(UPDATES)
        val notice = NotificationCompat.Builder(context, NEWS).setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(context.resources.getQuantityString(R.plurals.updates_ready, names.size, names.size)).setContentText(names.joinToString())
            .setContentIntent(open(context, updates = true)).setAutoCancel(true).setOnlyAlertOnce(true).build()
        show(context, UPDATES, notice)
    }

    private fun open(context: Context, updates: Boolean = false): PendingIntent = PendingIntent.getActivity(
        context, if (updates) 1 else 0,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.UPDATES, updates),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
