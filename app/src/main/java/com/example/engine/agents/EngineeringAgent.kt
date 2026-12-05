package com.example.engine.agents

import com.example.domain.model.ColumnType
import com.example.domain.model.DataTable
import com.example.domain.model.PipelineExecutionResult
import com.example.domain.model.PipelineStep
import com.example.domain.model.PipelineStepType
import java.util.Locale
import kotlin.math.pow
import kotlin.math.sqrt

object EngineeringAgent {

    fun defaultSteps(table: DataTable): List<PipelineStep> {
        val firstNum = table.columnTypes.entries.firstOrNull {
            it.value == ColumnType.NUMERIC_INT || it.value == ColumnType.NUMERIC_FLOAT
        }?.key ?: ""
        return listOf(
            PipelineStep("s1", PipelineStepType.EXTRACT, param = table.name),
            PipelineStep("s2", PipelineStepType.TRIM_CLEAN),
            PipelineStep("s3", PipelineStepType.DEDUPLICATE),
            PipelineStep("s4", PipelineStepType.IMPUTE_NULLS),
            PipelineStep("s5", PipelineStepType.NORMALIZE_ZSCORE, column = firstNum, enabled = false),
            PipelineStep("s6", PipelineStepType.QUALITY_CHECK),
            PipelineStep("s7", PipelineStepType.LOAD_TARGET, param = "Cleaned Warehouse Table")
        )
    }

    fun executePipeline(
        sourceTable: DataTable,
        steps: List<PipelineStep>,
        maxRetries: Int = 1
    ): PipelineExecutionResult {
        val startMs = System.currentTimeMillis()
        val logs = mutableListOf<String>()
        val lineage = mutableListOf("Source: ${sourceTable.name} (${sourceTable.rowCount}×${sourceTable.columnCount})")
        var retries = 0

        var headers = sourceTable.headers.toMutableList()
        var rows = sourceTable.rows.map { it.toMutableList() }.toMutableList()

        val activeSteps = steps.filter { it.enabled }
        var success = true

        for (step in activeSteps) {
            var attempt = 0
            var stepDone = false
            while (!stepDone && attempt <= maxRetries) {
                try {
                    when (step.type) {
                        PipelineStepType.EXTRACT -> {
                            logs.add("[EXTRACT] Loaded ${rows.size} rows, ${headers.size} columns from '${sourceTable.name}'.")
                        }
                        PipelineStepType.TRIM_CLEAN -> {
                            var modified = 0
                            for (r in rows) {
                                for (i in r.indices) {
                                    val t = r[i].trim()
                                    if (t != r[i]) {
                                        r[i] = t
                                        modified++
                                    }
                                }
                            }
                            logs.add("[TRIM_CLEAN] Normalized whitespace on $modified cells.")
                            lineage.add("Trim($modified cells)")
                        }
                        PipelineStepType.DEDUPLICATE -> {
                            val before = rows.size
                            val seen = HashSet<String>()
                            rows = rows.filter { seen.add(it.joinToString("\u0001") { c -> c.trim() }) }.toMutableList()
                            val removed = before - rows.size
                            logs.add("[DEDUPLICATE] Removed $removed duplicate records; ${rows.size} remain.")
                            lineage.add("Deduplicate(-$removed)")
                        }
                        PipelineStepType.IMPUTE_NULLS -> {
                            var filled = 0
                            for (colIdx in headers.indices) {
                                val colName = headers[colIdx]
                                val colType = sourceTable.columnTypes[colName]
                                if (colType == ColumnType.NUMERIC_INT || colType == ColumnType.NUMERIC_FLOAT) {
                                    val nums = rows.mapNotNull { it[colIdx].trim().toDoubleOrNull() }.sorted()
                                    if (nums.isNotEmpty()) {
                                        val med = ProfilingAgent.percentile(nums, 0.50)
                                        val fillStr = if (colType == ColumnType.NUMERIC_INT) med.toLong().toString() else "%.2f".format(Locale.US, med)
                                        for (r in rows) {
                                            if (IngestionAgent.isMissing(r[colIdx])) {
                                                r[colIdx] = fillStr
                                                filled++
                                            }
                                        }
                                    }
                                } else {
                                    val mode = rows.map { it[colIdx].trim() }
                                        .filter { !IngestionAgent.isMissing(it) }
                                        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "Unknown"
                                    for (r in rows) {
                                        if (IngestionAgent.isMissing(r[colIdx])) {
                                            r[colIdx] = mode
                                            filled++
                                        }
                                    }
                                }
                            }
                            logs.add("[IMPUTE_NULLS] Filled $filled missing values.")
                            lineage.add("Impute($filled cells)")
                        }
                        PipelineStepType.FILTER_ROWS -> {
                            val col = step.column.ifBlank { headers.firstOrNull() ?: "" }
                            val idx = headers.indexOf(col)
                            val before = rows.size
                            if (idx >= 0) {
                                val threshold = step.param.trim().toDoubleOrNull()
                                rows = if (threshold != null) {
                                    rows.filter { (it[idx].trim().toDoubleOrNull() ?: Double.NEGATIVE_INFINITY) >= threshold }.toMutableList()
                                } else {
                                    rows.filter { !IngestionAgent.isMissing(it[idx]) }.toMutableList()
                                }
                            }
                            logs.add("[FILTER_ROWS] Column '$col': $before -> ${rows.size} rows.")
                            lineage.add("Filter($col -> ${rows.size}r)")
                        }
                        PipelineStepType.DROP_COLUMNS -> {
                            val target = step.column.trim()
                            val idx = headers.indexOf(target)
                            if (idx >= 0 && headers.size > 1) {
                                headers.removeAt(idx)
                                for (r in rows) if (idx < r.size) r.removeAt(idx)
                                logs.add("[DROP_COLUMNS] Removed column '$target'.")
                                lineage.add("Drop($target)")
                            } else {
                                logs.add("[DROP_COLUMNS] Skipped (column '$target' not found or only 1 column left).")
                            }
                        }
                        PipelineStepType.NORMALIZE_MINMAX -> {
                            val col = step.column.ifBlank {
                                sourceTable.columnTypes.entries.firstOrNull {
                                    it.value == ColumnType.NUMERIC_FLOAT || it.value == ColumnType.NUMERIC_INT
                                }?.key ?: ""
                            }
                            val idx = headers.indexOf(col)
                            if (idx >= 0) {
                                val vals = rows.mapNotNull { it[idx].trim().toDoubleOrNull() }
                                if (vals.isNotEmpty()) {
                                    val min = vals.min()
                                    val range = (vals.max() - min).takeIf { it > 1e-12 } ?: 1.0
                                    val newCol = "${col}_minmax"
                                    headers.add(newCol)
                                    for (r in rows) {
                                        val v = r[idx].trim().toDoubleOrNull()
                                        r.add(if (v != null) "%.4f".format(Locale.US, (v - min) / range) else "")
                                    }
                                    logs.add("[NORMALIZE_MINMAX] Added scaled feature '$newCol'.")
                                    lineage.add("MinMax($newCol)")
                                }
                            }
                        }
                        PipelineStepType.NORMALIZE_ZSCORE -> {
                            val col = step.column.ifBlank {
                                sourceTable.columnTypes.entries.firstOrNull {
                                    it.value == ColumnType.NUMERIC_FLOAT || it.value == ColumnType.NUMERIC_INT
                                }?.key ?: ""
                            }
                            val idx = headers.indexOf(col)
                            if (idx >= 0) {
                                val vals = rows.mapNotNull { it[idx].trim().toDoubleOrNull() }
                                if (vals.size > 1) {
                                    val mean = vals.average()
                                    val std = sqrt(vals.sumOf { (it - mean).pow(2) } / (vals.size - 1)).takeIf { it > 1e-12 } ?: 1.0
                                    val newCol = "${col}_zscore"
                                    headers.add(newCol)
                                    for (r in rows) {
                                        val v = r[idx].trim().toDoubleOrNull()
                                        r.add(if (v != null) "%.4f".format(Locale.US, (v - mean) / std) else "")
                                    }
                                    logs.add("[NORMALIZE_ZSCORE] Added standardized feature '$newCol'.")
                                    lineage.add("ZScore($newCol)")
                                }
                            }
                        }
                        PipelineStepType.QUALITY_CHECK -> {
                            val missing = rows.sumOf { r -> r.count { IngestionAgent.isMissing(it) } }
                            logs.add("[QUALITY_CHECK] Verified ${rows.size} rows × ${headers.size} cols, remaining nulls=$missing.")
                            lineage.add("QualityGate(nulls=$missing)")
                        }
                        PipelineStepType.LOAD_TARGET -> {
                            logs.add("[LOAD_TARGET] Materialized output dataset (${rows.size} rows × ${headers.size} cols).")
                            lineage.add("Target(${rows.size}×${headers.size})")
                        }
                    }
                    stepDone = true
                } catch (e: Exception) {
                    attempt++
                    retries++
                    logs.add("[RETRY #$attempt] ${step.type.displayName} failed: ${e.message}")
                    if (attempt > maxRetries) {
                        success = false
                    }
                }
            }
        }

        val newTypes = IngestionAgent.inferColumnTypes(headers, rows)
        val outTable = DataTable(
            datasetId = sourceTable.datasetId,
            name = "${sourceTable.name} (Pipeline)",
            sourceFormat = sourceTable.sourceFormat,
            originalSizeBytes = sourceTable.originalSizeBytes,
            headers = headers,
            rows = rows.map { it.toList() },
            columnTypes = newTypes,
            isCleanedVersion = true
        )

        val schemaDiff = buildList {
            val added = headers.filter { it !in sourceTable.headers }
            val removed = sourceTable.headers.filter { it !in headers }
            if (added.isNotEmpty()) add("Added columns: ${added.joinToString(", ")}")
            if (removed.isNotEmpty()) add("Removed columns: ${removed.joinToString(", ")}")
            add("Row delta: ${sourceTable.rowCount} -> ${outTable.rowCount} (${outTable.rowCount - sourceTable.rowCount})")
        }

        return PipelineExecutionResult(
            outputTable = outTable,
            logs = logs,
            lineageNodes = lineage,
            schemaDiff = schemaDiff,
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
            success = success,
            retriesUsed = retries
        )
    }
}
