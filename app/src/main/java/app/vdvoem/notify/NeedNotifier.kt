package app.vdvoem.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.vdvoem.MainActivity
import app.vdvoem.R
import app.vdvoem.core.domain.repository.PublishedEntry
import app.vdvoem.core.sync.IncomingNeedHandler

class NeedNotifier(private val context: Context) : IncomingNeedHandler {
    override suspend fun onChanged(need: PublishedEntry) {
        val manager = NotificationManagerCompat.from(context)
        if (need.deletedAt != null) {
            manager.cancel(need.id, ID)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val title = context.getString(R.string.support_alert_title)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, ID, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(need.id, ID, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground).setContentTitle(title)
            .setContentText(context.getString(R.string.support_alert_message))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open)
            .setOnlyAlertOnce(true).setAutoCancel(true).build())
    }

    fun clear() {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.notification.channelId == CHANNEL }.forEach { manager.cancel(it.tag, it.id) }
    }

    private companion object {
        const val CHANNEL = "support_needs"
        const val ID = 2003
    }
}
