package com.vibelocal.app.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.vibelocal.app.MainActivity
import com.vibelocal.app.R

/**
 * Keepalive for Vibe Grid worker/coordinator native threads: without a
 * foreground service, screen-off/Doze/process death silently drops the
 * node from the fleet. Holds wake + Wi-Fi locks while Grid runs.
 */
class GridForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Vibe Grid", NotificationManager.IMPORTANCE_LOW)
        )
        val open = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_keyline_grid_2x2)
            .setContentTitle("Vibe Grid running")
            .setContentText("This device is part of the fleet")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vibe-grid").apply {
                setReferenceCounted(false); acquire()
            }
        wifiLock = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "vibe-grid").apply {
                setReferenceCounted(false); acquire()
            }
        return START_STICKY
    }

    override fun onDestroy() {
        try { wakeLock?.release() } catch (e: Exception) { }
        try { wifiLock?.release() } catch (e: Exception) { }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "vibe_grid"
        private const val NOTIFICATION_ID = 7901
        private const val ACTION_STOP = "com.vibelocal.app.GRID_STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, GridForegroundService::class.java)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, GridForegroundService::class.java))
        }
    }
}
