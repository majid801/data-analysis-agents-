package com.example.data.firebase

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Analyst",
    val email: String? = null,
    val photoUrl: String? = null,
    val preferredTheme: String = "DARK",
    val resourceMode: String = "AUTO",
    val aiNarratorEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DatasetRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val sourceFormat: String = "CSV",
    val rowCount: Long = 0L,
    val columnCount: Long = 0L,
    val originalSizeBytes: Long = 0L,
    val qualityScore: Double = 0.0,
    val cleaningApplied: Boolean = false,
    val columnsSummary: String = "[]",
    val sampleRowsJson: String = "[]",
    val cleanedSummary: String? = null,
    val cleanedRowCount: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PipelineRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String = "",
    val datasetId: String = "",
    val stepsJson: String = "[]",
    val status: String = "IDLE",
    val lastRunRowCount: Long = 0L,
    val lineageSummary: String = "",
    val runCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AnalysisRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val datasetId: String = "",
    val datasetName: String = "",
    val status: String = "COMPLETED",
    val qualityScore: Double = 0.0,
    val bestModelName: String = "",
    val bestModelMetric: String = "",
    val executiveSummary: String = "",
    val reportMarkdown: String = "",
    val agentStatusesJson: String = "[]",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessageRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val datasetId: String = "",
    val role: String = "USER",
    val content: String = "",
    val computationSummary: String? = null,
    val sqlOrOp: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)
