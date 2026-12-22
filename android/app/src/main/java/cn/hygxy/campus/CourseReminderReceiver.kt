package cn.hygxy.campus

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * 接收上课前定时闹钟并发送高优先级系统通知。
 */
class CourseReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val courseName = intent.getStringExtra("courseName") ?: "即将上课"
        val room = intent.getStringExtra("room") ?: ""
        val timeText = intent.getStringExtra("timeText") ?: ""
        val leadMin = intent.getIntExtra("leadMin", 15)

        showNotification(
            context,
            title = "上课提醒：$courseName（${leadMin}分钟后）",
            body = "时间：$timeText  地点：${room.ifEmpty { "见课表" }}"
        )

        // 自动安排下一节课提醒
        CourseAlarmHelper.scheduleNextReminder(context)
    }

    companion object {
        private const val CHANNEL_ID = "course_reminder_channel"

        fun showNotification(context: Context, title: String, body: String) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "上课前提醒",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "提前提醒即将开始的课程"
                }
                nm.createNotificationChannel(channel)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                1001,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val largeBmp = BitmapFactory.decodeResource(context.resources, R.drawable.ic_nav_center_emblem)
                ?: BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notify_small)
                .setColor(android.graphics.Color.parseColor("#2563EB"))
                .setLargeIcon(largeBmp)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()

            nm.notify((System.currentTimeMillis() % 100000).toInt(), notification)
        }
    }
}
