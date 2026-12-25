package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.reminders.ReminderScheduler
import com.example.ui.screens.AquaRhythmApp
import com.example.ui.theme.AquaRhythmTheme
import com.example.widget.WaterWidgetProvider

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ReminderScheduler.ensureNotificationChannel(this)
        WaterWidgetProvider.updateAllWidgets(this)
        setContent {
            AquaRhythmTheme {
                AquaRhythmApp()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        WaterWidgetProvider.updateAllWidgets(this)
    }
}
