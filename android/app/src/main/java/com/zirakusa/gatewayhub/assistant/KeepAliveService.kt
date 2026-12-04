package com.zirakusa.gatewayhub.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.zirakusa.gatewayhub.ArkaLaunch
import com.zirakusa.gatewayhub.R

/** Keeps Arka alive in the background so IPC calls from the family apps always find Lucía. */
class KeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            alive = false
            ArkaTile.requestUpdate(this)
            stopSelf()
            return START_NOT_STICKY
        }
        alive = true
        @Suppress("InlinedApi")
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        runCatching { ServiceCompat.startForeground(this, ID, notification(), type) }
        return START_STICKY
    }

    override fun onDestroy() {
        alive = false
        ArkaTile.requestUpdate(this)
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.keep_alive_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, ArkaLaunch.assistant(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lucia)
            .setContentTitle(getString(R.string.keep_alive_title))
            .setContentText(getString(R.string.keep_alive_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.keep_alive_stop), stop)
            .setOngoing(true).setSilent(true).build()
    }

    companion object {
        @Volatile var alive = false
            internal set
        private const val ID = 7_302
        private const val CHANNEL = "keep_alive"
        const val ACTION_STOP = "stop"

        fun start(context: Context) = context.startForegroundService(Intent(context, KeepAliveService::class.java))
        fun stop(context: Context) { context.stopService(Intent(context, KeepAliveService::class.java)) }
    }
}
