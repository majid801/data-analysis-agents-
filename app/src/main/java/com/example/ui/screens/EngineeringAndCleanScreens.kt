package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.CleaningAction
import com.example.domain.model.ColumnType
import com.example.domain.model.FullAnalysisBundle
import com.example.domain.model.PipelineExecutionResult
import com.example.domain.model.PipelineStep
import com.example.domain.model.PipelineStepType
import com.example.engine.agents.VisualizationAgent
import com.example.ui.charts.BarOrHistogramChart
import com.example.ui.charts.BoxPlotChart
import com.example.ui.charts.ChartKind
import com.example.ui.charts.CorrelationHeatmapGrid
import com.example.ui.charts.DonutDistributionChart
import com.example.ui.charts.LineOrAreaChart
import com.example.ui.charts.ScatterChart
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.RoseAlert
import com.example.ui.viewmodel.DataMindViewModel
import java.util.Locale

// PAGE 5: Data Cleaning Workspace
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataCleaningWorkspaceScreen(
    bundle: FullAnalysisBundle?,
    actions: List<CleaningAction>,
    viewModel: DataMindViewModel
) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Dataset Active", "Upload or load a dataset to inspect automated cleaning proposals.")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "Data Cleaning & Audit Control",
                subtitle = "Original dataset is preserved intact; approved operations produce a clean copy.",
                trailing = {
                    Button(
                        onClick = { viewModel.applyApprovedCleaning() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("apply_cleaning_button")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Apply Cleaning", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Apply")
                    }
                }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatusBadge("Before: ${"%.1f".format(Locale.US, bundle.cleaningResult.qualityScoreBefore)}/100", AmberPulse)
                    StatusBadge("After: ${"%.1f".format(Locale.US, bundle.cleaningResult.qualityScoreAfter)}/100", EmeraldSignal)
                    StatusBadge("${bundle.cleaningResult.auditLog.size} logged ops", ElectricCyan)
                }
            }
        }

        if (actions.isEmpty()) {
            item {
                SectionCard(title = "Dataset Already Clean", subtitle = "No formatting, null, or duplicate issues detected.") {
                    Text("All columns passed cleaning checks.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            items(actions, key = { it.id }) { action ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(action.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                                    if (action.destructive) StatusBadge("Approval Req", AmberPulse)
                                }
                                Text(action.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = action.enabled,
                                onCheckedChange = { viewModel.toggleCleaningAction(action.id, it) }
                            )
                        }
                        if (action.previewBeforeAfter.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                action.previewBeforeAfter.forEach { (before, after) ->
                                    StatusBadge("$before → $after", ElectricCyan)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Transformation Audit Log", subtitle = "Immutable before-and-after execution trace") {
                if (bundle.cleaningResult.auditLog.isEmpty()) {
                    Text("No transformations executed yet.", style = MaterialTheme.typography.bodySmall)
                } else {
                    bundle.cleaningResult.auditLog.forEach { entry ->
                        Text(
                            "[${entry.timestampLabel}] ${entry.actionTitle} — ${entry.details}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

// PAGE 6: Data Engineering Studio
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataEngineeringStudioScreen(
    bundle: FullAnalysisBundle?,
    steps: List<PipelineStep>,
    lastResult: PipelineExecutionResult?,
    viewModel: DataMindViewModel
) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Dataset for ETL Studio", "Load a dataset to design and run ETL/ELT pipelines.")
        return
    }
    var pipelineName by remember { mutableStateOf("${bundle.datasetName} ETL") }
    var selectedStepType by remember { mutableStateOf(PipelineStepType.NORMALIZE_MINMAX) }
    var selectedColumn by remember(bundle.datasetId) { mutableStateOf(bundle.cleanedTable.headers.firstOrNull() ?: "") }
    var paramText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "Visual ETL / ELT Pipeline Builder",
                subtitle = "Compose schema-validated workflows with lineage & retry handling"
            ) {
                OutlinedTextField(
                    value = pipelineName,
                    onValueChange = { pipelineName = it },
                    label = { Text("Pipeline Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text("Add Transformation Step", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        PipelineStepType.TRIM_CLEAN,
                        PipelineStepType.DEDUPLICATE,
                        PipelineStepType.IMPUTE_NULLS,
                        PipelineStepType.FILTER_ROWS,
                        PipelineStepType.NORMALIZE_MINMAX,
                        PipelineStepType.NORMALIZE_ZSCORE,
                        PipelineStepType.DROP_COLUMNS
                    ).forEach { st ->
                        FilterChip(
                            selected = selectedStepType == st,
                            onClick = { selectedStepType = st },
                            label = { Text(st.displayName) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    bundle.cleanedTable.headers.take(8).forEach { col ->
                        FilterChip(
                            selected = selectedColumn == col,
                            onClick = { selectedColumn = col },
                            label = { Text(col) }
                        )
                    }
                }
                if (selectedStepType == PipelineStepType.FILTER_ROWS) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = paramText,
                        onValueChange = { paramText = it },
                        label = { Text("Optional numeric threshold (>=)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.addPipelineStep(selectedStepType, selectedColumn, paramText) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add Step")
                        Spacer(Modifier.width(4.dp))
                        Text("Add Step")
                    }
                    Button(
                        onClick = { viewModel.executeCurrentPipeline(saveToCloud = true, pipelineName = pipelineName) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("execute_pipeline_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Run & Save")
                        Spacer(Modifier.width(4.dp))
                        Text("Run & Save")
                    }
                }
            }
        }

        items(steps, key = { it.id }) { step ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(step.type.displayName, style = MaterialTheme.typography.titleSmall)
                        val detail = listOf(step.column, step.param).filter { it.isNotBlank() }.joinToString(" · ")
                        if (detail.isNotBlank()) {
                            Text(detail, style = MaterialTheme.typography.bodySmall, color = ElectricCyan)
                        }
                    }
                    Switch(checked = step.enabled, onCheckedChange = { viewModel.togglePipelineStep(step.id, it) })
                    IconButton(onClick = { viewModel.removePipelineStep(step.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Remove step", tint = RoseAlert)
                    }
                }
            }
        }

        if (lastResult != null) {
            item {
                SectionCard(
                    title = "Pipeline Execution & Lineage",
                    subtitle = "Completed in ${lastResult.durationMs}ms · Retries: ${lastResult.retriesUsed}"
                ) {
                    StatusBadge(lastResult.lineageNodes.joinToString(" → "), EmeraldSignal)
                    Spacer(Modifier.height(8.dp))
                    lastResult.schemaDiff.forEach { d ->
                        Text("• $d", style = MaterialTheme.typography.bodySmall, color = ElectricCyan)
                    }
                    Spacer(Modifier.height(8.dp))
                    lastResult.logs.forEach { log ->
                        Text(log, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// PAGE 7: EDA Workspace
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EdaWorkspaceScreen(bundle: FullAnalysisBundle?) {
    if (bundle == null) {
        EmptyWorkspaceCard("No EDA Data Available", "Load a dataset to inspect automated exploratory analysis.")
        return
    }
    var selectedScope by remember { mutableStateOf("All") }
    val scopes = listOf("All", "Univariate", "Categorical", "Bivariate", "Group-By", "Time-Series")
    val filtered = if (selectedScope == "All") bundle.edaFindings else bundle.edaFindings.filter { it.scope == selectedScope }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(title = "Exploratory Data Analysis", subtitle = "Automated pattern & distribution discovery") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    scopes.forEach { sc ->
                        FilterChip(selected = selectedScope == sc, onClick = { selectedScope = sc }, label = { Text(sc) })
                    }
                }
            }
        }
        items(filtered) { finding ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusBadge(finding.scope, ElectricCyan)
                        StatusBadge(finding.metricBadge, EmeraldSignal)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(finding.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(finding.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// PAGE 8: Visualization Studio
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisualizationStudioScreen(
    bundle: FullAnalysisBundle?,
    viewModel: DataMindViewModel
) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Visualization Dataset", "Upload a dataset to render interactive charts.")
        return
    }
    val context = LocalContext.current
    val table = bundle.cleanedTable
    val profile = bundle.cleanedProfile
    val numericCols = profile.numericHeaders
    val catCols = profile.columns.filter { it.type == ColumnType.CATEGORICAL || it.type == ColumnType.BOOLEAN }.map { it.name }

    var chartKind by remember { mutableStateOf(ChartKind.BAR) }
    var xCol by remember(bundle.datasetId) { mutableStateOf(catCols.firstOrNull() ?: table.headers.firstOrNull() ?: "") }
    var yCol by remember(bundle.datasetId) { mutableStateOf(numericCols.lastOrNull() ?: table.headers.lastOrNull() ?: "") }

    val xIdx = table.headers.indexOf(xCol)
    val yIdx = table.headers.indexOf(yCol)

    val groupedBarItems = remember(table, xIdx, yIdx) {
        if (xIdx >= 0 && yIdx >= 0) {
            table.rows.mapNotNull { r ->
                val g = r.getOrNull(xIdx)?.trim()
                val v = r.getOrNull(yIdx)?.trim()?.toDoubleOrNull()
                if (!g.isNullOrBlank() && v != null) g to v else null
            }.groupBy({ it.first }, { it.second })
                .mapValues { (_, vs) -> vs.average() }
                .entries.sortedByDescending { it.value }.take(10)
                .map { it.key to it.value }
        } else emptyList()
    }
    val linePoints = remember(table, xIdx, yIdx) {
        if (xIdx >= 0 && yIdx >= 0) {
            table.rows.mapNotNull { r ->
                val xv = r.getOrNull(xIdx)?.trim()
                val yv = r.getOrNull(yIdx)?.trim()?.toDoubleOrNull()
                if (!xv.isNullOrBlank() && yv != null) xv to yv else null
            }.take(30)
        } else emptyList()
    }
    val histogramBins = remember(table, yIdx) {
        val nums = if (yIdx >= 0) table.rows.mapNotNull { it.getOrNull(yIdx)?.trim()?.toDoubleOrNull() } else emptyList()
        buildHistogramBins(nums, binCount = 8)
    }
    val donutSlices = remember(profile, xCol) {
        profile.columns.firstOrNull { it.name == xCol }?.topCategories?.take(8) ?: emptyList()
    }

    val liveInsight = remember(chartKind, xCol, yCol, table, profile) {
        VisualizationAgent.explainChart(chartKind.name, xCol, yCol, table, profile)
    }

    val exportableSeries: List<Pair<String, Double>> = when (chartKind) {
        ChartKind.BAR -> groupedBarItems
        ChartKind.LINE, ChartKind.AREA -> linePoints.take(12)
        ChartKind.HISTOGRAM -> histogramBins
        ChartKind.DONUT -> donutSlices.map { it.first to it.second.toDouble() }
        ChartKind.BOX_PLOT -> {
            val cp = profile.columns.firstOrNull { it.name == yCol }
            if (cp?.min != null && cp.median != null && cp.max != null) {
                listOf("Min" to cp.min, "Q1" to (cp.q1 ?: cp.min), "Med" to cp.median, "Q3" to (cp.q3 ?: cp.max), "Max" to cp.max)
            } else emptyList()
        }
        else -> profile.topCorrelations.take(8).map { "${it.colA.take(4)}:${it.colB.take(4)}" to kotlin.math.abs(it.pearsonR) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (bundle.visualizationPlan.isNotEmpty()) {
            item {
                SectionCard(
                    title = "Agent 6 Auto-Recommended Charts",
                    subtitle = "Tap a blueprint to bind axes & geometry automatically"
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        bundle.visualizationPlan.forEach { rec ->
                            val targetKind = ChartKind.entries.firstOrNull { it.name == rec.kindName }
                            FilterChip(
                                selected = chartKind.name == rec.kindName && xCol == rec.xColumn && yCol == rec.yColumn,
                                onClick = {
                                    if (targetKind != null) chartKind = targetKind
                                    xCol = rec.xColumn
                                    yCol = rec.yColumn
                                },
                                label = { Text(rec.title) }
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Interactive Visualization Studio", subtitle = "Select chart geometry and axis bindings") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChartKind.entries.forEach { kind ->
                        FilterChip(
                            selected = chartKind == kind,
                            onClick = { chartKind = kind },
                            label = { Text(kind.label) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("X / Category Column", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    table.headers.forEach { h ->
                        FilterChip(selected = xCol == h, onClick = { xCol = h }, label = { Text(h) })
                    }
                }
                if (numericCols.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Y / Numeric Metric", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        numericCols.forEach { h ->
                            FilterChip(selected = yCol == h, onClick = { yCol = h }, label = { Text(h) })
                        }
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "${chartKind.label}: $yCol by $xCol",
                trailing = {
                    OutlinedButton(
                        onClick = {
                            viewModel.shareChartPng(
                                context = context,
                                title = "${chartKind.label}: $yCol by $xCol",
                                insight = liveInsight,
                                seriesItems = exportableSeries
                            )
                        },
                        modifier = Modifier.testTag("export_chart_png_button")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = "Download Chart PNG", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PNG")
                    }
                }
            ) {
                when (chartKind) {
                    ChartKind.BAR -> BarOrHistogramChart(items = groupedBarItems)

                    ChartKind.LINE, ChartKind.AREA -> LineOrAreaChart(points = linePoints, fillArea = chartKind == ChartKind.AREA)

                    ChartKind.HISTOGRAM -> BarOrHistogramChart(items = histogramBins, barColor = EmeraldSignal)

                    ChartKind.BOX_PLOT -> {
                        val colProf = profile.columns.firstOrNull { it.name == yCol }
                        if (colProf?.min != null && colProf.q1 != null && colProf.median != null && colProf.q3 != null && colProf.max != null) {
                            BoxPlotChart(colProf.min, colProf.q1, colProf.median, colProf.q3, colProf.max, colProf.name)
                        } else {
                            Text("Select a numeric Y column for Box Plot.", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    ChartKind.SCATTER -> {
                        val sxIdx = table.headers.indexOf(if (xCol in numericCols) xCol else numericCols.firstOrNull() ?: xCol)
                        val pts = if (sxIdx >= 0 && yIdx >= 0) {
                            table.rows.mapNotNull { r ->
                                val xv = r.getOrNull(sxIdx)?.trim()?.toDoubleOrNull()
                                val yv = r.getOrNull(yIdx)?.trim()?.toDoubleOrNull()
                                if (xv != null && yv != null) xv to yv else null
                            }
                        } else emptyList()
                        ScatterChart(points = pts, xLabel = table.headers.getOrElse(sxIdx) { xCol }, yLabel = yCol)
                    }

                    ChartKind.DONUT -> {
                        if (donutSlices.isEmpty()) {
                            Text("Select a categorical or boolean X column to view share breakdown.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            DonutDistributionChart(slices = donutSlices)
                        }
                    }

                    ChartKind.HEATMAP -> {
                        CorrelationHeatmapGrid(headers = profile.numericHeaders, matrix = profile.correlationMatrix)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Insight: $liveInsight",
                    style = MaterialTheme.typography.bodySmall,
                    color = ElectricCyan
                )
            }
        }
    }
}

private fun buildHistogramBins(values: List<Double>, binCount: Int): List<Pair<String, Double>> {
    if (values.isEmpty()) return emptyList()
    val min = values.min()
    val max = values.max()
    val step = ((max - min) / binCount).takeIf { it > 1e-9 } ?: 1.0
    val counts = IntArray(binCount)
    for (v in values) {
        val idx = ((v - min) / step).toInt().coerceIn(0, binCount - 1)
        counts[idx]++
    }
    return counts.indices.map { i ->
        val edge = min + i * step
        "%.0f".format(Locale.US, edge) to counts[i].toDouble()
    }
}
