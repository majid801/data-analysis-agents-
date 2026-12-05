package com.example.engine

import android.util.Log
import com.example.domain.model.ColumnType
import com.example.domain.model.DataTable
import com.example.domain.model.FullAnalysisBundle
import com.example.engine.agents.CleaningAgent
import com.example.engine.agents.ProfilingAgent
import com.example.engine.agents.VisualizationAgent
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import java.util.Locale

data class ChatComputationResult(
    val opDescription: String,
    val computedFacts: String,
    val deterministicAnswer: String
)

object ChatEngine {

    private const val TAG = "ChatEngine"

    private val geminiModel by lazy {
        Firebase.ai.generativeModel("gemini-3.8-flash")
    }

    fun computeGroundTruth(query: String, table: DataTable, bundle: FullAnalysisBundle?): ChatComputationResult {
        val q = query.lowercase(Locale.US).trim()
        val profile = bundle?.cleanedProfile ?: ProfilingAgent.profile(table)
        val numericCols = profile.columns.filter { it.type == ColumnType.NUMERIC_INT || it.type == ColumnType.NUMERIC_FLOAT }
        val catCols = profile.columns.filter { it.type == ColumnType.CATEGORICAL || it.type == ColumnType.BOOLEAN }

        // 0. Safe SQL-like execution: SELECT ... WHERE ... GROUP BY ... ORDER BY ... LIMIT ...
        if (q.startsWith("select ") || q.contains("group by")) {
            return executeSafeQuery(query, table)
        }

        // 1. "What is inside this dataset?" / Schema / Structure
        if (
            q.contains("inside") ||
            q.contains("schema") ||
            q.contains("structure") ||
            q.contains("describe") ||
            (q.contains("columns") &&
                !q.contains("important") &&
                !q.contains("clean") &&
                !q.contains("missing") &&
                !q.contains("correlat") &&
                !q.contains("predict"))
        ) {
            val facts = buildString {
                appendLine("Dataset: ${table.name} (${table.sourceFormat}) — ${table.rowCount} rows × ${table.columnCount} columns")
                appendLine("Quality Score: ${"%.1f".format(Locale.US, profile.qualityScore)}/100 (${profile.totalMissingCells} missing, ${profile.duplicateRowCount} duplicates)")
                profile.columns.forEach { c ->
                    val rangeInfo = if (c.mean != null) {
                        "mean=${"%.2f".format(Locale.US, c.mean)}, range=[${"%.1f".format(Locale.US, c.min ?: 0.0)}..${"%.1f".format(Locale.US, c.max ?: 0.0)}]"
                    } else {
                        "top=${c.topCategories.take(2).joinToString { "${it.first}(${it.second})" }}"
                    }
                    appendLine("• ${c.name} [${c.type.name}]: ${c.uniqueCount} unique, ${c.missingCount} missing | $rangeInfo")
                }
            }
            return ChatComputationResult("SCHEMA_INSPECT(${table.name})", facts, facts.trim())
        }

        // 2. Cleaning proposals / Missing values / Quality
        if (q.contains("clean") || q.contains("missing") || q.contains("null") || q.contains("quality") || q.contains("duplicate")) {
            val missingCols = profile.columns.filter { it.missingCount > 0 }
            val proposed = bundle?.proposedCleaningActions ?: CleaningAgent.proposeActions(table, profile)
            val facts = buildString {
                appendLine("Dataset: ${table.name} (${table.rowCount} rows × ${table.columnCount} cols)")
                appendLine("Quality Score: ${"%.1f".format(Locale.US, profile.qualityScore)}/100 | Missing Cells: ${profile.totalMissingCells} | Duplicates: ${profile.duplicateRowCount}")
                if (missingCols.isNotEmpty()) {
                    appendLine("Missingness Breakdown:")
                    missingCols.forEach { appendLine("• ${it.name}: ${it.missingCount} missing (${"%.1f".format(Locale.US, it.missingPct)}%)") }
                }
                if (proposed.isNotEmpty()) {
                    appendLine("Cleaning Operations:")
                    proposed.forEach { appendLine("• ${it.title} (${it.affectedCount} affected)") }
                }
            }
            val ans = if (missingCols.isEmpty() && profile.duplicateRowCount == 0) {
                "Dataset '${table.name}' is already clean with 0 missing cells and 0 duplicates (Quality Score: ${"%.1f".format(Locale.US, profile.qualityScore)}/100)."
            } else {
                facts.trim()
            }
            return ChatComputationResult("CLEANING_AUDIT(${table.name})", facts, ans)
        }

        // 3. Most important columns / Key Drivers
        if (q.contains("important") || q.contains("key column") || q.contains("feature importance")) {
            val best = bundle?.mlSuite?.bestModel
            val facts = buildString {
                if (best != null && best.featureImportances.isNotEmpty()) {
                    appendLine("Top Predictive Columns for '${bundle.mlSuite.targetColumn}' (${best.modelName}):")
                    best.featureImportances.take(5).forEachIndexed { i, fi ->
                        appendLine("${i + 1}. ${fi.featureName}: ${"%.1f".format(Locale.US, fi.importance * 100)}% relative weight")
                    }
                }
                if (profile.topCorrelations.isNotEmpty()) {
                    appendLine("Strongest Linear Correlations:")
                    profile.topCorrelations.take(3).forEach {
                        appendLine("• ${it.colA} ↔ ${it.colB}: r = ${"%.3f".format(Locale.US, it.pearsonR)}")
                    }
                }
            }.trim().ifBlank { "No supervised feature importances or numeric correlations available." }
            return ChatComputationResult("FEATURE_RANK(${bundle?.mlSuite?.targetColumn ?: "schema"})", facts, facts)
        }

        // 4. Visualization creation / recommendations
        if (q.contains("visual") || q.contains("chart") || q.contains("plot") || q.contains("graph")) {
            val recs = bundle?.visualizationPlan?.takeIf { it.isNotEmpty() }
                ?: VisualizationAgent.planCharts(table, profile, bundle?.edaFindings ?: emptyList())
            val facts = if (recs.isEmpty()) {
                "Insufficient numeric or categorical columns to build charts."
            } else {
                "Recommended Visualizations for '${table.name}' (available in Visualization Studio):\n" +
                    recs.joinToString("\n") { "• [${it.kindName}] ${it.title} — ${it.insight}" }
            }
            return ChatComputationResult("CHART_PLAN(${recs.size} charts)", facts, facts)
        }

        // 5. Generate Report / Sales Report / Executive Summary
        if (q.contains("report") || q.contains("executive") || q.contains("summary")) {
            val bi = bundle?.biInsights ?: emptyList()
            val facts = buildString {
                appendLine("Executive Intelligence Report — ${table.name}")
                appendLine("Shape: ${table.rowCount} rows × ${table.columnCount} columns | Quality: ${"%.1f".format(Locale.US, profile.qualityScore)}/100")
                bundle?.mlSuite?.bestModel?.let { m ->
                    appendLine("Best Predictive Model: ${m.modelName} (${m.primaryMetricName}=${"%.3f".format(Locale.US, m.primaryMetricValue)})")
                }
                if (bi.isNotEmpty()) {
                    appendLine("Key Findings & Recommendations:")
                    bi.take(5).forEach { appendLine("• [${it.category}] ${it.title}: ${it.narrative} Action: ${it.recommendation}") }
                } else {
                    profile.summaryInsights.forEach { appendLine("• $it") }
                }
            }.trim()
            return ChatComputationResult("EXECUTIVE_REPORT(${table.name})", facts, facts)
        }

        // 6. Anomalies / Outliers / Unusual records
        if (q.contains("unusual") || q.contains("anomal") || q.contains("outlier")) {
            val anomalies = bundle?.mlSuite?.anomalies ?: emptyList()
            val facts = if (anomalies.isEmpty()) "0 records exceeded ±2.8σ threshold."
            else anomalies.take(5).joinToString("\n") { "Row #${it.rowIndex}: ${it.columnName}=${it.rawValue} (Z=${"%.2f".format(Locale.US, it.zScore)}σ, ${it.rowSnippet})" }
            val ans = if (anomalies.isEmpty()) {
                "No extreme statistical anomalies (±2.8σ) were detected in '${table.name}'."
            } else {
                "Found ${anomalies.size} statistical anomalies (±2.8σ):\n" +
                    anomalies.take(5).joinToString("\n") { "• Row #${it.rowIndex} — ${it.columnName}=${it.rawValue} (Z=${"%.2f".format(Locale.US, it.zScore)}σ) [${it.rowSnippet}]" }
            }
            return ChatComputationResult("ANOMALY_SCAN(Z>=2.8)", facts, ans)
        }

        // 7. Correlations
        if (q.contains("correlat") || q.contains("relationship") || q.contains("driver")) {
            val pairs = profile.topCorrelations.take(5)
            val facts = pairs.joinToString("\n") { "${it.colA} vs ${it.colB}: r=${"%.3f".format(Locale.US, it.pearsonR)}" }
            val ans = if (pairs.isEmpty()) "Fewer than 2 numeric columns available for correlation analysis."
            else "Top computed Pearson correlations in '${table.name}':\n" +
                pairs.joinToString("\n") { "• ${it.colA} ↔ ${it.colB}: r = ${"%.3f".format(Locale.US, it.pearsonR)}" }
            return ChatComputationResult("PEARSON_MATRIX(${numericCols.size} cols)", facts, ans)
        }

        // 8. Forecast / Future / Trend
        if (q.contains("forecast") || q.contains("future") || q.contains("trend")) {
            val fc = bundle?.mlSuite?.forecast
            if (fc != null) {
                val futurePts = fc.points.filter { it.actual == null }
                val facts = "Target: ${fc.valueColumn} over ${fc.timeColumn}\nTrend: ${fc.trendDirection} (slope=${"%.2f".format(Locale.US, fc.slopePerStep)}/step, MAPE=${"%.1f".format(Locale.US, fc.mapeEstimate)}%)\n" +
                    futurePts.joinToString("\n") { "${it.label}: ${"%.2f".format(Locale.US, it.forecast)} [95% CI: ${"%.2f".format(Locale.US, it.lowerBound)}..${"%.2f".format(Locale.US, it.upperBound)}]" }
                return ChatComputationResult("TREND_FORECAST(${fc.valueColumn})", facts, "6-Step Forecast for ${fc.valueColumn} (${fc.trendDirection}, MAPE ${"%.1f".format(Locale.US, fc.mapeEstimate)}%):\n" +
                    futurePts.joinToString("\n") { "• ${it.label}: ${"%.2f".format(Locale.US, it.forecast)} (CI ${"%.1f".format(Locale.US, it.lowerBound)}–${"%.1f".format(Locale.US, it.upperBound)})" })
            }
            val trendFindings = bundle?.edaFindings?.filter { it.scope == "Time-Series" }.orEmpty()
            if (trendFindings.isNotEmpty()) {
                val txt = trendFindings.joinToString("\n") { "• ${it.title}: ${it.detail}" }
                return ChatComputationResult("TREND_ANALYSIS", txt, txt)
            }
            return ChatComputationResult("TREND_UNAVAILABLE", "No datetime column detected for time-series forecasting.", "Time-series trend forecasting requires a valid date/time column in '${table.name}'.")
        }

        // 9. Machine Learning / Prediction Model
        if (q.contains("model") || q.contains("predict") || q.contains("ml") || q.contains("churn") || q.contains("accuracy") || q.contains("machine learning")) {
            val ml = bundle?.mlSuite
            if (ml != null) {
                val facts = if (!ml.isSuitable) ml.suitabilityReason else buildString {
                    appendLine("Task: ${ml.taskType}, Target: ${ml.targetColumn}")
                    ml.models.forEach { m ->
                        appendLine("- ${m.modelName}: ${m.primaryMetricName}=${"%.3f".format(Locale.US, m.primaryMetricValue)} | ${m.secondaryMetrics.entries.joinToString { "${it.key}=${"%.3f".format(Locale.US, it.value)}" }}")
                    }
                    ml.bestModel?.featureImportances?.take(4)?.let { fi ->
                        appendLine("Top Features: ${fi.joinToString { "${it.featureName}=${"%.1f".format(Locale.US, it.importance * 100)}%" }}")
                    }
                }
                return ChatComputationResult("ML_BENCHMARK(${ml.targetColumn ?: "none"})", facts, facts)
            }
        }

        // 10. Group Comparison ("compare ... across ...", "highest", "top", "best", "categories")
        val matchedCat = catCols.firstOrNull { q.contains(it.name.lowercase(Locale.US)) }
            ?: catCols.firstOrNull { it.uniqueCount in 2..12 }
        val matchedNum = numericCols.firstOrNull { q.contains(it.name.lowercase(Locale.US)) }
            ?: numericCols.lastOrNull()

        if ((q.contains("compare") || q.contains("across") || q.contains("categor") || q.contains("highest") || q.contains("top") || q.contains("best") || q.contains("average") || q.contains("sum")) && matchedCat != null && matchedNum != null) {
            val cIdx = table.headers.indexOf(matchedCat.name)
            val nIdx = table.headers.indexOf(matchedNum.name)
            val grouped = table.rows.mapNotNull { r ->
                val g = r.getOrNull(cIdx)?.trim()
                val v = r.getOrNull(nIdx)?.trim()?.toDoubleOrNull()
                if (!g.isNullOrBlank() && v != null) g to v else null
            }.groupBy({ it.first }, { it.second })

            val summary = grouped.entries.map { (k, vs) ->
                Triple(k, vs.sum(), vs.average())
            }.sortedByDescending { if (q.contains("sum") || q.contains("total")) it.second else it.third }

            val facts = summary.joinToString("\n") { (k, sum, avg) ->
                "$k (n=${grouped[k]?.size ?: 0}): avg=${"%.2f".format(Locale.US, avg)}, sum=${"%,.2f".format(Locale.US, sum)}"
            }
            val ans = "Computed ${matchedNum.name} grouped by ${matchedCat.name}:\n" +
                summary.joinToString("\n") { (k, sum, avg) ->
                    "• $k (n=${grouped[k]?.size ?: 0}): Avg = ${"%.2f".format(Locale.US, avg)} | Sum = ${"%,.2f".format(Locale.US, sum)}"
                }
            return ChatComputationResult("GROUP_AGG(${matchedCat.name} -> ${matchedNum.name})", facts, ans)
        }

        // 11. General dataset analysis fallback
        val facts = buildString {
            appendLine("Dataset: ${table.name} (${table.rowCount} rows × ${table.columnCount} cols)")
            appendLine("Quality Score: ${"%.1f".format(Locale.US, profile.qualityScore)}/100")
            profile.summaryInsights.forEach { appendLine("- $it") }
            bundle?.biInsights?.take(3)?.forEach { appendLine("- [${it.category}] ${it.title}: ${it.metricHighlight}") }
        }
        return ChatComputationResult("DATASET_OVERVIEW(${table.name})", facts, facts)
    }

    private fun executeSafeQuery(query: String, table: DataTable): ChatComputationResult {
        val q = query.trim()
        val limitMatch = Regex("limit\\s+(\\d+)", RegexOption.IGNORE_CASE).find(q)
        val limit = limitMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 25) ?: 10

        // Optional simple equality WHERE col = 'val' filter
        var workingRows = table.rows
        val whereMatch = Regex("where\\s+([a-zA-Z0-9_]+)\\s*=\\s*['\"]?([^'\"\\s]+)['\"]?", RegexOption.IGNORE_CASE).find(q)
        if (whereMatch != null) {
            val wCol = whereMatch.groupValues[1]
            val wVal = whereMatch.groupValues[2]
            val wIdx = table.headers.indexOfFirst { it.equals(wCol, ignoreCase = true) }
            if (wIdx >= 0) {
                workingRows = workingRows.filter { it.getOrNull(wIdx)?.trim().equals(wVal, ignoreCase = true) }
            }
        }

        val groupMatch = Regex("group\\s+by\\s+([a-zA-Z0-9_]+)", RegexOption.IGNORE_CASE).find(q)
        val groupCol = groupMatch?.groupValues?.getOrNull(1)

        if (groupCol != null) {
            val gIdx = table.headers.indexOfFirst { it.equals(groupCol, ignoreCase = true) }
            if (gIdx < 0) {
                val msg = "Column '$groupCol' does not exist in '${table.name}'. Available columns: ${table.headers.joinToString()}."
                return ChatComputationResult("SQL_READONLY(INVALID_COLUMN)", msg, msg)
            }
            val numCol = table.headers.firstOrNull { col ->
                (table.columnTypes[col] == ColumnType.NUMERIC_FLOAT || table.columnTypes[col] == ColumnType.NUMERIC_INT) &&
                    q.contains(col, ignoreCase = true)
            } ?: table.headers.lastOrNull {
                table.columnTypes[it] == ColumnType.NUMERIC_FLOAT || table.columnTypes[it] == ColumnType.NUMERIC_INT
            }
            val nIdx = numCol?.let { table.headers.indexOf(it) } ?: -1
            val grouped = workingRows.groupBy { it.getOrNull(gIdx)?.trim().orEmpty() }
                .filterKeys { it.isNotBlank() }
            val lines = grouped.entries.take(limit).map { (k, rows) ->
                if (nIdx >= 0) {
                    val vals = rows.mapNotNull { it.getOrNull(nIdx)?.trim()?.toDoubleOrNull() }
                    val avg = if (vals.isNotEmpty()) vals.average() else 0.0
                    val sum = vals.sum()
                    "$k | count=${rows.size} | sum(${numCol})=${"%,.2f".format(Locale.US, sum)} | avg=${"%.2f".format(Locale.US, avg)}"
                } else {
                    "$k | count=${rows.size}"
                }
            }
            val out = if (lines.isEmpty()) "0 matching records found." else lines.joinToString("\n")
            return ChatComputationResult("SQL_READONLY(GROUP BY $groupCol)", out, out)
        }

        val preview = if (workingRows.isEmpty()) {
            "0 matching rows returned."
        } else {
            workingRows.take(limit).mapIndexed { i, r ->
                "#${i + 1}: " + table.headers.take(5).mapIndexed { ci, h -> "$h=${r.getOrNull(ci) ?: ""}" }.joinToString(", ")
            }.joinToString("\n")
        }
        return ChatComputationResult("SQL_READONLY(SELECT TOP $limit)", preview, preview)
    }

    fun streamAssistantResponse(
        userQuery: String,
        computation: ChatComputationResult,
        useGeminiNarrator: Boolean
    ): Flow<String> = flow {
        if (!useGeminiNarrator) {
            emit(computation.deterministicAnswer)
            return@flow
        }

        val prompt = """
            You are DataMind AI, an enterprise data intelligence assistant.
            Answer the user's question concisely and insightfully using ONLY the verified computed facts below.
            CRITICAL RULE: NEVER invent, alter, or extrapolate any numbers outside the verified facts.

            User Question: $userQuery
            Executed Operation: ${computation.opDescription}
            Verified Computed Facts:
            ${computation.computedFacts}
        """.trimIndent()

        val acc = StringBuilder()
        try {
            withTimeout(45_000L) {
                geminiModel.generateContentStream(prompt).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        acc.append(piece)
                        emit(acc.toString())
                    }
                }
            }
            if (acc.isBlank()) {
                emit(computation.deterministicAnswer)
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Gemini stream timed out; falling back to deterministic computation", e)
            emit(computation.deterministicAnswer)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini stream unavailable (${e.localizedMessage}); serving deterministic answer", e)
            emit(computation.deterministicAnswer)
        }
    }
}
