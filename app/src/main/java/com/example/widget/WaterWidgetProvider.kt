package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.LocalHydrationCache
import com.example.data.formatMl
import com.example.data.formatTimeFromMillis
import com.example.reminders.ReminderReceiver
import com.example.reminders.ReminderScheduler
import kotlin.math.roundToInt

class WaterWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = LocalHydrationCache.readSnapshot(context)
        for (widgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(widgetId, buildRemoteViews(context, snapshot))
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        updateAllWidgets(context)
    }

    companion object {
        private const val REQ_OPEN = 2001
        private const val REQ_ADD_200 = 2002
        private const val REQ_ADD_300 = 2003

        fun updateAllWidgets(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext) ?: return
            val component = ComponentName(appContext, WaterWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val snapshot = LocalHydrationCache.readSnapshot(appContext)
            val views = buildRemoteViews(appContext, snapshot)
            for (id in ids) {
                manager.updateAppWidget(id, views)
            }
        }

        fun canRequestPinWidget(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val manager = AppWidgetManager.getInstance(context) ?: return false
            return manager.isRequestPinAppWidgetSupported
        }

        fun requestPinWidget(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val manager = AppWidgetManager.getInstance(context) ?: return false
            if (!manager.isRequestPinAppWidgetSupported) return false
            val component = ComponentName(context, WaterWidgetProvider::class.java)
            return manager.requestPinAppWidget(component, null, null)
        }

        private fun buildRemoteViews(
            context: Context,
            snapshot: LocalHydrationCache.Snapshot
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_water)
            val percent = if (snapshot.dailyGoalMl > 0) {
                ((snapshot.todayEffectiveMl.toFloat() / snapshot.dailyGoalMl.toFloat()) * 100f)
                    .roundToInt()
                    .coerceIn(0, 999)
            } else {
                0
            }

            views.setTextViewText(R.id.widget_consumed_text, formatMl(snapshot.todayEffectiveMl))
            views.setTextViewText(R.id.widget_goal_text, "из ${formatMl(snapshot.dailyGoalMl)}")
            views.setTextViewText(R.id.widget_percent_text, "$percent%")
            views.setProgressBar(R.id.widget_progress_bar, 100, percent.coerceIn(0, 100), false)

            if (snapshot.remindersEnabled && snapshot.nextReminderMillis > System.currentTimeMillis()) {
                views.setViewVisibility(R.id.widget_next_time, View.VISIBLE)
                views.setTextViewText(
                    R.id.widget_next_time,
                    "Напомню в ${formatTimeFromMillis(snapshot.nextReminderMillis)}"
                )
            } else if (!snapshot.remindersEnabled) {
                views.setViewVisibility(R.id.widget_next_time, View.VISIBLE)
                views.setTextViewText(R.id.widget_next_time, "Пауза")
            } else {
                views.setViewVisibility(R.id.widget_next_time, View.GONE)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                REQ_OPEN,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)

            val smallCup = 200
            val largeCup = snapshot.defaultCupMl.coerceIn(250, 500)
            views.setTextViewText(R.id.widget_btn_small, "+$smallCup мл")
            views.setTextViewText(R.id.widget_btn_large, "+$largeCup мл")

            val addSmallIntent = Intent(context, ReminderReceiver::class.java).apply {
                action = ReminderScheduler.ACTION_ADD_WATER
                putExtra(ReminderScheduler.EXTRA_AMOUNT_ML, smallCup)
            }
            val addSmallPending = PendingIntent.getBroadcast(
                context,
                REQ_ADD_200,
                addSmallIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_small, addSmallPending)

            val addLargeIntent = Intent(context, ReminderReceiver::class.java).apply {
                action = ReminderScheduler.ACTION_ADD_WATER
                putExtra(ReminderScheduler.EXTRA_AMOUNT_ML, largeCup)
            }
            val addLargePending = PendingIntent.getBroadcast(
                context,
                REQ_ADD_300,
                addLargeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_large, addLargePending)

            return views
        }
    }
}
