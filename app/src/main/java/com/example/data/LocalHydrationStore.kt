package com.example.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local on-device data store backed by SharedPreferences.
 * Persists user settings and water intake history entirely offline.
 */
class LocalHydrationStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _settingsFlow = MutableStateFlow(readSettings(prefs))
    private val _logsFlow = MutableStateFlow(readLogs(prefs))

    fun observeSettings(): Flow<UserSettings> = _settingsFlow.asStateFlow()

    fun observeWaterLogs(): Flow<List<WaterLog>> = _logsFlow.asStateFlow()

    fun refreshFromDisk() {
        synchronized(lock) {
            _settingsFlow.value = readSettings(prefs)
            _logsFlow.value = readLogs(prefs)
        }
    }

    fun saveSettings(settings: UserSettings): Result<Unit> {
        return try {
            val sanitized = settings.copy(
                dailyGoalMl = settings.dailyGoalMl.coerceIn(500, 8000),
                goalMode = GoalMode.fromWire(settings.goalMode).wireValue,
                weightKg = settings.weightKg.coerceIn(25, 250),
                activityLevel = ActivityLevel.fromWire(settings.activityLevel).wireValue,
                defaultCupMl = settings.defaultCupMl.coerceIn(50, 1500),
                intervalMinutes = settings.intervalMinutes.coerceIn(15, 360),
                quietStartMinutes = settings.quietStartMinutes.coerceIn(0, 1439),
                quietEndMinutes = settings.quietEndMinutes.coerceIn(0, 1439),
                scheduledTimes = settings.scheduledTimes
                    .map { it.coerceIn(0, 1439) }
                    .distinct()
                    .sorted()
                    .take(24)
            )
            synchronized(lock) {
                writeSettings(prefs, sanitized)
                _settingsFlow.value = sanitized
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun addWaterLog(
        amountMl: Int,
        drinkType: DrinkType,
        dateKey: String = todayDateKey(),
        loggedAtMillis: Long = System.currentTimeMillis()
    ): Result<String> {
        return try {
            val safeAmount = amountMl.coerceIn(25, 3000)
            val safeEffective = drinkType.effectiveAmount(safeAmount)
            val id = "log_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val newLog = WaterLog(
                id = id,
                amountMl = safeAmount,
                effectiveMl = safeEffective,
                drinkType = drinkType.wireValue,
                dateKey = dateKey,
                loggedAtMillis = loggedAtMillis
            )
            synchronized(lock) {
                val updated = (listOf(newLog) + readLogs(prefs))
                    .sortedByDescending { it.loggedAtMillis }
                writeLogs(prefs, updated)
                _logsFlow.value = updated
            }
            Result.success(id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun updateWaterLog(
        logId: String,
        amountMl: Int,
        drinkType: DrinkType
    ): Result<Unit> {
        return try {
            val safeAmount = amountMl.coerceIn(25, 3000)
            val safeEffective = drinkType.effectiveAmount(safeAmount)
            synchronized(lock) {
                val updated = readLogs(prefs).map { entry ->
                    if (entry.id == logId) {
                        entry.copy(
                            amountMl = safeAmount,
                            effectiveMl = safeEffective,
                            drinkType = drinkType.wireValue
                        )
                    } else {
                        entry
                    }
                }
                writeLogs(prefs, updated)
                _logsFlow.value = updated
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun deleteWaterLog(logId: String): Result<Unit> {
        return try {
            synchronized(lock) {
                val updated = readLogs(prefs).filterNot { it.id == logId }
                writeLogs(prefs, updated)
                _logsFlow.value = updated
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun importPendingWidgetLogs(pending: List<PendingWidgetLog>): Result<Int> {
        if (pending.isEmpty()) return Result.success(0)
        return try {
            var count = 0
            synchronized(lock) {
                val current = readLogs(prefs).toMutableList()
                pending.forEach { item ->
                    val id = "log_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                    current.add(
                        WaterLog(
                            id = id,
                            amountMl = item.amountMl.coerceIn(25, 3000),
                            effectiveMl = item.effectiveMl.coerceIn(20, 3000),
                            drinkType = DrinkType.fromWire(item.drinkType).wireValue,
                            dateKey = item.dateKey,
                            loggedAtMillis = item.loggedAtMillis
                        )
                    )
                    count++
                }
                val sorted = current.sortedByDescending { it.loggedAtMillis }
                writeLogs(prefs, sorted)
                _logsFlow.value = sorted
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        // Reuses the same prefs file name so previously recorded local data is preserved
        private const val PREFS_NAME = "aquarhythm_guest_store"
        private const val KEY_SETTINGS = "guest_settings_json"
        private const val KEY_LOGS = "guest_logs_json"

        private fun readSettings(prefs: SharedPreferences): UserSettings {
            val raw = prefs.getString(KEY_SETTINGS, null) ?: return UserSettings()
            return try {
                val obj = JSONObject(raw)
                val timesArr = obj.optJSONArray("scheduledTimes")
                val times = if (timesArr != null) {
                    buildList {
                        for (i in 0 until timesArr.length()) {
                            add(timesArr.optInt(i))
                        }
                    }.filter { it in 0..1439 }.distinct().sorted()
                } else {
                    UserSettings().scheduledTimes
                }
                UserSettings(
                    dailyGoalMl = obj.optInt("dailyGoalMl", 2200).coerceIn(500, 8000),
                    goalMode = obj.optString("goalMode", GoalMode.AUTO.wireValue),
                    weightKg = obj.optInt("weightKg", 70).coerceIn(25, 250),
                    activityLevel = obj.optString("activityLevel", ActivityLevel.MEDIUM.wireValue),
                    hotWeatherBonus = obj.optBoolean("hotWeatherBonus", false),
                    defaultCupMl = obj.optInt("defaultCupMl", 250).coerceIn(50, 1500),
                    remindersEnabled = obj.optBoolean("remindersEnabled", true),
                    intervalEnabled = obj.optBoolean("intervalEnabled", true),
                    intervalMinutes = obj.optInt("intervalMinutes", 60).coerceIn(15, 360),
                    quietStartMinutes = obj.optInt("quietStartMinutes", 22 * 60 + 30).coerceIn(0, 1439),
                    quietEndMinutes = obj.optInt("quietEndMinutes", 7 * 60 + 30).coerceIn(0, 1439),
                    scheduleEnabled = obj.optBoolean("scheduleEnabled", true),
                    scheduledTimes = times,
                    skipWhenGoalMet = obj.optBoolean("skipWhenGoalMet", true)
                )
            } catch (_: Exception) {
                UserSettings()
            }
        }

        private fun writeSettings(prefs: SharedPreferences, s: UserSettings) {
            val timesArr = JSONArray()
            s.scheduledTimes.forEach { timesArr.put(it) }
            val obj = JSONObject().apply {
                put("dailyGoalMl", s.dailyGoalMl)
                put("goalMode", s.goalMode)
                put("weightKg", s.weightKg)
                put("activityLevel", s.activityLevel)
                put("hotWeatherBonus", s.hotWeatherBonus)
                put("defaultCupMl", s.defaultCupMl)
                put("remindersEnabled", s.remindersEnabled)
                put("intervalEnabled", s.intervalEnabled)
                put("intervalMinutes", s.intervalMinutes)
                put("quietStartMinutes", s.quietStartMinutes)
                put("quietEndMinutes", s.quietEndMinutes)
                put("scheduleEnabled", s.scheduleEnabled)
                put("scheduledTimes", timesArr)
                put("skipWhenGoalMet", s.skipWhenGoalMet)
            }
            prefs.edit().putString(KEY_SETTINGS, obj.toString()).apply()
        }

        private fun readLogs(prefs: SharedPreferences): List<WaterLog> {
            val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            WaterLog(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                amountMl = obj.optInt("amountMl", 250).coerceIn(25, 3000),
                                effectiveMl = obj.optInt("effectiveMl", 250).coerceIn(20, 3000),
                                drinkType = obj.optString("drinkType", DrinkType.WATER.wireValue),
                                dateKey = obj.optString("dateKey", todayDateKey()),
                                loggedAtMillis = obj.optLong("loggedAtMillis", System.currentTimeMillis())
                            )
                        )
                    }
                }.sortedByDescending { it.loggedAtMillis }
            } catch (_: Exception) {
                emptyList()
            }
        }

        private fun writeLogs(prefs: SharedPreferences, logs: List<WaterLog>) {
            val arr = JSONArray()
            logs.take(500).forEach { log ->
                arr.put(
                    JSONObject().apply {
                        put("id", log.id)
                        put("amountMl", log.amountMl)
                        put("effectiveMl", log.effectiveMl)
                        put("drinkType", log.drinkType)
                        put("dateKey", log.dateKey)
                        put("loggedAtMillis", log.loggedAtMillis)
                    }
                )
            }
            prefs.edit().putString(KEY_LOGS, arr.toString()).apply()
        }
    }
}
