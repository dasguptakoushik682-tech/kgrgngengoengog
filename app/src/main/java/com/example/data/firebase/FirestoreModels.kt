package com.example.data.firebase

import android.util.Log
import com.example.data.local.AdminEntity
import com.example.data.local.AnswerKeyEntity
import com.example.data.local.ExamEntity
import com.example.data.local.LocalJsonCodec
import com.example.data.local.QuestionBankEntity
import com.example.data.local.QuestionEntity
import com.example.data.local.ReportEntity
import com.example.data.local.ResultEntity
import com.example.data.local.SettingsEntity
import com.example.data.local.StudentEntity
import com.example.data.local.SubmissionEntity
import com.example.data.local.TeacherEntity
import com.example.data.local.UserEntity
import com.example.data.local.ViolationEntity
import com.example.data.model.Exam
import com.example.data.model.ExamQuestion
import com.example.data.model.ExamReport
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.OverrideLogEntry
import com.example.data.model.QuestionBankItem
import com.example.data.model.QuestionOption
import com.example.data.model.RankingEntry
import com.example.data.model.StudentProfile
import com.example.data.model.Submission
import com.example.data.model.ViolationRecord
import com.example.utils.StaffPasscodeHelper
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import kotlinx.coroutines.CancellationException

private const val TAG = "FirestoreModels"

object FirestoreCollections {
    const val USERS = "users"
    const val STUDENTS = "students"
    const val TEACHERS = "teachers"
    const val ADMINS = "admins"
    const val EXAMS = "exams"
    const val QUESTIONS = "questions"
    const val ANSWER_KEYS = "answer_keys"
    const val SUBMISSIONS = "submissions"
    const val RESULTS = "results"
    const val RANKINGS = "rankings"
    const val VIOLATIONS = "violations"
    const val REPORTS = "reports"
    const val SETTINGS = "settings"
    const val QUESTION_BANK = "question_bank"
    const val TRANSLATION_CACHE = "translation_cache"
    const val ADMIN_INVITES = "admin_invites"
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreUserDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "student",
    val preferredLanguage: String = "en",
    val photoUrl: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): UserEntity {
        val uid = userId.ifBlank { id }
        return UserEntity(
            userId = uid,
            email = email,
            displayName = displayName,
            role = role.ifBlank { "student" },
            preferredLanguage = preferredLanguage.ifBlank { "en" },
            photoUrl = photoUrl.orEmpty(),
            createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
            updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
        )
    }
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreStudentDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fullName: String = "",
    val semester: String = "",
    val rollNumber: String? = null,
    val email: String = "",
    val photoUrl: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): StudentEntity {
        val uid = userId.ifBlank { id }
        return StudentEntity(
            userId = uid,
            fullName = fullName,
            semester = semester,
            rollNumber = rollNumber.orEmpty(),
            email = email,
            photoUrl = photoUrl.orEmpty(),
            createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
            updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
        )
    }
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreTeacherDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fullName: String = "",
    val department: String = "",
    val email: String = "",
    val approved: Boolean = true,
    val photoUrl: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): TeacherEntity {
        val uid = userId.ifBlank { id }
        return TeacherEntity(
            userId = uid,
            fullName = fullName,
            department = department.ifBlank { "Academic Faculty" },
            email = email,
            approved = approved,
            photoUrl = photoUrl.orEmpty(),
            createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
            updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
        )
    }
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreAdminDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val fullName: String = "",
    val photoUrl: String? = null,
    val createdAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): AdminEntity {
        val uid = userId.ifBlank { id }
        return AdminEntity(
            userId = uid,
            email = email,
            fullName = fullName,
            photoUrl = photoUrl.orEmpty(),
            createdAtMillis = createdAt?.toDate()?.time ?: nowFallback
        )
    }
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreExamDoc(
    @DocumentId val id: String = "",
    val titleEn: String = "",
    val titleBn: String = "",
    val subject: String = "",
    val semester: String = "",
    val examDate: String = "",
    val durationMinutes: Int = 30,
    val passPercentage: Int = 40,
    val status: String = "draft",
    val teacherId: String = "",
    val teacherName: String = "",
    val questionCount: Int = 0,
    val totalMarks: Int = 0,
    val allowEnglish: Boolean = true,
    val allowBengali: Boolean = true,
    val instructionsEn: String = "",
    val instructionsBn: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): ExamEntity = ExamEntity(
        id = id,
        titleEn = titleEn,
        titleBn = titleBn,
        subject = subject,
        semester = semester,
        examDate = examDate,
        durationMinutes = durationMinutes,
        passPercentage = passPercentage,
        status = status.ifBlank { "draft" },
        teacherId = teacherId,
        teacherName = teacherName,
        questionCount = questionCount,
        totalMarks = totalMarks,
        allowEnglish = allowEnglish,
        allowBengali = allowBengali,
        instructionsEn = instructionsEn,
        instructionsBn = instructionsBn,
        createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
        updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
    )
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreQuestionDoc(
    @DocumentId val id: String = "",
    val examId: String = "",
    val teacherId: String = "",
    val published: Boolean = false,
    val orderIndex: Int = 0,
    val questionEn: String = "",
    val questionBn: String = "",
    val marks: Int = 1,
    val options: List<Map<String, Any>> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): QuestionEntity {
        val domainOpts = options.map { m ->
            QuestionOption(
                key = (m["key"] as? String).orEmpty().ifBlank { "A" },
                textEn = (m["textEn"] as? String).orEmpty(),
                textBn = (m["textBn"] as? String).orEmpty()
            )
        }
        return QuestionEntity(
            id = id,
            examId = examId,
            teacherId = teacherId,
            published = published,
            orderIndex = orderIndex,
            questionEn = questionEn,
            questionBn = questionBn,
            marks = marks.coerceIn(1, 100),
            optionsJson = LocalJsonCodec.encodeOptions(domainOpts),
            createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
            updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
        )
    }
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreAnswerKeyDoc(
    @DocumentId val id: String = "",
    val examId: String = "",
    val teacherId: String = "",
    val answers: Map<String, String> = emptyMap(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): AnswerKeyEntity {
        val eId = examId.ifBlank { id }
        return AnswerKeyEntity(
            examId = eId,
            teacherId = teacherId,
            answersJson = LocalJsonCodec.encodeStringMap(answers),
            createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
            updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
        )
    }
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreSubmissionDoc(
    @DocumentId val id: String = "",
    val examId: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val semester: String = "",
    val language: String = "en",
    val answers: Map<String, String> = emptyMap(),
    val status: String = "in_progress",
    val violationCount: Int = 0,
    val startedAt: Timestamp? = null,
    val submittedAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): SubmissionEntity = SubmissionEntity(
        id = id,
        examId = examId,
        studentId = studentId,
        studentName = studentName,
        semester = semester,
        language = language.ifBlank { "en" },
        answersJson = LocalJsonCodec.encodeStringMap(answers),
        status = status.ifBlank { "in_progress" },
        violationCount = violationCount,
        startedAtMillis = startedAt?.toDate()?.time ?: nowFallback,
        submittedAtMillis = submittedAt?.toDate()?.time,
        updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
    )
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreResultDoc(
    @DocumentId val id: String = "",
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
    val status: String = "submitted",
    val published: Boolean = false,
    val overrideLogs: List<Map<String, Any>> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): ResultEntity {
        val logs = overrideLogs.map { m ->
            OverrideLogEntry(
                originalMarks = (m["originalMarks"] as? Number)?.toDouble() ?: 0.0,
                updatedMarks = (m["updatedMarks"] as? Number)?.toDouble() ?: 0.0,
                delta = (m["delta"] as? Number)?.toDouble() ?: 0.0,
                mode = (m["mode"] as? String).orEmpty(),
                reason = (m["reason"] as? String).orEmpty(),
                adminName = (m["adminName"] as? String).orEmpty(),
                adminId = (m["adminId"] as? String).orEmpty(),
                timestampMillis = (m["timestampMillis"] as? Number)?.toLong() ?: 0L
            )
        }
        return ResultEntity(
            id = id,
            examId = examId,
            examTitle = examTitle,
            subject = subject,
            studentId = studentId,
            studentName = studentName,
            semester = semester,
            totalQuestions = totalQuestions,
            correctCount = correctCount,
            incorrectCount = incorrectCount,
            originalMarks = originalMarks,
            finalMarks = finalMarks,
            totalMarks = totalMarks,
            percentage = percentage,
            rank = rank,
            status = status.ifBlank { "submitted" },
            published = published,
            overrideLogsJson = LocalJsonCodec.encodeOverrideLogs(logs),
            createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
            updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
        )
    }
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreViolationDoc(
    @DocumentId val id: String = "",
    val examId: String = "",
    val examTitle: String = "",
    val submissionId: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val semester: String = "",
    val violationType: String = "APP_SWITCH",
    val status: String = "locked",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): ViolationEntity = ViolationEntity(
        id = id,
        examId = examId,
        examTitle = examTitle,
        submissionId = submissionId,
        studentId = studentId,
        studentName = studentName,
        semester = semester,
        violationType = violationType.ifBlank { "APP_SWITCH" },
        status = status.ifBlank { "locked" },
        createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
        updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
    )
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreReportDoc(
    @DocumentId val id: String = "",
    val reportType: String = "exam",
    val title: String = "",
    val examId: String? = null,
    val semester: String? = null,
    val summaryText: String = "",
    val totalParticipants: Int = 0,
    val averagePercentage: Double = 0.0,
    val highestMarks: Double = 0.0,
    val createdBy: String = "",
    val createdAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): ReportEntity = ReportEntity(
        id = id,
        reportType = reportType.ifBlank { "exam" },
        title = title,
        examId = examId.orEmpty(),
        semester = semester.orEmpty(),
        summaryText = summaryText,
        totalParticipants = totalParticipants,
        averagePercentage = averagePercentage,
        highestMarks = highestMarks,
        createdBy = createdBy,
        createdAtMillis = createdAt?.toDate()?.time ?: nowFallback
    )
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreRankingDoc(
    @DocumentId val id: String = "",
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
    val updatedAt: Timestamp? = null
) {
    fun toExamResult(nowFallback: Long = System.currentTimeMillis()): ExamResult = ExamResult(
        id = id,
        examId = examId,
        examTitle = examTitle,
        subject = subject,
        studentId = studentId,
        studentName = studentName,
        semester = semester,
        finalMarks = finalMarks,
        totalMarks = totalMarks,
        percentage = percentage,
        rank = examRank,
        status = if (published) "passed" else "submitted",
        published = published,
        overrideLogs = emptyList(),
        createdAtMillis = updatedAt?.toDate()?.time ?: nowFallback,
        updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
    )
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreSettingsDoc(
    @DocumentId val id: String = "institute",
    val instituteName: String = "Vidyasagar Institute",
    val defaultDurationMinutes: Int = 30,
    val allowEnglish: Boolean = true,
    val allowBengali: Boolean = true,
    val autoTranslateBilingual: Boolean = true,
    val preferredLanguage: String = "en",
    val antiCheatStrictMode: Boolean = true,
    val autoLockOnSwitch: Boolean = true,
    val passPercentage: Int = 40,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(
        teacherHashFallback: String = StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH,
        adminHashFallback: String = StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH,
        nowFallback: Long = System.currentTimeMillis()
    ): SettingsEntity = SettingsEntity(
        id = "institute",
        instituteName = instituteName.ifBlank { "Vidyasagar Institute" },
        defaultDurationMinutes = defaultDurationMinutes.coerceIn(1, 600),
        allowEnglish = allowEnglish,
        allowBengali = allowBengali,
        autoTranslateBilingual = autoTranslateBilingual,
        preferredLanguage = preferredLanguage.ifBlank { "en" },
        antiCheatStrictMode = antiCheatStrictMode,
        autoLockOnSwitch = autoLockOnSwitch,
        passPercentage = passPercentage.coerceIn(0, 100),
        teacherPasscodeHash = teacherHashFallback,
        adminPasscodeHash = adminHashFallback,
        updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
    )
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreQuestionBankDoc(
    @DocumentId val id: String = "",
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
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun toEntity(nowFallback: Long = System.currentTimeMillis()): QuestionBankEntity = QuestionBankEntity(
        id = id,
        teacherId = teacherId,
        subject = subject,
        semester = semester,
        setName = setName.ifBlank { "General Bank" },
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
        createdAtMillis = createdAt?.toDate()?.time ?: nowFallback,
        updatedAtMillis = updatedAt?.toDate()?.time ?: nowFallback
    )
}

@androidx.annotation.Keep
@IgnoreExtraProperties
data class FirestoreTranslationCacheDoc(
    @DocumentId val id: String = "",
    val cacheKey: String = "",
    val sourceLang: String = "en",
    val targetLang: String = "bn",
    val sourceText: String = "",
    val translatedText: String = "",
    val engineUsed: String = "Local (On-Device)",
    val createdBy: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

object FirestorePayloadMapper {
    fun examToMap(exam: Exam, createdAt: Timestamp? = null): Map<String, Any> = buildMap {
        val rawTitleEn = exam.titleEn.trim().take(200)
        val rawTitleBn = exam.titleBn.trim().take(300)
        put("titleEn", if (rawTitleEn.isBlank() && rawTitleBn.isBlank()) "Exam" else rawTitleEn)
        put("titleBn", rawTitleBn)
        put("subject", exam.subject.trim().ifBlank { "General" }.take(120))
        put("semester", exam.semester.trim().ifBlank { "Semester 1" }.take(40))
        put("examDate", exam.examDate.trim().ifBlank { "2026-01-01" }.take(40))
        put("durationMinutes", exam.durationMinutes.coerceIn(1, 600))
        put("passPercentage", exam.passPercentage.coerceIn(0, 100))
        put("status", exam.status)
        put("teacherId", exam.teacherId)
        put("teacherName", exam.teacherName.ifBlank { "Faculty" }.take(100))
        put("questionCount", exam.questionCount.coerceIn(0, 200))
        put("totalMarks", exam.totalMarks.coerceIn(0, 2000))
        put("allowEnglish", exam.allowEnglish)
        put("allowBengali", exam.allowBengali)
        if (exam.instructionsEn.isNotBlank()) {
            put("instructionsEn", exam.instructionsEn.trim().take(2000))
        }
        if (exam.instructionsBn.isNotBlank()) {
            put("instructionsBn", exam.instructionsBn.trim().take(3000))
        }
        put("createdAt", createdAt ?: FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun questionToMap(q: ExamQuestion, createdAt: Timestamp? = null): Map<String, Any> = buildMap {
        put("examId", q.examId)
        put("teacherId", q.teacherId)
        put("published", q.published)
        put("orderIndex", q.orderIndex.coerceIn(0, 500))
        val rawQEn = q.questionEn.trim().take(2000)
        val rawQBn = q.questionBn.trim().take(3000)
        put("questionEn", if (rawQEn.isBlank() && rawQBn.isBlank()) "Question" else rawQEn)
        put("questionBn", rawQBn)
        put("marks", q.marks.coerceIn(1, 100))
        val fourOptions = listOf("A", "B", "C", "D").map { key ->
            val found = q.options.firstOrNull { it.key == key }
            val tEn = found?.textEn?.trim().orEmpty().take(1000)
            val tBn = found?.textBn?.trim().orEmpty().take(1500)
            mapOf(
                "key" to key,
                "textEn" to tEn,
                "textBn" to tBn
            )
        }
        put("options", fourOptions)
        put("createdAt", createdAt ?: FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun answerKeyToMap(examId: String, teacherId: String, answers: Map<String, String>, createdAt: Timestamp? = null): Map<String, Any> =
        mapOf(
            "examId" to examId,
            "teacherId" to teacherId,
            "answers" to answers,
            "createdAt" to (createdAt ?: FieldValue.serverTimestamp()),
            "updatedAt" to FieldValue.serverTimestamp()
        )

    fun submissionToMap(sub: Submission, isCreate: Boolean): Map<String, Any> = buildMap {
        if (isCreate) {
            put("examId", sub.examId)
            put("studentId", sub.studentId)
            put("studentName", sub.studentName.ifBlank { "Student" }.take(100))
            put("semester", sub.semester.ifBlank { "Semester 1" }.take(40))
            put("startedAt", FieldValue.serverTimestamp())
        }
        put("language", if (sub.language == "bn") "bn" else "en")
        put("answers", sub.answers)
        put("status", sub.status)
        put("violationCount", sub.violationCount.coerceIn(0, 100))
        if (sub.submittedAtMillis != null) {
            put("submittedAt", Timestamp(java.util.Date(sub.submittedAtMillis)))
        }
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun submissionEvaluatedStatusMap(): Map<String, Any> = mapOf(
        "status" to "evaluated",
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun resultToMap(
        res: ExamResult,
        createdAt: Timestamp? = null,
        includeCreatedAt: Boolean = true
    ): Map<String, Any> = buildMap {
        put("examId", res.examId)
        put("examTitle", res.examTitle.ifBlank { "Exam" }.take(200))
        put("subject", res.subject.ifBlank { "Subject" }.take(120))
        put("studentId", res.studentId)
        put("studentName", res.studentName.ifBlank { "Student" }.take(100))
        put("semester", res.semester.ifBlank { "Semester 1" }.take(40))
        put("totalQuestions", res.totalQuestions.coerceIn(0, 500))
        put("correctCount", res.correctCount.coerceIn(0, 500))
        put("incorrectCount", res.incorrectCount.coerceIn(0, 500))
        put("originalMarks", res.originalMarks.coerceAtLeast(0.0))
        put("finalMarks", res.finalMarks.coerceAtLeast(0.0))
        put("totalMarks", res.totalMarks.coerceAtLeast(0.0))
        put("percentage", res.percentage.coerceIn(0.0, 100.0))
        put("rank", res.rank.coerceIn(0, 10000))
        put("status", res.status)
        put("published", res.published)
        put(
            "overrideLogs",
            res.overrideLogs.takeLast(50).map { log ->
                mapOf(
                    "originalMarks" to log.originalMarks,
                    "updatedMarks" to log.updatedMarks,
                    "delta" to log.delta,
                    "mode" to log.mode,
                    "reason" to log.reason,
                    "adminName" to log.adminName,
                    "adminId" to log.adminId,
                    "timestampMillis" to log.timestampMillis
                )
            }
        )
        if (includeCreatedAt) {
            put("createdAt", createdAt ?: FieldValue.serverTimestamp())
        }
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun rankingToMap(ranking: RankingEntry): Map<String, Any> = mapOf(
        "examId" to ranking.examId,
        "examTitle" to ranking.examTitle.ifBlank { "Exam" }.take(200),
        "subject" to ranking.subject.ifBlank { "Subject" }.take(120),
        "semester" to ranking.semester.ifBlank { "Semester 1" }.take(40),
        "studentId" to ranking.studentId,
        "studentName" to ranking.studentName.ifBlank { "Student" }.take(100),
        "finalMarks" to ranking.finalMarks.coerceAtLeast(0.0),
        "totalMarks" to ranking.totalMarks.coerceAtLeast(0.0),
        "percentage" to ranking.percentage.coerceIn(0.0, 100.0),
        "examRank" to ranking.examRank.coerceIn(0, 10000),
        "subjectRank" to ranking.subjectRank.coerceIn(0, 10000),
        "published" to ranking.published,
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun violationToMap(
        v: ViolationRecord,
        createdAt: Timestamp? = null,
        includeCreatedAt: Boolean = true
    ): Map<String, Any> = buildMap {
        put("examId", v.examId)
        put("examTitle", v.examTitle.ifBlank { "Exam" }.take(200))
        put("submissionId", v.submissionId)
        put("studentId", v.studentId)
        put("studentName", v.studentName.ifBlank { "Student" }.take(100))
        put("semester", v.semester.ifBlank { "Semester 1" }.take(40))
        put("violationType", v.violationType)
        put("status", v.status)
        if (includeCreatedAt) {
            put("createdAt", createdAt ?: FieldValue.serverTimestamp())
        }
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun reportToMap(rep: ExamReport): Map<String, Any> = buildMap {
        put("reportType", rep.reportType)
        put("title", rep.title.ifBlank { "Report" }.take(200))
        if (rep.examId.isNotBlank()) put("examId", rep.examId.take(128))
        if (rep.semester.isNotBlank()) put("semester", rep.semester.take(40))
        put("summaryText", rep.summaryText.ifBlank { rep.title }.take(5000))
        put("totalParticipants", rep.totalParticipants.coerceIn(0, 10000))
        put("averagePercentage", rep.averagePercentage.coerceIn(0.0, 100.0))
        put("highestMarks", rep.highestMarks.coerceAtLeast(0.0))
        put("createdBy", rep.createdBy.ifBlank { "admin" })
        put("createdAt", FieldValue.serverTimestamp())
    }

    fun settingsToMap(settings: InstituteSettings): Map<String, Any> = mapOf(
        "instituteName" to settings.instituteName.ifBlank { "Vidyasagar Institute" }.take(120),
        "defaultDurationMinutes" to settings.defaultDurationMinutes.coerceIn(1, 600),
        "allowEnglish" to settings.allowEnglish,
        "allowBengali" to settings.allowBengali,
        "autoTranslateBilingual" to settings.autoTranslateBilingual,
        "preferredLanguage" to if (settings.preferredLanguage == "bn") "bn" else "en",
        "antiCheatStrictMode" to settings.antiCheatStrictMode,
        "autoLockOnSwitch" to settings.autoLockOnSwitch,
        "passPercentage" to settings.passPercentage.coerceIn(0, 100),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun studentToMap(s: StudentProfile, createdAt: Timestamp? = null): Map<String, Any> = buildMap {
        put("userId", s.userId)
        put("fullName", s.fullName.ifBlank { "Student" }.take(100))
        put("semester", s.semester.ifBlank { "Semester 1" }.take(40))
        if (s.rollNumber.isNotBlank()) put("rollNumber", s.rollNumber.take(40))
        put("email", s.email.take(200))
        if (s.photoUrl.isNotBlank()) put("photoUrl", s.photoUrl.take(1000))
        put("createdAt", createdAt ?: FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun questionBankToMap(
        item: QuestionBankItem,
        createdAt: Timestamp? = null,
        includeCreatedAt: Boolean = true
    ): Map<String, Any> = buildMap {
        put("teacherId", item.teacherId)
        put("subject", item.subject.trim().ifBlank { "General Studies" }.take(120))
        put("semester", item.semester.trim().ifBlank { "Semester 1" }.take(40))
        put("setName", item.setName.trim().ifBlank { "General Bank" }.take(120))
        val safeQEn = item.questionEn.trim().take(2000)
        val safeQBn = item.questionBn.trim().take(3000)
        put("questionEn", if (safeQEn.isBlank() && safeQBn.isBlank()) "Question" else safeQEn)
        put("questionBn", safeQBn)
        put("optionAEn", item.optionAEn.trim().take(1000))
        put("optionABn", item.optionABn.trim().take(1500))
        put("optionBEn", item.optionBEn.trim().take(1000))
        put("optionBBn", item.optionBBn.trim().take(1500))
        put("optionCEn", item.optionCEn.trim().take(1000))
        put("optionCBn", item.optionCBn.trim().take(1500))
        put("optionDEn", item.optionDEn.trim().take(1000))
        put("optionDBn", item.optionDBn.trim().take(1500))
        put("correctOption", if (item.correctOption in listOf("A", "B", "C", "D")) item.correctOption else "")
        put("marks", item.marks.coerceIn(1, 100))
        if (includeCreatedAt) {
            put("createdAt", createdAt ?: FieldValue.serverTimestamp())
        }
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun translationCacheToMap(
        cacheKey: String,
        sourceLang: String,
        targetLang: String,
        sourceText: String,
        translatedText: String,
        engineUsed: String,
        createdBy: String,
        includeCreatedAt: Boolean = true
    ): Map<String, Any> = buildMap {
        put("cacheKey", cacheKey)
        put("sourceLang", if (sourceLang.equals("bn", ignoreCase = true)) "bn" else "en")
        put("targetLang", if (targetLang.equals("bn", ignoreCase = true)) "bn" else "en")
        put("sourceText", sourceText.trim().take(2000))
        put("translatedText", translatedText.trim().take(3000))
        put("engineUsed", engineUsed.trim().ifBlank { "Local (On-Device)" }.take(80))
        put("createdBy", createdBy.ifBlank { "staff" }.take(128))
        if (includeCreatedAt) {
            put("createdAt", FieldValue.serverTimestamp())
        }
        put("updatedAt", FieldValue.serverTimestamp())
    }
}

enum class CloudSyncErrorType(val label: String) {
    SYNC_FAILED("Sync Failed"),
    UPLOAD_FAILED("Upload Failed"),
    PERMISSION_DENIED("Permission Denied")
}

data class CloudErrorEvent(
    val type: CloudSyncErrorType,
    val message: String,
    val operation: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

class CloudSyncException(
    val errorType: CloudSyncErrorType,
    override val message: String,
    cause: Throwable? = null
) : Exception(message, cause)

fun classifyFirestoreError(e: Exception, operation: String, path: String): CloudErrorEvent {
    if (e is CancellationException) throw e
    if (e is CloudSyncException) {
        return CloudErrorEvent(
            type = e.errorType,
            message = e.message,
            operation = operation
        )
    }
    if (e is FirebaseFirestoreException) {
        Log.e(TAG, "Firestore [$operation] failed on [$path] (${e.code}): ${e.message}", e)
        return when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> CloudErrorEvent(
                type = CloudSyncErrorType.PERMISSION_DENIED,
                message = "Permission Denied: Cloud access rejected for $operation ($path). Verify your signed-in role.",
                operation = operation
            )
            FirebaseFirestoreException.Code.UNAVAILABLE -> CloudErrorEvent(
                type = CloudSyncErrorType.SYNC_FAILED,
                message = "Sync Failed: Cloud unreachable during $operation ($path).",
                operation = operation
            )
            else -> CloudErrorEvent(
                type = CloudSyncErrorType.SYNC_FAILED,
                message = "Sync Failed: ${e.localizedMessage ?: "Cloud error during $operation."}",
                operation = operation
            )
        }
    }
    Log.e(TAG, "Cloud [$operation] error on [$path]", e)
    return CloudErrorEvent(
        type = CloudSyncErrorType.SYNC_FAILED,
        message = "Sync Failed: ${e.localizedMessage ?: "Unexpected cloud error during $operation."}",
        operation = operation
    )
}

fun handleFirestoreError(e: Exception, operation: String, path: String): CloudSyncException {
    val event = classifyFirestoreError(e, operation, path)
    return CloudSyncException(event.type, event.message, e)
}
