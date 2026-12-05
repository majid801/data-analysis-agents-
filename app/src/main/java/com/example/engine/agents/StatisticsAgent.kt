package com.example.engine.agents

import com.example.domain.model.ColumnType
import com.example.domain.model.ConfidenceIntervalItem
import com.example.domain.model.DataTable
import com.example.domain.model.DatasetProfile
import com.example.domain.model.RegressionSummary
import com.example.domain.model.StatisticalReport
import com.example.domain.model.StatisticalTestResult
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

object StatisticsAgent {

    fun analyze(table: DataTable, profile: DatasetProfile): StatisticalReport {
        val cis = mutableListOf<ConfidenceIntervalItem>()
        val tests = mutableListOf<StatisticalTestResult>()
        val regressions = mutableListOf<RegressionSummary>()
        val notes = mutableListOf<String>()

        val numericCols = profile.columns.filter {
            it.type == ColumnType.NUMERIC_INT || it.type == ColumnType.NUMERIC_FLOAT
        }

        // 1. 95% Confidence Intervals for numeric columns
        for (col in numericCols) {
            val n = col.nonNullCount
            val mean = col.mean ?: continue
            val sd = col.stdDev ?: continue
            if (n >= 2) {
                val se = sd / sqrt(n.toDouble())
                val tCrit = if (n >= 30) 1.96 else 2.04
                cis.add(
                    ConfidenceIntervalItem(
                        columnName = col.name,
                        mean = mean,
                        lower95 = mean - tCrit * se,
                        upper95 = mean + tCrit * se,
                        standardError = se
                    )
                )
            }
        }

        // 2. Welch's Two-Sample t-test (binary categorical vs numeric target)
        val binaryCol = profile.columns.firstOrNull {
            (it.type == ColumnType.BOOLEAN || it.type == ColumnType.CATEGORICAL) && it.uniqueCount == 2
        }
        val targetNum = numericCols.lastOrNull()
        if (binaryCol != null && targetNum != null) {
            val bIdx = table.headers.indexOf(binaryCol.name)
            val nIdx = table.headers.indexOf(targetNum.name)
            val grouped = table.rows.mapNotNull { r ->
                val g = r.getOrNull(bIdx)?.trim()
                val v = r.getOrNull(nIdx)?.trim()?.toDoubleOrNull()
                if (!g.isNullOrBlank() && v != null) g to v else null
            }.groupBy({ it.first }, { it.second })

            if (grouped.size == 2) {
                val keys = grouped.keys.toList()
                val g1 = grouped[keys[0]] ?: emptyList()
                val g2 = grouped[keys[1]] ?: emptyList()
                if (g1.size >= 3 && g2.size >= 3) {
                    val m1 = g1.average()
                    val m2 = g2.average()
                    val v1 = variance(g1, m1)
                    val v2 = variance(g2, m2)
                    val se = sqrt(v1 / g1.size + v2 / g2.size).coerceAtLeast(1e-9)
                    val tStat = (m1 - m2) / se
                    val dfNum = (v1 / g1.size + v2 / g2.size).pow(2)
                    val dfDen = ((v1 / g1.size).pow(2) / (g1.size - 1)) + ((v2 / g2.size).pow(2) / (g2.size - 1))
                    val df = if (dfDen > 1e-12) (dfNum / dfDen) else (g1.size + g2.size - 2).toDouble()
                    val pVal = twoTailedNormalApprox(abs(tStat), df)
                    tests.add(
                        StatisticalTestResult(
                            testName = "Welch's Independent t-Test",
                            targetInfo = "${targetNum.name} by ${binaryCol.name} (${keys[0]} vs ${keys[1]})",
                            statisticName = "t",
                            statisticValue = tStat,
                            pValue = pVal,
                            degreesOfFreedom = "%.1f".format(Locale.US, df),
                            significant = pVal < 0.05,
                            assumptionCheck = "Welch correction handles unequal group variances (n1=${g1.size}, n2=${g2.size}).",
                            interpretation = if (pVal < 0.05) {
                                "Statistically significant mean difference (${"%.2f".format(Locale.US, m1)} vs ${"%.2f".format(Locale.US, m2)}, p=${fmtP(pVal)})."
                            } else {
                                "No statistically significant difference at α=0.05 (p=${fmtP(pVal)})."
                            }
                        )
                    )
                }
            }
        }

        // 3. One-Way ANOVA (multi-class categorical vs numeric)
        val multiCat = profile.columns.firstOrNull {
            it.type == ColumnType.CATEGORICAL && it.uniqueCount in 3..8
        }
        if (multiCat != null && targetNum != null) {
            val cIdx = table.headers.indexOf(multiCat.name)
            val nIdx = table.headers.indexOf(targetNum.name)
            val groups = table.rows.mapNotNull { r ->
                val g = r.getOrNull(cIdx)?.trim()
                val v = r.getOrNull(nIdx)?.trim()?.toDoubleOrNull()
                if (!g.isNullOrBlank() && v != null) g to v else null
            }.groupBy({ it.first }, { it.second }).filterValues { it.size >= 2 }

            if (groups.size >= 3) {
                val allVals = groups.values.flatten()
                val grandMean = allVals.average()
                val ssBetween = groups.values.sumOf { g -> g.size * (g.average() - grandMean).pow(2) }
                val ssWithin = groups.values.sumOf { g -> val gm = g.average(); g.sumOf { (it - gm).pow(2) } }
                val dfBetween = (groups.size - 1).toDouble()
                val dfWithin = (allVals.size - groups.size).toDouble().coerceAtLeast(1.0)
                val msBetween = ssBetween / dfBetween
                val msWithin = (ssWithin / dfWithin).coerceAtLeast(1e-9)
                val fStat = msBetween / msWithin
                val pVal = fDistApproxPValue(fStat, dfBetween, dfWithin)
                tests.add(
                    StatisticalTestResult(
                        testName = "One-Way ANOVA",
                        targetInfo = "${targetNum.name} across ${groups.size} ${multiCat.name} groups",
                        statisticName = "F",
                        statisticValue = fStat,
                        pValue = pVal,
                        degreesOfFreedom = "${dfBetween.toInt()}, ${dfWithin.toInt()}",
                        significant = pVal < 0.05,
                        assumptionCheck = "Tests equality of group means across ${groups.size} independent categories (N=${allVals.size}).",
                        interpretation = if (pVal < 0.05) {
                            "Significant variance across ${multiCat.name} groups (F=${"%.2f".format(Locale.US, fStat)}, p=${fmtP(pVal)})."
                        } else {
                            "Group means do not differ significantly (F=${"%.2f".format(Locale.US, fStat)}, p=${fmtP(pVal)})."
                        }
                    )
                )
            }
        }

        // 4. Chi-Square Test of Independence (two categorical/boolean columns)
        val catPairs = profile.columns.filter {
            (it.type == ColumnType.CATEGORICAL || it.type == ColumnType.BOOLEAN) && it.uniqueCount in 2..8
        }
        if (catPairs.size >= 2) {
            val c1 = catPairs[0]
            val c2 = catPairs[1]
            val idx1 = table.headers.indexOf(c1.name)
            val idx2 = table.headers.indexOf(c2.name)
            val obs = mutableMapOf<Pair<String, String>, Int>()
            val rowTotals = mutableMapOf<String, Int>()
            val colTotals = mutableMapOf<String, Int>()
            var total = 0
            for (r in table.rows) {
                val v1 = r.getOrNull(idx1)?.trim()
                val v2 = r.getOrNull(idx2)?.trim()
                if (!v1.isNullOrBlank() && !v2.isNullOrBlank()) {
                    obs[v1 to v2] = (obs[v1 to v2] ?: 0) + 1
                    rowTotals[v1] = (rowTotals[v1] ?: 0) + 1
                    colTotals[v2] = (colTotals[v2] ?: 0) + 1
                    total++
                }
            }
            if (total >= 10 && rowTotals.size >= 2 && colTotals.size >= 2) {
                var chi2 = 0.0
                for ((rk, rTotal) in rowTotals) {
                    for ((ck, cTotal) in colTotals) {
                        val expected = (rTotal.toDouble() * cTotal.toDouble()) / total
                        val observed = (obs[rk to ck] ?: 0).toDouble()
                        if (expected > 0.0) {
                            chi2 += (observed - expected).pow(2) / expected
                        }
                    }
                }
                val df = (rowTotals.size - 1) * (colTotals.size - 1)
                val pVal = chiSquarePValue(chi2, df)
                tests.add(
                    StatisticalTestResult(
                        testName = "Chi-Square Independence Test",
                        targetInfo = "${c1.name} × ${c2.name}",
                        statisticName = "χ²",
                        statisticValue = chi2,
                        pValue = pVal,
                        degreesOfFreedom = "$df",
                        significant = pVal < 0.05,
                        assumptionCheck = "Contingency table ${rowTotals.size}×${colTotals.size} (N=$total).",
                        interpretation = if (pVal < 0.05) {
                            "${c1.name} and ${c2.name} are statistically associated (χ²=${"%.2f".format(Locale.US, chi2)}, p=${fmtP(pVal)})."
                        } else {
                            "No statistically significant association between ${c1.name} and ${c2.name} (p=${fmtP(pVal)})."
                        }
                    )
                )
            }
        }

        // 5. Simple OLS Regression on top correlated pairs
        for (pair in profile.topCorrelations.take(3)) {
            val idxX = table.headers.indexOf(pair.colA)
            val idxY = table.headers.indexOf(pair.colB)
            val xs = mutableListOf<Double>()
            val ys = mutableListOf<Double>()
            for (r in table.rows) {
                val x = r.getOrNull(idxX)?.trim()?.toDoubleOrNull()
                val y = r.getOrNull(idxY)?.trim()?.toDoubleOrNull()
                if (x != null && y != null) {
                    xs.add(x)
                    ys.add(y)
                }
            }
            if (xs.size >= 4) {
                val mx = xs.average()
                val my = ys.average()
                var sxx = 0.0
                var sxy = 0.0
                for (i in xs.indices) {
                    sxx += (xs[i] - mx).pow(2)
                    sxy += (xs[i] - mx) * (ys[i] - my)
                }
                val slope = if (sxx > 1e-12) sxy / sxx else 0.0
                val intercept = my - slope * mx
                val r2 = pair.pearsonR.pow(2)
                val df = (xs.size - 2).coerceAtLeast(1)
                val tVal = if (r2 < 0.9999) abs(pair.pearsonR) * sqrt(df / (1.0 - r2)) else 20.0
                val pVal = twoTailedNormalApprox(tVal, df.toDouble())
                regressions.add(
                    RegressionSummary(
                        targetColumn = pair.colB,
                        featureColumn = pair.colA,
                        slope = slope,
                        intercept = intercept,
                        rSquared = r2,
                        pValue = pVal,
                        equation = "${pair.colB} = ${"%.3f".format(Locale.US, slope)}·${pair.colA} ${if (intercept >= 0) "+" else "-"} ${"%.2f".format(Locale.US, abs(intercept))}"
                    )
                )
            }
        }

        notes.add("All hypothesis tests evaluate statistical significance at α = 0.05 without assuming equal group sizes.")
        if (profile.rowCount < 30) {
            notes.add("Sample size N=${profile.rowCount} is below 30; interpret parametric p-values cautiously.")
        }

        return StatisticalReport(
            confidenceIntervals = cis,
            tests = tests,
            regressions = regressions,
            notes = notes
        )
    }

    private fun variance(values: List<Double>, mean: Double): Double {
        if (values.size <= 1) return 0.0
        return values.sumOf { (it - mean).pow(2) } / (values.size - 1)
    }

    private fun normalCdf(z: Double): Double {
        return 0.5 * (1.0 + erfApprox(z / sqrt(2.0)))
    }

    // Abramowitz & Stegun 7.1.26 approximation (max error ~1.5e-7)
    private fun erfApprox(x: Double): Double {
        val sign = if (x < 0) -1.0 else 1.0
        val ax = abs(x)
        val t = 1.0 / (1.0 + 0.3275911 * ax)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-ax * ax)
        return sign * y
    }

    private fun twoTailedNormalApprox(t: Double, df: Double): Double {
        // Adjust t toward z for small df using Cornish-Fisher style scaling
        val effectiveZ = if (df > 1.0) t * sqrt(1.0 - 1.0 / (4.0 * df + 1.0)) else t * 0.7
        return (2.0 * (1.0 - normalCdf(abs(effectiveZ)))).coerceIn(1e-6, 1.0)
    }

    private fun fDistApproxPValue(f: Double, df1: Double, df2: Double): Double {
        if (f <= 0.0) return 1.0
        // Wilson-Hilferty transformation to standard normal
        val a = 2.0 / (9.0 * df1)
        val b = 2.0 / (9.0 * df2)
        val num = (1.0 - b) * f.pow(1.0 / 3.0) - (1.0 - a)
        val den = sqrt(b * f.pow(2.0 / 3.0) + a)
        val z = if (den > 1e-12) num / den else 0.0
        return (1.0 - normalCdf(z)).coerceIn(1e-6, 1.0)
    }

    private fun chiSquarePValue(chi2: Double, df: Int): Double {
        if (chi2 <= 0.0 || df <= 0) return 1.0
        // Wilson-Hilferty cube-root normal approximation for chi-square
        val k = df.toDouble()
        val z = ((chi2 / k).pow(1.0 / 3.0) - (1.0 - 2.0 / (9.0 * k))) / sqrt(2.0 / (9.0 * k))
        return (1.0 - normalCdf(z)).coerceIn(1e-6, 1.0)
    }

    private fun fmtP(p: Double): String = if (p < 0.001) "<0.001" else "%.4f".format(Locale.US, p)
}
