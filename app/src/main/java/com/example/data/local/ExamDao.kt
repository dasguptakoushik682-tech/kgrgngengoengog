package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExamDao {
    // Users & Roles
    @Query("SELECT * FROM users ORDER BY createdAtMillis DESC")
    fun observeAllUsers(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE userId = :userId LIMIT 1")
    fun observeUser(userId: String): Flow<UserEntity?>

    @Query("SELECT * FROM users WHERE userId = :userId LIMIT 1")
    suspend fun getUser(userId: String): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUser(user: UserEntity)

    // Students
    @Query("SELECT * FROM students ORDER BY updatedAtMillis DESC")
    fun observeAllStudents(): Flow<List<StudentEntity>>

    @Query("SELECT * FROM students WHERE userId = :userId LIMIT 1")
    fun observeStudent(userId: String): Flow<StudentEntity?>

    @Query("SELECT * FROM students WHERE userId = :userId LIMIT 1")
    suspend fun getStudent(userId: String): StudentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStudent(student: StudentEntity)

    // Teachers
    @Query("SELECT * FROM teachers ORDER BY updatedAtMillis DESC")
    fun observeAllTeachers(): Flow<List<TeacherEntity>>

    @Query("SELECT * FROM teachers WHERE userId = :userId LIMIT 1")
    fun observeTeacher(userId: String): Flow<TeacherEntity?>

    @Query("SELECT * FROM teachers WHERE userId = :userId LIMIT 1")
    suspend fun getTeacher(userId: String): TeacherEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTeacher(teacher: TeacherEntity)

    @Query("DELETE FROM teachers WHERE userId = :userId")
    suspend fun deleteTeacher(userId: String)

    // Admins
    @Query("SELECT * FROM admins ORDER BY createdAtMillis DESC")
    fun observeAllAdmins(): Flow<List<AdminEntity>>

    @Query("SELECT * FROM admins WHERE userId = :userId LIMIT 1")
    fun observeAdmin(userId: String): Flow<AdminEntity?>

    @Query("SELECT * FROM admins WHERE userId = :userId LIMIT 1")
    suspend fun getAdmin(userId: String): AdminEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAdmin(admin: AdminEntity)

    @Query("DELETE FROM admins WHERE userId = :userId")
    suspend fun deleteAdmin(userId: String)

    // Exams & Questions (Student-facing exam/question queries never read answer_keys)
    @Query("SELECT * FROM exams ORDER BY createdAtMillis DESC")
    fun observeAllExams(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams WHERE status IN ('published', 'locked') ORDER BY createdAtMillis DESC")
    fun observeStudentExams(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams WHERE id = :examId LIMIT 1")
    suspend fun getExam(examId: String): ExamEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExam(exam: ExamEntity)

    @Query("DELETE FROM exams WHERE id = :examId")
    suspend fun deleteExam(examId: String)

    @Query("SELECT * FROM questions WHERE examId = :examId ORDER BY orderIndex ASC")
    suspend fun getQuestionsForExam(examId: String): List<QuestionEntity>

    @Query("SELECT * FROM questions WHERE examId = :examId AND published = 1 ORDER BY orderIndex ASC")
    suspend fun getPublishedQuestionsForExam(examId: String): List<QuestionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestions(questions: List<QuestionEntity>)

    @Query("DELETE FROM questions WHERE examId = :examId")
    suspend fun deleteQuestionsForExam(examId: String)

    @Query("UPDATE questions SET published = :published, updatedAtMillis = :updatedAt WHERE examId = :examId")
    suspend fun updateQuestionsPublished(examId: String, published: Boolean, updatedAt: Long)

    // Answer Keys (separate table, never accessed by student screens)
    @Query("SELECT * FROM answer_keys WHERE examId = :examId LIMIT 1")
    suspend fun getAnswerKey(examId: String): AnswerKeyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnswerKey(key: AnswerKeyEntity)

    @Query("DELETE FROM answer_keys WHERE examId = :examId")
    suspend fun deleteAnswerKey(examId: String)

    // Submissions
    @Query("SELECT * FROM submissions WHERE studentId = :studentId ORDER BY updatedAtMillis DESC")
    fun observeStudentSubmissions(studentId: String): Flow<List<SubmissionEntity>>

    @Query("SELECT * FROM submissions ORDER BY updatedAtMillis DESC")
    fun observeAllSubmissions(): Flow<List<SubmissionEntity>>

    @Query("SELECT * FROM submissions WHERE id = :submissionId LIMIT 1")
    fun observeSubmission(submissionId: String): Flow<SubmissionEntity?>

    @Query("SELECT * FROM submissions WHERE id = :submissionId LIMIT 1")
    suspend fun getSubmission(submissionId: String): SubmissionEntity?

    @Query("SELECT * FROM submissions WHERE status = 'submitted'")
    suspend fun getPendingSubmissions(): List<SubmissionEntity>

    @Query("SELECT * FROM submissions")
    suspend fun getAllSubmissionsOnce(): List<SubmissionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubmission(submission: SubmissionEntity)

    @Query("DELETE FROM submissions WHERE id = :submissionId")
    suspend fun deleteSubmission(submissionId: String)

    @Query("DELETE FROM submissions WHERE examId = :examId")
    suspend fun deleteSubmissionsForExam(examId: String)

    // Results & Rankings
    @Query("SELECT * FROM results WHERE studentId = :studentId ORDER BY updatedAtMillis DESC")
    fun observeStudentResults(studentId: String): Flow<List<ResultEntity>>

    @Query("SELECT * FROM results WHERE published = 1 ORDER BY CASE WHEN rank <= 0 THEN 999999 ELSE rank END ASC, percentage DESC")
    fun observePublishedRankings(): Flow<List<ResultEntity>>

    @Query("SELECT * FROM results ORDER BY examTitle ASC, CASE WHEN rank <= 0 THEN 999999 ELSE rank END ASC, percentage DESC")
    fun observeAllResults(): Flow<List<ResultEntity>>

    @Query("SELECT * FROM results WHERE id = :resultId LIMIT 1")
    suspend fun getResult(resultId: String): ResultEntity?

    @Query("SELECT * FROM results WHERE examId = :examId")
    suspend fun getResultsForExam(examId: String): List<ResultEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResult(result: ResultEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResults(results: List<ResultEntity>)

    @Query("DELETE FROM results WHERE id = :resultId")
    suspend fun deleteResult(resultId: String)

    @Query("DELETE FROM results WHERE examId = :examId")
    suspend fun deleteResultsForExam(examId: String)

    // Violations
    @Query("SELECT * FROM violations ORDER BY createdAtMillis DESC")
    fun observeViolations(): Flow<List<ViolationEntity>>

    @Query("SELECT * FROM violations ORDER BY createdAtMillis DESC")
    suspend fun getAllViolationsOnce(): List<ViolationEntity>

    @Query("SELECT * FROM violations WHERE submissionId = :submissionId")
    suspend fun getViolationsForSubmission(submissionId: String): List<ViolationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertViolation(violation: ViolationEntity)

    @Query("UPDATE violations SET status = :status, updatedAtMillis = :updatedAt WHERE id = :violationId")
    suspend fun updateViolationStatus(violationId: String, status: String, updatedAt: Long)

    @Query("DELETE FROM violations WHERE id = :violationId")
    suspend fun deleteViolation(violationId: String)

    @Query("DELETE FROM violations WHERE examId = :examId")
    suspend fun deleteViolationsForExam(examId: String)

    @Query("DELETE FROM violations")
    suspend fun clearAllViolations()

    // Reports
    @Query("SELECT * FROM reports ORDER BY createdAtMillis DESC")
    fun observeReports(): Flow<List<ReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: ReportEntity)

    // Settings
    @Query("SELECT * FROM settings WHERE id = 'institute' LIMIT 1")
    fun observeSettings(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 'institute' LIMIT 1")
    suspend fun getSettings(): SettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: SettingsEntity)

    // Cloud Storage Files Vault
    @Query("SELECT * FROM cloud_files ORDER BY createdAtMillis DESC")
    fun observeCloudFiles(): Flow<List<CloudFileEntity>>

    @Query("SELECT * FROM cloud_files WHERE id = :fileId LIMIT 1")
    suspend fun getCloudFile(fileId: String): CloudFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCloudFile(file: CloudFileEntity)

    @Query("DELETE FROM cloud_files WHERE id = :fileId")
    suspend fun deleteCloudFile(fileId: String)

    // Reusable Question Bank (subject-wise & semester-wise sets, teacher/admin only)
    @Query("SELECT * FROM question_bank ORDER BY updatedAtMillis DESC, subject ASC")
    fun observeQuestionBank(): Flow<List<QuestionBankEntity>>

    @Query("SELECT * FROM question_bank WHERE id = :itemId LIMIT 1")
    suspend fun getQuestionBankItem(itemId: String): QuestionBankEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestionBankItems(items: List<QuestionBankEntity>)

    @Query("DELETE FROM question_bank WHERE id = :itemId")
    suspend fun deleteQuestionBankItem(itemId: String)

    @Query("DELETE FROM question_bank WHERE setName = :setName")
    suspend fun deleteQuestionBankSet(setName: String)

    // Persistent Local Translation Cache (avoids repeat remote/Gemini calls for identical questions)
    @Query("SELECT * FROM translation_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getCachedTranslation(cacheKey: String): TranslationCacheEntity?

    @Query("SELECT * FROM translation_cache WHERE cacheKey IN (:cacheKeys)")
    suspend fun getCachedTranslations(cacheKeys: List<String>): List<TranslationCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTranslationCache(entries: List<TranslationCacheEntity>)

    @Query("SELECT COUNT(*) FROM translation_cache")
    suspend fun countCachedTranslations(): Int

    @Query("SELECT COUNT(*) FROM translation_cache")
    fun observeCachedTranslationCount(): Flow<Int>

    @Query("DELETE FROM translation_cache")
    suspend fun clearTranslationCache()
}
