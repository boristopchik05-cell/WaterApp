package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.FirestoreHydrationDataSource
import com.example.data.HydrationRepository
import com.example.data.LocalGuestDataSource
import com.example.data.UiState
import com.example.data.attemptAutoSignIn
import com.example.data.signOutFromGoogle
import com.example.ui.state.HydrationViewModel
import com.example.ui.state.SnackbarMessage
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

private enum class AppTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    TODAY("today", "Сегодня", Icons.Rounded.WaterDrop, Icons.Outlined.WaterDrop),
    HISTORY("history", "История", Icons.Rounded.BarChart, Icons.Outlined.BarChart),
    REMINDERS("reminders", "Напомнить", Icons.Rounded.Notifications, Icons.Outlined.Notifications),
    GOAL("goal", "Цель", Icons.Rounded.Tune, Icons.Outlined.Tune)
}

@Composable
fun AquaRhythmApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    // Non-blocking silent check for previously authorized Google account
    LaunchedEffect(Unit) {
        if (currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                onUnauthenticated = { /* Stay directly in Guest Mode */ },
                scope = scope
            )
        }
    }

    val user = currentUser
    val sessionKey = user?.uid ?: LocalGuestDataSource.GUEST_UID
    val isGuest = user == null

    key(sessionKey) {
        HydrationScaffold(
            sessionKey = sessionKey,
            isGuestMode = isGuest,
            userEmail = user?.email,
            onSignedIn = { currentUser = Firebase.auth.currentUser },
            onSignedOut = { currentUser = null }
        )
    }
}

@Composable
private fun HydrationScaffold(
    sessionKey: String,
    isGuestMode: Boolean,
    userEmail: String?,
    onSignedIn: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: HydrationViewModel = viewModel(
        key = sessionKey,
        factory = viewModelFactory {
            initializer {
                val dataSource = if (isGuestMode) {
                    LocalGuestDataSource(appContext)
                } else {
                    FirestoreHydrationDataSource(HydrationRepository(appContext))
                }
                HydrationViewModel(
                    appContext = appContext,
                    userId = sessionKey,
                    dataSource = dataSource
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by remember { mutableStateOf(AppTab.TODAY) }

    BackHandler(enabled = currentTab != AppTab.TODAY) {
        currentTab = AppTab.TODAY
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            when (msg) {
                is SnackbarMessage.AddedWithUndo -> {
                    val result = snackbarHostState.showSnackbar(
                        message = msg.text,
                        actionLabel = "Отменить",
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.deleteDrink(msg.logId, silent = true)
                    }
                }
                is SnackbarMessage.Info -> {
                    snackbarHostState.showSnackbar(
                        message = msg.text,
                        duration = SnackbarDuration.Short
                    )
                }
                is SnackbarMessage.Error -> {
                    snackbarHostState.showSnackbar(
                        message = msg.text,
                        duration = SnackbarDuration.Long
                    )
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("rail_${tab.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                ) {
                    when (val state = uiState) {
                        is UiState.Loading -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(36.dp))
                                Text(
                                    text = if (isGuestMode) "Загрузка..." else "Синхронизация с облаком...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        is UiState.Error -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Не удалось загрузить данные",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Button(onClick = { viewModel.syncPendingWidgetLogs() }) {
                                    Text("Повторить")
                                }
                            }
                        }

                        is UiState.Success -> {
                            Crossfade(
                                targetState = currentTab,
                                label = "tab_transition"
                            ) { tab ->
                                when (tab) {
                                    AppTab.TODAY -> TodayScreen(
                                        state = state.data,
                                        isGuestMode = isGuestMode,
                                        onAddDrink = { amount, drink ->
                                            viewModel.addDrink(amount, drink)
                                        },
                                        onUpdateDrink = { id, amount, drink ->
                                            viewModel.updateDrink(id, amount, drink)
                                        },
                                        onDeleteDrink = { id ->
                                            viewModel.deleteDrink(id)
                                        },
                                        onOpenReminders = {
                                            currentTab = AppTab.REMINDERS
                                        },
                                        onOpenAccount = {
                                            currentTab = AppTab.GOAL
                                        }
                                    )

                                    AppTab.HISTORY -> HistoryScreen(
                                        state = state.data,
                                        onUpdateDrink = { id, amount, drink ->
                                            viewModel.updateDrink(id, amount, drink)
                                        },
                                        onDeleteDrink = { id ->
                                            viewModel.deleteDrink(id)
                                        }
                                    )

                                    AppTab.REMINDERS -> RemindersScreen(
                                        state = state.data,
                                        onSaveSettings = { updated, message ->
                                            viewModel.saveSettings(updated, message)
                                        },
                                        onSendTestNotification = {
                                            viewModel.sendTestNotification()
                                        }
                                    )

                                    AppTab.GOAL -> GoalWidgetScreen(
                                        state = state.data,
                                        isGuestMode = isGuestMode,
                                        userEmail = userEmail,
                                        onSaveGoal = { mode, weight, activity, hot, manual, cup ->
                                            viewModel.updateGoalSettings(
                                                current = state.data.settings,
                                                mode = mode,
                                                weightKg = weight,
                                                activity = activity,
                                                hotWeather = hot,
                                                manualGoalMl = manual,
                                                defaultCupMl = cup
                                            )
                                        },
                                        onNotify = { viewModel.notifyMessage(it) },
                                        onSignInSuccess = onSignedIn,
                                        onSignOut = {
                                            signOutFromGoogle(
                                                context = context,
                                                credentialManager = credentialManager,
                                                scope = scope,
                                                onSignOutComplete = onSignedOut
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
