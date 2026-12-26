package com.vibelocal.app.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.vibelocal.app.data.AppPrefs

/**
 * Always-on Grid: boot restore + watchdog. Android/OEM limits are
 * honest: force-stop, OEM autostart blocks and the Android 15
 * dataSync FGS timeout can still stop us; the watchdog re-arms
 * while the user left always-on enabled.
 */
class GridAlwaysOnReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val prefs = AppPrefs(context)
        if (!prefs.gridAlwaysOn) return
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_POWER_CONNECTED,
            ACTION_WATCHDOG -> {
                runCatching { GridForegroundService.start(context) }
                scheduleWatchdog(context)
            }
        }
    }

    companion object {
        const val ACTION_WATCHDOG = "com.vibelocal.app.GRID_WATCHDOG"

        fun scheduleWatchdog(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                context, 7902,
                Intent(context, GridAlwaysOnReceiver::class.java).setAction(ACTION_WATCHDOG),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            runCatching {
                am.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 15 * 60 * 1000L, pi,
                )
            }
        }

        fun cancelWatchdog(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                context, 7902,
                Intent(context, GridAlwaysOnReceiver::class.java).setAction(ACTION_WATCHDOG),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )
            if (pi != null) am.cancel(pi)
        }

        fun batteryExempt(context: Context): Boolean {
            val pm = context.getSystemService(PowerManager::class.java) ?: return false
            return pm.isIgnoringBatteryOptimizations(context.packageName)
        }

        /** System battery-optimization exemption request intent. */
        fun batteryExemptIntent(context: Context): Intent =
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(android.net.Uri.parse("package:" + context.packageName))
    }
}
