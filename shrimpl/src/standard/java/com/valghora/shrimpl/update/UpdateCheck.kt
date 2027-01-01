package com.valghora.shrimpl.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.update.Release
import com.valghora.shrimpl.core.update.UpdateFrequency
import java.util.concurrent.TimeUnit

/**
 * The background check (docs/SHRIMPL_SPEC.md R14.2): asks for the latest release and, for a newer one
 * neither announced nor dismissed yet, posts the update notification (R14.5).
 */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Only the standard build schedules this worker, and its container always holds Updates.
        val updates = applicationContext.container.updates as? Updates ?: return Result.success()
        val result = updates.check()
        val known = maxOf(updates.notifiedCode, updates.status.value.dismissedCode)
        if (result is UpdateResult.Available && result.release.code > known) {
            if (UpdateNotification.show(applicationContext, result.release)) updates.notifiedCode = result.release.code
        }
        return Result.success()
    }
}

/** Schedules the background check from Check for updates (R14.2); Disabled stops it. */
object UpdateSchedule {
    /** The background check's unique work name. */
    internal const val WORK = "update-check"

    fun apply(context: Context, frequency: UpdateFrequency) {
        val work = WorkManager.getInstance(context)
        if (frequency == UpdateFrequency.DISABLED) {
            work.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(frequency.hours, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        // UPDATE keeps the schedule's timing when nothing changed and takes a new frequency when it did.
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}

/**
 * The update notification (R14.5), on its own "Updates" channel: selecting it opens Shrimpl's
 * Settings, and its Update action opens them and starts the update. [withdraw] takes it away once the update was
 * dealt with elsewhere.
 */
object UpdateNotification {
    const val CHANNEL = "updates"
    private const val ID = 1

    /** Whether the notification could be posted; Android drops it without the notification permission. */
    fun show(context: Context, release: Release): Boolean {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT))
        fun open(intent: Intent, request: Int) = PendingIntent.getActivity(
            context,
            request,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val settings = Intent(context, ShrimplActivity::class.java)
            .setAction(ShrimplActivity.ACTION_SHOW_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_shrimpl)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(context.getString(R.string.update_notification_title, release.version))
            .setContentText(context.getString(R.string.update_notification_text))
            .setContentIntent(open(settings, 0))
            .addAction(0, context.getString(R.string.action_update), open(Intent(context, UpdateActionActivity::class.java), 1))
            .setAutoCancel(true)
            .build()
        manager.notify(ID, notification)
        return true
    }

    fun withdraw(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}
