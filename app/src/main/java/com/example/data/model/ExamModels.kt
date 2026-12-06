package com.example.data.model

import com.example.utils.StaffPasscodeHelper

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class UserRole(val wireValue: String, val label: String) {
    ADMIN("admin", "Administrator"),
    TEACHER("teacher", "Teacher"),
    STUDENT("student", "Student");

    companion object {
        fun fromWire(value: String?): UserRole =
            entries.firstOrNull { it.wireValue == value } ?: STUDENT
    }
}

enum class ExamLanguage(val code: String, val displayName: String, val nativeLabel: String) {
    ENGLISH("en", "English", "English"),
    BENGALI("bn", "Bengali", "বাংলা");

    companion object {
        fun fromCode(code: String?): ExamLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

enum class SubjectLanguageMode(
    val wireValue: String,
    val label: String,
    val subtitle: String,
    val allowEnglish: Boolean,
    val allowBengali: Boolean,
    val autoTranslate: Boolean
) {
    GENERAL(
        wireValue = "general",
        label = "General Subject",
        subtitle = "Dual Language (English + বাংলা)",
        allowEnglish = true,
        allowBengali = true,
        autoTranslate = true
    ),
    BENGALI_SUBJECT(
        wireValue = "bengali",
        label = "Bengali Subject",
        subtitle = "শুধুমাত্র বাংলা (No Auto-Translate)",
        allowEnglish = false,
        allowBengali = true,
        autoTranslate = false
    ),
    ENGLISH_SUBJECT(
        wireValue = "english",
        label = "English Subject",
        subtitle = "English Only (No Auto-Translate)",
        allowEnglish = true,
        allowBengali = false,
        autoTranslate = false
    )
}

enum class StorageCategory(val folderName: String, val displayLabel: String) {
    QUESTION_PAPER_PDF("question_papers_pdf", "PDF Question Papers"),
    OCR_IMAGE("ocr_images", "OCR Images"),
    CAMERA_CAPTURE("camera_captures", "Camera Captures"),
    GENERATED_REPORT("generated_reports", "Generated Reports"),
    EXPORTED_PDF("exported_pdfs", "Exported PDFs");

    companion object {
        fun fromFolder(folder: String?): StorageCategory =
            entries.firstOrNull { it.folderName == folder } ?: QUESTION_PAPER_PDF
    }
}

data class UserProfile(
    val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "student",
    val preferredLanguage: String = "en",
    val photoUrl: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class StudentProfile(
    val id: String = "",
    val userId: String = "",
    val fullName: String = "",
    val semester: String = "",
    val rollNumber: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class TeacherProfile(
    val id: String = "",
    val userId: String = "",
    val fullName: String = "",
    val department: String = "",
    val email: String = "",
    val approved: Boolean = true,
    val photoUrl: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class AdminProfile(
    val id: String = "",
    val userId: String = "",
    val email: String = "",
    val fullName: String = "",
    val photoUrl: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class AdminInvite(
    val email: String = "",
    val fullName: String = "",
    val invitedBy: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class Exam(
    val id: String = "",
    val titleEn: String = "",
    val titleBn: String = "",
    val subject: String = "",
    val semester: String = "",
    val examDate: String = "",
    val durationMinutes: Int = 30,
    val passPercentage: Int = 40,
    val status: String = "draft", // draft | published | locked
    val teacherId: String = "",
    val teacherName: String = "",
    val questionCount: Int = 0,
    val totalMarks: Int = 0,
    val allowEnglish: Boolean = true,
    val allowBengali: Boolean = true,
    val instructionsEn: String = "",
    val instructionsBn: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

fun Exam.subjectLanguageMode(): SubjectLanguageMode =
    ExamDomainHelpers.resolveSubjectLanguageMode(allowEnglish, allowBengali, subject)

fun Exam.displayTitle(preferred: ExamLanguage? = null): String {
    val effective = preferred ?: ExamDomainHelpers.resolveAllowedExamLanguage(ExamLanguage.ENGLISH, this)
    return if (effective == ExamLanguage.BENGALI) {
        titleBn.ifBlank { titleEn }.ifBlank { subject.ifBlank { "পরীক্ষা" } }
    } else {
        titleEn.ifBlank { titleBn }.ifBlank { subject.ifBlank { "Examination" } }
    }
}

fun Exam.displayInstructions(preferred: ExamLanguage? = null): String {
    val effective = preferred ?: ExamDomainHelpers.resolveAllowedExamLanguage(ExamLanguage.ENGLISH, this)
    return if (effective == ExamLanguage.BENGALI) {
        instructionsBn.ifBlank { if (allowEnglish) instructionsEn else "" }
    } else {
        instructionsEn.ifBlank { if (allowBengali) instructionsBn else "" }
    }
}

enum class TranslationStatus(val label: String) {
    IDLE("Idle"),
    TRANSLATING("Translating"),
    SUCCESS("Success"),
    UNAVAILABLE("Unavailable"),
    FAILED("Failed"),
    DISABLED("Disabled")
}

data class TranslationDiagnosticsState(
    val status: TranslationStatus = TranslationStatus.IDLE,
    val sourceLanguage: String = "English",
    val targetLanguage: String = "Bengali (বাংলা)",
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val totalCount: Int = 0,
    val lastError: String? = null,
    val sampleExamTitle: String? = null,
    val engineUsed: String = "Local (On-Device)",
    val cacheHits: Int = 0,
    val offlineModelsStatus: String = "On-Device Ready (ML Kit EN ↔ বাংলা)"
)

data class StorageDiagnosticReport(
    val isRunning: Boolean = false,
    val storageBucketName: String = "",
    val uploadPath: String = "",
    val fileLocation: String = "",
    val storageRulesStatus: String = "Not tested yet",
    val uploadResult: String = "Not tested yet",
    val downloadUrlResult: String = "Not tested yet",
    val verifiedPathsSummary: String = "PDF: question_papers_pdf | Image: ocr_images | Camera: camera_captures",
    val lastTestedAtMillis: Long = 0L
)

data class QuestionOption(
    val key: String = "A",
    val textEn: String = "",
    val textBn: String = ""
)

data class ExamQuestion(
    val id: String = "",
    val examId: String = "",
    val teacherId: String = "",
    val published: Boolean = false,
    val orderIndex: Int = 0,
    val questionEn: String = "",
    val questionBn: String = "",
    val marks: Int = 1,
    val options: List<QuestionOption> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class AnswerKey(
    val id: String = "",
    val examId: String = "",
    val teacherId: String = "",
    val answers: Map<String, String> = emptyMap(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

// Client-only authoring draft combining question text + teacher's answer key
data class QuestionDraft(
    val id: String,
    val questionEn: String,
    val questionBn: String,
    val optionAEn: String,
    val optionABn: String,
    val optionBEn: String,
    val optionBBn: String,
    val optionCEn: String,
    val optionCBn: String,
    val optionDEn: String,
    val optionDBn: String,
    val correctOption: String = "", // "", "A", "B", "C", or "D" - must be set before publishing
    val marks: Int = 1,
    val questionNumber: Int = 0, // Preserved paper number (0 = auto sequential)
    val sourcePage: Int = 0,     // 1-based page number when imported from OCR (0 = manual/bank)
    val ocrConfidence: Float = 1.0f, // 0f..1f local OCR / review confidence score
    val origin: String = "manual" // "manual" | "ocr" | "bank" | "bulk"
)

data class QuestionBankItem(
    val id: String = "",
    val teacherId: String = "",
    val subject: String = "",
    val semester: String = "",
    val setName: String = "General Bank",
    val questionEn: String = "",
    val questionBn: String = "",
    val optionAEn: String = "",
    val optionABn: String = "",
    val optionBEn: String = "",
    val optionBBn: String = "",
    val optionCEn: String = "",
    val optionCBn: String = "",
    val optionDEn: String = "",
    val optionDBn: String = "",
    val correctOption: String = "",
    val marks: Int = 1,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun toQuestionDraft(newId: String = "q_${java.util.UUID.randomUUID().toString().take(8)}"): QuestionDraft =
        QuestionDraft(
            id = newId,
            questionEn = questionEn,
            questionBn = questionBn,
            optionAEn = optionAEn,
            optionABn = optionABn,
            optionBEn = optionBEn,
            optionBBn = optionBBn,
            optionCEn = optionCEn,
            optionCBn = optionCBn,
            optionDEn = optionDEn,
            optionDBn = optionDBn,
            correctOption = correctOption,
            marks = marks.coerceIn(1, 100),
            questionNumber = 0,
            sourcePage = 0,
            ocrConfidence = 1.0f,
            origin = "bank"
        )
}

fun QuestionDraft.toQuestionBankItem(
    id: String = "qb_${java.util.UUID.randomUUID().toString().take(10)}",
    teacherId: String,
    subject: String,
    semester: String,
    setName: String,
    nowMillis: Long = System.currentTimeMillis()
): QuestionBankItem = QuestionBankItem(
    id = id,
    teacherId = teacherId,
    subject = subject.trim().ifBlank { "General Studies" }.take(120),
    semester = semester.trim().ifBlank { "Semester 1" }.take(40),
    setName = setName.trim().ifBlank { "General Bank" }.take(100),
    questionEn = questionEn.trim().take(2000),
    questionBn = questionBn.trim().take(3000),
    optionAEn = optionAEn.trim().take(1000),
    optionABn = optionABn.trim().take(1500),
    optionBEn = optionBEn.trim().take(1000),
    optionBBn = optionBBn.trim().take(1500),
    optionCEn = optionCEn.trim().take(1000),
    optionCBn = optionCBn.trim().take(1500),
    optionDEn = optionDEn.trim().take(1000),
    optionDBn = optionDBn.trim().take(1500),
    correctOption = correctOption,
    marks = marks.coerceIn(1, 100),
    createdAtMillis = nowMillis,
    updatedAtMillis = nowMillis
)

data class Submission(
    val id: String = "",
    val examId: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val semester: String = "",
    val language: String = "en",
    val answers: Map<String, String> = emptyMap(),
    val status: String = "in_progress", // in_progress | submitted | locked | evaluated
    val violationCount: Int = 0,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val submittedAtMillis: Long? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class OverrideLogEntry(
    val originalMarks: Double = 0.0,
    val updatedMarks: Double = 0.0,
    val delta: Double = 0.0,
    val mode: String = "",
    val reason: String = "",
    val adminName: String = "",
    val adminId: String = "",
    val timestampMillis: Long = 0L
)

data class ExamResult(
    val id: String = "",
    val examId: String = "",
    val examTitle: String = "",
    val subject: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val semester: String = "",
    val totalQuestions: Int = 0,
    val correctCount: Int = 0,
    val incorrectCount: Int = 0,
    val originalMarks: Double = 0.0,
    val finalMarks: Double = 0.0,
    val totalMarks: Double = 0.0,
    val percentage: Double = 0.0,
    val rank: Int = 0,
    val status: String = "submitted", // submitted | passed | failed | locked
    val published: Boolean = false,
    val overrideLogs: List<OverrideLogEntry> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class RankingEntry(
    val id: String = "",
    val examId: String = "",
    val examTitle: String = "",
    val subject: String = "",
    val semester: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val finalMarks: Double = 0.0,
    val totalMarks: Double = 0.0,
    val percentage: Double = 0.0,
    val examRank: Int = 0,
    val subjectRank: Int = 0,
    val published: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class ViolationRecord(
    val id: String = "",
    val examId: String = "",
    val examTitle: String = "",
    val submissionId: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val semester: String = "",
    val violationType: String = "APP_SWITCH", // APP_SWITCH | SCREEN_EXIT | WINDOW_MINIMIZED | BACKGROUNDED
    val status: String = "locked", // locked | unlocked | submitted | failed
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class ExamReport(
    val id: String = "",
    val reportType: String = "exam", // exam | student | subject | ranking
    val title: String = "",
    val examId: String = "",
    val semester: String = "",
    val summaryText: String = "",
    val totalParticipants: Int = 0,
    val averagePercentage: Double = 0.0,
    val highestMarks: Double = 0.0,
    val createdBy: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class InstituteSettings(
    val id: String = "institute",
    val instituteName: String = "Vidyasagar Institute",
    val defaultDurationMinutes: Int = 30,
    val allowEnglish: Boolean = true,
    val allowBengali: Boolean = true,
    val autoTranslateBilingual: Boolean = true,
    val preferredLanguage: String = "en",
    val antiCheatStrictMode: Boolean = true,
    val autoLockOnSwitch: Boolean = true,
    val passPercentage: Int = 40,
    val teacherPasscodeHash: String = StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH,
    val adminPasscodeHash: String = StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class CloudFileRecord(
    val id: String = "",
    val fileName: String = "",
    val category: String = StorageCategory.QUESTION_PAPER_PDF.folderName,
    val mimeType: String = "application/pdf",
    val storagePath: String = "",
    val localCachePath: String = "",
    val downloadUrl: String = "",
    val sizeBytes: Long = 0L,
    val syncedToCloud: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

object ExamDomainHelpers {
    const val MAX_EXAM_QUESTIONS = 200

    val CLASS_AND_SEMESTER_PRESETS = listOf(
        "Class V",
        "Class VI",
        "Class VII",
        "Class VIII",
        "Class IX",
        "Class X",
        "Class XI",
        "Class XII",
        "Semester 1",
        "Semester 2",
        "Semester 3",
        "Semester 4",
        "Semester 5",
        "Semester 6"
    )

    fun inferSubjectLanguageMode(subject: String): SubjectLanguageMode {
        val normalized = subject.trim().lowercase(java.util.Locale.US)
        if (normalized.isEmpty()) return SubjectLanguageMode.GENERAL
        val isBengaliSubject = normalized == "bengali" ||
            normalized == "bangla" ||
            normalized == "বাংলা" ||
            normalized.startsWith("bengali ") ||
            normalized.startsWith("bangla ") ||
            normalized.startsWith("বাংলা ")
        if (isBengaliSubject) return SubjectLanguageMode.BENGALI_SUBJECT

        val isEnglishSubject = normalized == "english" ||
            normalized.startsWith("english ") ||
            normalized == "ইংরেজি" ||
            normalized.startsWith("ইংরেজি ")
        if (isEnglishSubject) return SubjectLanguageMode.ENGLISH_SUBJECT

        return SubjectLanguageMode.GENERAL
    }

    fun resolveSubjectLanguageMode(
        allowEnglish: Boolean,
        allowBengali: Boolean,
        subject: String
    ): SubjectLanguageMode = when {
        !allowEnglish && allowBengali -> SubjectLanguageMode.BENGALI_SUBJECT
        allowEnglish && !allowBengali -> SubjectLanguageMode.ENGLISH_SUBJECT
        else -> {
            val inferred = inferSubjectLanguageMode(subject)
            if (!allowEnglish || !allowBengali) inferred else SubjectLanguageMode.GENERAL
        }
    }

    fun sanitizeDraftForMode(
        draft: QuestionDraft,
        mode: SubjectLanguageMode
    ): QuestionDraft = when (mode) {
        SubjectLanguageMode.BENGALI_SUBJECT -> draft.copy(
            questionEn = "",
            questionBn = draft.questionBn.trim().ifBlank { draft.questionEn.trim() },
            optionAEn = "",
            optionABn = draft.optionABn.trim().ifBlank { draft.optionAEn.trim() },
            optionBEn = "",
            optionBBn = draft.optionBBn.trim().ifBlank { draft.optionBEn.trim() },
            optionCEn = "",
            optionCBn = draft.optionCBn.trim().ifBlank { draft.optionCEn.trim() },
            optionDEn = "",
            optionDBn = draft.optionDBn.trim().ifBlank { draft.optionDEn.trim() }
        )
        SubjectLanguageMode.ENGLISH_SUBJECT -> draft.copy(
            questionEn = draft.questionEn.trim().ifBlank { draft.questionBn.trim() },
            questionBn = "",
            optionAEn = draft.optionAEn.trim().ifBlank { draft.optionABn.trim() },
            optionABn = "",
            optionBEn = draft.optionBEn.trim().ifBlank { draft.optionBBn.trim() },
            optionBBn = "",
            optionCEn = draft.optionCEn.trim().ifBlank { draft.optionCBn.trim() },
            optionCBn = "",
            optionDEn = draft.optionDEn.trim().ifBlank { draft.optionDBn.trim() },
            optionDBn = ""
        )
        SubjectLanguageMode.GENERAL -> draft
    }

    fun computeRemainingSeconds(
        startedAtMillis: Long,
        durationMinutes: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val totalSeconds = durationMinutes.coerceAtLeast(1) * 60L
        val elapsedSeconds = ((nowMillis - startedAtMillis).coerceAtLeast(0L)) / 1000L
        return (totalSeconds - elapsedSeconds).coerceAtLeast(0L).toInt()
    }

    fun normalizeSemesterKey(raw: String): String {
        val cleaned = raw.trim()
            .lowercase()
            .replace(Regex("[_\\-./]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty() || cleaned == "all" || cleaned == "all semester" ||
            cleaned == "all semesters" || cleaned == "any" || cleaned == "*"
        ) {
            return "all"
        }
        val withoutOrdinals = cleaned.replace(Regex("\\b(\\d+)(?:st|nd|rd|th)\\b"), "$1")
        Regex("^(?:sem(?:ester)?\\s*)?(\\d{1,2})(?:\\s*sem(?:ester)?)?$")
            .matchEntire(withoutOrdinals)
            ?.let { match ->
                return "semester ${match.groupValues[1]}"
            }
        when (withoutOrdinals) {
            "class xi", "class 11", "xi" -> return "class 11"
            "class xii", "class 12", "xii" -> return "class 12"
        }
        return withoutOrdinals
    }

    fun filterExamsBySemester(exams: List<Exam>, semester: String): List<Exam> {
        val targetKey = normalizeSemesterKey(semester)
        if (targetKey == "all") return exams
        return exams.filter { exam ->
            val examKey = normalizeSemesterKey(exam.semester)
            examKey == "all" || examKey == targetKey
        }
    }

    fun resolveAllowedExamLanguage(preferred: ExamLanguage, exam: Exam): ExamLanguage {
        return when {
            exam.allowBengali && !exam.allowEnglish -> ExamLanguage.BENGALI
            exam.allowEnglish && !exam.allowBengali -> ExamLanguage.ENGLISH
            else -> preferred
        }
    }

    const val DEFAULT_INSTRUCTIONS_EN =
        "Read every question carefully and choose the best option (A, B, C, or D)."
    const val DEFAULT_INSTRUCTIONS_BN =
        "প্রতিটি প্রশ্ন মনোযোগ সহকারে পড়ুন এবং সঠিক বিকল্প (ক, খ, গ বা ঘ) নির্বাচন করুন।"
    const val BENGALI_TRANSLATION_INCOMPLETE_MSG = "Bengali translation incomplete."
    const val TRANSLATION_UNAVAILABLE_MSG = "Translation unavailable. You can generate language versions later."

    fun validateGeneralSubjectTranslations(
        titleEn: String,
        titleBn: String,
        instructionsEn: String,
        instructionsBn: String,
        allowEnglish: Boolean,
        allowBengali: Boolean,
        drafts: List<QuestionDraft>
    ): String? {
        if (!(allowEnglish && allowBengali)) return null
        val hasEnglishContent = titleEn.isNotBlank() ||
            instructionsEn.isNotBlank() ||
            drafts.any {
                it.questionEn.isNotBlank() ||
                    it.optionAEn.isNotBlank() ||
                    it.optionBEn.isNotBlank() ||
                    it.optionCEn.isNotBlank() ||
                    it.optionDEn.isNotBlank()
            }
        if (!hasEnglishContent) return null

        if (titleEn.isNotBlank() && titleBn.isBlank()) {
            return BENGALI_TRANSLATION_INCOMPLETE_MSG
        }
        if (instructionsEn.isNotBlank() && instructionsBn.isBlank()) {
            return BENGALI_TRANSLATION_INCOMPLETE_MSG
        }
        if (drafts.isEmpty()) {
            return BENGALI_TRANSLATION_INCOMPLETE_MSG
        }
        val allQuestionsHaveBengali = drafts.all { d ->
            val hasQuestionEn = d.questionEn.isNotBlank()
            val qOk = !hasQuestionEn || d.questionBn.isNotBlank()
            val aOk = d.optionAEn.isBlank() || d.optionABn.isNotBlank()
            val bOk = d.optionBEn.isBlank() || d.optionBBn.isNotBlank()
            val cOk = d.optionCEn.isBlank() || d.optionCBn.isNotBlank()
            val dOk = d.optionDEn.isBlank() || d.optionDBn.isNotBlank()
            qOk && aOk && bOk && cOk && dOk
        }
        if (!allQuestionsHaveBengali || drafts.none { it.questionBn.isNotBlank() }) {
            return BENGALI_TRANSLATION_INCOMPLETE_MSG
        }
        return null
    }

    fun isLanguageSwitchAllowed(exam: Exam): Boolean = exam.allowEnglish && exam.allowBengali

    fun computeSubjectRankings(results: List<ExamResult>): List<RankingEntry> {
        val evaluable = results.filter { it.status == "passed" || it.status == "failed" }
        val bySubject = evaluable.groupBy { it.subject.trim().ifBlank { "General" } }
        val subjectRankByResultId = mutableMapOf<String, Int>()
        bySubject.values.forEach { subjectGroup ->
            val sorted = subjectGroup.sortedWith(
                compareByDescending<ExamResult> { it.finalMarks }.thenByDescending { it.percentage }
            )
            var currentRank = 1
            sorted.forEachIndexed { idx, res ->
                if (idx > 0 && res.finalMarks < sorted[idx - 1].finalMarks) {
                    currentRank = idx + 1
                }
                subjectRankByResultId[res.id] = currentRank
            }
        }
        return evaluable.map { res ->
            RankingEntry(
                id = res.id,
                examId = res.examId,
                examTitle = res.examTitle,
                subject = res.subject,
                semester = res.semester,
                studentId = res.studentId,
                studentName = res.studentName,
                finalMarks = res.finalMarks,
                totalMarks = res.totalMarks,
                percentage = res.percentage,
                examRank = res.rank,
                subjectRank = subjectRankByResultId[res.id] ?: 0,
                published = res.published,
                updatedAtMillis = res.updatedAtMillis
            )
        }
    }
}
