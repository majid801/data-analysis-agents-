package com.example.data.firebase

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class DataMindRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun <T> handleStreamError(
        flow: Flow<T>,
        operationType: OperationType,
        path: String,
        uid: String
    ): Flow<T> = flow.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    // --- User Profile ---
    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val path = "users/$uid"
        emitAll(
            handleStreamError(
                db.collection("users").document(uid)
                    .snapshots()
                    .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) },
                OperationType.GET,
                path,
                uid
            )
        )
    }

    suspend fun ensureUserProfile(
        displayName: String,
        email: String?,
        photoUrl: String?
    ): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val snap = docRef.get().await()
            val cleanName = displayName.ifBlank { "Analyst" }.take(120)
            if (!snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to cleanName,
                    "email" to email?.take(200),
                    "photoUrl" to photoUrl?.take(500),
                    "preferredTheme" to "DARK",
                    "resourceMode" to "AUTO",
                    "aiNarratorEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateUserSettings(
        preferredTheme: String,
        resourceMode: String,
        aiNarratorEnabled: Boolean
    ): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            require(preferredTheme in listOf("SYSTEM", "DARK", "LIGHT")) { "Invalid theme" }
            require(resourceMode in listOf("AUTO", "LIGHTWEIGHT_8GB", "OPTIMIZED_16GB")) { "Invalid resourceMode" }
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "preferredTheme" to preferredTheme,
                    "resourceMode" to resourceMode,
                    "aiNarratorEnabled" to aiNarratorEnabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- Datasets ---
    fun observeDatasets(userId: String): Flow<List<DatasetRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val path = "users/$uid/datasets"
        emitAll(
            handleStreamError(
                db.collection("users").document(uid).collection("datasets")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(DatasetRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    },
                OperationType.LIST,
                path,
                uid
            )
        )
    }

    suspend fun saveDataset(datasetId: String, record: DatasetRecord): Result<Unit> {
        var docPath = "users/unauthenticated/datasets/$datasetId"
        return try {
            val uid = requireUserId()
            require(datasetId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) { "Invalid datasetId" }
            val docRef = db.collection("users").document(uid).collection("datasets").document(datasetId)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "name" to record.name.ifBlank { "Dataset" }.take(150),
                    "sourceFormat" to record.sourceFormat.takeIf { it in listOf("CSV", "TSV", "JSON", "JSONL", "XLSX", "TXT", "BUILTIN") }.orEmpty().ifBlank { "CSV" },
                    "rowCount" to record.rowCount.coerceAtLeast(0L),
                    "columnCount" to record.columnCount.coerceAtLeast(0L),
                    "originalSizeBytes" to record.originalSizeBytes.coerceAtLeast(0L),
                    "qualityScore" to record.qualityScore.coerceIn(0.0, 100.0),
                    "cleaningApplied" to record.cleaningApplied,
                    "columnsSummary" to record.columnsSummary.take(19500),
                    "sampleRowsJson" to record.sampleRowsJson.take(49000),
                    "cleanedSummary" to record.cleanedSummary?.take(19500),
                    "cleanedRowCount" to record.cleanedRowCount?.coerceAtLeast(0L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else {
                val updates = mutableMapOf<String, Any>(
                    "name" to record.name.ifBlank { "Dataset" }.take(150),
                    "rowCount" to record.rowCount.coerceAtLeast(0L),
                    "columnCount" to record.columnCount.coerceAtLeast(0L),
                    "qualityScore" to record.qualityScore.coerceIn(0.0, 100.0),
                    "cleaningApplied" to record.cleaningApplied,
                    "columnsSummary" to record.columnsSummary.take(19500),
                    "sampleRowsJson" to record.sampleRowsJson.take(49000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                record.cleanedSummary?.let { updates["cleanedSummary"] = it.take(19500) }
                record.cleanedRowCount?.let { updates["cleanedRowCount"] = it.coerceAtLeast(0L) }
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteDataset(datasetId: String): Result<Unit> {
        var docPath = "users/unauthenticated/datasets/$datasetId"
        return try {
            val uid = requireUserId()
            require(datasetId.isNotBlank()) { "Dataset ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("datasets").document(datasetId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Pipelines ---
    fun observePipelines(userId: String): Flow<List<PipelineRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val path = "users/$uid/pipelines"
        emitAll(
            handleStreamError(
                db.collection("users").document(uid).collection("pipelines")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(PipelineRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    },
                OperationType.LIST,
                path,
                uid
            )
        )
    }

    suspend fun savePipeline(pipelineId: String, record: PipelineRecord): Result<Unit> {
        var docPath = "users/unauthenticated/pipelines/$pipelineId"
        return try {
            val uid = requireUserId()
            require(pipelineId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) { "Invalid pipelineId" }
            val docRef = db.collection("users").document(uid).collection("pipelines").document(pipelineId)
            docPath = docRef.path
            val existing = docRef.get().await()
            val safeStatus = record.status.takeIf { it in listOf("IDLE", "RUNNING", "COMPLETED", "FAILED") } ?: "IDLE"
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "name" to record.name.ifBlank { "ETL Pipeline" }.take(150),
                    "description" to record.description.take(500),
                    "datasetId" to record.datasetId.ifBlank { "default" }.take(128),
                    "stepsJson" to record.stepsJson.take(29500),
                    "status" to safeStatus,
                    "lastRunRowCount" to record.lastRunRowCount.coerceAtLeast(0L),
                    "lineageSummary" to record.lineageSummary.take(4900),
                    "runCount" to record.runCount.coerceAtLeast(0L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "name" to record.name.ifBlank { "ETL Pipeline" }.take(150),
                        "description" to record.description.take(500),
                        "datasetId" to record.datasetId.ifBlank { "default" }.take(128),
                        "stepsJson" to record.stepsJson.take(29500),
                        "status" to safeStatus,
                        "lastRunRowCount" to record.lastRunRowCount.coerceAtLeast(0L),
                        "lineageSummary" to record.lineageSummary.take(4900),
                        "runCount" to record.runCount.coerceAtLeast(0L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePipeline(pipelineId: String): Result<Unit> {
        var docPath = "users/unauthenticated/pipelines/$pipelineId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("pipelines").document(pipelineId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Analyses ---
    fun observeAnalyses(userId: String): Flow<List<AnalysisRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val path = "users/$uid/analyses"
        emitAll(
            handleStreamError(
                db.collection("users").document(uid).collection("analyses")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(AnalysisRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    },
                OperationType.LIST,
                path,
                uid
            )
        )
    }

    suspend fun saveAnalysis(analysisId: String, record: AnalysisRecord): Result<Unit> {
        var docPath = "users/unauthenticated/analyses/$analysisId"
        return try {
            val uid = requireUserId()
            require(analysisId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) { "Invalid analysisId" }
            val docRef = db.collection("users").document(uid).collection("analyses").document(analysisId)
            docPath = docRef.path
            val safeStatus = record.status.takeIf {
                it in listOf("RUNNING", "PAUSED", "COMPLETED", "CANCELLED", "FAILED")
            } ?: "COMPLETED"
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "datasetId" to record.datasetId.ifBlank { "default" }.take(128),
                    "datasetName" to record.datasetName.ifBlank { "Dataset" }.take(150),
                    "status" to safeStatus,
                    "qualityScore" to record.qualityScore.coerceIn(0.0, 100.0),
                    "bestModelName" to record.bestModelName.take(150),
                    "bestModelMetric" to record.bestModelMetric.take(200),
                    "executiveSummary" to record.executiveSummary.take(9900),
                    "reportMarkdown" to record.reportMarkdown.take(59000),
                    "agentStatusesJson" to record.agentStatusesJson.take(19500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "status" to safeStatus,
                        "qualityScore" to record.qualityScore.coerceIn(0.0, 100.0),
                        "bestModelName" to record.bestModelName.take(150),
                        "bestModelMetric" to record.bestModelMetric.take(200),
                        "executiveSummary" to record.executiveSummary.take(9900),
                        "reportMarkdown" to record.reportMarkdown.take(59000),
                        "agentStatusesJson" to record.agentStatusesJson.take(19500),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteAnalysis(analysisId: String): Result<Unit> {
        var docPath = "users/unauthenticated/analyses/$analysisId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("analyses").document(analysisId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Chat Messages ---
    fun observeChatMessages(userId: String): Flow<List<ChatMessageRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val path = "users/$uid/chat_messages"
        emitAll(
            handleStreamError(
                db.collection("users").document(uid).collection("chat_messages")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(ChatMessageRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
                    },
                OperationType.LIST,
                path,
                uid
            )
        )
    }

    suspend fun addChatMessage(
        messageId: String,
        datasetId: String,
        role: String,
        content: String,
        computationSummary: String? = null,
        sqlOrOp: String? = null
    ): Result<Unit> {
        var docPath = "users/unauthenticated/chat_messages/$messageId"
        return try {
            val uid = requireUserId()
            require(messageId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) { "Invalid messageId" }
            require(role in listOf("USER", "ASSISTANT")) { "Invalid role" }
            val docRef = db.collection("users").document(uid).collection("chat_messages").document(messageId)
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "datasetId" to datasetId.ifBlank { "default" }.take(128),
                "role" to role,
                "content" to content.ifBlank { "..." }.take(19500),
                "computationSummary" to computationSummary?.take(9500),
                "sqlOrOp" to sqlOrOp?.take(1950),
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearChatForDataset(datasetId: String): Result<Unit> {
        var docPath = "users/unauthenticated/chat_messages"
        return try {
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection("chat_messages")
            docPath = colRef.path
            val snap = colRef.whereEqualTo("datasetId", datasetId).get().await()
            for (doc in snap.documents) {
                doc.reference.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
