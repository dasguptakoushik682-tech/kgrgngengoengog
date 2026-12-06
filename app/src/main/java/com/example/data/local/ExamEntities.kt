package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.AdminProfile
import com.example.data.model.AnswerKey
import com.example.data.model.CloudFileRecord
import com.example.data.model.Exam
import com.example.data.model.ExamQuestion
import com.example.data.model.ExamReport
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.OverrideLogEntry
import com.example.data.model.QuestionBankItem
import com.example.data.model.QuestionOption
import com.example.data.model.StudentProfile
import com.example.data.model.Submission
import com.example.data.model.TeacherProfile
import com.example.data.model.UserProfile
import com.example.data.model.ViolationRecord
import com.example.utils.StaffPasscodeHelper
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val userId: String,
    val email: String,
    val displayName: String,
    val role: String,
    val preferredLanguage: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val photoUrl: String = ""
) {
    fun toDomain() = UserProfile(
        id = userId,
        userId = userId,
        email = email,
        displayName = displayName,
        role = role,
        preferredLanguage = preferredLanguage,
        photoUrl = photoUrl,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "students")
data class StudentEntity(
    @PrimaryKey val userId: String,
    val fullName: String,
    val semester: String,
    val rollNumber: String,
    val email: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val photoUrl: String = ""
) {
    fun toDomain() = StudentProfile(
        id = userId,
        userId = userId,
        fullName = fullName,
        semester = semester,
        rollNumber = rollNumber,
        email = email,
        photoUrl = photoUrl,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "teachers")
data class TeacherEntity(
    @PrimaryKey val userId: String,
    val fullName: String,
    val department: String,
    val email: String,
    val approved: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val photoUrl: String = ""
) {
    fun toDomain() = TeacherProfile(
        id = userId,
        userId = userId,
        fullName = fullName,
        department = department,
        email = email,
        approved = approved,
        photoUrl = photoUrl,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "admins")
data class AdminEntity(
    @PrimaryKey val userId: String,
    val email: String,
    val fullName: String,
    val createdAtMillis: Long,
    val photoUrl: String = ""
) {
    fun toDomain() = AdminProfile(
        id = userId,
        userId = userId,
        email = email,
        fullName = fullName,
        photoUrl = photoUrl,
        createdAtMillis = createdAtMillis
    )
}

@Entity(tableName = "exams")
data class ExamEntity(
    @PrimaryKey val id: String,
    val titleEn: String,
    val titleBn: String,
    val subject: String,
    val semester: String,
    val examDate: String,
    val durationMinutes: Int,
    val passPercentage: Int,
    val status: String,
    val teacherId: String,
    val teacherName: String,
    val questionCount: Int,
    val totalMarks: Int,
    val allowEnglish: Boolean,
    val allowBengali: Boolean,
    val instructionsEn: String = "",
    val instructionsBn: String = "",
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDomain() = Exam(
        id = id,
        titleEn = titleEn,
        titleBn = titleBn,
        subject = subject,
        semester = semester,
        examDate = examDate,
        durationMinutes = durationMinutes,
        passPercentage = passPercentage,
        status = status,
        teacherId = teacherId,
        teacherName = teacherName,
        questionCount = questionCount,
        totalMarks = totalMarks,
        allowEnglish = allowEnglish,
        allowBengali = allowBengali,
        instructionsEn = instructionsEn,
        instructionsBn = instructionsBn,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "questions", primaryKeys = ["examId", "id"])
data class QuestionEntity(
    val id: String,
    val examId: String,
    val teacherId: String,
    val published: Boolean,
    val orderIndex: Int,
    val questionEn: String,
    val questionBn: String,
    val marks: Int,
    val optionsJson: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDomain() = ExamQuestion(
        id = id,
        examId = examId,
        teacherId = teacherId,
        published = published,
        orderIndex = orderIndex,
        questionEn = questionEn,
        questionBn = questionBn,
        marks = marks,
        options = LocalJsonCodec.decodeOptions(optionsJson),
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "answer_keys")
data class AnswerKeyEntity(
    @PrimaryKey val examId: String,
    val teacherId: String,
    val answersJson: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDomain() = AnswerKey(
        id = examId,
        examId = examId,
        teacherId = teacherId,
        answers = LocalJsonCodec.decodeStringMap(answersJson),
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "submissions")
data class SubmissionEntity(
    @PrimaryKey val id: String,
    val examId: String,
    val studentId: String,
    val studentName: String,
    val semester: String,
    val language: String,
    val answersJson: String,
    val status: String,
    val violationCount: Int,
    val startedAtMillis: Long,
    val submittedAtMillis: Long?,
    val updatedAtMillis: Long
) {
    fun toDomain() = Submission(
        id = id,
        examId = examId,
        studentId = studentId,
        studentName = studentName,
        semester = semester,
        language = language,
        answers = LocalJsonCodec.decodeStringMap(answersJson),
        status = status,
        violationCount = violationCount,
        startedAtMillis = startedAtMillis,
        submittedAtMillis = submittedAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "results")
data class ResultEntity(
    @PrimaryKey val id: String,
    val examId: String,
    val examTitle: String,
    val subject: String,
    val studentId: String,
    val studentName: String,
    val semester: String,
    val totalQuestions: Int,
    val correctCount: Int,
    val incorrectCount: Int,
    val originalMarks: Double,
    val finalMarks: Double,
    val totalMarks: Double,
    val percentage: Double,
    val rank: Int,
    val status: String,
    val published: Boolean,
    val overrideLogsJson: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDomain() = ExamResult(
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
        status = status,
        published = published,
        overrideLogs = LocalJsonCodec.decodeOverrideLogs(overrideLogsJson),
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "violations")
data class ViolationEntity(
    @PrimaryKey val id: String,
    val examId: String,
    val examTitle: String,
    val submissionId: String,
    val studentId: String,
    val studentName: String,
    val semester: String,
    val violationType: String,
    val status: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDomain() = ViolationRecord(
        id = id,
        examId = examId,
        examTitle = examTitle,
        submissionId = submissionId,
        studentId = studentId,
        studentName = studentName,
        semester = semester,
        violationType = violationType,
        status = status,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "reports")
data class ReportEntity(
    @PrimaryKey val id: String,
    val reportType: String,
    val title: String,
    val examId: String,
    val semester: String,
    val summaryText: String,
    val totalParticipants: Int,
    val averagePercentage: Double,
    val highestMarks: Double,
    val createdBy: String,
    val createdAtMillis: Long
) {
    fun toDomain() = ExamReport(
        id = id,
        reportType = reportType,
        title = title,
        examId = examId,
        semester = semester,
        summaryText = summaryText,
        totalParticipants = totalParticipants,
        averagePercentage = averagePercentage,
        highestMarks = highestMarks,
        createdBy = createdBy,
        createdAtMillis = createdAtMillis
    )
}

@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: String,
    val instituteName: String,
    val defaultDurationMinutes: Int,
    val allowEnglish: Boolean,
    val allowBengali: Boolean,
    val autoTranslateBilingual: Boolean = true,
    val preferredLanguage: String = "en",
    val antiCheatStrictMode: Boolean,
    val autoLockOnSwitch: Boolean,
    val passPercentage: Int,
    val staffPasscodeHash: String = "",
    val teacherPasscodeHash: String = StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH,
    val adminPasscodeHash: String = StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH,
    val updatedAtMillis: Long
) {
    fun toDomain() = InstituteSettings(
        id = id,
        instituteName = instituteName,
        defaultDurationMinutes = defaultDurationMinutes,
        allowEnglish = allowEnglish,
        allowBengali = allowBengali,
        autoTranslateBilingual = autoTranslateBilingual,
        preferredLanguage = preferredLanguage.ifBlank { "en" },
        antiCheatStrictMode = antiCheatStrictMode,
        autoLockOnSwitch = autoLockOnSwitch,
        passPercentage = passPercentage,
        teacherPasscodeHash = teacherPasscodeHash.ifBlank { StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH },
        adminPasscodeHash = adminPasscodeHash.ifBlank {
            staffPasscodeHash.ifBlank { StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH }
        },
        updatedAtMillis = updatedAtMillis
    )
}

@Entity(tableName = "cloud_files")
data class CloudFileEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val category: String,
    val mimeType: String,
    val storagePath: String,
    val localCachePath: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val syncedToCloud: Boolean,
    val createdAtMillis: Long
) {
    fun toDomain() = CloudFileRecord(
        id = id,
        fileName = fileName,
        category = category,
        mimeType = mimeType,
        storagePath = storagePath,
        localCachePath = localCachePath,
        downloadUrl = downloadUrl,
        sizeBytes = sizeBytes,
        syncedToCloud = syncedToCloud,
        createdAtMillis = createdAtMillis
    )
}

@Entity(tableName = "question_bank")
data class QuestionBankEntity(
    @PrimaryKey val id: String,
    val teacherId: String,
    val subject: String,
    val semester: String,
    val setName: String,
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
    val correctOption: String,
    val marks: Int,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDomain() = QuestionBankItem(
        id = id,
        teacherId = teacherId,
        subject = subject,
        semester = semester,
        setName = setName,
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
        marks = marks,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

fun QuestionBankItem.toEntity(): QuestionBankEntity = QuestionBankEntity(
    id = id,
    teacherId = teacherId,
    subject = subject,
    semester = semester,
    setName = setName,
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
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis
)

@Entity(tableName = "translation_cache")
data class TranslationCacheEntity(
    @PrimaryKey val cacheKey: String,
    val sourceLang: String,
    val targetLang: String,
    val sourceText: String,
    val translatedText: String,
    val engineUsed: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

object LocalJsonCodec {
    fun encodeOptions(options: List<QuestionOption>): String {
        val arr = JSONArray()
        options.forEach { opt ->
            arr.put(
                JSONObject().apply {
                    put("key", opt.key)
                    put("textEn", opt.textEn)
                    put("textBn", opt.textBn)
                }
            )
        }
        return arr.toString()
    }

    fun decodeOptions(raw: String): List<QuestionOption> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                QuestionOption(
                    key = obj.optString("key", "A"),
                    textEn = obj.optString("textEn", ""),
                    textBn = obj.optString("textBn", "")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun encodeStringMap(map: Map<String, String>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    fun decodeStringMap(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { key ->
                    put(key, obj.optString(key, ""))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun encodeOverrideLogs(logs: List<OverrideLogEntry>): String {
        val arr = JSONArray()
        logs.forEach { log ->
            arr.put(
                JSONObject().apply {
                    put("originalMarks", log.originalMarks)
                    put("updatedMarks", log.updatedMarks)
                    put("delta", log.delta)
                    put("mode", log.mode)
                    put("reason", log.reason)
                    put("adminName", log.adminName)
                    put("adminId", log.adminId)
                    put("timestampMillis", log.timestampMillis)
                }
            )
        }
        return arr.toString()
    }

    fun decodeOverrideLogs(raw: String): List<OverrideLogEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                OverrideLogEntry(
                    originalMarks = obj.optDouble("originalMarks", 0.0),
                    updatedMarks = obj.optDouble("updatedMarks", 0.0),
                    delta = obj.optDouble("delta", 0.0),
                    mode = obj.optString("mode", ""),
                    reason = obj.optString("reason", ""),
                    adminName = obj.optString("adminName", ""),
                    adminId = obj.optString("adminId", ""),
                    timestampMillis = obj.optLong("timestampMillis", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }
}
