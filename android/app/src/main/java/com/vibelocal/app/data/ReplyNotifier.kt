package com.vibelocal.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vibelocal.app.MainActivity
import com.vibelocal.app.R
import com.vibelocal.app.core.replyPreview

/**
 * "The model replied" notification for when the user left the
 * app while a reply was generating (user, 2026-12-21). Posted
 * only from the finished-reply path in ChatViewModel and only
 * while the app is backgrounded — in the foreground the reply
 * is already on screen and a notification would be noise.
 *
 * The preview is the reply's own first words, like a messaging
 * app. Visibility is PRIVATE with a generic public version, so
 * the lock screen shows that a reply arrived without showing
 * what it says (privacy first); the shade after unlock carries
 * the preview. One fixed id: a newer reply replaces the older
 * notification instead of stacking. Returning to the app
 * cancels it (see AppContainer.onActivityStarted) — the reply
 * is in front of the user then.
 */
object ReplyNotifier {

    const val CHANNEL_ID = "vibe_replies"
    private const val NOTIFICATION_ID = 0x5652

    /** True when a notification can actually be posted: always
     * before Android 13, afterwards only with the runtime
     * permission the user granted. */
    fun permissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    fun notifyReplyReady(
        context: Context,
        modelName: String?,
        replyText: String,
    ) {
        if (!permissionGranted(context)) return
        val manager =
            context.getSystemService(NotificationManager::class.java)
                ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.reply_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
        val preview = replyPreview(replyText)
            ?: context.getString(R.string.reply_notification_text)
        val title = modelName?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.reply_notification_title)
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_silver)
            .setContentTitle(
                context.getString(R.string.reply_notification_title),
            )
            .setContentText(
                context.getString(R.string.reply_notification_text),
            )
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_silver)
            .setContentTitle(title)
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    /** The user is back in the app: the reply is on screen, so
     * the notification has done its job. */
    fun cancel(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID)
        }
    }
}
