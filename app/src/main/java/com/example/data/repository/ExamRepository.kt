package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.data.firebase.FirebaseStorageRepository
import com.example.data.firebase.FirestoreSyncRepository
import com.example.data.local.AdminEntity
import com.example.data.local.AnswerKeyEntity
import com.example.data.local.ExamDao
import com.example.data.local.ExamDatabase
import com.example.data.local.ExamEntity
import com.example.data.local.LocalJsonCodec
import com.example.data.local.QuestionEntity
import com.example.data.local.ReportEntity
import com.example.data.local.ResultEntity
import com.example.data.local.SettingsEntity
import com.example.data.local.StudentEntity
import com.example.data.local.SubmissionEntity
import com.example.data.local.TeacherEntity
import com.example.data.local.UserEntity
import com.example.data.local.ViolationEntity
import com.example.data.local.toEntity
import com.example.data.model.AdminInvite
import com.example.data.model.AdminProfile
import com.example.data.model.AnswerKey
import com.example.data.model.CloudFileRecord
import com.example.data.model.Exam
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.ExamLanguage
import com.example.data.model.ExamQuestion
import com.example.data.model.ExamReport
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.OverrideLogEntry
import com.example.data.model.QuestionBankItem
import com.example.data.model.QuestionDraft
import com.example.data.model.QuestionOption
import com.example.data.model.StorageCategory
import com.example.data.model.StorageDiagnosticReport
import com.example.data.model.StudentProfile
import com.example.data.model.Submission
import com.example.data.model.TeacherProfile
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.ViolationRecord
import com.example.data.model.displayTitle
import com.example.data.model.toQuestionBankItem
import com.example.utils.LoginRateLimiter
import com.example.utils.StaffPasscodeHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

data class PasscodeAuthResult(
    val success: Boolean,
    val remainingAttempts: Int = 5,
    val cooldownSeconds: Int = 0,
    val errorMessage: String? = null
)

data class SubmitExamOutcome(
    val submissionId: String,
    val evaluated: Boolean
)

class ExamRepository(
    private val database: ExamDatabase,
    private val dao: ExamDao = database.examDao(),
    private val cloudSync: FirestoreSyncRepository? = null,
    private val storageRepo: FirebaseStorageRepository? = null,
    private val rateLimiter: LoginRateLimiter = LoginRateLimiter()
) {
    constructor(context: Context) : this(ExamDatabase.getInstance(context))

    private val violationMutex = Mutex()
    private val evaluationMutex = Mutex()

    suspend fun ensureDefaultsInitialized() {
        val now = System.currentTimeMillis()
        if (dao.getSettings() == null) {
            dao.upsertSettings(
                SettingsEntity(
                    id = "institute",
                    instituteName = "Vidyasagar Institute",
                    defaultDurationMinutes = 30,
                    allowEnglish = true,
                    allowBengali = true,
                    autoTranslateBilingual = true,
                    preferredLanguage = "en",
                    antiCheatStrictMode = true,
                    autoLockOnSwitch = true,
                    passPercentage = 40,
                    staffPasscodeHash = "",
                    teacherPasscodeHash = StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH,
                    adminPasscodeHash = StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH,
                    updatedAtMillis = now
                )
            )
        }
        if (dao.getUser("local_admin") == null) {
            dao.upsertUser(
                UserEntity(
                    userId = "local_admin",
                    email = "admin@vidyasagar.edu",
                    displayName = "Institute Administrator",
                    role = UserRole.ADMIN.wireValue,
                    preferredLanguage = "en",
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
        }
        if (dao.getAdmin("local_admin") == null) {
            dao.upsertAdmin(
                AdminEntity(
                    userId = "local_admin",
                    email = "admin@vidyasagar.edu",
                    fullName = "Institute Administrator",
                    createdAtMillis = now
                )
            )
        }
        if (dao.getUser("local_teacher") == null) {
            dao.upsertUser(
                UserEntity(
                    userId = "local_teacher",
                    email = "faculty@vidyasagar.edu",
                    displayName = "Senior Faculty",
                    role = UserRole.TEACHER.wireValue,
                    preferredLanguage = "en",
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
            dao.upsertTeacher(
                TeacherEntity(
                    userId = "local_teacher",
                    fullName = "Senior Faculty",
                    department = "Academic Faculty",
                    email = "faculty@vidyasagar.edu",
                    approved = true,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
        }
    }

    // --- STUDENT PROFILES ---

    fun observeStudentProfile(studentId: String): Flow<StudentProfile?> =
        dao.observeStudent(studentId).map { it?.toDomain() }

    fun observeUserProfile(userId: String): Flow<UserProfile?> =
        dao.observeUser(userId).map { it?.toDomain() }

    fun observeAllUsers(): Flow<List<UserProfile>> =
        dao.observeAllUsers().map { list -> list.map { it.toDomain() } }

    fun observeAllStudents(): Flow<List<StudentProfile>> =
        dao.observeAllStudents().map { list -> list.map { it.toDomain() } }

    fun observeAllTeachers(): Flow<List<TeacherProfile>> =
        dao.observeAllTeachers().map { list -> list.map { it.toDomain() } }

    fun observeTeacherProfile(userId: String): Flow<TeacherProfile?> =
        dao.observeTeacher(userId).map { it?.toDomain() }

    fun observeAdminProfile(userId: String): Flow<AdminProfile?> =
        dao.observeAdmin(userId).map { it?.toDomain() }

    fun observeAdminInvites(): Flow<List<AdminInvite>> =
        cloudSync?.adminInvites ?: emptyFlow()

    suspend fun uploadAndSaveProfilePicture(
        uri: Uri,
        targetId: String,
        activeRole: UserRole?
    ): Result<String> {
        return try {
            val repo = storageRepo
                ?: return Result.failure(IllegalStateException("Storage service unavailable."))
            val resolvedId = cloudSync?.cloudUid?.value?.takeIf { it.isNotBlank() } ?: targetId
            val (localUri, remoteUrl) = repo.uploadProfilePicture(uri, resolvedId).getOrThrow()
            val persistedUrl = remoteUrl.ifBlank { localUri }
            val now = System.currentTimeMillis()
            var resolvedRole = activeRole ?: cloudSync?.cloudRole?.value ?: UserRole.STUDENT

            database.withTransaction {
                dao.getUser(resolvedId)?.let { existingUser ->
                    resolvedRole = UserRole.fromWire(existingUser.role)
                    dao.upsertUser(
                        existingUser.copy(
                            photoUrl = persistedUrl,
                            updatedAtMillis = now
                        )
                    )
                }
                dao.getStudent(resolvedId)?.let { existingStudent ->
                    dao.upsertStudent(
                        existingStudent.copy(
                            photoUrl = persistedUrl,
                            updatedAtMillis = now
                        )
                    )
                }
                dao.getTeacher(resolvedId)?.let { existingTeacher ->
                    dao.upsertTeacher(
                        existingTeacher.copy(
                            photoUrl = persistedUrl,
                            updatedAtMillis = now
                        )
                    )
                }
                dao.getAdmin(resolvedId)?.let { existingAdmin ->
                    dao.upsertAdmin(
                        existingAdmin.copy(
                            photoUrl = persistedUrl
                        )
                    )
                }
            }
            if (remoteUrl.isNotBlank()) {
                cloudSync?.pushUserPhotoUrl(resolvedId, resolvedRole, remoteUrl)?.getOrThrow()
            }
            Result.success(persistedUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveStudentProfile(
        studentId: String,
        fullName: String,
        semester: String,
        rollNumber: String,
        preferredLanguageCode: String,
        email: String = ""
    ): Result<String> {
        return try {
            val cleanName = fullName.trim().take(100)
            val cleanSemester = semester.trim().take(40)
            val cleanRoll = rollNumber.trim().take(40)
            require(cleanName.isNotEmpty()) { "Full name is required." }
            require(cleanSemester.isNotEmpty()) { "Semester is required." }

            val now = System.currentTimeMillis()
            val cloudUid = cloudSync?.cloudUid?.value?.takeIf { it.isNotBlank() }
            val resolvedId = cloudUid ?: studentId.ifBlank { "student_${UUID.randomUUID().toString().take(8)}" }
            val existingStudent = dao.getStudent(resolvedId)
            val existingUser = dao.getUser(resolvedId)
            val resolvedEmail = email.trim().take(200)
                .ifBlank { existingStudent?.email.orEmpty() }
                .ifBlank { cloudSync?.cloudEmail?.value.orEmpty() }
            val preservedLocalRole = existingUser?.role?.takeIf { it.isNotBlank() }
                ?: cloudSync?.cloudRole?.value?.wireValue
                ?: UserRole.STUDENT.wireValue

            val savedEntity = StudentEntity(
                userId = resolvedId,
                fullName = cleanName,
                semester = cleanSemester,
                rollNumber = cleanRoll,
                email = resolvedEmail,
                createdAtMillis = existingStudent?.createdAtMillis ?: now,
                updatedAtMillis = now,
                photoUrl = existingStudent?.photoUrl.orEmpty().ifBlank { existingUser?.photoUrl.orEmpty() }
            )

            database.withTransaction {
                dao.upsertStudent(savedEntity)
                dao.upsertUser(
                    UserEntity(
                        userId = resolvedId,
                        email = existingUser?.email.orEmpty().ifBlank { resolvedEmail },
                        displayName = existingUser?.displayName?.takeIf { it.isNotBlank() } ?: cleanName,
                        role = preservedLocalRole,
                        preferredLanguage = preferredLanguageCode,
                        createdAtMillis = existingUser?.createdAtMillis ?: now,
                        updatedAtMillis = now,
                        photoUrl = existingUser?.photoUrl.orEmpty().ifBlank { existingStudent?.photoUrl.orEmpty() }
                    )
                )
            }
            cloudSync?.pushStudent(savedEntity.toDomain())?.getOrThrow()
            Result.success(resolvedId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updatePreferredLanguage(userId: String, languageCode: String): Result<Unit> {
        return try {
            val existing = dao.getUser(userId)
            if (existing != null) {
                dao.upsertUser(
                    existing.copy(
                        preferredLanguage = languageCode,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
            val currentSettings = dao.getSettings()
            if (currentSettings != null) {
                dao.upsertSettings(
                    currentSettings.copy(
                        preferredLanguage = languageCode,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun assignUserRole(
        targetUser: UserProfile,
        newRole: UserRole,
        department: String = "Academic Faculty"
    ): Result<Unit> {
        return try {
            val now = System.currentTimeMillis()
            database.withTransaction {
                val existingUser = dao.getUser(targetUser.userId)
                val preservedPhoto = existingUser?.photoUrl.orEmpty().ifBlank { targetUser.photoUrl }
                dao.upsertUser(
                    UserEntity(
                        userId = targetUser.userId,
                        email = targetUser.email,
                        displayName = targetUser.displayName.ifBlank { "Scholar" },
                        role = newRole.wireValue,
                        preferredLanguage = existingUser?.preferredLanguage ?: targetUser.preferredLanguage,
                        createdAtMillis = existingUser?.createdAtMillis ?: now,
                        updatedAtMillis = now,
                        photoUrl = preservedPhoto
                    )
                )
                when (newRole) {
                    UserRole.ADMIN -> {
                        val existingTeacher = dao.getTeacher(targetUser.userId)
                        val existingAdmin = dao.getAdmin(targetUser.userId)
                        dao.upsertAdmin(
                            AdminEntity(
                                userId = targetUser.userId,
                                email = targetUser.email,
                                fullName = targetUser.displayName.ifBlank { "Administrator" },
                                createdAtMillis = existingAdmin?.createdAtMillis ?: now,
                                photoUrl = existingAdmin?.photoUrl.orEmpty().ifBlank { preservedPhoto }
                            )
                        )
                        dao.upsertTeacher(
                            TeacherEntity(
                                userId = targetUser.userId,
                                fullName = targetUser.displayName.ifBlank { "Administrator" },
                                department = department.take(80).ifBlank { "Administration" },
                                email = targetUser.email,
                                approved = true,
                                createdAtMillis = existingTeacher?.createdAtMillis ?: now,
                                updatedAtMillis = now,
                                photoUrl = existingTeacher?.photoUrl.orEmpty().ifBlank { preservedPhoto }
                            )
                        )
                    }
                    UserRole.TEACHER -> {
                        dao.deleteAdmin(targetUser.userId)
                        val existingTeacher = dao.getTeacher(targetUser.userId)
                        dao.upsertTeacher(
                            TeacherEntity(
                                userId = targetUser.userId,
                                fullName = targetUser.displayName.ifBlank { "Faculty" },
                                department = department.take(80).ifBlank { "Academic Faculty" },
                                email = targetUser.email,
                                approved = true,
                                createdAtMillis = existingTeacher?.createdAtMillis ?: now,
                                updatedAtMillis = now,
                                photoUrl = existingTeacher?.photoUrl.orEmpty().ifBlank { preservedPhoto }
                            )
                        )
                    }
                    UserRole.STUDENT -> {
                        dao.deleteAdmin(targetUser.userId)
                        dao.deleteTeacher(targetUser.userId)
                    }
                }
            }
            cloudSync?.pushAssignUserRole(targetUser, newRole, department)?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun inviteAdminByEmail(email: String, fullName: String): Result<Unit> {
        return try {
            val normalized = email.trim().lowercase().take(200)
            require(normalized.contains("@") && normalized.contains(".")) {
                "Enter a valid Google email address."
            }
            val cleanName = fullName.trim().ifBlank { normalized.substringBefore("@") }.take(100)
            val matchedUser = dao.observeAllUsers().first().firstOrNull {
                it.email.trim().lowercase() == normalized
            }?.toDomain()
            if (matchedUser != null) {
                assignUserRole(matchedUser, UserRole.ADMIN, "Administration").getOrThrow()
            }
            cloudSync?.inviteAdminByEmail(normalized, cleanName)?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun removeAdminInvite(email: String): Result<Unit> {
        return try {
            val normalized = email.trim().lowercase()
            require(normalized.isNotBlank()) { "Invite email is required." }
            cloudSync?.removeAdminInvite(normalized)?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- EXAMS, QUESTIONS & ANSWER KEYS ---

    fun observeExams(role: UserRole): Flow<List<Exam>> {
        val source = when (role) {
            UserRole.STUDENT -> dao.observeStudentExams()
            UserRole.ADMIN, UserRole.TEACHER -> dao.observeAllExams()
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    suspend fun getExamQuestionsForSession(
        examId: String,
        role: UserRole
    ): Result<List<ExamQuestion>> {
        return try {
            var entities = if (role == UserRole.STUDENT) {
                dao.getPublishedQuestionsForExam(examId)
            } else {
                dao.getQuestionsForExam(examId)
            }
            if (entities.isEmpty() && cloudSync?.isCloudConnected?.value == true) {
                if (cloudSync.refreshQuestionsForExam(examId, role, dao)) {
                    entities = if (role == UserRole.STUDENT) {
                        dao.getPublishedQuestionsForExam(examId)
                    } else {
                        dao.getQuestionsForExam(examId)
                    }
                }
            }
            Result.success(entities.map { it.toDomain() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAnswerKeyForEditor(examId: String): Result<AnswerKey?> {
        return try {
            Result.success(dao.getAnswerKey(examId)?.toDomain())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveExamWithQuestionsAndKey(
        existingExamId: String?,
        titleEn: String,
        titleBn: String,
        subject: String,
        semester: String,
        examDate: String,
        durationMinutes: Int,
        passPercentage: Int,
        allowEnglish: Boolean,
        allowBengali: Boolean,
        publishImmediately: Boolean,
        drafts: List<QuestionDraft>,
        teacherId: String,
        teacherName: String,
        instructionsEn: String = "",
        instructionsBn: String = ""
    ): Result<String> {
        return try {
            require(titleEn.isNotBlank() || titleBn.isNotBlank()) { "Exam title is required." }
            require(subject.isNotBlank()) { "Subject is required." }
            require(semester.isNotBlank()) { "Semester is required." }
            require(allowEnglish || allowBengali) { "Enable at least one exam language (English or Bengali)." }
            require(drafts.isNotEmpty()) { "Add at least one question before saving." }
            require(drafts.size <= ExamDomainHelpers.MAX_EXAM_QUESTIONS) {
                "Maximum ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions per exam."
            }

            val bengaliOnly = !allowEnglish && allowBengali
            val englishOnly = allowEnglish && !allowBengali

            val safeTitleEn = when {
                bengaliOnly -> ""
                englishOnly -> titleEn.trim().ifBlank { titleBn.trim() }.take(200)
                else -> titleEn.trim().take(200)
            }
            val safeTitleBn = when {
                englishOnly -> ""
                bengaliOnly -> titleBn.trim().ifBlank { titleEn.trim() }.take(300)
                else -> titleBn.trim().take(300)
            }
            val safeInstructionsEn = when {
                bengaliOnly -> ""
                else -> instructionsEn.trim().take(2000)
            }
            val safeInstructionsBn = when {
                englishOnly -> ""
                else -> instructionsBn.trim().take(3000)
            }

            if (publishImmediately) {
                val translationError = ExamDomainHelpers.validateGeneralSubjectTranslations(
                    titleEn = safeTitleEn,
                    titleBn = safeTitleBn,
                    instructionsEn = safeInstructionsEn,
                    instructionsBn = safeInstructionsBn,
                    allowEnglish = allowEnglish,
                    allowBengali = allowBengali,
                    drafts = drafts
                )
                require(translationError == null) {
                    translationError ?: ExamDomainHelpers.BENGALI_TRANSLATION_INCOMPLETE_MSG
                }

                val missingKeys = drafts.mapIndexedNotNull { idx, d ->
                    if (d.correctOption !in listOf("A", "B", "C", "D")) idx + 1 else null
                }
                require(missingKeys.isEmpty()) {
                    "Select the correct answer for every question before publishing (missing Q${missingKeys.joinToString(", Q")})."
                }
            }

            val now = System.currentTimeMillis()
            val examId = existingExamId?.takeIf { it.isNotBlank() }
                ?: "exam_${UUID.randomUUID().toString().take(10)}"
            val existingExam = dao.getExam(examId)
            val ownerId = when {
                existingExam == null -> teacherId
                (existingExam.teacherId == "local_teacher" || existingExam.teacherId == "local_admin") &&
                    teacherId.isNotBlank() && !teacherId.startsWith("local_") -> teacherId
                else -> existingExam.teacherId
            }
            val totalMarks = drafts.sumOf { it.marks.coerceIn(1, 100) }.coerceAtMost(2000)
            val status = if (publishImmediately) "published" else "draft"

            val questionEntities = mutableListOf<QuestionEntity>()
            val answerKeyMap = mutableMapOf<String, String>()

            drafts.forEachIndexed { index, draft ->
                val qId = draft.id.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                val qEnResolved = when {
                    bengaliOnly -> ""
                    englishOnly -> draft.questionEn.trim().ifBlank { draft.questionBn.trim() }.take(2000)
                    else -> draft.questionEn.trim().take(2000)
                }
                val qBnResolved = when {
                    englishOnly -> ""
                    bengaliOnly -> draft.questionBn.trim().ifBlank { draft.questionEn.trim() }.take(3000)
                    else -> draft.questionBn.trim().take(3000)
                }
                fun resolveOption(optEn: String, optBn: String, enFallback: String, bnFallback: String): Pair<String, String> {
                    return when {
                        bengaliOnly -> "" to optBn.trim().ifBlank { optEn.trim() }.ifBlank { bnFallback }.take(1500)
                        englishOnly -> optEn.trim().ifBlank { optBn.trim() }.ifBlank { enFallback }.take(1000) to ""
                        else -> optEn.trim().take(1000) to optBn.trim().take(1500)
                    }
                }
                val (aEn, aBn) = resolveOption(draft.optionAEn, draft.optionABn, "Option A", "বিকল্প ক")
                val (bEn, bBn) = resolveOption(draft.optionBEn, draft.optionBBn, "Option B", "বিকল্প খ")
                val (cEn, cBn) = resolveOption(draft.optionCEn, draft.optionCBn, "Option C", "বিকল্প গ")
                val (dEn, dBn) = resolveOption(draft.optionDEn, draft.optionDBn, "Option D", "বিকল্প ঘ")
                val opts = listOf(
                    QuestionOption(key = "A", textEn = aEn, textBn = aBn),
                    QuestionOption(key = "B", textEn = bEn, textBn = bBn),
                    QuestionOption(key = "C", textEn = cEn, textBn = cBn),
                    QuestionOption(key = "D", textEn = dEn, textBn = dBn)
                )
                questionEntities.add(
                    QuestionEntity(
                        id = qId,
                        examId = examId,
                        teacherId = ownerId,
                        published = publishImmediately,
                        orderIndex = index,
                        questionEn = qEnResolved,
                        questionBn = qBnResolved,
                        marks = draft.marks.coerceIn(1, 100),
                        optionsJson = LocalJsonCodec.encodeOptions(opts),
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                )
                if (draft.correctOption in listOf("A", "B", "C", "D")) {
                    answerKeyMap[qId] = draft.correctOption
                }
            }

            val existingKey = dao.getAnswerKey(examId)
            val savedExamEntity = ExamEntity(
                id = examId,
                titleEn = safeTitleEn,
                titleBn = safeTitleBn,
                subject = subject.trim().take(120),
                semester = semester.trim().take(40),
                examDate = examDate.trim().take(40),
                durationMinutes = durationMinutes.coerceIn(1, 600),
                passPercentage = passPercentage.coerceIn(0, 100),
                status = status,
                teacherId = ownerId,
                teacherName = teacherName.trim().ifBlank { "Faculty" }.take(100),
                questionCount = drafts.size,
                totalMarks = totalMarks,
                allowEnglish = allowEnglish,
                allowBengali = allowBengali,
                instructionsEn = safeInstructionsEn,
                instructionsBn = safeInstructionsBn,
                createdAtMillis = existingExam?.createdAtMillis ?: now,
                updatedAtMillis = now
            )

            database.withTransaction {
                dao.upsertExam(savedExamEntity)
                dao.deleteQuestionsForExam(examId)
                dao.upsertQuestions(questionEntities)
                dao.upsertAnswerKey(
                    AnswerKeyEntity(
                        examId = examId,
                        teacherId = ownerId,
                        answersJson = LocalJsonCodec.encodeStringMap(answerKeyMap),
                        createdAtMillis = existingKey?.createdAtMillis ?: now,
                        updatedAtMillis = now
                    )
                )
            }
            cloudSync?.pushExamBundle(
                exam = savedExamEntity.toDomain(),
                questions = questionEntities.map { it.toDomain() },
                answerKeyMap = answerKeyMap
            )?.getOrThrow()
            Result.success(examId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateExamStatus(examId: String, newStatus: String): Result<Unit> {
        return try {
            val exam = dao.getExam(examId) ?: throw IllegalStateException("Exam not found.")
            val questions = dao.getQuestionsForExam(examId)
            val publishedFlag = (newStatus == "published")
            if (publishedFlag) {
                val key = dao.getAnswerKey(examId)?.toDomain()
                val keyAnswers = key?.answers.orEmpty()
                require(exam.questionCount > 0 && questions.isNotEmpty()) {
                    "Cannot publish an exam with zero questions."
                }
                val domainQuestions = questions.map { it.toDomain() }
                val draftReconstructed = domainQuestions.map { q ->
                    val oA = q.options.firstOrNull { it.key == "A" }
                    val oB = q.options.firstOrNull { it.key == "B" }
                    val oC = q.options.firstOrNull { it.key == "C" }
                    val oD = q.options.firstOrNull { it.key == "D" }
                    QuestionDraft(
                        id = q.id,
                        questionEn = q.questionEn,
                        questionBn = q.questionBn,
                        optionAEn = oA?.textEn.orEmpty(),
                        optionABn = oA?.textBn.orEmpty(),
                        optionBEn = oB?.textEn.orEmpty(),
                        optionBBn = oB?.textBn.orEmpty(),
                        optionCEn = oC?.textEn.orEmpty(),
                        optionCBn = oC?.textBn.orEmpty(),
                        optionDEn = oD?.textEn.orEmpty(),
                        optionDBn = oD?.textBn.orEmpty(),
                        correctOption = keyAnswers[q.id].orEmpty(),
                        marks = q.marks
                    )
                }
                val translationError = ExamDomainHelpers.validateGeneralSubjectTranslations(
                    titleEn = exam.titleEn,
                    titleBn = exam.titleBn,
                    instructionsEn = exam.instructionsEn,
                    instructionsBn = exam.instructionsBn,
                    allowEnglish = exam.allowEnglish,
                    allowBengali = exam.allowBengali,
                    drafts = draftReconstructed
                )
                require(translationError == null) {
                    translationError ?: ExamDomainHelpers.BENGALI_TRANSLATION_INCOMPLETE_MSG
                }
                val missing = questions.filter { q ->
                    keyAnswers[q.id] !in listOf("A", "B", "C", "D")
                }
                require(missing.isEmpty()) {
                    "Every question must have a selected correct answer before publishing."
                }
            }
            val now = System.currentTimeMillis()
            val cloudUid = cloudSync?.cloudUid?.value
            val resolvedTeacherId = if (
                (exam.teacherId == "local_teacher" || exam.teacherId == "local_admin") &&
                !cloudUid.isNullOrBlank()
            ) {
                cloudUid
            } else {
                exam.teacherId
            }
            val updatedExam = exam.copy(
                status = newStatus,
                teacherId = resolvedTeacherId,
                updatedAtMillis = now
            )
            database.withTransaction {
                dao.upsertExam(updatedExam)
                dao.updateQuestionsPublished(examId, publishedFlag, now)
            }
            if (cloudSync != null && cloudSync.isCloudConnected.value) {
                if (cloudSync.examExistsInCloud(examId)) {
                    cloudSync.pushExamStatus(examId, newStatus, publishedFlag).getOrThrow()
                } else {
                    val refreshedQuestions = dao.getQuestionsForExam(examId).map { it.toDomain() }
                    val keyAnswers = dao.getAnswerKey(examId)?.toDomain()?.answers.orEmpty()
                    cloudSync.pushExamBundle(
                        exam = updatedExam.toDomain(),
                        questions = refreshedQuestions,
                        answerKeyMap = keyAnswers
                    ).getOrThrow()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteExam(examId: String): Result<Unit> {
        return try {
            database.withTransaction {
                dao.deleteQuestionsForExam(examId)
                dao.deleteAnswerKey(examId)
                dao.deleteResultsForExam(examId)
                dao.deleteViolationsForExam(examId)
                dao.deleteSubmissionsForExam(examId)
                dao.deleteExam(examId)
            }
            cloudSync?.deleteExamCloud(examId)?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- STUDENT SUBMISSIONS & ANTI-CHEATING ---

    fun observeStudentSubmissions(studentId: String): Flow<List<Submission>> =
        dao.observeStudentSubmissions(studentId).map { list -> list.map { it.toDomain() } }

    fun observeAllSubmissions(): Flow<List<Submission>> =
        dao.observeAllSubmissions().map { list -> list.map { it.toDomain() } }

    fun observeSubmission(submissionId: String): Flow<Submission?> =
        dao.observeSubmission(submissionId).map { it?.toDomain() }

    suspend fun startOrResumeSubmission(
        exam: Exam,
        studentId: String,
        studentName: String,
        semester: String,
        languageCode: String
    ): Result<Submission> {
        return try {
            val effectiveStudentId = cloudSync?.cloudUid?.value?.takeIf { it.isNotBlank() } ?: studentId
            val resolvedLanguage = ExamDomainHelpers.resolveAllowedExamLanguage(
                ExamLanguage.fromCode(languageCode),
                exam
            ).code
            val submissionId = "${exam.id}_$effectiveStudentId"
            val existing = dao.getSubmission(submissionId)
            val now = System.currentTimeMillis()
            if (existing != null) {
                if (existing.status == "in_progress") {
                    // Never overwrite startedAtMillis — wall-clock timer resumes from original timestamp
                    val clampedLanguage = ExamDomainHelpers.resolveAllowedExamLanguage(
                        ExamLanguage.fromCode(existing.language),
                        exam
                    ).code
                    val finalLang = if (ExamDomainHelpers.isLanguageSwitchAllowed(exam)) {
                        resolvedLanguage
                    } else {
                        clampedLanguage
                    }
                    val updated = existing.copy(language = finalLang, updatedAtMillis = now)
                    dao.upsertSubmission(updated)
                    val domain = updated.toDomain()
                    cloudSync?.pushSubmission(domain, isCreate = false)?.getOrThrow()
                    Result.success(domain)
                } else {
                    Result.success(existing.toDomain())
                }
            } else {
                val safeName = studentName.trim().ifBlank { "Student" }.take(100)
                val safeSemester = semester.trim().ifBlank { "Semester 1" }.take(40)
                val entity = SubmissionEntity(
                    id = submissionId,
                    examId = exam.id,
                    studentId = effectiveStudentId,
                    studentName = safeName,
                    semester = safeSemester,
                    language = resolvedLanguage,
                    answersJson = "{}",
                    status = "in_progress",
                    violationCount = 0,
                    startedAtMillis = now,
                    submittedAtMillis = null,
                    updatedAtMillis = now
                )
                dao.upsertSubmission(entity)
                val domain = entity.toDomain()
                cloudSync?.pushSubmission(domain, isCreate = true)?.getOrThrow()
                Result.success(domain)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveSubmissionAnswers(
        submissionId: String,
        answers: Map<String, String>,
        languageCode: String
    ): Result<Unit> {
        return try {
            val existing = dao.getSubmission(submissionId) ?: return Result.success(Unit)
            val updated = existing.copy(
                answersJson = LocalJsonCodec.encodeStringMap(answers),
                language = languageCode,
                updatedAtMillis = System.currentTimeMillis()
            )
            dao.upsertSubmission(updated)
            cloudSync?.pushSubmission(updated.toDomain(), isCreate = false)?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun submitExam(
        exam: Exam,
        studentId: String,
        submissionId: String,
        answers: Map<String, String>,
        languageCode: String,
        studentName: String,
        semester: String
    ): Result<SubmitExamOutcome> {
        return try {
            val now = System.currentTimeMillis()
            val effectiveStudentId = cloudSync?.cloudUid?.value?.takeIf { it.isNotBlank() } ?: studentId
            val safeName = studentName.trim().ifBlank { "Student" }.take(100)
            val safeSemester = semester.trim().ifBlank { "Semester 1" }.take(40)
            val resolvedLang = ExamDomainHelpers.resolveAllowedExamLanguage(
                ExamLanguage.fromCode(languageCode),
                exam
            ).code

            var savedSubEntity: SubmissionEntity? = null
            var pendingResultEntity: ResultEntity? = null
            database.withTransaction {
                val existingSub = dao.getSubmission(submissionId)
                val entity = SubmissionEntity(
                    id = submissionId,
                    examId = exam.id,
                    studentId = effectiveStudentId,
                    studentName = safeName,
                    semester = safeSemester,
                    language = resolvedLang,
                    answersJson = LocalJsonCodec.encodeStringMap(answers),
                    status = "submitted",
                    violationCount = existingSub?.violationCount ?: 0,
                    startedAtMillis = existingSub?.startedAtMillis ?: now,
                    submittedAtMillis = now,
                    updatedAtMillis = now
                )
                savedSubEntity = entity
                dao.upsertSubmission(entity)
                val existingResult = dao.getResult(submissionId)
                if (existingResult == null) {
                    val createdPending = ResultEntity(
                        id = submissionId,
                        examId = exam.id,
                        examTitle = exam.displayTitle().take(200),
                        subject = exam.subject.take(120),
                        studentId = effectiveStudentId,
                        studentName = safeName,
                        semester = safeSemester,
                        totalQuestions = exam.questionCount,
                        correctCount = 0,
                        incorrectCount = 0,
                        originalMarks = 0.0,
                        finalMarks = 0.0,
                        totalMarks = exam.totalMarks.toDouble(),
                        percentage = 0.0,
                        rank = 0,
                        status = "submitted",
                        published = false,
                        overrideLogsJson = "[]",
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                    dao.upsertResult(createdPending)
                    pendingResultEntity = createdPending
                } else {
                    pendingResultEntity = existingResult
                }
            }
            savedSubEntity?.let { cloudSync?.pushSubmission(it.toDomain(), isCreate = false)?.getOrThrow() }
            val evaluated = evaluateSingleSubmission(submissionId).getOrThrow()
            if (!evaluated) {
                pendingResultEntity?.let { pendingRes ->
                    if (pendingRes.status == "submitted" && !pendingRes.published) {
                        cloudSync?.pushPendingResult(pendingRes.toDomain())?.getOrThrow()
                    }
                }
            }
            Result.success(SubmitExamOutcome(submissionId = submissionId, evaluated = evaluated))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun recordViolationAndLock(
        exam: Exam,
        studentId: String,
        submissionId: String,
        studentName: String,
        semester: String,
        violationType: String
    ): Result<Unit> = violationMutex.withLock {
        return try {
            val existingSub = dao.getSubmission(submissionId) ?: return Result.success(Unit)
            if (existingSub.status != "in_progress") return Result.success(Unit)

            val now = System.currentTimeMillis()
            val effectiveStudentId = cloudSync?.cloudUid?.value?.takeIf { it.isNotBlank() } ?: studentId
            val violationId = "viol_${UUID.randomUUID().toString().take(12)}"
            val updatedSub = existingSub.copy(
                status = "locked",
                violationCount = existingSub.violationCount + 1,
                updatedAtMillis = now
            )
            val violationEntity = ViolationEntity(
                id = violationId,
                examId = exam.id,
                examTitle = exam.displayTitle().take(200),
                submissionId = submissionId,
                studentId = effectiveStudentId,
                studentName = studentName.trim().ifBlank { "Student" }.take(100),
                semester = semester.trim().ifBlank { "Semester 1" }.take(40),
                violationType = violationType,
                status = "locked",
                createdAtMillis = now,
                updatedAtMillis = now
            )
            database.withTransaction {
                dao.upsertSubmission(updatedSub)
                dao.upsertViolation(violationEntity)
            }
            cloudSync?.pushSubmission(updatedSub.toDomain(), isCreate = false)?.getOrThrow()
            cloudSync?.pushViolation(violationEntity.toDomain(), isCreate = true)?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- ADMIN VIOLATION MONITORING & ACTIONS ---

    fun observeViolations(): Flow<List<ViolationRecord>> =
        dao.observeViolations().map { list -> list.map { it.toDomain() } }

    suspend fun resolveViolation(
        violation: ViolationRecord,
        action: String // "unlock" | "submit" | "fail"
    ): Result<Unit> {
        return try {
            val now = System.currentTimeMillis()
            val existingSub = dao.getSubmission(violation.submissionId)

            when (action) {
                "unlock" -> {
                    // Preserves original startedAtMillis so remaining timer continues accurately
                    val unlockedSub = existingSub?.copy(status = "in_progress", updatedAtMillis = now)
                    database.withTransaction {
                        dao.updateViolationStatus(violation.id, "unlocked", now)
                        if (unlockedSub != null) {
                            dao.upsertSubmission(unlockedSub)
                        }
                    }
                    cloudSync?.pushViolation(violation.copy(status = "unlocked", updatedAtMillis = now), isCreate = false)?.getOrThrow()
                    unlockedSub?.let { cloudSync?.pushSubmission(it.toDomain(), isCreate = false)?.getOrThrow() }
                }
                "submit" -> {
                    val submittedSub = existingSub?.copy(
                        status = "submitted",
                        submittedAtMillis = now,
                        updatedAtMillis = now
                    )
                    val exam = dao.getExam(violation.examId)?.toDomain()
                    var pendingRes: ResultEntity? = null
                    database.withTransaction {
                        dao.updateViolationStatus(violation.id, "submitted", now)
                        if (submittedSub != null) {
                            dao.upsertSubmission(submittedSub)
                        }
                        val existingRes = dao.getResult(violation.submissionId)
                        if (existingRes == null) {
                            pendingRes = ResultEntity(
                                id = violation.submissionId,
                                examId = violation.examId,
                                examTitle = violation.examTitle,
                                subject = exam?.subject ?: "Examination",
                                studentId = violation.studentId,
                                studentName = violation.studentName,
                                semester = violation.semester,
                                totalQuestions = exam?.questionCount ?: 0,
                                correctCount = 0,
                                incorrectCount = 0,
                                originalMarks = 0.0,
                                finalMarks = 0.0,
                                totalMarks = (exam?.totalMarks ?: 0).toDouble(),
                                percentage = 0.0,
                                rank = 0,
                                status = "submitted",
                                published = false,
                                overrideLogsJson = "[]",
                                createdAtMillis = now,
                                updatedAtMillis = now
                            ).also { dao.upsertResult(it) }
                        } else {
                            pendingRes = existingRes
                        }
                    }
                    cloudSync?.pushViolation(violation.copy(status = "submitted", updatedAtMillis = now), isCreate = false)?.getOrThrow()
                    submittedSub?.let { cloudSync?.pushSubmission(it.toDomain(), isCreate = false)?.getOrThrow() }
                    val evaluated = evaluateSingleSubmission(violation.submissionId).getOrThrow()
                    if (!evaluated) {
                        pendingRes?.let { res ->
                            if (res.status == "submitted" && !res.published) {
                                cloudSync?.pushPendingResult(res.toDomain())?.getOrThrow()
                            }
                        }
                    }
                }
                "fail" -> {
                    val exam = dao.getExam(violation.examId)
                    val qCount = exam?.questionCount ?: 0
                    val totalMarks = (exam?.totalMarks ?: 0).toDouble()
                    val subject = exam?.subject ?: "Examination"
                    val failedSub = existingSub?.copy(status = "evaluated", updatedAtMillis = now)

                    database.withTransaction {
                        dao.updateViolationStatus(violation.id, "failed", now)
                        if (failedSub != null) {
                            dao.upsertSubmission(failedSub)
                        }
                        val existingRes = dao.getResult(violation.submissionId)
                        if (existingRes != null) {
                            dao.upsertResult(
                                existingRes.copy(
                                    finalMarks = 0.0,
                                    percentage = 0.0,
                                    status = "failed",
                                    published = true,
                                    updatedAtMillis = now
                                )
                            )
                        } else {
                            dao.upsertResult(
                                ResultEntity(
                                    id = violation.submissionId,
                                    examId = violation.examId,
                                    examTitle = violation.examTitle,
                                    subject = subject,
                                    studentId = violation.studentId,
                                    studentName = violation.studentName,
                                    semester = violation.semester,
                                    totalQuestions = qCount,
                                    correctCount = 0,
                                    incorrectCount = qCount,
                                    originalMarks = 0.0,
                                    finalMarks = 0.0,
                                    totalMarks = totalMarks,
                                    percentage = 0.0,
                                    rank = 0,
                                    status = "failed",
                                    published = true,
                                    overrideLogsJson = "[]",
                                    createdAtMillis = now,
                                    updatedAtMillis = now
                                )
                            )
                        }
                    }
                    cloudSync?.pushViolation(violation.copy(status = "failed", updatedAtMillis = now), isCreate = false)?.getOrThrow()
                    failedSub?.let { cloudSync?.pushSubmission(it.toDomain(), isCreate = false)?.getOrThrow() }
                    recalculateExamRanks(violation.examId).getOrThrow()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteViolation(violation: ViolationRecord): Result<Unit> {
        return try {
            val now = System.currentTimeMillis()
            var updatedSubmission: SubmissionEntity? = null
            database.withTransaction {
                dao.deleteViolation(violation.id)
                val remainingForSub = dao.getViolationsForSubmission(violation.submissionId)
                val hasActiveLock = remainingForSub.any { it.status == "locked" }
                val existingSub = dao.getSubmission(violation.submissionId)
                if (existingSub != null) {
                    val nextStatus = if (existingSub.status == "locked" && !hasActiveLock) {
                        "in_progress"
                    } else {
                        existingSub.status
                    }
                    updatedSubmission = existingSub.copy(
                        status = nextStatus,
                        violationCount = remainingForSub.size,
                        updatedAtMillis = now
                    ).also { dao.upsertSubmission(it) }
                }
            }
            cloudSync?.deleteViolationCloud(violation.id)?.getOrThrow()
            updatedSubmission?.let { cloudSync?.pushSubmission(it.toDomain(), isCreate = false)?.getOrThrow() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clearViolationHistory(): Result<Int> {
        return try {
            val now = System.currentTimeMillis()
            val allViolations = dao.getAllViolationsOnce()
            val updatedSubmissions = mutableListOf<SubmissionEntity>()
            database.withTransaction {
                val allSubs = dao.getAllSubmissionsOnce()
                allSubs.forEach { sub ->
                    if (sub.status == "locked" || sub.violationCount > 0) {
                        val normalized = sub.copy(
                            status = if (sub.status == "locked") "in_progress" else sub.status,
                            violationCount = 0,
                            updatedAtMillis = now
                        )
                        dao.upsertSubmission(normalized)
                        updatedSubmissions.add(normalized)
                    }
                }
                dao.clearAllViolations()
            }
            cloudSync?.clearViolationsCloud(allViolations.map { it.id })?.getOrThrow()
            updatedSubmissions.forEach { sub ->
                cloudSync?.pushSubmission(sub.toDomain(), isCreate = false)?.getOrThrow()
            }
            Result.success(allViolations.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- AUTOMATIC EVALUATION, MARKS OVERRIDE & MERIT RANKING ---

    fun observeStudentResults(studentId: String): Flow<List<ExamResult>> =
        dao.observeStudentResults(studentId).map { list -> list.map { it.toDomain() } }

    fun observePublishedRankings(): Flow<List<ExamResult>> =
        dao.observePublishedRankings().map { list -> list.map { it.toDomain() } }

    fun observeAllResults(): Flow<List<ExamResult>> =
        dao.observeAllResults().map { list -> list.map { it.toDomain() } }

    suspend fun evaluateSingleSubmission(submissionId: String): Result<Boolean> {
        return try {
            val sub = dao.getSubmission(submissionId)?.toDomain() ?: return Result.success(false)
            val evaluatedCount = evaluateSubmissionsList(listOf(sub)).getOrThrow()
            Result.success(evaluatedCount > 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun evaluateAllPendingSubmissions(): Result<Int> {
        return try {
            val pending = dao.getPendingSubmissions().map { it.toDomain() }
            if (pending.isEmpty()) return Result.success(0)
            evaluateSubmissionsList(pending)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun evaluateSubmissionsList(submissions: List<Submission>): Result<Int> = evaluationMutex.withLock {
        val groupedByExam = submissions.groupBy { it.examId }
        val now = System.currentTimeMillis()
        var evaluatedCount = 0
        for ((examId, examSubs) in groupedByExam) {
            val exam = dao.getExam(examId)?.toDomain() ?: continue
            val questions = dao.getQuestionsForExam(examId).map { it.toDomain() }
            if (questions.isEmpty()) continue
            var key = dao.getAnswerKey(examId)?.toDomain()
            if (key == null && cloudSync?.fetchAndCacheAnswerKey(examId, dao) == true) {
                key = dao.getAnswerKey(examId)?.toDomain()
            }
            if (key == null) continue

            val evaluatedSubs = mutableListOf<Submission>()
            database.withTransaction {
                for (sub in examSubs) {
                    var correct = 0
                    var incorrect = 0
                    var earnedMarks = 0.0
                    var possibleMarks = 0.0

                    for (q in questions) {
                        possibleMarks += q.marks.toDouble()
                        val expected = key.answers[q.id]
                        val chosen = sub.answers[q.id]
                        if (expected != null && chosen == expected) {
                            correct++
                            earnedMarks += q.marks.toDouble()
                        } else {
                            incorrect++
                        }
                    }
                    val finalPossible = if (possibleMarks > 0.0) possibleMarks else exam.totalMarks.toDouble().coerceAtLeast(1.0)
                    val pct = ((earnedMarks / finalPossible) * 100.0).coerceIn(0.0, 100.0)
                    val status = if (pct >= exam.passPercentage) "passed" else "failed"

                    val existingRes = dao.getResult(sub.id)
                    dao.upsertResult(
                        ResultEntity(
                            id = sub.id,
                            examId = examId,
                            examTitle = exam.displayTitle().take(200),
                            subject = exam.subject.take(120),
                            studentId = sub.studentId,
                            studentName = sub.studentName,
                            semester = sub.semester,
                            totalQuestions = questions.size,
                            correctCount = correct,
                            incorrectCount = incorrect,
                            originalMarks = earnedMarks,
                            finalMarks = earnedMarks,
                            totalMarks = finalPossible,
                            percentage = pct,
                            rank = existingRes?.rank ?: 0,
                            status = status,
                            published = true,
                            overrideLogsJson = existingRes?.overrideLogsJson ?: "[]",
                            createdAtMillis = existingRes?.createdAtMillis ?: now,
                            updatedAtMillis = now
                        )
                    )
                    val existingSub = dao.getSubmission(sub.id)
                    if (existingSub != null) {
                        val doneSub = existingSub.copy(status = "evaluated", updatedAtMillis = now)
                        dao.upsertSubmission(doneSub)
                        evaluatedSubs.add(doneSub.toDomain())
                    }
                }
            }
            if (evaluatedSubs.isNotEmpty()) {
                evaluatedSubs.forEach { doneSub ->
                    cloudSync?.pushSubmissionEvaluatedStatus(doneSub.id)?.getOrThrow()
                }
                recalculateExamRanks(examId).getOrThrow()
                evaluatedCount += evaluatedSubs.size
            }
        }
        return Result.success(evaluatedCount)
    }

    suspend fun recalculateExamRanks(examId: String): Result<Unit> {
        return try {
            val allForExam = dao.getResultsForExam(examId)
            val ranked = allForExam
                .filter { it.status == "passed" || it.status == "failed" }
                .sortedWith(compareByDescending<ResultEntity> { it.finalMarks }.thenByDescending { it.percentage })

            if (ranked.isEmpty()) return Result.success(Unit)
            val now = System.currentTimeMillis()
            var currentRank = 1
            val updated = ranked.mapIndexed { idx, res ->
                if (idx > 0 && res.finalMarks < ranked[idx - 1].finalMarks) {
                    currentRank = idx + 1
                }
                res.copy(rank = currentRank, updatedAtMillis = now)
            }
            dao.upsertResults(updated)
            cloudSync?.pushResultsAndRankings(updated.map { it.toDomain() })?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun overrideResultMarks(
        result: ExamResult,
        mode: String,
        amount: Double,
        reason: String,
        adminName: String
    ): Result<Unit> {
        return try {
            require(reason.isNotBlank()) { "Please enter a reason for modifying marks." }
            require(amount >= 0.0) { "Amount must be zero or positive." }
            val delta = if (mode == "Decrease Marks") -amount else amount
            val maxMarks = result.totalMarks.coerceAtLeast(1.0)
            val updatedMarks = (result.finalMarks + delta).coerceIn(0.0, maxMarks)
            val updatedPct = ((updatedMarks / maxMarks) * 100.0).coerceIn(0.0, 100.0)

            val exam = dao.getExam(result.examId)
            val passPct = (exam?.passPercentage ?: 40).toDouble()
            val updatedStatus = if (updatedPct >= passPct) "passed" else "failed"
            val now = System.currentTimeMillis()

            val logEntry = OverrideLogEntry(
                originalMarks = result.finalMarks,
                updatedMarks = updatedMarks,
                delta = updatedMarks - result.finalMarks,
                mode = mode,
                reason = reason.trim().take(200),
                adminName = adminName.trim().ifBlank { "Administrator" }.take(100),
                adminId = cloudSync?.cloudUid?.value ?: "local_admin",
                timestampMillis = now
            )
            val updatedLogs = (result.overrideLogs + logEntry).takeLast(50)

            val existingEntity = dao.getResult(result.id)
            if (existingEntity != null) {
                dao.upsertResult(
                    existingEntity.copy(
                        finalMarks = updatedMarks,
                        percentage = updatedPct,
                        status = updatedStatus,
                        published = true,
                        overrideLogsJson = LocalJsonCodec.encodeOverrideLogs(updatedLogs),
                        updatedAtMillis = now
                    )
                )
            }
            recalculateExamRanks(result.examId).getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- REPORTS & SETTINGS ---

    fun observeReports(): Flow<List<ExamReport>> =
        dao.observeReports().map { list -> list.map { it.toDomain() } }

    suspend fun createReport(
        reportType: String,
        title: String,
        examId: String,
        semester: String,
        summaryText: String,
        totalParticipants: Int,
        averagePercentage: Double,
        highestMarks: Double
    ): Result<Unit> {
        return try {
            val report = ReportEntity(
                id = "rep_${UUID.randomUUID().toString().take(10)}",
                reportType = reportType,
                title = title.trim().take(200),
                examId = examId.take(128),
                semester = semester.take(40),
                summaryText = summaryText.trim().take(5000),
                totalParticipants = totalParticipants.coerceAtLeast(0),
                averagePercentage = averagePercentage.coerceIn(0.0, 100.0),
                highestMarks = highestMarks.coerceAtLeast(0.0),
                createdBy = cloudSync?.cloudUid?.value ?: "local_admin",
                createdAtMillis = System.currentTimeMillis()
            )
            dao.insertReport(report)
            cloudSync?.pushReport(report.toDomain())?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeSettings(): Flow<InstituteSettings> =
        dao.observeSettings().map { it?.toDomain() ?: InstituteSettings() }

    suspend fun saveSettings(settings: InstituteSettings): Result<Unit> {
        return try {
            val existing = dao.getSettings()
            val teacherHash = existing?.teacherPasscodeHash
                ?.ifBlank { StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH }
                ?: settings.teacherPasscodeHash.ifBlank { StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH }
            val adminHash = existing?.adminPasscodeHash
                ?.ifBlank { existing.staffPasscodeHash.ifBlank { StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH } }
                ?: settings.adminPasscodeHash.ifBlank { StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH }

            val updatedEntity = SettingsEntity(
                id = "institute",
                instituteName = settings.instituteName.trim().ifBlank { "Vidyasagar Institute" }.take(120),
                defaultDurationMinutes = settings.defaultDurationMinutes.coerceIn(1, 600),
                allowEnglish = settings.allowEnglish,
                allowBengali = settings.allowBengali,
                autoTranslateBilingual = settings.autoTranslateBilingual,
                preferredLanguage = settings.preferredLanguage.ifBlank { "en" },
                antiCheatStrictMode = settings.antiCheatStrictMode,
                autoLockOnSwitch = settings.autoLockOnSwitch,
                passPercentage = settings.passPercentage.coerceIn(0, 100),
                staffPasscodeHash = existing?.staffPasscodeHash.orEmpty(),
                teacherPasscodeHash = teacherHash,
                adminPasscodeHash = adminHash,
                updatedAtMillis = System.currentTimeMillis()
            )
            dao.upsertSettings(updatedEntity)
            cloudSync?.pushSettings(updatedEntity.toDomain())?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- ROLE-SEPARATED AUTHENTICATION & RATE LIMITING ---

    fun remainingCooldownSeconds(role: UserRole): Int =
        rateLimiter.remainingCooldownSeconds(role.wireValue)

    suspend fun verifyRolePasscode(role: UserRole, inputPasscode: String): PasscodeAuthResult {
        if (role == UserRole.STUDENT) {
            return PasscodeAuthResult(success = false, errorMessage = "Invalid protected role.")
        }
        val bucketKey = role.wireValue
        val activeCooldown = rateLimiter.remainingCooldownSeconds(bucketKey)
        if (activeCooldown > 0) {
            return PasscodeAuthResult(
                success = false,
                remainingAttempts = 0,
                cooldownSeconds = activeCooldown,
                errorMessage = "Too many failed attempts. Wait ${activeCooldown}s before retrying."
            )
        }

        ensureDefaultsInitialized()
        val settings = dao.getSettings()
        val storedHash = when (role) {
            UserRole.TEACHER -> settings?.teacherPasscodeHash
                ?.ifBlank { StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH }
                ?: StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH
            UserRole.ADMIN -> settings?.adminPasscodeHash
                ?.ifBlank { settings.staffPasscodeHash.ifBlank { StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH } }
                ?: StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH
            UserRole.STUDENT -> ""
        }
        val fallbackHash = if (role == UserRole.ADMIN) {
            StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH
        } else {
            StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH
        }

        val verified = StaffPasscodeHelper.verifyPasscode(inputPasscode, storedHash, fallbackHash)
        if (verified) {
            rateLimiter.recordSuccess(bucketKey)
            // Automatically upgrade legacy SHA-256 hash to PBKDF2-HMAC-SHA256 upon verified login
            if (settings != null && StaffPasscodeHelper.isLegacyHash(storedHash)) {
                val upgraded = StaffPasscodeHelper.hashPasscode(inputPasscode)
                dao.upsertSettings(
                    if (role == UserRole.ADMIN) {
                        settings.copy(adminPasscodeHash = upgraded, updatedAtMillis = System.currentTimeMillis())
                    } else {
                        settings.copy(teacherPasscodeHash = upgraded, updatedAtMillis = System.currentTimeMillis())
                    }
                )
            }
            return PasscodeAuthResult(success = true, remainingAttempts = 5, cooldownSeconds = 0)
        }

        val triggeredCooldown = rateLimiter.recordFailure(bucketKey)
        val remaining = rateLimiter.remainingAttemptsBeforeLock(bucketKey)
        val msg = if (triggeredCooldown > 0) {
            "Too many failed ${role.label} passcode attempts. Locked for ${triggeredCooldown}s."
        } else {
            "Incorrect ${role.label} passcode ($remaining attempt(s) remaining before cooldown)."
        }
        return PasscodeAuthResult(
            success = false,
            remainingAttempts = remaining,
            cooldownSeconds = triggeredCooldown,
            errorMessage = msg
        )
    }

    suspend fun updateTeacherPasscode(
        newPasscode: String,
        currentPasscode: String? = null,
        authorizedByAdmin: Boolean = false
    ): Result<Unit> {
        return try {
            ensureDefaultsInitialized()
            val current = dao.getSettings()
                ?: throw IllegalStateException("Institute settings unavailable.")
            if (!authorizedByAdmin) {
                require(!currentPasscode.isNullOrBlank()) { "Current teacher passcode is required." }
                require(
                    StaffPasscodeHelper.verifyPasscode(
                        currentPasscode,
                        current.teacherPasscodeHash,
                        StaffPasscodeHelper.DEFAULT_TEACHER_PASSCODE_HASH
                    )
                ) {
                    "Current teacher passcode is incorrect."
                }
            }
            require(newPasscode.length >= 6) {
                "New teacher passcode must be at least 6 characters."
            }
            dao.upsertSettings(
                current.copy(
                    teacherPasscodeHash = StaffPasscodeHelper.hashPasscode(newPasscode),
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateAdminPasscode(
        currentPasscode: String,
        newPasscode: String
    ): Result<Unit> {
        return try {
            ensureDefaultsInitialized()
            val current = dao.getSettings()
                ?: throw IllegalStateException("Institute settings unavailable.")
            val activeHash = current.adminPasscodeHash.ifBlank {
                current.staffPasscodeHash.ifBlank { StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH }
            }
            require(
                StaffPasscodeHelper.verifyPasscode(
                    currentPasscode,
                    activeHash,
                    StaffPasscodeHelper.DEFAULT_ADMIN_PASSCODE_HASH
                )
            ) {
                "Current admin passcode is incorrect."
            }
            require(newPasscode.length >= 8) {
                "New admin passcode must be at least 8 characters."
            }
            dao.upsertSettings(
                current.copy(
                    adminPasscodeHash = StaffPasscodeHelper.hashPasscode(newPasscode),
                    staffPasscodeHash = "",
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setPasscodesForTest(teacherRaw: String, adminRaw: String) {
        ensureDefaultsInitialized()
        val current = dao.getSettings() ?: return
        dao.upsertSettings(
            current.copy(
                teacherPasscodeHash = StaffPasscodeHelper.hashPasscode(teacherRaw),
                adminPasscodeHash = StaffPasscodeHelper.hashPasscode(adminRaw),
                staffPasscodeHash = "",
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    // --- CLOUD FILE VAULT (FIREBASE STORAGE + LOCAL BACKUP) ---

    fun observeCloudFiles(): Flow<List<CloudFileRecord>> =
        storageRepo?.observeCloudFiles() ?: dao.observeCloudFiles().map { list -> list.map { it.toDomain() } }

    suspend fun uploadCloudUri(
        uri: Uri,
        category: StorageCategory,
        fileName: String,
        mimeType: String
    ): Result<CloudFileRecord> {
        val repo = storageRepo
            ?: return Result.failure(IllegalStateException("Storage service unavailable."))
        return repo.uploadUri(uri, category, fileName, mimeType)
    }

    suspend fun uploadCloudFile(
        file: File,
        category: StorageCategory,
        mimeType: String
    ): Result<CloudFileRecord> {
        val repo = storageRepo
            ?: return Result.failure(IllegalStateException("Storage service unavailable."))
        return repo.uploadLocalFile(localFile = file, category = category, mimeType = mimeType)
    }

    suspend fun deleteCloudFile(record: CloudFileRecord): Result<Unit> {
        val repo = storageRepo
            ?: return Result.failure(IllegalStateException("Storage service unavailable."))
        return repo.deleteFile(record)
    }

    suspend fun stageCloudUriLocally(
        uri: Uri,
        category: StorageCategory,
        fileName: String,
        mimeType: String
    ): Result<CloudFileRecord> {
        val repo = storageRepo
            ?: return Result.failure(IllegalStateException("Storage service unavailable."))
        return repo.stageUriToLocalVault(uri, category, fileName, mimeType)
    }

    suspend fun syncCloudRecord(record: CloudFileRecord): Result<CloudFileRecord> {
        val repo = storageRepo
            ?: return Result.failure(IllegalStateException("Storage service unavailable."))
        return repo.syncRecordToCloud(record)
    }

    suspend fun runStorageDiagnostic(testCloudUpload: Boolean = true): StorageDiagnosticReport {
        val repo = storageRepo ?: return StorageDiagnosticReport(
            storageBucketName = "Not configured",
            storageRulesStatus = "Storage repository unavailable",
            uploadResult = "Unavailable",
            downloadUrlResult = "Unavailable"
        )
        return repo.runStorageDiagnostic(testCloudUpload)
    }

    suspend fun getCloudFilePreviewUri(record: CloudFileRecord): Result<Uri> {
        val repo = storageRepo
            ?: return Result.failure(IllegalStateException("Storage service unavailable."))
        return repo.getPreviewUri(record)
    }

    // --- REUSABLE QUESTION BANK ---

    fun observeQuestionBank(): Flow<List<QuestionBankItem>> =
        dao.observeQuestionBank().map { list -> list.map { it.toDomain() } }

    suspend fun saveQuestionsToBank(
        drafts: List<QuestionDraft>,
        subject: String,
        semester: String,
        setName: String,
        teacherId: String
    ): Result<Int> {
        return try {
            val validDrafts = drafts.filter {
                it.questionEn.isNotBlank() || it.questionBn.isNotBlank()
            }
            require(validDrafts.isNotEmpty()) { "Add at least one non-empty question before saving to Question Bank." }
            val now = System.currentTimeMillis()
            val resolvedTeacher = cloudSync?.cloudUid?.value ?: teacherId.ifBlank { "local_teacher" }
            val items = validDrafts.map { draft ->
                draft.toQuestionBankItem(
                    id = "qb_${UUID.randomUUID().toString().take(10)}",
                    teacherId = resolvedTeacher,
                    subject = subject,
                    semester = semester,
                    setName = setName,
                    nowMillis = now
                )
            }
            dao.upsertQuestionBankItems(items.map { it.toEntity() })
            cloudSync?.pushQuestionBankItems(items)?.getOrThrow()
            Result.success(items.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteQuestionBankItem(itemId: String): Result<Unit> {
        return try {
            dao.deleteQuestionBankItem(itemId)
            cloudSync?.deleteQuestionBankItemCloud(itemId)?.getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteQuestionBankSet(setName: String): Result<Unit> {
        return try {
            val toDelete = dao.observeQuestionBank().first()
                .filter { it.setName == setName }
            dao.deleteQuestionBankSet(setName)
            // Keep remote sync consistent for any synced item inside that set if online
            cloudSync?.let { sync ->
                toDelete.forEach {
                    sync.deleteQuestionBankItemCloud(it.id).getOrThrow()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
