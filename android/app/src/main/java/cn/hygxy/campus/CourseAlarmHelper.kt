package cn.hygxy.campus

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

/**
 * 计算下一节属于当前周的课程，并在上课前 N 分钟设置系统闹钟提醒。
 */
object CourseAlarmHelper {
    private const val PREF = "hygxy_session"
    private const val REQ_CODE = 202601

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("remind_enabled", false)

    fun getLeadMinutes(context: Context): Int =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt("remind_lead_min", 15)

    fun setConfig(context: Context, enabled: Boolean, leadMinutes: Int) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("remind_enabled", enabled)
            .putInt("remind_lead_min", leadMinutes.coerceIn(1, 120))
            .apply()
        if (enabled) scheduleNextReminder(context) else cancelReminder(context)
    }

    fun cancelReminder(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, CourseReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context, REQ_CODE, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am.cancel(pi)
    }

    /**
     * 安排最近一节课程的上课前提醒，返回提示文本（供 UI 展示）。
     */
    fun scheduleNextReminder(context: Context): String {
        if (!isEnabled(context)) return "上课提醒已关闭"
        val leadMin = getLeadMinutes(context)
        val curWeek = ScheduleManager.getCurrentRealWeek(context)
        val courses = ScheduleManager.getCoursesForWeek(context, curWeek)
        if (courses.isEmpty()) return "第${curWeek}周暂无课程可提醒"

        val now = Calendar.getInstance()
        var bestTriggerMs = Long.MAX_VALUE
        var bestCourse: ScheduleManager.CourseItem? = null

        for (dayOffset in 0..7) {
            val probe = Calendar.getInstance().apply {
                timeInMillis = now.timeInMillis
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            val dow = when (probe.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 1
                Calendar.TUESDAY -> 2
                Calendar.WEDNESDAY -> 3
                Calendar.THURSDAY -> 4
                Calendar.FRIDAY -> 5
                Calendar.SATURDAY -> 6
                else -> 7
            }
            for (c in courses.filter { it.dayOfWeek == dow }) {
                val (h, m) = ScheduleManager.slotStartHourMin(c.startSlot)
                val startCal = Calendar.getInstance().apply {
                    timeInMillis = probe.timeInMillis
                    set(Calendar.HOUR_OF_DAY, h)
                    set(Calendar.MINUTE, m)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    add(Calendar.MINUTE, -leadMin)
                }
                val t = startCal.timeInMillis
                if (t > now.timeInMillis && t < bestTriggerMs) {
                    bestTriggerMs = t
                    bestCourse = c
                }
            }
        }

        val target = bestCourse ?: return "近期无可安排的提醒课程"
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            putExtra("courseName", target.name)
            putExtra("room", target.room)
            putExtra("timeText", ScheduleManager.slotTimeRange(target.startSlot))
            putExtra("leadMin", leadMin)
        }
        val pi = PendingIntent.getBroadcast(
            context, REQ_CODE, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bestTriggerMs, pi)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bestTriggerMs, pi)
        } else {
            am.set(AlarmManager.RTC_WAKEUP, bestTriggerMs, pi)
        }

        val cal = Calendar.getInstance().apply { timeInMillis = bestTriggerMs }
        val timeFmt = "%d月%d日 %02d:%02d".format(
            cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)
        )
        return "已设定：$timeFmt 提醒「${target.name}」(提前${leadMin}分)"
    }
}
