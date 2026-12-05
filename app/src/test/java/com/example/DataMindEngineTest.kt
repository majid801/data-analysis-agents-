package com.example

import com.example.domain.model.AgentExecutionStatus
import com.example.domain.model.ColumnType
import com.example.domain.model.MlTaskType
import com.example.domain.model.PipelineStep
import com.example.domain.model.PipelineStepType
import com.example.domain.model.SystemResourceInfo
import com.example.engine.ChatEngine
import com.example.engine.OrchestratorEngine
import com.example.engine.SampleDatasets
import com.example.engine.agents.CleaningAgent
import com.example.engine.agents.EngineeringAgent
import com.example.engine.agents.IngestionAgent
import com.example.engine.agents.MlAgent
import com.example.engine.agents.ProfilingAgent
import com.example.engine.agents.ReportAgent
import com.example.engine.agents.StatisticsAgent
import com.example.engine.agents.VisualizationAgent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DataMindEngineTest {

    private val testResources = SystemResourceInfo(
        totalRamMb = 8192L,
        availableRamMb = 4096L,
        cpuCores = 8,
        activeMode = "LIGHTWEIGHT_8GB",
        chunkSize = 2000,
        maxMlRows = 2000
    )

    @Test
    fun `01_ingestion handles csv, tsv, txt, and duplicate column headers`() {
        val tsv = "id\tamount\tactive\tcreated_at\n1\t42.5\ttrue\t2026-01-01\n2\t19.0\tfalse\t2026-01-02\n"
        val tsvTable = IngestionAgent.ingestText("t1", "TSV Test", tsv, "TSV")
        assertEquals("TSV", tsvTable.sourceFormat)
        assertEquals(2, tsvTable.rowCount)
        assertEquals(ColumnType.NUMERIC_FLOAT, tsvTable.columnTypes["amount"])
        assertEquals(ColumnType.BOOLEAN, tsvTable.columnTypes["active"])
        assertEquals(ColumnType.DATETIME, tsvTable.columnTypes["created_at"])

        val txtPipe = "region|revenue|revenue\nNorth|120.5|10\nSouth|85.0|5\n"
        val txtTable = IngestionAgent.ingestText("x1", "Pipe TXT", txtPipe, "TXT")
        assertEquals(listOf("region", "revenue", "revenue_1"), txtTable.headers)
        assertEquals(2, txtTable.rowCount)

        val csv = "city,score\n\"New York, NY\",95\nBerlin,88\n"
        val csvTable = IngestionAgent.ingestText("c1", "Quoted CSV", csv, "CSV")
        assertEquals(2, csvTable.rowCount)
        assertEquals("New York, NY", csvTable.rows[0][0])
    }

    @Test
    fun `02_ingestion handles nested json and multi-line jsonl records`() {
        val nestedJson = """
            [
              {"id": 1, "customer": {"tier": "VIP", "city": "Austin"}, "spend": 450.25},
              {"id": 2, "customer": {"tier": "Std", "city": "Denver"}, "spend": 120.0}
            ]
        """.trimIndent()
        val jsonTable = IngestionAgent.ingestStream(
            datasetId = "j1",
            name = "Nested JSON",
            inputStream = ByteArrayInputStream(nestedJson.toByteArray(Charsets.UTF_8)),
            byteSize = nestedJson.length.toLong(),
            fileName = "orders.json"
        )
        assertEquals("JSON", jsonTable.sourceFormat)
        assertTrue("customer.tier" in jsonTable.headers)
        assertTrue("customer.city" in jsonTable.headers)
        assertEquals("VIP", jsonTable.rows[0][jsonTable.headers.indexOf("customer.tier")])

        val jsonl = """
            {"sku":"A1","qty":3,"meta":{"zone":"EU"}}
            {"sku":"B2","qty":7,"meta":{"zone":"US"}}
        """.trimIndent()
        val jsonlTable = IngestionAgent.ingestStream(
            datasetId = "jl1",
            name = "JSONL Stream",
            inputStream = ByteArrayInputStream(jsonl.toByteArray(Charsets.UTF_8)),
            byteSize = jsonl.length.toLong(),
            fileName = "events.jsonl"
        )
        assertEquals("JSONL", jsonlTable.sourceFormat)
        assertEquals(2, jsonlTable.rowCount)
        assertTrue("meta.zone" in jsonlTable.headers)
    }

    @Test
    fun `03_ingestion handles utf8 bom and xlsx archive streams`() {
        // UTF-8 BOM
        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "name,val\nAlpha,10\nBeta,20\n".toByteArray(Charsets.UTF_8)
        val bomTable = IngestionAgent.ingestStream(
            "b1", "BOM CSV", ByteArrayInputStream(bomBytes), bomBytes.size.toLong(), "bom.csv"
        )
        assertEquals("name", bomTable.headers.first())
        assertEquals(2, bomTable.rowCount)

        // Programmatic XLSX zip with sharedStrings + sheet1 sparse refs
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?>
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="4" uniqueCount="4">
                  <si><t>segment</t></si>
                  <si><t>revenue</t></si>
                  <si><t>Enterprise</t></si>
                  <si><t>SMB</t></si>
                </sst>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
                    <row r="2"><c r="A2" t="s"><v>2</v></c><c r="B2"><v>1450.5</v></c></row>
                    <row r="3"><c r="A3" t="s"><v>3</v></c><c r="B3"><v>320.0</v></c></row>
                  </sheetData>
                </worksheet>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
        }
        val xlsxBytes = baos.toByteArray()
        val xlsxTable = IngestionAgent.ingestStream(
            "x_in", "Excel Workbook", ByteArrayInputStream(xlsxBytes), xlsxBytes.size.toLong(), "sales.xlsx"
        )
        assertEquals("XLSX", xlsxTable.sourceFormat)
        assertEquals(listOf("segment", "revenue"), xlsxTable.headers)
        assertEquals(2, xlsxTable.rowCount)
        assertEquals("Enterprise", xlsxTable.rows[0][0])
        assertEquals("1450.5", xlsxTable.rows[0][1])
    }

    @Test
    fun `04_ingestion rejects empty malformed csv json legacy xls and binary pdf uploads`() {
        // Empty
        try {
            IngestionAgent.ingestText("e1", "Empty", "   \n  ", "CSV")
            fail("Expected empty text failure")
        } catch (_: IllegalArgumentException) {}

        // Malformed CSV (unclosed quote)
        try {
            IngestionAgent.ingestText("m1", "Bad CSV", "a,b\n\"unclosed,2\n", "CSV")
            fail("Expected unclosed quote failure")
        } catch (_: IllegalArgumentException) {}

        // Malformed JSON
        try {
            IngestionAgent.ingestText("m2", "Bad JSON", "[{\"a\": 1, ", "JSON")
            fail("Expected malformed JSON failure")
        } catch (_: IllegalArgumentException) {}

        // Legacy binary .xls header
        val xlsHeader = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte())
        try {
            IngestionAgent.ingestStream("x_old", "Old XLS", ByteArrayInputStream(xlsHeader), xlsHeader.size.toLong(), "legacy.xls")
            fail("Expected legacy .xls rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message?.contains(".xls") == true)
        }

        // PDF binary header disguised with .csv extension
        val pdfBytes = "%PDF-1.7\n...".toByteArray(Charsets.US_ASCII)
        try {
            IngestionAgent.ingestStream("pdf1", "Fake CSV", ByteArrayInputStream(pdfBytes), pdfBytes.size.toLong(), "fake.csv")
            fail("Expected non-tabular binary rejection")
        } catch (_: IllegalArgumentException) {}
    }

    @Test
    fun `05_profiling and cleaning preserve original dataset and boost quality score`() {
        val sample = SampleDatasets.all.first()
        val original = IngestionAgent.ingestText(sample.id, sample.name, sample.csvContent, "CSV")
        val origProfile = ProfilingAgent.profile(original)

        assertTrue(origProfile.totalMissingCells > 0)
        assertTrue(origProfile.duplicateRowCount > 0)

        val proposed = CleaningAgent.proposeActions(original, origProfile)
        assertTrue(proposed.isNotEmpty())

        val result = CleaningAgent.applyCleaning(original, origProfile, proposed)
        assertFalse(original.isCleanedVersion)
        assertTrue(result.cleanedTable.isCleanedVersion)
        assertTrue(result.cleanedTable.rowCount < original.rowCount)
        assertTrue(result.qualityScoreAfter > result.qualityScoreBefore)
        assertTrue(result.auditLog.isNotEmpty())
    }

    @Test
    fun `06_engineering pipeline transforms dataset and produces lineage`() {
        val sample = SampleDatasets.all.first()
        val table = IngestionAgent.ingestText(sample.id, sample.name, sample.csvContent, "CSV")
        val steps = EngineeringAgent.defaultSteps(table) + PipelineStep(
            id = "custom_norm",
            type = PipelineStepType.NORMALIZE_MINMAX,
            column = "revenue",
            enabled = true
        )
        val exec = EngineeringAgent.executePipeline(table, steps)
        assertTrue(exec.success)
        assertTrue("revenue_minmax" in exec.outputTable.headers)
        assertTrue(exec.lineageNodes.size >= 4)
        assertTrue(exec.logs.isNotEmpty())
    }

    @Test
    fun `07_statistics and ml agents run regression classification clustering forecasting and suitability guard`() {
        val sample = SampleDatasets.all.first()
        val raw = IngestionAgent.ingestText(sample.id, sample.name, sample.csvContent, "CSV")
        val prof = ProfilingAgent.profile(raw)
        val cleaned = CleaningAgent.applyCleaning(raw, prof, CleaningAgent.proposeActions(raw, prof)).cleanedTable
        val cleanProf = ProfilingAgent.profile(cleaned)

        val stats = StatisticsAgent.analyze(cleaned, cleanProf)
        assertTrue(stats.confidenceIntervals.isNotEmpty())
        assertTrue(stats.tests.isNotEmpty())
        assertTrue(stats.regressions.isNotEmpty())

        val classSuite = MlAgent.runSuite(cleaned, cleanProf, requestedTarget = "churned")
        assertTrue(classSuite.isSuitable)
        assertEquals(MlTaskType.CLASSIFICATION, classSuite.taskType)
        assertEquals(4, classSuite.models.size)
        assertNotNull(classSuite.bestModel)
        assertTrue(classSuite.clusters.isNotEmpty())
        assertNotNull(classSuite.forecast)
        assertTrue(classSuite.anomalies.isNotEmpty())

        val regSuite = MlAgent.runSuite(cleaned, cleanProf, requestedTarget = "revenue")
        assertTrue(regSuite.isSuitable)
        assertEquals(MlTaskType.REGRESSION, regSuite.taskType)
        val ridge = regSuite.models.first { it.weights.isNotEmpty() }
        val prediction = MlAgent.predictSingle(ridge, ridge.featureMeans.toList())
        assertFalse(prediction.startsWith("N/A"))

        // Suitability guard on tiny 4-row table
        val tiny = IngestionAgent.ingestText("tiny", "Tiny", "a,b\n1,2\n3,4\n5,6\n7,8\n", "CSV")
        val tinyProf = ProfilingAgent.profile(tiny)
        val tinyMl = MlAgent.runSuite(tiny, tinyProf)
        assertFalse(tinyMl.isSuitable)
        assertEquals(MlTaskType.UNSUITABLE, tinyMl.taskType)
    }

    @Test
    fun `08_full parallel 12-agent orchestrator, visualization plan, chat coverage, and xlsx export`() = runBlocking {
        val sample = SampleDatasets.all[0]
        val table = IngestionAgent.ingestText(sample.id, sample.name, sample.csvContent, "CSV")
        val orchestrator = OrchestratorEngine()
        val bundle = orchestrator.runAutonomousWorkflow(table, testResources)

        assertEquals(12, orchestrator.state.value.agentStates.size)
        assertTrue(orchestrator.state.value.agentStates.all { it.status == AgentExecutionStatus.COMPLETED })
        assertNotNull(bundle.pipelineResult)
        assertTrue(bundle.visualizationPlan.size >= 5)
        assertEquals(13, bundle.reportSections.size)
        assertTrue(bundle.qaChecks.all { it.status != "FAIL" })
        assertTrue(bundle.reportMarkdown.contains("Executive Summary"))

        // Visualization insight check
        val chartInsight = VisualizationAgent.explainChart("BAR", "region", "revenue", bundle.cleanedTable, bundle.cleanedProfile)
        assertTrue(chartInsight.contains("revenue"))

        // Phase 6 ChatEngine full intent coverage
        val schemaQ = ChatEngine.computeGroundTruth("What is inside this dataset?", bundle.cleanedTable, bundle)
        assertEquals("SCHEMA_INSPECT(${bundle.cleanedTable.name})", schemaQ.opDescription)

        val cleanQ = ChatEngine.computeGroundTruth("Should I clean anything or check missing values?", bundle.cleanedTable, bundle)
        assertTrue(cleanQ.opDescription.startsWith("CLEANING_AUDIT"))

        val impQ = ChatEngine.computeGroundTruth("Which columns are most important?", bundle.cleanedTable, bundle)
        assertTrue(impQ.opDescription.startsWith("FEATURE_RANK"))

        val vizQ = ChatEngine.computeGroundTruth("Create visualizations for this dataset", bundle.cleanedTable, bundle)
        assertTrue(vizQ.opDescription.startsWith("CHART_PLAN"))

        val repQ = ChatEngine.computeGroundTruth("Generate an executive sales report", bundle.cleanedTable, bundle)
        assertTrue(repQ.opDescription.startsWith("EXECUTIVE_REPORT"))

        val anomQ = ChatEngine.computeGroundTruth("Identify unusual transactions or anomalies", bundle.cleanedTable, bundle)
        assertTrue(anomQ.opDescription.startsWith("ANOMALY_SCAN"))

        val corrQ = ChatEngine.computeGroundTruth("Explain correlations in the data", bundle.cleanedTable, bundle)
        assertTrue(corrQ.opDescription.startsWith("PEARSON_MATRIX"))

        val trendQ = ChatEngine.computeGroundTruth("Forecast future revenue trend", bundle.cleanedTable, bundle)
        assertTrue(trendQ.opDescription.startsWith("TREND_FORECAST"))

        val mlQ = ChatEngine.computeGroundTruth("Build a machine learning prediction model", bundle.cleanedTable, bundle)
        assertTrue(mlQ.opDescription.startsWith("ML_BENCHMARK"))

        val catQ = ChatEngine.computeGroundTruth("Compare revenue across categories", bundle.cleanedTable, bundle)
        assertTrue(catQ.opDescription.startsWith("GROUP_AGG"))

        val sqlQ = ChatEngine.computeGroundTruth("SELECT region, avg(revenue) WHERE churned = No GROUP BY region LIMIT 5", bundle.cleanedTable, bundle)
        assertTrue(sqlQ.opDescription.startsWith("SQL_READONLY"))
        assertTrue(sqlQ.deterministicAnswer.contains("count="))

        // Real XLSX workbook export & round-trip parse verification
        val tempDir = Files.createTempDirectory("datamind_exports").toFile()
        try {
            val xlsxFile = ReportAgent.exportXlsxToDir(tempDir, bundle.datasetName, bundle.reportSections, bundle.cleanedTable)
            assertTrue(xlsxFile.exists() && xlsxFile.length() > 500)
            val reParsed = xlsxFile.inputStream().use { ins ->
                IngestionAgent.ingestStream("re_xlsx", "ReParsed", ins, xlsxFile.length(), xlsxFile.name)
            }
            assertEquals("XLSX", reParsed.sourceFormat)
            assertEquals(13, reParsed.rowCount) // 13 report sections in sheet1
            val csvFile = ReportAgent.exportCsvToDir(tempDir, bundle.cleanedTable)
            assertTrue(csvFile.exists() && csvFile.length() > 100)
            val htmlFile = ReportAgent.exportHtmlToDir(tempDir, bundle.datasetName, bundle.reportSections)
            assertTrue(htmlFile.readText().contains("13. Final Conclusions"))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
