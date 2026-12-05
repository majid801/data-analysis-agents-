package com.example.engine

import android.content.Context
import com.example.domain.model.DataTable
import java.io.File

class LocalDatasetStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "datasets").apply { mkdirs() }

    fun saveCsv(datasetId: String, table: DataTable, cleaned: Boolean = false) {
        val safeId = datasetId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val file = File(dir, if (cleaned) "${safeId}_cleaned.csv" else "${safeId}_original.csv")
        file.bufferedWriter().use { writer ->
            writer.write(table.headers.joinToString(",") { escapeCsv(it) })
            writer.newLine()
            for (row in table.rows) {
                writer.write(row.joinToString(",") { escapeCsv(it) })
                writer.newLine()
            }
        }
    }

    fun readRawText(datasetId: String, cleaned: Boolean = false): String? {
        val safeId = datasetId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val file = File(dir, if (cleaned) "${safeId}_cleaned.csv" else "${safeId}_original.csv")
        return if (file.exists()) file.readText() else null
    }

    fun deleteDatasetFiles(datasetId: String) {
        val safeId = datasetId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        File(dir, "${safeId}_original.csv").delete()
        File(dir, "${safeId}_cleaned.csv").delete()
    }

    private fun escapeCsv(value: String): String {
        return if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }
}
