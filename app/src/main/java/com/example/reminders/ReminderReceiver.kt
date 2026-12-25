package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.DrinkType
import com.example.data.HydrationRepository
import com.example.data.LocalHydrationCache
import com.example.widget.WaterWidgetProvider
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext

        when (action) {
            ReminderScheduler.ACTION_REMINDER_ALARM -> {
                val snapshot = LocalHydrationCache.readSnapshot(appContext)
                if (snapshot.remindersEnabled) {
                    ReminderScheduler.showReminderNotification(appContext, isTest = false)
                }
                ReminderScheduler.scheduleNextReminder(appContext)
            }

            ReminderScheduler.ACTION_SNOOZE_15 -> {
                ReminderScheduler.dismissNotification(appContext)
                ReminderScheduler.scheduleNextReminder(
                    appContext,
                    overrideTriggerMillis = System.currentTimeMillis() + 15 * 60_000L
                )
            }

            ReminderScheduler.ACTION_ADD_WATER -> {
                val amountMl = intent.getIntExtra(ReminderScheduler.EXTRA_AMOUNT_ML, 250)
                    .coerceIn(25, 3000)
                ReminderScheduler.dismissNotification(appContext)
                LocalHydrationCache.recordQuickAddFromSystem(appContext, amountMl)
                WaterWidgetProvider.updateAllWidgets(appContext)
                ReminderScheduler.scheduleNextReminder(appContext)

                // Best-effort background sync to Firestore if the user is signed in
                val pendingResult = goAsync()
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                scope.launch {
                    try {
                        val user = Firebase.auth.currentUser
                        if (user != null) {
                            val repo = HydrationRepository(appContext)
                            val pending = LocalHydrationCache.readPendingLogs(appContext)
                            val result = repo.syncPendingWidgetLogs(pending)
                            if (result.isSuccess) {
                                LocalHydrationCache.clearPendingLogs(appContext)
                            }
                        }
                    } catch (_: Exception) {
                        // Remains safely queued in LocalHydrationCache until next app resume
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                ReminderScheduler.scheduleNextReminder(appContext)
                WaterWidgetProvider.updateAllWidgets(appContext)
            }
        }
    }
}
