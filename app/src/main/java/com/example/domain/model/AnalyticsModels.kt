package com.example.domain.model

enum class ColumnType {
    NUMERIC_INT,
    NUMERIC_FLOAT,
    BOOLEAN,
    DATETIME,
    CATEGORICAL,
    TEXT
}

data class DataTable(
    val datasetId: String,
    val name: String,
    val sourceFormat: String,
    val originalSizeBytes: Long,
    val headers: List<String>,
    val rows: List<List<String>>,
    val columnTypes: Map<String, ColumnType>,
    val isCleanedVersion: Boolean = false
) {
    val rowCount: Int get() = rows.size
    val columnCount: Int get() = headers.size
}

data class ColumnProfile(
    val name: String,
    val index: Int,
    val type: ColumnType,
    val nonNullCount: Int,
    val missingCount: Int,
    val missingPct: Double,
    val uniqueCount: Int,
    val cardinalityRatio: Double,
    val min: Double? = null,
    val max: Double? = null,
    val mean: Double? = null,
    val median: Double? = null,
    val mode: String? = null,
    val variance: Double? = null,
    val stdDev: Double? = null,
    val q1: Double? = null,
    val q3: Double? = null,
    val iqr: Double? = null,
    val p5: Double? = null,
    val p95: Double? = null,
    val skewness: Double? = null,
    val outlierCount: Int = 0,
    val topCategories: List<Pair<String, Int>> = emptyList(),
    val formatWarnings: List<String> = emptyList(),
    val sampleValues: List<String> = emptyList()
)

data class CorrelationPair(
    val colA: String,
    val colB: String,
    val pearsonR: Double
)

data class DatasetProfile(
    val datasetId: String,
    val rowCount: Int,
    val columnCount: Int,
    val duplicateRowCount: Int,
    val totalMissingCells: Int,
    val memoryEstimateBytes: Long,
    val qualityScore: Double,
    val columns: List<ColumnProfile>,
    val numericHeaders: List<String>,
    val correlationMatrix: Map<String, Map<String, Double>>,
    val topCorrelations: List<CorrelationPair>,
    val leakageWarnings: List<String>,
    val suggestedTargets: List<String>,
    val summaryInsights: List<String>
)

enum class CleaningStrategyType {
    TRIM_WHITESPACE,
    DEDUPLICATE_ROWS,
    IMPUTE_NUMERIC_MEDIAN,
    IMPUTE_CATEGORICAL_MODE,
    STANDARDIZE_CASE,
    STANDARDIZE_DATES,
    CAP_OUTLIERS_IQR,
    DROP_CONSTANT_COLUMNS
}

data class CleaningAction(
    val id: String,
    val title: String,
    val description: String,
    val strategyType: CleaningStrategyType,
    val targetColumns: List<String>,
    val affectedCount: Int,
    val destructive: Boolean,
    val enabled: Boolean = true,
    val previewBeforeAfter: List<Pair<String, String>> = emptyList()
)

data class CleaningAuditEntry(
    val timestampLabel: String,
    val actionTitle: String,
    val rowsAffected: Int,
    val cellsModified: Int,
    val details: String
)

data class CleaningResult(
    val cleanedTable: DataTable,
    val actionsApplied: List<CleaningAction>,
    val auditLog: List<CleaningAuditEntry>,
    val qualityScoreBefore: Double,
    val qualityScoreAfter: Double
)

enum class PipelineStepType(val displayName: String) {
    EXTRACT("Extract Source"),
    TRIM_CLEAN("Trim & Normalize Text"),
    DEDUPLICATE("Deduplicate Records"),
    IMPUTE_NULLS("Impute Missing Values"),
    FILTER_ROWS("Filter Rows (Non-Empty / Threshold)"),
    DROP_COLUMNS("Drop Low-Value Columns"),
    NORMALIZE_MINMAX("Min-Max Scale Numeric"),
    NORMALIZE_ZSCORE("Z-Score Standardize Numeric"),
    QUALITY_CHECK("Schema & Quality Gate"),
    LOAD_TARGET("Load Output Dataset")
}

data class PipelineStep(
    val id: String,
    val type: PipelineStepType,
    val column: String = "",
    val param: String = "",
    val enabled: Boolean = true
)

data class PipelineExecutionResult(
    val outputTable: DataTable,
    val logs: List<String>,
    val lineageNodes: List<String>,
    val schemaDiff: List<String>,
    val durationMs: Long,
    val success: Boolean,
    val retriesUsed: Int = 0
)

data class EdaFinding(
    val scope: String,
    val title: String,
    val detail: String,
    val metricBadge: String
)

data class StatisticalTestResult(
    val testName: String,
    val targetInfo: String,
    val statisticName: String,
    val statisticValue: Double,
    val pValue: Double,
    val degreesOfFreedom: String,
    val significant: Boolean,
    val assumptionCheck: String,
    val interpretation: String
)

data class ConfidenceIntervalItem(
    val columnName: String,
    val mean: Double,
    val lower95: Double,
    val upper95: Double,
    val standardError: Double
)

data class RegressionSummary(
    val targetColumn: String,
    val featureColumn: String,
    val slope: Double,
    val intercept: Double,
    val rSquared: Double,
    val pValue: Double,
    val equation: String
)

data class StatisticalReport(
    val confidenceIntervals: List<ConfidenceIntervalItem>,
    val tests: List<StatisticalTestResult>,
    val regressions: List<RegressionSummary>,
    val notes: List<String>
)

enum class MlTaskType {
    CLASSIFICATION,
    REGRESSION,
    CLUSTERING,
    UNSUITABLE
}

data class FeatureImportanceItem(
    val featureName: String,
    val importance: Double
)

data class MlModelResult(
    val modelName: String,
    val taskType: MlTaskType,
    val primaryMetricName: String,
    val primaryMetricValue: Double,
    val secondaryMetrics: Map<String, Double>,
    val cvMean: Double,
    val cvStd: Double,
    val featureNames: List<String>,
    val featureImportances: List<FeatureImportanceItem>,
    val confusionMatrix: List<List<Int>> = emptyList(),
    val classLabels: List<String> = emptyList(),
    val sampleActualVsPredicted: List<Pair<String, String>> = emptyList(),
    val weights: DoubleArray = doubleArrayOf(),
    val bias: Double = 0.0,
    val featureMeans: DoubleArray = doubleArrayOf(),
    val featureStds: DoubleArray = doubleArrayOf()
)

data class ForecastPoint(
    val label: String,
    val actual: Double?,
    val forecast: Double,
    val lowerBound: Double,
    val upperBound: Double
)

data class ForecastResult(
    val timeColumn: String,
    val valueColumn: String,
    val points: List<ForecastPoint>,
    val slopePerStep: Double,
    val trendDirection: String,
    val mapeEstimate: Double,
    val methodDescription: String
)

data class AnomalyItem(
    val rowIndex: Int,
    val columnName: String,
    val rawValue: String,
    val zScore: Double,
    val reason: String,
    val rowSnippet: String
)

data class ClusterSegment(
    val clusterId: Int,
    val label: String,
    val count: Int,
    val percentage: Double,
    val centroidSummary: String
)

data class MlSuiteResult(
    val isSuitable: Boolean,
    val suitabilityReason: String,
    val taskType: MlTaskType,
    val targetColumn: String?,
    val models: List<MlModelResult>,
    val bestModel: MlModelResult?,
    val forecast: ForecastResult?,
    val anomalies: List<AnomalyItem>,
    val clusters: List<ClusterSegment>,
    val silhouetteScore: Double?,
    val limitations: List<String>
)

data class BiInsight(
    val category: String,
    val title: String,
    val impactLevel: String,
    val metricHighlight: String,
    val narrative: String,
    val recommendation: String
)

data class QaCheckItem(
    val checkName: String,
    val status: String, // PASS, WARN, FAIL
    val detail: String
)

enum class AgentId(val displayName: String, val roleTitle: String) {
    INGESTION("Agent 1: Ingestion", "Format, Encoding & Schema"),
    PROFILING("Agent 2: Profiling", "Quality, Distributions & Leakage"),
    CLEANING("Agent 3: Cleaning", "Deduplication & Imputation"),
    ENGINEERING("Agent 4: Data Eng", "ETL Pipeline & Lineage"),
    EDA("Agent 5: EDA", "Univariate & Bivariate Discovery"),
    VISUALIZATION("Agent 6: Visualization", "Interactive Chart Selection"),
    STATISTICS("Agent 7: Statistics", "Hypothesis Tests & CIs"),
    ML("Agent 8: Machine Learning", "Leak-Free Model Training"),
    ADVANCED_DS("Agent 9: Advanced DS", "Forecasting, Segments & Anomalies"),
    BI("Agent 10: Business Intel", "KPIs & Strategic Recommendations"),
    REPORTING("Agent 11: Reporting", "13-Section Executive Report"),
    QA("Agent 12: Quality Assurance", "Output Integrity & Recovery")
}

enum class AgentExecutionStatus {
    PENDING,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED
}

data class AgentStepState(
    val agentId: AgentId,
    val status: AgentExecutionStatus = AgentExecutionStatus.PENDING,
    val summary: String = "Queued",
    val durationMs: Long = 0L
)

data class OrchestratorState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isCancelled: Boolean = false,
    val currentStep: Int = 0,
    val totalSteps: Int = 12,
    val progress: Float = 0f,
    val agentStates: List<AgentStepState> = AgentId.entries.map { AgentStepState(it) },
    val logs: List<String> = emptyList()
)

data class SystemResourceInfo(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val cpuCores: Int,
    val activeMode: String, // LIGHTWEIGHT_8GB or OPTIMIZED_16GB
    val chunkSize: Int,
    val maxMlRows: Int
)

data class ChartRecommendation(
    val kindName: String,
    val title: String,
    val xColumn: String,
    val yColumn: String,
    val insight: String
)

data class FullAnalysisBundle(
    val datasetId: String,
    val datasetName: String,
    val originalTable: DataTable,
    val cleanedTable: DataTable,
    val originalProfile: DatasetProfile,
    val cleanedProfile: DatasetProfile,
    val proposedCleaningActions: List<CleaningAction>,
    val cleaningResult: CleaningResult,
    val pipelineResult: PipelineExecutionResult? = null,
    val edaFindings: List<EdaFinding>,
    val visualizationPlan: List<ChartRecommendation> = emptyList(),
    val statisticalReport: StatisticalReport,
    val mlSuite: MlSuiteResult,
    val biInsights: List<BiInsight>,
    val qaChecks: List<QaCheckItem>,
    val reportSections: List<Pair<String, String>>,
    val reportMarkdown: String
)
