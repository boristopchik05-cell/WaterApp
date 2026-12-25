package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class HydrationRepository(
    private val db: FirebaseFirestore
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Для доступа к облачной синхронизации необходимо войти через Google.")
    }

    private fun settingsDocRef(uid: String) =
        db.collection("users").document(uid).collection("settings").document(SETTINGS_DOC_ID)

    private fun logsCollection(uid: String) =
        db.collection("users").document(uid).collection("water_logs")

    fun observeSettings(): Flow<UserSettings> = flow {
        val uid = requireUserId()
        val path = "users/$uid/settings/$SETTINGS_DOC_ID"
        emitAll(
            settingsDocRef(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        UserSettings(userId = uid)
                    } else {
                        snapshot.toObject(
                            UserSettings::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: UserSettings(userId = uid)
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeWaterLogs(): Flow<List<WaterLog>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/water_logs"
        emitAll(
            logsCollection(uid)
                .orderBy("loggedAtMillis", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WaterLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveSettings(settings: UserSettings): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/$SETTINGS_DOC_ID"
        return try {
            val uid = requireUserId()
            val ref = settingsDocRef(uid)
            docPath = ref.path
            val sanitizedGoal = settings.dailyGoalMl.coerceIn(500, 8000)
            val sanitizedWeight = settings.weightKg.coerceIn(25, 250)
            val sanitizedCup = settings.defaultCupMl.coerceIn(50, 1500)
            val sanitizedInterval = settings.intervalMinutes.coerceIn(15, 360)
            val sanitizedQuietStart = settings.quietStartMinutes.coerceIn(0, 1439)
            val sanitizedQuietEnd = settings.quietEndMinutes.coerceIn(0, 1439)
            val sanitizedTimes = settings.scheduledTimes
                .map { it.coerceIn(0, 1439) }
                .distinct()
                .sorted()
                .take(24)

            val safeGoalMode = GoalMode.fromWire(settings.goalMode).wireValue
            val safeActivity = ActivityLevel.fromWire(settings.activityLevel).wireValue

            val existing = ref.get().await()
            if (existing.exists()) {
                val updatePayload = mapOf(
                    "dailyGoalMl" to sanitizedGoal,
                    "goalMode" to safeGoalMode,
                    "weightKg" to sanitizedWeight,
                    "activityLevel" to safeActivity,
                    "hotWeatherBonus" to settings.hotWeatherBonus,
                    "defaultCupMl" to sanitizedCup,
                    "remindersEnabled" to settings.remindersEnabled,
                    "intervalEnabled" to settings.intervalEnabled,
                    "intervalMinutes" to sanitizedInterval,
                    "quietStartMinutes" to sanitizedQuietStart,
                    "quietEndMinutes" to sanitizedQuietEnd,
                    "scheduleEnabled" to settings.scheduleEnabled,
                    "scheduledTimes" to sanitizedTimes,
                    "skipWhenGoalMet" to settings.skipWhenGoalMet,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.update(updatePayload).await()
            } else {
                val createPayload = mapOf(
                    "userId" to uid,
                    "dailyGoalMl" to sanitizedGoal,
                    "goalMode" to safeGoalMode,
                    "weightKg" to sanitizedWeight,
                    "activityLevel" to safeActivity,
                    "hotWeatherBonus" to settings.hotWeatherBonus,
                    "defaultCupMl" to sanitizedCup,
                    "remindersEnabled" to settings.remindersEnabled,
                    "intervalEnabled" to settings.intervalEnabled,
                    "intervalMinutes" to sanitizedInterval,
                    "quietStartMinutes" to sanitizedQuietStart,
                    "quietEndMinutes" to sanitizedQuietEnd,
                    "scheduleEnabled" to settings.scheduleEnabled,
                    "scheduledTimes" to sanitizedTimes,
                    "skipWhenGoalMet" to settings.skipWhenGoalMet,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addWaterLog(
        amountMl: Int,
        drinkType: DrinkType,
        dateKey: String = todayDateKey(),
        loggedAtMillis: Long = System.currentTimeMillis()
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/water_logs"
        return try {
            val uid = requireUserId()
            val safeAmount = amountMl.coerceIn(25, 3000)
            val safeEffective = drinkType.effectiveAmount(safeAmount)
            val safeDateKey = if (DATE_KEY_REGEX.matches(dateKey)) dateKey else todayDateKey()
            val safeMillis = loggedAtMillis.coerceIn(0L, MAX_EPOCH_MILLIS)

            val docRef = logsCollection(uid).document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "amountMl" to safeAmount,
                "effectiveMl" to safeEffective,
                "drinkType" to drinkType.wireValue,
                "dateKey" to safeDateKey,
                "loggedAtMillis" to safeMillis,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateWaterLog(
        logId: String,
        amountMl: Int,
        drinkType: DrinkType
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/water_logs/$logId"
        return try {
            val uid = requireUserId()
            require(logId.isNotBlank()) { "ID записи не может быть пустым" }
            val safeAmount = amountMl.coerceIn(25, 3000)
            val safeEffective = drinkType.effectiveAmount(safeAmount)
            val docRef = logsCollection(uid).document(logId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "amountMl" to safeAmount,
                    "effectiveMl" to safeEffective,
                    "drinkType" to drinkType.wireValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteWaterLog(logId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/water_logs/$logId"
        return try {
            val uid = requireUserId()
            require(logId.isNotBlank()) { "ID записи не может быть пустым" }
            val docRef = logsCollection(uid).document(logId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncPendingWidgetLogs(pending: List<PendingWidgetLog>): Result<Int> {
        if (pending.isEmpty()) return Result.success(0)
        var syncedCount = 0
        for (entry in pending) {
            val drink = DrinkType.fromWire(entry.drinkType)
            val res = addWaterLog(
                amountMl = entry.amountMl,
                drinkType = drink,
                dateKey = entry.dateKey,
                loggedAtMillis = entry.loggedAtMillis
            )
            if (res.isSuccess) {
                syncedCount++
            } else {
                return Result.failure(
                    res.exceptionOrNull() ?: IllegalStateException("Ошибка синхронизации записей с виджета")
                )
            }
        }
        return Result.success(syncedCount)
    }

    companion object {
        const val SETTINGS_DOC_ID = "main"
        private const val MAX_EPOCH_MILLIS = 4102444800000L
        private val DATE_KEY_REGEX = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    }
}
