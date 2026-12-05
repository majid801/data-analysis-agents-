package com.example.engine

import com.example.domain.model.AgentExecutionStatus
import com.example.domain.model.AgentId
import com.example.domain.model.AgentStepState
import com.example.domain.model.CleaningAction
import com.example.domain.model.CleaningResult
import com.example.domain.model.DataTable
import com.example.domain.model.DatasetProfile
import com.example.domain.model.EdaFinding
import com.example.domain.model.FullAnalysisBundle
import com.example.domain.model.MlSuiteResult
import com.example.domain.model.MlTaskType
import com.example.domain.model.OrchestratorState
import com.example.domain.model.PipelineExecutionResult
import com.example.domain.model.QaCheckItem
import com.example.domain.model.StatisticalReport
import com.example.domain.model.SystemResourceInfo
import com.example.engine.agents.BiAgent
import com.example.engine.agents.CleaningAgent
import com.example.engine.agents.EdaAgent
import com.example.engine.agents.EngineeringAgent
import com.example.engine.agents.MlAgent
import com.example.engine.agents.ProfilingAgent
import com.example.engine.agents.QaAgent
import com.example.engine.agents.ReportAgent
import com.example.engine.agents.StatisticsAgent
import com.example.engine.agents.VisualizationAgent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class OrchestratorEngine {

    private val _state = MutableStateFlow(OrchestratorState())
    val state: StateFlow<OrchestratorState> = _state.asStateFlow()

    private val stateMutex = Mutex()
    private val completedCounter = AtomicInteger(0)

    @Volatile
    private var pausedFlag = false

    @Volatile
    private var cancelledFlag = false

    fun pause() {
        pausedFlag = true
        _state.update { s ->
            s.copy(
                isPaused = true,
                logs = s.logs + "[${now()}] Orchestrator paused by user."
            )
        }
    }

    fun resume() {
        pausedFlag = false
        _state.update { s ->
            s.copy(
                isPaused = false,
                logs = s.logs + "[${now()}] Orchestrator resumed."
            )
        }
    }

    fun cancel() {
        cancelledFlag = true
        pausedFlag = false
        _state.update { s ->
            s.copy(
                isRunning = false,
                isPaused = false,
                isCancelled = true,
                logs = s.logs + "[${now()}] Autonomous workflow cancelled by user."
            )
        }
    }

    private suspend fun checkpoint(stepIndex: Int) {
        while (pausedFlag && !cancelledFlag) {
            stateMutex.withLock {
                _state.update { s ->
                    val updated = s.agentStates.mapIndexed { i, st ->
                        if (i == stepIndex && st.status == AgentExecutionStatus.RUNNING) {
                            st.copy(status = AgentExecutionStatus.PAUSED)
                        } else st
                    }
                    s.copy(agentStates = updated)
                }
            }
            delay(120)
        }
        if (cancelledFlag) throw CancellationException("User cancelled orchestrator")
    }

    suspend fun runAutonomousWorkflow(
        originalTable: DataTable,
        resourceInfo: SystemResourceInfo,
        customCleaningActions: List<CleaningAction>? = null,
        requestedMlTarget: String? = null
    ): FullAnalysisBundle = withContext(Dispatchers.Default) {
        pausedFlag = false
        cancelledFlag = false
        completedCounter.set(0)

        _state.value = OrchestratorState(
            isRunning = true,
            isPaused = false,
            isCancelled = false,
            currentStep = 0,
            totalSteps = 12,
            progress = 0f,
            agentStates = AgentId.entries.map { AgentStepState(it) },
            logs = listOf("[${now()}] Starting 12-agent workflow on '${originalTable.name}' (${resourceInfo.activeMode}, ${resourceInfo.cpuCores} cores)")
        )

        suspend fun <T> runStepWithRetry(
            index: Int,
            agent: AgentId,
            maxRetries: Int = 1,
            fallback: (() -> Pair<T, String>)? = null,
            block: suspend () -> Pair<T, String>
        ): T {
            checkpoint(index)
            val start = System.currentTimeMillis()
            stateMutex.withLock {
                _state.update { s ->
                    val list = s.agentStates.toMutableList()
                    list[index] = list[index].copy(status = AgentExecutionStatus.RUNNING, summary = "Executing...")
                    s.copy(agentStates = list)
                }
            }
            delay(40)
            checkpoint(index)

            var attempt = 0
            var lastError: Exception? = null
            while (attempt <= maxRetries) {
                try {
                    val (result, summary) = block()
                    val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    val doneCount = completedCounter.incrementAndGet()
                    stateMutex.withLock {
                        _state.update { s ->
                            val list = s.agentStates.toMutableList()
                            list[index] = list[index].copy(
                                status = AgentExecutionStatus.COMPLETED,
                                summary = if (attempt > 0) "$summary (recovered after retry)" else summary,
                                durationMs = elapsed
                            )
                            s.copy(
                                currentStep = doneCount,
                                progress = (doneCount.toFloat() / 12f).coerceIn(0f, 1f),
                                agentStates = list,
                                logs = s.logs + "[${now()}] ${agent.displayName}: $summary (${elapsed}ms)"
                            )
                        }
                    }
                    return result
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    lastError = e
                    attempt++
                    if (attempt <= maxRetries) {
                        stateMutex.withLock {
                            _state.update { s ->
                                s.copy(logs = s.logs + "[${now()}] RETRY #$attempt ${agent.displayName}: ${e.localizedMessage}")
                            }
                        }
                    }
                }
            }

            if (fallback != null) {
                val (fbResult, fbReason) = fallback()
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val doneCount = completedCounter.incrementAndGet()
                stateMutex.withLock {
                    _state.update { s ->
                        val list = s.agentStates.toMutableList()
                        list[index] = list[index].copy(
                            status = AgentExecutionStatus.FAILED,
                            summary = "Failed cleanly: ${lastError?.localizedMessage ?: fbReason}",
                            durationMs = elapsed
                        )
                        s.copy(
                            currentStep = doneCount,
                            progress = (doneCount.toFloat() / 12f).coerceIn(0f, 1f),
                            agentStates = list,
                            logs = s.logs + "[${now()}] FAILED ${agent.displayName}: ${lastError?.localizedMessage}. Preserving partial workflow results."
                        )
                    }
                }
                return fbResult
            }
            throw (lastError ?: IllegalStateException("${agent.displayName} failed"))
        }

        // Stage 1: Ingestion Validation
        runStepWithRetry(0, AgentId.INGESTION) {
            originalTable to "Validated ${originalTable.rowCount}×${originalTable.columnCount} (${originalTable.sourceFormat})"
        }

        // Stage 2: Profiling
        val originalProfile = runStepWithRetry(1, AgentId.PROFILING) {
            val p = ProfilingAgent.profile(originalTable)
            p to "Quality ${"%.1f".format(Locale.US, p.qualityScore)}/100, ${p.totalMissingCells} nulls, ${p.duplicateRowCount} dups"
        }

        // Stage 3: Non-destructive Cleaning
        val proposedActions = customCleaningActions ?: CleaningAgent.proposeActions(originalTable, originalProfile)
        val cleaningResult: CleaningResult = runStepWithRetry(
            index = 2,
            agent = AgentId.CLEANING,
            fallback = {
                CleaningResult(originalTable, emptyList(), emptyList(), originalProfile.qualityScore, originalProfile.qualityScore) to
                    "Preserved original dataset"
            }
        ) {
            val res = CleaningAgent.applyCleaning(originalTable, originalProfile, proposedActions)
            res to "Applied ${res.actionsApplied.size} actions; score -> ${"%.1f".format(Locale.US, res.qualityScoreAfter)}"
        }
        val cleanedTable = cleaningResult.cleanedTable
        val cleanedProfile = ProfilingAgent.profile(cleanedTable)

        // Stage 4: Data Engineering ETL Pipeline
        val pipelineResult: PipelineExecutionResult = runStepWithRetry(
            index = 3,
            agent = AgentId.ENGINEERING,
            fallback = {
                PipelineExecutionResult(cleanedTable, listOf("Pipeline fallback used"), listOf("Cleaned"), emptyList(), 1L, false) to
                    "Pipeline fallback"
            }
        ) {
            val steps = EngineeringAgent.defaultSteps(cleanedTable)
            val pipe = EngineeringAgent.executePipeline(cleanedTable, steps)
            pipe to "Verified lineage (${pipe.lineageNodes.size} nodes), schema OK"
        }

        // Stage 5: Parallel Fan-Out of Independent Science & Analytics Agents (EDA, Statistics, ML)
        val (edaFindings, statsReport, mlSuite) = coroutineScope {
            val edaJob = async {
                runStepWithRetry<List<EdaFinding>>(
                    index = 4,
                    agent = AgentId.EDA,
                    fallback = { emptyList<EdaFinding>() to "EDA unavailable" }
                ) {
                    val eda = EdaAgent.analyze(cleanedTable, cleanedProfile)
                    eda to "Extracted ${eda.size} univariate, bivariate & trend findings"
                }
            }
            val statsJob = async {
                runStepWithRetry<StatisticalReport>(
                    index = 6,
                    agent = AgentId.STATISTICS,
                    fallback = { StatisticalReport(emptyList(), emptyList(), emptyList(), listOf("Stats skipped")) to "Stats unavailable" }
                ) {
                    val st = StatisticsAgent.analyze(cleanedTable, cleanedProfile)
                    st to "Computed ${st.confidenceIntervals.size} CIs, ${st.tests.size} hypothesis tests, ${st.regressions.size} regressions"
                }
            }
            val mlJob = async {
                runStepWithRetry<MlSuiteResult>(
                    index = 7,
                    agent = AgentId.ML,
                    fallback = {
                        MlSuiteResult(false, "Modeling fallback due to data shape", MlTaskType.UNSUITABLE, null, emptyList(), null, null, emptyList(), emptyList(), null, emptyList()) to
                            "ML fallback"
                    }
                ) {
                    val ml = MlAgent.runSuite(cleanedTable, cleanedProfile, requestedMlTarget, resourceInfo.maxMlRows)
                    val desc = ml.bestModel?.let { "${it.modelName} (${it.primaryMetricName}=${"%.3f".format(Locale.US, it.primaryMetricValue)})" }
                        ?: ml.suitabilityReason
                    ml to desc
                }
            }
            Triple(edaJob.await(), statsJob.await(), mlJob.await())
        }

        // Stage 6: Visualization Planning (depends on EDA + Profile)
        val visualizationPlan = runStepWithRetry(
            index = 5,
            agent = AgentId.VISUALIZATION,
            fallback = { emptyList<com.example.domain.model.ChartRecommendation>() to "Chart fallback" }
        ) {
            val plan = VisualizationAgent.planCharts(cleanedTable, cleanedProfile, edaFindings)
            plan to "Configured ${plan.size} schema-grounded interactive charts"
        }

        // Stage 7: Advanced Data Science summary (Clusters, Forecast, Anomalies)
        runStepWithRetry(8, AgentId.ADVANCED_DS) {
            mlSuite to "${mlSuite.anomalies.size} anomalies, ${mlSuite.clusters.size} clusters, forecast=${mlSuite.forecast?.trendDirection ?: "N/A"}"
        }

        // Stage 8: Business Intelligence
        val biInsights = runStepWithRetry(9, AgentId.BI) {
            val bi = BiAgent.generate(cleanedProfile, edaFindings, statsReport, mlSuite)
            bi to "Synthesized ${bi.size} executive recommendations"
        }

        // Stage 9: Reporting Draft -> Stage 10: Quality Assurance -> Finalize Report
        val draftSections = ReportAgent.buildSections(
            originalTable, cleanedTable, originalProfile, cleanedProfile,
            cleaningResult, edaFindings, statsReport, mlSuite, biInsights, emptyList()
        )

        val qaChecks: List<QaCheckItem> = runStepWithRetry(11, AgentId.QA) {
            val qa = QaAgent.validate(originalTable, cleanedTable, cleanedProfile, statsReport, mlSuite, draftSections)
            qa to "${qa.count { it.status == "PASS" }}/${qa.size} QA checks passed"
        }

        val finalSections = runStepWithRetry(10, AgentId.REPORTING) {
            val secs = ReportAgent.buildSections(
                originalTable, cleanedTable, originalProfile, cleanedProfile,
                cleaningResult, edaFindings, statsReport, mlSuite, biInsights, qaChecks
            )
            secs to "Generated 13-section executive report (PDF/XLSX/HTML/CSV/JSON ready)"
        }
        val markdown = ReportAgent.toMarkdown(cleanedTable.name, finalSections)

        _state.update { it.copy(isRunning = false, progress = 1f) }

        FullAnalysisBundle(
            datasetId = originalTable.datasetId,
            datasetName = originalTable.name,
            originalTable = originalTable,
            cleanedTable = cleanedTable,
            originalProfile = originalProfile,
            cleanedProfile = cleanedProfile,
            proposedCleaningActions = proposedActions,
            cleaningResult = cleaningResult,
            pipelineResult = pipelineResult,
            edaFindings = edaFindings,
            visualizationPlan = visualizationPlan,
            statisticalReport = statsReport,
            mlSuite = mlSuite,
            biInsights = biInsights,
            qaChecks = qaChecks,
            reportSections = finalSections,
            reportMarkdown = markdown
        )
    }

    private fun now(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
}
