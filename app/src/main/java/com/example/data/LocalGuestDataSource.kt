package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

interface HydrationDataSource {
    val isGuestMode: Boolean
    fun observeSettings(): Flow<UserSettings>
    fun observeWaterLogs(): Flow<List<WaterLog>>
    suspend fun saveSettings(settings: UserSettings): Result<Unit>
    suspend fun addWaterLog(
        amountMl: Int,
        drinkType: DrinkType,
        dateKey: String = todayDateKey(),
        loggedAtMillis: Long = System.currentTimeMillis()
    ): Result<String>
    suspend fun updateWaterLog(
        logId: String,
        amountMl: Int,
        drinkType: DrinkType
    ): Result<Unit>
    suspend fun deleteWaterLog(logId: String): Result<Unit>
    suspend fun syncPendingWidgetLogs(pending: List<PendingWidgetLog>): Result<Int>
}

class FirestoreHydrationDataSource(
    private val repository: HydrationRepository
) : HydrationDataSource {
    override val isGuestMode: Boolean = false

    override fun observeSettings(): Flow<UserSettings> = repository.observeSettings()

    override fun observeWaterLogs(): Flow<List<WaterLog>> = repository.observeWaterLogs()

    override suspend fun saveSettings(settings: UserSettings): Result<Unit> =
        repository.saveSettings(settings)

    override suspend fun addWaterLog(
        amountMl: Int,
        drinkType: DrinkType,
        dateKey: String,
        loggedAtMillis: Long
    ): Result<String> = repository.addWaterLog(amountMl, drinkType, dateKey, loggedAtMillis)

    override suspend fun updateWaterLog(
        logId: String,
        amountMl: Int,
        drinkType: DrinkType
    ): Result<Unit> = repository.updateWaterLog(logId, amountMl, drinkType)

    override suspend fun deleteWaterLog(logId: String): Result<Unit> =
        repository.deleteWaterLog(logId)

    override suspend fun syncPendingWidgetLogs(pending: List<PendingWidgetLog>): Result<Int> =
        repository.syncPendingWidgetLogs(pending)
}

/**
 * Fully offline on-device data source for Guest Mode.
 * Stores settings and water logs in SharedPreferences without requiring Firebase Auth.
 */
class LocalGuestDataSource(context: Context) : HydrationDataSource {
    override val isGuestMode: Boolean = true

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _settingsFlow = MutableStateFlow(readSettings(prefs))
    private val _logsFlow = MutableStateFlow(readLogs(prefs))

    override fun observeSettings(): Flow<UserSettings> = _settingsFlow.asStateFlow()

    override fun observeWaterLogs(): Flow<List<WaterLog>> = _logsFlow.asStateFlow()

    override suspend fun saveSettings(settings: UserSettings): Result<Unit> {
        return try {
            val sanitized = settings.copy(
                userId = GUEST_UID,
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
                prefs.edit().putBoolean(KEY_HAS_CUSTOM_SETTINGS, true).apply()
                _settingsFlow.value = sanitized
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun addWaterLog(
        amountMl: Int,
        drinkType: DrinkType,
        dateKey: String,
        loggedAtMillis: Long
    ): Result<String> {
        return try {
            val safeAmount = amountMl.coerceIn(25, 3000)
            val safeEffective = drinkType.effectiveAmount(safeAmount)
            val id = "guest_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val newLog = WaterLog(
                id = id,
                userId = GUEST_UID,
                amountMl = safeAmount,
                effectiveMl = safeEffective,
                drinkType = drinkType.wireValue,
                dateKey = dateKey,
                loggedAtMillis = loggedAtMillis
            )
            synchronized(lock) {
                val updated = (listOf(newLog) + _logsFlow.value)
                    .sortedByDescending { it.loggedAtMillis }
                writeLogs(prefs, updated)
                _logsFlow.value = updated
            }
            Result.success(id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateWaterLog(
        logId: String,
        amountMl: Int,
        drinkType: DrinkType
    ): Result<Unit> {
        return try {
            val safeAmount = amountMl.coerceIn(25, 3000)
            val safeEffective = drinkType.effectiveAmount(safeAmount)
            synchronized(lock) {
                val updated = _logsFlow.value.map { entry ->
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

    override suspend fun deleteWaterLog(logId: String): Result<Unit> {
        return try {
            synchronized(lock) {
                val updated = _logsFlow.value.filterNot { it.id == logId }
                writeLogs(prefs, updated)
                _logsFlow.value = updated
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun syncPendingWidgetLogs(pending: List<PendingWidgetLog>): Result<Int> {
        if (pending.isEmpty()) return Result.success(0)
        return try {
            var count = 0
            synchronized(lock) {
                val current = _logsFlow.value.toMutableList()
                pending.forEach { item ->
                    val id = "guest_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                    current.add(
                        WaterLog(
                            id = id,
                            userId = GUEST_UID,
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
        const val GUEST_UID = "guest_local"
        private const val PREFS_NAME = "aquarhythm_guest_store"
        private const val KEY_SETTINGS = "guest_settings_json"
        private const val KEY_HAS_CUSTOM_SETTINGS = "guest_has_custom_settings"
        private const val KEY_LOGS = "guest_logs_json"

        fun hasGuestData(context: Context): Boolean {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_HAS_CUSTOM_SETTINGS, false) || readLogs(prefs).isNotEmpty()
        }

        fun readGuestSettingsForMigration(context: Context): UserSettings? {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_HAS_CUSTOM_SETTINGS, false)) return null
            return readSettings(prefs)
        }

        fun readGuestLogsForMigration(context: Context): List<WaterLog> {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return readLogs(prefs)
        }

        fun clearAfterMigration(context: Context) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .remove(KEY_LOGS)
                .remove(KEY_SETTINGS)
                .remove(KEY_HAS_CUSTOM_SETTINGS)
                .apply()
        }

        private fun readSettings(prefs: android.content.SharedPreferences): UserSettings {
            val raw = prefs.getString(KEY_SETTINGS, null) ?: return UserSettings(userId = GUEST_UID)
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
                    userId = GUEST_UID,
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
                UserSettings(userId = GUEST_UID)
            }
        }

        private fun writeSettings(prefs: android.content.SharedPreferences, s: UserSettings) {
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

        private fun readLogs(prefs: android.content.SharedPreferences): List<WaterLog> {
            val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            WaterLog(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                userId = GUEST_UID,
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

        private fun writeLogs(prefs: android.content.SharedPreferences, logs: List<WaterLog>) {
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
