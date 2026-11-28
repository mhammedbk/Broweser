package com.mb.browser.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat

object DownloadManagerRegistry {
    @Volatile var manager: SegmentedDownloadManager? = null
}

class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        when (intent.action) {
            ACTION_PAUSE -> DownloadManagerRegistry.manager?.pause(id)
            ACTION_RESUME -> DownloadManagerRegistry.manager?.resume(id)
            ACTION_CANCEL -> DownloadManagerRegistry.manager?.cancel(id)
        }
    }

    companion object {
        const val EXTRA_ID = "download_id"
        const val ACTION_PAUSE = "com.mb.browser.download.PAUSE"
        const val ACTION_RESUME = "com.mb.browser.download.RESUME"
        const val ACTION_CANCEL = "com.mb.browser.download.CANCEL"
    }
}

object DownloadNotification {
    private const val CHANNEL_ID = "mb_downloads"
    private fun notificationId(id: String) = id.hashCode()

    fun show(context: Context, task: DownloadTask) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "تنزيلات MB Browser", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "تقدم الملفات وأدوات التحكم بالتنزيل" })
        }

        val openIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val contentIntent = openIntent?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL_ID)
            else Notification.Builder(context)

        val partSummary = if (task.parts.isNotEmpty()) {
            "الأجزاء: " + task.parts.joinToString(" · ") { p ->
                "${p.index + 1}: ${p.progress}%"
            }
        } else "جارٍ تجهيز تفاصيل الأجزاء…"

        builder.setSmallIcon(com.mb.browser.R.mipmap.ic_launcher)
            .setContentTitle(task.name)
            .setContentText("${task.status} · ${task.progress}% · ${format(task.downloaded)} / ${format(task.total)}")
            .setStyle(Notification.BigTextStyle().bigText(
                "${task.status}\n${format(task.downloaded)} من ${format(task.total)} · ${format(task.speed)}/ث\n$partSummary"
            ))
            .setProgress(100, task.progress.coerceIn(0, 100), task.total <= 0)
            .setOnlyAlertOnce(true)
            .setOngoing(task.status !in listOf("اكتمل التنزيل", "أُلغي التنزيل", "فشل التنزيل"))
            .setAutoCancel(task.status == "اكتمل التنزيل")
            .setContentIntent(contentIntent)

        when {
            task.status == "متوقف مؤقتاً" || task.status == "فشل التنزيل" ->
                builder.addAction(action(context, task.id, DownloadActionReceiver.ACTION_RESUME, "استئناف", 2))
            task.status !in listOf("اكتمل التنزيل", "أُلغي التنزيل") -> {
                builder.addAction(action(context, task.id, DownloadActionReceiver.ACTION_PAUSE, "إيقاف", 1))
                builder.addAction(action(context, task.id, DownloadActionReceiver.ACTION_CANCEL, "إلغاء", 3))
            }
        }
        manager.notify(notificationId(task.id), builder.build())
    }

    fun remove(context: Context, id: String) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(notificationId(id))
    }

    private fun action(context: Context, id: String, action: String, label: String, requestCode: Int): Notification.Action {
        val intent = Intent(context, DownloadActionReceiver::class.java).apply {
            this.action = action
            putExtra(DownloadActionReceiver.EXTRA_ID, id)
        }
        val pending = PendingIntent.getBroadcast(
            context, id.hashCode() xor requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Action.Builder(null, label, pending).build()
    }

    private fun format(value: Long): String = when {
        value <= 0 -> "—"
        value < 1024 -> "$value B"
        value < 1024 * 1024 -> String.format("%.1f KB", value / 1024.0)
        value < 1024L * 1024L * 1024L -> String.format("%.1f MB", value / (1024.0 * 1024.0))
        else -> String.format("%.2f GB", value / (1024.0 * 1024.0 * 1024.0))
    }
}
