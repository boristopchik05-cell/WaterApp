package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.DrinkType
import com.example.data.LocalHydrationCache
import com.example.data.LocalHydrationStore
import com.example.widget.WaterWidgetProvider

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

                // Immediately persist to the local journal store and clear queue
                val store = LocalHydrationStore(appContext)
                val pending = LocalHydrationCache.readPendingLogs(appContext)
                if (pending.isNotEmpty()) {
                    if (store.importPendingWidgetLogs(pending).isSuccess) {
                        LocalHydrationCache.clearPendingLogs(appContext)
                    }
                } else {
                    store.addWaterLog(amountMl = amountMl, drinkType = DrinkType.WATER)
                }

                WaterWidgetProvider.updateAllWidgets(appContext)
                ReminderScheduler.scheduleNextReminder(appContext)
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
