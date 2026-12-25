package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class GoalMode(val wireValue: String, val labelRu: String) {
    AUTO("auto", "По параметрам"),
    MANUAL("manual", "Вручную");

    companion object {
        fun fromWire(value: String?): GoalMode =
            entries.firstOrNull { it.wireValue == value } ?: AUTO
    }
}

enum class ActivityLevel(
    val wireValue: String,
    val labelRu: String,
    val shortRu: String,
    val bonusMl: Int
) {
    LOW("low", "Низкая активность", "Спокойный день", 0),
    MEDIUM("medium", "Средняя активность", "Прогулки, спорт 2–3 раза", 350),
    HIGH("high", "Высокая активность", "Интенсивные тренировки", 700);

    companion object {
        fun fromWire(value: String?): ActivityLevel =
            entries.firstOrNull { it.wireValue == value } ?: MEDIUM
    }
}

enum class DrinkType(
    val wireValue: String,
    val labelRu: String,
    val hydrationFactor: Double,
    val percentLabel: String
) {
    WATER("water", "Вода", 1.0, "100%"),
    ELECTROLYTES("electrolytes", "Изотоник", 1.0, "100%"),
    TEA("tea", "Чай", 0.95, "95%"),
    JUICE("juice", "Сок", 0.85, "85%"),
    COFFEE("coffee", "Кофе", 0.80, "80%");

    fun effectiveAmount(amountMl: Int): Int =
        (amountMl * hydrationFactor).roundToInt().coerceIn(20, 3000)

    companion object {
        fun fromWire(value: String?): DrinkType =
            entries.firstOrNull { it.wireValue == value } ?: WATER
    }
}

@Keep
@IgnoreExtraProperties
data class UserSettings(
    val userId: String = "",
    val dailyGoalMl: Int = 2200,
    val goalMode: String = GoalMode.AUTO.wireValue,
    val weightKg: Int = 70,
    val activityLevel: String = ActivityLevel.MEDIUM.wireValue,
    val hotWeatherBonus: Boolean = false,
    val defaultCupMl: Int = 250,
    val remindersEnabled: Boolean = true,
    val intervalEnabled: Boolean = true,
    val intervalMinutes: Int = 60,
    val quietStartMinutes: Int = 22 * 60 + 30,
    val quietEndMinutes: Int = 7 * 60 + 30,
    val scheduleEnabled: Boolean = true,
    val scheduledTimes: List<Int> = listOf(8 * 60 + 30, 11 * 60, 14 * 60, 17 * 60, 20 * 60),
    val skipWhenGoalMet: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedGoalMode(): GoalMode = GoalMode.fromWire(goalMode)
    fun resolvedActivityLevel(): ActivityLevel = ActivityLevel.fromWire(activityLevel)
}

@Keep
@IgnoreExtraProperties
data class WaterLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val amountMl: Int = 250,
    val effectiveMl: Int = 250,
    val drinkType: String = DrinkType.WATER.wireValue,
    val dateKey: String = todayDateKey(),
    val loggedAtMillis: Long = System.currentTimeMillis(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedDrinkType(): DrinkType = DrinkType.fromWire(drinkType)
}

data class PendingWidgetLog(
    val amountMl: Int,
    val effectiveMl: Int,
    val drinkType: String,
    val dateKey: String,
    val loggedAtMillis: Long
)

data class DaySummary(
    val dateKey: String,
    val shortLabel: String,
    val fullDateLabel: String,
    val totalEffectiveMl: Int,
    val goalMl: Int,
    val logsCount: Int
) {
    val progress: Float
        get() = if (goalMl <= 0) 0f else (totalEffectiveMl.toFloat() / goalMl.toFloat()).coerceIn(0f, 1.5f)
    val goalMet: Boolean
        get() = totalEffectiveMl >= goalMl
}

fun calculateRecommendedGoalMl(
    weightKg: Int,
    activityLevel: ActivityLevel,
    hotWeatherBonus: Boolean
): Int {
    val safeWeight = weightKg.coerceIn(25, 250)
    val base = safeWeight * 30
    val weather = if (hotWeatherBonus) 400 else 0
    val total = base + activityLevel.bonusMl + weather
    // Round to nearest 50 ml inside rules boundary [500, 8000]
    val rounded = ((total + 25) / 50) * 50
    return rounded.coerceIn(500, 8000)
}

fun dateKeyForMillis(millis: Long): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    return fmt.format(Date(millis))
}

fun todayDateKey(): String = dateKeyForMillis(System.currentTimeMillis())

fun formatTimeFromMinutes(totalMinutes: Int): String {
    val clamped = ((totalMinutes % 1440) + 1440) % 1440
    val hours = clamped / 60
    val minutes = clamped % 60
    return String.format(Locale.getDefault(), "%02d:%02d", hours, minutes)
}

fun formatTimeFromMillis(millis: Long): String {
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return fmt.format(Date(millis))
}

fun formatMl(ml: Int): String {
    val safe = ml.coerceAtLeast(0)
    return if (safe >= 1000) {
        val thousands = safe / 1000
        val remainder = safe % 1000
        String.format(Locale.getDefault(), "%d %03d мл", thousands, remainder)
    } else {
        "$safe мл"
    }
}

fun formatShortDayLabel(dateKey: String, calendar: Calendar = Calendar.getInstance()): String {
    return try {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val date = fmt.parse(dateKey) ?: return dateKey.takeLast(2)
        calendar.time = date
        when (calendar.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "Пн"
            Calendar.TUESDAY -> "Вт"
            Calendar.WEDNESDAY -> "Ср"
            Calendar.THURSDAY -> "Чт"
            Calendar.FRIDAY -> "Пт"
            Calendar.SATURDAY -> "Сб"
            Calendar.SUNDAY -> "Вс"
            else -> dateKey.takeLast(2)
        }
    } catch (_: Exception) {
        dateKey.takeLast(2)
    }
}

fun formatFullRussianDate(dateKey: String): String {
    return try {
        val inFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val outFmt = SimpleDateFormat("d MMMM", Locale.forLanguageTag("ru"))
        val date = inFmt.parse(dateKey) ?: return dateKey
        outFmt.format(date)
    } catch (_: Exception) {
        dateKey
    }
}
