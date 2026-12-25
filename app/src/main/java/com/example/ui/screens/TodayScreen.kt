package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiNature
import androidx.compose.material.icons.rounded.LocalBar
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.DrinkType
import com.example.data.WaterLog
import com.example.data.formatMl
import com.example.data.formatTimeFromMillis
import com.example.ui.state.HydrationDashboardState
import com.example.ui.theme.DrinkCoffeeColor
import com.example.ui.theme.DrinkElectrolytesColor
import com.example.ui.theme.DrinkJuiceColor
import com.example.ui.theme.DrinkTeaColor
import com.example.ui.theme.DrinkWaterColor
import com.example.ui.theme.WaveDarkBottom
import com.example.ui.theme.WaveDarkTop
import com.example.ui.theme.WaveLightBottom
import com.example.ui.theme.WaveLightTop
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    state: HydrationDashboardState,
    isGuestMode: Boolean = false,
    onAddDrink: (Int, DrinkType) -> Unit,
    onUpdateDrink: (String, Int, DrinkType) -> Unit,
    onDeleteDrink: (String) -> Unit,
    onOpenReminders: () -> Unit,
    onOpenAccount: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showCustomSheet by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<WaterLog?>(null) }

    val quickVolumes = listOf(150, 250, 330, 500)
    val percent = (state.progress * 100f).roundToInt().coerceIn(0, 999)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header with streak badge
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Сегодня",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (state.remainingMl > 0) {
                                "Осталось ${formatMl(state.remainingMl)}"
                            } else {
                                "Дневная цель достигнута!"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.remainingMl == 0) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isGuestMode) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(onClick = onOpenAccount)
                                    .testTag("guest_mode_badge")
                            ) {
                                Text(
                                    text = "Гость",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = "Серия дней",
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${state.currentStreakDays} дн.",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }
            }

            // Expressive Liquid Wave Progress Card
            item {
                Card(
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LiquidProgressGauge(
                            progress = state.progress.coerceIn(0f, 1f),
                            consumedMl = state.todayEffectiveMl,
                            goalMl = state.settings.dailyGoalMl,
                            percent = percent,
                            modifier = Modifier.size(216.dp)
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Reminder status pill
                        val reminderActive = state.settings.remindersEnabled &&
                            state.nextReminderMillis > System.currentTimeMillis()
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (reminderActive) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(onClick = onOpenReminders)
                                .testTag("next_reminder_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (state.settings.remindersEnabled) {
                                        Icons.Rounded.NotificationsActive
                                    } else {
                                        Icons.Rounded.NotificationsOff
                                    },
                                    contentDescription = "Напоминание",
                                    tint = if (reminderActive) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        !state.settings.remindersEnabled -> "Напоминания выключены"
                                        reminderActive -> "Следующее напоминание в ${formatTimeFromMillis(state.nextReminderMillis)}"
                                        else -> "Настроить расписание напоминаний"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (reminderActive) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        if (state.todayRawMl != state.todayEffectiveMl && state.todayRawMl > 0) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Всего жидкости: ${formatMl(state.todayRawMl)} (с учетом коэффициентов напитков)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // Quick Add Controls
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Быстро добавить воду",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickVolumes.forEach { volume ->
                            FilledTonalButton(
                                onClick = { onAddDrink(volume, DrinkType.WATER) },
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("quick_add_$volume")
                            ) {
                                Text(
                                    text = "+$volume",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showCustomSheet = true },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("custom_drink_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Другой напиток",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Другой объем или напиток (чай, кофе, сок...)",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // Today's Consumption Log Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Журнал за сегодня",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${state.todayLogs.size} зап.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.todayLogs.isEmpty()) {
                item {
                    EmptyDayCard(onAddFirstGlass = { onAddDrink(state.settings.defaultCupMl, DrinkType.WATER) })
                }
            } else {
                items(
                    items = state.todayLogs,
                    key = { it.id.ifBlank { it.loggedAtMillis.toString() } }
                ) { log ->
                    WaterLogRow(
                        log = log,
                        onEdit = { editingLog = log },
                        onDelete = { if (log.id.isNotBlank()) onDeleteDrink(log.id) }
                    )
                }
            }
        }
    }

    if (showCustomSheet) {
        DrinkEditorSheet(
            title = "Добавить напиток",
            initialAmount = state.settings.defaultCupMl,
            initialDrink = DrinkType.WATER,
            onDismiss = { showCustomSheet = false },
            onSave = { amount, drink ->
                showCustomSheet = false
                onAddDrink(amount, drink)
            }
        )
    }

    val toEdit = editingLog
    if (toEdit != null) {
        DrinkEditorSheet(
            title = "Изменить запись",
            initialAmount = toEdit.amountMl,
            initialDrink = toEdit.resolvedDrinkType(),
            onDismiss = { editingLog = null },
            onSave = { amount, drink ->
                editingLog = null
                if (toEdit.id.isNotBlank()) {
                    onUpdateDrink(toEdit.id, amount, drink)
                }
            }
        )
    }
}

@Composable
private fun LiquidProgressGauge(
    progress: Float,
    consumedMl: Int,
    goalMl: Int,
    percent: Int,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val waveTop = if (isDark) WaveDarkTop else WaveLightTop
    val waveBottom = if (isDark) WaveDarkBottom else WaveLightBottom
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val primaryRing = MaterialTheme.colorScheme.primary

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 120f),
        label = "hydration_progress"
    )

    val infinite = rememberInfiniteTransition(label = "water_wave")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    val onLiquidText = if (animatedProgress > 0.56f) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val onLiquidSub = if (animatedProgress > 0.56f) {
        Color.White.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 10.dp.toPx()
            val inset = strokeWidth / 2f
            val radius = (size.minDimension - strokeWidth * 2.4f) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Outer background ring
            drawCircle(
                color = trackColor,
                radius = radius + strokeWidth,
                center = center,
                style = Stroke(width = strokeWidth * 0.7f)
            )

            // Outer progress arc
            drawArc(
                color = primaryRing,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                topLeft = Offset(center.x - radius - strokeWidth, center.y - radius - strokeWidth),
                size = androidx.compose.ui.geometry.Size(
                    (radius + strokeWidth) * 2f,
                    (radius + strokeWidth) * 2f
                ),
                style = Stroke(width = strokeWidth * 0.75f, cap = StrokeCap.Round)
            )

            // Inner glass vessel circle
            val innerCircle = Path().apply {
                addOval(
                    androidx.compose.ui.geometry.Rect(
                        left = center.x - radius,
                        top = center.y - radius,
                        right = center.x + radius,
                        bottom = center.y + radius
                    )
                )
            }

            drawCircle(
                color = trackColor.copy(alpha = 0.45f),
                radius = radius,
                center = center
            )

            // Clipped dual sine waves inside vessel
            clipPath(innerCircle) {
                val liquidTopY = (center.y + radius) - (radius * 2f * animatedProgress)
                val amplitude = if (animatedProgress in 0.02f..0.98f) 9.dp.toPx() else 2.dp.toPx()

                // Secondary soft wave behind
                val backWave = Path().apply {
                    moveTo(center.x - radius - inset, center.y + radius + inset)
                    val steps = 40
                    for (i in 0..steps) {
                        val frac = i.toFloat() / steps
                        val x = (center.x - radius) + frac * radius * 2f
                        val y = liquidTopY + sin(frac * 2f * PI.toFloat() - wavePhase * 1.1f).toFloat() * amplitude * 0.8f - 4.dp.toPx()
                        lineTo(x, y)
                    }
                    lineTo(center.x + radius + inset, center.y + radius + inset)
                    close()
                }
                drawPath(
                    path = backWave,
                    color = waveTop.copy(alpha = 0.42f)
                )

                // Front gradient wave
                val frontWave = Path().apply {
                    moveTo(center.x - radius - inset, center.y + radius + inset)
                    val steps = 40
                    for (i in 0..steps) {
                        val frac = i.toFloat() / steps
                        val x = (center.x - radius) + frac * radius * 2f
                        val y = liquidTopY + sin(frac * 2f * PI.toFloat() + wavePhase).toFloat() * amplitude
                        lineTo(x, y)
                    }
                    lineTo(center.x + radius + inset, center.y + radius + inset)
                    close()
                }
                drawPath(
                    path = frontWave,
                    brush = Brush.verticalGradient(
                        colors = listOf(waveTop, waveBottom),
                        startY = liquidTopY - amplitude,
                        endY = center.y + radius
                    )
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.displayMedium,
                color = onLiquidText
            )
            Text(
                text = formatMl(consumedMl),
                style = MaterialTheme.typography.titleMedium,
                color = onLiquidText,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "из ${formatMl(goalMl)}",
                style = MaterialTheme.typography.bodySmall,
                color = onLiquidSub
            )
        }
    }
}

@Composable
private fun EmptyDayCard(onAddFirstGlass: () -> Unit) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_day_1798197290040)
    } else {
        null
    }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AsyncImage(
                model = R.drawable.img_empty_day_1798197290040,
                contentDescription = "Пустой журнал воды на сегодня",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(120.dp)
                    .clip(RoundedCornerShape(24.dp))
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "День только начинается",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Отметьте первый стакан воды, чтобы запустить ваш ритм гидратации.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onAddFirstGlass,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("first_glass_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.WaterDrop,
                    contentDescription = "Добавить воду",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Выпить первый стакан")
            }
        }
    }
}

@Composable
fun WaterLogRow(
    log: WaterLog,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val drink = log.resolvedDrinkType()
    val accentColor = drinkColor(drink)
    val icon = drinkIcon(drink)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = drink.labelRu,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${drink.labelRu} • ${formatMl(log.amountMl)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val subtitle = if (log.effectiveMl != log.amountMl) {
                    "${formatTimeFromMillis(log.loggedAtMillis)} • в норму ${formatMl(log.effectiveMl)} (${drink.percentLabel})"
                } else {
                    formatTimeFromMillis(log.loggedAtMillis)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onEdit,
                modifier = Modifier.testTag("edit_log_${log.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Изменить запись",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_log_${log.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Удалить запись",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrinkEditorSheet(
    title: String,
    initialAmount: Int,
    initialDrink: DrinkType,
    onDismiss: () -> Unit,
    onSave: (Int, DrinkType) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var amount by remember { mutableIntStateOf(initialAmount.coerceIn(50, 1500)) }
    var selectedDrink by remember { mutableStateOf(initialDrink) }
    val effective = selectedDrink.effectiveAmount(amount)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = "Тип напитка",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DrinkType.entries.take(3).forEach { drink ->
                    FilterChip(
                        selected = selectedDrink == drink,
                        onClick = { selectedDrink = drink },
                        label = { Text("${drink.labelRu} ${drink.percentLabel}", maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DrinkType.entries.drop(3).forEach { drink ->
                    FilterChip(
                        selected = selectedDrink == drink,
                        onClick = { selectedDrink = drink },
                        label = { Text("${drink.labelRu} ${drink.percentLabel}", maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = "Объем",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatMl(amount),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = amount.toFloat(),
                    onValueChange = { amount = ((it.roundToInt() + 12) / 25) * 25 },
                    valueRange = 50f..1500f,
                    modifier = Modifier.testTag("drink_volume_slider")
                )
                if (effective != amount) {
                    Text(
                        text = "Вклад в дневную норму: ${formatMl(effective)} (коэффициент ${selectedDrink.percentLabel})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = { onSave(amount, selectedDrink) },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("save_drink_button")
            ) {
                Text(
                    text = "Сохранить ${formatMl(amount)}",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}

fun drinkIcon(drink: DrinkType): ImageVector = when (drink) {
    DrinkType.WATER -> Icons.Rounded.WaterDrop
    DrinkType.ELECTROLYTES -> Icons.Rounded.Bolt
    DrinkType.TEA -> Icons.Rounded.EmojiNature
    DrinkType.JUICE -> Icons.Rounded.LocalBar
    DrinkType.COFFEE -> Icons.Rounded.Coffee
}

fun drinkColor(drink: DrinkType): Color = when (drink) {
    DrinkType.WATER -> DrinkWaterColor
    DrinkType.ELECTROLYTES -> DrinkElectrolytesColor
    DrinkType.TEA -> DrinkTeaColor
    DrinkType.JUICE -> DrinkJuiceColor
    DrinkType.COFFEE -> DrinkCoffeeColor
}
