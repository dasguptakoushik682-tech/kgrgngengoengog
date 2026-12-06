package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.QuestionDraft
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

private const val LOCAL_OCR_TAG = "LocalOcrEngine"

data class LocalOcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Float = 0.85f
)

data class LocalOcrRawPage(
    val fullText: String,
    val lines: List<LocalOcrLine>,
    val averageConfidence: Float = 0.85f
)

class LocalOcrEngine(
    private val textRecognizerProvider: (suspend (Bitmap) -> Result<LocalOcrRawPage>)? = null
) {
    // Lazy initialization ensures Play Services native ML Kit libs load only when OCR runs on device
    private val latinRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    suspend fun extractRawPage(bitmap: Bitmap): Result<LocalOcrRawPage> {
        if (textRecognizerProvider != null) {
            return textRecognizerProvider.invoke(bitmap)
        }
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val latinResult = latinRecognizer.process(image).await()
            val latinRaw = mlKitTextToRawPage(latinResult)
            if (latinRaw.lines.isNotEmpty() && latinRaw.fullText.length >= 20) {
                Result.success(latinRaw)
            } else {
                // Fallback to bundled Devanagari/Indic recognizer if Latin yielded little or nothing
                val devResult = runCatching { devanagariRecognizer.process(image).await() }.getOrNull()
                val devRaw = devResult?.let { mlKitTextToRawPage(it) }
                if (devRaw != null && devRaw.fullText.length > latinRaw.fullText.length) {
                    Result.success(devRaw)
                } else {
                    Result.success(latinRaw)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LOCAL_OCR_TAG, "Local ML Kit recognition failed", e)
            Result.failure(e)
        }
    }

    suspend fun extractSinglePage(
        bitmap: Bitmap,
        pageIndex: Int,
        startingQuestionNumber: Int = 1
    ): Result<PageExtractionResult> {
        val rawRes = extractRawPage(bitmap)
        if (rawRes.isFailure) {
            return Result.failure(rawRes.exceptionOrNull() ?: IllegalStateException("Local OCR failed."))
        }
        val rawPage = rawRes.getOrThrow()
        val parsed = parseLocalOcrTextToQuestions(
            rawPage = rawPage,
            pageIndex = pageIndex,
            startingQuestionNumber = startingQuestionNumber
        )
        return Result.success(parsed)
    }

    private fun mlKitTextToRawPage(visionText: Text): LocalOcrRawPage {
        val extractedLines = mutableListOf<LocalOcrLine>()
        visionText.textBlocks.forEach { block ->
            block.lines.forEach { line ->
                val rect = line.boundingBox
                val elemConfidences = line.elements.map { it.confidence }.filter { it > 0f }
                val avgConf = if (elemConfidences.isNotEmpty()) {
                    elemConfidences.average().toFloat().coerceIn(0.25f, 1.0f)
                } else {
                    line.confidence.takeIf { it > 0f }?.coerceIn(0.25f, 1.0f) ?: 0.85f
                }
                val txt = line.text.trim()
                if (txt.isNotBlank()) {
                    extractedLines.add(
                        LocalOcrLine(
                            text = txt,
                            left = rect?.left ?: 0,
                            top = rect?.top ?: (extractedLines.size * 28),
                            right = rect?.right ?: 500,
                            bottom = rect?.bottom ?: (extractedLines.size * 28 + 24),
                            confidence = avgConf
                        )
                    )
                }
            }
        }
        val overallConf = if (extractedLines.isNotEmpty()) {
            extractedLines.map { it.confidence }.average().toFloat().coerceIn(0.2f, 1.0f)
        } else {
            0.0f
        }
        val reconstructedText = reconstructSpatialRows(extractedLines).joinToString("\n") { it.text }
        return LocalOcrRawPage(
            fullText = reconstructedText.ifBlank { visionText.text },
            lines = extractedLines,
            averageConfidence = overallConf
        )
    }
}

internal data class ReconstructedRow(
    val text: String,
    val confidence: Float
)

/**
 * Reconstructs visual reading rows from ML Kit bounding boxes so 2-column options
 * like "a) Heart     b) Eye" on the same horizontal band stay paired cleanly left-to-right.
 */
internal fun reconstructSpatialRows(lines: List<LocalOcrLine>): List<ReconstructedRow> {
    if (lines.isEmpty()) return emptyList()
    val sortedByTop = lines.sortedWith(compareBy<LocalOcrLine> { it.top }.thenBy { it.left })
    val heights = sortedByTop.map { max(12, it.bottom - it.top) }.sorted()
    val medianHeight = heights[heights.size / 2]
    val rowTolerancePx = max(10, (medianHeight * 0.58f).toInt())

    val rows = mutableListOf<MutableList<LocalOcrLine>>()
    for (line in sortedByTop) {
        val currentRow = rows.lastOrNull()
        if (currentRow == null) {
            rows.add(mutableListOf(line))
        } else {
            val anchorTop = currentRow.map { it.top }.average()
            if (abs(line.top - anchorTop) <= rowTolerancePx) {
                currentRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }
    }

    return rows.map { rowLines ->
        val ordered = rowLines.sortedBy { it.left }
        val joined = buildString {
            ordered.forEachIndexed { idx, fragment ->
                if (idx > 0) {
                    val gap = fragment.left - ordered[idx - 1].right
                    append(if (gap > medianHeight * 1.4f) "   " else " ")
                }
                append(fragment.text.trim())
            }
        }.trim()
        val conf = ordered.map { it.confidence }.average().toFloat().coerceIn(0.2f, 1.0f)
        ReconstructedRow(joined, conf)
    }.filter { it.text.isNotBlank() }
}

private data class MutableParsedQuestion(
    var questionNumber: Int,
    val stemBuilder: StringBuilder = StringBuilder(),
    var optA: String = "",
    var optB: String = "",
    var optC: String = "",
    var optD: String = "",
    var activeOption: String = "",
    var marks: Int = 1,
    val confidences: MutableList<Float> = mutableListOf()
)

private val QUESTION_START_REGEX = Regex(
    """^\s*(?:(?:Q\.?|Ques\.?|প্রশ্ন)\s*[\(\[]?\s*([0-9০-৯]{1,4})\s*[\)\]]?\s*(?:[\.\):\-]\s*|\s+)|[\(\[]\s*([0-9০-৯]{1,4})\s*[\)\]]\s*[\.\:\-]?\s*|([0-9০-৯]{1,4})\s*(?:[\):\-]\s*|\.(?!\d)\s*))(.+)$"""
)

private val OPTION_MARKER_REGEX = Regex(
    """(?:^|\s)(?:[\(\[]\s*([a-dA-Dকখগঘ])\s*[\)\]]\s*|([a-dA-Dকখগঘ])\s*\)\s*|([a-dA-Dকখগঘ])\s*[\.:]\s+)"""
)

private val STANDALONE_OPTION_PREFIX_REGEX = Regex(
    """^\s*(?:[\(\[]\s*([a-dA-Dকখগঘ])\s*[\)\]]\s*|([a-dA-Dকখগঘ])\s*\)\s*|([a-dA-Dকখগঘ])\s*[\.:]\s+)(.+)$"""
)

private val INLINE_MARKS_REGEX = Regex(
    """[\[\(]\s*(\d{1,2})\s*(?:marks?|pts?|m)\s*[\]\)]""",
    RegexOption.IGNORE_CASE
)

private fun MatchResult.firstNonBlankGroup(vararg indices: Int): String {
    for (idx in indices) {
        val candidate = groupValues.getOrNull(idx)
        if (!candidate.isNullOrBlank()) return candidate
    }
    return ""
}

private fun applyOptionMarkersToQuestion(
    pq: MutableParsedQuestion,
    line: String,
    markers: List<MatchResult>
) {
    if (markers.isEmpty()) return
    val leadingEnd = markers.first().range.first
    if (leadingEnd > 0) {
        val prefixText = line.substring(0, leadingEnd).trim()
        if (prefixText.isNotBlank()) {
            appendContinuation(pq, prefixText)
        }
    }
    markers.forEachIndexed { idx, match ->
        val rawKey = match.firstNonBlankGroup(1, 2, 3)
        val normKey = normalizeOptionKey(rawKey)
        val valueStart = match.range.last + 1
        val valueEnd = if (idx + 1 < markers.size) {
            markers[idx + 1].range.first
        } else {
            line.length
        }
        val optValue = line.substring(valueStart, valueEnd).trim()
        assignOption(pq, normKey, optValue)
        pq.activeOption = normKey
    }
}

internal fun parseLocalOcrTextToQuestions(
    rawPage: LocalOcrRawPage,
    pageIndex: Int,
    startingQuestionNumber: Int = 1
): PageExtractionResult {
    val rows: List<ReconstructedRow> = if (rawPage.lines.isNotEmpty()) {
        reconstructSpatialRows(rawPage.lines)
    } else {
        rawPage.fullText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { ReconstructedRow(it, rawPage.averageConfidence.takeIf { c -> c > 0f } ?: 0.80f) }
    }

    var detectedTitle = ""
    var detectedSubject = ""
    val headerLines = mutableListOf<String>()
    val parsedList = mutableListOf<MutableParsedQuestion>()
    var current: MutableParsedQuestion? = null

    for (row in rows) {
        val line = row.text.trim()
        if (line.isBlank()) continue

        // Skip common bare page footers like "Page 2" or "- 3 -"
        if (Regex("""^(?:page\s*\d+(?:\s*of\s*\d+)?|-?\s*\d+\s*-?)$""", RegexOption.IGNORE_CASE).matches(line)) {
            continue
        }

        val optMatches = OPTION_MARKER_REGEX.findAll(line).toList()
        val startsWithOption = STANDALONE_OPTION_PREFIX_REGEX.matches(line)
        val qMatch = QUESTION_START_REGEX.matchEntire(line)

        // Distinguish question "1. What is..." from an option line "a) ... b) ..."
        val isNewQuestion = qMatch != null && !startsWithOption

        if (isNewQuestion && qMatch != null) {
            current?.let { parsedList.add(it) }
            val rawNumStr = qMatch.firstNonBlankGroup(1, 2, 3)
            val rawNum = normalizeIndicDigits(rawNumStr).toIntOrNull()
            val qNum = if (rawNum != null && rawNum in 1..2000) rawNum else 0
            var stemAndRest = qMatch.groupValues[4].trim()
            var detectedMarks = 1
            val marksMatch = INLINE_MARKS_REGEX.find(stemAndRest)
            if (marksMatch != null) {
                detectedMarks = marksMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 100) ?: 1
                stemAndRest = stemAndRest.removeRange(marksMatch.range).trim()
            }

            val nextQ = MutableParsedQuestion(
                questionNumber = qNum,
                marks = detectedMarks,
                confidences = mutableListOf(row.confidence)
            )
            // Split inline options placed on the same line after the question stem (e.g., "1. Stem? a) X b) Y")
            val inlineOptMatches = OPTION_MARKER_REGEX.findAll(stemAndRest).toList()
            val firstInlineOptIdx = inlineOptMatches.firstOrNull()?.range?.first ?: -1
            if (inlineOptMatches.isNotEmpty() && firstInlineOptIdx > 0) {
                val pureStem = stemAndRest.substring(0, firstInlineOptIdx).trim()
                nextQ.stemBuilder.append(pureStem)
                applyOptionMarkersToQuestion(nextQ, stemAndRest, inlineOptMatches)
            } else {
                nextQ.stemBuilder.append(stemAndRest)
            }
            current = nextQ
            continue
        }

        if (current == null) {
            headerLines.add(line)
            if (detectedTitle.isBlank() && line.length in 3..80) {
                val cleanHeader = line.trim('[', ']', '*', ' ')
                if (cleanHeader.isNotBlank()) detectedTitle = cleanHeader
            }
            if (detectedSubject.isBlank() && line.contains("subject", ignoreCase = true)) {
                detectedSubject = line.substringAfter(":").trim()
            }
            continue
        }

        current.confidences.add(row.confidence)

        if (startsWithOption || optMatches.isNotEmpty()) {
            // Parse 1 or multiple options on the same line (e.g., "a) Heart   b) Eye")
            val markers = if (optMatches.isNotEmpty()) optMatches else {
                val m = STANDALONE_OPTION_PREFIX_REGEX.find(line)
                if (m != null) listOf(m) else emptyList()
            }
            applyOptionMarkersToQuestion(current, line, markers)
        } else {
            appendContinuation(current, line)
        }
    }
    current?.let { parsedList.add(it) }

    // Unnumbered questions fallback: supports 1 or multiple unnumbered MCQs on a page
    if (parsedList.isEmpty() && rows.isNotEmpty()) {
        val hasAnyOptions = rows.any {
            STANDALONE_OPTION_PREFIX_REGEX.matches(it.text) || OPTION_MARKER_REGEX.containsMatchIn(it.text)
        }
        if (hasAnyOptions) {
            var fallbackQ: MutableParsedQuestion? = null
            rows.forEachIndexed { idx, row ->
                val line = row.text.trim()
                if (line.isBlank()) return@forEachIndexed
                if (Regex("""^(?:page\s*\d+(?:\s*of\s*\d+)?|-?\s*\d+\s*-?)$""", RegexOption.IGNORE_CASE).matches(line)) {
                    return@forEachIndexed
                }
                val startsOpt = STANDALONE_OPTION_PREFIX_REGEX.matches(line)
                val inlineOpts = OPTION_MARKER_REGEX.findAll(line).toList()

                if (!startsOpt) {
                    val prevCompleted = fallbackQ != null &&
                        listOf(fallbackQ!!.optA, fallbackQ!!.optB, fallbackQ!!.optC, fallbackQ!!.optD)
                            .count { it.isNotBlank() } >= 2
                    val nextRowStartsOpt = rows.getOrNull(idx + 1)?.let {
                        STANDALONE_OPTION_PREFIX_REGEX.matches(it.text.trim()) ||
                            OPTION_MARKER_REGEX.containsMatchIn(it.text.trim())
                    } == true
                    val looksLikeNewStem = line.endsWith("?") || line.endsWith("।") || inlineOpts.isNotEmpty() || nextRowStartsOpt

                    if (fallbackQ == null || (prevCompleted && looksLikeNewStem)) {
                        fallbackQ?.let {
                            if (it.stemBuilder.isNotBlank()) parsedList.add(it)
                        }
                        val nextQ = MutableParsedQuestion(
                            questionNumber = 0,
                            confidences = mutableListOf(row.confidence)
                        )
                        val firstOptIdx = inlineOpts.firstOrNull()?.range?.first ?: -1
                        if (inlineOpts.isNotEmpty() && firstOptIdx > 0) {
                            nextQ.stemBuilder.append(line.substring(0, firstOptIdx).trim())
                            applyOptionMarkersToQuestion(nextQ, line, inlineOpts)
                        } else {
                            nextQ.stemBuilder.append(line)
                        }
                        fallbackQ = nextQ
                    } else {
                        fallbackQ?.let { q ->
                            q.confidences.add(row.confidence)
                            appendContinuation(q, line)
                        }
                    }
                } else {
                    val target = fallbackQ ?: MutableParsedQuestion(
                        questionNumber = 0,
                        confidences = mutableListOf(row.confidence)
                    ).also { fallbackQ = it }
                    target.confidences.add(row.confidence)
                    val markers = if (inlineOpts.isNotEmpty()) inlineOpts else {
                        listOfNotNull(STANDALONE_OPTION_PREFIX_REGEX.find(line))
                    }
                    applyOptionMarkersToQuestion(target, line, markers)
                }
            }
            fallbackQ?.let {
                if (it.stemBuilder.isNotBlank()) parsedList.add(it)
            }
        }
    }

    val isBengaliDoc = parsedList.any {
        containsBengaliScriptLocal(it.stemBuilder.toString()) || containsBengaliScriptLocal(it.optA)
    }

    val drafts = parsedList.mapNotNull { pq ->
        val stem = pq.stemBuilder.toString().trim()
        if (stem.isBlank()) return@mapNotNull null

        val nonBlankOptions = listOf(pq.optA, pq.optB, pq.optC, pq.optD).count { it.isNotBlank() }
        val mlConf = if (pq.confidences.isNotEmpty()) pq.confidences.average().toFloat() else 0.80f
        // Penalize confidence when options are missing so OCR Review Center flags them for quick check
        val structuralFactor = when {
            nonBlankOptions == 4 -> 1.0f
            nonBlankOptions >= 2 -> 0.72f
            else -> 0.45f
        }
        val finalConf = (mlConf * structuralFactor).coerceIn(0.15f, 1.0f)
        val isBn = isBengaliDoc || containsBengaliScriptLocal(stem)

        if (isBn) {
            QuestionDraft(
                id = "q_${UUID.randomUUID().toString().take(8)}",
                questionEn = "",
                questionBn = stem,
                optionAEn = "",
                optionABn = pq.optA.ifBlank { "বিকল্প ক" },
                optionBEn = "",
                optionBBn = pq.optB.ifBlank { "বিকল্প খ" },
                optionCEn = "",
                optionCBn = pq.optC.ifBlank { "বিকল্প গ" },
                optionDEn = "",
                optionDBn = pq.optD.ifBlank { "বিকল্প ঘ" },
                correctOption = "",
                marks = pq.marks,
                questionNumber = pq.questionNumber,
                sourcePage = pageIndex + 1,
                ocrConfidence = finalConf,
                origin = "ocr"
            )
        } else {
            QuestionDraft(
                id = "q_${UUID.randomUUID().toString().take(8)}",
                questionEn = stem,
                questionBn = "",
                optionAEn = pq.optA.ifBlank { "Option A" },
                optionABn = "",
                optionBEn = pq.optB.ifBlank { "Option B" },
                optionBBn = "",
                optionCEn = pq.optC.ifBlank { "Option C" },
                optionCBn = "",
                optionDEn = pq.optD.ifBlank { "Option D" },
                optionDBn = "",
                correctOption = "",
                marks = pq.marks,
                questionNumber = pq.questionNumber,
                sourcePage = pageIndex + 1,
                ocrConfidence = finalConf,
                origin = "ocr"
            )
        }
    }

    val deduped = mergeAndDeduplicateQuestions(drafts)
    val pageConf = if (deduped.isNotEmpty()) {
        deduped.map { it.ocrConfidence }.average().toFloat()
    } else {
        rawPage.averageConfidence
    }

    return PageExtractionResult(
        pageIndex = pageIndex,
        suggestedTitle = detectedTitle,
        suggestedSubject = detectedSubject.ifBlank {
            headerLines.firstOrNull { it.length in 3..45 }?.trim('[', ']', ' ') ?: ""
        },
        sourceLanguage = if (isBengaliDoc) "bn" else "en",
        questions = deduped,
        rawOcrSummary = rawPage.fullText.ifBlank { formatRawOcrSummary(deduped, if (isBengaliDoc) "bn" else "en") },
        averageConfidence = pageConf,
        engineUsed = "ML Kit (On-Device)"
    )
}

private fun appendContinuation(pq: MutableParsedQuestion, text: String) {
    when (pq.activeOption) {
        "" -> {
            if (pq.stemBuilder.isNotEmpty()) pq.stemBuilder.append(" ")
            pq.stemBuilder.append(text)
        }
        "A" -> pq.optA = listOf(pq.optA, text).filter { it.isNotBlank() }.joinToString(" ")
        "B" -> pq.optB = listOf(pq.optB, text).filter { it.isNotBlank() }.joinToString(" ")
        "C" -> pq.optC = listOf(pq.optC, text).filter { it.isNotBlank() }.joinToString(" ")
        "D" -> pq.optD = listOf(pq.optD, text).filter { it.isNotBlank() }.joinToString(" ")
    }
}

private fun assignOption(pq: MutableParsedQuestion, key: String, value: String) {
    when (key) {
        "A" -> pq.optA = value
        "B" -> pq.optB = value
        "C" -> pq.optC = value
        "D" -> pq.optD = value
    }
}

private fun normalizeOptionKey(raw: String): String = when (raw.lowercase()) {
    "a", "ক" -> "A"
    "b", "খ" -> "B"
    "c", "গ" -> "C"
    "d", "ঘ" -> "D"
    else -> "A"
}

private fun normalizeIndicDigits(input: String): String {
    val sb = StringBuilder(input.length)
    for (ch in input) {
        when (ch) {
            in '০'..'৯' -> sb.append(('0'.code + (ch.code - '০'.code)).toChar())
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

private fun containsBengaliScriptLocal(text: String): Boolean =
    text.any { it in '\u0980'..'\u09FF' }
