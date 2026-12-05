package com.example.engine

import kotlin.math.roundToInt
import kotlin.random.Random

data class BuiltinDatasetMeta(
    val id: String,
    val name: String,
    val description: String,
    val format: String,
    val csvContent: String
)

object SampleDatasets {
    val all: List<BuiltinDatasetMeta> by lazy {
        listOf(
            BuiltinDatasetMeta(
                id = "builtin_ecommerce_rev",
                name = "Global E-Commerce Revenue & Churn",
                description = "120 transactions across 4 regions with marketing spend, discounts, revenue, and churn labels (includes nulls, whitespace & duplicates for cleaning).",
                format = "BUILTIN",
                csvContent = buildEcommerceCsv()
            ),
            BuiltinDatasetMeta(
                id = "builtin_cloud_sla",
                name = "Cloud Cluster Telemetry & SLA",
                description = "100 time-indexed cluster telemetry intervals tracking CPU, memory, RPS, latency spikes, and SLA breaches.",
                format = "BUILTIN",
                csvContent = buildCloudTelemetryCsv()
            ),
            BuiltinDatasetMeta(
                id = "builtin_clinical_dx",
                name = "Clinical Risk & Readmission Cohort",
                description = "90 anonymized clinical visits tracking age, BMI, blood pressure, glucose, department, and 30-day readmission.",
                format = "BUILTIN",
                csvContent = buildClinicalCsv()
            )
        )
    }

    private fun buildEcommerceCsv(): String {
        val rng = Random(42)
        val regions = listOf("North America", "Europe", "APAC", "LATAM")
        val segments = listOf("Enterprise", "Mid-Market", "SMB")
        val sb = StringBuilder()
        sb.appendLine("order_id,order_date,region,segment,marketing_spend,discount_pct,units,revenue,churned")
        var duplicateRow = ""
        for (i in 1..118) {
            val day = ((i - 1) % 28) + 1
            val month = ((i - 1) / 28) + 1
            val date = if (i % 19 == 0) {
                "2026/${month.toString().padStart(2, '0')}/${day.toString().padStart(2, '0')}"
            } else {
                "2026-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
            }
            val region = when {
                i % 17 == 0 -> " north america "
                i % 23 == 0 -> "europe"
                else -> regions[i % regions.size]
            }
            val segment = segments[i % segments.size]
            val baseSpend = when (segment) {
                "Enterprise" -> 1800.0 + rng.nextDouble() * 1400.0
                "Mid-Market" -> 900.0 + rng.nextDouble() * 700.0
                else -> 300.0 + rng.nextDouble() * 450.0
            }
            val spendStr = if (i % 15 == 0) "" else ((baseSpend * 10.0).roundToInt() / 10.0).toString()
            val discount = (rng.nextInt(0, 26)).toDouble()
            val units = ((baseSpend / 95.0) + rng.nextInt(2, 12)).toInt()
            var revenue = baseSpend * 2.65 + units * 42.0 - discount * 35.0 + rng.nextDouble(-180.0, 220.0)
            if (i == 47 || i == 93) revenue *= 3.4 // realistic high-value anomaly
            val revRounded = ((revenue * 100.0).roundToInt() / 100.0)
            val churnProb = if (discount > 18.0 || baseSpend < 600.0) 0.72 else 0.16
            val churned = if (rng.nextDouble() < churnProb) "Yes" else "No"
            val row = "ORD-${1000 + i},$date,$region,$segment,$spendStr,$discount,$units,$revRounded,$churned"
            sb.appendLine(row)
            if (i == 12 || i == 54) duplicateRow = row
        }
        // Add 2 exact duplicates so Deduplication Agent detects & cleans them
        sb.appendLine(duplicateRow)
        sb.appendLine(duplicateRow)
        return sb.toString()
    }

    private fun buildCloudTelemetryCsv(): String {
        val rng = Random(108)
        val clusters = listOf("us-east-1a", "eu-central-1b", "ap-south-1c")
        val sb = StringBuilder()
        sb.appendLine("interval_date,cluster,cpu_pct,memory_pct,requests_sec,error_rate,latency_ms,sla_breach")
        for (i in 1..100) {
            val month = ((i - 1) / 28) + 1
            val day = ((i - 1) % 28) + 1
            val date = "2026-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
            val cluster = clusters[i % clusters.size]
            val trend = i * 0.22
            val cpu = (36.0 + trend + rng.nextDouble(-8.0, 14.0)).coerceIn(12.0, 99.0)
            val mem = (42.0 + cpu * 0.42 + rng.nextDouble(-6.0, 8.0)).coerceIn(18.0, 98.0)
            val rps = (420 + cpu * 14.0 + rng.nextDouble(-80.0, 120.0)).roundToInt()
            val spike = (i == 38 || i == 77)
            val latency = (18.0 + cpu * 1.45 + (if (spike) 195.0 else 0.0) + rng.nextDouble(-5.0, 12.0))
            val errRate = ((0.08 + (cpu - 35.0).coerceAtLeast(0.0) * 0.03 + (if (spike) 3.4 else 0.0)) * 100.0).roundToInt() / 100.0
            val breach = if (latency > 125.0 || errRate > 1.5) "Breach" else "Healthy"
            val cpuStr = if (i % 20 == 0) "" else ((cpu * 10.0).roundToInt() / 10.0).toString()
            val memRounded = (mem * 10.0).roundToInt() / 10.0
            val latRounded = (latency * 10.0).roundToInt() / 10.0
            sb.appendLine("$date,$cluster,$cpuStr,$memRounded,$rps,$errRate,$latRounded,$breach")
        }
        return sb.toString()
    }

    private fun buildClinicalCsv(): String {
        val rng = Random(314)
        val depts = listOf("Cardiology", "Endocrinology", "General Med", "Pulmonology")
        val sb = StringBuilder()
        sb.appendLine("patient_id,visit_date,department,age,bmi,systolic_bp,glucose_mg,readmitted")
        for (i in 1..90) {
            val month = ((i - 1) / 28) + 1
            val day = ((i - 1) % 28) + 1
            val date = "2026-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
            val dept = depts[i % depts.size]
            val age = rng.nextInt(26, 84)
            val bmi = ((19.5 + rng.nextDouble() * 17.0) * 10.0).roundToInt() / 10.0
            val sbp = (104 + age * 0.48 + (bmi - 24.0) * 1.2 + rng.nextDouble(-10.0, 14.0)).roundToInt()
            val glucose = (84 + (bmi - 22.0) * 3.1 + (if (dept == "Endocrinology") 38.0 else 0.0) + rng.nextDouble(-12.0, 26.0)).roundToInt()
            val riskScore = (age > 62).compareTo(false) + (sbp > 142).compareTo(false) + (glucose > 148).compareTo(false)
            val readmitted = if (riskScore >= 2 || (riskScore == 1 && rng.nextDouble() < 0.35)) "Yes" else "No"
            val bmiStr = if (i % 18 == 0) "" else bmi.toString()
            sb.appendLine("PT-${500 + i},$date,$dept,$age,$bmiStr,$sbp,$glucose,$readmitted")
        }
        return sb.toString()
    }
}
