package com.example.engine.agents

import com.example.domain.model.ColumnType
import com.example.domain.model.DataTable
import com.example.domain.model.DatasetProfile
import com.example.domain.model.EdaFinding
import java.util.Locale
import kotlin.math.abs

object EdaAgent {

    fun analyze(table: DataTable, profile: DatasetProfile): List<EdaFinding> {
        val findings = mutableListOf<EdaFinding>()

        // 1. Univariate numeric distribution & skewness
        val numericCols = profile.columns.filter {
            it.type == ColumnType.NUMERIC_INT || it.type == ColumnType.NUMERIC_FLOAT
        }
        for (col in numericCols.take(4)) {
            val mean = col.mean ?: 0.0
            val median = col.median ?: 0.0
            val skew = col.skewness ?: 0.0
            val skewLabel = when {
                skew > 0.8 -> "strongly right-skewed"
                skew < -0.8 -> "strongly left-skewed"
                abs(skew) <= 0.4 -> "approximately symmetric"
                else -> "moderately skewed"
            }
            findings.add(
                EdaFinding(
                    scope = "Univariate",
                    title = "${col.name} Distribution ($skewLabel)",
                    detail = "Mean=${fmt(mean)}, Median=${fmt(median)}, IQR=${fmt(col.iqr ?: 0.0)} (P5=${fmt(col.p5 ?: 0.0)} to P95=${fmt(col.p95 ?: 0.0)}). Detected ${col.outlierCount} Tukey outliers.",
                    metricBadge = "Skew ${"%.2f".format(Locale.US, skew)}"
                )
            )
        }

        // 2. Categorical dominance
        val catCols = profile.columns.filter {
            (it.type == ColumnType.CATEGORICAL || it.type == ColumnType.BOOLEAN) && it.topCategories.isNotEmpty()
        }
        for (col in catCols.take(3)) {
            val top = col.topCategories.first()
            val share = if (col.nonNullCount > 0) (top.second * 100.0 / col.nonNullCount) else 0.0
            findings.add(
                EdaFinding(
                    scope = "Categorical",
                    title = "${col.name}: '${top.first}' leads (${col.uniqueCount} classes)",
                    detail = "'${top.first}' accounts for ${"%.1f".format(Locale.US, share)}% (${top.second}/${col.nonNullCount}) of valid records.",
                    metricBadge = "${col.uniqueCount} unique"
                )
            )
        }

        // 3. Bivariate correlations
        for (pair in profile.topCorrelations.take(3)) {
            val strength = when {
                abs(pair.pearsonR) >= 0.7 -> "Strong"
                abs(pair.pearsonR) >= 0.4 -> "Moderate"
                else -> "Weak"
            }
            val dir = if (pair.pearsonR >= 0) "positive" else "negative"
            findings.add(
                EdaFinding(
                    scope = "Bivariate",
                    title = "$strength $dir link: ${pair.colA} vs ${pair.colB}",
                    detail = "Pearson correlation r = ${"%.3f".format(Locale.US, pair.pearsonR)}. ${if (abs(pair.pearsonR) >= 0.4) "Changes in ${pair.colA} move substantially with ${pair.colB}." else "Limited linear co-movement detected."}",
                    metricBadge = "r = ${"%.2f".format(Locale.US, pair.pearsonR)}"
                )
            )
        }

        // 4. Group-based comparative analysis (top categorical x primary numeric)
        val primaryCat = catCols.firstOrNull { it.uniqueCount in 2..8 }
        val primaryNum = numericCols.lastOrNull()
        if (primaryCat != null && primaryNum != null) {
            val catIdx = table.headers.indexOf(primaryCat.name)
            val numIdx = table.headers.indexOf(primaryNum.name)
            val grouped = table.rows.mapNotNull { r ->
                val g = r.getOrNull(catIdx)?.trim()
                val v = r.getOrNull(numIdx)?.trim()?.toDoubleOrNull()
                if (!g.isNullOrBlank() && v != null) g to v else null
            }.groupBy({ it.first }, { it.second })
                .mapValues { (_, vals) -> vals.average() }
                .entries.sortedByDescending { it.value }

            if (grouped.size >= 2) {
                val best = grouped.first()
                val lowest = grouped.last()
                val spreadPct = if (abs(lowest.value) > 1e-9) ((best.value - lowest.value) / abs(lowest.value)) * 100.0 else 0.0
                findings.add(
                    EdaFinding(
                        scope = "Group-By",
                        title = "${primaryNum.name} across ${primaryCat.name}",
                        detail = "'${best.key}' averages ${fmt(best.value)} vs '${lowest.key}' at ${fmt(lowest.value)} (${"%.1f".format(Locale.US, spreadPct)}% spread across ${grouped.size} groups).",
                        metricBadge = "+${"%.0f".format(Locale.US, spreadPct)}% gap"
                    )
                )
            }
        }

        // 5. Time-series trend check
        val dateCol = profile.columns.firstOrNull { it.type == ColumnType.DATETIME }
        if (dateCol != null && primaryNum != null) {
            val dIdx = table.headers.indexOf(dateCol.name)
            val nIdx = table.headers.indexOf(primaryNum.name)
            val pairs = table.rows.mapNotNull { r ->
                val d = r.getOrNull(dIdx)?.trim()
                val v = r.getOrNull(nIdx)?.trim()?.toDoubleOrNull()
                if (!d.isNullOrBlank() && v != null) d to v else null
            }.sortedBy { it.first }
            if (pairs.size >= 6) {
                val half = pairs.size / 2
                val earlyMean = pairs.take(half).map { it.second }.average()
                val lateMean = pairs.drop(half).map { it.second }.average()
                val pctDelta = if (abs(earlyMean) > 1e-9) (lateMean - earlyMean) / abs(earlyMean) * 100.0 else 0.0
                val dirLabel = if (pctDelta >= 2.0) "Upward" else if (pctDelta <= -2.0) "Downward" else "Stable"
                findings.add(
                    EdaFinding(
                        scope = "Time-Series",
                        title = "$dirLabel trajectory in ${primaryNum.name}",
                        detail = "Second-half average (${fmt(lateMean)}) shifted ${if (pctDelta >= 0) "+" else ""}${"%.1f".format(Locale.US, pctDelta)}% compared to first-half (${fmt(earlyMean)}) along ${dateCol.name}.",
                        metricBadge = "${if (pctDelta >= 0) "+" else ""}${"%.1f".format(Locale.US, pctDelta)}%"
                    )
                )
            }
        }

        return findings
    }

    private fun fmt(v: Double): String = if (abs(v) >= 1000) "%,.1f".format(Locale.US, v) else "%.2f".format(Locale.US, v)
}
