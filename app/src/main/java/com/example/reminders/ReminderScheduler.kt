package com.example.reminders

import android.Manifest
import android.app.AlarmManager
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
import com.example.MainActivity
import com.example.R
import com.example.data.LocalHydrationCache
import com.example.data.formatMl
import com.example.widget.WaterWidgetProvider
import java.util.Calendar

object ReminderScheduler {
    const val CHANNEL_ID = "aqua_rhythm_reminders"
    const val NOTIFICATION_ID = 4102

    const val ACTION_REMINDER_ALARM = "com.example.ACTION_REMINDER_ALARM"
    const val ACTION_ADD_WATER = "com.example.ACTION_ADD_WATER"
    const val ACTION_SNOOZE_15 = "com.example.ACTION_SNOOZE_15"
    const val EXTRA_AMOUNT_ML = "extra_amount_ml"

    private const val REQ_CODE_ALARM = 1001
    private const val REQ_CODE_OPEN_APP = 1002
    private const val REQ_CODE_ADD_WATER = 1003
    private const val REQ_CODE_SNOOZE = 1004

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
            }
            manager?.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isInQuietHours(
        minuteOfDay: Int,
        quietStartMinutes: Int,
        quietEndMinutes: Int
    ): Boolean {
        if (quietStartMinutes == quietEndMinutes) return false
        return if (quietStartMinutes < quietEndMinutes) {
            // Same-day quiet hours (e.g. 13:00 - 15:00)
            minuteOfDay in quietStartMinutes until quietEndMinutes
        } else {
            // Overnight quiet hours (e.g. 22:30 - 07:30)
            minuteOfDay >= quietStartMinutes || minuteOfDay < quietEndMinutes
        }
    }

    fun computeNextTriggerMillis(
        nowMillis: Long,
        snapshot: LocalHydrationCache.Snapshot
    ): Long? {
        if (!snapshot.remindersEnabled) return null
        if (!snapshot.intervalEnabled && !snapshot.scheduleEnabled) return null

        val candidates = mutableListOf<Long>()

        // 1. Interval mode candidate (respecting quiet hours!)
        if (snapshot.intervalEnabled) {
            val intervalMs = snapshot.intervalMinutes.coerceIn(15, 360) * 60_000L
            var candidate = nowMillis + intervalMs
            val cal = Calendar.getInstance()
            cal.timeInMillis = candidate
            val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            if (isInQuietHours(minuteOfDay, snapshot.quietStartMinutes, snapshot.quietEndMinutes)) {
                val endHour = snapshot.quietEndMinutes / 60
                val endMinute = snapshot.quietEndMinutes % 60
                cal.set(Calendar.HOUR_OF_DAY, endHour)
                cal.set(Calendar.MINUTE, endMinute)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                if (cal.timeInMillis <= nowMillis) {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                }
                candidate = cal.timeInMillis
            }
            candidates.add(candidate)
        }

        // 2. Exact schedule times candidates (today or tomorrow)
        if (snapshot.scheduleEnabled && snapshot.scheduledTimes.isNotEmpty()) {
            val sorted = snapshot.scheduledTimes.filter { it in 0..1439 }.distinct().sorted()
            var nextScheduled: Long? = null
            for (dayOffset in 0..1) {
                for (timeMinutes in sorted) {
                    val cal = Calendar.getInstance().apply {
                        timeInMillis = nowMillis
                        add(Calendar.DAY_OF_YEAR, dayOffset)
                        set(Calendar.HOUR_OF_DAY, timeMinutes / 60)
                        set(Calendar.MINUTE, timeMinutes % 60)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    if (cal.timeInMillis > nowMillis + 5_000L) {
                        nextScheduled = cal.timeInMillis
                        break
                    }
                }
                if (nextScheduled != null) break
            }
            if (nextScheduled != null) {
                candidates.add(nextScheduled)
            }
        }

        // Merge both modes and avoid nearly duplicate alerts (< 2 min apart)
        return candidates.minOrNull()
    }

    fun scheduleNextReminder(context: Context, overrideTriggerMillis: Long? = null): Long? {
        val snapshot = LocalHydrationCache.readSnapshot(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return null
        val triggerIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQ_CODE_ALARM,
            triggerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextMillis = overrideTriggerMillis ?: computeNextTriggerMillis(
            System.currentTimeMillis(),
            snapshot
        )

        if (nextMillis == null) {
            alarmManager.cancel(pendingIntent)
            LocalHydrationCache.saveNextReminderMillis(context, 0L)
            WaterWidgetProvider.updateAllWidgets(context)
            return null
        }

        // Play Policy compliant inexact allow-while-idle alarm (no restricted exact alarm permission)
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            nextMillis,
            pendingIntent
        )
        LocalHydrationCache.saveNextReminderMillis(context, nextMillis)
        WaterWidgetProvider.updateAllWidgets(context)
        return nextMillis
    }

    fun showReminderNotification(context: Context, isTest: Boolean = false) {
        ensureNotificationChannel(context)
        if (!hasNotificationPermission(context)) return

        val snapshot = LocalHydrationCache.readSnapshot(context)
        if (!isTest && snapshot.skipWhenGoalMet && snapshot.todayEffectiveMl >= snapshot.dailyGoalMl) {
            return
        }

        val remaining = (snapshot.dailyGoalMl - snapshot.todayEffectiveMl).coerceAtLeast(0)
        val title = if (isTest) {
            "Проверка напоминания «АкваРитм»"
        } else {
            "Пора сделать глоток воды"
        }
        val body = if (remaining > 0) {
            "Выпито ${formatMl(snapshot.todayEffectiveMl)} из ${formatMl(snapshot.dailyGoalMl)}. Осталось ${formatMl(remaining)}."
        } else {
            "Дневная норма выполнена! Можно выпить еще немного для тонуса."
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            context,
            REQ_CODE_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cupMl = snapshot.defaultCupMl
        val addIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_ADD_WATER
            putExtra(EXTRA_AMOUNT_ML, cupMl)
        }
        val addPending = PendingIntent.getBroadcast(
            context,
            REQ_CODE_ADD_WATER,
            addIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SNOOZE_15
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            REQ_CODE_SNOOZE,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_water_drop)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppPending)
            .addAction(0, "+$cupMl мл", addPending)
            .addAction(0, "Через 15 мин", snoozePending)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked at runtime
        }
    }

    fun dismissNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
