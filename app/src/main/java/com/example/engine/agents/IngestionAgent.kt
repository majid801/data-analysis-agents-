package com.example.engine.agents

import com.example.domain.model.ColumnType
import com.example.domain.model.DataTable
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

object IngestionAgent {

    const val MAX_FILE_BYTES: Int = 25 * 1024 * 1024 // 25 MB safety limit
    private val supportedExtensions = setOf("csv", "tsv", "txt", "json", "jsonl", "ndjson", "xlsx", "xls")
    private val missingTokens = setOf("", "null", "na", "n/a", "nan", "none", "nil", "-")
    private val boolTokens = setOf("true", "false", "yes", "no", "0", "1", "y", "n")
    private val dateRegexes = listOf(
        Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}([T\\s].*)?$"),
        Regex("^\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4}$")
    )

    fun ingestText(
        datasetId: String,
        name: String,
        rawText: String,
        formatHint: String = "CSV",
        maxRowsCap: Int = 5000,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): DataTable {
        onProgress(0.2f, "Validating text content...")
        val cleanedText = rawText.removePrefix("\uFEFF").trim()
        require(cleanedText.isNotEmpty()) { "Dataset content is empty." }
        require(!containsBinaryNulls(cleanedText)) {
            "File appears to contain binary data rather than valid CSV, TSV, TXT, or JSON text."
        }

        val detectedFormat = detectTextFormat(cleanedText, formatHint)
        onProgress(0.45f, "Parsing $detectedFormat structure...")

        val (headers, rows) = when (detectedFormat) {
            "JSON" -> parseJsonTable(cleanedText, maxRowsCap)
            "JSONL" -> parseJsonLinesTable(cleanedText, maxRowsCap)
            "TSV" -> parseDelimited(cleanedText, '\t', maxRowsCap)
            else -> {
                val delimiter = detectDelimiter(cleanedText)
                parseDelimited(cleanedText, delimiter, maxRowsCap)
            }
        }

        require(headers.isNotEmpty()) { "No columns detected in uploaded dataset." }
        require(rows.isNotEmpty()) { "Dataset has ${headers.size} columns but 0 data rows." }

        onProgress(0.85f, "Inferring schema types (${rows.size} rows × ${headers.size} cols)...")
        val types = inferColumnTypes(headers, rows)
        onProgress(1.0f, "Ingestion complete")

        return DataTable(
            datasetId = datasetId,
            name = name,
            sourceFormat = detectedFormat,
            originalSizeBytes = rawText.toByteArray(Charsets.UTF_8).size.toLong(),
            headers = headers,
            rows = rows,
            columnTypes = types,
            isCleanedVersion = false
        )
    }

    fun ingestStream(
        datasetId: String,
        name: String,
        inputStream: InputStream,
        byteSize: Long,
        fileName: String,
        maxRowsCap: Int = 5000,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): DataTable {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isNotEmpty() && ext !in supportedExtensions) {
            throw IllegalArgumentException("Unsupported file extension '.$ext'. Supported formats: CSV, TSV, TXT, JSON, JSONL, XLSX.")
        }
        if (byteSize > MAX_FILE_BYTES) {
            throw IllegalArgumentException("File exceeds maximum 25 MB limit (${byteSize / (1024 * 1024)} MB).")
        }

        onProgress(0.1f, "Reading bytes...")
        val bytes = readBoundedBytes(inputStream, MAX_FILE_BYTES)
        require(bytes.isNotEmpty()) { "Selected file is empty (0 bytes)." }

        // Check legacy OLE2 binary .xls signature: D0 CF 11 E0 A1 B1 1A E1
        if (bytes.size >= 8 &&
            bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte()
        ) {
            throw IllegalArgumentException("Legacy binary .xls format detected. Please save the workbook as .xlsx or .csv and re-upload.")
        }

        // Check ZIP / XLSX magic header: PK\x03\x04
        val isZipMagic = bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()

        if (ext == "xlsx" || isZipMagic) {
            onProgress(0.35f, "Extracting XLSX workbook...")
            val (headers, rows) = parseXlsxBytes(bytes, maxRowsCap)
            require(headers.isNotEmpty()) { "No header columns found in XLSX sheet." }
            require(rows.isNotEmpty()) { "XLSX worksheet has headers but 0 data rows." }
            onProgress(0.85f, "Inferring XLSX column types...")
            val types = inferColumnTypes(headers, rows)
            onProgress(1.0f, "XLSX ingestion complete")
            return DataTable(
                datasetId = datasetId,
                name = name,
                sourceFormat = "XLSX",
                originalSizeBytes = if (byteSize > 0L) byteSize else bytes.size.toLong(),
                headers = headers,
                rows = rows,
                columnTypes = types,
                isCleanedVersion = false
            )
        }

        // Reject common non-tabular binary signatures (PDF, PNG, JPEG, GZIP)
        if (isNonTabularBinary(bytes)) {
            throw IllegalArgumentException("Selected file contains unsupported binary content (e.g. PDF/Image/Archive). Upload a valid CSV, TSV, TXT, JSON, JSONL, or XLSX file.")
        }

        onProgress(0.25f, "Detecting character encoding...")
        val decodedText = decodeBytesWithFallback(bytes)
        val formatHint = when (ext) {
            "json" -> "JSON"
            "jsonl", "ndjson" -> "JSONL"
            "tsv" -> "TSV"
            "txt" -> "TXT"
            else -> "CSV"
        }
        val table = ingestText(datasetId, name, decodedText, formatHint, maxRowsCap, onProgress)
        val finalSize = if (byteSize > 0L) byteSize else bytes.size.toLong()
        return table.copy(originalSizeBytes = finalSize)
    }

    private fun readBoundedBytes(stream: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > limit) {
                throw IllegalArgumentException("File exceeds maximum ${limit / (1024 * 1024)} MB safety limit.")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun decodeBytesWithFallback(bytes: ByteArray): String {
        return when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> {
                try {
                    val decoder = Charsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                    decoder.decode(ByteBuffer.wrap(bytes)).toString()
                } catch (_: Exception) {
                    String(bytes, Charset.forName("ISO-8859-1"))
                }
            }
        }
    }

    private fun containsBinaryNulls(text: String): Boolean {
        val sample = text.take(4096)
        return sample.any { it == '\u0000' }
    }

    private fun isNonTabularBinary(bytes: ByteArray): Boolean {
        if (bytes.size >= 4 && bytes[0] == 0x25.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x44.toByte() && bytes[3] == 0x46.toByte()) return true // %PDF
        if (bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) return true // PNG
        if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) return true // JPEG
        return false
    }

    private fun detectTextFormat(cleanedText: String, hint: String): String {
        if (hint == "JSONL") return "JSONL"
        val nonBlankLines = cleanedText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(4).toList()
        if (nonBlankLines.size >= 2 && nonBlankLines.all { it.startsWith("{") && it.endsWith("}") }) {
            return "JSONL"
        }
        if (hint == "JSON" || cleanedText.startsWith("[") || cleanedText.startsWith("{")) {
            return "JSON"
        }
        if (hint == "TSV") return "TSV"
        if (hint == "TXT") return "TXT"
        return hint
    }

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return ','
        val candidates = listOf(',', '\t', ';', '|')
        val best = candidates.maxByOrNull { ch -> countDelimiterOutsideQuotes(firstLine, ch) } ?: ','
        return if (countDelimiterOutsideQuotes(firstLine, best) > 0) best else ','
    }

    private fun countDelimiterOutsideQuotes(line: String, delimiter: Char): Int {
        var inQuotes = false
        var count = 0
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == delimiter && !inQuotes -> count++
            }
        }
        return count
    }

    private fun parseDelimited(text: String, delimiter: Char, maxRowsCap: Int): Pair<List<String>, List<List<String>>> {
        val records = splitCsvRecords(text, delimiter, maxRowsCap + 1)
        if (records.isEmpty()) return emptyList<String>() to emptyList()

        val rawHeaders = records.first().mapIndexed { idx, h -> h.trim().ifBlank { "column_${idx + 1}" } }
        val uniqueHeaders = deduplicateHeaders(rawHeaders)

        val rows = ArrayList<List<String>>(minOf((records.size - 1).coerceAtLeast(0), maxRowsCap))
        for (i in 1 until records.size) {
            if (rows.size >= maxRowsCap) break
            val parsed = records[i]
            if (parsed.all { it.isBlank() }) continue
            val normalized = List(uniqueHeaders.size) { colIdx ->
                parsed.getOrNull(colIdx) ?: ""
            }
            rows.add(normalized)
        }
        return uniqueHeaders to rows
    }

    // RFC-4180 compliant multi-line quoted record splitter
    private fun splitCsvRecords(text: String, delimiter: Char, maxRecords: Int): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = text.length

        while (i < len) {
            val c = text[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < len && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == delimiter && !inQuotes -> {
                    row.add(field.toString())
                    field.clear()
                }
                (c == '\n' || c == '\r') && !inQuotes -> {
                    if (c == '\r' && i + 1 < len && text[i + 1] == '\n') i++
                    row.add(field.toString())
                    field.clear()
                    if (row.any { it.isNotBlank() }) {
                        records.add(row.toList())
                        if (records.size >= maxRecords) return records
                    }
                    row.clear()
                }
                else -> field.append(c)
            }
            i++
        }
        if (inQuotes) {
            throw IllegalArgumentException("Malformed CSV/delimited file: unclosed quotation mark detected.")
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotBlank() }) records.add(row.toList())
        }
        return records
    }

    // --- Pure-Kotlin JSON & JSONL Table Parser (works identically on Android & JVM) ---
    private fun parseJsonTable(raw: String, maxRowsCap: Int): Pair<List<String>, List<List<String>>> {
        val parsed = try {
            MiniJsonParser(raw).parseValue()
        } catch (e: Exception) {
            throw IllegalArgumentException("Malformed JSON file: ${e.message}")
        }

        val items: List<Any?> = when (parsed) {
            is List<*> -> parsed
            is Map<*, *> -> {
                val arrEntry = parsed.entries.firstOrNull { it.value is List<*> }
                if (arrEntry != null) arrEntry.value as List<*> else listOf(parsed)
            }
            else -> throw IllegalArgumentException("JSON root must be an array or object.")
        }

        if (items.isEmpty()) throw IllegalArgumentException("JSON dataset contains 0 records.")

        // Handle array of arrays (e.g., [["colA","colB"], [1,2]])
        if (items.first() is List<*>) {
            val firstRow = (items.first() as List<*>).mapIndexed { idx, v -> v?.toString()?.trim()?.ifBlank { "column_${idx + 1}" } ?: "column_${idx + 1}" }
            val headers = deduplicateHeaders(firstRow)
            val rows = items.drop(1).take(maxRowsCap).mapNotNull { entry ->
                val list = entry as? List<*> ?: return@mapNotNull null
                List(headers.size) { ci -> list.getOrNull(ci)?.toString() ?: "" }
            }
            return headers to rows
        }

        return flattenObjectRecords(items.take(maxRowsCap))
    }

    private fun parseJsonLinesTable(raw: String, maxRowsCap: Int): Pair<List<String>, List<List<String>>> {
        val records = mutableListOf<Any?>()
        val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(maxRowsCap)
        var lineNum = 0
        for (line in lines) {
            lineNum++
            val parsed = try {
                MiniJsonParser(line).parseValue()
            } catch (e: Exception) {
                throw IllegalArgumentException("Malformed JSONL at line $lineNum: ${e.message}")
            }
            if (parsed is Map<*, *>) {
                records.add(parsed)
            } else {
                throw IllegalArgumentException("JSONL line $lineNum must be a JSON object.")
            }
        }
        return flattenObjectRecords(records)
    }

    private fun flattenObjectRecords(items: List<Any?>): Pair<List<String>, List<List<String>>> {
        val flattenedRows = mutableListOf<Map<String, String>>()
        val headerSet = linkedSetOf<String>()

        for (item in items) {
            val obj = item as? Map<*, *> ?: continue
            val flat = linkedMapOf<String, String>()
            flattenMap("", obj, flat)
            headerSet.addAll(flat.keys)
            flattenedRows.add(flat)
        }
        val rawHeaders = headerSet.toList()
        val headers = deduplicateHeaders(rawHeaders)
        val rows = flattenedRows.map { map -> rawHeaders.map { h -> map[h] ?: "" } }
        return headers to rows
    }

    private fun flattenMap(prefix: String, obj: Map<*, *>, out: MutableMap<String, String>) {
        for ((kRaw, value) in obj) {
            val key = kRaw?.toString() ?: continue
            val fullKey = if (prefix.isEmpty()) key else "$prefix.$key"
            when (value) {
                is Map<*, *> -> flattenMap(fullKey, value, out)
                is List<*> -> out[fullKey] = value.joinToString("; ") { it?.toString() ?: "" }
                null -> out[fullKey] = ""
                else -> out[fullKey] = value.toString()
            }
        }
    }

    // --- Pure-JDK XLSX Parser (ZipInputStream + DOM XML) ---
    private fun parseXlsxBytes(bytes: ByteArray, maxRowsCap: Int): Pair<List<String>, List<List<String>>> {
        val sharedStrings = mutableListOf<String>()
        var firstSheetBytes: ByteArray? = null

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.lowercase(Locale.US)
                if (!entry.isDirectory) {
                    when {
                        name == "xl/sharedstrings.xml" -> {
                            val xmlBytes = zis.readBytes()
                            sharedStrings.addAll(parseSharedStringsXml(xmlBytes))
                        }
                        name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                            if (firstSheetBytes == null || name == "xl/worksheets/sheet1.xml") {
                                firstSheetBytes = zis.readBytes()
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sheetBytes = firstSheetBytes
            ?: throw IllegalArgumentException("Invalid XLSX file: no worksheet XML found inside archive.")

        val docFactory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val doc = docFactory.newDocumentBuilder().parse(ByteArrayInputStream(sheetBytes))
        val rowNodes = doc.getElementsByTagName("row")

        val rawGrid = mutableListOf<List<String>>()
        var maxCols = 0

        for (rIdx in 0 until rowNodes.length) {
            if (rawGrid.size >= maxRowsCap + 1) break
            val rowEl = rowNodes.item(rIdx) as? Element ?: continue
            val cellNodes = rowEl.getElementsByTagName("c")
            val rowMap = mutableMapOf<Int, String>()
            var fallbackCol = 0

            for (cIdx in 0 until cellNodes.length) {
                val cellEl = cellNodes.item(cIdx) as? Element ?: continue
                val ref = cellEl.getAttribute("r")
                val colIndex = if (ref.isNotBlank()) columnIndexFromRef(ref) else fallbackCol
                fallbackCol = colIndex + 1

                val cellType = cellEl.getAttribute("t")
                val vList = cellEl.getElementsByTagName("v")
                val rawVal = if (vList.length > 0) vList.item(0).textContent ?: "" else {
                    val isList = cellEl.getElementsByTagName("is")
                    if (isList.length > 0) isList.item(0).textContent ?: "" else ""
                }
                val resolved = when (cellType) {
                    "s" -> {
                        val sIdx = rawVal.toIntOrNull()
                        if (sIdx != null && sIdx in sharedStrings.indices) sharedStrings[sIdx] else ""
                    }
                    "b" -> if (rawVal == "1") "true" else "false"
                    else -> rawVal
                }
                rowMap[colIndex] = resolved
                if (colIndex + 1 > maxCols) maxCols = colIndex + 1
            }
            if (rowMap.values.any { it.isNotBlank() }) {
                val rowList = List(maxCols) { ci -> rowMap[ci] ?: "" }
                rawGrid.add(rowList)
            }
        }

        if (rawGrid.isEmpty() || maxCols == 0) return emptyList<String>() to emptyList()
        val rawHeaders = List(maxCols) { ci ->
            rawGrid.first().getOrNull(ci)?.trim()?.ifBlank { "column_${ci + 1}" } ?: "column_${ci + 1}"
        }
        val headers = deduplicateHeaders(rawHeaders)
        val dataRows = rawGrid.drop(1).take(maxRowsCap).map { r ->
            List(headers.size) { ci -> r.getOrNull(ci) ?: "" }
        }
        return headers to dataRows
    }

    private fun parseSharedStringsXml(bytes: ByteArray): List<String> {
        val docFactory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val doc = docFactory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        val siNodes = doc.getElementsByTagName("si")
        val list = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val si = siNodes.item(i) as? Element ?: continue
            val tNodes = si.getElementsByTagName("t")
            val sb = StringBuilder()
            for (j in 0 until tNodes.length) {
                sb.append(tNodes.item(j).textContent ?: "")
            }
            list.add(sb.toString())
        }
        return list
    }

    private fun columnIndexFromRef(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
            } else break
        }
        return (col - 1).coerceAtLeast(0)
    }

    private fun deduplicateHeaders(headers: List<String>): List<String> {
        val counts = mutableMapOf<String, Int>()
        return headers.map { h ->
            val c = counts.getOrDefault(h, 0)
            counts[h] = c + 1
            if (c == 0) h else "${h}_$c"
        }
    }

    fun inferColumnTypes(headers: List<String>, rows: List<List<String>>): Map<String, ColumnType> {
        return headers.mapIndexed { colIdx, header ->
            val values = rows.mapNotNull { row ->
                val v = row.getOrNull(colIdx)?.trim() ?: ""
                if (v.lowercase(Locale.US) in missingTokens) null else v
            }
            val type = when {
                values.isEmpty() -> ColumnType.TEXT
                values.all { it.toLongOrNull() != null } -> {
                    val distinct = values.toSet()
                    if (distinct.size <= 2 && distinct.all { it == "0" || it == "1" }) ColumnType.BOOLEAN
                    else ColumnType.NUMERIC_INT
                }
                values.all { it.toDoubleOrNull() != null } -> ColumnType.NUMERIC_FLOAT
                values.all { it.lowercase(Locale.US) in boolTokens } -> ColumnType.BOOLEAN
                values.count { v -> dateRegexes.any { it.matches(v) } } >= (values.size * 0.75) -> ColumnType.DATETIME
                else -> {
                    val uniqueRatio = values.toSet().size.toDouble() / values.size.toDouble()
                    if (values.toSet().size <= 25 || uniqueRatio < 0.35) ColumnType.CATEGORICAL
                    else ColumnType.TEXT
                }
            }
            header to type
        }.toMap()
    }

    fun isMissing(raw: String?): Boolean {
        val trimmed = raw?.trim()?.lowercase(Locale.US) ?: return true
        return trimmed in missingTokens
    }

    // Minimal recursive-descent RFC-8259 JSON parser (pure Kotlin, zero external/Android dependencies)
    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (val c = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected token '$c' at index $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            skipWhitespace()
            val map = linkedMapOf<String, Any?>()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (pos >= src.length || src[pos] != '"') {
                    throw IllegalArgumentException("Expected string key at index $pos")
                }
                val key = parseString()
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') {
                    throw IllegalArgumentException("Expected ':' at index $pos")
                }
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Unclosed object")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            skipWhitespace()
            val list = mutableListOf<Any?>()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Unclosed array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4; true
            } else if (src.startsWith("false", pos)) {
                pos += 5; false
            } else throw IllegalArgumentException("Invalid boolean at index $pos")
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) {
                pos += 4; return null
            }
            throw IllegalArgumentException("Invalid null at index $pos")
        }

        private fun parseNumber(): String {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            if (pos < src.length && src[pos] == '.') {
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val numStr = src.substring(start, pos)
            if (numStr.toDoubleOrNull() == null) throw IllegalArgumentException("Invalid number '$numStr'")
            return numStr
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
