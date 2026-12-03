package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.HourlyScreenPoint
import com.example.domain.TelemetryCalculators
import com.example.ui.theme.LocalSupremeColors
import kotlin.math.roundToInt

@Composable
fun BatteryArcGauge(
    percentage: Int,
    isCharging: Boolean,
    statusLabel: String,
    powerSource: String,
    modifier: Modifier = Modifier
) {
    val ext = LocalSupremeColors.current
    val activeColor = when {
        isCharging -> ext.tealPulse
        percentage <= 20 -> ext.coralDischarge
        else -> ext.cyanAccent
    }
    val trackColor = ext.cardBorder.copy(alpha = 0.65f)
    val sweep = (percentage.coerceIn(0, 100) / 100f) * 260f

    Box(
        modifier = modifier.size(154.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(144.dp)) {
            val strokeWidth = 14.dp.toPx()
            val pad = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            drawArc(
                color = trackColor,
                startAngle = 140f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(activeColor.copy(alpha = 0.7f), activeColor, ext.tealPulse)
                ),
                startAngle = 140f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$percentage%",
                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelLarge,
                color = activeColor
            )
            Text(
                text = powerSource,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun Hourly24ScreenChart(
    points: List<HourlyScreenPoint>,
    modifier: Modifier = Modifier
) {
    val ext = LocalSupremeColors.current
    val gridColor = ext.cardBorder.copy(alpha = 0.4f)
    val barColor = ext.cyanAccent
    val avgColor = ext.amberCharge
    var selectedHour by remember { mutableIntStateOf(-1) }

    val maxMs = (points.maxOfOrNull { maxOf(it.screenOnMs, it.historicalAvgMs ?: 0L) } ?: 1L)
        .coerceAtLeast(60_000L)

    Column(modifier = modifier.fillMaxWidth()) {
        if (selectedHour in 0..23) {
            val pt = points.getOrNull(selectedHour)
            if (pt != null) {
                Text(
                    text = "%02d:00–%02d:00 • Actual: %s (%.1f%%) • Hist Avg: %s".format(
                        pt.hour,
                        (pt.hour + 1) % 24,
                        TelemetryCalculators.formatDurationSeconds(pt.screenOnMs),
                        pt.pctOfDay,
                        pt.historicalAvgMs?.let { TelemetryCalculators.formatDurationSeconds(it) } ?: "Unavailable"
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = ext.cyanAccent,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
        } else {
            Text(
                text = "Tap any hour bar to inspect exact duration vs historical average",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(155.dp)
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        val colWidth = size.width / 24f
                        val idx = (offset.x / colWidth).toInt().coerceIn(0, 23)
                        selectedHour = if (selectedHour == idx) -1 else idx
                    }
                }
        ) {
            val count = 24
            val slotW = size.width / count
            val barW = (slotW * 0.62f).coerceAtLeast(4f)
            val chartH = size.height - 16f

            // Horizontal reference lines
            listOf(0.25f, 0.5f, 0.75f, 1.0f).forEach { frac ->
                val y = chartH * (1f - frac)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Bars for actual hourly screen-on
            points.forEachIndexed { idx, p ->
                val ratio = (p.screenOnMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
                val barH = (chartH * ratio).coerceAtLeast(if (p.screenOnMs > 0L) 4f else 0f)
                val x = idx * slotW + (slotW - barW) / 2f
                val isSelected = idx == selectedHour
                drawRoundRect(
                    color = if (isSelected) ext.tealPulse else barColor.copy(alpha = 0.82f),
                    topLeft = Offset(x, chartH - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            }

            // Historical hourly average polyline overlay
            val avgPath = Path()
            var started = false
            points.forEachIndexed { idx, p ->
                val avgMs = p.historicalAvgMs
                if (avgMs != null) {
                    val ratio = (avgMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
                    val x = idx * slotW + slotW / 2f
                    val y = chartH * (1f - ratio)
                    if (!started) {
                        avgPath.moveTo(x, y)
                        started = true
                    } else {
                        avgPath.lineTo(x, y)
                    }
                    drawCircle(color = avgColor, radius = 2.8.dp.toPx(), center = Offset(x, y))
                }
            }
            if (started) {
                drawPath(
                    path = avgPath,
                    color = avgColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("00h", "06h", "12h", "18h", "23h").forEach { lbl ->
                Text(
                    text = lbl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = "■ Actual Screen-On",
                style = MaterialTheme.typography.labelSmall,
                color = barColor
            )
            Text(
                text = "● Historical Hourly Avg",
                style = MaterialTheme.typography.labelSmall,
                color = avgColor
            )
        }
    }
}

data class LineChartSeriesPoint(
    val value: Float,
    val isScreenOn: Boolean = true
)

@Composable
fun TelemetryLineChart(
    title: String,
    unit: String,
    points: List<LineChartSeriesPoint>,
    lineColor: Color,
    showScreenBands: Boolean = true,
    modifier: Modifier = Modifier
) {
    val ext = LocalSupremeColors.current
    val gridColor = ext.cardBorder.copy(alpha = 0.45f)
    Column(modifier = modifier.fillMaxWidth()) {
        val minVal = points.minOfOrNull { it.value }
        val maxVal = points.maxOfOrNull { it.value }
        val avgVal = if (points.isNotEmpty()) points.map { it.value }.average().toFloat() else null

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (minVal != null && maxVal != null && avgVal != null) {
                    "Min %.1f • Avg %.1f • Max %.1f %s".format(minVal, avgVal, maxVal, unit)
                } else {
                    "Unavailable"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))

        if (points.size < 2 || minVal == null || maxVal == null) {
            Text(
                text = "Insufficient samples for $title curve",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 18.dp)
            )
        } else {
            val range = (maxVal - minVal).takeIf { it > 0.001f } ?: 1f
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
            ) {
                val n = points.size
                val stepX = size.width / (n - 1).coerceAtLeast(1)

                if (showScreenBands) {
                    for (i in 0 until n - 1) {
                        if (points[i].isScreenOn) {
                            drawRect(
                                color = ext.cyanAccent.copy(alpha = 0.06f),
                                topLeft = Offset(i * stepX, 0f),
                                size = Size(stepX + 1f, size.height)
                            )
                        }
                    }
                }

                listOf(0.25f, 0.5f, 0.75f).forEach { f ->
                    val y = size.height * f
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }

                val path = Path()
                val fillPath = Path()
                points.forEachIndexed { idx, pt ->
                    val x = idx * stepX
                    val norm = ((pt.value - minVal) / range).coerceIn(0f, 1f)
                    val y = size.height * (1f - norm * 0.86f - 0.07f)
                    if (idx == 0) {
                        path.moveTo(x, y)
                        fillPath.moveTo(x, size.height)
                        fillPath.lineTo(x, y)
                    } else {
                        path.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    if (idx == n - 1) {
                        fillPath.lineTo(x, size.height)
                        fillPath.close()
                    }
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent)
                    )
                )
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
    }
}

@Composable
fun DualComparisonBar(
    leftLabel: String,
    leftValueText: String,
    leftBytes: Long,
    leftColor: Color,
    rightLabel: String,
    rightValueText: String,
    rightBytes: Long,
    rightColor: Color,
    modifier: Modifier = Modifier
) {
    val total = (leftBytes + rightBytes).coerceAtLeast(1L)
    val leftFrac = (leftBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
        ) {
            drawRoundRect(
                color = rightColor.copy(alpha = 0.85f),
                size = size,
                cornerRadius = CornerRadius(20f, 20f)
            )
            if (leftFrac > 0f) {
                drawRoundRect(
                    color = leftColor,
                    size = Size(size.width * leftFrac, size.height),
                    cornerRadius = CornerRadius(20f, 20f)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "$leftLabel: $leftValueText (${(leftFrac * 100f).roundToInt()}%)",
                style = MaterialTheme.typography.labelMedium,
                color = leftColor
            )
            Text(
                text = "$rightLabel: $rightValueText (${((1f - leftFrac) * 100f).roundToInt()}%)",
                style = MaterialTheme.typography.labelMedium,
                color = rightColor
            )
        }
    }
}
