package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.QuestionDraft
import com.example.data.model.SubjectLanguageMode
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

private const val TAG = "AiExamExtractor"

const val OCR_PAGE_CHUNK_SIZE = 10
const val OCR_MAX_QUESTIONS_PER_DOC = 100
const val OCR_MAX_PARALLEL_PAGES = 3

data class ExtractedExamOutput(
    val rawOcrText: String,
    val suggestedTitleEn: String,
    val suggestedTitleBn: String,
    val suggestedSubject: String,
    val questions: List<QuestionDraft>,
    val averageConfidence: Float = 1.0f,
    val pagesProcessed: Int = 1,
    val engineUsed: String = "ML Kit (On-Device)",
    val suggestedInstructionsEn: String = "",
    val suggestedInstructionsBn: String = "",
    val translationSourceLanguage: String = "",
    val translationTargetLanguage: String = "",
    val translationSuccessCount: Int = 0,
    val translationFailureCount: Int = 0,
    val translationError: String? = null,
    val translationEngineUsed: String = "",
    val translationCacheHits: Int = 0
)

data class PageExtractionResult(
    val pageIndex: Int,
    val suggestedTitle: String,
    val suggestedSubject: String,
    val sourceLanguage: String,
    val questions: List<QuestionDraft>,
    val rawOcrSummary: String,
    val averageConfidence: Float = 1.0f,
    val engineUsed: String = "ML Kit (On-Device)",
    val suggestedInstructions: String = ""
)

data class BatchOcrProgress(
    val chunkIndex: Int,
    val totalChunks: Int,
    val completedPages: Int,
    val totalPages: Int,
    val extractedCount: Int,
    val stageLabel: String,
    val averageConfidence: Float = 1.0f,
    val engineLabel: String = "ML Kit (On-Device)"
)

data class TranslationBatchOutput(
    val titleEn: String = "",
    val titleBn: String = "",
    val instructionsEn: String = "",
    val instructionsBn: String = "",
    val drafts: List<QuestionDraft>,
    val sourceLanguage: String = "English",
    val targetLanguage: String = "Bengali (বাংলা)",
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val engineUsed: String = "Local (On-Device)",
    val cacheHits: Int = 0
)

interface BilingualExamTranslator {
    suspend fun translateBatch(
        rawTitle: String,
        rawInstructions: String,
        drafts: List<QuestionDraft>,
        includeHeader: Boolean
    ): Result<TranslationBatchOutput>

    suspend fun translateSingle(draft: QuestionDraft): Result<QuestionDraft>
}

class TranslationFailureException(
    message: String,
    val partialDrafts: List<QuestionDraft>,
    val titleEn: String = "",
    val titleBn: String = "",
    val instructionsEn: String = "",
    val instructionsBn: String = "",
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val sourceLanguage: String = "English",
    val targetLanguage: String = "Bengali (বাংলা)",
    val engineUsed: String = "Unavailable",
    val cacheHits: Int = 0,
    cause: Throwable? = null
) : Exception(message, cause)

class AiExamExtractor(
    private val localOcrEngine: LocalOcrEngine = LocalOcrEngine(),
    private val translator: BilingualExamTranslator? = null,
    private val localTranslator: LocalTextTranslator? = MlKitOnDeviceTranslator(),
    private val translationCache: TranslationCacheStore = InMemoryTranslationCacheStore(),
    private val enableGeminiFallback: Boolean = true
) {
    fun close() {
        localTranslator?.close()
    }

    // Ultra-compact schema: minimizes output tokens by ~75% so dense pages finish inside 60s
    private val compactPageSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Detected exam title if visible, else empty"),
            "subject" to Schema.string(description = "Detected academic subject if visible, else empty"),
            "instructions" to Schema.string(description = "Exam instructions/directions if visible, else empty"),
            "lang" to Schema.string(description = "Primary language code: 'en' or 'bn'"),
            "items" to Schema.array(
                description = "All multiple-choice questions visible in this image in exact reading order",
                items = Schema.obj(
                    properties = mapOf(
                        "q" to Schema.string(description = "Question text in its original language"),
                        "a" to Schema.string(description = "Option A text"),
                        "b" to Schema.string(description = "Option B text"),
                        "c" to Schema.string(description = "Option C text"),
                        "d" to Schema.string(description = "Option D text"),
                        "m" to Schema.integer(description = "Marks (default 1)")
                    )
                )
            )
        )
    )

    private val batchTranslationSchema = Schema.obj(
        properties = mapOf(
            "titleEn" to Schema.string(description = "English exam title if applicable"),
            "titleBn" to Schema.string(description = "Bengali exam title if applicable"),
            "instructionsEn" to Schema.string(description = "English exam instructions if applicable"),
            "instructionsBn" to Schema.string(description = "Bengali exam instructions if applicable"),
            "items" to Schema.array(
                description = "Translated questions keeping index i intact",
                items = Schema.obj(
                    properties = mapOf(
                        "i" to Schema.integer(),
                        "qEn" to Schema.string(),
                        "qBn" to Schema.string(),
                        "aEn" to Schema.string(),
                        "aBn" to Schema.string(),
                        "bEn" to Schema.string(),
                        "bBn" to Schema.string(),
                        "cEn" to Schema.string(),
                        "cBn" to Schema.string(),
                        "dEn" to Schema.string(),
                        "dBn" to Schema.string()
                    )
                )
            )
        )
    )

    private val singleTranslationSchema = Schema.obj(
        properties = mapOf(
            "questionEn" to Schema.string(),
            "questionBn" to Schema.string(),
            "optionAEn" to Schema.string(),
            "optionABn" to Schema.string(),
            "optionBEn" to Schema.string(),
            "optionBBn" to Schema.string(),
            "optionCEn" to Schema.string(),
            "optionCBn" to Schema.string(),
            "optionDEn" to Schema.string(),
            "optionDBn" to Schema.string()
        )
    )

    private val compactExtractionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = compactPageSchema
                maxOutputTokens = 8192
                temperature = 0.1f
            }
        )
    }

    private val batchTranslationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = batchTranslationSchema
                maxOutputTokens = 8192
                temperature = 0.2f
            }
        )
    }

    private val singleTranslationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = singleTranslationSchema
                maxOutputTokens = 2048
            }
        )
    }

    private val cleanupSchema = Schema.obj(
        properties = mapOf(
            "items" to Schema.array(
                description = "Cleaned and formatted questions keeping index i intact",
                items = Schema.obj(
                    properties = mapOf(
                        "i" to Schema.integer(),
                        "q" to Schema.string(),
                        "a" to Schema.string(),
                        "b" to Schema.string(),
                        "c" to Schema.string(),
                        "d" to Schema.string()
                    )
                )
            )
        )
    )

    private val cleanupModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = cleanupSchema
                maxOutputTokens = 8192
                temperature = 0.1f
            }
        )
    }

    /**
     * Batched OCR processing pipeline:
     * - Segments documents into 10-page chunks.
     * - Analyzes pages within each chunk in bounded parallel coroutines (default 3 concurrent requests).
     * - Merges, deduplicates, and caps extracted content at up to 100 questions per document.
     * - Optionally executes Pass 2 bilingual EN <-> বাংলা translation when [autoTranslateBilingual] is true.
     */
    suspend fun runBatchedOcrPipeline(
        totalPages: Int,
        chunkSize: Int = OCR_PAGE_CHUNK_SIZE,
        maxParallelPages: Int = OCR_MAX_PARALLEL_PAGES,
        maxQuestionsPerDocument: Int = OCR_MAX_QUESTIONS_PER_DOC,
        autoTranslateBilingual: Boolean = true,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL,
        onProgress: (BatchOcrProgress) -> Unit = {},
        onChunkCompleted: (ExtractedExamOutput) -> Unit = {},
        extractPage: suspend (pageIndex: Int) -> Result<PageExtractionResult>
    ): Result<ExtractedExamOutput> {
        if (totalPages <= 0) {
            return Result.failure(IllegalArgumentException("No readable pages or images were provided."))
        }

        val pageChunks = segmentIntoPageChunks((0 until totalPages).toList(), chunkSize)
        val totalChunks = pageChunks.size
        val accumulatedQuestions = mutableListOf<QuestionDraft>()
        val rawSections = mutableListOf<String>()
        var detectedTitleEn = ""
        var detectedSubject = ""
        var detectedInstructions = ""
        var lastError: Throwable? = null
        var completedPages = 0
        val engineUsedSet = linkedSetOf<String>()

        for ((chunkIdx, chunkIndices) in pageChunks.withIndex()) {
            val currentDeduped = capQuestionsPerDocument(accumulatedQuestions, maxQuestionsPerDocument)
            if (currentDeduped.size >= maxQuestionsPerDocument) {
                break
            }

            val firstPageNum = chunkIndices.first() + 1
            val lastPageNum = chunkIndices.last() + 1
            onProgress(
                BatchOcrProgress(
                    chunkIndex = chunkIdx + 1,
                    totalChunks = totalChunks,
                    completedPages = completedPages,
                    totalPages = totalPages,
                    extractedCount = currentDeduped.size,
                    stageLabel = "Chunk ${chunkIdx + 1}/$totalChunks • Scanning pages $firstPageNum–$lastPageNum...",
                    averageConfidence = computeAverageConfidence(currentDeduped),
                    engineLabel = engineUsedSet.firstOrNull() ?: "ML Kit (On-Device)"
                )
            )

            val chunkResults = coroutineScope {
                val semaphore = Semaphore(maxParallelPages.coerceIn(1, 5))
                chunkIndices.map { pageIdx ->
                    async {
                        semaphore.withPermit {
                            pageIdx to extractPage(pageIdx)
                        }
                    }
                }.awaitAll()
            }.sortedBy { it.first }

            chunkResults.forEach { (pageIdx, pageResult) ->
                completedPages += 1
                pageResult.onSuccess { out ->
                    if (detectedTitleEn.isBlank() && out.suggestedTitle.isNotBlank()) {
                        detectedTitleEn = out.suggestedTitle
                    }
                    if (detectedSubject.isBlank() && out.suggestedSubject.isNotBlank()) {
                        detectedSubject = out.suggestedSubject
                    }
                    if (detectedInstructions.isBlank() && out.suggestedInstructions.isNotBlank()) {
                        detectedInstructions = out.suggestedInstructions
                    }
                    engineUsedSet.add(out.engineUsed)
                    val stamped = out.questions.map { q ->
                        if (q.sourcePage <= 0) q.copy(sourcePage = pageIdx + 1) else q
                    }
                    accumulatedQuestions.addAll(stamped)
                    if (out.rawOcrSummary.isNotBlank()) {
                        rawSections.add("--- Page ${pageIdx + 1} ---\n${out.rawOcrSummary}")
                    }
                }.onFailure { err ->
                    lastError = err
                }
            }

            val chunkRawCapped = assignContinuousNumbers(
                capQuestionsPerDocument(accumulatedQuestions, maxQuestionsPerDocument)
            )
            val chunkEffectiveMode = if (subjectMode != SubjectLanguageMode.GENERAL) {
                subjectMode
            } else {
                ExamDomainHelpers.inferSubjectLanguageMode(detectedSubject)
            }
            val chunkCapped = chunkRawCapped.map { ExamDomainHelpers.sanitizeDraftForMode(it, chunkEffectiveMode) }
            val chunkAvgConf = computeAverageConfidence(chunkCapped)
            val engineLabel = if (engineUsedSet.isEmpty()) "ML Kit (On-Device)" else engineUsedSet.joinToString(" + ")
            val resolvedTitleRaw = detectedTitleEn.ifBlank {
                if (chunkEffectiveMode == SubjectLanguageMode.BENGALI_SUBJECT) "বাংলা পরীক্ষা" else "Extracted Exam"
            }
            val provisionalTitleEn = if (chunkEffectiveMode == SubjectLanguageMode.BENGALI_SUBJECT) "" else resolvedTitleRaw
            val provisionalTitleBn = when {
                chunkEffectiveMode == SubjectLanguageMode.ENGLISH_SUBJECT -> ""
                chunkEffectiveMode == SubjectLanguageMode.BENGALI_SUBJECT -> resolvedTitleRaw
                autoTranslateBilingual && containsBengaliScript(resolvedTitleRaw) -> resolvedTitleRaw
                else -> ""
            }
            if (chunkCapped.isNotEmpty()) {
                onChunkCompleted(
                    ExtractedExamOutput(
                        rawOcrText = rawSections.joinToString("\n\n"),
                        suggestedTitleEn = provisionalTitleEn,
                        suggestedTitleBn = provisionalTitleBn,
                        suggestedSubject = detectedSubject.ifBlank {
                            when (chunkEffectiveMode) {
                                SubjectLanguageMode.BENGALI_SUBJECT -> "Bengali"
                                SubjectLanguageMode.ENGLISH_SUBJECT -> "English"
                                SubjectLanguageMode.GENERAL -> "General Studies"
                            }
                        },
                        questions = chunkCapped,
                        averageConfidence = chunkAvgConf,
                        pagesProcessed = completedPages,
                        engineUsed = engineLabel
                    )
                )
            }

            val limitLabel = if (maxQuestionsPerDocument >= 10_000) "Qs" else "/$maxQuestionsPerDocument Qs"
            onProgress(
                BatchOcrProgress(
                    chunkIndex = chunkIdx + 1,
                    totalChunks = totalChunks,
                    completedPages = completedPages,
                    totalPages = totalPages,
                    extractedCount = chunkCapped.size,
                    stageLabel = "Chunk ${chunkIdx + 1}/$totalChunks complete • ${chunkCapped.size}$limitLabel ($completedPages/$totalPages pages)",
                    averageConfidence = chunkAvgConf,
                    engineLabel = engineLabel
                )
            )
        }

        val cappedQuestions = assignContinuousNumbers(
            capQuestionsPerDocument(accumulatedQuestions, maxQuestionsPerDocument)
        )
        if (cappedQuestions.isEmpty()) {
            return Result.failure(
                lastError ?: IllegalStateException("No questions could be extracted from the uploaded pages.")
            )
        }

        val effectiveMode = if (subjectMode != SubjectLanguageMode.GENERAL) {
            subjectMode
        } else {
            ExamDomainHelpers.inferSubjectLanguageMode(detectedSubject)
        }
        val shouldTranslate = autoTranslateBilingual && (effectiveMode == SubjectLanguageMode.GENERAL)

        val avgConf = computeAverageConfidence(cappedQuestions)
        val finalEngineLabel = if (engineUsedSet.isEmpty()) "ML Kit (On-Device)" else engineUsedSet.joinToString(" + ")
        val detectedHeaderTitle = detectedTitleEn.trim()
        val rawInstructionsClean = detectedInstructions.trim()
        var finalTitleEn = when (effectiveMode) {
            SubjectLanguageMode.BENGALI_SUBJECT -> ""
            else -> detectedHeaderTitle.ifBlank { "Extracted Exam" }
        }
        var finalTitleBn = when (effectiveMode) {
            SubjectLanguageMode.BENGALI_SUBJECT -> detectedHeaderTitle.ifBlank { "বাংলা পরীক্ষা" }
            else -> ""
        }
        var finalInstructionsEn = when (effectiveMode) {
            SubjectLanguageMode.BENGALI_SUBJECT -> ""
            SubjectLanguageMode.ENGLISH_SUBJECT -> rawInstructionsClean.ifBlank { ExamDomainHelpers.DEFAULT_INSTRUCTIONS_EN }
            SubjectLanguageMode.GENERAL -> {
                if (containsBengaliScript(rawInstructionsClean)) "" else rawInstructionsClean.ifBlank { ExamDomainHelpers.DEFAULT_INSTRUCTIONS_EN }
            }
        }
        var finalInstructionsBn = when (effectiveMode) {
            SubjectLanguageMode.BENGALI_SUBJECT -> rawInstructionsClean.ifBlank { ExamDomainHelpers.DEFAULT_INSTRUCTIONS_BN }
            SubjectLanguageMode.ENGLISH_SUBJECT -> ""
            SubjectLanguageMode.GENERAL -> {
                if (containsBengaliScript(rawInstructionsClean)) rawInstructionsClean else ""
            }
        }

        var transSourceLang = if (cappedQuestions.any { it.questionBn.isNotBlank() && it.questionEn.isBlank() }) {
            "Bengali (বাংলা)"
        } else {
            "English"
        }
        var transTargetLang = if (transSourceLang.startsWith("Bengali")) "English" else "Bengali (বাংলা)"
        var transSuccessCount = 0
        var transFailureCount = 0
        var transError: String? = null
        var transEngineUsed = if (shouldTranslate) "Local (On-Device)" else "Disabled"
        var transCacheHits = 0

        val finalQuestions = if (shouldTranslate) {
            onProgress(
                BatchOcrProgress(
                    chunkIndex = totalChunks,
                    totalChunks = totalChunks,
                    completedPages = completedPages,
                    totalPages = totalPages,
                    extractedCount = cappedQuestions.size,
                    stageLabel = "Generating EN ↔ বাংলা versions (${cappedQuestions.size} questions)...",
                    averageConfidence = avgConf,
                    engineLabel = finalEngineLabel
                )
            )
            val translatedRes = translateExamBilingualBatch(
                rawTitle = detectedHeaderTitle.ifBlank { "Extracted Exam" },
                rawInstructions = rawInstructionsClean.ifBlank { ExamDomainHelpers.DEFAULT_INSTRUCTIONS_EN },
                drafts = cappedQuestions,
                subjectMode = effectiveMode
            )
            if (translatedRes.isSuccess) {
                val batchOut = translatedRes.getOrThrow()
                if (batchOut.titleEn.isNotBlank()) {
                    finalTitleEn = batchOut.titleEn
                } else if (containsBengaliScript(finalTitleEn)) {
                    finalTitleEn = detectedHeaderTitle.ifBlank { "Extracted Exam" }
                }
                finalTitleBn = batchOut.titleBn.ifBlank {
                    if (containsBengaliScript(detectedHeaderTitle)) detectedHeaderTitle else ""
                }
                if (batchOut.instructionsEn.isNotBlank()) {
                    finalInstructionsEn = batchOut.instructionsEn
                }
                if (batchOut.instructionsBn.isNotBlank()) {
                    finalInstructionsBn = batchOut.instructionsBn
                }
                transSourceLang = batchOut.sourceLanguage
                transTargetLang = batchOut.targetLanguage
                transSuccessCount = batchOut.successCount
                transFailureCount = batchOut.failureCount
                transEngineUsed = batchOut.engineUsed
                transCacheHits = batchOut.cacheHits
                transError = null
                batchOut.drafts
            } else {
                val err = translatedRes.exceptionOrNull()
                val ex = err as? TranslationFailureException
                transError = err?.localizedMessage ?: ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
                transSourceLang = ex?.sourceLanguage ?: transSourceLang
                transTargetLang = ex?.targetLanguage ?: transTargetLang
                transSuccessCount = ex?.successCount ?: 0
                transFailureCount = (ex?.failureCount ?: cappedQuestions.size).coerceAtLeast(1)
                transEngineUsed = ex?.engineUsed ?: "Unavailable"
                transCacheHits = ex?.cacheHits ?: 0
                if (ex != null && ex.titleEn.isNotBlank()) finalTitleEn = ex.titleEn
                if (ex != null && ex.titleBn.isNotBlank()) finalTitleBn = ex.titleBn
                if (ex != null && ex.instructionsEn.isNotBlank()) finalInstructionsEn = ex.instructionsEn
                if (ex != null && ex.instructionsBn.isNotBlank()) finalInstructionsBn = ex.instructionsBn
                ex?.partialDrafts?.takeIf { it.size == cappedQuestions.size } ?: cappedQuestions
            }
        } else {
            cappedQuestions.map { ExamDomainHelpers.sanitizeDraftForMode(it, effectiveMode) }
        }

        val finalSubject = detectedSubject.ifBlank {
            when (effectiveMode) {
                SubjectLanguageMode.BENGALI_SUBJECT -> "Bengali"
                SubjectLanguageMode.ENGLISH_SUBJECT -> "English"
                SubjectLanguageMode.GENERAL -> "General Studies"
            }
        }

        return Result.success(
            ExtractedExamOutput(
                rawOcrText = rawSections.joinToString("\n\n"),
                suggestedTitleEn = finalTitleEn,
                suggestedTitleBn = if (effectiveMode == SubjectLanguageMode.ENGLISH_SUBJECT) "" else finalTitleBn,
                suggestedSubject = finalSubject,
                questions = finalQuestions,
                averageConfidence = avgConf,
                pagesProcessed = completedPages,
                engineUsed = finalEngineLabel,
                suggestedInstructionsEn = if (effectiveMode == SubjectLanguageMode.BENGALI_SUBJECT) "" else finalInstructionsEn,
                suggestedInstructionsBn = if (effectiveMode == SubjectLanguageMode.ENGLISH_SUBJECT) "" else finalInstructionsBn,
                translationSourceLanguage = transSourceLang,
                translationTargetLanguage = transTargetLang,
                translationSuccessCount = transSuccessCount,
                translationFailureCount = transFailureCount,
                translationError = transError,
                translationEngineUsed = transEngineUsed,
                translationCacheHits = transCacheHits
            )
        )
    }

    /**
     * Local-first page extraction (zero Gemini quota dependency):
     * 1. Runs on-device ML Kit OCR first (unlimited usage, offline-ready).
     * 2. If denseMode == true or < 2 questions found on full page, splits into 3 overlapping vertical bands locally.
     * 3. Falls back to Gemini Vision ONLY when local OCR produces zero questions (e.g. non-Latin script/handwriting).
     */
    suspend fun extractSinglePage(
        bitmap: Bitmap,
        pageIndex: Int,
        sourceLabel: String,
        denseMode: Boolean = false,
        startingQuestionNumber: Int = 1,
        enableCloudVisionFallback: Boolean = true
    ): Result<PageExtractionResult> {
        // 1. Primary Unlimited On-Device Local OCR
        var localFailure: Throwable? = null
        var localDetectedAnyText = false
        if (!denseMode) {
            val localRes = localOcrEngine.extractSinglePage(
                bitmap = bitmap,
                pageIndex = pageIndex,
                startingQuestionNumber = startingQuestionNumber
            )
            if (localRes.isSuccess) {
                val localData = localRes.getOrThrow()
                if (localData.rawOcrSummary.isNotBlank()) localDetectedAnyText = true
                if (localData.questions.size >= 2) {
                    return Result.success(localData)
                }
                if (localData.questions.isNotEmpty() && !enableCloudVisionFallback) {
                    return Result.success(localData)
                }
            } else {
                val err = localRes.exceptionOrNull()
                if (err is CancellationException && err !is TimeoutCancellationException) {
                    throw err
                }
                localFailure = err
            }
        }

        // 2. Local 3-Band Overlapping Tiling (handles 40-100 Qs/page locally without Gemini quota)
        val bands = splitBitmapIntoOverlappingBands(bitmap, bandCount = 3, overlapFraction = 0.10f)
        val localBandCombined = mutableListOf<QuestionDraft>()
        val localRawSummaries = mutableListOf<String>()
        var localTitle = ""
        var localSubject = ""
        var localLang = "en"

        bands.forEachIndexed { _, bandBmp ->
            try {
                val bandRes = localOcrEngine.extractSinglePage(
                    bitmap = bandBmp,
                    pageIndex = pageIndex,
                    startingQuestionNumber = startingQuestionNumber + localBandCombined.size
                )
                bandRes.onSuccess { out ->
                    if (out.rawOcrSummary.isNotBlank()) localDetectedAnyText = true
                    if (localTitle.isBlank() && out.suggestedTitle.isNotBlank()) localTitle = out.suggestedTitle
                    if (localSubject.isBlank() && out.suggestedSubject.isNotBlank()) localSubject = out.suggestedSubject
                    if (out.sourceLanguage == "bn") localLang = "bn"
                    localBandCombined.addAll(out.questions)
                    if (out.rawOcrSummary.isNotBlank()) localRawSummaries.add(out.rawOcrSummary)
                }.onFailure { err ->
                    if (err is CancellationException && err !is TimeoutCancellationException) {
                        throw err
                    }
                    if (localFailure == null) localFailure = err
                }
            } finally {
                if (bandBmp != bitmap && !bandBmp.isRecycled) {
                    bandBmp.recycle()
                }
            }
        }

        val localDeduped = assignContinuousNumbers(
            mergeAndDeduplicateQuestions(localBandCombined),
            startNumber = startingQuestionNumber
        )
        if (localDeduped.isNotEmpty()) {
            val avgConf = computeAverageConfidence(localDeduped)
            return Result.success(
                PageExtractionResult(
                    pageIndex = pageIndex,
                    suggestedTitle = localTitle,
                    suggestedSubject = localSubject,
                    sourceLanguage = localLang,
                    questions = localDeduped,
                    rawOcrSummary = localRawSummaries.joinToString("\n").ifBlank {
                        formatRawOcrSummary(localDeduped, localLang)
                    },
                    averageConfidence = avgConf,
                    engineUsed = "ML Kit (On-Device)"
                )
            )
        }

        if (!enableCloudVisionFallback) {
            return Result.failure(
                localFailure ?: IllegalStateException(
                    if (localDetectedAnyText) {
                        "Local OCR read text on page ${pageIndex + 1}, but no structured questions/options (A-D) matched."
                    } else {
                        "Local OCR found no readable text on page ${pageIndex + 1}. Ensure sharp focus and upright orientation."
                    }
                )
            )
        }

        // 3. Optional Gemini Vision fallback ONLY if local ML Kit detected 0 questions (e.g., handwritten / pure Bengali)
        var cloudFullError: Throwable? = null
        if (!denseMode) {
            val fullRes = extractSingleBand(
                bitmap = bitmap,
                hint = "$sourceLabel page ${pageIndex + 1}",
                timeoutMs = 60_000L
            )
            if (fullRes.isSuccess) {
                val data = fullRes.getOrThrow()
                if (data.questions.isNotEmpty()) {
                    val stamped = assignContinuousNumbers(
                        data.questions.map { it.copy(sourcePage = pageIndex + 1, ocrConfidence = 0.90f, origin = "ocr") },
                        startNumber = startingQuestionNumber
                    )
                    return Result.success(
                        data.copy(
                            pageIndex = pageIndex,
                            questions = stamped,
                            averageConfidence = 0.90f,
                            engineUsed = "Gemini Vision Assist"
                        )
                    )
                }
            } else {
                val err = fullRes.exceptionOrNull()
                if (err is CancellationException && err !is TimeoutCancellationException) {
                    throw err
                }
                cloudFullError = err
                Log.w(TAG, "Cloud vision fallback skipped/failed on page ${pageIndex + 1}", err)
            }
        }

        val aiBands = splitBitmapIntoOverlappingBands(bitmap, bandCount = 3, overlapFraction = 0.10f)
        val bandResults = coroutineScope {
            aiBands.mapIndexed { bandIdx, bandBmp ->
                async {
                    try {
                        bandIdx to extractSingleBand(
                            bitmap = bandBmp,
                            hint = "$sourceLabel page ${pageIndex + 1} (section ${bandIdx + 1}/${aiBands.size})",
                            timeoutMs = 60_000L
                        )
                    } finally {
                        if (bandBmp != bitmap && !bandBmp.isRecycled) {
                            bandBmp.recycle()
                        }
                    }
                }
            }.awaitAll()
        }.sortedBy { it.first }

        val combined = mutableListOf<QuestionDraft>()
        var detectedTitle = ""
        var detectedSubject = ""
        var detectedLang = "en"
        var lastError: Throwable? = null

        bandResults.forEach { (_, bandRes) ->
            bandRes.onSuccess { out ->
                if (detectedTitle.isBlank() && out.suggestedTitle.isNotBlank()) detectedTitle = out.suggestedTitle
                if (detectedSubject.isBlank() && out.suggestedSubject.isNotBlank()) detectedSubject = out.suggestedSubject
                if (out.sourceLanguage == "bn") detectedLang = "bn"
                combined.addAll(out.questions.map { it.copy(sourcePage = pageIndex + 1, ocrConfidence = 0.90f, origin = "ocr") })
            }.onFailure { err ->
                lastError = err
            }
        }

        val deduped = assignContinuousNumbers(mergeAndDeduplicateQuestions(combined), startNumber = startingQuestionNumber)
        if (deduped.isEmpty()) {
            val cloudErr = lastError ?: cloudFullError
            val detailedMessage = buildString {
                append("Page ${pageIndex + 1}: ")
                when {
                    localFailure != null -> append("On-device OCR error (${localFailure.localizedMessage ?: "engine failed"}). ")
                    localDetectedAnyText -> append("OCR read text but could not detect numbered Qs + Options A-D. ")
                    else -> append("No readable text detected on page. ")
                }
                if (cloudErr != null) {
                    append("Cloud Vision fallback: ${cloudErr.localizedMessage ?: "unavailable"}.")
                }
            }.trim()
            return Result.failure(IllegalStateException(detailedMessage))
        }

        return Result.success(
            PageExtractionResult(
                pageIndex = pageIndex,
                suggestedTitle = detectedTitle,
                suggestedSubject = detectedSubject,
                sourceLanguage = detectedLang,
                questions = deduped,
                rawOcrSummary = formatRawOcrSummary(deduped, detectedLang),
                averageConfidence = 0.90f,
                engineUsed = "Gemini Vision Assist"
            )
        )
    }

    private suspend fun extractSingleBand(
        bitmap: Bitmap,
        hint: String,
        timeoutMs: Long = 60_000L
    ): Result<PageExtractionResult> {
        return try {
            val rawBuilder = StringBuilder()
            withTimeout(timeoutMs) {
                compactExtractionModel.generateContentStream(
                    content {
                        text(
                            """
                            Extract EVERY multiple-choice question and its 4 options (A, B, C, D) from this $hint.
                            Rules:
                            - Keep exact original language (do NOT translate).
                            - Handle 1-column or 2-column option layouts carefully (e.g., a/b on top row, c/d below).
                            - Preserve question text, math symbols, and units; strip redundant "a)" / "b)" prefixes from option text.
                            - Skip watermarks and headers/footers that are not questions.
                            - If an option is missing on a cut edge, leave empty string "".
                            - Output compact JSON matching the schema.
                            """.trimIndent()
                        )
                        image(bitmap)
                    }
                ).collect { chunk ->
                    chunk.text?.let { rawBuilder.append(it) }
                }
            }

            val jsonText = rawBuilder.toString().trim()
            if (jsonText.isEmpty()) {
                return Result.failure(IllegalStateException("AI returned an empty OCR response."))
            }
            val parsed = parseCompactExtractionJson(jsonText)
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "OCR band timed out ($hint)", e)
            Result.failure(Exception("OCR timed out after 60 seconds on $hint. Retrying with tiled sections or check connection."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "OCR band failed ($hint)", e)
            Result.failure(Exception(e.localizedMessage ?: "AI OCR extraction failed."))
        }
    }

    /**
     * Convenience wrapper running the 10-page chunk parallel pipeline over pre-decoded bitmaps.
     */
    suspend fun extractQuestionsFromBitmaps(
        bitmaps: List<Bitmap>,
        sourceLabel: String,
        autoTranslateBilingual: Boolean = true,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL
    ): Result<ExtractedExamOutput> {
        return runBatchedOcrPipeline(
            totalPages = bitmaps.size,
            chunkSize = OCR_PAGE_CHUNK_SIZE,
            maxParallelPages = OCR_MAX_PARALLEL_PAGES,
            maxQuestionsPerDocument = OCR_MAX_QUESTIONS_PER_DOC,
            autoTranslateBilingual = autoTranslateBilingual,
            subjectMode = subjectMode
        ) { pageIdx ->
            extractSinglePage(bitmaps[pageIdx], pageIdx, sourceLabel, denseMode = false)
        }
    }

    /**
     * Optional Gemini enhancement for OCR correction, punctuation cleanup, and option formatting.
     * Preserves all IDs, answer keys, question numbers, and source pages. Degrades cleanly on quota/offline errors.
     */
    suspend fun polishDraftsWithGemini(
        drafts: List<QuestionDraft>,
        rawOcrText: String = ""
    ): Result<List<QuestionDraft>> {
        if (drafts.isEmpty()) return Result.success(drafts)
        return try {
            val result = drafts.toMutableList()
            val chunkSize = 15
            var anyUpdated = false
            var lastErr: Throwable? = null

            for (start in drafts.indices step chunkSize) {
                val end = (start + chunkSize).coerceAtMost(drafts.size)
                val slice = drafts.subList(start, end)
                val inputArr = JSONArray().apply {
                    slice.forEachIndexed { localIdx, d ->
                        put(
                            JSONObject().apply {
                                put("i", localIdx)
                                put("q", d.questionEn.ifBlank { d.questionBn })
                                put("a", d.optionAEn.ifBlank { d.optionABn })
                                put("b", d.optionBEn.ifBlank { d.optionBBn })
                                put("c", d.optionCEn.ifBlank { d.optionCBn })
                                put("d", d.optionDEn.ifBlank { d.optionDBn })
                            }
                        )
                    }
                }
                try {
                    val raw = StringBuilder()
                    withTimeout(45_000L) {
                        cleanupModel.generateContentStream(
                            """
                            Clean up OCR typos, spacing errors, broken line wraps, and stray option prefixes in these multiple-choice questions.
                            Keep exact original language (do NOT translate), preserve numbers/formulas/symbols, and preserve index "i".
                            ${if (rawOcrText.isNotBlank()) "Context snippet (optional):\n${rawOcrText.take(1500)}" else ""}
                            Input JSON:
                            $inputArr
                            """.trimIndent()
                        ).collect { chunk ->
                            chunk.text?.let { raw.append(it) }
                        }
                    }
                    val root = JSONObject(raw.toString().trim())
                    val arr = root.optJSONArray("items")
                    if (arr != null) {
                        for (k in 0 until arr.length()) {
                            val obj = arr.optJSONObject(k) ?: continue
                            val localIdx = obj.optInt("i", -1)
                            if (localIdx in slice.indices) {
                                val orig = slice[localIdx]
                                val cleanedQ = obj.optString("q", "").trim()
                                val cleanedA = obj.optString("a", "").trim()
                                val cleanedB = obj.optString("b", "").trim()
                                val cleanedC = obj.optString("c", "").trim()
                                val cleanedD = obj.optString("d", "").trim()
                                val isBnPrimary = orig.questionEn.isBlank() && orig.questionBn.isNotBlank()
                                result[start + localIdx] = if (isBnPrimary) {
                                    orig.copy(
                                        questionBn = cleanedQ.ifBlank { orig.questionBn },
                                        optionABn = cleanedA.ifBlank { orig.optionABn },
                                        optionBBn = cleanedB.ifBlank { orig.optionBBn },
                                        optionCBn = cleanedC.ifBlank { orig.optionCBn },
                                        optionDBn = cleanedD.ifBlank { orig.optionDBn },
                                        ocrConfidence = maxOf(orig.ocrConfidence, 0.92f)
                                    )
                                } else {
                                    orig.copy(
                                        questionEn = cleanedQ.ifBlank { orig.questionEn },
                                        optionAEn = cleanedA.ifBlank { orig.optionAEn },
                                        optionBEn = cleanedB.ifBlank { orig.optionBEn },
                                        optionCEn = cleanedC.ifBlank { orig.optionCEn },
                                        optionDEn = cleanedD.ifBlank { orig.optionDEn },
                                        ocrConfidence = maxOf(orig.ocrConfidence, 0.92f)
                                    )
                                }
                                anyUpdated = true
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastErr = e
                    Log.w(TAG, "AI cleanup chunk $start..$end failed", e)
                }
            }

            if (anyUpdated) {
                Result.success(result)
            } else {
                Result.failure(lastErr ?: IllegalStateException("Gemini AI cleanup unavailable — local OCR questions preserved."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private val defaultGeminiTranslator: BilingualExamTranslator by lazy {
        object : BilingualExamTranslator {
            override suspend fun translateBatch(
                rawTitle: String,
                rawInstructions: String,
                drafts: List<QuestionDraft>,
                includeHeader: Boolean
            ): Result<TranslationBatchOutput> {
                val inputJson = JSONArray().apply {
                    drafts.forEachIndexed { localIdx, d ->
                        put(
                            JSONObject().apply {
                                put("i", localIdx)
                                put("qEn", d.questionEn)
                                put("qBn", d.questionBn)
                                put("aEn", d.optionAEn)
                                put("aBn", d.optionABn)
                                put("bEn", d.optionBEn)
                                put("bBn", d.optionBBn)
                                put("cEn", d.optionCEn)
                                put("cBn", d.optionCBn)
                                put("dEn", d.optionDEn)
                                put("dBn", d.optionDBn)
                            }
                        )
                    }
                }
                return try {
                    val raw = StringBuilder()
                    withTimeout(60_000L) {
                        batchTranslationModel.generateContentStream(
                            """
                            Ensure EVERY question and its 4 options have BOTH complete scholarly English (En) AND Bengali (বাংলা, Bn) versions:
                            - If source is English -> translate accurately into natural academic Bengali.
                            - If source is Bengali -> translate accurately into natural academic English.
                            - Keep numbering, marks, math formulas, symbols, and scientific terms intact. Preserve exact index "i".
                            ${if (includeHeader) "Also provide BOTH English and Bengali for:\n- \"titleEn\" and \"titleBn\" from title: $rawTitle\n- \"instructionsEn\" and \"instructionsBn\" from instructions: $rawInstructions" else ""}
                            Input JSON:
                            $inputJson
                            """.trimIndent()
                        ).collect { chunk ->
                            chunk.text?.let { raw.append(it) }
                        }
                    }
                    val rawStr = raw.toString().trim()
                    if (rawStr.isEmpty()) {
                        return Result.failure(IllegalStateException("Gemini returned an empty translation response."))
                    }
                    val root = JSONObject(rawStr)
                    val arr = root.optJSONArray("items")
                        ?: return Result.failure(IllegalStateException("Gemini translation response missing 'items' array."))
                    val outDrafts = drafts.toMutableList()
                    for (k in 0 until arr.length()) {
                        val obj = arr.optJSONObject(k) ?: continue
                        val localIdx = obj.optInt("i", -1)
                        if (localIdx in drafts.indices) {
                            val orig = drafts[localIdx]
                            outDrafts[localIdx] = orig.copy(
                                questionEn = obj.optString("qEn", "").trim().ifBlank { orig.questionEn },
                                questionBn = obj.optString("qBn", "").trim().ifBlank { orig.questionBn },
                                optionAEn = obj.optString("aEn", "").trim().ifBlank { orig.optionAEn },
                                optionABn = obj.optString("aBn", "").trim().ifBlank { orig.optionABn },
                                optionBEn = obj.optString("bEn", "").trim().ifBlank { orig.optionBEn },
                                optionBBn = obj.optString("bBn", "").trim().ifBlank { orig.optionBBn },
                                optionCEn = obj.optString("cEn", "").trim().ifBlank { orig.optionCEn },
                                optionCBn = obj.optString("cBn", "").trim().ifBlank { orig.optionCBn },
                                optionDEn = obj.optString("dEn", "").trim().ifBlank { orig.optionDEn },
                                optionDBn = obj.optString("dBn", "").trim().ifBlank { orig.optionDBn }
                            )
                        }
                    }
                    val outTitleEn = if (includeHeader) root.optString("titleEn", "").trim().ifBlank { rawTitle.takeIf { !containsBengaliScript(it) }.orEmpty() } else ""
                    val outTitleBn = if (includeHeader) root.optString("titleBn", "").trim().ifBlank { rawTitle.takeIf { containsBengaliScript(it) }.orEmpty() } else ""
                    val outInstrEn = if (includeHeader) root.optString("instructionsEn", "").trim().ifBlank { rawInstructions.takeIf { !containsBengaliScript(it) }.orEmpty() } else ""
                    val outInstrBn = if (includeHeader) root.optString("instructionsBn", "").trim().ifBlank { rawInstructions.takeIf { containsBengaliScript(it) }.orEmpty() } else ""
                    Result.success(
                        TranslationBatchOutput(
                            titleEn = outTitleEn,
                            titleBn = outTitleBn,
                            instructionsEn = outInstrEn,
                            instructionsBn = outInstrBn,
                            drafts = outDrafts
                        )
                    )
                } catch (e: TimeoutCancellationException) {
                    Result.failure(Exception("Translation timed out after 60 seconds."))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(Exception(e.localizedMessage ?: "Gemini batch translation failed.", e))
                }
            }

            override suspend fun translateSingle(draft: QuestionDraft): Result<QuestionDraft> {
                return try {
                    val response = withTimeout(45_000L) {
                        singleTranslationModel.generateContent(
                            """
                            Translate and complete both English and Bengali (বাংলা) versions of this exam question and its 4 options.
                            If source is English, create Bengali translation; if source is Bengali, create English translation.
                            Preserve mathematical symbols, units, numbering, and academic tone.
                            
                            Input:
                            Question EN: ${draft.questionEn}
                            Question BN: ${draft.questionBn}
                            A EN: ${draft.optionAEn} | A BN: ${draft.optionABn}
                            B EN: ${draft.optionBEn} | B BN: ${draft.optionBBn}
                            C EN: ${draft.optionCEn} | C BN: ${draft.optionCBn}
                            D EN: ${draft.optionDEn} | D BN: ${draft.optionDBn}
                            """.trimIndent()
                        )
                    }
                    val jsonText = response.text?.trim()
                        ?: return Result.failure(IllegalStateException("AI returned an empty translation."))
                    if (jsonText.isEmpty()) {
                        return Result.failure(IllegalStateException("AI returned an empty translation."))
                    }
                    val json = JSONObject(jsonText)
                    Result.success(
                        draft.copy(
                            questionEn = json.optString("questionEn", "").trim().ifBlank { draft.questionEn },
                            questionBn = json.optString("questionBn", "").trim().ifBlank { draft.questionBn },
                            optionAEn = json.optString("optionAEn", "").trim().ifBlank { draft.optionAEn },
                            optionABn = json.optString("optionABn", "").trim().ifBlank { draft.optionABn },
                            optionBEn = json.optString("optionBEn", "").trim().ifBlank { draft.optionBEn },
                            optionBBn = json.optString("optionBBn", "").trim().ifBlank { draft.optionBBn },
                            optionCEn = json.optString("optionCEn", "").trim().ifBlank { draft.optionCEn },
                            optionCBn = json.optString("optionCBn", "").trim().ifBlank { draft.optionCBn },
                            optionDEn = json.optString("optionDEn", "").trim().ifBlank { draft.optionDEn },
                            optionDBn = json.optString("optionDBn", "").trim().ifBlank { draft.optionDBn }
                        )
                    )
                } catch (e: TimeoutCancellationException) {
                    Log.e(TAG, "Bilingual translation timed out", e)
                    Result.failure(Exception("Translation timed out. Please try again.", e))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Bilingual translation failed", e)
                    Result.failure(Exception(e.localizedMessage ?: "Bilingual translation failed.", e))
                }
            }
        }
    }

    private val geminiFallbackTranslator: BilingualExamTranslator
        get() = translator ?: defaultGeminiTranslator

    private class HybridStats {
        var localFieldCount = 0
        var cacheHitCount = 0
        var geminiFieldCount = 0
        var localFailedOnce = false
        var localErrorMsg: String? = null
    }

    /**
     * Hybrid field translation obeying strict priority:
     * 1. Local On-Device Translation ([localTranslator])
     * 2. Cached Translation ([translationCache])
     * (3. Optional Gemini Fallback is batched afterward ONLY for fields still missing.)
     */
    private suspend fun translateFieldLocalThenCache(
        sourceText: String,
        srcLang: String,
        tgtLang: String,
        stats: HybridStats
    ): String {
        val clean = sourceText.trim()
        if (clean.isEmpty()) return ""
        if (!clean.any { it.isLetter() }) return clean

        // Priority 1: Local On-Device Translation
        val local = localTranslator
        if (local != null && !stats.localFailedOnce) {
            val localRes = local.translateText(clean, srcLang, tgtLang)
            if (localRes.isSuccess) {
                val out = localRes.getOrThrow().trim()
                if (out.isNotEmpty()) {
                    stats.localFieldCount += 1
                    translationCache.put(srcLang, tgtLang, clean, out, "Local (On-Device)")
                    return out
                }
            } else {
                stats.localFailedOnce = true
                if (stats.localErrorMsg == null) {
                    stats.localErrorMsg = localRes.exceptionOrNull()?.localizedMessage
                }
            }
        }

        // Priority 2: Cached Translation (never calls Gemini if identical text was translated before)
        val cached = translationCache.get(srcLang, tgtLang, clean)
        if (!cached.isNullOrBlank()) {
            stats.cacheHitCount += 1
            return cached
        }

        return ""
    }

    private suspend fun translatePairLocalThenCache(
        enText: String,
        bnText: String,
        stats: HybridStats
    ): Pair<String, String> {
        val cleanEn = enText.trim()
        val cleanBn = bnText.trim()
        return when {
            cleanEn.isNotEmpty() && cleanBn.isEmpty() -> {
                val translatedBn = translateFieldLocalThenCache(cleanEn, "en", "bn", stats)
                cleanEn to translatedBn
            }
            cleanBn.isNotEmpty() && cleanEn.isEmpty() -> {
                val translatedEn = translateFieldLocalThenCache(cleanBn, "bn", "en", stats)
                translatedEn to cleanBn
            }
            else -> cleanEn to cleanBn
        }
    }

    private suspend fun translateDraftLocalThenCache(
        draft: QuestionDraft,
        stats: HybridStats
    ): QuestionDraft {
        val (qEn, qBn) = translatePairLocalThenCache(draft.questionEn, draft.questionBn, stats)
        val (aEn, aBn) = translatePairLocalThenCache(draft.optionAEn, draft.optionABn, stats)
        val (bEn, bBn) = translatePairLocalThenCache(draft.optionBEn, draft.optionBBn, stats)
        val (cEn, cBn) = translatePairLocalThenCache(draft.optionCEn, draft.optionCBn, stats)
        val (dEn, dBn) = translatePairLocalThenCache(draft.optionDEn, draft.optionDBn, stats)
        return draft.copy(
            questionEn = qEn,
            questionBn = qBn,
            optionAEn = aEn,
            optionABn = aBn,
            optionBEn = bEn,
            optionBBn = bBn,
            optionCEn = cEn,
            optionCBn = cBn,
            optionDEn = dEn,
            optionDBn = dBn
        )
    }

    private suspend fun cacheDraftTranslations(
        orig: QuestionDraft,
        translated: QuestionDraft,
        engineUsed: String
    ) {
        suspend fun storePair(origEn: String, origBn: String, outEn: String, outBn: String) {
            if (origEn.isNotBlank() && origBn.isBlank() && outBn.isNotBlank()) {
                translationCache.put("en", "bn", origEn, outBn, engineUsed)
            } else if (origBn.isNotBlank() && origEn.isBlank() && outEn.isNotBlank()) {
                translationCache.put("bn", "en", origBn, outEn, engineUsed)
            }
        }
        storePair(orig.questionEn, orig.questionBn, translated.questionEn, translated.questionBn)
        storePair(orig.optionAEn, orig.optionABn, translated.optionAEn, translated.optionABn)
        storePair(orig.optionBEn, orig.optionBBn, translated.optionBEn, translated.optionBBn)
        storePair(orig.optionCEn, orig.optionCBn, translated.optionCEn, translated.optionCBn)
        storePair(orig.optionDEn, orig.optionDBn, translated.optionDEn, translated.optionDBn)
    }

    private fun resolveHybridEngineLabel(stats: HybridStats): String {
        val usedLocal = stats.localFieldCount > 0
        val usedCache = stats.cacheHitCount > 0
        val usedGemini = stats.geminiFieldCount > 0
        return when {
            usedLocal && !usedCache && !usedGemini -> "Local (On-Device)"
            usedLocal && usedCache && !usedGemini -> "Hybrid (Local + Cache)"
            !usedLocal && usedCache && !usedGemini -> "Translation Cache"
            usedGemini && (usedLocal || usedCache) -> "Hybrid (Local + Cache + Gemini Fallback)"
            usedGemini -> "Gemini Fallback"
            else -> "Unavailable"
        }
    }

    /**
     * Hybrid Bilingual Translation Pipeline (EN <-> বাংলা):
     * 1. Local On-Device ML Kit Translation (unlimited, offline)
     * 2. Room Translation Cache (instant reuse for identical questions, never calls Gemini again)
     * 3. Optional Gemini Fallback ONLY for unresolved items
     *
     * Never blocks OCR or exam creation if Gemini quota is exceeded; reports clear status instead.
     */
    suspend fun translateExamBilingualBatch(
        rawTitle: String = "",
        rawInstructions: String = "",
        drafts: List<QuestionDraft>,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL
    ): Result<TranslationBatchOutput> {
        if (subjectMode != SubjectLanguageMode.GENERAL) {
            return Result.failure(
                IllegalStateException("Auto-translation is disabled for ${subjectMode.label} exams.")
            )
        }
        val bnPrimary = drafts.isNotEmpty() && drafts.all { it.questionBn.isNotBlank() && it.questionEn.isBlank() }
        val sourceLang = if (bnPrimary) "Bengali (বাংলা)" else "English"
        val targetLang = if (bnPrimary) "English" else "Bengali (বাংলা)"

        val effectiveInstructions = rawInstructions.trim().ifBlank {
            when {
                bnPrimary -> ExamDomainHelpers.DEFAULT_INSTRUCTIONS_BN
                drafts.any { it.questionEn.isNotBlank() } -> ExamDomainHelpers.DEFAULT_INSTRUCTIONS_EN
                else -> ""
            }
        }

        if (drafts.isEmpty() && rawTitle.isBlank() && effectiveInstructions.isBlank()) {
            return Result.success(
                TranslationBatchOutput(
                    drafts = emptyList(),
                    sourceLanguage = sourceLang,
                    targetLanguage = targetLang,
                    successCount = 0,
                    failureCount = 0,
                    engineUsed = "Local (On-Device)",
                    cacheHits = 0
                )
            )
        }

        val stats = HybridStats()
        val rawTitleClean = rawTitle.trim()
        val rawTitleIsBn = containsBengaliScript(rawTitleClean)
        val rawInstrIsBn = containsBengaliScript(effectiveInstructions)

        var translatedTitleEn = if (!rawTitleIsBn && rawTitleClean.isNotBlank()) rawTitleClean else ""
        var translatedTitleBn = if (rawTitleIsBn && rawTitleClean.isNotBlank()) rawTitleClean else ""
        var translatedInstructionsEn = if (!rawInstrIsBn && effectiveInstructions.isNotBlank()) effectiveInstructions else ""
        var translatedInstructionsBn = if (rawInstrIsBn && effectiveInstructions.isNotBlank()) effectiveInstructions else ""

        // Step 1 & Step 2: Local Translation -> Translation Cache for Title, Instructions, and every Draft
        if (rawTitleClean.isNotBlank()) {
            val (tEn, tBn) = translatePairLocalThenCache(translatedTitleEn, translatedTitleBn, stats)
            if (tEn.isNotBlank()) translatedTitleEn = tEn
            if (tBn.isNotBlank()) translatedTitleBn = tBn
        }
        if (effectiveInstructions.isNotBlank()) {
            val (iEn, iBn) = translatePairLocalThenCache(translatedInstructionsEn, translatedInstructionsBn, stats)
            if (iEn.isNotBlank()) translatedInstructionsEn = iEn
            if (iBn.isNotBlank()) translatedInstructionsBn = iBn
        }

        val result = drafts.map { draft ->
            translateDraftLocalThenCache(draft, stats)
        }.toMutableList()

        // Step 3: Optional Gemini Fallback ONLY for unresolved header or unresolved drafts
        val needsHeaderFallback = (rawTitleClean.isNotBlank() && (translatedTitleEn.isBlank() || translatedTitleBn.isBlank())) ||
            (effectiveInstructions.isNotBlank() && (translatedInstructionsEn.isBlank() || translatedInstructionsBn.isBlank()))
        val unresolvedIndices = result.indices.filter { idx -> !isDraftBilingualComplete(result[idx]) }

        var firstErrorMsg: String? = null
        var firstErrorCause: Throwable? = null
        var failedChunkItems = 0

        if ((needsHeaderFallback || unresolvedIndices.isNotEmpty()) && enableGeminiFallback) {
            val fallbackDrafts = unresolvedIndices.map { result[it] }
            val chunkSize = 12
            val ranges = if (fallbackDrafts.isEmpty()) {
                listOf(0 to 0)
            } else {
                (fallbackDrafts.indices step chunkSize).map { start ->
                    start to (start + chunkSize).coerceAtMost(fallbackDrafts.size)
                }
            }

            coroutineScope {
                val semaphore = Semaphore(2)
                ranges.mapIndexed { rangeIdx, (start, end) ->
                    async {
                        semaphore.withPermit {
                            val slice = if (fallbackDrafts.isEmpty()) emptyList() else fallbackDrafts.subList(start, end)
                            val includeHeader = rangeIdx == 0 && needsHeaderFallback
                            val res = geminiFallbackTranslator.translateBatch(
                                rawTitle = rawTitleClean,
                                rawInstructions = effectiveInstructions,
                                drafts = slice,
                                includeHeader = includeHeader
                            )
                            Triple(start, slice.size, res)
                        }
                    }
                }.awaitAll().forEach { (start, sliceSize, chunkRes) ->
                    if (chunkRes.isSuccess) {
                        val out = chunkRes.getOrThrow()
                        if (out.titleEn.isNotBlank() && translatedTitleEn.isBlank()) {
                            translatedTitleEn = out.titleEn
                            if (rawTitleIsBn && rawTitleClean.isNotBlank()) {
                                translationCache.put("bn", "en", rawTitleClean, out.titleEn, "Gemini Fallback")
                            }
                            stats.geminiFieldCount += 1
                        }
                        if (out.titleBn.isNotBlank() && translatedTitleBn.isBlank()) {
                            translatedTitleBn = out.titleBn
                            if (!rawTitleIsBn && rawTitleClean.isNotBlank()) {
                                translationCache.put("en", "bn", rawTitleClean, out.titleBn, "Gemini Fallback")
                            }
                            stats.geminiFieldCount += 1
                        }
                        if (out.instructionsEn.isNotBlank() && translatedInstructionsEn.isBlank()) {
                            translatedInstructionsEn = out.instructionsEn
                            if (rawInstrIsBn && effectiveInstructions.isNotBlank()) {
                                translationCache.put("bn", "en", effectiveInstructions, out.instructionsEn, "Gemini Fallback")
                            }
                            stats.geminiFieldCount += 1
                        }
                        if (out.instructionsBn.isNotBlank() && translatedInstructionsBn.isBlank()) {
                            translatedInstructionsBn = out.instructionsBn
                            if (!rawInstrIsBn && effectiveInstructions.isNotBlank()) {
                                translationCache.put("en", "bn", effectiveInstructions, out.instructionsBn, "Gemini Fallback")
                            }
                            stats.geminiFieldCount += 1
                        }
                        out.drafts.forEachIndexed { localIdx, translatedDraft ->
                            val unresolvedPos = start + localIdx
                            if (unresolvedPos in unresolvedIndices.indices) {
                                val globalIdx = unresolvedIndices[unresolvedPos]
                                val orig = result[globalIdx]
                                result[globalIdx] = translatedDraft
                                cacheDraftTranslations(orig, translatedDraft, "Gemini Fallback")
                                if (isDraftBilingualComplete(translatedDraft)) {
                                    stats.geminiFieldCount += 1
                                }
                            }
                        }
                    } else {
                        val err = chunkRes.exceptionOrNull()
                        failedChunkItems += sliceSize.coerceAtLeast(1)
                        if (firstErrorMsg == null) {
                            firstErrorMsg = err?.localizedMessage ?: ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
                            firstErrorCause = err
                        }
                    }
                }
            }
        } else if (needsHeaderFallback || unresolvedIndices.isNotEmpty()) {
            firstErrorMsg = stats.localErrorMsg ?: ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
        }

        var verifiedSuccessCount = 0
        var verifiedFailureCount = 0
        val missingReasons = mutableListOf<String>()

        result.forEachIndexed { idx, d ->
            if (isDraftBilingualComplete(d)) {
                verifiedSuccessCount += 1
            } else {
                verifiedFailureCount += 1
                if (missingReasons.size < 3) {
                    missingReasons.add("Q${idx + 1} missing target translation")
                }
            }
        }

        if (rawTitleClean.isNotBlank() && (translatedTitleEn.isBlank() || translatedTitleBn.isBlank())) {
            missingReasons.add("Exam title missing Bengali/English translation")
        }
        if (effectiveInstructions.isNotBlank() && (translatedInstructionsEn.isBlank() || translatedInstructionsBn.isBlank())) {
            missingReasons.add("Exam instructions missing Bengali/English translation")
        }

        val engineLabel = resolveHybridEngineLabel(stats)
        val totalFailures = maxOf(verifiedFailureCount, if (missingReasons.isNotEmpty()) 1 else 0)
        if (firstErrorMsg != null || totalFailures > 0) {
            val detailError = firstErrorMsg
                ?: "${ExamDomainHelpers.BENGALI_TRANSLATION_INCOMPLETE_MSG} (${missingReasons.joinToString("; ")})"
            return Result.failure(
                TranslationFailureException(
                    message = detailError,
                    partialDrafts = result,
                    titleEn = translatedTitleEn,
                    titleBn = translatedTitleBn,
                    instructionsEn = translatedInstructionsEn,
                    instructionsBn = translatedInstructionsBn,
                    successCount = verifiedSuccessCount,
                    failureCount = totalFailures.coerceAtLeast(failedChunkItems).coerceAtLeast(1),
                    sourceLanguage = sourceLang,
                    targetLanguage = targetLang,
                    engineUsed = engineLabel,
                    cacheHits = stats.cacheHitCount,
                    cause = firstErrorCause
                )
            )
        }

        return Result.success(
            TranslationBatchOutput(
                titleEn = translatedTitleEn,
                titleBn = translatedTitleBn,
                instructionsEn = translatedInstructionsEn,
                instructionsBn = translatedInstructionsBn,
                drafts = result,
                sourceLanguage = sourceLang,
                targetLanguage = targetLang,
                successCount = verifiedSuccessCount,
                failureCount = 0,
                engineUsed = engineLabel,
                cacheHits = stats.cacheHitCount
            )
        )
    }

    /**
     * Translates drafts between English and Bengali in chunks of 12 (up to 2 concurrent chunks).
     * Disabled automatically for single-language subjects ([SubjectLanguageMode.BENGALI_SUBJECT], [SubjectLanguageMode.ENGLISH_SUBJECT]).
     */
    suspend fun translateQuestionsBatch(
        drafts: List<QuestionDraft>,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL
    ): Result<List<QuestionDraft>> {
        if (subjectMode != SubjectLanguageMode.GENERAL) {
            return Result.failure(
                IllegalStateException("Auto-translation is disabled for ${subjectMode.label} exams.")
            )
        }
        return translateExamBilingualBatch(
            rawTitle = "",
            rawInstructions = "",
            drafts = drafts,
            subjectMode = subjectMode
        ).map { it.drafts }
    }

    suspend fun translateQuestionBilingual(
        draft: QuestionDraft,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL
    ): Result<QuestionDraft> {
        if (subjectMode != SubjectLanguageMode.GENERAL) {
            return Result.failure(
                IllegalStateException("Auto-translation is disabled for ${subjectMode.label} exams.")
            )
        }
        val stats = HybridStats()
        val afterLocalAndCache = translateDraftLocalThenCache(draft, stats)
        if (isDraftBilingualComplete(afterLocalAndCache)) {
            return Result.success(afterLocalAndCache)
        }
        if (!enableGeminiFallback) {
            return Result.failure(
                IllegalStateException(stats.localErrorMsg ?: ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG)
            )
        }
        val res = geminiFallbackTranslator.translateSingle(afterLocalAndCache)
        if (res.isFailure) return res
        val translated = res.getOrThrow()
        if (!isDraftBilingualComplete(translated)) {
            return Result.failure(
                IllegalStateException("${ExamDomainHelpers.BENGALI_TRANSLATION_INCOMPLETE_MSG} Question or options were returned empty.")
            )
        }
        cacheDraftTranslations(afterLocalAndCache, translated, "Gemini Fallback")
        return Result.success(translated)
    }

    private fun isDraftBilingualComplete(draft: QuestionDraft): Boolean {
        val hasQEn = draft.questionEn.isNotBlank()
        val hasQBn = draft.questionBn.isNotBlank()
        if (!hasQEn && !hasQBn) return true
        if (!hasQEn || !hasQBn) return false
        val aOk = (draft.optionAEn.isBlank() && draft.optionABn.isBlank()) ||
            (draft.optionAEn.isNotBlank() && draft.optionABn.isNotBlank())
        val bOk = (draft.optionBEn.isBlank() && draft.optionBBn.isBlank()) ||
            (draft.optionBEn.isNotBlank() && draft.optionBBn.isNotBlank())
        val cOk = (draft.optionCEn.isBlank() && draft.optionCBn.isBlank()) ||
            (draft.optionCEn.isNotBlank() && draft.optionCBn.isNotBlank())
        val dOk = (draft.optionDEn.isBlank() && draft.optionDBn.isBlank()) ||
            (draft.optionDEn.isNotBlank() && draft.optionDBn.isNotBlank())
        return aOk && bOk && cOk && dOk
    }

    suspend fun getPdfPageCount(context: Context, uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return@withContext Result.failure(IllegalStateException("Cannot open selected PDF file."))
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    Result.success(renderer.pageCount)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Cannot inspect PDF page count."))
        }
    }

    suspend fun renderSinglePdfPage(
        context: Context,
        uri: Uri,
        pageIndex: Int,
        targetWidth: Int = 2000
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return@withContext Result.failure(IllegalStateException("Cannot open selected PDF file."))
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    if (pageIndex < 0 || pageIndex >= renderer.pageCount) {
                        return@withContext Result.failure(IllegalArgumentException("Page $pageIndex out of bounds."))
                    }
                    renderer.openPage(pageIndex).use { page ->
                        val width = targetWidth.coerceAtLeast(1000)
                        val height = (page.height * (width.toFloat() / page.width)).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        Result.success(bitmap)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to render PDF page $pageIndex", e)
            Result.failure(Exception(e.localizedMessage ?: "Failed to read PDF page ${pageIndex + 1}."))
        }
    }

    suspend fun decodeScaledBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int = 2200
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        try {
            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }
            }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            var sampleSize = 1
            val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            if (maxSide > maxDimension) {
                while ((maxSide / sampleSize) > maxDimension) {
                    sampleSize *= 2
                }
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext Result.failure(IllegalStateException("Unable to decode selected image."))

            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded && !decoded.isRecycled) {
                decoded.recycle()
            }
            Result.success(oriented)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode image", e)
            Result.failure(Exception(e.localizedMessage ?: "Failed to load image."))
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrElse { bitmap }
    }
}

internal fun <T> segmentIntoPageChunks(
    pages: List<T>,
    chunkSize: Int = OCR_PAGE_CHUNK_SIZE
): List<List<T>> {
    if (pages.isEmpty()) return emptyList()
    return pages.chunked(chunkSize.coerceAtLeast(1))
}

internal fun capQuestionsPerDocument(
    questions: List<QuestionDraft>,
    maxQuestions: Int = OCR_MAX_QUESTIONS_PER_DOC
): List<QuestionDraft> {
    if (maxQuestions <= 0 || questions.isEmpty()) return emptyList()
    return mergeAndDeduplicateQuestions(questions).take(maxQuestions)
}

internal fun splitBitmapIntoOverlappingBands(
    source: Bitmap,
    bandCount: Int = 3,
    overlapFraction: Float = 0.10f
): List<Bitmap> {
    if (bandCount <= 1 || source.height < 400) return listOf(source)
    val height = source.height
    val width = source.width
    val sliceHeight = height.toFloat() / bandCount
    val overlapPx = (height * overlapFraction).toInt()
    val bands = mutableListOf<Bitmap>()

    for (i in 0 until bandCount) {
        val rawTop = (i * sliceHeight).toInt() - (if (i > 0) overlapPx else 0)
        val rawBottom = ((i + 1) * sliceHeight).toInt() + (if (i < bandCount - 1) overlapPx else 0)
        val top = rawTop.coerceIn(0, height - 1)
        val bottom = rawBottom.coerceIn(top + 1, height)
        bands.add(Bitmap.createBitmap(source, 0, top, width, bottom - top))
    }
    return bands
}

internal fun parseCompactExtractionJson(rawText: String): PageExtractionResult {
    val cleanText = rawText.trim()
    val rootObj = runCatching { JSONObject(cleanText) }.getOrNull()
    val title = rootObj?.optString("title", "").orEmpty()
    val subject = rootObj?.optString("subject", "").orEmpty()
    val instructions = rootObj?.optString("instructions", "").orEmpty()
    val lang = rootObj?.optString("lang", "en").orEmpty().ifBlank { "en" }
    val arr = rootObj?.optJSONArray("items")

    val drafts = mutableListOf<QuestionDraft>()
    if (arr != null) {
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { obj ->
                jsonItemToDraft(obj, lang)?.let { drafts.add(it) }
            }
        }
    } else {
        // Fallback salvage only if dense page output was truncated mid-stream
        val objRegex = Regex("""\{[^{}]*"q"\s*:[^{}]*\}""")
        objRegex.findAll(cleanText).forEach { match ->
            runCatching { JSONObject(match.value) }.getOrNull()?.let { obj ->
                jsonItemToDraft(obj, lang)?.let { drafts.add(it) }
            }
        }
    }

    return PageExtractionResult(
        pageIndex = 0,
        suggestedTitle = title,
        suggestedSubject = subject,
        sourceLanguage = lang,
        questions = drafts,
        rawOcrSummary = formatRawOcrSummary(drafts, lang),
        suggestedInstructions = instructions
    )
}

private fun jsonItemToDraft(obj: JSONObject, lang: String): QuestionDraft? {
    val qText = obj.optString("q", "").trim()
    if (qText.isBlank()) return null
    val aText = obj.optString("a", "").trim()
    val bText = obj.optString("b", "").trim()
    val cText = obj.optString("c", "").trim()
    val dText = obj.optString("d", "").trim()
    val marks = obj.optInt("m", 1).coerceIn(1, 100)
    val isBengali = lang.equals("bn", ignoreCase = true) || containsBengaliScript(qText)

    return if (isBengali) {
        QuestionDraft(
            id = "q_${UUID.randomUUID().toString().take(8)}",
            questionEn = "",
            questionBn = qText,
            optionAEn = "",
            optionABn = aText.ifBlank { "বিকল্প ক" },
            optionBEn = "",
            optionBBn = bText.ifBlank { "বিকল্প খ" },
            optionCEn = "",
            optionCBn = cText.ifBlank { "বিকল্প গ" },
            optionDEn = "",
            optionDBn = dText.ifBlank { "বিকল্প ঘ" },
            correctOption = "",
            marks = marks
        )
    } else {
        QuestionDraft(
            id = "q_${UUID.randomUUID().toString().take(8)}",
            questionEn = qText,
            questionBn = "",
            optionAEn = aText.ifBlank { "Option A" },
            optionABn = "",
            optionBEn = bText.ifBlank { "Option B" },
            optionBBn = "",
            optionCEn = cText.ifBlank { "Option C" },
            optionCBn = "",
            optionDEn = dText.ifBlank { "Option D" },
            optionDBn = "",
            correctOption = "",
            marks = marks
        )
    }
}

private fun containsBengaliScript(text: String): Boolean =
    text.any { it in '\u0980'..'\u09FF' }

internal fun mergeAndDeduplicateQuestions(items: List<QuestionDraft>): List<QuestionDraft> {
    val seen = LinkedHashMap<String, QuestionDraft>()
    items.forEach { draft ->
        val stem = normalizeQuestionStem(draft.questionEn.ifBlank { draft.questionBn })
        if (stem.isBlank()) return@forEach
        val existing = seen[stem]
        if (existing == null) {
            seen[stem] = draft
        } else {
            val existingScore = listOf(
                existing.optionAEn.ifBlank { existing.optionABn },
                existing.optionBEn.ifBlank { existing.optionBBn },
                existing.optionCEn.ifBlank { existing.optionCBn },
                existing.optionDEn.ifBlank { existing.optionDBn }
            ).count { it.isNotBlank() }
            val newScore = listOf(
                draft.optionAEn.ifBlank { draft.optionABn },
                draft.optionBEn.ifBlank { draft.optionBBn },
                draft.optionCEn.ifBlank { draft.optionCBn },
                draft.optionDEn.ifBlank { draft.optionDBn }
            ).count { it.isNotBlank() }
            if (newScore > existingScore) {
                seen[stem] = draft
            }
        }
    }
    return seen.values.toList()
}

private fun normalizeQuestionStem(text: String): String {
    return text.lowercase(Locale.US)
        .replace(Regex("""^\s*(q\.?\s*)?\d+[\.\):\-]\s*"""), "")
        .replace(Regex("""[^\p{L}\p{N}]"""), "")
        .take(90)
}

internal fun formatRawOcrSummary(questions: List<QuestionDraft>, lang: String): String {
    if (questions.isEmpty()) return ""
    return questions.mapIndexed { idx, q ->
        val num = if (q.questionNumber > 0) q.questionNumber else idx + 1
        val stem = if (lang == "bn") q.questionBn.ifBlank { q.questionEn } else q.questionEn.ifBlank { q.questionBn }
        val a = if (lang == "bn") q.optionABn.ifBlank { q.optionAEn } else q.optionAEn.ifBlank { q.optionABn }
        val b = if (lang == "bn") q.optionBBn.ifBlank { q.optionBEn } else q.optionBEn.ifBlank { q.optionBBn }
        val c = if (lang == "bn") q.optionCBn.ifBlank { q.optionCEn } else q.optionCEn.ifBlank { q.optionCBn }
        val d = if (lang == "bn") q.optionDBn.ifBlank { q.optionDEn } else q.optionDEn.ifBlank { q.optionDBn }
        "$num. $stem\n   a) $a   b) $b   c) $c   d) $d"
    }.joinToString("\n")
}

internal fun assignContinuousNumbers(
    drafts: List<QuestionDraft>,
    startNumber: Int = 1
): List<QuestionDraft> {
    var cursor = startNumber.coerceAtLeast(1)
    return drafts.map { draft ->
        if (draft.questionNumber > 0) {
            cursor = maxOf(cursor, draft.questionNumber + 1)
            draft
        } else {
            draft.copy(questionNumber = cursor++)
        }
    }
}

internal fun computeAverageConfidence(drafts: List<QuestionDraft>): Float {
    if (drafts.isEmpty()) return 1.0f
    return drafts.map { it.ocrConfidence }.average().toFloat().coerceIn(0f, 1f)
}
