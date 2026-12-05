package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TableRows
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.firebase.DatasetRecord
import com.example.domain.model.FullAnalysisBundle
import com.example.domain.model.OrchestratorState
import com.example.domain.model.SystemResourceInfo
import com.example.engine.SampleDatasets
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.KpiMetricCard
import com.example.ui.components.QualityGaugeRing
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusBadge
import com.example.ui.components.agentStatusColor
import com.example.ui.navigation.DataMindPage
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.RoseAlert
import com.example.ui.viewmodel.ActiveWorkspaceState
import com.example.ui.viewmodel.DataMindViewModel
import com.example.ui.viewmodel.StreamUiState
import java.util.Locale

// PAGE 1: Overview Dashboard
@Composable
fun OverviewDashboardScreen(
    bundle: FullAnalysisBundle?,
    orchestratorState: OrchestratorState,
    resourceInfo: SystemResourceInfo,
    viewModel: DataMindViewModel,
    onNavigate: (DataMindPage) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard(
                title = bundle?.datasetName ?: "No Active Dataset",
                subtitle = "Local-First Mode: ${resourceInfo.activeMode} · ${resourceInfo.cpuCores} CPU cores · ${resourceInfo.availableRamMb} MB free RAM",
                trailing = {
                    Button(
                        onClick = { viewModel.runAutonomousPipeline(persistToCloud = true) },
                        enabled = bundle != null && !orchestratorState.isRunning,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("run_autonomous_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Run 12 Agents", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Run All")
                    }
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiMetricCard(
                        label = "Records",
                        value = "${bundle?.cleanedTable?.rowCount ?: 0}",
                        caption = "${bundle?.cleanedTable?.columnCount ?: 0} columns",
                        icon = Icons.Rounded.TableRows,
                        accent = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    KpiMetricCard(
                        label = "Quality",
                        value = bundle?.let { "${"%.1f".format(Locale.US, it.cleanedProfile.qualityScore)}%" } ?: "—",
                        caption = "${bundle?.cleanedProfile?.totalMissingCells ?: 0} nulls left",
                        icon = Icons.AutoMirrored.Rounded.FactCheck,
                        accent = EmeraldSignal,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiMetricCard(
                        label = "Best Model",
                        value = bundle?.mlSuite?.bestModel?.let { "%.2f".format(Locale.US, it.primaryMetricValue) } ?: "N/A",
                        caption = bundle?.mlSuite?.bestModel?.modelName?.take(20) ?: "Unsupervised",
                        icon = Icons.Rounded.AutoGraph,
                        accent = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    KpiMetricCard(
                        label = "Anomalies",
                        value = "${bundle?.mlSuite?.anomalies?.size ?: 0}",
                        caption = "${bundle?.biInsights?.size ?: 0} BI insights",
                        icon = Icons.Rounded.Warning,
                        accent = AmberPulse,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Orchestrator Execution Monitor
        item {
            SectionCard(
                title = "12-Agent Autonomous Orchestrator",
                subtitle = "Step ${orchestratorState.currentStep}/${orchestratorState.totalSteps} · ${if (orchestratorState.isPaused) "Paused" else if (orchestratorState.isRunning) "Running" else "Ready"}",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (orchestratorState.isRunning) {
                            IconButton(
                                onClick = {
                                    if (orchestratorState.isPaused) viewModel.resumeOrchestrator() else viewModel.pauseOrchestrator()
                                },
                                modifier = Modifier.testTag("pause_resume_orchestrator")
                            ) {
                                Icon(
                                    imageVector = if (orchestratorState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = if (orchestratorState.isPaused) "Resume" else "Pause"
                                )
                            }
                            IconButton(
                                onClick = { viewModel.cancelOrchestrator() },
                                modifier = Modifier.testTag("cancel_orchestrator")
                            ) {
                                Icon(Icons.Rounded.Cancel, contentDescription = "Cancel", tint = RoseAlert)
                            }
                        }
                    }
                }
            ) {
                LinearProgressIndicator(
                    progress = { orchestratorState.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                )
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    orchestratorState.agentStates.forEach { st ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(st.agentId.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    st.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StatusBadge(st.status.name, agentStatusColor(st.status))
                        }
                    }
                }
            }
        }

        // Executive BI Highlights + Quick Workspace Jumps
        if (bundle != null) {
            item {
                SectionCard(
                    title = "Executive Intelligence",
                    subtitle = "Grounded strictly in computed dataset metrics",
                    trailing = {
                        OutlinedButton(onClick = { onNavigate(DataMindPage.REPORTS) }) {
                            Text("Full Report")
                        }
                    }
                ) {
                    bundle.biInsights.take(4).forEach { bi ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(bi.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                    StatusBadge(bi.metricHighlight, ElectricCyan)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(bi.narrative, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(4.dp))
                                Text("Action: ${bi.recommendation}", style = MaterialTheme.typography.bodySmall, color = EmeraldSignal)
                            }
                        }
                    }
                }
            }
        }
    }
}

// PAGE 2: Dataset Upload Center
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DatasetUploadCenterScreen(
    datasetsState: StreamUiState<List<DatasetRecord>>,
    workspace: ActiveWorkspaceState,
    viewModel: DataMindViewModel,
    onNavigateToExplorer: () -> Unit
) {
    val context = LocalContext.current
    val docLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.ingestUserDocument(context, uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard(
                title = "Upload Local Dataset",
                subtitle = "Zero-permission Document Picker · CSV, TSV, TXT, JSON, JSONL & XLSX"
            ) {
                Text(
                    "Files stay local on-device. Ingestion Agent detects UTF-8/UTF-16/ISO-8859-1 encodings, delimiters, headers, duplicate column names, nested JSON paths, JSONL streams, and XLSX sheets.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("CSV", "TSV", "TXT", "JSON", "JSONL", "XLSX").forEach { fmt ->
                        StatusBadge(fmt, ElectricCyan)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        docLauncher.launch(
                            arrayOf(
                                "text/*",
                                "application/json",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    enabled = !workspace.isUploading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("upload_file_button")
                ) {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = "Choose File")
                    Spacer(Modifier.width(8.dp))
                    Text(if (workspace.isUploading) "Processing Upload..." else "Select CSV / JSON / JSONL / XLSX / TXT")
                }

                if (workspace.isUploading || (workspace.uploadFileName != null && workspace.uploadStage.isNotBlank())) {
                    Spacer(Modifier.height(12.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    workspace.uploadFileName ?: "Uploading file",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusBadge(formatByteSize(workspace.uploadFileSizeBytes), EmeraldSignal)
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { workspace.uploadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                workspace.uploadStage.ifBlank { "Working..." },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!workspace.uploadError.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = RoseAlert.copy(alpha = 0.14f)),
                        border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.7f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = "Upload Error", tint = RoseAlert)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                workspace.uploadError,
                                style = MaterialTheme.typography.bodySmall,
                                color = RoseAlert,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.clearUploadError() }) {
                                Icon(Icons.Rounded.Cancel, contentDescription = "Dismiss", tint = RoseAlert)
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "Built-In Enterprise Benchmark Datasets",
                subtitle = "1-tap load with realistic missingness, duplicates, and anomalies"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SampleDatasets.all.forEach { sample ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(sample.name, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(sample.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { viewModel.loadBuiltinDataset(sample, persistToCloud = true) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text("Ingest & Analyze")
                                    }
                                    OutlinedButton(
                                        onClick = onNavigateToExplorer,
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text("Inspect Table")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "Cloud-Synced Dataset Catalog",
                subtitle = "Reopen saved analyses or delete datasets safely"
            ) {
                when (datasetsState) {
                    is StreamUiState.Loading -> Text("Loading cloud catalog...", style = MaterialTheme.typography.bodySmall)
                    is StreamUiState.Error -> Text(datasetsState.message, style = MaterialTheme.typography.bodySmall, color = RoseAlert)
                    is StreamUiState.Success -> {
                        if (datasetsState.data.isEmpty()) {
                            EmptyWorkspaceCard(
                                title = "No Saved Cloud Datasets Yet",
                                message = "Ingest a local file or run one of the benchmark datasets above to persist its profile and history to Firestore."
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                datasetsState.data.forEach { rec ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Storage, contentDescription = rec.name, tint = ElectricCyan)
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(rec.name, style = MaterialTheme.typography.titleSmall)
                                                Text(
                                                    "${rec.rowCount} rows × ${rec.columnCount} cols · Quality ${"%.1f".format(Locale.US, rec.qualityScore)}%",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            IconButton(onClick = { viewModel.reopenDatasetRecord(rec) }) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = "Reopen", tint = EmeraldSignal)
                                            }
                                            IconButton(onClick = { viewModel.deleteDataset(rec.id) }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = RoseAlert)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// PAGE 3: Dataset Explorer
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DatasetExplorerScreen(
    bundle: FullAnalysisBundle?,
    viewModel: DataMindViewModel
) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Dataset Loaded", "Open Dataset Upload Center to ingest a CSV, TSV, TXT, JSON, JSONL, or XLSX file.")
        return
    }
    val context = LocalContext.current
    var showCleaned by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var sortColIndex by remember { mutableIntStateOf(-1) }
    var sortAscending by remember { mutableStateOf(true) }
    var page by remember { mutableIntStateOf(0) }
    val pageSize = 20

    val activeTable = if (showCleaned) bundle.cleanedTable else bundle.originalTable
    val activeProfile = if (showCleaned) bundle.cleanedProfile else bundle.originalProfile
    val filteredRows = remember(activeTable, searchQuery, sortColIndex, sortAscending) {
        val base = if (searchQuery.isBlank()) activeTable.rows else {
            val q = searchQuery.lowercase(Locale.US)
            activeTable.rows.filter { r -> r.any { it.lowercase(Locale.US).contains(q) } }
        }
        if (sortColIndex in activeTable.headers.indices) {
            val sorted = base.sortedWith { a, b ->
                val va = a.getOrNull(sortColIndex)?.trim().orEmpty()
                val vb = b.getOrNull(sortColIndex)?.trim().orEmpty()
                val na = va.toDoubleOrNull()
                val nb = vb.toDoubleOrNull()
                if (na != null && nb != null) na.compareTo(nb) else va.compareTo(vb, ignoreCase = true)
            }
            if (sortAscending) sorted else sorted.reversed()
        } else base
    }
    val totalPages = ((filteredRows.size - 1) / pageSize).coerceAtLeast(0) + 1
    val safePage = page.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
    val pageRows = filteredRows.drop(safePage * pageSize).take(pageSize)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = activeTable.name,
                subtitle = "${filteredRows.size} matching rows · ${activeTable.columnCount} columns · ${activeTable.sourceFormat}",
                trailing = {
                    OutlinedButton(
                        onClick = { viewModel.shareExportedFile(context, "CSV", useCleaned = showCleaned) },
                        modifier = Modifier.testTag("export_csv_button")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = "Export CSV", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("CSV")
                    }
                }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showCleaned,
                        onClick = { showCleaned = false; page = 0 },
                        label = { Text("Original (${bundle.originalTable.rowCount})") }
                    )
                    FilterChip(
                        selected = showCleaned,
                        onClick = { showCleaned = true; page = 0 },
                        label = { Text("Cleaned (${bundle.cleanedTable.rowCount})") }
                    )
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge("Rows: ${activeProfile.rowCount}", ElectricCyan)
                    StatusBadge("Cols: ${activeProfile.columnCount}", ElectricCyan)
                    StatusBadge(
                        "Missing: ${activeProfile.totalMissingCells}",
                        if (activeProfile.totalMissingCells == 0) EmeraldSignal else AmberPulse
                    )
                    StatusBadge(
                        "Duplicates: ${activeProfile.duplicateRowCount}",
                        if (activeProfile.duplicateRowCount == 0) EmeraldSignal else AmberPulse
                    )
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    activeProfile.columns.take(12).forEach { col ->
                        StatusBadge("${col.name}: ${col.type.name}", MaterialTheme.colorScheme.secondary)
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it; page = 0 },
                    label = { Text("Search across all columns") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("explorer_search_input")
                )
            }
        }

        item {
            SectionCard(
                title = "Data Grid (Page ${safePage + 1}/$totalPages)",
                subtitle = "Tap any column header to sort ascending/descending"
            ) {
                Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    // Header Row
                    Row(
                        modifier = Modifier.padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("#", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(36.dp), color = ElectricCyan)
                        activeTable.headers.forEachIndexed { idx, h ->
                            FilterChip(
                                selected = sortColIndex == idx,
                                onClick = {
                                    if (sortColIndex == idx) sortAscending = !sortAscending
                                    else {
                                        sortColIndex = idx
                                        sortAscending = true
                                    }
                                },
                                label = {
                                    val arrow = if (sortColIndex == idx) (if (sortAscending) " ↑" else " ↓") else ""
                                    Text("$h$arrow", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier.width(124.dp)
                            )
                        }
                    }
                    HorizontalDivider()
                    pageRows.forEachIndexed { rIdx, row ->
                        Row(
                            modifier = Modifier.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "${safePage * pageSize + rIdx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(36.dp)
                            )
                            activeTable.headers.indices.forEach { cIdx ->
                                val cell = row.getOrNull(cIdx) ?: ""
                                Text(
                                    text = cell.ifBlank { "<null>" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (cell.isBlank()) AmberPulse else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(124.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = { if (safePage > 0) page = safePage - 1 }, enabled = safePage > 0) {
                        Text("Previous")
                    }
                    Text("Rows ${safePage * pageSize + 1}–${minOf((safePage + 1) * pageSize, filteredRows.size)} of ${filteredRows.size}", style = MaterialTheme.typography.labelMedium)
                    OutlinedButton(onClick = { if (safePage < totalPages - 1) page = safePage + 1 }, enabled = safePage < totalPages - 1) {
                        Text("Next")
                    }
                }
            }
        }
    }
}

// PAGE 4: Data Quality Center
@Composable
fun DataQualityCenterScreen(bundle: FullAnalysisBundle?) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Dataset Profiled", "Ingest a dataset to inspect quality score, missingness, and leakage.")
        return
    }
    var inspectOriginal by remember { mutableStateOf(false) }
    val profile = if (inspectOriginal) bundle.originalProfile else bundle.cleanedProfile

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "Data Quality Assessment",
                subtitle = "Compare Raw vs Cleaned Quality Profile"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = inspectOriginal, onClick = { inspectOriginal = true }, label = { Text("Original Raw") })
                    FilterChip(selected = !inspectOriginal, onClick = { inspectOriginal = false }, label = { Text("Cleaned Active") })
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    QualityGaugeRing(score = profile.qualityScore)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Rows: ${profile.rowCount} · Cols: ${profile.columnCount}", style = MaterialTheme.typography.titleMedium)
                        Text("Missing Cells: ${profile.totalMissingCells}", style = MaterialTheme.typography.bodySmall)
                        Text("Duplicate Rows: ${profile.duplicateRowCount}", style = MaterialTheme.typography.bodySmall)
                        Text("Suggested Targets: ${profile.suggestedTargets.joinToString().ifBlank { "None" }}", style = MaterialTheme.typography.bodySmall, color = ElectricCyan)
                    }
                }
            }
        }

        if (profile.leakageWarnings.isNotEmpty()) {
            item {
                SectionCard(title = "Leakage & Identifier Advisories", subtitle = "Flagged by Agent 2 before modeling") {
                    profile.leakageWarnings.forEach { warn ->
                        Row(modifier = Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Warning, contentDescription = "Warning", tint = AmberPulse, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(warn, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        items(profile.columns) { col ->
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
                        Text(col.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        StatusBadge(col.type.name, ElectricCyan)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Valid: ${col.nonNullCount} · Missing: ${col.missingCount} (${"%.1f".format(Locale.US, col.missingPct)}%) · Unique: ${col.uniqueCount} · Outliers: ${col.outlierCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (col.mean != null) {
                        Text(
                            "Mean ${"%.2f".format(Locale.US, col.mean)} · Med ${"%.2f".format(Locale.US, col.median ?: 0.0)} · SD ${"%.2f".format(Locale.US, col.stdDev ?: 0.0)} · [${"%.1f".format(Locale.US, col.min ?: 0.0)}..${"%.1f".format(Locale.US, col.max ?: 0.0)}]",
                            style = MaterialTheme.typography.labelMedium,
                            color = EmeraldSignal
                        )
                    }
                    col.formatWarnings.forEach { fw ->
                        Text("• $fw", style = MaterialTheme.typography.bodySmall, color = AmberPulse)
                    }
                }
            }
        }
    }
}

private fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "Unknown size"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) "${"%.1f".format(Locale.US, kb)} KB"
    else "${"%.2f".format(Locale.US, kb / 1024.0)} MB"
}
