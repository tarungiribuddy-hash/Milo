package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.domain.money.MoneyUtils
import com.example.ui.theme.LocalFinanceColors

@Composable
fun CategoryDonutChart(
    items: List<Pair<String, Long>>,
    currencyCode: String,
    modifier: Modifier = Modifier
) {
    val sem = LocalFinanceColors.current
    val palette = listOf(
        sem.inflow,
        sem.outflow,
        sem.caution,
        sem.transfer,
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
        MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
    )
    val total = items.sumOf { it.second }.coerceAtLeast(1L)
    val topItems = items.take(5)
    val restTotal = items.drop(5).sumOf { it.second }
    val chartEntries = if (restTotal > 0L) topItems + ("Other" to restTotal) else topItems

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Box(modifier = Modifier.size(140.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(140.dp)) {
                val stroke = Stroke(width = 22.dp.toPx(), cap = StrokeCap.Butt)
                var startAngle = -90f
                val gap = if (chartEntries.size > 1) 3f else 0f
                chartEntries.forEachIndexed { idx, (_, value) ->
                    val sweep = ((value.toDouble() / total.toDouble()) * 360.0).toFloat()
                    drawArc(
                        color = palette[idx % palette.size],
                        startAngle = startAngle,
                        sweepAngle = (sweep - gap).coerceAtLeast(1f),
                        useCenter = false,
                        style = stroke
                    )
                    startAngle += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "Total",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    MoneyUtils.format(total, currencyCode),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chartEntries.forEachIndexed { idx, (label, amount) ->
                val pct = ((amount * 100L) / total).toInt()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(palette[idx % palette.size])
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun IncomeExpenseBarChart(
    incomeMinorUnits: Long,
    outflowMinorUnits: Long,
    transfersMinorUnits: Long,
    currencyCode: String,
    modifier: Modifier = Modifier,
    investmentsMinorUnits: Long = 0L
) {
    val sem = LocalFinanceColors.current
    val maxVal = maxOf(incomeMinorUnits, outflowMinorUnits, investmentsMinorUnits, transfersMinorUnits, 1L)
    val bars = listOf(
        Triple("Inflow", incomeMinorUnits, sem.inflow),
        Triple("Spending", outflowMinorUnits, sem.outflow),
        Triple("Investments", investmentsMinorUnits, sem.caution),
        Triple("Transfers", transfersMinorUnits, sem.transfer)
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        bars.forEach { (label, amount, color) ->
            val ratio = (amount.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        MoneyUtils.format(amount, currencyCode),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                    ) {
                        val barWidth = size.width * ratio
                        if (barWidth > 0f) {
                            drawRoundRect(
                                color = color,
                                topLeft = Offset.Zero,
                                size = Size(barWidth, size.height),
                                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DailySpendSparkBars(
    dailySpend: List<Pair<Int, Long>>,
    modifier: Modifier = Modifier,
    leftLabel: String = "Day 1",
    midLabel: String = "Mid-month",
    rightLabel: String = "Day ${dailySpend.size.coerceAtLeast(1)}"
) {
    val sem = LocalFinanceColors.current
    val maxVal = (dailySpend.maxOfOrNull { it.second } ?: 1L).coerceAtLeast(1L)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
        ) {
            if (dailySpend.isEmpty()) return@Canvas
            val count = dailySpend.size
            val gap = 3.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
            dailySpend.forEachIndexed { idx, (_, value) ->
                val x = idx * (barWidth + gap)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                if (value > 0L) {
                    val h = (value.toFloat() / maxVal.toFloat()).coerceIn(0.06f, 1f) * size.height
                    drawRoundRect(
                        color = sem.outflow,
                        topLeft = Offset(x, size.height - h),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(leftLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(midLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(rightLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
