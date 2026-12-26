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
import kotlinx.coroutines.launch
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
            .setContentTitle(getString(R.string.grid_notification_title))
            .setContentText(getString(R.string.grid_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        // Repeated starts (agent + coordinator, retries) must not
        // leak the previous lock objects: reuse the held locks,
        // only create/acquire when missing or no longer held.
        if (wakeLock?.isHeld != true) {
            val lock = wakeLock ?: (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vibe-grid")
                .apply { setReferenceCounted(false) }
            wakeLock = lock
            // Wake lock only in bounded windows, renewed on each
            // start/watchdog tick, never held forever idle.
            lock.acquire(15 * 60 * 1000L)
        }
        if (wifiLock?.isHeld != true) {
            val lock = wifiLock
                ?: (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "vibe-grid")
                    .apply { setReferenceCounted(false) }
            wifiLock = lock
            lock.acquire()
        }
        // Always-on: sticky, and a system restart (null intent)
        // restores coordinator/agent from prefs. Without
        // always-on the old explicit behaviour stays.
        val prefs = com.vibelocal.app.data.AppPrefs(this)
        if (prefs.gridAlwaysOn) {
            GridAlwaysOnReceiver.scheduleWatchdog(this)
            if (intent == null) restoreGrid()
            return START_STICKY
        }
        return START_NOT_STICKY
    }

    /**
     * Android 15 (API 35) dataSync foreground-service timeout:
     * the system calls this when the cumulative quota runs out
     * and expects stopSelf() within a few seconds, otherwise it
     * kills the app with a RemoteServiceException. Stop
     * gracefully instead. Compiled against SDK 35; on older
     * runtimes the superclass has no such method, the override
     * is simply never called.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    /** API 34 form of the same timeout callback. */
    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    private fun restoreGrid() {
        val app = application as? com.vibelocal.app.VibeLocalApp ?: return
        val container = runCatching { app.container }.getOrNull() ?: return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val prefs = container.prefs
            if (prefs.gridHubMode) {
                container.repository.gridCoordinatorStart("0.0.0.0:7900", true)
            }
            container.repository.gridAgentStart(
                prefs.gridWorkers, prefs.gridCapabilities.toList(),
            )
        }
    }

    override fun onDestroy() {
        try { wakeLock?.release() } catch (e: Exception) { }
        wakeLock = null
        try { wifiLock?.release() } catch (e: Exception) { }
        wifiLock = null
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
