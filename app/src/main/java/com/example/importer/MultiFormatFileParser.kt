package com.example.importer

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream

/**
 * Multi-format, strictly local, security-hardened file parser for VENDRA's File Import Centre.
 * Supports: CSV, JSON, XML (XXE disabled), TXT, RTF, DOCX, XLSX, PDF (stream + optional OCR hook),
 * Images (routed to OCR/Inventory Camera), and ZIP (with ZIP-slip & bomb guards).
 * Legacy binary OLE2 (.doc / .xls) files are honestly detected and rejected with conversion guidance.
 */
object MultiFormatFileParser {
    const val MAX_FILE_BYTES = 10 * 1024 * 1024 // 10 MB safety ceiling
    const val MAX_ROWS = 1_000
    const val MAX_ZIP_ENTRIES = 25
    const val MAX_ZIP_ENTRY_BYTES = 5 * 1024 * 1024
    const val MAX_ZIP_TOTAL_BYTES = 15 * 1024 * 1024
    private const val MAX_COMPRESSION_RATIO = 80

    fun detectFormat(fileName: String, mimeType: String?, bytes: ByteArray): DetectedFileFormat {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = mimeType.orEmpty().lowercase()

        // Magic byte checks first for safety & accuracy
        if (bytes.size >= 8 && isOle2Magic(bytes)) {
            return DetectedFileFormat.LEGACY_OFFICE
        }
        if (bytes.size >= 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte()
        ) {
            return DetectedFileFormat.PDF
        }
        if (isImageMagic(bytes) || ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif") || mime.startsWith("image/")) {
            return DetectedFileFormat.IMAGE
        }
        if (ext == "doc" || ext == "xls") {
            return DetectedFileFormat.LEGACY_OFFICE
        }
        if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte())
        ) {
            return when {
                ext == "xlsx" || mime.contains("spreadsheetml") -> DetectedFileFormat.XLSX
                ext == "docx" || mime.contains("wordprocessingml") -> DetectedFileFormat.DOCX
                ext == "zip" || mime.contains("zip") -> DetectedFileFormat.ZIP
                else -> sniffZipKind(bytes)
            }
        }
        return when {
            ext == "csv" || mime.contains("csv") -> DetectedFileFormat.CSV
            ext == "json" || mime.contains("json") -> DetectedFileFormat.JSON
            ext == "xml" || mime.contains("xml") -> DetectedFileFormat.XML
            ext == "rtf" || mime.contains("rtf") -> DetectedFileFormat.RTF
            ext == "txt" || ext == "tsv" || mime.startsWith("text/plain") -> DetectedFileFormat.TXT
            ext == "docx" -> DetectedFileFormat.DOCX
            ext == "xlsx" -> DetectedFileFormat.XLSX
            ext == "pdf" -> DetectedFileFormat.PDF
            ext == "zip" -> DetectedFileFormat.ZIP
            else -> {
                val head = bytes.take(64).toByteArray().toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                when {
                    head.startsWith("{\\rtf") -> DetectedFileFormat.RTF
                    head.startsWith("{") || head.startsWith("[") -> DetectedFileFormat.JSON
                    head.startsWith("<?xml") || head.startsWith("<") -> DetectedFileFormat.XML
                    head.isNotEmpty() && isMostlyPrintableText(bytes) -> DetectedFileFormat.CSV
                    else -> DetectedFileFormat.UNKNOWN
                }
            }
        }
    }

    fun parse(
        fileName: String,
        mimeType: String?,
        bytes: ByteArray,
        pdfOcrFallback: ((ByteArray) -> String)? = null,
    ): Result<ParsedImportFile> = runCatching {
        require(bytes.isNotEmpty()) { "Selected file is empty." }
        require(bytes.size <= MAX_FILE_BYTES) { "File exceeds the 10 MB safety limit. Split it into smaller files and try again." }

        val format = detectFormat(fileName, mimeType, bytes)
        when (format) {
            DetectedFileFormat.LEGACY_OFFICE -> ParsedImportFile(
                fileName = fileName,
                fileSizeBytes = bytes.size,
                format = format,
                isUnsupportedLegacy = true,
                warnings = listOf(
                    "Legacy binary .doc / .xls files cannot be reliably parsed offline without heavy proprietary libraries. " +
                        "Please save or export this file as .docx, .xlsx, or .csv and import it again."
                ),
            )
            DetectedFileFormat.UNKNOWN -> error("Unsupported or unrecognized file format: $fileName")
            DetectedFileFormat.IMAGE -> ParsedImportFile(
                fileName = fileName,
                fileSizeBytes = bytes.size,
                format = format,
                imageBytes = bytes,
                warnings = listOf("Image detected. Send it to Receipt Scanner (OCR) or Inventory Camera to review before saving."),
            )
            DetectedFileFormat.CSV -> parseDelimited(fileName, bytes, format)
            DetectedFileFormat.JSON -> parseJson(fileName, bytes)
            DetectedFileFormat.XML -> parseXml(fileName, bytes)
            DetectedFileFormat.TXT -> parseTxt(fileName, bytes)
            DetectedFileFormat.RTF -> parseRtf(fileName, bytes)
            DetectedFileFormat.DOCX -> parseDocx(fileName, bytes)
            DetectedFileFormat.XLSX -> parseXlsx(fileName, bytes)
            DetectedFileFormat.PDF -> parsePdf(fileName, bytes, pdfOcrFallback)
            DetectedFileFormat.ZIP -> inspectZip(fileName, bytes)
        }
    }

    private fun parseDelimited(fileName: String, bytes: ByteArray, format: DetectedFileFormat): ParsedImportFile {
        val raw = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        require(raw.isNotBlank()) { "Selected file has no text content." }
        val firstLine = raw.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val delimiter = when {
            firstLine.count { it == '\t' } > firstLine.count { it == ',' } -> '\t'
            firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
            else -> ','
        }
        val rows = if (delimiter == ',') {
            FileImportEngine.parseCsvRows(raw)
        } else {
            parseCustomDelimited(raw, delimiter)
        }
        require(rows.size >= 2) { "Spreadsheet needs a header row and at least one data row." }
        val warnings = mutableListOf<String>()
        val dataRows = rows.drop(1).let {
            if (it.size > MAX_ROWS) {
                warnings.add("Preview capped at first $MAX_ROWS rows (file contains ${it.size}).")
                it.take(MAX_ROWS)
            } else it
        }
        val headers = rows.first().mapIndexed { idx, h -> h.ifBlank { "Column ${idx + 1}" } }
        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = format,
            headers = headers,
            rows = dataRows,
            warnings = warnings,
            suggestedDestinations = suggestDestinations(headers, raw),
        )
    }

    private fun parseCustomDelimited(input: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                inQuotes -> if (c == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') { sb.append('"'); i++ } else inQuotes = false
                } else sb.append(c)
                c == '"' -> inQuotes = true
                c == delimiter -> { current.add(sb.toString().trim()); sb.setLength(0) }
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && i + 1 < input.length && input[i + 1] == '\n') i++
                    current.add(sb.toString().trim()); sb.setLength(0)
                    if (current.any { it.isNotEmpty() }) rows.add(current)
                    current = mutableListOf()
                }
                else -> sb.append(c)
            }
            i++
        }
        current.add(sb.toString().trim())
        if (current.any { it.isNotEmpty() }) rows.add(current)
        return rows
    }

    private fun parseJson(fileName: String, bytes: ByteArray): ParsedImportFile {
        val raw = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
        val arr: JSONArray = if (raw.startsWith("[")) {
            JSONArray(raw)
        } else {
            val root = JSONObject(raw)
            val key = listOf("items", "products", "inventory", "customers", "suppliers", "data", "rows", "records")
                .firstOrNull { root.optJSONArray(it) != null }
            if (key != null) {
                root.getJSONArray(key)
            } else {
                JSONArray().put(root)
            }
        }
        val headerSet = linkedSetOf<String>()
        val objects = mutableListOf<JSONObject>()
        for (i in 0 until arr.length().coerceAtMost(MAX_ROWS)) {
            val o = arr.optJSONObject(i) ?: continue
            objects.add(o)
            val keys = o.keys()
            while (keys.hasNext()) headerSet.add(keys.next())
        }
        require(objects.isNotEmpty()) { "JSON file contains no object records to import." }
        val headers = headerSet.toList()
        val rows = objects.map { obj ->
            headers.map { k ->
                val v = obj.opt(k)
                if (v == null || v == JSONObject.NULL) "" else v.toString().trim()
            }
        }
        val warnings = mutableListOf<String>()
        if (arr.length() > MAX_ROWS) warnings.add("Preview capped at first $MAX_ROWS records.")
        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = DetectedFileFormat.JSON,
            headers = headers,
            rows = rows,
            extractedText = raw.take(4000),
            warnings = warnings,
            suggestedDestinations = suggestDestinations(headers, raw),
        )
    }

    private fun parseXml(fileName: String, bytes: ByteArray): ParsedImportFile {
        val raw = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
        // Explicit XXE / DOCTYPE defense before parsing XML
        if (raw.contains("<!DOCTYPE", ignoreCase = true) || raw.contains("<!ENTITY", ignoreCase = true)) {
            error("XML files with DOCTYPE or ENTITY declarations are blocked for security.")
        }
        val parser = createSafeXmlParser(raw)
        val records = mutableListOf<Map<String, String>>()
        val headerSet = linkedSetOf<String>()
        val textSb = StringBuilder()

        var depth = 0
        var currentRecord: MutableMap<String, String>? = null
        var currentTag: String? = null
        val valSb = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    valSb.setLength(0)
                    if (depth == 2) {
                        currentRecord = linkedMapOf()
                    } else if (depth >= 3) {
                        currentTag = parser.name
                    }
                }
                XmlPullParser.TEXT -> {
                    val t = parser.text.orEmpty().trim()
                    if (t.isNotEmpty()) {
                        if (depth >= 3 && currentTag != null) valSb.append(t)
                        textSb.append(t).append(' ')
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (depth >= 3 && currentTag != null && currentRecord != null) {
                        val v = valSb.toString().trim()
                        if (v.isNotEmpty()) {
                            currentRecord[currentTag] = v
                            headerSet.add(currentTag)
                        }
                        currentTag = null
                    } else if (depth == 2 && currentRecord != null && currentRecord.isNotEmpty()) {
                        if (records.size < MAX_ROWS) records.add(currentRecord)
                        currentRecord = null
                    }
                    depth--
                }
            }
            event = parser.next()
        }

        val headers = headerSet.toList()
        val rows = if (headers.isNotEmpty() && records.isNotEmpty()) {
            records.map { r -> headers.map { r[it].orEmpty() } }
        } else emptyList()

        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = DetectedFileFormat.XML,
            headers = headers,
            rows = rows,
            extractedText = textSb.toString().trim().take(6000),
            suggestedDestinations = if (headers.isNotEmpty()) suggestDestinations(headers, textSb.toString()) else listOf(ImportDestination.PREVIEW_ONLY),
        )
    }

    private fun parseTxt(fileName: String, bytes: ByteArray): ParsedImportFile {
        val raw = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
        require(raw.isNotEmpty()) { "Text file is empty." }
        val lines = raw.lines().filter { it.isNotBlank() }
        val first = lines.firstOrNull().orEmpty()
        // If TXT looks tabular (comma, tab, semicolon, or pipe), expose column mapping too
        val hasTable = lines.size >= 2 && (first.contains(',') || first.contains('\t') || first.contains(';') || first.contains('|'))
        if (hasTable) {
            val delim = when {
                first.contains('\t') -> '\t'
                first.contains('|') -> '|'
                first.contains(';') -> ';'
                else -> ','
            }
            val parsedRows = parseCustomDelimited(raw, delim)
            if (parsedRows.size >= 2 && parsedRows.first().size >= 2) {
                val headers = parsedRows.first().mapIndexed { i, h -> h.ifBlank { "Column ${i + 1}" } }
                val dataRows = parsedRows.drop(1).take(MAX_ROWS)
                return ParsedImportFile(
                    fileName = fileName,
                    fileSizeBytes = bytes.size,
                    format = DetectedFileFormat.TXT,
                    headers = headers,
                    rows = dataRows,
                    extractedText = raw.take(6000),
                    suggestedDestinations = suggestDestinations(headers, raw),
                )
            }
        }
        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = DetectedFileFormat.TXT,
            extractedText = raw.take(10_000),
            suggestedDestinations = listOf(ImportDestination.PREVIEW_ONLY),
        )
    }

    private fun parseRtf(fileName: String, bytes: ByteArray): ParsedImportFile {
        val raw = bytes.toString(Charsets.UTF_8)
        val plain = stripRtfToPlainText(raw).trim()
        require(plain.isNotEmpty()) { "No readable text found in RTF file." }
        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = DetectedFileFormat.RTF,
            extractedText = plain.take(10_000),
            suggestedDestinations = listOf(ImportDestination.PREVIEW_ONLY),
        )
    }

    internal fun stripRtfToPlainText(rtf: String): String {
        val out = StringBuilder()
        var i = 0
        var depth = 0
        var skipDepth = Int.MAX_VALUE
        while (i < rtf.length) {
            val c = rtf[i]
            when (c) {
                '{' -> {
                    depth++
                    val next = rtf.substring(i + 1, (i + 16).coerceAtMost(rtf.length))
                    if (skipDepth == Int.MAX_VALUE && (
                            next.startsWith("\\fonttbl") ||
                                next.startsWith("\\colortbl") ||
                                next.startsWith("\\stylesheet") ||
                                next.startsWith("\\info") ||
                                next.startsWith("\\*")
                            )
                    ) {
                        skipDepth = depth
                    }
                    i++
                }
                '}' -> {
                    if (depth == skipDepth) skipDepth = Int.MAX_VALUE
                    depth = (depth - 1).coerceAtLeast(0)
                    i++
                }
                '\\' -> {
                    if (i + 1 >= rtf.length) break
                    val n = rtf[i + 1]
                    when {
                        n == '\\' || n == '{' || n == '}' -> {
                            if (depth < skipDepth) out.append(n)
                            i += 2
                        }
                        n == '\'' && i + 3 < rtf.length -> {
                            val code = rtf.substring(i + 2, i + 4).toIntOrNull(16)
                            if (code != null && depth < skipDepth) out.append(code.toChar())
                            i += 4
                        }
                        else -> {
                            var j = i + 1
                            while (j < rtf.length && rtf[j].isLetter()) j++
                            val word = rtf.substring(i + 1, j)
                            while (j < rtf.length && (rtf[j].isDigit() || rtf[j] == '-')) j++
                            if (j < rtf.length && rtf[j] == ' ') j++
                            if (depth < skipDepth) {
                                when (word) {
                                    "par", "line" -> out.append('\n')
                                    "tab", "cell" -> out.append('\t')
                                    "row" -> out.append('\n')
                                }
                            }
                            i = j
                        }
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (depth < skipDepth) out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun parseDocx(fileName: String, bytes: ByteArray): ParsedImportFile {
        val docXml = readSingleZipEntry(bytes, "word/document.xml")
            ?: error("Invalid DOCX file: word/document.xml not found.")
        val xmlText = docXml.toString(Charsets.UTF_8)
        if (xmlText.contains("<!DOCTYPE", ignoreCase = true) || xmlText.contains("<!ENTITY", ignoreCase = true)) {
            error("DOCX XML contains disallowed declarations.")
        }

        val parser = createSafeXmlParser(xmlText)
        val paragraphs = mutableListOf<String>()
        val tableRows = mutableListOf<List<String>>()
        val currentPara = StringBuilder()
        var currentTableRow: MutableList<String>? = null
        var currentCellText: StringBuilder? = null
        var inText = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val local = localTagName(parser.name)
                    when (local) {
                        "tr" -> currentTableRow = mutableListOf()
                        "tc" -> currentCellText = StringBuilder()
                        "t" -> inText = true
                        "tab" -> if (currentCellText != null) currentCellText.append('\t') else currentPara.append('\t')
                        "br" -> if (currentCellText != null) currentCellText.append(' ') else currentPara.append('\n')
                    }
                }
                XmlPullParser.TEXT -> if (inText) {
                    val t = parser.text.orEmpty()
                    if (currentCellText != null) currentCellText.append(t) else currentPara.append(t)
                }
                XmlPullParser.END_TAG -> {
                    val local = localTagName(parser.name)
                    when (local) {
                        "t" -> inText = false
                        "tc" -> {
                            currentTableRow?.add(currentCellText?.toString()?.trim().orEmpty())
                            currentCellText = null
                        }
                        "tr" -> {
                            if (currentTableRow != null && currentTableRow.any { it.isNotEmpty() }) {
                                if (tableRows.size <= MAX_ROWS) tableRows.add(currentTableRow)
                            }
                            currentTableRow = null
                        }
                        "p" -> {
                            if (currentCellText == null) {
                                val line = currentPara.toString().trim()
                                if (line.isNotEmpty()) paragraphs.add(line)
                                currentPara.setLength(0)
                            } else {
                                currentCellText.append(' ')
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }

        val combinedText = buildString {
            paragraphs.forEach { appendLine(it) }
            if (tableRows.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                tableRows.forEach { row -> appendLine(row.joinToString(" | ")) }
            }
        }.trim()

        val hasTable = tableRows.size >= 2 && tableRows.first().size >= 2
        val headers = if (hasTable) tableRows.first().mapIndexed { i, h -> h.ifBlank { "Column ${i + 1}" } } else emptyList()
        val dataRows = if (hasTable) tableRows.drop(1).take(MAX_ROWS) else emptyList()
        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = DetectedFileFormat.DOCX,
            headers = headers,
            rows = dataRows,
            extractedText = combinedText.take(10_000),
            suggestedDestinations = if (hasTable) suggestDestinations(headers, combinedText) else listOf(ImportDestination.PREVIEW_ONLY),
        )
    }

    private fun parseXlsx(fileName: String, bytes: ByteArray): ParsedImportFile {
        val entries = extractSafeZipMap(bytes, setOf("xl/sharedStrings.xml")) { name ->
            name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml")
        }
        val sheetEntry = entries.entries.firstOrNull { it.key.startsWith("xl/worksheets/sheet") }
            ?: error("Invalid XLSX workbook: no worksheet found.")
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseXlsxSharedStrings(it.toString(Charsets.UTF_8)) }.orEmpty()
        val rows = parseXlsxSheet(sheetEntry.value.toString(Charsets.UTF_8), sharedStrings)
        require(rows.size >= 2) { "XLSX worksheet needs a header row and at least one data row." }

        val colCount = rows.maxOf { it.size }
        val headers = rows.first().let { h ->
            (0 until colCount).map { idx -> h.getOrNull(idx)?.trim().orEmpty().ifBlank { "Column ${idx + 1}" } }
        }
        val warnings = mutableListOf<String>()
        val dataRows = rows.drop(1).map { r ->
            (0 until colCount).map { idx -> r.getOrNull(idx)?.trim().orEmpty() }
        }.filter { it.any { c -> c.isNotEmpty() } }.let {
            if (it.size > MAX_ROWS) {
                warnings.add("Preview capped at first $MAX_ROWS rows (worksheet has ${it.size}).")
                it.take(MAX_ROWS)
            } else it
        }
        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = DetectedFileFormat.XLSX,
            headers = headers,
            rows = dataRows,
            warnings = warnings,
            suggestedDestinations = suggestDestinations(headers, headers.joinToString(" ")),
        )
    }

    private fun parseXlsxSharedStrings(xml: String): List<String> {
        val list = mutableListOf<String>()
        if (xml.contains("<!DOCTYPE", ignoreCase = true)) return list
        val parser = createSafeXmlParser(xml)
        var inSi = false
        var inT = false
        val sb = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (localTagName(parser.name)) {
                    "si" -> { inSi = true; sb.setLength(0) }
                    "t" -> if (inSi) inT = true
                }
                XmlPullParser.TEXT -> if (inT) sb.append(parser.text.orEmpty())
                XmlPullParser.END_TAG -> when (localTagName(parser.name)) {
                    "t" -> inT = false
                    "si" -> { inSi = false; list.add(sb.toString()) }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseXlsxSheet(xml: String, sharedStrings: List<String>): List<List<String>> {
        if (xml.contains("<!DOCTYPE", ignoreCase = true)) error("XLSX worksheet contains disallowed declarations.")
        val parser = createSafeXmlParser(xml)
        val rows = mutableListOf<List<String>>()
        var currentRow: MutableList<String>? = null
        var cellRef = ""
        var cellType = ""
        var inValue = false
        var inInlineText = false
        val valSb = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (localTagName(parser.name)) {
                    "row" -> currentRow = mutableListOf()
                    "c" -> {
                        cellRef = parser.getAttributeValue(null, "r").orEmpty()
                        cellType = parser.getAttributeValue(null, "t").orEmpty()
                        valSb.setLength(0)
                    }
                    "v" -> inValue = true
                    "t" -> inInlineText = true
                }
                XmlPullParser.TEXT -> if (inValue || inInlineText) valSb.append(parser.text.orEmpty())
                XmlPullParser.END_TAG -> when (localTagName(parser.name)) {
                    "v" -> inValue = false
                    "t" -> inInlineText = false
                    "c" -> {
                        val row = currentRow
                        if (row != null) {
                            val raw = valSb.toString()
                            val decoded = when (cellType) {
                                "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                                "b" -> if (raw == "1") "true" else "false"
                                else -> raw
                            }
                            val colIdx = columnRefToIndex(cellRef)
                            if (colIdx >= 0) {
                                while (row.size <= colIdx) row.add("")
                                row[colIdx] = decoded.trim()
                            } else {
                                row.add(decoded.trim())
                            }
                        }
                    }
                    "row" -> {
                        val r = currentRow
                        if (r != null && r.any { it.isNotEmpty() } && rows.size <= MAX_ROWS + 1) {
                            rows.add(r)
                        }
                        currentRow = null
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun columnRefToIndex(ref: String): Int {
        val letters = ref.takeWhile { it.isLetter() }.uppercase()
        if (letters.isEmpty()) return -1
        var idx = 0
        for (ch in letters) {
            idx = idx * 26 + (ch - 'A' + 1)
        }
        return idx - 1
    }

    /**
     * Lightweight offline PDF text extractor: decompresses FlateDecode content streams
     * and extracts Tj/TJ text operators. Falls back to on-device ML Kit OCR hook for scanned PDFs.
     */
    private fun parsePdf(
        fileName: String,
        bytes: ByteArray,
        pdfOcrFallback: ((ByteArray) -> String)?,
    ): ParsedImportFile {
        var text = extractPdfDigitalText(bytes)
        var usedOcr = false
        val warnings = mutableListOf<String>()
        if (text.isBlank() && pdfOcrFallback != null) {
            val ocrText = runCatching { pdfOcrFallback(bytes) }.getOrDefault("")
            if (ocrText.isNotBlank()) {
                text = ocrText
                usedOcr = true
            }
        }
        if (text.isBlank()) {
            warnings.add("No embedded text found in this PDF. It may be encrypted or a low-contrast scan.")
        } else if (usedOcr) {
            warnings.add("Scanned PDF detected — text extracted offline using on-device OCR. Verify all numbers before saving.")
        }
        val suggested = if (text.isNotBlank()) {
            listOf(ImportDestination.PREVIEW_ONLY)
        } else emptyList()
        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = DetectedFileFormat.PDF,
            extractedText = text.take(10_000),
            warnings = warnings,
            suggestedDestinations = suggested,
            usedPdfOcrFallback = usedOcr,
        )
    }

    internal fun extractPdfDigitalText(bytes: ByteArray): String {
        val latin = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()
        var cursor = 0
        while (cursor < latin.length) {
            val streamMarker = latin.indexOf("stream", cursor)
            if (streamMarker < 0) break
            var dataStart = streamMarker + 6
            if (dataStart < latin.length && latin[dataStart] == '\r') dataStart++
            if (dataStart < latin.length && latin[dataStart] == '\n') dataStart++
            val endMarker = latin.indexOf("endstream", dataStart)
            if (endMarker < 0) break
            val headerSlice = latin.substring((streamMarker - 200).coerceAtLeast(0), streamMarker)
            val streamBytes = bytes.copyOfRange(dataStart, endMarker.coerceAtMost(bytes.size))
            val decodedStream = if (headerSlice.contains("FlateDecode")) {
                runCatching {
                    val trimmed = trimTrailingNewlines(streamBytes)
                    InflaterInputStream(ByteArrayInputStream(trimmed)).use { it.readBytesLimited(2 * 1024 * 1024) }
                }.getOrNull()
            } else streamBytes

            if (decodedStream != null) {
                val content = String(decodedStream, Charsets.ISO_8859_1)
                if (content.contains("Tj") || content.contains("TJ")) {
                    extractPdfOperators(content, out)
                }
            }
            cursor = endMarker + 9
            if (out.length > 12_000) break
        }
        return out.toString().trim()
    }

    private fun extractPdfOperators(content: String, out: StringBuilder) {
        val literalRegex = Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)")
        literalRegex.findAll(content).forEach { m ->
            val unescaped = m.groupValues[1]
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\t", "\t")
                .replace("\\(", "(")
                .replace("\\)", ")")
                .replace("\\\\", "\\")
            if (unescaped.any { it.isLetterOrDigit() }) {
                out.append(unescaped).append(' ')
            }
        }
    }

    private fun trimTrailingNewlines(data: ByteArray): ByteArray {
        var end = data.size
        while (end > 0 && (data[end - 1] == '\n'.code.toByte() || data[end - 1] == '\r'.code.toByte())) end--
        return data.copyOf(end)
    }

    /**
     * Safely inspects ZIP archive contents with ZIP-slip traversal, entry count, and zip-bomb limits.
     */
    private fun inspectZip(fileName: String, bytes: ByteArray): ParsedImportFile {
        val previews = mutableListOf<ZipEntryPreview>()
        val warnings = mutableListOf<String>()
        var totalBytes = 0L

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var count = 0
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) continue
                count++
                if (count > MAX_ZIP_ENTRIES) {
                    warnings.add("Archive contains more than $MAX_ZIP_ENTRIES files; only the first $MAX_ZIP_ENTRIES are shown.")
                    break
                }
                val entryName = entry.name
                // Guard against ZIP-slip path traversal
                if (entryName.startsWith("/") || entryName.startsWith("\\") ||
                    entryName.contains("../") || entryName.contains("..\\")
                ) {
                    error("Unsafe path detected in ZIP archive: $entryName")
                }
                val data = zis.readBytesLimited(MAX_ZIP_ENTRY_BYTES)
                totalBytes += data.size
                if (totalBytes > MAX_ZIP_TOTAL_BYTES) {
                    error("ZIP uncompressed size exceeds the 15 MB safety limit.")
                }
                if (entry.compressedSize > 0 && data.size / entry.compressedSize > MAX_COMPRESSION_RATIO) {
                    error("Suspicious compression ratio detected in ZIP entry: $entryName")
                }
                val innerFormat = detectFormat(entryName, null, data)
                previews.add(ZipEntryPreview(entryName, data.size.toLong(), innerFormat, data))
            }
        }
        require(previews.isNotEmpty()) { "ZIP archive contains no readable files." }
        return ParsedImportFile(
            fileName = fileName,
            fileSizeBytes = bytes.size,
            format = DetectedFileFormat.ZIP,
            zipEntries = previews,
            warnings = warnings,
        )
    }

    private fun readSingleZipEntry(zipBytes: ByteArray, targetName: String): ByteArray? {
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.name.startsWith("/") || entry.name.contains("../") || entry.name.contains("..\\")) {
                    error("Unsafe ZIP entry path: ${entry.name}")
                }
                if (entry.name.equals(targetName, ignoreCase = true)) {
                    return zis.readBytesLimited(MAX_ZIP_ENTRY_BYTES)
                }
            }
        }
        return null
    }

    private fun extractSafeZipMap(
        zipBytes: ByteArray,
        exactNames: Set<String>,
        predicate: (String) -> Boolean,
    ): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) continue
                val n = entry.name
                if (n.startsWith("/") || n.contains("../") || n.contains("..\\")) {
                    error("Unsafe ZIP entry path: $n")
                }
                if (n in exactNames || predicate(n)) {
                    val data = zis.readBytesLimited(MAX_ZIP_ENTRY_BYTES)
                    total += data.size
                    if (total > MAX_ZIP_TOTAL_BYTES) error("Office archive exceeds safe uncompressed size limit.")
                    out[n] = data
                }
            }
        }
        return out
    }

    private fun sniffZipKind(bytes: ByteArray): DetectedFileFormat {
        val names = mutableSetOf<String>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var c = 0
                while (c < 40) {
                    val e = zis.nextEntry ?: break
                    names.add(e.name)
                    c++
                }
            }
        }
        return when {
            names.any { it.startsWith("xl/worksheets/") } -> DetectedFileFormat.XLSX
            names.any { it == "word/document.xml" } -> DetectedFileFormat.DOCX
            else -> DetectedFileFormat.ZIP
        }
    }

    private fun createSafeXmlParser(xml: String): XmlPullParser {
        val parser = try {
            Xml.newPullParser()
        } catch (_: Throwable) {
            org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
        }
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false) }
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        runCatching { parser.setFeature(XmlPullParser.FEATURE_VALIDATION, false) }
        parser.setInput(StringReader(xml))
        return parser
    }

    private fun localTagName(raw: String): String = raw.substringAfter(':')

    private fun isOle2Magic(bytes: ByteArray): Boolean {
        val magic = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
        return magic.indices.all { bytes[it] == magic[it] }
    }

    private fun isImageMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val jpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val png = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val webp = bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte()
        val heic = bytes.size >= 12 && String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp"
        return jpeg || png || webp || heic
    }

    private fun isMostlyPrintableText(bytes: ByteArray): Boolean {
        val sample = bytes.take(512)
        val bad = sample.count { b -> val i = b.toInt() and 0xFF; i < 0x09 || (i in 0x0E..0x1F) }
        return bad < (sample.size / 10).coerceAtLeast(1)
    }

    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n <= 0) break
            total += n
            if (total > limit) error("File entry exceeds maximum safe size (${limit / (1024 * 1024)} MB).")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun suggestDestinations(headers: List<String>, text: String): List<ImportDestination> {
        val joined = (headers.joinToString(" ") + " " + text.take(500)).lowercase()
        val out = mutableListOf<ImportDestination>()
        if (listOf("sku", "stock", "qty", "barcode", "price", "product").any { it in joined }) {
            out.add(ImportDestination.PRODUCTS)
            out.add(ImportDestination.PURCHASE_DRAFT)
            out.add(ImportDestination.SALES_DRAFT)
        }
        if (listOf("customer", "phone", "email", "client").any { it in joined }) {
            out.add(ImportDestination.CUSTOMERS)
        }
        if (listOf("supplier", "vendor", "wholesale").any { it in joined }) {
            out.add(ImportDestination.SUPPLIERS)
        }
        return out.distinct().ifEmpty { listOf(ImportDestination.PRODUCTS, ImportDestination.CUSTOMERS, ImportDestination.SUPPLIERS) }
    }
}
