package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.DaySummary
import com.example.data.DrinkType
import com.example.data.WaterLog
import com.example.data.formatMl
import com.example.ui.state.HydrationDashboardState
import kotlin.math.max
import kotlin.math.roundToInt

private enum class HistoryRange(val label: String) {
    WEEK("Неделя"),
    MONTH("Месяц")
}

@Composable
fun HistoryScreen(
    state: HydrationDashboardState,
    onUpdateDrink: (String, Int, DrinkType) -> Unit,
    onDeleteDrink: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var range by remember { mutableStateOf(HistoryRange.WEEK) }
    var selectedDateKey by remember { mutableStateOf(state.dailySummariesWeek.lastOrNull()?.dateKey) }
    var editingLog by remember { mutableStateOf<WaterLog?>(null) }

    val summaries = when (range) {
        HistoryRange.WEEK -> state.dailySummariesWeek
        HistoryRange.MONTH -> state.dailySummariesMonth
    }

    val averageMl = remember(summaries) {
        val active = summaries.filter { it.totalEffectiveMl > 0 }
        if (active.isEmpty()) 0 else active.sumOf { it.totalEffectiveMl } / active.size
    }
    val completedDays = remember(summaries) { summaries.count { it.goalMet } }
    val completionPercent = remember(summaries) {
        if (summaries.isEmpty()) 0 else ((completedDays.toFloat() / summaries.size) * 100f).roundToInt()
    }

    val activeKey = selectedDateKey ?: summaries.lastOrNull()?.dateKey
    val selectedSummary = summaries.firstOrNull { it.dateKey == activeKey }
    val selectedLogs = remember(state.allLogs, activeKey) {
        state.allLogs.filter { it.dateKey == activeKey }
    }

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
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "История",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HistoryRange.entries.forEach { item ->
                            FilterChip(
                                selected = range == item,
                                onClick = {
                                    range = item
                                    selectedDateKey = null
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag("history_range_${item.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // Summary KPI Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatCard(
                        icon = Icons.Rounded.WaterDrop,
                        label = "Среднее",
                        value = formatMl(averageMl),
                        modifier = Modifier.weight(1f)
                    )
                    StatCard(
                        icon = Icons.Rounded.LocalFireDepartment,
                        label = "Лучшая серия",
                        value = "${state.bestStreakDays} дн.",
                        modifier = Modifier.weight(1f)
                    )
                    StatCard(
                        icon = Icons.Rounded.CheckCircle,
                        label = "Норма",
                        value = "$completionPercent%",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Bar Chart Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (range == HistoryRange.WEEK) "Последние 7 дней" else "Последние 30 дней",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Цель ${formatMl(state.settings.dailyGoalMl)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        HydrationBarChart(
                            summaries = summaries,
                            goalMl = state.settings.dailyGoalMl,
                            selectedDateKey = activeKey,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        if (range == HistoryRange.WEEK) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                summaries.forEach { day ->
                                    val isSelected = day.dateKey == activeKey
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (isSelected) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                                }
                                            )
                                            .clickable { selectedDateKey = day.dateKey },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = day.shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        } else {
                            val firstLabel = summaries.firstOrNull()?.fullDateLabel.orEmpty()
                            val lastLabel = summaries.lastOrNull()?.fullDateLabel.orEmpty()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = firstLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Дней с нормой: $completedDays из ${summaries.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = lastLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Selected Day Breakdown
            if (selectedSummary != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Записи за ${selectedSummary.fullDateLabel}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "${formatMl(selectedSummary.totalEffectiveMl)} из ${formatMl(selectedSummary.goalMl)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selectedSummary.goalMet) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Text(
                                    text = "Норма!",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (selectedLogs.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "За этот день записей пока нет.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    }
                } else {
                    items(
                        items = selectedLogs,
                        key = { "hist_${it.id.ifBlank { it.loggedAtMillis.toString() }}" }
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
private fun StatCard(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HydrationBarChart(
    summaries: List<DaySummary>,
    goalMl: Int,
    selectedDateKey: String?,
    modifier: Modifier = Modifier
) {
    val barColor = MaterialTheme.colorScheme.secondary
    val metColor = MaterialTheme.colorScheme.primary
    val selectedColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val goalLineColor = MaterialTheme.colorScheme.outline

    Canvas(modifier = modifier) {
        if (summaries.isEmpty()) return@Canvas
        val maxVal = max(goalMl.toFloat() * 1.15f, (summaries.maxOfOrNull { it.totalEffectiveMl } ?: goalMl).toFloat())
        val count = summaries.size
        val slotWidth = size.width / count
        val barWidth = (slotWidth * if (count <= 7) 0.56f else 0.68f).coerceAtLeast(4.dp.toPx())
        val chartHeight = size.height

        // Dashed daily goal line
        val goalY = chartHeight - (goalMl.toFloat() / maxVal) * chartHeight
        drawLine(
            color = goalLineColor.copy(alpha = 0.7f),
            start = Offset(0f, goalY),
            end = Offset(size.width, goalY),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
        )

        summaries.forEachIndexed { index, summary ->
            val left = index * slotWidth + (slotWidth - barWidth) / 2f
            val ratio = (summary.totalEffectiveMl.toFloat() / maxVal).coerceIn(0f, 1f)
            val barHeight = max(ratio * chartHeight, if (summary.totalEffectiveMl > 0) 6.dp.toPx() else 0f)

            // Subtle track
            drawRoundRect(
                color = trackColor.copy(alpha = 0.45f),
                topLeft = Offset(left, 0f),
                size = Size(barWidth, chartHeight),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )

            if (barHeight > 0f) {
                val fill = when {
                    summary.dateKey == selectedDateKey -> selectedColor
                    summary.goalMet -> metColor
                    else -> barColor
                }
                drawRoundRect(
                    color = fill,
                    topLeft = Offset(left, chartHeight - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }
    }
}
