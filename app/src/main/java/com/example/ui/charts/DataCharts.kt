package com.example.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.ForecastResult
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.VioletAccent
import java.util.Locale
import kotlin.math.abs

enum class ChartKind(val label: String) {
    BAR("Bar Chart"),
    LINE("Line Chart"),
    AREA("Area Chart"),
    HISTOGRAM("Histogram"),
    BOX_PLOT("Box Plot"),
    SCATTER("Scatter Plot"),
    DONUT("Pie / Donut"),
    HEATMAP("Correlation Heatmap")
}

private val chartPalette = listOf(ElectricCyan, EmeraldSignal, AmberPulse, VioletAccent, RoseAlert, Color(0xFF38BDF8))

@Composable
fun BarOrHistogramChart(
    items: List<Pair<String, Double>>,
    barColor: Color = ElectricCyan,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) {
        Text("No numeric values available for chart.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val maxVal = items.maxOf { abs(it.second) }.takeIf { it > 1e-9 } ?: 1.0
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
        ) {
            val leftPad = 12.dp.toPx()
            val bottomPad = 14.dp.toPx()
            val usableW = size.width - leftPad * 2
            val usableH = size.height - bottomPad - 12.dp.toPx()

            for (g in 0..3) {
                val y = 12.dp.toPx() + usableH * (g / 3f)
                drawLine(gridColor, Offset(leftPad, y), Offset(size.width - leftPad, y), strokeWidth = 1f)
            }

            val slotW = usableW / items.size.coerceAtLeast(1)
            val barW = (slotW * 0.62f).coerceAtMost(48.dp.toPx())
            items.forEachIndexed { idx, (_, value) ->
                val hRatio = (abs(value) / maxVal).toFloat().coerceIn(0.03f, 1f)
                val barH = usableH * hRatio
                val x = leftPad + idx * slotW + (slotW - barW) / 2f
                val y = 12.dp.toPx() + usableH - barH
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x, y),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items.forEach { (label, value) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (abs(value) >= 1000) "%,.0f".format(Locale.US, value) else "%.1f".format(Locale.US, value),
                        style = MaterialTheme.typography.labelSmall,
                        color = barColor
                    )
                    Text(
                        text = label.take(10),
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun LineOrAreaChart(
    points: List<Pair<String, Double>>,
    lineColor: Color = EmeraldSignal,
    fillArea: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (points.size < 2) {
        Text("Need at least 2 points for line/area chart.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val minY = points.minOf { it.second }
    val maxY = points.maxOf { it.second }
    val rangeY = (maxY - minY).takeIf { it > 1e-9 } ?: 1.0
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
        ) {
            val pad = 16.dp.toPx()
            val w = size.width - pad * 2
            val h = size.height - pad * 2
            for (g in 0..3) {
                val y = pad + h * (g / 3f)
                drawLine(gridColor, Offset(pad, y), Offset(size.width - pad, y), strokeWidth = 1f)
            }
            val coords = points.mapIndexed { idx, (_, v) ->
                val x = pad + w * (idx.toFloat() / (points.size - 1).coerceAtLeast(1))
                val y = pad + h * (1f - ((v - minY) / rangeY).toFloat())
                Offset(x, y)
            }
            if (fillArea && coords.isNotEmpty()) {
                val areaPath = Path().apply {
                    moveTo(coords.first().x, pad + h)
                    coords.forEach { lineTo(it.x, it.y) }
                    lineTo(coords.last().x, pad + h)
                    close()
                }
                drawPath(areaPath, color = lineColor.copy(alpha = 0.22f))
            }
            val linePath = Path().apply {
                coords.forEachIndexed { idx, pt ->
                    if (idx == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                }
            }
            drawPath(linePath, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            coords.forEach { pt ->
                drawCircle(color = lineColor, radius = 4.dp.toPx(), center = pt)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(points.first().first.take(12), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Min ${"%.1f".format(Locale.US, minY)} · Max ${"%.1f".format(Locale.US, maxY)}", style = MaterialTheme.typography.labelSmall, color = lineColor)
            Text(points.last().first.take(12), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ScatterChart(
    points: List<Pair<Double, Double>>,
    xLabel: String,
    yLabel: String,
    dotColor: Color = ElectricCyan,
    modifier: Modifier = Modifier
) {
    if (points.size < 2) {
        Text("Need at least 2 numeric pairs for scatter plot.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val minX = points.minOf { it.first }
    val maxX = points.maxOf { it.first }
    val minY = points.minOf { it.second }
    val maxY = points.maxOf { it.second }
    val rX = (maxX - minX).takeIf { it > 1e-9 } ?: 1.0
    val rY = (maxY - minY).takeIf { it > 1e-9 } ?: 1.0
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
        ) {
            val pad = 18.dp.toPx()
            val w = size.width - pad * 2
            val h = size.height - pad * 2
            drawRect(gridColor, Offset(pad, pad), Size(w, h), style = Stroke(width = 1f))
            points.take(250).forEach { (xv, yv) ->
                val cx = pad + w * ((xv - minX) / rX).toFloat()
                val cy = pad + h * (1f - ((yv - minY) / rY).toFloat())
                drawCircle(color = dotColor.copy(alpha = 0.78f), radius = 4.5.dp.toPx(), center = Offset(cx, cy))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("X: $xLabel [${"%.1f".format(Locale.US, minX)}..${"%.1f".format(Locale.US, maxX)}]", style = MaterialTheme.typography.labelSmall)
            Text("Y: $yLabel [${"%.1f".format(Locale.US, minY)}..${"%.1f".format(Locale.US, maxY)}]", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun BoxPlotChart(
    min: Double,
    q1: Double,
    median: Double,
    q3: Double,
    max: Double,
    label: String,
    accent: Color = VioletAccent
) {
    val span = (max - min).takeIf { it > 1e-9 } ?: 1.0
    val lineColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
        ) {
            val pad = 24.dp.toPx()
            val w = size.width - pad * 2
            val cy = size.height / 2f
            fun xOf(v: Double) = pad + w * ((v - min) / span).toFloat()

            val xMin = xOf(min)
            val xQ1 = xOf(q1)
            val xMed = xOf(median)
            val xQ3 = xOf(q3)
            val xMax = xOf(max)

            // Whiskers
            drawLine(lineColor, Offset(xMin, cy), Offset(xQ1, cy), strokeWidth = 2.dp.toPx())
            drawLine(lineColor, Offset(xQ3, cy), Offset(xMax, cy), strokeWidth = 2.dp.toPx())
            drawLine(lineColor, Offset(xMin, cy - 12.dp.toPx()), Offset(xMin, cy + 12.dp.toPx()), strokeWidth = 2.dp.toPx())
            drawLine(lineColor, Offset(xMax, cy - 12.dp.toPx()), Offset(xMax, cy + 12.dp.toPx()), strokeWidth = 2.dp.toPx())

            // IQR Box
            val boxH = 38.dp.toPx()
            drawRoundRect(
                color = accent.copy(alpha = 0.28f),
                topLeft = Offset(xQ1, cy - boxH / 2f),
                size = Size((xQ3 - xQ1).coerceAtLeast(4f), boxH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )
            drawRoundRect(
                color = accent,
                topLeft = Offset(xQ1, cy - boxH / 2f),
                size = Size((xQ3 - xQ1).coerceAtLeast(4f), boxH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                style = Stroke(width = 2.dp.toPx())
            )
            // Median
            drawLine(EmeraldSignal, Offset(xMed, cy - boxH / 2f), Offset(xMed, cy + boxH / 2f), strokeWidth = 3.dp.toPx())
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Min ${"%.1f".format(Locale.US, min)}", style = MaterialTheme.typography.labelSmall)
            Text("Q1 ${"%.1f".format(Locale.US, q1)}", style = MaterialTheme.typography.labelSmall)
            Text("Med ${"%.1f".format(Locale.US, median)}", style = MaterialTheme.typography.labelSmall, color = EmeraldSignal)
            Text("Q3 ${"%.1f".format(Locale.US, q3)}", style = MaterialTheme.typography.labelSmall)
            Text("Max ${"%.1f".format(Locale.US, max)}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun DonutDistributionChart(slices: List<Pair<String, Int>>) {
    val total = slices.sumOf { it.second }.coerceAtLeast(1)
    if (slices.isEmpty()) {
        Text("No categorical slices available.", style = MaterialTheme.typography.bodySmall)
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Canvas(modifier = Modifier.size(138.dp)) {
            var start = -90f
            slices.forEachIndexed { idx, (_, count) ->
                val sweep = (count.toFloat() / total) * 360f
                drawArc(
                    color = chartPalette[idx % chartPalette.size],
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = 22.dp.toPx(), cap = StrokeCap.Butt)
                )
                start += sweep
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            slices.forEachIndexed { idx, (label, count) ->
                val pct = count * 100.0 / total
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(chartPalette[idx % chartPalette.size], CircleShape)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$label (${"%.1f".format(Locale.US, pct)}%)",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun CorrelationHeatmapGrid(
    headers: List<String>,
    matrix: Map<String, Map<String, Double>>
) {
    if (headers.size < 2) {
        Text("Need at least 2 numeric columns for correlation matrix.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val cols = headers.take(6)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(modifier = Modifier.width(82.dp))
            cols.forEach { h ->
                Text(
                    text = h.take(8),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(56.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        cols.forEach { rCol ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = rCol.take(10),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(82.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                cols.forEach { cCol ->
                    val r = matrix[rCol]?.get(cCol) ?: 0.0
                    val bg = when {
                        r >= 0.0 -> EmeraldSignal.copy(alpha = (0.15f + 0.7f * r.toFloat()).coerceIn(0.1f, 0.9f))
                        else -> RoseAlert.copy(alpha = (0.15f + 0.7f * abs(r).toFloat()).coerceIn(0.1f, 0.9f))
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 56.dp, height = 34.dp)
                            .background(bg, MaterialTheme.shapes.extraSmall),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "%.2f".format(Locale.US, r),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ForecastTrendChart(forecast: ForecastResult, modifier: Modifier = Modifier) {
    val pts = forecast.points
    if (pts.size < 2) return
    val minY = pts.minOf { minOf(it.lowerBound, it.actual ?: it.forecast) }
    val maxY = pts.maxOf { maxOf(it.upperBound, it.actual ?: it.forecast) }
    val rangeY = (maxY - minY).takeIf { it > 1e-9 } ?: 1.0

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
        ) {
            val pad = 16.dp.toPx()
            val w = size.width - pad * 2
            val h = size.height - pad * 2
            fun yOf(v: Double) = pad + h * (1f - ((v - minY) / rangeY).toFloat())
            fun xOf(i: Int) = pad + w * (i.toFloat() / (pts.size - 1).coerceAtLeast(1))

            // 95% confidence band
            val bandPath = Path().apply {
                pts.forEachIndexed { i, p ->
                    if (i == 0) moveTo(xOf(i), yOf(p.upperBound)) else lineTo(xOf(i), yOf(p.upperBound))
                }
                for (i in pts.indices.reversed()) {
                    lineTo(xOf(i), yOf(pts[i].lowerBound))
                }
                close()
            }
            drawPath(bandPath, color = AmberPulse.copy(alpha = 0.16f))

            // Forecast dashed line
            val fcPath = Path().apply {
                pts.forEachIndexed { i, p ->
                    if (i == 0) moveTo(xOf(i), yOf(p.forecast)) else lineTo(xOf(i), yOf(p.forecast))
                }
            }
            drawPath(
                fcPath,
                color = AmberPulse,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                )
            )

            // Actual solid line
            val actualPts = pts.mapIndexedNotNull { i, p -> p.actual?.let { Offset(xOf(i), yOf(it)) } }
            if (actualPts.size >= 2) {
                val actPath = Path().apply {
                    actualPts.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
                }
                drawPath(actPath, color = ElectricCyan, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Cyan: Historical Actuals", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
            Text("Amber Dashed: Forecast + 95% CI", style = MaterialTheme.typography.labelSmall, color = AmberPulse)
        }
    }
}
