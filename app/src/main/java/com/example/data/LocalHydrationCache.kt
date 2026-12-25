package com.example.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight local snapshot cache used by the Home Screen AppWidget and AlarmManager receiver
 * so widget updates, reminders, and quick-add buttons respond instantaneously even offline.
 */
object LocalHydrationCache {
    private const val PREFS_NAME = "aquarhythm_widget_cache"
    private const val KEY_UID = "last_uid"
    private const val KEY_DATE_KEY = "date_key"
    private const val KEY_TODAY_EFFECTIVE_ML = "today_effective_ml"
    private const val KEY_DAILY_GOAL_ML = "daily_goal_ml"
    private const val KEY_DEFAULT_CUP_ML = "default_cup_ml"
    private const val KEY_REMINDERS_ENABLED = "reminders_enabled"
    private const val KEY_INTERVAL_ENABLED = "interval_enabled"
    private const val KEY_INTERVAL_MINUTES = "interval_minutes"
    private const val KEY_QUIET_START = "quiet_start_minutes"
    private const val KEY_QUIET_END = "quiet_end_minutes"
    private const val KEY_SCHEDULE_ENABLED = "schedule_enabled"
    private const val KEY_SCHEDULED_TIMES = "scheduled_times"
    private const val KEY_SKIP_WHEN_GOAL_MET = "skip_when_goal_met"
    private const val KEY_NEXT_REMINDER_MILLIS = "next_reminder_millis"
    private const val KEY_PENDING_LOGS = "pending_widget_logs"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class Snapshot(
        val uid: String?,
        val dateKey: String,
        val todayEffectiveMl: Int,
        val dailyGoalMl: Int,
        val defaultCupMl: Int,
        val remindersEnabled: Boolean,
        val intervalEnabled: Boolean,
        val intervalMinutes: Int,
        val quietStartMinutes: Int,
        val quietEndMinutes: Int,
        val scheduleEnabled: Boolean,
        val scheduledTimes: List<Int>,
        val skipWhenGoalMet: Boolean,
        val nextReminderMillis: Long
    )

    fun readSnapshot(context: Context): Snapshot {
        val p = prefs(context)
        val today = todayDateKey()
        val cachedDate = p.getString(KEY_DATE_KEY, today) ?: today
        val effectiveMl = if (cachedDate == today) p.getInt(KEY_TODAY_EFFECTIVE_ML, 0) else 0
        val timesCsv = p.getString(KEY_SCHEDULED_TIMES, "510,660,840,1020,1200") ?: ""
        val parsedTimes = timesCsv
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0..1439 }
            .distinct()
            .sorted()

        return Snapshot(
            uid = p.getString(KEY_UID, null),
            dateKey = today,
            todayEffectiveMl = effectiveMl,
            dailyGoalMl = p.getInt(KEY_DAILY_GOAL_ML, 2200).coerceIn(500, 8000),
            defaultCupMl = p.getInt(KEY_DEFAULT_CUP_ML, 250).coerceIn(50, 1500),
            remindersEnabled = p.getBoolean(KEY_REMINDERS_ENABLED, true),
            intervalEnabled = p.getBoolean(KEY_INTERVAL_ENABLED, true),
            intervalMinutes = p.getInt(KEY_INTERVAL_MINUTES, 60).coerceIn(15, 360),
            quietStartMinutes = p.getInt(KEY_QUIET_START, 22 * 60 + 30).coerceIn(0, 1439),
            quietEndMinutes = p.getInt(KEY_QUIET_END, 7 * 60 + 30).coerceIn(0, 1439),
            scheduleEnabled = p.getBoolean(KEY_SCHEDULE_ENABLED, true),
            scheduledTimes = parsedTimes,
            skipWhenGoalMet = p.getBoolean(KEY_SKIP_WHEN_GOAL_MET, true),
            nextReminderMillis = p.getLong(KEY_NEXT_REMINDER_MILLIS, 0L)
        )
    }

    fun updateFromApp(
        context: Context,
        uid: String,
        settings: UserSettings,
        todayEffectiveMl: Int
    ) {
        val pendingToday = readPendingLogs(context)
            .filter { it.dateKey == todayDateKey() }
            .sumOf { it.effectiveMl }
        prefs(context).edit()
            .putString(KEY_UID, uid)
            .putString(KEY_DATE_KEY, todayDateKey())
            .putInt(KEY_TODAY_EFFECTIVE_ML, todayEffectiveMl + pendingToday)
            .putInt(KEY_DAILY_GOAL_ML, settings.dailyGoalMl)
            .putInt(KEY_DEFAULT_CUP_ML, settings.defaultCupMl)
            .putBoolean(KEY_REMINDERS_ENABLED, settings.remindersEnabled)
            .putBoolean(KEY_INTERVAL_ENABLED, settings.intervalEnabled)
            .putInt(KEY_INTERVAL_MINUTES, settings.intervalMinutes)
            .putInt(KEY_QUIET_START, settings.quietStartMinutes)
            .putInt(KEY_QUIET_END, settings.quietEndMinutes)
            .putBoolean(KEY_SCHEDULE_ENABLED, settings.scheduleEnabled)
            .putString(KEY_SCHEDULED_TIMES, settings.scheduledTimes.joinToString(","))
            .putBoolean(KEY_SKIP_WHEN_GOAL_MET, settings.skipWhenGoalMet)
            .apply()
    }

    fun saveNextReminderMillis(context: Context, millis: Long) {
        prefs(context).edit().putLong(KEY_NEXT_REMINDER_MILLIS, millis).apply()
    }

    fun recordQuickAddFromSystem(context: Context, amountMl: Int) {
        val safeAmount = amountMl.coerceIn(25, 3000)
        val now = System.currentTimeMillis()
        val today = todayDateKey()
        val p = prefs(context)
        val cachedDate = p.getString(KEY_DATE_KEY, today) ?: today
        val currentTotal = if (cachedDate == today) p.getInt(KEY_TODAY_EFFECTIVE_ML, 0) else 0

        val queue = readPendingLogs(context).toMutableList()
        queue.add(
            PendingWidgetLog(
                amountMl = safeAmount,
                effectiveMl = safeAmount,
                drinkType = DrinkType.WATER.wireValue,
                dateKey = today,
                loggedAtMillis = now
            )
        )
        writePendingLogs(context, queue)

        p.edit()
            .putString(KEY_DATE_KEY, today)
            .putInt(KEY_TODAY_EFFECTIVE_ML, (currentTotal + safeAmount).coerceAtMost(20000))
            .apply()
    }

    fun readPendingLogs(context: Context): List<PendingWidgetLog> {
        val raw = prefs(context).getString(KEY_PENDING_LOGS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        PendingWidgetLog(
                            amountMl = obj.optInt("amountMl", 250),
                            effectiveMl = obj.optInt("effectiveMl", 250),
                            drinkType = obj.optString("drinkType", DrinkType.WATER.wireValue),
                            dateKey = obj.optString("dateKey", todayDateKey()),
                            loggedAtMillis = obj.optLong("loggedAtMillis", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearPendingLogs(context: Context) {
        prefs(context).edit().remove(KEY_PENDING_LOGS).apply()
    }

    fun clearOnSignOut(context: Context) {
        prefs(context).edit()
            .remove(KEY_UID)
            .remove(KEY_PENDING_LOGS)
            .putInt(KEY_TODAY_EFFECTIVE_ML, 0)
            .putLong(KEY_NEXT_REMINDER_MILLIS, 0L)
            .apply()
    }

    private fun writePendingLogs(context: Context, list: List<PendingWidgetLog>) {
        val array = JSONArray()
        list.takeLast(30).forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("amountMl", entry.amountMl)
                    put("effectiveMl", entry.effectiveMl)
                    put("drinkType", entry.drinkType)
                    put("dateKey", entry.dateKey)
                    put("loggedAtMillis", entry.loggedAtMillis)
                }
            )
        }
        prefs(context).edit().putString(KEY_PENDING_LOGS, array.toString()).apply()
    }
}
