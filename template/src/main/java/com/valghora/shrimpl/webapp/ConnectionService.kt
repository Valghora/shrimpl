package com.valghora.shrimpl.webapp

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt

/**
 * Stay connected (docs/TEMPLATE_SPEC.md T8.5): a foreground service that runs while any window of the
 * app is open, so Android doesn't freeze the process when the window is hidden and the page keeps its
 * connections, calls and audio. It holds no state and does no work of its own.
 */
class ConnectionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val types = foregroundTypes(this)
        try {
            startForeground(NOTIFICATION_ID, notification(), types)
            inForeground = true
            runningTypes = types
        } catch (e: ForegroundServiceStartNotAllowedException) {
            stopUnstarted(e)
        } catch (e: SecurityException) {
            // A type whose permission was revoked between the check and the start.
            stopUnstarted(e)
        }
        // A process Android ends takes its windows with it: nothing is left to keep connected.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        inForeground = false
        runningTypes = 0
        super.onDestroy()
    }

    private fun stopUnstarted(e: Exception) {
        Log.w(WebApp.profile.appId, "Stay connected couldn't start: ${e.message}")
        stopSelf()
    }

    /**
     * Quiet and ongoing; tapping it brings the app to the front, and Hide opens Android's settings for
     * its channel, since only the user can hide a foreground service's notification for good. Hidden
     * when notifications are off.
     */
    private fun notification() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_notify)
        .setColor(WebApp.profile.iconBackground.toColorInt())
        .setContentTitle(WebApp.profile.name)
        .setContentText(getString(R.string.notification_connected))
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setOngoing(true)
        .setShowWhen(false)
        .setSilent(true)
        .addAction(0, getString(R.string.action_hide_notification), channelSettingsIntent())
        .setContentIntent(launchIntent())
        .build()
        .also { createChannel() }

    private fun launchIntent(): PendingIntent {
        val launch = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun channelSettingsIntent(): PendingIntent {
        val settings = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(this, 1, settings, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL, getString(R.string.channel_connection), NotificationManager.IMPORTANCE_MIN)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL = "connection"

        /** Apart from the page's notifications, whose IDs count up from 1 or come from a tag (T7.4). */
        private const val NOTIFICATION_ID = Int.MIN_VALUE + 1

        /** Whether the service runs in the foreground, so Android keeps the app's process going. */
        @Volatile
        var inForeground = false
            private set

        /** The types the service last started with; 0 while it isn't running. */
        @Volatile
        private var runningTypes = 0

        /** The tasks, one per window, that hold the service; touched on the main thread only. */
        private val holders = mutableSetOf<Int>()

        /**
         * Starts the service for the window of [task], which is now visible, or refreshes its types after
         * a permission changed: Android allows both only while the app is in front (T8.5). A running
         * service with the same types is left alone, so a notification the user swiped away stays away.
         */
        fun hold(context: Context, task: Int) {
            holders += task
            if (inForeground && runningTypes == foregroundTypes(context)) return
            try {
                context.startForegroundService(Intent(context, ConnectionService::class.java))
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Log.w(WebApp.profile.appId, "Stay connected couldn't start: ${e.message}")
            }
        }

        /** The window of [task] closed; the service stops with the last one. */
        fun release(context: Context, task: Int) {
            if (!holders.remove(task) || holders.isNotEmpty()) return
            context.stopService(Intent(context, ConnectionService::class.java))
        }

        /**
         * Special use, plus the microphone and camera types while the app may use them, so a call keeps
         * them when hidden. A type needs both its foreground permission, which the builder leaves only
         * when the profile allows the device (docs/SHRIMPL_SPEC.md R7.3), and the runtime permission.
         */
        internal fun foregroundTypes(context: Context): Int {
            fun granted(permission: String) =
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (granted(Manifest.permission.FOREGROUND_SERVICE_MICROPHONE) && granted(Manifest.permission.RECORD_AUDIO)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (granted(Manifest.permission.FOREGROUND_SERVICE_CAMERA) && granted(Manifest.permission.CAMERA)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            return types
        }
    }
}
