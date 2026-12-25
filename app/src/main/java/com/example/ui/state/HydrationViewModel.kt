package com.example.ui.state

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ActivityLevel
import com.example.data.DaySummary
import com.example.data.DrinkType
import com.example.data.GoalMode
import com.example.data.HydrationDataSource
import com.example.data.LocalGuestDataSource
import com.example.data.LocalHydrationCache
import com.example.data.UiState
import com.example.data.UserSettings
import com.example.data.WaterLog
import com.example.data.calculateRecommendedGoalMl
import com.example.data.dateKeyForMillis
import com.example.data.formatFullRussianDate
import com.example.data.formatShortDayLabel
import com.example.data.todayDateKey
import com.example.reminders.ReminderScheduler
import com.example.widget.WaterWidgetProvider
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

data class HydrationDashboardState(
    val settings: UserSettings,
    val allLogs: List<WaterLog>,
    val todayLogs: List<WaterLog>,
    val todayEffectiveMl: Int,
    val todayRawMl: Int,
    val remainingMl: Int,
    val progress: Float,
    val currentStreakDays: Int,
    val bestStreakDays: Int,
    val nextReminderMillis: Long,
    val dailySummariesWeek: List<DaySummary>,
    val dailySummariesMonth: List<DaySummary>
)

sealed interface SnackbarMessage {
    data class AddedWithUndo(val text: String, val logId: String) : SnackbarMessage
    data class Info(val text: String) : SnackbarMessage
    data class Error(val text: String) : SnackbarMessage
}

class HydrationViewModel(
    private val appContext: Context,
    private val userId: String,
    private val dataSource: HydrationDataSource
) : ViewModel() {

    private val _events = MutableSharedFlow<SnackbarMessage>(extraBufferCapacity = 8)
    val events: SharedFlow<SnackbarMessage> = _events.asSharedFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _nextReminderMillis = MutableStateFlow(
        LocalHydrationCache.readSnapshot(appContext).nextReminderMillis
    )
    val nextReminderMillis: StateFlow<Long> = _nextReminderMillis.asStateFlow()

    val uiState: StateFlow<UiState<HydrationDashboardState>> = combine(
        dataSource.observeSettings(),
        dataSource.observeWaterLogs(),
        _nextReminderMillis
    ) { settings, logs, nextAlarm ->
        val todayKey = todayDateKey()
        val todayLogs = logs.filter { it.dateKey == todayKey }
        val todayEffective = todayLogs.sumOf { it.effectiveMl }
        val todayRaw = todayLogs.sumOf { it.amountMl }
        val goal = settings.dailyGoalMl.coerceIn(500, 8000)
        val remaining = (goal - todayEffective).coerceAtLeast(0)
        val progress = (todayEffective.toFloat() / goal.toFloat()).coerceIn(0f, 1.5f)

        val (currentStreak, bestStreak) = computeStreaks(logs, goal, todayKey)
        val weekSummaries = buildSummaries(logs, goal, 7)
        val monthSummaries = buildSummaries(logs, goal, 30)

        // Keep local widget & alarm cache up-to-date whenever cloud data arrives
        LocalHydrationCache.updateFromApp(appContext, userId, settings, todayEffective)
        WaterWidgetProvider.updateAllWidgets(appContext)

        UiState.Success(
            HydrationDashboardState(
                settings = settings,
                allLogs = logs,
                todayLogs = todayLogs,
                todayEffectiveMl = todayEffective,
                todayRawMl = todayRaw,
                remainingMl = remaining,
                progress = progress,
                currentStreakDays = currentStreak,
                bestStreakDays = bestStreak,
                nextReminderMillis = nextAlarm,
                dailySummariesWeek = weekSummaries,
                dailySummariesMonth = monthSummaries
            )
        ) as UiState<HydrationDashboardState>
    }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            emit(
                UiState.Error(
                    root.localizedMessage ?: "Не удалось загрузить данные из облака. Проверьте подключение."
                )
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    init {
        if (!dataSource.isGuestMode) {
            migrateGuestDataIfPresent()
        }
        syncPendingWidgetLogs()
    }

    private fun migrateGuestDataIfPresent() {
        viewModelScope.launch {
            if (!LocalGuestDataSource.hasGuestData(appContext)) return@launch
            val guestSettings = LocalGuestDataSource.readGuestSettingsForMigration(appContext)
            val guestLogs = LocalGuestDataSource.readGuestLogsForMigration(appContext)

            var allSucceeded = true
            if (guestSettings != null) {
                val res = dataSource.saveSettings(guestSettings.copy(userId = userId))
                if (res.isFailure) allSucceeded = false
            }
            var migratedCount = 0
            for (log in guestLogs) {
                val res = dataSource.addWaterLog(
                    amountMl = log.amountMl,
                    drinkType = log.resolvedDrinkType(),
                    dateKey = log.dateKey,
                    loggedAtMillis = log.loggedAtMillis
                )
                if (res.isSuccess) {
                    migratedCount++
                } else {
                    allSucceeded = false
                    break
                }
            }
            if (allSucceeded) {
                LocalGuestDataSource.clearAfterMigration(appContext)
                if (migratedCount > 0 || guestSettings != null) {
                    _events.tryEmit(
                        SnackbarMessage.Info(
                            if (migratedCount > 0) {
                                "Перенесено в облако записей из гостевого режима: $migratedCount"
                            } else {
                                "Настройки из гостевого режима сохранены в облаке"
                            }
                        )
                    )
                }
            }
        }
    }

    fun syncPendingWidgetLogs() {
        viewModelScope.launch {
            val pending = LocalHydrationCache.readPendingLogs(appContext)
            if (pending.isNotEmpty()) {
                val res = dataSource.syncPendingWidgetLogs(pending)
                if (res.isSuccess) {
                    LocalHydrationCache.clearPendingLogs(appContext)
                    val count = res.getOrDefault(0)
                    if (count > 0) {
                        _events.tryEmit(
                            SnackbarMessage.Info("Добавлено записей с виджета: $count")
                        )
                    }
                }
            }
            val next = ReminderScheduler.scheduleNextReminder(appContext)
            _nextReminderMillis.value = next ?: 0L
        }
    }

    fun addDrink(amountMl: Int, drinkType: DrinkType, dateKey: String = todayDateKey()) {
        val safeAmount = amountMl.coerceIn(25, 3000)
        viewModelScope.launch {
            _isSaving.value = true
            val result = dataSource.addWaterLog(
                amountMl = safeAmount,
                drinkType = drinkType,
                dateKey = dateKey
            )
            _isSaving.value = false
            result.onSuccess { newLogId ->
                val effective = drinkType.effectiveAmount(safeAmount)
                val message = if (drinkType == DrinkType.WATER || drinkType == DrinkType.ELECTROLYTES) {
                    "Добавлено $safeAmount мл (${drinkType.labelRu.lowercase()})"
                } else {
                    "Добавлено $safeAmount мл → $effective мл в норму"
                }
                _events.tryEmit(SnackbarMessage.AddedWithUndo(message, newLogId))
            }.onFailure { err ->
                _events.tryEmit(
                    SnackbarMessage.Error(err.localizedMessage ?: "Не удалось сохранить запись")
                )
            }
        }
    }

    fun updateDrink(logId: String, amountMl: Int, drinkType: DrinkType) {
        viewModelScope.launch {
            _isSaving.value = true
            val result = dataSource.updateWaterLog(logId, amountMl, drinkType)
            _isSaving.value = false
            result.onSuccess {
                _events.tryEmit(SnackbarMessage.Info("Запись обновлена"))
            }.onFailure { err ->
                _events.tryEmit(
                    SnackbarMessage.Error(err.localizedMessage ?: "Не удалось обновить запись")
                )
            }
        }
    }

    fun deleteDrink(logId: String, silent: Boolean = false) {
        viewModelScope.launch {
            val result = dataSource.deleteWaterLog(logId)
            result.onSuccess {
                if (!silent) {
                    _events.tryEmit(SnackbarMessage.Info("Запись удалена"))
                }
            }.onFailure { err ->
                _events.tryEmit(
                    SnackbarMessage.Error(err.localizedMessage ?: "Не удалось удалить запись")
                )
            }
        }
    }

    fun saveSettings(updated: UserSettings, successMessage: String? = null) {
        val currentEffective = (uiState.value as? UiState.Success)?.data?.todayEffectiveMl ?: 0
        viewModelScope.launch {
            _isSaving.value = true
            val result = dataSource.saveSettings(updated)
            _isSaving.value = false
            result.onSuccess {
                LocalHydrationCache.updateFromApp(appContext, userId, updated, currentEffective)
                val next = ReminderScheduler.scheduleNextReminder(appContext)
                _nextReminderMillis.value = next ?: 0L
                WaterWidgetProvider.updateAllWidgets(appContext)
                if (!successMessage.isNullOrBlank()) {
                    _events.tryEmit(SnackbarMessage.Info(successMessage))
                }
            }.onFailure { err ->
                _events.tryEmit(
                    SnackbarMessage.Error(err.localizedMessage ?: "Не удалось сохранить настройки")
                )
            }
        }
    }

    fun updateGoalSettings(
        current: UserSettings,
        mode: GoalMode,
        weightKg: Int,
        activity: ActivityLevel,
        hotWeather: Boolean,
        manualGoalMl: Int,
        defaultCupMl: Int
    ) {
        val finalGoal = if (mode == GoalMode.AUTO) {
            calculateRecommendedGoalMl(weightKg, activity, hotWeather)
        } else {
            manualGoalMl.coerceIn(500, 8000)
        }
        val next = current.copy(
            dailyGoalMl = finalGoal,
            goalMode = mode.wireValue,
            weightKg = weightKg.coerceIn(25, 250),
            activityLevel = activity.wireValue,
            hotWeatherBonus = hotWeather,
            defaultCupMl = defaultCupMl.coerceIn(50, 1500)
        )
        saveSettings(next, successMessage = "Цель обновлена: $finalGoal мл")
    }

    fun sendTestNotification() {
        ReminderScheduler.showReminderNotification(appContext, isTest = true)
        _events.tryEmit(SnackbarMessage.Info("Тестовое напоминание отправлено"))
    }

    fun notifyMessage(text: String) {
        _events.tryEmit(SnackbarMessage.Info(text))
    }

    private fun buildSummaries(
        logs: List<WaterLog>,
        goalMl: Int,
        daysCount: Int
    ): List<DaySummary> {
        val grouped = logs.groupBy { it.dateKey }
        val cal = Calendar.getInstance()
        return (daysCount - 1 downTo 0).map { offset ->
            val dayCal = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, -offset)
            }
            val key = dateKeyForMillis(dayCal.timeInMillis)
            val dayLogs = grouped[key].orEmpty()
            DaySummary(
                dateKey = key,
                shortLabel = if (daysCount <= 7) {
                    formatShortDayLabel(key)
                } else {
                    dayCal.get(Calendar.DAY_OF_MONTH).toString()
                },
                fullDateLabel = formatFullRussianDate(key),
                totalEffectiveMl = dayLogs.sumOf { it.effectiveMl },
                goalMl = goalMl,
                logsCount = dayLogs.size
            )
        }
    }

    private fun computeStreaks(
        logs: List<WaterLog>,
        goalMl: Int,
        todayKey: String
    ): Pair<Int, Int> {
        val dailyTotals = logs.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.sumOf { it.effectiveMl } }

        // Current streak (count today if met, or start from yesterday)
        var currentStreak = 0
        val cal = Calendar.getInstance()
        val todayMet = (dailyTotals[todayKey] ?: 0) >= goalMl
        if (!todayMet) {
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        repeat(365) {
            val key = dateKeyForMillis(cal.timeInMillis)
            if ((dailyTotals[key] ?: 0) >= goalMl) {
                currentStreak++
                cal.add(Calendar.DAY_OF_YEAR, -1)
            } else {
                return@repeat
            }
        }

        // Best streak across recorded history (last 180 days)
        var best = 0
        var run = 0
        val scan = Calendar.getInstance()
        for (i in 180 downTo 0) {
            val dayCal = (scan.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, -i)
            }
            val key = dateKeyForMillis(dayCal.timeInMillis)
            if ((dailyTotals[key] ?: 0) >= goalMl) {
                run++
                if (run > best) best = run
            } else {
                run = 0
            }
        }
        return currentStreak to best.coerceAtLeast(currentStreak)
    }
}
