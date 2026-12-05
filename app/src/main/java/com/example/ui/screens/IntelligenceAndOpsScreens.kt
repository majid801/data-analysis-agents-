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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import com.example.data.firebase.AnalysisRecord
import com.example.data.firebase.ChatMessageRecord
import com.example.data.firebase.PipelineRecord
import com.example.data.firebase.UserProfile
import com.example.domain.model.FullAnalysisBundle
import com.example.domain.model.SystemResourceInfo
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.RoseAlert
import com.example.ui.viewmodel.DataMindViewModel
import com.example.ui.viewmodel.StreamUiState
import java.util.Locale

// PAGE 12: AI Data Chat
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiDataChatScreen(
    bundle: FullAnalysisBundle?,
    chatState: StreamUiState<List<ChatMessageRecord>>,
    streamingAnswer: String?,
    isBusy: Boolean,
    aiNarratorEnabled: Boolean,
    viewModel: DataMindViewModel
) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Active Dataset", "Load a dataset first so the AI Data Assistant can compute verified answers.")
        return
    }
    var promptText by remember { mutableStateOf("") }
    val quickPrompts = listOf(
        "Analyze my entire dataset",
        "Identify missing values",
        "Compare across groups",
        "Identify unusual transactions",
        "Explain correlations",
        "Forecast future trend"
    )
    val messages = when (chatState) {
        is StreamUiState.Success -> chatState.data.filter { it.datasetId == bundle.datasetId }
        else -> emptyList()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                SectionCard(
                    title = "AI Data Assistant (${bundle.datasetName})",
                    subtitle = if (aiNarratorEnabled) "Hybrid Mode: Local Computation + Gemini Narrator" else "100% Local Deterministic Mode",
                    trailing = {
                        IconButton(onClick = { viewModel.clearActiveChat() }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Clear Chat", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        quickPrompts.forEach { qp ->
                            FilterChip(
                                selected = false,
                                onClick = { if (!isBusy) viewModel.sendChatMessage(qp) },
                                label = { Text(qp) }
                            )
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "USER"
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = msg.role,
                                tint = if (isUser) ElectricCyan else EmeraldSignal,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(if (isUser) "You" else "DataMind AI", style = MaterialTheme.typography.labelLarge)
                            msg.sqlOrOp?.let { StatusBadge(it, ElectricCyan) }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                        if (!msg.computationSummary.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Verified Computation:\n${msg.computationSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (isBusy && streamingAnswer != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Computing & Narrating...", style = MaterialTheme.typography.labelLarge, color = EmeraldSignal)
                            }
                            if (streamingAnswer.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(streamingAnswer, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = promptText,
                onValueChange = { promptText = it },
                placeholder = { Text("Ask about patterns, anomalies, or SQL GROUP BY...") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_input_field")
            )
            Button(
                onClick = {
                    val q = promptText
                    promptText = ""
                    viewModel.sendChatMessage(q)
                },
                enabled = promptText.isNotBlank() && !isBusy,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("chat_send_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send Question")
            }
        }
    }
}

// PAGE 13: Automated Reports
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomatedReportsScreen(
    bundle: FullAnalysisBundle?,
    viewModel: DataMindViewModel
) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Report Generated", "Run the autonomous workflow to build the 13-section executive report.")
        return
    }
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "Export Executive Intelligence Report",
                subtitle = "13 verified sections + Quality Assurance audit"
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.shareExportedFile(context, "PDF") },
                        modifier = Modifier.testTag("export_pdf_button")
                    ) {
                        Icon(Icons.Rounded.Description, contentDescription = "Export PDF", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export PDF")
                    }
                    OutlinedButton(
                        onClick = { viewModel.shareExportedFile(context, "XLSX") },
                        modifier = Modifier.testTag("export_xlsx_button")
                    ) {
                        Text("Export Excel")
                    }
                    OutlinedButton(onClick = { viewModel.shareExportedFile(context, "HTML") }) {
                        Text("Export HTML")
                    }
                    OutlinedButton(onClick = { viewModel.shareExportedFile(context, "JSON") }) {
                        Text("Export JSON")
                    }
                    OutlinedButton(onClick = { viewModel.shareExportedFile(context, "CSV", useCleaned = true) }) {
                        Text("Cleaned CSV")
                    }
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    bundle.qaChecks.forEach { qa ->
                        StatusBadge(
                            "${qa.checkName}: ${qa.status}",
                            when (qa.status) {
                                "PASS" -> EmeraldSignal
                                "WARN" -> AmberPulse
                                else -> RoseAlert
                            }
                        )
                    }
                }
            }
        }

        items(bundle.reportSections) { (title, body) ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = ElectricCyan, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(body, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// PAGE 14: Pipeline Manager
@Composable
fun PipelineManagerScreen(
    pipelinesState: StreamUiState<List<PipelineRecord>>,
    viewModel: DataMindViewModel
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "Saved ETL Workflows",
                subtitle = "Cloud-synced reusable pipelines from Data Engineering Studio"
            ) {
                when (pipelinesState) {
                    is StreamUiState.Loading -> Text("Syncing pipelines...", style = MaterialTheme.typography.bodySmall)
                    is StreamUiState.Error -> Text(pipelinesState.message, style = MaterialTheme.typography.bodySmall, color = RoseAlert)
                    is StreamUiState.Success -> {
                        if (pipelinesState.data.isEmpty()) {
                            EmptyWorkspaceCard(
                                title = "No Saved Pipelines Yet",
                                message = "Design a workflow in Data Engineering Studio and tap 'Run & Save' to persist it here."
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                pipelinesState.data.forEach { pipe ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(pipe.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                                StatusBadge(pipe.status, if (pipe.status == "COMPLETED") EmeraldSignal else AmberPulse)
                                            }
                                            Text("${pipe.description} · Runs: ${pipe.runCount} · Output: ${pipe.lastRunRowCount} rows", style = MaterialTheme.typography.bodySmall)
                                            Text(pipe.lineageSummary, style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                                            Spacer(Modifier.height(8.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(onClick = { viewModel.runSavedPipeline(pipe) }) {
                                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Execute", modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Execute")
                                                }
                                                OutlinedButton(onClick = { viewModel.deletePipeline(pipe.id) }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = RoseAlert, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Delete")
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
}

// PAGE 15: Execution History
@Composable
fun ExecutionHistoryScreen(
    analysesState: StreamUiState<List<AnalysisRecord>>,
    viewModel: DataMindViewModel
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "Autonomous Analysis History",
                subtitle = "Completed 12-agent runs synced to your account"
            ) {
                when (analysesState) {
                    is StreamUiState.Loading -> Text("Loading history...", style = MaterialTheme.typography.bodySmall)
                    is StreamUiState.Error -> Text(analysesState.message, style = MaterialTheme.typography.bodySmall, color = RoseAlert)
                    is StreamUiState.Success -> {
                        if (analysesState.data.isEmpty()) {
                            EmptyWorkspaceCard(
                                title = "No Cloud Execution Runs Yet",
                                message = "Tap 'Run All' on the Overview Dashboard or ingest a dataset to log an autonomous execution session."
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                analysesState.data.forEach { run ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(run.datasetName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                                StatusBadge("Q=${"%.0f".format(Locale.US, run.qualityScore)}%", EmeraldSignal)
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text("Model: ${run.bestModelName} (${run.bestModelMetric})", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                                            Spacer(Modifier.height(4.dp))
                                            Text(run.executiveSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.height(6.dp))
                                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                                IconButton(onClick = { viewModel.deleteAnalysis(run.id) }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete Run", tint = RoseAlert)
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
}

// PAGE 16: Settings
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    userProfile: UserProfile?,
    userDisplayName: String,
    userEmail: String?,
    resourceInfo: SystemResourceInfo,
    viewModel: DataMindViewModel,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val currentTheme = userProfile?.preferredTheme ?: "DARK"
    val currentResourceMode = userProfile?.resourceMode ?: "AUTO"
    val aiNarrator = userProfile?.aiNarratorEnabled ?: true

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "System Resource Telemetry",
                subtitle = "Adaptive CPU-only workload balancing"
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Memory, contentDescription = "Hardware", tint = ElectricCyan)
                    Column {
                        Text("Active Mode: ${resourceInfo.activeMode}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${resourceInfo.cpuCores} CPU Cores · ${resourceInfo.availableRamMb}/${resourceInfo.totalRamMb} MB RAM · Chunk ${resourceInfo.chunkSize} · ML Cap ${resourceInfo.maxMlRows} rows",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("AUTO", "LIGHTWEIGHT_8GB", "OPTIMIZED_16GB").forEach { mode ->
                        FilterChip(
                            selected = currentResourceMode == mode,
                            onClick = { viewModel.updateSettings(context, currentTheme, mode, aiNarrator) },
                            label = { Text(mode) }
                        )
                    }
                }
            }
        }

        item {
            SectionCard(title = "Appearance & Intelligence", subtitle = "Synced to your private cloud profile") {
                Text("Interface Theme", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("DARK", "LIGHT", "SYSTEM").forEach { theme ->
                        FilterChip(
                            selected = currentTheme == theme,
                            onClick = { viewModel.updateSettings(context, theme, currentResourceMode, aiNarrator) },
                            label = { Text(theme) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Gemini AI Narrator (Firebase AI Logic)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Enhances verified local computations with natural-language synthesis (no API key needed; falls back to local deterministic mode offline).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = aiNarrator,
                        onCheckedChange = { viewModel.updateSettings(context, currentTheme, currentResourceMode, it) }
                    )
                }
            }
        }

        item {
            SectionCard(title = "Authenticated Workspace Account", subtitle = "Google Sign-In & Zero-Trust Firestore") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = "Verified User", tint = EmeraldSignal)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(userDisplayName.ifBlank { "DataMind Analyst" }, style = MaterialTheme.typography.titleMedium)
                        if (!userEmail.isNullOrBlank()) {
                            Text(userEmail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Active", tint = EmeraldSignal)
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onSignOut,
                    colors = ButtonDefaults.buttonColors(containerColor = RoseAlert),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Sign Out")
                    Spacer(Modifier.width(8.dp))
                    Text("Sign Out")
                }
            }
        }
    }
}
