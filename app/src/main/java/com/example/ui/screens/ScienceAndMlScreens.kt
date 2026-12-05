package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.ModelTraining
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.FullAnalysisBundle
import com.example.domain.model.MlTaskType
import com.example.engine.agents.MlAgent
import com.example.ui.charts.CorrelationHeatmapGrid
import com.example.ui.charts.ForecastTrendChart
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.RoseAlert
import com.example.ui.viewmodel.DataMindViewModel
import java.util.Locale

// PAGE 9: Statistical Analysis
@Composable
fun StatisticalAnalysisScreen(bundle: FullAnalysisBundle?) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Statistical Dataset", "Load a dataset to compute confidence intervals and hypothesis tests.")
        return
    }
    val stats = bundle.statisticalReport

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "Hypothesis Testing Suite",
                subtitle = "Parametric & non-parametric tests selected automatically by column schema"
            ) {
                if (stats.tests.isEmpty()) {
                    Text("No binary/multi-class group comparisons available for hypothesis testing.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        stats.tests.forEach { t ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                border = BorderStroke(1.dp, (if (t.significant) EmeraldSignal else MaterialTheme.colorScheme.outline).copy(alpha = 0.45f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(t.testName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                        StatusBadge(
                                            if (t.significant) "Significant (p<0.05)" else "Not Sig.",
                                            if (t.significant) EmeraldSignal else AmberPulse
                                        )
                                    }
                                    Text(t.targetInfo, style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "${t.statisticName} = ${"%.3f".format(Locale.US, t.statisticValue)} · df = ${t.degreesOfFreedom} · p = ${if (t.pValue < 0.001) "<0.001" else "%.4f".format(Locale.US, t.pValue)}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(t.interpretation, style = MaterialTheme.typography.bodySmall)
                                    Text("Assumption: ${t.assumptionCheck}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "95% Confidence Intervals", subtitle = "Mean ± 1.96 × SE across numeric variables") {
                stats.confidenceIntervals.forEach { ci ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(ci.columnName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            "${"%.2f".format(Locale.US, ci.mean)} [${"%.2f".format(Locale.US, ci.lower95)}, ${"%.2f".format(Locale.US, ci.upper95)}]",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan
                        )
                    }
                }
            }
        }

        if (stats.regressions.isNotEmpty()) {
            item {
                SectionCard(title = "OLS Linear Regressions", subtitle = "Top correlated pairs") {
                    stats.regressions.forEach { reg ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(reg.equation, style = MaterialTheme.typography.labelMedium, color = EmeraldSignal)
                            Text("R² = ${"%.3f".format(Locale.US, reg.rSquared)} · p = ${if (reg.pValue < 0.001) "<0.001" else "%.4f".format(Locale.US, reg.pValue)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Pearson Correlation Matrix") {
                CorrelationHeatmapGrid(headers = bundle.cleanedProfile.numericHeaders, matrix = bundle.cleanedProfile.correlationMatrix)
            }
        }
    }
}

// PAGE 10: Machine Learning Studio
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MachineLearningStudioScreen(
    bundle: FullAnalysisBundle?,
    viewModel: DataMindViewModel,
    onOpenEvaluation: () -> Unit
) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Dataset for ML", "Ingest a dataset to train and compare CPU-optimized models.")
        return
    }
    val ml = bundle.mlSuite
    val candidateTargets = bundle.cleanedProfile.columns
        .filter { it.uniqueCount in 2..bundle.cleanedProfile.rowCount / 2 || it.name in bundle.cleanedProfile.numericHeaders }
        .map { it.name }
    var selectedTarget by remember(bundle.datasetId, ml.targetColumn) {
        mutableStateOf(ml.targetColumn ?: candidateTargets.lastOrNull() ?: "")
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(
                title = "AutoML Problem & Target Selection",
                subtitle = "Leak-free train-only scaling & holdout evaluation",
                trailing = {
                    OutlinedButton(onClick = onOpenEvaluation) {
                        Text("Inspect Eval")
                    }
                }
            ) {
                StatusBadge(
                    if (ml.isSuitable) "Suitable: ${ml.taskType.name}" else "Unsuitable / Unsupervised",
                    if (ml.isSuitable) EmeraldSignal else AmberPulse
                )
                Spacer(Modifier.height(6.dp))
                Text(ml.suitabilityReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Text("Select Target Variable", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    candidateTargets.forEach { col ->
                        FilterChip(
                            selected = selectedTarget == col,
                            onClick = { selectedTarget = col },
                            label = { Text(col) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { if (selectedTarget.isNotBlank()) viewModel.retrainMlForTarget(selectedTarget) },
                    enabled = selectedTarget.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("train_models_button")
                ) {
                    Icon(Icons.Rounded.ModelTraining, contentDescription = "Train Models")
                    Spacer(Modifier.width(8.dp))
                    Text("Train & Benchmark Models")
                }
            }
        }

        if (ml.models.isNotEmpty()) {
            item {
                SectionCard(title = "Model Leaderboard", subtitle = "Ranked by ${ml.models.first().primaryMetricName}") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ml.models.forEachIndexed { idx, model ->
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (idx == 0) EmeraldSignal.copy(alpha = 0.12f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                ),
                                border = BorderStroke(1.dp, if (idx == 0) EmeraldSignal else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${if (idx == 0) "★ " else "#${idx + 1} "}${model.modelName}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        StatusBadge(
                                            "${model.primaryMetricName}: ${"%.3f".format(Locale.US, model.primaryMetricValue)}",
                                            if (idx == 0) EmeraldSignal else ElectricCyan
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        model.secondaryMetrics.entries.joinToString(" · ") {
                                            "${it.key}: ${"%.3f".format(Locale.US, it.value)}"
                                        } + " · CV=${"%.3f".format(Locale.US, model.cvMean)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// PAGE 11: Model Evaluation Center (Metrics, Feature Importance, What-If Predictor, Forecast, Anomalies, Clusters)
@Composable
fun ModelEvaluationCenterScreen(bundle: FullAnalysisBundle?) {
    if (bundle == null) {
        EmptyWorkspaceCard("No Model Evaluation Yet", "Train models in Machine Learning Studio to inspect evaluation metrics.")
        return
    }
    val ml = bundle.mlSuite
    val best = ml.bestModel
    val predictorInputs = remember(best?.modelName, bundle.datasetId) {
        mutableStateMapOf<Int, String>().apply {
            best?.featureMeans?.forEachIndexed { idx, mean ->
                put(idx, "%.2f".format(Locale.US, mean))
            }
        }
    }
    var predictionOutput by remember(best?.modelName, bundle.datasetId) { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (best != null) {
            item {
                SectionCard(
                    title = "Champion Model: ${best.modelName}",
                    subtitle = "Target: ${ml.targetColumn} · ${best.primaryMetricName}=${"%.3f".format(Locale.US, best.primaryMetricValue)}"
                ) {
                    if (best.taskType == MlTaskType.CLASSIFICATION && best.confusionMatrix.size == 2) {
                        Text("Confusion Matrix (${best.classLabels.joinToString(" vs ")})", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        val m = best.confusionMatrix
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusBadge("TP: ${m[0][0]}", EmeraldSignal)
                            StatusBadge("FP: ${m[0][1]}", AmberPulse)
                            StatusBadge("FN: ${m[1][0]}", RoseAlert)
                            StatusBadge("TN: ${m[1][1]}", ElectricCyan)
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    Text("Feature Importance (Explainable AI)", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    best.featureImportances.take(6).forEach { fi ->
                        Column(modifier = Modifier.padding(vertical = 3.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(fi.featureName, style = MaterialTheme.typography.bodySmall)
                                Text("${"%.1f".format(Locale.US, fi.importance * 100)}%", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                            }
                            LinearProgressIndicator(
                                progress = { fi.importance.toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                            )
                        }
                    }
                }
            }

            // Interactive What-If Live Predictor
            if (best.weights.isNotEmpty()) {
                item {
                    SectionCard(
                        title = "Interactive What-If Predictor",
                        subtitle = "Test live scenarios against trained weights"
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            best.featureNames.forEachIndexed { idx, fname ->
                                OutlinedTextField(
                                    value = predictorInputs[idx] ?: "0",
                                    onValueChange = { predictorInputs[idx] = it },
                                    label = { Text(fname) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Button(
                                onClick = {
                                    val vals = best.featureNames.indices.map { idx ->
                                        predictorInputs[idx]?.toDoubleOrNull() ?: best.featureMeans.getOrElse(idx) { 0.0 }
                                    }
                                    predictionOutput = MlAgent.predictSingle(best, vals)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("predict_scenario_button")
                            ) {
                                Icon(Icons.Rounded.Science, contentDescription = "Predict")
                                Spacer(Modifier.width(6.dp))
                                Text("Run Live Prediction")
                            }
                            if (predictionOutput != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(EmeraldSignal.copy(alpha = 0.14f), MaterialTheme.shapes.medium)
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        "Predicted ${ml.targetColumn}: $predictionOutput",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = EmeraldSignal
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Time-Series Forecast
        ml.forecast?.let { fc ->
            item {
                SectionCard(
                    title = "Time-Series Forecast: ${fc.valueColumn}",
                    subtitle = "${fc.trendDirection} · MAPE ${"%.1f".format(Locale.US, fc.mapeEstimate)}%"
                ) {
                    ForecastTrendChart(forecast = fc)
                    Spacer(Modifier.height(6.dp))
                    Text(fc.methodDescription, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Clustering Segments
        if (ml.clusters.isNotEmpty()) {
            item {
                SectionCard(
                    title = "K-Means++ Behavioral Segments",
                    subtitle = "Silhouette Score: ${"%.3f".format(Locale.US, ml.silhouetteScore ?: 0.0)}"
                ) {
                    ml.clusters.forEach { seg ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${seg.label} (${seg.count} rows · ${"%.1f".format(Locale.US, seg.percentage)}%)", style = MaterialTheme.typography.titleSmall)
                                Text(seg.centroidSummary, style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                            }
                        }
                    }
                }
            }
        }

        // Anomaly Inspector
        if (ml.anomalies.isNotEmpty()) {
            item {
                SectionCard(
                    title = "Anomaly Detection (±2.8σ)",
                    subtitle = "${ml.anomalies.size} flagged records"
                ) {
                    ml.anomalies.take(8).forEach { anom ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = "Anomaly", tint = AmberPulse, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Row #${anom.rowIndex} · ${anom.columnName} = ${anom.rawValue} (Z=${"%.2f".format(Locale.US, anom.zScore)}σ)", style = MaterialTheme.typography.titleSmall)
                                Text(anom.rowSnippet, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
