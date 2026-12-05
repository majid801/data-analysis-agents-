package com.example.engine.agents

import com.example.domain.model.ColumnProfile
import com.example.domain.model.ColumnType
import com.example.domain.model.CorrelationPair
import com.example.domain.model.DatasetProfile
import com.example.domain.model.DataTable
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

object ProfilingAgent {

    fun profile(table: DataTable): DatasetProfile {
        val rowCount = table.rowCount
        val colCount = table.columnCount
        val rowStrings = table.rows.map { row -> row.joinToString("\u0001") { it.trim() } }
        val duplicateCount = rowCount - rowStrings.toSet().size

        var totalMissing = 0
        val colProfiles = mutableListOf<ColumnProfile>()

        for ((colIdx, header) in table.headers.withIndex()) {
            val type = table.columnTypes[header] ?: ColumnType.TEXT
            val rawCol = table.rows.map { it.getOrNull(colIdx) ?: "" }
            val nonNullTrimmed = rawCol.filter { !IngestionAgent.isMissing(it) }.map { it.trim() }
            val missingCount = rowCount - nonNullTrimmed.size
            totalMissing += missingCount
            val missingPct = if (rowCount > 0) (missingCount * 100.0 / rowCount) else 0.0

            val uniqueSet = nonNullTrimmed.toSet()
            val uniqueCount = uniqueSet.size
            val cardinality = if (nonNullTrimmed.isNotEmpty()) uniqueCount.toDouble() / nonNullTrimmed.size else 0.0

            val warnings = mutableListOf<String>()
            val whitespaceCount = rawCol.count { it != it.trim() }
            if (whitespaceCount > 0) {
                warnings.add("$whitespaceCount cells have leading/trailing spaces")
            }
            if (type == ColumnType.CATEGORICAL) {
                val lowerMap = nonNullTrimmed.groupBy { it.lowercase() }
                val caseMismatch = lowerMap.count { (_, vals) -> vals.toSet().size > 1 }
                if (caseMismatch > 0) {
                    warnings.add("$caseMismatch categories have inconsistent capitalization")
                }
            }
            if (type == ColumnType.DATETIME) {
                val slashCount = nonNullTrimmed.count { it.contains('/') }
                val dashCount = nonNullTrimmed.count { it.contains('-') }
                if (slashCount > 0 && dashCount > 0) {
                    warnings.add("Mixed date formats ('/' vs '-') detected")
                }
            }
            if (uniqueCount <= 1 && nonNullTrimmed.isNotEmpty()) {
                warnings.add("Constant column (zero variance)")
            }

            val freqMap = nonNullTrimmed.groupingBy { it }.eachCount()
            val topCats = freqMap.entries.sortedByDescending { it.value }.take(6).map { it.key to it.value }
            val mode = topCats.firstOrNull()?.first

            var minVal: Double? = null
            var maxVal: Double? = null
            var meanVal: Double? = null
            var medianVal: Double? = null
            var varianceVal: Double? = null
            var stdDevVal: Double? = null
            var q1Val: Double? = null
            var q3Val: Double? = null
            var iqrVal: Double? = null
            var p5Val: Double? = null
            var p95Val: Double? = null
            var skewVal: Double? = null
            var outlierCount = 0

            if (type == ColumnType.NUMERIC_INT || type == ColumnType.NUMERIC_FLOAT) {
                val nums = nonNullTrimmed.mapNotNull { it.toDoubleOrNull() }.sorted()
                if (nums.isNotEmpty()) {
                    minVal = nums.first()
                    maxVal = nums.last()
                    val sum = nums.sum()
                    val mean = sum / nums.size
                    meanVal = mean
                    medianVal = percentile(nums, 0.50)
                    q1Val = percentile(nums, 0.25)
                    q3Val = percentile(nums, 0.75)
                    iqrVal = q3Val - q1Val
                    p5Val = percentile(nums, 0.05)
                    p95Val = percentile(nums, 0.95)
                    val variance = if (nums.size > 1) nums.sumOf { (it - mean).pow(2) } / (nums.size - 1) else 0.0
                    varianceVal = variance
                    val stdDev = sqrt(variance)
                    stdDevVal = stdDev
                    if (stdDev > 1e-9 && nums.size >= 3) {
                        val m3 = nums.sumOf { ((it - mean) / stdDev).pow(3) } / nums.size
                        skewVal = m3
                    }
                    val lowFence = q1Val - 1.5 * iqrVal
                    val highFence = q3Val + 1.5 * iqrVal
                    outlierCount = if (iqrVal > 0.0) nums.count { it < lowFence || it > highFence } else 0
                }
            }

            colProfiles.add(
                ColumnProfile(
                    name = header,
                    index = colIdx,
                    type = type,
                    nonNullCount = nonNullTrimmed.size,
                    missingCount = missingCount,
                    missingPct = missingPct,
                    uniqueCount = uniqueCount,
                    cardinalityRatio = cardinality,
                    min = minVal,
                    max = maxVal,
                    mean = meanVal,
                    median = medianVal,
                    mode = mode,
                    variance = varianceVal,
                    stdDev = stdDevVal,
                    q1 = q1Val,
                    q3 = q3Val,
                    iqr = iqrVal,
                    p5 = p5Val,
                    p95 = p95Val,
                    skewness = skewVal,
                    outlierCount = outlierCount,
                    topCategories = topCats,
                    formatWarnings = warnings,
                    sampleValues = nonNullTrimmed.take(4)
                )
            )
        }

        val numericHeaders = colProfiles
            .filter { it.type == ColumnType.NUMERIC_INT || it.type == ColumnType.NUMERIC_FLOAT }
            .map { it.name }

        val corrMatrix = mutableMapOf<String, MutableMap<String, Double>>()
        val corrPairs = mutableListOf<CorrelationPair>()
        for (i in numericHeaders.indices) {
            val hA = numericHeaders[i]
            val idxA = table.headers.indexOf(hA)
            val rowMap = corrMatrix.getOrPut(hA) { mutableMapOf() }
            rowMap[hA] = 1.0
            for (j in i + 1 until numericHeaders.size) {
                val hB = numericHeaders[j]
                val idxB = table.headers.indexOf(hB)
                val r = pearsonCorrelation(table.rows, idxA, idxB)
                rowMap[hB] = r
                corrMatrix.getOrPut(hB) { mutableMapOf() }[hA] = r
                corrPairs.add(CorrelationPair(hA, hB, r))
            }
        }
        val sortedCorrPairs = corrPairs.sortedByDescending { abs(it.pearsonR) }

        val leakageWarnings = mutableListOf<String>()
        for (pair in sortedCorrPairs) {
            if (abs(pair.pearsonR) >= 0.96) {
                leakageWarnings.add("Near-collinear pair: '${pair.colA}' and '${pair.colB}' (r = ${"%.3f".format(pair.pearsonR)}). Exclude one if predicting the other.")
            }
        }
        colProfiles.filter { it.cardinalityRatio > 0.95 && (it.type == ColumnType.TEXT || it.type == ColumnType.CATEGORICAL) && rowCount >= 10 }
            .forEach { cp ->
                leakageWarnings.add("'${cp.name}' looks like an identifier (${cp.uniqueCount}/${rowCount} unique). Drop before ML training.")
            }

        val suggestedTargets = mutableListOf<String>()
        val targetKeywords = listOf("churn", "target", "label", "class", "status", "breach", "readmitted", "revenue", "sales", "price", "score", "latency")
        colProfiles.forEach { cp ->
            val lower = cp.name.lowercase()
            if (targetKeywords.any { lower.contains(it) }) {
                suggestedTargets.add(cp.name)
            }
        }
        if (suggestedTargets.isEmpty()) {
            colProfiles.lastOrNull { it.type == ColumnType.BOOLEAN || (it.type == ColumnType.CATEGORICAL && it.uniqueCount in 2..6) }
                ?.let { suggestedTargets.add(it.name) }
            numericHeaders.lastOrNull()?.let { suggestedTargets.add(it) }
        }

        val totalCells = (rowCount * colCount).coerceAtLeast(1)
        val missingPenalty = (totalMissing.toDouble() / totalCells) * 45.0
        val dupPenalty = (duplicateCount.toDouble() / rowCount.coerceAtLeast(1)) * 25.0
        val warningCols = colProfiles.count { it.formatWarnings.isNotEmpty() }
        val formatPenalty = (warningCols.toDouble() / colCount.coerceAtLeast(1)) * 20.0
        val totalOutliers = colProfiles.sumOf { it.outlierCount }
        val outlierPenalty = ((totalOutliers.toDouble() / totalCells) * 35.0).coerceAtMost(10.0)
        val qualityScore = (100.0 - missingPenalty - dupPenalty - formatPenalty - outlierPenalty).coerceIn(0.0, 100.0)

        val summaryInsights = buildList {
            add("Ingested $rowCount rows × $colCount columns (${numericHeaders.size} numeric, ${colCount - numericHeaders.size} categorical/date/text).")
            if (totalMissing > 0) add("Detected $totalMissing missing cells across ${colProfiles.count { it.missingCount > 0 }} columns.")
            if (duplicateCount > 0) add("Found $duplicateCount exact duplicate records.")
            sortedCorrPairs.firstOrNull()?.let {
                add("Strongest numeric correlation: ${it.colA} ↔ ${it.colB} (r = ${"%.3f".format(it.pearsonR)}).")
            }
        }

        return DatasetProfile(
            datasetId = table.datasetId,
            rowCount = rowCount,
            columnCount = colCount,
            duplicateRowCount = duplicateCount,
            totalMissingCells = totalMissing,
            memoryEstimateBytes = table.originalSizeBytes,
            qualityScore = qualityScore,
            columns = colProfiles,
            numericHeaders = numericHeaders,
            correlationMatrix = corrMatrix,
            topCorrelations = sortedCorrPairs,
            leakageWarnings = leakageWarnings,
            suggestedTargets = suggestedTargets.distinct(),
            summaryInsights = summaryInsights
        )
    }

    fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted.first()
        val pos = p * (sorted.size - 1)
        val low = pos.toInt()
        val high = (low + 1).coerceAtMost(sorted.lastIndex)
        val frac = pos - low
        return sorted[low] + frac * (sorted[high] - sorted[low])
    }

    fun pearsonCorrelation(rows: List<List<String>>, idxA: Int, idxB: Int): Double {
        val xs = mutableListOf<Double>()
        val ys = mutableListOf<Double>()
        for (r in rows) {
            val a = r.getOrNull(idxA)?.trim()?.toDoubleOrNull()
            val b = r.getOrNull(idxB)?.trim()?.toDoubleOrNull()
            if (a != null && b != null) {
                xs.add(a)
                ys.add(b)
            }
        }
        if (xs.size < 3) return 0.0
        val meanX = xs.average()
        val meanY = ys.average()
        var num = 0.0
        var denX = 0.0
        var denY = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - meanX
            val dy = ys[i] - meanY
            num += dx * dy
            denX += dx * dx
            denY += dy * dy
        }
        val den = sqrt(denX * denY)
        return if (den < 1e-12) 0.0 else (num / den).coerceIn(-1.0, 1.0)
    }
}
