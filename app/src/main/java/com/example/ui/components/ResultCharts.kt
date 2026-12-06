package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ExamResult
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun AdminResultAnalyticsCard(
    results: List<ExamResult>,
    passPercentage: Int,
    modifier: Modifier = Modifier
) {
    if (results.isEmpty()) return

    val passedCount = results.count { it.status == "passed" }
    val failedCount = results.count { it.status == "failed" }
    val otherCount = (results.size - passedCount - failedCount).coerceAtLeast(0)
    val avgPct = results.map { it.percentage }.average().coerceIn(0.0, 100.0)
    val topPct = results.maxOfOrNull { it.percentage } ?: 0.0
    val passRate = if (results.isNotEmpty()) (passedCount * 100.0) / results.size else 0.0

    val topBars = results
        .sortedWith(compareBy<ExamResult> { if (it.rank > 0) it.rank else Int.MAX_VALUE }.thenByDescending { it.percentage })
        .take(8)

    ObsidianCardContainer(
        highlighted = true,
        modifier = modifier.testTag("admin_result_chart_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.BarChart,
                    contentDescription = "Result Analytics Chart",
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Result Analytics Chart", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Merit distribution & pass threshold (${passPercentage}%)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
            StatusBadge(
                text = String.format(Locale.US, "Avg %.1f%%", avgPct),
                color = SkyBlueBright,
                containerColor = SkyBlueMuted
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChartMiniStat("Pass Rate", String.format(Locale.US, "%.0f%%", passRate), EmeraldPass, Modifier.weight(1f))
            ChartMiniStat("Highest", String.format(Locale.US, "%.1f%%", topPct), SkyBlueBright, Modifier.weight(1f))
            ChartMiniStat("Passed", "$passedCount/${results.size}", AmberWarn, Modifier.weight(1f))
        }

        Spacer(Modifier.height(14.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val sideBySide = maxWidth >= 560.dp
            if (sideBySide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutcomeDonutPanel(
                        passedCount = passedCount,
                        failedCount = failedCount,
                        otherCount = otherCount,
                        passRate = passRate,
                        modifier = Modifier.weight(0.95f)
                    )
                    ScoreBarChartPanel(
                        items = topBars,
                        passPercentage = passPercentage,
                        modifier = Modifier.weight(1.45f)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutcomeDonutPanel(
                        passedCount = passedCount,
                        failedCount = failedCount,
                        otherCount = otherCount,
                        passRate = passRate,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ScoreBarChartPanel(
                        items = topBars,
                        passPercentage = passPercentage,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun StudentPerformanceChartCard(
    results: List<ExamResult>,
    passPercentage: Int = 40,
    modifier: Modifier = Modifier
) {
    if (results.isEmpty()) return

    val chronological = results.sortedBy { it.createdAtMillis }.takeLast(8)
    val avgPct = results.map { it.percentage }.average().coerceIn(0.0, 100.0)
    val bestPct = results.maxOfOrNull { it.percentage } ?: 0.0
    val passedCount = results.count { it.status == "passed" }

    ObsidianCardContainer(
        highlighted = true,
        modifier = modifier.testTag("student_result_chart_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.TrendingUp,
                    contentDescription = "Performance Trend Chart",
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Performance Chart", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Score progression across ${results.size} exam(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
            StatusBadge(
                text = String.format(Locale.US, "Avg %.1f%%", avgPct),
                color = SkyBlueBright,
                containerColor = SkyBlueMuted
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChartMiniStat("Best Score", String.format(Locale.US, "%.1f%%", bestPct), EmeraldPass, Modifier.weight(1f))
            ChartMiniStat("Average", String.format(Locale.US, "%.1f%%", avgPct), SkyBlueBright, Modifier.weight(1f))
            ChartMiniStat("Passed", "$passedCount/${results.size}", AmberWarn, Modifier.weight(1f))
        }

        Spacer(Modifier.height(14.dp))

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ObsidianBlack,
            border = BorderStroke(1.dp, ObsidianBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Score % by Examination (Dashed line = ${passPercentage}% Pass Mark)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Spacer(Modifier.height(10.dp))

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    val chartTop = 10.dp.toPx()
                    val chartBottom = h - 8.dp.toPx()
                    val chartHeight = (chartBottom - chartTop).coerceAtLeast(1f)

                    // Grid lines at 0%, 50%, 100%
                    listOf(0f, 0.5f, 1f).forEach { frac ->
                        val y = chartBottom - frac * chartHeight
                        drawLine(
                            color = ObsidianBorder.copy(alpha = 0.6f),
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    // Pass threshold dashed line
                    val passY = chartBottom - (passPercentage.coerceIn(0, 100) / 100f) * chartHeight
                    drawLine(
                        color = SkyBluePrimary.copy(alpha = 0.8f),
                        start = Offset(0f, passY),
                        end = Offset(w, passY),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )

                    val count = chronological.size.coerceAtLeast(1)
                    val slotWidth = w / count
                    val barWidth = (slotWidth * 0.42f).coerceIn(10.dp.toPx(), 34.dp.toPx())
                    val trendPoints = mutableListOf<Offset>()

                    chronological.forEachIndexed { idx, res ->
                        val pctFrac = (res.percentage.toFloat() / 100f).coerceIn(0f, 1f)
                        val barH = (pctFrac * chartHeight).coerceAtLeast(4.dp.toPx())
                        val centerX = slotWidth * idx + slotWidth / 2f
                        val left = centerX - barWidth / 2f
                        val top = chartBottom - barH
                        val barColor = if (res.percentage >= passPercentage) EmeraldPass else RoseAlert

                        drawRoundRect(
                            color = barColor.copy(alpha = 0.72f),
                            topLeft = Offset(left, top),
                            size = Size(barWidth, barH),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                        trendPoints.add(Offset(centerX, chartBottom - pctFrac * chartHeight))
                    }

                    if (trendPoints.size > 1) {
                        val path = Path().apply {
                            moveTo(trendPoints.first().x, trendPoints.first().y)
                            for (i in 1 until trendPoints.size) {
                                lineTo(trendPoints[i].x, trendPoints[i].y)
                            }
                        }
                        drawPath(
                            path = path,
                            color = SkyBlueBright,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    trendPoints.forEach { pt ->
                        drawCircle(color = ObsidianBlack, radius = 5.dp.toPx(), center = pt)
                        drawCircle(color = SkyBlueBright, radius = 3.5.dp.toPx(), center = pt)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    chronological.forEach { res ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.0f%%", res.percentage),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = if (res.percentage >= passPercentage) EmeraldPass else RoseAlert,
                                maxLines = 1
                            )
                            Text(
                                text = res.subject.ifBlank { res.examTitle }.take(7),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OutcomeDonutPanel(
    passedCount: Int,
    failedCount: Int,
    otherCount: Int,
    passRate: Double,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianBlack,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(92.dp)
            ) {
                Canvas(modifier = Modifier.size(92.dp)) {
                    val strokePx = 12.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    val total = (passedCount + failedCount + otherCount).coerceAtLeast(1).toFloat()

                    val segments = listOf(
                        passedCount to EmeraldPass,
                        failedCount to RoseAlert,
                        otherCount to AmberWarn
                    ).filter { it.first > 0 }

                    if (segments.isEmpty()) {
                        drawArc(
                            color = ObsidianBorder,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx)
                        )
                    } else {
                        var startAngle = -90f
                        segments.forEach { (count, segColor) ->
                            val sweep = (count / total) * 360f
                            drawArc(
                                color = segColor,
                                startAngle = startAngle,
                                sweepAngle = (sweep - if (segments.size > 1) 4f else 0f).coerceAtLeast(2f),
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                            startAngle += sweep
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = String.format(Locale.US, "%.0f%%", passRate),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = SkyBlueBright
                    )
                    Text("Pass", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Outcome Split", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                LegendRow("Passed", passedCount, EmeraldPass)
                LegendRow("Failed", failedCount, RoseAlert)
                if (otherCount > 0) {
                    LegendRow("Other", otherCount, AmberWarn)
                }
            }
        }
    }
}

@Composable
private fun ScoreBarChartPanel(
    items: List<ExamResult>,
    passPercentage: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianBlack,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Top Scholar Scores (%)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                Text("Pass: ${passPercentage}%", style = MaterialTheme.typography.labelSmall, color = SkyBlueBright)
            }
            Spacer(Modifier.height(10.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
            ) {
                val w = size.width
                val h = size.height
                val topPad = 6.dp.toPx()
                val bottomPad = 4.dp.toPx()
                val plotH = (h - topPad - bottomPad).coerceAtLeast(1f)

                listOf(0f, 0.5f, 1f).forEach { frac ->
                    val y = (h - bottomPad) - frac * plotH
                    drawLine(
                        color = ObsidianBorder.copy(alpha = 0.55f),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                val passY = (h - bottomPad) - (passPercentage.coerceIn(0, 100) / 100f) * plotH
                drawLine(
                    color = SkyBluePrimary.copy(alpha = 0.85f),
                    start = Offset(0f, passY),
                    end = Offset(w, passY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f)
                )

                val count = items.size.coerceAtLeast(1)
                val slotW = w / count
                val barW = (slotW * 0.54f).coerceIn(10.dp.toPx(), 32.dp.toPx())

                items.forEachIndexed { idx, r ->
                    val frac = (r.percentage.toFloat() / 100f).coerceIn(0f, 1f)
                    val barH = (frac * plotH).coerceAtLeast(4.dp.toPx())
                    val left = slotW * idx + (slotW - barW) / 2f
                    val top = (h - bottomPad) - barH
                    val barColor = if (r.percentage >= passPercentage) EmeraldPass else RoseAlert

                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(left, top),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                items.forEach { r ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.0f%%", r.percentage),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = if (r.percentage >= passPercentage) EmeraldPass else RoseAlert,
                            maxLines = 1
                        )
                        Text(
                            text = r.studentName.substringBefore(" ").take(7),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendRow(label: String, count: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "$label: $count",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
    }
}

@Composable
private fun ChartMiniStat(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1)
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
        }
    }
}
