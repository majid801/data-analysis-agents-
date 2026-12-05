package com.example.engine.agents

import com.example.domain.model.CleaningAction
import com.example.domain.model.CleaningAuditEntry
import com.example.domain.model.CleaningResult
import com.example.domain.model.CleaningStrategyType
import com.example.domain.model.ColumnType
import com.example.domain.model.DataTable
import com.example.domain.model.DatasetProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CleaningAgent {

    fun proposeActions(table: DataTable, profile: DatasetProfile): List<CleaningAction> {
        val actions = mutableListOf<CleaningAction>()

        // 1. Whitespace trimming
        var whitespaceCells = 0
        val wsPreviews = mutableListOf<Pair<String, String>>()
        for (row in table.rows) {
            for (cell in row) {
                if (cell != cell.trim()) {
                    whitespaceCells++
                    if (wsPreviews.size < 3) wsPreviews.add("\"$cell\"" to "\"${cell.trim()}\"")
                }
            }
        }
        if (whitespaceCells > 0) {
            actions.add(
                CleaningAction(
                    id = "clean_trim",
                    title = "Trim Leading & Trailing Whitespace",
                    description = "Removes extraneous spaces around cell values across all columns.",
                    strategyType = CleaningStrategyType.TRIM_WHITESPACE,
                    targetColumns = table.headers,
                    affectedCount = whitespaceCells,
                    destructive = false,
                    enabled = true,
                    previewBeforeAfter = wsPreviews
                )
            )
        }

        // 2. Capitalization standardization
        val caseCols = profile.columns.filter { col ->
            col.formatWarnings.any { it.contains("capitalization") }
        }
        if (caseCols.isNotEmpty()) {
            val previews = mutableListOf<Pair<String, String>>()
            for (c in caseCols.take(2)) {
                val raw = c.sampleValues.firstOrNull { it != toTitleCase(it) } ?: c.sampleValues.firstOrNull()
                if (raw != null) previews.add(raw to toTitleCase(raw))
            }
            actions.add(
                CleaningAction(
                    id = "clean_case",
                    title = "Standardize Categorical Capitalization",
                    description = "Normalizes mixed casing (e.g., 'europe' -> 'Europe') using Title Case.",
                    strategyType = CleaningStrategyType.STANDARDIZE_CASE,
                    targetColumns = caseCols.map { it.name },
                    affectedCount = caseCols.sumOf { it.nonNullCount },
                    destructive = false,
                    enabled = true,
                    previewBeforeAfter = previews
                )
            )
        }

        // 3. Date format normalization
        val dateCols = profile.columns.filter { col ->
            col.type == ColumnType.DATETIME && col.formatWarnings.any { it.contains("Mixed date") }
        }
        if (dateCols.isNotEmpty()) {
            actions.add(
                CleaningAction(
                    id = "clean_dates",
                    title = "Standardize Date Formats (ISO-8601)",
                    description = "Converts slash-separated dates (YYYY/MM/DD) into canonical YYYY-MM-DD format.",
                    strategyType = CleaningStrategyType.STANDARDIZE_DATES,
                    targetColumns = dateCols.map { it.name },
                    affectedCount = dateCols.size,
                    destructive = false,
                    enabled = true,
                    previewBeforeAfter = listOf("2026/02/04" to "2026-02-04")
                )
            )
        }

        // 4. Deduplication
        if (profile.duplicateRowCount > 0) {
            actions.add(
                CleaningAction(
                    id = "clean_dedup",
                    title = "Remove Exact Duplicate Rows",
                    description = "Drops ${profile.duplicateRowCount} duplicate records while preserving the original dataset untouched.",
                    strategyType = CleaningStrategyType.DEDUPLICATE_ROWS,
                    targetColumns = listOf("All Columns"),
                    affectedCount = profile.duplicateRowCount,
                    destructive = true,
                    enabled = true,
                    previewBeforeAfter = listOf("${table.rowCount} rows" to "${table.rowCount - profile.duplicateRowCount} unique rows")
                )
            )
        }

        // 5. Numeric missing imputation
        val missingNumCols = profile.columns.filter {
            (it.type == ColumnType.NUMERIC_INT || it.type == ColumnType.NUMERIC_FLOAT) && it.missingCount > 0
        }
        if (missingNumCols.isNotEmpty()) {
            val previews = missingNumCols.take(3).map {
                "${it.name}: <null>" to "${it.name}: ${"%.2f".format(it.median ?: 0.0)} (median)"
            }
            actions.add(
                CleaningAction(
                    id = "clean_impute_num",
                    title = "Impute Missing Numeric Values (Median)",
                    description = "Fills missing numeric cells with column median to resist outlier distortion.",
                    strategyType = CleaningStrategyType.IMPUTE_NUMERIC_MEDIAN,
                    targetColumns = missingNumCols.map { it.name },
                    affectedCount = missingNumCols.sumOf { it.missingCount },
                    destructive = false,
                    enabled = true,
                    previewBeforeAfter = previews
                )
            )
        }

        // 6. Categorical missing imputation
        val missingCatCols = profile.columns.filter {
            (it.type == ColumnType.CATEGORICAL || it.type == ColumnType.BOOLEAN) && it.missingCount > 0
        }
        if (missingCatCols.isNotEmpty()) {
            actions.add(
                CleaningAction(
                    id = "clean_impute_cat",
                    title = "Impute Missing Categories (Mode)",
                    description = "Replaces missing categorical entries with the most frequent category.",
                    strategyType = CleaningStrategyType.IMPUTE_CATEGORICAL_MODE,
                    targetColumns = missingCatCols.map { it.name },
                    affectedCount = missingCatCols.sumOf { it.missingCount },
                    destructive = false,
                    enabled = true,
                    previewBeforeAfter = missingCatCols.take(2).map { "${it.name}: <null>" to "${it.name}: ${it.mode ?: "Unknown"}" }
                )
            )
        }

        // 7. Outlier winsorization (optional destructive toggle)
        val outlierCols = profile.columns.filter { it.outlierCount > 0 }
        if (outlierCols.isNotEmpty()) {
            actions.add(
                CleaningAction(
                    id = "clean_outliers",
                    title = "Winsorize IQR Outliers (1.5× IQR Fence)",
                    description = "Caps extreme numeric outliers to upper/lower Tukey fences while keeping row counts intact.",
                    strategyType = CleaningStrategyType.CAP_OUTLIERS_IQR,
                    targetColumns = outlierCols.map { it.name },
                    affectedCount = outlierCols.sumOf { it.outlierCount },
                    destructive = true,
                    enabled = false, // Requires explicit user approval by default
                    previewBeforeAfter = outlierCols.take(2).map {
                        val upper = (it.q3 ?: 0.0) + 1.5 * (it.iqr ?: 0.0)
                        "${it.name} max=${"%.1f".format(it.max ?: 0.0)}" to "capped at ${"%.1f".format(upper)}"
                    }
                )
            )
        }

        // 8. Constant column removal
        val constantCols = profile.columns.filter { it.uniqueCount <= 1 && it.nonNullCount > 0 }
        if (constantCols.isNotEmpty()) {
            actions.add(
                CleaningAction(
                    id = "clean_const",
                    title = "Drop Zero-Variance Constant Columns",
                    description = "Removes columns containing only a single repeated value.",
                    strategyType = CleaningStrategyType.DROP_CONSTANT_COLUMNS,
                    targetColumns = constantCols.map { it.name },
                    affectedCount = constantCols.size,
                    destructive = true,
                    enabled = true,
                    previewBeforeAfter = constantCols.map { it.name to "Dropped" }
                )
            )
        }

        return actions
    }

    fun applyCleaning(
        originalTable: DataTable,
        originalProfile: DatasetProfile,
        actions: List<CleaningAction>
    ): CleaningResult {
        var headers = originalTable.headers.toMutableList()
        var rows = originalTable.rows.map { it.toMutableList() }.toMutableList()
        val auditLog = mutableListOf<CleaningAuditEntry>()
        val timeLabel = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

        val enabledActions = actions.filter { it.enabled }

        for (action in enabledActions) {
            when (action.strategyType) {
                CleaningStrategyType.TRIM_WHITESPACE -> {
                    var cells = 0
                    for (r in rows) {
                        for (c in r.indices) {
                            val trimmed = r[c].trim()
                            if (trimmed != r[c]) {
                                r[c] = trimmed
                                cells++
                            }
                        }
                    }
                    auditLog.add(CleaningAuditEntry(timeLabel, action.title, rows.size, cells, "Trimmed whitespace across $cells cells"))
                }

                CleaningStrategyType.STANDARDIZE_CASE -> {
                    var cells = 0
                    val targetIdx = action.targetColumns.mapNotNull { h -> headers.indexOf(h).takeIf { it >= 0 } }
                    for (r in rows) {
                        for (idx in targetIdx) {
                            if (!IngestionAgent.isMissing(r[idx])) {
                                val cased = toTitleCase(r[idx].trim())
                                if (cased != r[idx]) {
                                    r[idx] = cased
                                    cells++
                                }
                            }
                        }
                    }
                    auditLog.add(CleaningAuditEntry(timeLabel, action.title, rows.size, cells, "Standardized Title Case in $cells categorical cells"))
                }

                CleaningStrategyType.STANDARDIZE_DATES -> {
                    var cells = 0
                    val targetIdx = action.targetColumns.mapNotNull { h -> headers.indexOf(h).takeIf { it >= 0 } }
                    for (r in rows) {
                        for (idx in targetIdx) {
                            val v = r[idx].trim()
                            if (v.contains('/')) {
                                r[idx] = v.replace('/', '-')
                                cells++
                            }
                        }
                    }
                    auditLog.add(CleaningAuditEntry(timeLabel, action.title, rows.size, cells, "Normalized $cells date values to ISO YYYY-MM-DD"))
                }

                CleaningStrategyType.DEDUPLICATE_ROWS -> {
                    val before = rows.size
                    val seen = HashSet<String>()
                    val deduped = mutableListOf<MutableList<String>>()
                    for (r in rows) {
                        val key = r.joinToString("\u0001") { it.trim() }
                        if (seen.add(key)) deduped.add(r)
                    }
                    rows = deduped
                    val removed = before - rows.size
                    auditLog.add(CleaningAuditEntry(timeLabel, action.title, removed, removed * headers.size, "Removed $removed duplicate rows"))
                }

                CleaningStrategyType.IMPUTE_NUMERIC_MEDIAN -> {
                    var cells = 0
                    for (colName in action.targetColumns) {
                        val idx = headers.indexOf(colName)
                        if (idx < 0) continue
                        val nums = rows.mapNotNull { it[idx].trim().toDoubleOrNull() }.sorted()
                        if (nums.isEmpty()) continue
                        val med = ProfilingAgent.percentile(nums, 0.50)
                        val isInt = originalTable.columnTypes[colName] == ColumnType.NUMERIC_INT
                        val fillStr = if (isInt) med.toLong().toString() else "%.2f".format(Locale.US, med)
                        for (r in rows) {
                            if (IngestionAgent.isMissing(r[idx])) {
                                r[idx] = fillStr
                                cells++
                            }
                        }
                    }
                    auditLog.add(CleaningAuditEntry(timeLabel, action.title, rows.size, cells, "Imputed $cells missing numeric cells with median"))
                }

                CleaningStrategyType.IMPUTE_CATEGORICAL_MODE -> {
                    var cells = 0
                    for (colName in action.targetColumns) {
                        val idx = headers.indexOf(colName)
                        if (idx < 0) continue
                        val mode = rows.map { it[idx].trim() }
                            .filter { !IngestionAgent.isMissing(it) }
                            .groupingBy { it }
                            .eachCount()
                            .maxByOrNull { it.value }?.key ?: "Unknown"
                        for (r in rows) {
                            if (IngestionAgent.isMissing(r[idx])) {
                                r[idx] = mode
                                cells++
                            }
                        }
                    }
                    auditLog.add(CleaningAuditEntry(timeLabel, action.title, rows.size, cells, "Imputed $cells missing categorical cells with mode"))
                }

                CleaningStrategyType.CAP_OUTLIERS_IQR -> {
                    var cells = 0
                    for (colName in action.targetColumns) {
                        val idx = headers.indexOf(colName)
                        if (idx < 0) continue
                        val nums = rows.mapNotNull { it[idx].trim().toDoubleOrNull() }.sorted()
                        if (nums.size < 4) continue
                        val q1 = ProfilingAgent.percentile(nums, 0.25)
                        val q3 = ProfilingAgent.percentile(nums, 0.75)
                        val iqr = q3 - q1
                        if (iqr <= 0.0) continue
                        val low = q1 - 1.5 * iqr
                        val high = q3 + 1.5 * iqr
                        val isInt = originalTable.columnTypes[colName] == ColumnType.NUMERIC_INT
                        for (r in rows) {
                            val v = r[idx].trim().toDoubleOrNull() ?: continue
                            if (v < low) {
                                r[idx] = if (isInt) low.toLong().toString() else "%.2f".format(Locale.US, low)
                                cells++
                            } else if (v > high) {
                                r[idx] = if (isInt) high.toLong().toString() else "%.2f".format(Locale.US, high)
                                cells++
                            }
                        }
                    }
                    auditLog.add(CleaningAuditEntry(timeLabel, action.title, rows.size, cells, "Winsorized $cells extreme outlier values"))
                }

                CleaningStrategyType.DROP_CONSTANT_COLUMNS -> {
                    val dropIndices = action.targetColumns.mapNotNull { h -> headers.indexOf(h).takeIf { it >= 0 } }.sortedDescending()
                    if (dropIndices.isNotEmpty()) {
                        for (idx in dropIndices) {
                            headers.removeAt(idx)
                            for (r in rows) {
                                if (idx < r.size) r.removeAt(idx)
                            }
                        }
                        auditLog.add(CleaningAuditEntry(timeLabel, action.title, rows.size, dropIndices.size * rows.size, "Dropped ${dropIndices.size} zero-variance columns"))
                    }
                }
            }
        }

        val cleanedTypes = IngestionAgent.inferColumnTypes(headers, rows)
        val cleanedTable = DataTable(
            datasetId = originalTable.datasetId,
            name = "${originalTable.name} (Cleaned)",
            sourceFormat = originalTable.sourceFormat,
            originalSizeBytes = originalTable.originalSizeBytes,
            headers = headers,
            rows = rows.map { it.toList() },
            columnTypes = cleanedTypes,
            isCleanedVersion = true
        )
        val newProfile = ProfilingAgent.profile(cleanedTable)

        return CleaningResult(
            cleanedTable = cleanedTable,
            actionsApplied = enabledActions,
            auditLog = auditLog,
            qualityScoreBefore = originalProfile.qualityScore,
            qualityScoreAfter = newProfile.qualityScore
        )
    }

    private fun toTitleCase(input: String): String {
        if (input.equals("apac", true) || input.equals("latam", true) || input.equals("smb", true)) {
            return input.uppercase()
        }
        return input.split(Regex("\\s+")).joinToString(" ") { word ->
            if (word.isEmpty()) word
            else word.lowercase().replaceFirstChar { it.titlecase(Locale.US) }
        }
    }
}
