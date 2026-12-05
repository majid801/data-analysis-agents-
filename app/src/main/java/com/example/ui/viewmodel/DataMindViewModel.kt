package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.AnalysisRecord
import com.example.data.firebase.ChatMessageRecord
import com.example.data.firebase.DataMindRepository
import com.example.data.firebase.DatasetRecord
import com.example.data.firebase.PipelineRecord
import com.example.data.firebase.UserProfile
import com.example.domain.model.CleaningAction
import com.example.domain.model.DataTable
import com.example.domain.model.FullAnalysisBundle
import com.example.domain.model.OrchestratorState
import com.example.domain.model.PipelineExecutionResult
import com.example.domain.model.PipelineStep
import com.example.domain.model.PipelineStepType
import com.example.domain.model.SystemResourceInfo
import com.example.engine.BuiltinDatasetMeta
import com.example.engine.ChatEngine
import com.example.engine.LocalDatasetStore
import com.example.engine.OrchestratorEngine
import com.example.engine.SampleDatasets
import com.example.engine.SystemMonitor
import com.example.engine.agents.BiAgent
import com.example.engine.agents.CleaningAgent
import com.example.engine.agents.EngineeringAgent
import com.example.engine.agents.IngestionAgent
import com.example.engine.agents.MlAgent
import com.example.engine.agents.ProfilingAgent
import com.example.engine.agents.QaAgent
import com.example.engine.agents.ReportAgent
import com.example.engine.agents.VisualizationAgent
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

sealed interface StreamUiState<out T> {
    data object Loading : StreamUiState<Nothing>
    data class Success<T>(val data: T) : StreamUiState<T>
    data class Error(val message: String) : StreamUiState<Nothing>
}

data class ActiveWorkspaceState(
    val activeDatasetId: String? = null,
    val bundle: FullAnalysisBundle? = null,
    val cleaningActions: List<CleaningAction> = emptyList(),
    val pipelineSteps: List<PipelineStep> = emptyList(),
    val lastPipelineResult: PipelineExecutionResult? = null,
    val selectedMlTarget: String? = null,
    val streamingChatAnswer: String? = null,
    val isChatBusy: Boolean = false,
    val isUploading: Boolean = false,
    val uploadFileName: String? = null,
    val uploadFileSizeBytes: Long = 0L,
    val uploadProgress: Float = 0f,
    val uploadStage: String = "",
    val uploadError: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class DataMindViewModel(
    private val repository: DataMindRepository,
    private val localStore: LocalDatasetStore,
    private val currentUserId: String,
    initialDisplayName: String,
    initialEmail: String?,
    initialPhotoUrl: String?,
    initialResourceInfo: SystemResourceInfo
) : ViewModel() {

    private val orchestrator = OrchestratorEngine()
    val orchestratorState: StateFlow<OrchestratorState> = orchestrator.state

    private val _resourceInfo = MutableStateFlow(initialResourceInfo)
    val resourceInfo: StateFlow<SystemResourceInfo> = _resourceInfo.asStateFlow()

    private val _workspace = MutableStateFlow(ActiveWorkspaceState())
    val workspace: StateFlow<ActiveWorkspaceState> = _workspace.asStateFlow()

    private var workflowJob: Job? = null

    // Two-tier Flow error unwrapping for Firestore streams
    val userProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .catch { error ->
            unwrapOrThrow(error)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val datasetsState: StateFlow<StreamUiState<List<DatasetRecord>>> = repository.observeDatasets(currentUserId)
        .map<List<DatasetRecord>, StreamUiState<List<DatasetRecord>>> { StreamUiState.Success(it) }
        .catch { error ->
            val msg = unwrapOrThrow(error)
            emit(StreamUiState.Error(msg))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    val pipelinesState: StateFlow<StreamUiState<List<PipelineRecord>>> = repository.observePipelines(currentUserId)
        .map<List<PipelineRecord>, StreamUiState<List<PipelineRecord>>> { StreamUiState.Success(it) }
        .catch { error ->
            val msg = unwrapOrThrow(error)
            emit(StreamUiState.Error(msg))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    val analysesState: StateFlow<StreamUiState<List<AnalysisRecord>>> = repository.observeAnalyses(currentUserId)
        .map<List<AnalysisRecord>, StreamUiState<List<AnalysisRecord>>> { StreamUiState.Success(it) }
        .catch { error ->
            val msg = unwrapOrThrow(error)
            emit(StreamUiState.Error(msg))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    val chatMessagesState: StateFlow<StreamUiState<List<ChatMessageRecord>>> = repository.observeChatMessages(currentUserId)
        .map<List<ChatMessageRecord>, StreamUiState<List<ChatMessageRecord>>> { StreamUiState.Success(it) }
        .catch { error ->
            val msg = unwrapOrThrow(error)
            emit(StreamUiState.Error(msg))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(initialDisplayName, initialEmail, initialPhotoUrl)
            // Auto-load the flagship dataset locally on first entry so all 16 workspaces are immediately alive
            if (_workspace.value.bundle == null) {
                loadBuiltinDataset(SampleDatasets.all.first(), persistToCloud = false)
            }
        }
    }

    private fun unwrapOrThrow(error: Throwable): String {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w(TAG, "Stream error", root)
        return root.localizedMessage ?: "Firestore sync error"
    }

    fun clearNotices() {
        _workspace.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun clearUploadError() {
        _workspace.update { it.copy(uploadError = null) }
    }

    fun refreshResourceMonitor(context: Context) {
        val mode = userProfile.value?.resourceMode ?: "AUTO"
        _resourceInfo.value = SystemMonitor.inspect(context, mode)
    }

    fun updateSettings(context: Context, theme: String, resourceMode: String, aiNarratorEnabled: Boolean) {
        viewModelScope.launch {
            _resourceInfo.value = SystemMonitor.inspect(context, resourceMode)
            val res = repository.updateUserSettings(theme, resourceMode, aiNarratorEnabled)
            if (res.isFailure) {
                _workspace.update { it.copy(errorMessage = res.exceptionOrNull()?.localizedMessage ?: "Failed to save settings") }
            } else {
                _workspace.update { it.copy(statusMessage = "Workspace settings synced to cloud") }
            }
        }
    }

    fun loadBuiltinDataset(meta: BuiltinDatasetMeta, persistToCloud: Boolean = true) {
        viewModelScope.launch {
            try {
                val cap = _resourceInfo.value.maxMlRows
                val table = withContext(Dispatchers.Default) {
                    IngestionAgent.ingestText(meta.id, meta.name, meta.csvContent, meta.format, cap)
                }
                localStore.saveCsv(meta.id, table, cleaned = false)
                runAutonomousPipeline(table, persistToCloud = persistToCloud)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _workspace.update { it.copy(errorMessage = "Ingestion failed: ${e.localizedMessage}") }
            }
        }
    }

    fun ingestUserDocument(context: Context, uri: Uri) {
        viewModelScope.launch {
            var fileName = "dataset"
            var fileSize = 0L
            try {
                val meta = queryFileMeta(context, uri)
                fileName = meta.first
                fileSize = meta.second
                _workspace.update {
                    it.copy(
                        isUploading = true,
                        uploadFileName = fileName,
                        uploadFileSizeBytes = fileSize,
                        uploadProgress = 0.05f,
                        uploadStage = "Reading selected file...",
                        uploadError = null,
                        errorMessage = null
                    )
                }

                val datasetId = "ds_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val cap = _resourceInfo.value.maxMlRows
                val table = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        IngestionAgent.ingestStream(
                            datasetId = datasetId,
                            name = fileName.substringBeforeLast('.').ifBlank { "Uploaded Dataset" },
                            inputStream = stream,
                            byteSize = fileSize,
                            fileName = fileName,
                            maxRowsCap = cap,
                            onProgress = { pct, stage ->
                                _workspace.update {
                                    it.copy(uploadProgress = pct.coerceIn(0f, 1f), uploadStage = stage)
                                }
                            }
                        )
                    } ?: throw IllegalStateException("Unable to open selected file stream.")
                }

                localStore.saveCsv(datasetId, table, cleaned = false)
                _workspace.update {
                    it.copy(
                        isUploading = false,
                        uploadProgress = 1f,
                        uploadStage = "Validated ${table.rowCount} rows × ${table.columnCount} columns (${table.sourceFormat})",
                        uploadError = null
                    )
                }
                runAutonomousPipeline(table, persistToCloud = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Unsupported or malformed dataset file."
                _workspace.update {
                    it.copy(
                        isUploading = false,
                        uploadProgress = 0f,
                        uploadStage = "",
                        uploadError = "Upload failed ($fileName): $msg",
                        errorMessage = "Upload failed: $msg"
                    )
                }
            }
        }
    }

    fun reopenDatasetRecord(record: DatasetRecord) {
        viewModelScope.launch {
            try {
                val localRaw = localStore.readRawText(record.id, cleaned = false)
                val table = if (localRaw != null) {
                    withContext(Dispatchers.Default) {
                        IngestionAgent.ingestText(record.id, record.name, localRaw, "CSV", _resourceInfo.value.maxMlRows)
                    }
                } else {
                    reconstructFromSampleJson(record)
                }
                if (table != null) {
                    runAutonomousPipeline(table, persistToCloud = false)
                } else {
                    _workspace.update { it.copy(errorMessage = "Could not reconstruct dataset '${record.name}'.") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _workspace.update { it.copy(errorMessage = "Failed to load dataset: ${e.localizedMessage}") }
            }
        }
    }

    fun runAutonomousPipeline(
        table: DataTable? = _workspace.value.bundle?.originalTable,
        persistToCloud: Boolean = true,
        customCleaning: List<CleaningAction>? = null,
        mlTarget: String? = _workspace.value.selectedMlTarget
    ) {
        val targetTable = table ?: return
        workflowJob?.cancel()
        workflowJob = viewModelScope.launch {
            try {
                val bundle = orchestrator.runAutonomousWorkflow(
                    originalTable = targetTable,
                    resourceInfo = _resourceInfo.value,
                    customCleaningActions = customCleaning,
                    requestedMlTarget = mlTarget
                )
                localStore.saveCsv(targetTable.datasetId, bundle.cleanedTable, cleaned = true)
                val defaultPipeSteps = EngineeringAgent.defaultSteps(bundle.cleanedTable)

                _workspace.update {
                    it.copy(
                        activeDatasetId = targetTable.datasetId,
                        bundle = bundle,
                        cleaningActions = bundle.proposedCleaningActions,
                        pipelineSteps = defaultPipeSteps,
                        lastPipelineResult = bundle.pipelineResult,
                        selectedMlTarget = bundle.mlSuite.targetColumn,
                        statusMessage = if (persistToCloud) "Autonomous 12-agent workflow completed & synced" else null,
                        errorMessage = null
                    )
                }

                if (persistToCloud) {
                    val syncErr = syncBundleToFirestore(bundle)
                    if (syncErr != null) {
                        _workspace.update { it.copy(errorMessage = "Analysis finished locally, cloud sync failed: $syncErr") }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Autonomous workflow failed", e)
                _workspace.update { it.copy(errorMessage = "Workflow failed: ${e.localizedMessage}") }
            }
        }
    }

    fun pauseOrchestrator() = orchestrator.pause()
    fun resumeOrchestrator() = orchestrator.resume()
    fun cancelOrchestrator() {
        orchestrator.cancel()
        workflowJob?.cancel()
    }

    fun toggleCleaningAction(actionId: String, enabled: Boolean) {
        _workspace.update { state ->
            state.copy(
                cleaningActions = state.cleaningActions.map {
                    if (it.id == actionId) it.copy(enabled = enabled) else it
                }
            )
        }
    }

    fun applyApprovedCleaning() {
        val bundle = _workspace.value.bundle ?: return
        runAutonomousPipeline(
            table = bundle.originalTable,
            persistToCloud = true,
            customCleaning = _workspace.value.cleaningActions,
            mlTarget = _workspace.value.selectedMlTarget
        )
    }

    // --- Data Engineering Studio ---
    fun togglePipelineStep(stepId: String, enabled: Boolean) {
        _workspace.update { state ->
            state.copy(pipelineSteps = state.pipelineSteps.map { if (it.id == stepId) it.copy(enabled = enabled) else it })
        }
    }

    fun addPipelineStep(type: PipelineStepType, column: String, param: String) {
        val step = PipelineStep(
            id = "step_${UUID.randomUUID().toString().take(8)}",
            type = type,
            column = column,
            param = param,
            enabled = true
        )
        _workspace.update { it.copy(pipelineSteps = it.pipelineSteps + step) }
    }

    fun removePipelineStep(stepId: String) {
        _workspace.update { state ->
            state.copy(pipelineSteps = state.pipelineSteps.filterNot { it.id == stepId })
        }
    }

    fun executeCurrentPipeline(saveToCloud: Boolean, pipelineName: String) {
        val bundle = _workspace.value.bundle ?: return
        val steps = _workspace.value.pipelineSteps
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                EngineeringAgent.executePipeline(bundle.originalTable, steps)
            }
            _workspace.update {
                it.copy(
                    lastPipelineResult = result,
                    statusMessage = "Pipeline executed (${result.outputTable.rowCount} rows in ${result.durationMs}ms)"
                )
            }
            if (saveToCloud) {
                val pipeId = "pipe_${UUID.randomUUID().toString().replace("-", "").take(14)}"
                val stepsJson = JSONArray().apply {
                    steps.forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id)
                            put("type", s.type.name)
                            put("column", s.column)
                            put("param", s.param)
                            put("enabled", s.enabled)
                        })
                    }
                }.toString()
                val saveRes = repository.savePipeline(
                    pipeId,
                    PipelineRecord(
                        userId = currentUserId,
                        name = pipelineName.ifBlank { "${bundle.datasetName} ETL" },
                        description = "${steps.count { it.enabled }} active ETL steps",
                        datasetId = bundle.datasetId,
                        stepsJson = stepsJson,
                        status = if (result.success) "COMPLETED" else "FAILED",
                        lastRunRowCount = result.outputTable.rowCount.toLong(),
                        lineageSummary = result.lineageNodes.joinToString(" -> "),
                        runCount = 1L
                    )
                )
                if (saveRes.isFailure) {
                    _workspace.update { it.copy(errorMessage = "Pipeline ran locally, cloud save failed: ${saveRes.exceptionOrNull()?.localizedMessage}") }
                }
            }
        }
    }

    fun runSavedPipeline(record: PipelineRecord) {
        val bundle = _workspace.value.bundle ?: return
        viewModelScope.launch {
            val steps = parseStepsJson(record.stepsJson).ifEmpty { EngineeringAgent.defaultSteps(bundle.originalTable) }
            val result = withContext(Dispatchers.Default) {
                EngineeringAgent.executePipeline(bundle.originalTable, steps)
            }
            _workspace.update {
                it.copy(
                    pipelineSteps = steps,
                    lastPipelineResult = result,
                    statusMessage = "Executed '${record.name}': ${result.outputTable.rowCount} output rows"
                )
            }
            val saveRes = repository.savePipeline(
                record.id,
                record.copy(
                    status = if (result.success) "COMPLETED" else "FAILED",
                    lastRunRowCount = result.outputTable.rowCount.toLong(),
                    lineageSummary = result.lineageNodes.joinToString(" -> "),
                    runCount = record.runCount + 1L
                )
            )
            if (saveRes.isFailure) {
                _workspace.update { it.copy(errorMessage = "Failed to update pipeline run count: ${saveRes.exceptionOrNull()?.localizedMessage}") }
            }
        }
    }

    fun deletePipeline(pipelineId: String) {
        viewModelScope.launch {
            val res = repository.deletePipeline(pipelineId)
            if (res.isFailure) {
                _workspace.update { it.copy(errorMessage = "Delete pipeline failed: ${res.exceptionOrNull()?.localizedMessage}") }
            }
        }
    }

    fun deleteDataset(datasetId: String) {
        viewModelScope.launch {
            localStore.deleteDatasetFiles(datasetId)
            val res = repository.deleteDataset(datasetId)
            if (res.isFailure) {
                _workspace.update { it.copy(errorMessage = "Delete dataset failed: ${res.exceptionOrNull()?.localizedMessage}") }
            }
        }
    }

    fun deleteAnalysis(analysisId: String) {
        viewModelScope.launch {
            val res = repository.deleteAnalysis(analysisId)
            if (res.isFailure) {
                _workspace.update { it.copy(errorMessage = "Delete analysis failed: ${res.exceptionOrNull()?.localizedMessage}") }
            }
        }
    }

    fun retrainMlForTarget(targetColumn: String) {
        val bundle = _workspace.value.bundle ?: return
        viewModelScope.launch {
            try {
                val updatedBundle = withContext(Dispatchers.Default) {
                    val newMl = MlAgent.runSuite(bundle.cleanedTable, bundle.cleanedProfile, targetColumn, _resourceInfo.value.maxMlRows)
                    val newBi = BiAgent.generate(bundle.cleanedProfile, bundle.edaFindings, bundle.statisticalReport, newMl)
                    val draftSections = ReportAgent.buildSections(
                        bundle.originalTable, bundle.cleanedTable, bundle.originalProfile, bundle.cleanedProfile,
                        bundle.cleaningResult, bundle.edaFindings, bundle.statisticalReport, newMl, newBi, emptyList()
                    )
                    val newQa = QaAgent.validate(
                        bundle.originalTable, bundle.cleanedTable, bundle.cleanedProfile,
                        bundle.statisticalReport, newMl, draftSections
                    )
                    val finalSections = ReportAgent.buildSections(
                        bundle.originalTable, bundle.cleanedTable, bundle.originalProfile, bundle.cleanedProfile,
                        bundle.cleaningResult, bundle.edaFindings, bundle.statisticalReport, newMl, newBi, newQa
                    )
                    val newMd = ReportAgent.toMarkdown(bundle.datasetName, finalSections)
                    bundle.copy(
                        mlSuite = newMl,
                        biInsights = newBi,
                        qaChecks = newQa,
                        reportSections = finalSections,
                        reportMarkdown = newMd
                    )
                }
                _workspace.update {
                    it.copy(
                        selectedMlTarget = targetColumn,
                        bundle = updatedBundle,
                        statusMessage = "Retrained ML & refreshed BI/QA/Reports targeting '$targetColumn'"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _workspace.update { it.copy(errorMessage = "ML retrain failed: ${e.localizedMessage}") }
            }
        }
    }

    // --- AI Data Chat ---
    fun sendChatMessage(queryText: String) {
        val bundle = _workspace.value.bundle ?: return
        val trimmed = queryText.trim()
        if (trimmed.isEmpty()) return

        viewModelScope.launch {
            _workspace.update { it.copy(isChatBusy = true, streamingChatAnswer = "") }
            try {
                val userMsgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val userSave = repository.addChatMessage(userMsgId, bundle.datasetId, "USER", trimmed)
                if (userSave.isFailure) {
                    _workspace.update { it.copy(errorMessage = "Chat sync warning: ${userSave.exceptionOrNull()?.localizedMessage}") }
                }

                val computation = withContext(Dispatchers.Default) {
                    ChatEngine.computeGroundTruth(trimmed, bundle.cleanedTable, bundle)
                }
                val useAi = userProfile.value?.aiNarratorEnabled ?: true
                var finalAnswer = computation.deterministicAnswer
                ChatEngine.streamAssistantResponse(trimmed, computation, useAi).collect { chunk ->
                    finalAnswer = chunk
                    _workspace.update { it.copy(streamingChatAnswer = chunk) }
                }

                val assistantMsgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val botSave = repository.addChatMessage(
                    messageId = assistantMsgId,
                    datasetId = bundle.datasetId,
                    role = "ASSISTANT",
                    content = finalAnswer,
                    computationSummary = computation.computedFacts,
                    sqlOrOp = computation.opDescription
                )
                if (botSave.isFailure) {
                    _workspace.update { it.copy(errorMessage = "Chat reply computed but failed to sync: ${botSave.exceptionOrNull()?.localizedMessage}") }
                }
            } finally {
                _workspace.update { it.copy(isChatBusy = false, streamingChatAnswer = null) }
            }
        }
    }

    fun clearActiveChat() {
        val dsId = _workspace.value.activeDatasetId ?: return
        viewModelScope.launch {
            val res = repository.clearChatForDataset(dsId)
            if (res.isFailure) {
                _workspace.update { it.copy(errorMessage = "Failed to clear chat: ${res.exceptionOrNull()?.localizedMessage}") }
            }
        }
    }

    // --- Exports (PDF, XLSX, HTML, JSON, CSV, PNG) ---
    fun shareExportedFile(context: Context, format: String, useCleaned: Boolean = true) {
        val bundle = _workspace.value.bundle ?: return
        viewModelScope.launch {
            try {
                val activeTable = if (useCleaned) bundle.cleanedTable else bundle.originalTable
                val (file, mime) = withContext(Dispatchers.IO) {
                    when (format) {
                        "PDF" -> ReportAgent.exportPdf(context, bundle.datasetName, bundle.reportSections) to "application/pdf"
                        "XLSX" -> ReportAgent.exportXlsx(context, bundle.datasetName, bundle.reportSections, activeTable) to
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                        "HTML" -> ReportAgent.exportHtml(context, bundle.datasetName, bundle.reportSections) to "text/html"
                        "JSON" -> ReportAgent.exportJson(context, bundle.datasetName, bundle.reportSections) to "application/json"
                        else -> ReportAgent.exportCsv(context, activeTable) to "text/csv"
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "DataMind AI — ${bundle.datasetName} ($format)")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Export $format"))
                _workspace.update { it.copy(statusMessage = "Exported ${file.name}") }
            } catch (e: Exception) {
                _workspace.update { it.copy(errorMessage = "Export failed: ${e.localizedMessage}") }
            }
        }
    }

    fun shareChartPng(
        context: Context,
        title: String,
        insight: String,
        seriesItems: List<Pair<String, Double>>
    ) {
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    VisualizationAgent.exportChartPng(context, title, insight, seriesItems)
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "DataMind AI Chart — $title")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share Chart PNG"))
                _workspace.update { it.copy(statusMessage = "Exported ${file.name}") }
            } catch (e: Exception) {
                _workspace.update { it.copy(errorMessage = "Chart export failed: ${e.localizedMessage}") }
            }
        }
    }

    private suspend fun syncBundleToFirestore(bundle: FullAnalysisBundle): String? {
        val colsArr = JSONArray().apply {
            bundle.cleanedProfile.columns.take(25).forEach { c ->
                put(JSONObject().apply {
                    put("name", c.name)
                    put("type", c.type.name)
                    put("missing", c.missingCount)
                })
            }
        }.toString()

        val rowsArr = JSONArray().apply {
            put(JSONArray(bundle.originalTable.headers))
            bundle.originalTable.rows.take(25).forEach { r -> put(JSONArray(r)) }
        }.toString()

        val dsRes = repository.saveDataset(
            bundle.datasetId,
            DatasetRecord(
                userId = currentUserId,
                name = bundle.datasetName,
                sourceFormat = bundle.originalTable.sourceFormat,
                rowCount = bundle.originalTable.rowCount.toLong(),
                columnCount = bundle.originalTable.columnCount.toLong(),
                originalSizeBytes = bundle.originalTable.originalSizeBytes,
                qualityScore = bundle.cleanedProfile.qualityScore,
                cleaningApplied = bundle.cleaningResult.actionsApplied.isNotEmpty(),
                columnsSummary = colsArr,
                sampleRowsJson = rowsArr,
                cleanedSummary = "${bundle.cleaningResult.actionsApplied.size} actions applied; quality ${"%.1f".format(Locale.US, bundle.cleanedProfile.qualityScore)}/100",
                cleanedRowCount = bundle.cleanedTable.rowCount.toLong()
            )
        )

        val runId = "run_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        val agentJson = JSONArray().apply {
            orchestratorState.value.agentStates.forEach { st ->
                put(JSONObject().apply {
                    put("agent", st.agentId.displayName)
                    put("status", st.status.name)
                    put("summary", st.summary)
                })
            }
        }.toString()

        val anRes = repository.saveAnalysis(
            runId,
            AnalysisRecord(
                userId = currentUserId,
                datasetId = bundle.datasetId,
                datasetName = bundle.datasetName,
                status = "COMPLETED",
                qualityScore = bundle.cleanedProfile.qualityScore,
                bestModelName = bundle.mlSuite.bestModel?.modelName ?: "Unsupervised / Statistical",
                bestModelMetric = bundle.mlSuite.bestModel?.let {
                    "${it.primaryMetricName}=${"%.3f".format(Locale.US, it.primaryMetricValue)}"
                } ?: "N/A",
                executiveSummary = bundle.biInsights.firstOrNull()?.narrative ?: "Analysis complete.",
                reportMarkdown = bundle.reportMarkdown,
                agentStatusesJson = agentJson
            )
        )
        return dsRes.exceptionOrNull()?.localizedMessage ?: anRes.exceptionOrNull()?.localizedMessage
    }

    private fun reconstructFromSampleJson(record: DatasetRecord): DataTable? {
        return try {
            val arr = JSONArray(record.sampleRowsJson)
            if (arr.length() < 2) return null
            val headersArr = arr.getJSONArray(0)
            val headers = List(headersArr.length()) { headersArr.getString(it) }
            val rows = (1 until arr.length()).map { r ->
                val rowArr = arr.getJSONArray(r)
                List(headers.size) { c -> rowArr.optString(c, "") }
            }
            val types = IngestionAgent.inferColumnTypes(headers, rows)
            DataTable(record.id, record.name, record.sourceFormat, record.originalSizeBytes, headers, rows, types)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseStepsJson(raw: String): List<PipelineStep> {
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val type = PipelineStepType.entries.firstOrNull { it.name == obj.optString("type") } ?: return@mapNotNull null
                PipelineStep(
                    id = obj.optString("id", "s_$i"),
                    type = type,
                    column = obj.optString("column", ""),
                    param = obj.optString("param", ""),
                    enabled = obj.optBoolean("enabled", true)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun queryFileMeta(context: Context, uri: Uri): Pair<String, Long> {
        var name = "dataset.csv"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    private companion object {
        const val TAG = "DataMindVM"
    }
}
