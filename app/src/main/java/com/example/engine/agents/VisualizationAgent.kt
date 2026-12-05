package com.example.engine.agents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.example.domain.model.ChartRecommendation
import com.example.domain.model.ColumnType
import com.example.domain.model.DataTable
import com.example.domain.model.DatasetProfile
import com.example.domain.model.EdaFinding
import java.io.File
import java.util.Locale
import kotlin.math.abs

object VisualizationAgent {

    fun planCharts(
        table: DataTable,
        profile: DatasetProfile,
        edaFindings: List<EdaFinding>
    ): List<ChartRecommendation> {
        val recs = mutableListOf<ChartRecommendation>()
        val numCols = profile.numericHeaders
        val catCols = profile.columns.filter {
            (it.type == ColumnType.CATEGORICAL || it.type == ColumnType.BOOLEAN) && it.uniqueCount in 2..12
        }.map { it.name }
        val dateCols = profile.columns.filter { it.type == ColumnType.DATETIME }.map { it.name }

        // 1. Categorical x Primary Numeric Bar Chart
        if (catCols.isNotEmpty() && numCols.isNotEmpty()) {
            val x = catCols.first()
            val y = numCols.last()
            val insight = edaFindings.firstOrNull { it.scope == "Group-By" }?.detail
                ?: "Compares mean $y across ${x} segments."
            recs.add(ChartRecommendation("BAR", "Mean $y by $x", x, y, insight))
        }

        // 2. Time-Series Line/Area Chart
        if (dateCols.isNotEmpty() && numCols.isNotEmpty()) {
            val x = dateCols.first()
            val y = numCols.last()
            val insight = edaFindings.firstOrNull { it.scope == "Time-Series" }?.detail
                ?: "Tracks $y trajectory chronologically across $x."
            recs.add(ChartRecommendation("LINE", "$y Trend over $x", x, y, insight))
        }

        // 3. Distribution Histogram
        if (numCols.isNotEmpty()) {
            val y = numCols.last()
            val cp = profile.columns.firstOrNull { it.name == y }
            val insight = if (cp != null) {
                "Mean=${fmt(cp.mean ?: 0.0)}, Median=${fmt(cp.median ?: 0.0)}, SD=${fmt(cp.stdDev ?: 0.0)} (${cp.outlierCount} Tukey outliers)."
            } else "Frequency distribution of $y."
            recs.add(ChartRecommendation("HISTOGRAM", "$y Distribution", catCols.firstOrNull() ?: y, y, insight))
        }

        // 4. Bivariate Scatter Plot
        if (numCols.size >= 2) {
            val topPair = profile.topCorrelations.firstOrNull()
            val x = topPair?.colA ?: numCols[0]
            val y = topPair?.colB ?: numCols[1]
            val r = topPair?.pearsonR ?: 0.0
            recs.add(
                ChartRecommendation(
                    kindName = "SCATTER",
                    title = "$y vs $x",
                    xColumn = x,
                    yColumn = y,
                    insight = "Pearson r = ${"%.3f".format(Locale.US, r)} (${if (abs(r) >= 0.5) "strong" else "moderate/weak"} linear relationship)."
                )
            )
        }

        // 5. Box Plot
        if (numCols.isNotEmpty()) {
            val y = numCols.first()
            val cp = profile.columns.firstOrNull { it.name == y }
            recs.add(
                ChartRecommendation(
                    kindName = "BOX_PLOT",
                    title = "$y Quartiles & Outliers",
                    xColumn = catCols.firstOrNull() ?: y,
                    yColumn = y,
                    insight = "Q1=${fmt(cp?.q1 ?: 0.0)}, Median=${fmt(cp?.median ?: 0.0)}, Q3=${fmt(cp?.q3 ?: 0.0)}, IQR=${fmt(cp?.iqr ?: 0.0)}."
                )
            )
        }

        // 6. Donut Breakdown
        if (catCols.isNotEmpty()) {
            val x = catCols.first()
            val cp = profile.columns.firstOrNull { it.name == x }
            val top = cp?.topCategories?.firstOrNull()
            recs.add(
                ChartRecommendation(
                    kindName = "DONUT",
                    title = "$x Share Breakdown",
                    xColumn = x,
                    yColumn = numCols.lastOrNull() ?: x,
                    insight = if (top != null && cp.nonNullCount > 0) {
                        "'${top.first}' is the largest segment at ${"%.1f".format(Locale.US, top.second * 100.0 / cp.nonNullCount)}%."
                    } else "Proportional share across $x categories."
                )
            )
        }

        // 7. Correlation Heatmap
        if (numCols.size >= 2) {
            val top = profile.topCorrelations.firstOrNull()
            recs.add(
                ChartRecommendation(
                    kindName = "HEATMAP",
                    title = "Pearson Correlation Matrix",
                    xColumn = numCols.first(),
                    yColumn = numCols.last(),
                    insight = top?.let { "Strongest link: ${it.colA} ↔ ${it.colB} (r=${"%.3f".format(Locale.US, it.pearsonR)})." }
                        ?: "Pairwise correlations across ${numCols.size} numeric features."
                )
            )
        }

        return recs
    }

    fun explainChart(
        kindName: String,
        xCol: String,
        yCol: String,
        table: DataTable,
        profile: DatasetProfile
    ): String {
        val yProf = profile.columns.firstOrNull { it.name == yCol }
        val xProf = profile.columns.firstOrNull { it.name == xCol }
        return when (kindName) {
            "BAR" -> {
                val xIdx = table.headers.indexOf(xCol)
                val yIdx = table.headers.indexOf(yCol)
                val grouped = if (xIdx >= 0 && yIdx >= 0) {
                    table.rows.mapNotNull { r ->
                        val g = r.getOrNull(xIdx)?.trim()
                        val v = r.getOrNull(yIdx)?.trim()?.toDoubleOrNull()
                        if (!g.isNullOrBlank() && v != null) g to v else null
                    }.groupBy({ it.first }, { it.second }).mapValues { (_, vs) -> vs.average() }
                } else emptyMap()
                val top = grouped.maxByOrNull { it.value }
                val bot = grouped.minByOrNull { it.value }
                if (top != null && bot != null) {
                    "Across ${grouped.size} $xCol groups, '${top.key}' leads with avg $yCol=${fmt(top.value)} while '${bot.key}' averages ${fmt(bot.value)}."
                } else "Displays average $yCol grouped by $xCol."
            }
            "HISTOGRAM", "BOX_PLOT" -> {
                if (yProf?.mean != null) {
                    "$yCol spans [${fmt(yProf.min ?: 0.0)} .. ${fmt(yProf.max ?: 0.0)}] with median ${fmt(yProf.median ?: 0.0)}, IQR ${fmt(yProf.iqr ?: 0.0)}, and ${yProf.outlierCount} Tukey outliers."
                } else "Select a numeric Y column to inspect its spread."
            }
            "SCATTER" -> {
                val r = profile.correlationMatrix[xCol]?.get(yCol)
                if (r != null) "Correlation r = ${"%.3f".format(Locale.US, r)} between $xCol and $yCol (R² = ${"%.1f".format(Locale.US, r * r * 100)}% shared linear variance)."
                else "Plots paired numeric observations of $xCol vs $yCol."
            }
            "DONUT" -> {
                val top = xProf?.topCategories?.firstOrNull()
                if (top != null && (xProf.nonNullCount > 0)) {
                    "${xProf.uniqueCount} unique $xCol categories; '${top.first}' leads at ${"%.1f".format(Locale.US, top.second * 100.0 / xProf.nonNullCount)}%."
                } else "Categorical share distribution for $xCol."
            }
            "HEATMAP" -> {
                val top = profile.topCorrelations.firstOrNull()
                top?.let { "Strongest numeric correlation in matrix: ${it.colA} ↔ ${it.colB} (r=${"%.3f".format(Locale.US, it.pearsonR)})." }
                    ?: "Correlation matrix across ${profile.numericHeaders.size} numeric columns."
            }
            else -> "Chronological trend of $yCol ordered by $xCol across ${table.rowCount} records."
        }
    }

    fun exportChartPng(
        context: Context,
        title: String,
        insight: String,
        seriesItems: List<Pair<String, Double>>
    ): File {
        val dir = File(context.filesDir, "charts").apply { mkdirs() }
        val safeName = title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(36)
        val file = File(dir, "${safeName}_chart.png")

        val width = 1080
        val height = 680
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#0B111E"))

        val titlePaint = Paint().apply {
            color = Color.parseColor("#00D4FF")
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val subPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 22f
            isAntiAlias = true
        }
        val barPaint = Paint().apply {
            color = Color.parseColor("#10B981")
            isAntiAlias = true
        }
        val gridPaint = Paint().apply {
            color = Color.parseColor("#334155")
            strokeWidth = 2f
        }
        val valPaint = Paint().apply {
            color = Color.WHITE
            textSize = 20f
            isAntiAlias = true
        }

        canvas.drawText(title.take(44), 48f, 64f, titlePaint)
        canvas.drawText(insight.take(86), 48f, 102f, subPaint)

        val chartTop = 145f
        val chartBottom = 560f
        val chartLeft = 60f
        val chartRight = width - 60f
        val chartH = chartBottom - chartTop
        val chartW = chartRight - chartLeft

        for (g in 0..3) {
            val y = chartTop + chartH * (g / 3f)
            canvas.drawLine(chartLeft, y, chartRight, y, gridPaint)
        }

        val items = seriesItems.take(12)
        if (items.isNotEmpty()) {
            val maxV = items.maxOf { abs(it.second) }.takeIf { it > 1e-9 } ?: 1.0
            val slotW = chartW / items.size
            val barW = (slotW * 0.6f).coerceAtMost(72f)
            items.forEachIndexed { idx, (lbl, v) ->
                val ratio = (abs(v) / maxV).toFloat().coerceIn(0.04f, 1f)
                val barH = chartH * ratio
                val x = chartLeft + idx * slotW + (slotW - barW) / 2f
                val y = chartBottom - barH
                canvas.drawRoundRect(x, y, x + barW, chartBottom, 8f, 8f, barPaint)
                canvas.drawText(fmt(v), x, (y - 8f).coerceAtLeast(chartTop + 16f), valPaint)
                canvas.drawText(lbl.take(8), x, chartBottom + 34f, subPaint)
            }
        } else {
            canvas.drawText("Correlation Matrix / Summary exported from DataMind AI", chartLeft, 340f, subPaint)
        }

        canvas.drawText("Generated locally by DataMind AI Visualization Agent", 48f, height - 28f, subPaint)
        file.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        bitmap.recycle()
        return file
    }

    private fun fmt(v: Double): String = if (abs(v) >= 1000) "%,.1f".format(Locale.US, v) else "%.2f".format(Locale.US, v)
}
