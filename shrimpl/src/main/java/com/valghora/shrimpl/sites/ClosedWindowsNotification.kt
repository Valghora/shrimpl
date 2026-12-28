package com.valghora.shrimpl.sites

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.icu.text.ListFormatter
import androidx.core.app.NotificationCompat
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.windows.ClosedWindows

/** Tells of web apps that closed while no window of Shrimpl's shows (docs/SHRIMPL_SPEC.md R16.9): selecting it opens My Apps, and Reopen reopens them. */
class ClosedWindowsNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Nothing without the notification permission, which Shrimpl doesn't ask for because of this. */
    fun show(closed: ClosedApps) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.closed_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val title = if (closed.why == ClosedWindows.Why.UPDATE) R.string.closed_update_title else R.string.closed_title
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_shrimpl)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(context.getString(title))
            .setContentText(namesOf(context, closed.apps + closed.again))
            .setContentIntent(open(null))
            .setAutoCancel(true)
        if (closed.apps.isNotEmpty()) notification.addAction(0, context.getString(R.string.action_reopen), open(ShrimplActivity.ACTION_REOPEN))
        manager.notify(TAG, 0, notification.build())
    }

    fun withdraw() = manager.cancel(TAG, 0)

    private fun open(action: String?) = PendingIntent.getActivity(
        context,
        if (action == null) 0 else 1,
        Intent(context, ShrimplActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL = "closed-web-apps"
        private const val TAG = "closed-web-apps"
        private const val NAMED = 3

        /** The names of [apps] in a sentence, the first few and how many more: "Figma, Notion, Telegram and 2 more". */
        fun namesOf(context: Context, apps: List<WebAppRecord>): String {
            val names = apps.map { it.profile.name }
            val more = names.size - NAMED
            val parts = if (more > 1) names.take(NAMED) + context.resources.getQuantityString(R.plurals.closed_more, more, more) else names
            return ListFormatter.getInstance(context.resources.configuration.locales[0]).format(parts)
        }
    }
}
