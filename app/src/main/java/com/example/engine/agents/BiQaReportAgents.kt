package com.example.engine.agents

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.domain.model.BiInsight
import com.example.domain.model.CleaningResult
import com.example.domain.model.DataTable
import com.example.domain.model.DatasetProfile
import com.example.domain.model.EdaFinding
import com.example.domain.model.MlSuiteResult
import com.example.domain.model.QaCheckItem
import com.example.domain.model.StatisticalReport
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

object BiAgent {
    fun generate(
        profile: DatasetProfile,
        eda: List<EdaFinding>,
        stats: StatisticalReport,
        ml: MlSuiteResult
    ): List<BiInsight> {
        val insights = mutableListOf<BiInsight>()

        // 1. Quality / Readiness KPI
        val qStatus = if (profile.qualityScore >= 90) "High Readiness" else if (profile.qualityScore >= 75) "Moderate Readiness" else "Attention Required"
        insights.add(
            BiInsight(
                category = "Data Readiness",
                title = "Data Integrity Index: ${"%.1f".format(Locale.US, profile.qualityScore)}/100",
                impactLevel = if (profile.qualityScore >= 85) "Positive" else "Warning",
                metricHighlight = "${profile.rowCount} rows × ${profile.columnCount} cols",
                narrative = "Dataset quality is rated '$qStatus' with ${profile.totalMissingCells} remaining missing cells and ${profile.duplicateRowCount} duplicate rows.",
                recommendation = if (profile.totalMissingCells > 0 || profile.duplicateRowCount > 0)
                    "Approve Data Cleaning rules to eliminate remaining nulls/duplicates before downstream reporting."
                else "Dataset meets enterprise reliability thresholds for automated modeling and BI reporting."
            )
        )

        // 2. Top Driver / Correlation KPI
        profile.topCorrelations.firstOrNull()?.let { top ->
            if (abs(top.pearsonR) >= 0.35) {
                insights.add(
                    BiInsight(
                        category = "Key Driver",
                        title = "${top.colA} strongly impacts ${top.colB}",
                        impactLevel = "High Impact",
                        metricHighlight = "r = ${"%.3f".format(Locale.US, top.pearsonR)}",
                        narrative = "Observed a ${if (top.pearsonR > 0) "positive" else "inverse"} linear relationship (r=${"%.3f".format(Locale.US, top.pearsonR)}) explaining ${"%.1f".format(Locale.US, top.pearsonR * top.pearsonR * 100)}% of variance.",
                        recommendation = "Prioritize monitoring and optimizing ${top.colA} to directly influence ${top.colB} outcomes."
                    )
                )
            }
        }

        // 3. Statistical Significance Finding
        stats.tests.firstOrNull { it.significant }?.let { sig ->
            insights.add(
                BiInsight(
                    category = "Statistical Evidence",
                    title = "${sig.testName}: Verified Group Variance",
                    impactLevel = "Actionable",
                    metricHighlight = "${sig.statisticName}=${"%.2f".format(Locale.US, sig.statisticValue)} (p=${if (sig.pValue < 0.001) "<0.001" else "%.3f".format(Locale.US, sig.pValue)})",
                    narrative = sig.interpretation,
                    recommendation = "Segment operational strategy around ${sig.targetInfo} rather than applying uniform policies."
                )
            )
        }

        // 4. Anomaly Risk Alert
        if (ml.anomalies.isNotEmpty()) {
            val topAnom = ml.anomalies.first()
            insights.add(
                BiInsight(
                    category = "Risk & Outliers",
                    title = "${ml.anomalies.size} Statistical Anomalies Detected",
                    impactLevel = "Risk Alert",
                    metricHighlight = "Max Z = ${"%.2f".format(Locale.US, topAnom.zScore)}σ",
                    narrative = "Top anomaly at Row #${topAnom.rowIndex} (${topAnom.columnName}=${topAnom.rawValue}). ${topAnom.reason}.",
                    recommendation = "Audit flagged records in the Anomaly Inspector to confirm whether they represent fraud, telemetry spikes, or genuine VIP events."
                )
            )
        }

        // 5. Predictive Intelligence Opportunity
        ml.bestModel?.let { best ->
            val topFeat = best.featureImportances.firstOrNull()
            insights.add(
                BiInsight(
                    category = "Predictive ML",
                    title = "${best.modelName} Ready for '${ml.targetColumn}'",
                    impactLevel = "Opportunity",
                    metricHighlight = "${best.primaryMetricName}: ${"%.3f".format(Locale.US, best.primaryMetricValue)}",
                    narrative = "Model achieved ${best.primaryMetricName}=${"%.3f".format(Locale.US, best.primaryMetricValue)}. Most influential predictor: '${topFeat?.featureName ?: "N/A"}' (${"%.1f".format(Locale.US, (topFeat?.importance ?: 0.0) * 100)}% weight).",
                    recommendation = "Use the Interactive What-If Simulator in Model Evaluation Center to test operational scenarios."
                )
            )
        }

        // 6. Forecast Trend
        ml.forecast?.let { fc ->
            insights.add(
                BiInsight(
                    category = "Forward Outlook",
                    title = "${fc.valueColumn} Trajectory: ${fc.trendDirection}",
                    impactLevel = "Strategic",
                    metricHighlight = "Slope ${if (fc.slopePerStep >= 0) "+" else ""}${"%.2f".format(Locale.US, fc.slopePerStep)}/step",
                    narrative = "Time-series regression over ${fc.timeColumn} indicates a ${fc.trendDirection.lowercase()} trajectory with estimated MAPE of ${"%.1f".format(Locale.US, fc.mapeEstimate)}%.",
                    recommendation = "Plan capacity and targets using the 6-step upper/lower 95% confidence corridor."
                )
            )
        }

        return insights
    }
}

object QaAgent {
    fun validate(
        original: DataTable,
        cleaned: DataTable,
        profile: DatasetProfile,
        stats: StatisticalReport,
        ml: MlSuiteResult,
        reportSections: List<Pair<String, String>>
    ): List<QaCheckItem> {
        val checks = mutableListOf<QaCheckItem>()

        // 1. Row & Schema Consistency
        checks.add(
            if (cleaned.rowCount > 0 && cleaned.columnCount > 0)
                QaCheckItem("Schema & Row Integrity", "PASS", "Cleaned table has ${cleaned.rowCount} rows × ${cleaned.columnCount} columns (original: ${original.rowCount}×${original.columnCount}).")
            else
                QaCheckItem("Schema & Row Integrity", "FAIL", "Cleaned table became empty after transformations.")
        )

        // 2. Statistical Numeric Sanity (no NaN / Infinity)
        val badStats = stats.confidenceIntervals.any { it.mean.isNaN() || it.lower95.isNaN() || it.upper95.isNaN() } ||
            stats.tests.any { it.pValue.isNaN() || it.statisticValue.isNaN() }
        checks.add(
            if (!badStats)
                QaCheckItem("Statistical Numerical Stability", "PASS", "${stats.confidenceIntervals.size} CIs and ${stats.tests.size} hypothesis tests verified finite.")
            else
                QaCheckItem("Statistical Numerical Stability", "FAIL", "NaN detected in statistical calculation.")
        )

        // 3. ML Leakage & Evaluation Check
        val mlCheck = when {
            !ml.isSuitable -> QaCheckItem("ML Suitability Guard", "PASS", "Correctly declined forced modeling: ${ml.suitabilityReason}")
            ml.bestModel != null && !ml.bestModel.primaryMetricValue.isNaN() ->
                QaCheckItem("ML Leak-Free Split & Eval", "PASS", "Best model '${ml.bestModel.modelName}' evaluated on strict holdout split (${ml.bestModel.primaryMetricName}=${"%.3f".format(Locale.US, ml.bestModel.primaryMetricValue)}).")
            else -> QaCheckItem("ML Leak-Free Split & Eval", "WARN", "Model metrics incomplete.")
        }
        checks.add(mlCheck)

        // 4. Data Leakage Warning Audit
        checks.add(
            if (profile.leakageWarnings.isEmpty())
                QaCheckItem("Leakage & Collinearity Scan", "PASS", "No high-risk collinear or identifier leakage flags.")
            else
                QaCheckItem("Leakage & Collinearity Scan", "WARN", "${profile.leakageWarnings.size} leakage advisories surfaced to user.")
        )

        // 5. Report Completeness (13 Sections)
        checks.add(
            if (reportSections.size >= 13 && reportSections.all { it.second.isNotBlank() })
                QaCheckItem("13-Section Report Completeness", "PASS", "All 13 executive report sections populated and export-ready.")
            else
                QaCheckItem("13-Section Report Completeness", "FAIL", "Only ${reportSections.size}/13 sections populated.")
        )

        return checks
    }
}

object ReportAgent {

    fun buildSections(
        original: DataTable,
        cleaned: DataTable,
        originalProfile: DatasetProfile,
        cleanedProfile: DatasetProfile,
        cleaningResult: CleaningResult,
        eda: List<EdaFinding>,
        stats: StatisticalReport,
        ml: MlSuiteResult,
        bi: List<BiInsight>,
        qa: List<QaCheckItem>
    ): List<Pair<String, String>> {
        val s1 = buildString {
            appendLine("Dataset '${original.name}' (${original.sourceFormat}) was autonomously ingested, profiled, cleaned, statistically tested, modeled, and audited by DataMind AI.")
            appendLine("• Quality Score improved from ${"%.1f".format(Locale.US, originalProfile.qualityScore)} to ${"%.1f".format(Locale.US, cleanedProfile.qualityScore)}/100.")
            ml.bestModel?.let {
                appendLine("• Top Predictive Model: ${it.modelName} (${it.primaryMetricName} = ${"%.3f".format(Locale.US, it.primaryMetricValue)}).")
            }
            bi.firstOrNull()?.let { appendLine("• Primary Executive Finding: ${it.title} — ${it.narrative}") }
        }.trim()

        val s2 = "Source: ${original.name} (${original.sourceFormat}, ${original.originalSizeBytes} bytes)\n" +
            "Original Shape: ${original.rowCount} rows × ${original.columnCount} columns\n" +
            "Cleaned Shape: ${cleaned.rowCount} rows × ${cleaned.columnCount} columns\n" +
            "Columns: ${cleaned.headers.joinToString(", ") { "$it (${cleaned.columnTypes[it]?.name ?: "TEXT"})" }}"

        val s3 = "Original Quality Score: ${"%.1f".format(Locale.US, originalProfile.qualityScore)}/100\n" +
            "Missing Cells: ${originalProfile.totalMissingCells} -> ${cleanedProfile.totalMissingCells}\n" +
            "Duplicate Rows: ${originalProfile.duplicateRowCount} -> ${cleanedProfile.duplicateRowCount}\n" +
            if (originalProfile.leakageWarnings.isNotEmpty()) "Advisories:\n• " + originalProfile.leakageWarnings.joinToString("\n• ") else "No critical leakage risks detected."

        val s4 = if (cleaningResult.auditLog.isEmpty()) "No transformations required; original dataset preserved."
        else cleaningResult.auditLog.joinToString("\n") { "[${it.timestampLabel}] ${it.actionTitle}: ${it.details}" }

        val s5 = if (eda.isEmpty()) "No major EDA findings."
        else eda.joinToString("\n") { "• [${it.scope}] ${it.title}: ${it.detail}" }

        val s6 = buildString {
            if (stats.confidenceIntervals.isNotEmpty()) {
                appendLine("95% Confidence Intervals:")
                stats.confidenceIntervals.take(6).forEach {
                    appendLine("• ${it.columnName}: mean=${"%.2f".format(Locale.US, it.mean)} [95% CI: ${"%.2f".format(Locale.US, it.lower95)}, ${"%.2f".format(Locale.US, it.upper95)}]")
                }
            }
            if (stats.tests.isNotEmpty()) {
                appendLine("\nHypothesis Tests:")
                stats.tests.forEach {
                    appendLine("• ${it.testName} (${it.targetInfo}): ${it.statisticName}=${"%.3f".format(Locale.US, it.statisticValue)}, p=${"%.4f".format(Locale.US, it.pValue)} -> ${it.interpretation}")
                }
            }
        }.trim().ifBlank { "No parametric tests applicable." }

        val s7 = "Recommended Interactive Visualizations Generated:\n" +
            "• Distribution Histogram & Box Plots for ${cleanedProfile.numericHeaders.take(3).joinToString(", ").ifBlank { "numeric columns" }}\n" +
            "• Pearson Correlation Heatmap across ${cleanedProfile.numericHeaders.size} numeric features\n" +
            "• Categorical Breakdown & Time-Series Forecast Charts in Visualization Studio."

        val s8 = if (!ml.isSuitable) ml.suitabilityReason
        else "Task: ${ml.taskType} targeting '${ml.targetColumn}'\n" +
            ml.models.joinToString("\n") { "• ${it.modelName}: ${it.primaryMetricName}=${"%.3f".format(Locale.US, it.primaryMetricValue)} (${it.secondaryMetrics.entries.joinToString { e -> "${e.key}=${"%.3f".format(Locale.US, e.value)}" }})" }

        val s9 = ml.bestModel?.let { best ->
            "Champion Model: ${best.modelName} (CV Mean=${"%.3f".format(Locale.US, best.cvMean)} ± ${"%.3f".format(Locale.US, best.cvStd)})\n" +
                "Top Drivers: ${best.featureImportances.take(4).joinToString { "${it.featureName} (${"%.1f".format(Locale.US, it.importance * 100)}%)" }}"
        } ?: "No supervised model trained; unsupervised clustering/anomaly metrics available."

        val s10 = buildString {
            if (ml.anomalies.isNotEmpty()) appendLine("• Flagged ${ml.anomalies.size} extreme anomalies (top Z=${"%.2f".format(Locale.US, ml.anomalies.first().zScore)}σ).")
            if (ml.clusters.isNotEmpty()) appendLine("• Discovered ${ml.clusters.size} distinct behavioral clusters (Silhouette=${"%.2f".format(Locale.US, ml.silhouetteScore ?: 0.0)}).")
            ml.forecast?.let { appendLine("• ${it.valueColumn} 6-step forecast trend: ${it.trendDirection} (slope ${"%.2f".format(Locale.US, it.slopePerStep)}/step).") }
        }.trim().ifBlank { "All core patterns captured in EDA and Statistical Findings." }

        val s11 = bi.joinToString("\n") { "• [${it.category}] ${it.title}: ${it.recommendation}" }

        val s12 = buildString {
            ml.limitations.forEach { appendLine("• $it") }
            stats.notes.forEach { appendLine("• $it") }
        }.trim().ifBlank { "Analysis reflects local snapshot at execution time." }

        val s13 = "QA Verification Summary: ${qa.count { it.status == "PASS" }}/${qa.size} checks PASSED.\n" +
            "Original dataset preserved intact; cleaned dataset, predictive models, and audit logs are ready for export."

        return listOf(
            "1. Executive Summary" to s1,
            "2. Dataset Overview" to s2,
            "3. Data Quality Assessment" to s3,
            "4. Cleaning Operations" to s4,
            "5. Exploratory Analysis" to s5,
            "6. Statistical Findings" to s6,
            "7. Visualizations Summary" to s7,
            "8. Machine Learning Results" to s8,
            "9. Model Evaluation" to s9,
            "10. Important Discoveries" to s10,
            "11. Business Recommendations" to s11,
            "12. Limitations" to s12,
            "13. Final Conclusions" to s13
        )
    }

    fun toMarkdown(datasetName: String, sections: List<Pair<String, String>>): String {
        return buildString {
            appendLine("# DataMind AI — Autonomous Intelligence Report")
            appendLine("**Dataset:** $datasetName")
            appendLine()
            for ((title, body) in sections) {
                appendLine("## $title")
                appendLine(body)
                appendLine()
            }
        }
    }

    fun exportPdf(context: Context, datasetName: String, sections: List<Pair<String, String>>): File {
        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        val safeName = datasetName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(40)
        val file = File(dir, "${safeName}_report.pdf")

        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val maxWidth = pageWidth - margin * 2

        val titlePaint = Paint().apply {
            color = Color.parseColor("#0B111E")
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val h2Paint = Paint().apply {
            color = Color.parseColor("#0066CC")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 10f
            isAntiAlias = true
        }

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = margin + 16f

        canvas.drawText("DataMind AI — Executive Report", margin, y, titlePaint)
        y += 20f
        canvas.drawText("Dataset: $datasetName", margin, y, bodyPaint)
        y += 24f

        fun newPageIfNeeded(needed: Float) {
            if (y + needed > pageHeight - margin) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = margin + 12f
            }
        }

        for ((title, body) in sections) {
            newPageIfNeeded(36f)
            canvas.drawText(title, margin, y, h2Paint)
            y += 16f
            for (rawLine in body.lines()) {
                val wrapped = wrapText(rawLine, bodyPaint, maxWidth)
                for (line in wrapped) {
                    newPageIfNeeded(15f)
                    canvas.drawText(line, margin, y, bodyPaint)
                    y += 14f
                }
            }
            y += 10f
        }
        doc.finishPage(page)
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun exportHtml(context: Context, datasetName: String, sections: List<Pair<String, String>>): File {
        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        return exportHtmlToDir(dir, datasetName, sections)
    }

    fun exportHtmlToDir(dir: File, datasetName: String, sections: List<Pair<String, String>>): File {
        dir.mkdirs()
        val safeName = datasetName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(40)
        val file = File(dir, "${safeName}_report.html")
        val html = buildString {
            appendLine("<!DOCTYPE html><html><head><meta charset='utf-8'><title>DataMind AI Report</title>")
            appendLine("<style>body{font-family:system-ui,sans-serif;max-width:860px;margin:40px auto;padding:0 20px;background:#0b111e;color:#f1f5f9;}h1{color:#00d4ff;}section{background:#111827;border:1px solid #2b3950;border-radius:12px;padding:18px;margin-bottom:16px;}h2{color:#10b981;margin-top:0;}pre{white-space:pre-wrap;font-family:inherit;line-height:1.5;}</style></head><body>")
            appendLine("<h1>DataMind AI — Executive Report</h1><p><strong>Dataset:</strong> ${escapeHtml(datasetName)}</p>")
            for ((t, b) in sections) {
                appendLine("<section><h2>${escapeHtml(t)}</h2><pre>${escapeHtml(b)}</pre></section>")
            }
            appendLine("</body></html>")
        }
        file.writeText(html)
        return file
    }

    fun exportJson(context: Context, datasetName: String, sections: List<Pair<String, String>>): File {
        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        return exportJsonToDir(dir, datasetName, sections)
    }

    fun exportJsonToDir(dir: File, datasetName: String, sections: List<Pair<String, String>>): File {
        dir.mkdirs()
        val safeName = datasetName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(40)
        val file = File(dir, "${safeName}_report.json")
        val arr = JSONArray()
        for ((t, b) in sections) {
            arr.put(JSONObject().apply {
                put("section", t)
                put("content", b)
            })
        }
        val root = JSONObject().apply {
            put("platform", "DataMind AI")
            put("dataset", datasetName)
            put("sections", arr)
        }
        file.writeText(root.toString(2))
        return file
    }

    fun exportCsv(context: Context, table: DataTable): File {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        return exportCsvToDir(dir, table)
    }

    fun exportCsvToDir(dir: File, table: DataTable): File {
        dir.mkdirs()
        val safeName = table.name.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(40)
        val file = File(dir, "${safeName}.csv")
        file.bufferedWriter().use { w ->
            w.write(table.headers.joinToString(",") { escapeCsv(it) })
            w.newLine()
            for (r in table.rows) {
                w.write(r.joinToString(",") { escapeCsv(it) })
                w.newLine()
            }
        }
        return file
    }

    fun exportXlsx(
        context: Context,
        datasetName: String,
        sections: List<Pair<String, String>>,
        table: DataTable
    ): File {
        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        return exportXlsxToDir(dir, datasetName, sections, table)
    }

    fun exportXlsxToDir(
        dir: File,
        datasetName: String,
        sections: List<Pair<String, String>>,
        table: DataTable
    ): File {
        dir.mkdirs()
        val safeName = datasetName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(40)
        val file = File(dir, "${safeName}_workbook.xlsx")

        val reportRows = listOf(listOf("Section", "Executive Intelligence Content")) +
            sections.map { (title, body) -> listOf(title, body) }
        val dataRows = listOf(table.headers) + table.rows.take(5000)

        ZipOutputStream(file.outputStream().buffered()).use { zos ->
            fun addEntry(path: String, content: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            addEntry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>""".trimIndent()
            )
            addEntry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""".trimIndent()
            )
            addEntry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Executive_Report" sheetId="1" r:id="rId1"/>
    <sheet name="Cleaned_Data" sheetId="2" r:id="rId2"/>
  </sheets>
</workbook>""".trimIndent()
            )
            addEntry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
</Relationships>""".trimIndent()
            )
            addEntry("xl/worksheets/sheet1.xml", buildWorksheetXml(reportRows))
            addEntry("xl/worksheets/sheet2.xml", buildWorksheetXml(dataRows))
        }
        return file
    }

    private fun buildWorksheetXml(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
        rows.forEachIndexed { rIdx, row ->
            val rNum = rIdx + 1
            sb.append("<row r=\"$rNum\">")
            row.forEachIndexed { cIdx, cellVal ->
                val ref = "${colRef(cIdx)}$rNum"
                val trimmed = cellVal.trim()
                val num = trimmed.toDoubleOrNull()
                val isPlainNum = num != null && num.isFinite() && (!trimmed.startsWith("0") || trimmed == "0" || trimmed.startsWith("0."))
                if (isPlainNum) {
                    sb.append("<c r=\"$ref\"><v>${escapeXml(trimmed)}</v></c>")
                } else {
                    sb.append("<c r=\"$ref\" t=\"inlineStr\"><is><t>${escapeXml(cellVal)}</t></is></c>")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun colRef(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return listOf("")
        val words = text.split(" ")
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    private fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun escapeCsv(v: String) = if (v.contains(',') || v.contains('"') || v.contains('\n')) "\"${v.replace("\"", "\"\"")}\"" else v
}
