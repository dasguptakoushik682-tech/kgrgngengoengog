package com.example.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiExamExtractor
import com.example.data.ai.ExtractedExamOutput
import com.example.data.ai.OCR_MAX_PARALLEL_PAGES
import com.example.data.ai.OCR_MAX_QUESTIONS_PER_DOC
import com.example.data.ai.OCR_PAGE_CHUNK_SIZE
import com.example.data.ai.TranslationFailureException
import com.example.data.firebase.CloudErrorEvent
import com.example.data.firebase.CloudSyncErrorType
import com.example.data.firebase.CloudSyncException
import com.example.data.firebase.FirebaseStorageRepository
import com.example.data.firebase.FirestoreSyncRepository
import com.example.data.firebase.GoogleAuthHelper
import com.example.data.local.ExamDao
import com.example.data.model.AdminInvite
import com.example.data.model.CloudFileRecord
import com.example.data.model.Exam
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.ExamLanguage
import com.example.data.model.ExamQuestion
import com.example.data.model.ExamReport
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.QuestionBankItem
import com.example.data.model.QuestionDraft
import com.example.data.model.StorageCategory
import com.example.data.model.StorageDiagnosticReport
import com.example.data.model.StudentProfile
import com.example.data.model.SubjectLanguageMode
import com.example.data.model.Submission
import com.example.data.model.TeacherProfile
import com.example.data.model.TranslationDiagnosticsState
import com.example.data.model.TranslationStatus
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.ViolationRecord
import com.example.data.repository.ExamRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

private const val TAG = "MainViewModel"
private const val STOP_TIMEOUT_MS = 5000L

data class ActiveExamSession(
    val exam: Exam,
    val questions: List<ExamQuestion>,
    val language: ExamLanguage,
    val answers: Map<String, String>,
    val remainingSeconds: Int,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val isSubmitting: Boolean = false,
    val isSubmittedDone: Boolean = false,
    val isAwaitingEvaluation: Boolean = false
)

data class ExamBuilderSeed(
    val existingExam: Exam? = null,
    val drafts: List<QuestionDraft> = emptyList(),
    val initialMode: String = "manual" // "manual" | "pdf" | "image"
)

data class OcrProgressState(
    val isScanning: Boolean = false,
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val currentChunk: Int = 0,
    val totalChunks: Int = 0,
    val extractedCount: Int = 0,
    val stageLabel: String = "",
    val appendBatchId: Long = 0L,
    val appendToExisting: Boolean = false,
    val averageConfidence: Float = 1.0f,
    val engineLabel: String = "ML Kit (On-Device)"
)

data class OcrDiagnosticsState(
    val engineStatus: String = "Ready • ML Kit (On-Device)",
    val totalAttempts: Int = 0,
    val successfulRuns: Int = 0,
    val imagesProcessed: Int = 0,
    val questionsExtracted: Int = 0,
    val lastError: String? = null,
    val isTesting: Boolean = false
) {
    val successRatePercent: Int
        get() = if (totalAttempts <= 0) 0 else ((successfulRuns * 100) / totalAttempts).coerceIn(0, 100)
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: ExamRepository,
    private val aiExtractor: AiExamExtractor,
    private val syncRepo: FirestoreSyncRepository? = null,
    private val storageRepo: FirebaseStorageRepository? = null,
    private val dao: ExamDao? = null
) : ViewModel() {

    private val _activeRole = MutableStateFlow<UserRole?>(null)
    val activeRole: StateFlow<UserRole?> = _activeRole.asStateFlow()

    // Strictly separated role unlock flags (Teacher NEVER unlocks Admin)
    private val _isTeacherUnlocked = MutableStateFlow(false)
    val isTeacherUnlocked: StateFlow<Boolean> = _isTeacherUnlocked.asStateFlow()

    private val _isAdminUnlocked = MutableStateFlow(false)
    val isAdminUnlocked: StateFlow<Boolean> = _isAdminUnlocked.asStateFlow()

    private val _pendingProtectedRole = MutableStateFlow<UserRole?>(null)
    val pendingProtectedRole: StateFlow<UserRole?> = _pendingProtectedRole.asStateFlow()

    private val _passcodeError = MutableStateFlow<String?>(null)
    val passcodeError: StateFlow<String?> = _passcodeError.asStateFlow()

    private val _cooldownSeconds = MutableStateFlow(0)
    val cooldownSeconds: StateFlow<Int> = _cooldownSeconds.asStateFlow()
    private var cooldownTickerJob: Job? = null

    private val _activeStudentId = MutableStateFlow("student_primary")
    val activeStudentId: StateFlow<String> = _activeStudentId.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    // Cloud Authentication & Sync State
    val isCloudConnected: StateFlow<Boolean> =
        syncRepo?.isCloudConnected ?: MutableStateFlow(false).asStateFlow()

    val cloudEmail: StateFlow<String?> =
        syncRepo?.cloudEmail ?: MutableStateFlow<String?>(null).asStateFlow()

    val cloudRole: StateFlow<UserRole?> =
        syncRepo?.cloudRole ?: MutableStateFlow<UserRole?>(null).asStateFlow()

    val lastSyncStatus: StateFlow<String> =
        syncRepo?.lastSyncStatus ?: MutableStateFlow("Offline Cache Mode").asStateFlow()

    private val _localCloudError = MutableStateFlow<CloudErrorEvent?>(null)
    val cloudError: StateFlow<CloudErrorEvent?> = if (syncRepo != null) {
        combine(syncRepo.cloudError, _localCloudError) { remoteErr, localErr ->
            listOfNotNull(remoteErr, localErr).maxByOrNull { it.timestampMillis }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = null
        )
    } else {
        _localCloudError.asStateFlow()
    }

    fun dismissCloudError() {
        _localCloudError.value = null
        syncRepo?.clearCloudError()
    }

    private fun surfaceCloudFailure(
        err: Throwable,
        operation: String,
        defaultType: CloudSyncErrorType = CloudSyncErrorType.SYNC_FAILED
    ): String {
        val rawMsg = err.localizedMessage?.takeIf { it.isNotBlank() } ?: "Operation failed ($operation)."
        val resolvedType = when {
            err is CloudSyncException -> err.errorType
            rawMsg.contains("Permission Denied", ignoreCase = true) ||
                rawMsg.contains("PERMISSION_DENIED", ignoreCase = true) ||
                rawMsg.contains("not authorized", ignoreCase = true) -> CloudSyncErrorType.PERMISSION_DENIED
            defaultType == CloudSyncErrorType.UPLOAD_FAILED ||
                rawMsg.contains("Upload Failed", ignoreCase = true) -> CloudSyncErrorType.UPLOAD_FAILED
            else -> defaultType
        }
        val isCloudErr = err is CloudSyncException ||
            rawMsg.startsWith("Sync Failed", ignoreCase = true) ||
            rawMsg.startsWith("Upload Failed", ignoreCase = true) ||
            rawMsg.startsWith("Permission Denied", ignoreCase = true)
        val formatted = if (
            rawMsg.startsWith("Sync Failed", ignoreCase = true) ||
            rawMsg.startsWith("Upload Failed", ignoreCase = true) ||
            rawMsg.startsWith("Permission Denied", ignoreCase = true)
        ) {
            rawMsg
        } else if (isCloudErr) {
            "${resolvedType.label}: $rawMsg"
        } else {
            rawMsg
        }
        if (isCloudErr || defaultType == CloudSyncErrorType.UPLOAD_FAILED) {
            _localCloudError.value = CloudErrorEvent(
                type = resolvedType,
                message = formatted,
                operation = operation
            )
            syncRepo?.reportCloudError(resolvedType, formatted, operation)
        }
        return formatted
    }

    private val _isSigningIn = MutableStateFlow(false)
    val isSigningIn: StateFlow<Boolean> = _isSigningIn.asStateFlow()

    private val _isUploadingPhoto = MutableStateFlow(false)
    val isUploadingPhoto: StateFlow<Boolean> = _isUploadingPhoto.asStateFlow()

    // Active Exam Session
    private val _activeExamSession = MutableStateFlow<ActiveExamSession?>(null)
    val activeExamSession: StateFlow<ActiveExamSession?> = _activeExamSession.asStateFlow()

    private var timerJob: Job? = null

    // Exam Builder Seed & AI OCR Extraction State
    private val _builderSeed = MutableStateFlow<ExamBuilderSeed?>(null)
    val builderSeed: StateFlow<ExamBuilderSeed?> = _builderSeed.asStateFlow()

    private val _ocrBitmaps = MutableStateFlow<List<Bitmap>>(emptyList())
    val ocrBitmaps: StateFlow<List<Bitmap>> = _ocrBitmaps.asStateFlow()

    private val _ocrExtractionState = MutableStateFlow<UiState<ExtractedExamOutput>?>(null)
    val ocrExtractionState: StateFlow<UiState<ExtractedExamOutput>?> = _ocrExtractionState.asStateFlow()

    private val _ocrProgress = MutableStateFlow(OcrProgressState())
    val ocrProgress: StateFlow<OcrProgressState> = _ocrProgress.asStateFlow()

    private val _autoTranslateBilingual = MutableStateFlow(true)
    val autoTranslateBilingual: StateFlow<Boolean> = _autoTranslateBilingual.asStateFlow()

    private val _isTranslating = MutableStateFlow(false)
    val isTranslating: StateFlow<Boolean> = _isTranslating.asStateFlow()

    private val _isPolishingWithAi = MutableStateFlow(false)
    val isPolishingWithAi: StateFlow<Boolean> = _isPolishingWithAi.asStateFlow()

    private val _ocrDiagnostics = MutableStateFlow(OcrDiagnosticsState())
    val ocrDiagnostics: StateFlow<OcrDiagnosticsState> = _ocrDiagnostics.asStateFlow()

    private val _translationDiagnostics = MutableStateFlow(TranslationDiagnosticsState())
    val translationDiagnostics: StateFlow<TranslationDiagnosticsState> = _translationDiagnostics.asStateFlow()

    private val _storageDiagnostics = MutableStateFlow(
        StorageDiagnosticReport(
            storageBucketName = storageRepo?.configuredBucketName().orEmpty()
        )
    )
    val storageDiagnostics: StateFlow<StorageDiagnosticReport> = _storageDiagnostics.asStateFlow()

    private var ocrJob: Job? = null

    private fun <T> Flow<T>.toUiState(label: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error in $label", error)
                emit(UiState.Error(error.localizedMessage ?: "Failed to load $label"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val userProfile: StateFlow<UiState<UserProfile?>> = _activeStudentId
        .flatMapLatest { sId -> repository.observeUserProfile(sId) }
        .toUiState("user profile")

    val studentProfile: StateFlow<UiState<StudentProfile?>> = _activeStudentId
        .flatMapLatest { sId -> repository.observeStudentProfile(sId) }
        .toUiState("student profile")

    val activePhotoUrl: StateFlow<String> = combine(
        _activeStudentId,
        _activeRole,
        syncRepo?.cloudUid ?: flowOf<String?>(null)
    ) { studentId, role, cloudUid ->
        when {
            !cloudUid.isNullOrBlank() -> cloudUid
            role == UserRole.ADMIN -> "local_admin"
            role == UserRole.TEACHER -> "local_teacher"
            else -> studentId
        }
    }.distinctUntilChanged()
        .flatMapLatest { profileId ->
            combine(
                repository.observeUserProfile(profileId),
                repository.observeStudentProfile(profileId),
                repository.observeTeacherProfile(profileId),
                repository.observeAdminProfile(profileId)
            ) { user, student, teacher, admin ->
                listOf(
                    student?.photoUrl,
                    teacher?.photoUrl,
                    admin?.photoUrl,
                    user?.photoUrl
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
            }
        }
        .catch { error ->
            if (error is CancellationException) throw error
            emit("")
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = ""
        )

    val adminInvitesState: StateFlow<List<AdminInvite>> = repository.observeAdminInvites()
        .catch { error ->
            if (error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = emptyList()
        )

    val instituteSettings: StateFlow<InstituteSettings> = repository.observeSettings()
        .catch { error ->
            if (error is CancellationException) throw error
            emit(InstituteSettings())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = InstituteSettings()
        )

    val examsState: StateFlow<UiState<List<Exam>>> = _activeRole
        .flatMapLatest { role ->
            repository.observeExams(role ?: UserRole.ADMIN)
        }
        .toUiState("exams")

    val studentSubmissionsState: StateFlow<UiState<List<Submission>>> = _activeStudentId
        .flatMapLatest { sId -> repository.observeStudentSubmissions(sId) }
        .toUiState("submissions")

    val studentResultsState: StateFlow<UiState<List<ExamResult>>> = _activeStudentId
        .flatMapLatest { sId ->
            repository.observeStudentResults(sId).map { list ->
                // Students must never access admin overrideLogs
                list.map { it.copy(overrideLogs = emptyList()) }
            }
        }
        .toUiState("my results")

    val publishedRankingsState: StateFlow<UiState<List<ExamResult>>> =
        combine(
            repository.observePublishedRankings(),
            syncRepo?.cloudRankings ?: flowOf(emptyList()),
            syncRepo?.isCloudConnected ?: flowOf(false),
            _activeRole,
            _activeStudentId
        ) { localResults, cloudRankings, cloudConnected, role, studentId ->
            val baseList = if (cloudConnected) {
                val byId = LinkedHashMap<String, ExamResult>()
                cloudRankings
                    .filter { it.published }
                    .forEach { byId[it.id] = it.copy(overrideLogs = emptyList()) }
                localResults
                    .filter { it.published && it.studentId == studentId }
                    .forEach { localRes ->
                        byId.putIfAbsent(localRes.id, localRes.copy(overrideLogs = emptyList()))
                    }
                byId.values.toList()
            } else if (role == UserRole.STUDENT) {
                localResults.filter { it.studentId == studentId && it.published }
                    .map { it.copy(overrideLogs = emptyList()) }
            } else {
                localResults
            }
            baseList.sortedWith(
                compareBy<ExamResult> { if (it.rank <= 0) Int.MAX_VALUE else it.rank }
                    .thenByDescending { it.percentage }
            )
        }.toUiState("rankings")

    val allResultsState: StateFlow<UiState<List<ExamResult>>> =
        repository.observeAllResults()
            .toUiState("all results")

    val allSubmissionsState: StateFlow<UiState<List<Submission>>> =
        repository.observeAllSubmissions()
            .toUiState("all submissions")

    val violationsState: StateFlow<UiState<List<ViolationRecord>>> =
        repository.observeViolations()
            .toUiState("violations")

    val reportsState: StateFlow<UiState<List<ExamReport>>> =
        repository.observeReports()
            .toUiState("reports")

    val allUsersState: StateFlow<UiState<List<UserProfile>>> =
        repository.observeAllUsers()
            .toUiState("users")

    val allStudentsState: StateFlow<UiState<List<StudentProfile>>> =
        repository.observeAllStudents()
            .toUiState("students")

    val allTeachersState: StateFlow<UiState<List<TeacherProfile>>> =
        repository.observeAllTeachers()
            .toUiState("teachers")

    val cloudFilesState: StateFlow<UiState<List<CloudFileRecord>>> =
        repository.observeCloudFiles()
            .toUiState("cloud files")

    val questionBankState: StateFlow<UiState<List<QuestionBankItem>>> =
        repository.observeQuestionBank()
            .toUiState("question bank")

    // Live observation of current active exam's submission (detects Admin Unlock / Force Submit)
    val activeSubmissionState: StateFlow<Submission?> =
        combine(
            _activeExamSession.map { it?.exam?.id }.distinctUntilChanged(),
            _activeStudentId
        ) { examId, sId -> examId to sId }
        .distinctUntilChanged()
        .flatMapLatest { (examId, sId) ->
            if (examId == null) flowOf(null)
            else repository.observeSubmission("${examId}_$sId")
        }
        .catch { error ->
            if (error is CancellationException) throw error
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = null
        )

    init {
        viewModelScope.launch {
            repository.ensureDefaultsInitialized()
        }
        viewModelScope.launch {
            repository.observeSettings().collect { saved ->
                _autoTranslateBilingual.value = saved.autoTranslateBilingual
            }
        }
        viewModelScope.launch {
            storageRepo?.pruneStaleTempCache()
        }
        if (syncRepo != null && dao != null) {
            viewModelScope.launch {
                GoogleAuthHelper.authStateFlow().collect { firebaseUser ->
                    if (firebaseUser != null) {
                        val role = syncRepo.bootstrapAndStartSync(firebaseUser, dao, viewModelScope)
                        applyCloudRolePermissions(role, firebaseUser.uid)
                    } else {
                        syncRepo.stopSync()
                    }
                }
            }
            viewModelScope.launch {
                syncRepo.pendingEvaluationSignal.collect {
                    if (hasTeacherOrAdminAccess()) {
                        repository.evaluateAllPendingSubmissions().onFailure { err ->
                            val msg = surfaceCloudFailure(err, "autoEvaluatePending")
                            _snackbarMessage.value = msg
                        }
                    }
                }
            }
            viewModelScope.launch {
                syncRepo.cloudError.collect { event ->
                    if (event != null) {
                        _snackbarMessage.value = event.message
                    }
                }
            }
        }
    }

    private fun applyCloudRolePermissions(role: UserRole, uid: String) {
        if (uid.isNotBlank()) {
            _activeStudentId.value = uid
        }
        // Teacher and Admin sections always stay protected behind their passcode prompt per session.
        if (role == UserRole.STUDENT) {
            _isAdminUnlocked.value = false
            _isTeacherUnlocked.value = false
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        if (_isSigningIn.value) return
        viewModelScope.launch {
            _isSigningIn.value = true
            val res = GoogleAuthHelper.signInWithGoogle(activityContext)
            _isSigningIn.value = false
            res.onSuccess { user ->
                if (syncRepo != null && dao != null) {
                    val resolvedRole = syncRepo.bootstrapAndStartSync(user, dao, viewModelScope)
                    applyCloudRolePermissions(resolvedRole, user.uid)
                    _snackbarMessage.value = "Cloud Sync connected as ${user.email ?: user.displayName} (${resolvedRole.label})"
                } else {
                    _snackbarMessage.value = "Signed in as ${user.email ?: "Scholar"}"
                }
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Google Sign-In failed."
            }
        }
    }

    fun signOutGoogle(context: Context) {
        viewModelScope.launch {
            syncRepo?.stopSync()
            GoogleAuthHelper.signOut(context)
            _isAdminUnlocked.value = false
            _isTeacherUnlocked.value = false
            _activeStudentId.value = "student_primary"
            _activeRole.value = null
            _snackbarMessage.value = "Signed out of Google Cloud Sync."
        }
    }

    fun hasAdminAccess(): Boolean =
        _isAdminUnlocked.value || _activeRole.value == UserRole.ADMIN || cloudRole.value == UserRole.ADMIN

    fun hasTeacherOrAdminAccess(): Boolean =
        hasAdminAccess() || _isTeacherUnlocked.value || _activeRole.value == UserRole.TEACHER || cloudRole.value == UserRole.TEACHER

    fun selectRole(role: UserRole?) {
        when (role) {
            UserRole.TEACHER -> {
                val allowed = _isTeacherUnlocked.value || _isAdminUnlocked.value
                if (allowed) {
                    _activeRole.value = UserRole.TEACHER
                    _pendingProtectedRole.value = null
                    _passcodeError.value = null
                    _cooldownSeconds.value = 0
                } else {
                    _pendingProtectedRole.value = UserRole.TEACHER
                    _passcodeError.value = null
                    syncCooldownTicker(UserRole.TEACHER)
                }
            }
            UserRole.ADMIN -> {
                // Strictly require Admin passcode unlock — Teacher unlock NEVER grants Admin access
                val allowed = _isAdminUnlocked.value
                if (allowed) {
                    _activeRole.value = UserRole.ADMIN
                    _pendingProtectedRole.value = null
                    _passcodeError.value = null
                    _cooldownSeconds.value = 0
                } else {
                    _pendingProtectedRole.value = UserRole.ADMIN
                    _passcodeError.value = null
                    syncCooldownTicker(UserRole.ADMIN)
                }
            }
            UserRole.STUDENT, null -> {
                _isTeacherUnlocked.value = false
                _isAdminUnlocked.value = false
                _pendingProtectedRole.value = null
                _passcodeError.value = null
                _cooldownSeconds.value = 0
                cooldownTickerJob?.cancel()
                val cloudUid = syncRepo?.cloudUid?.value
                if (!cloudUid.isNullOrBlank()) {
                    _activeStudentId.value = cloudUid
                }
                _activeRole.value = role
            }
        }
    }

    fun dismissPasscodePrompt() {
        _pendingProtectedRole.value = null
        _passcodeError.value = null
        _cooldownSeconds.value = 0
        cooldownTickerJob?.cancel()
    }

    fun clearPasscodeError() {
        _passcodeError.value = null
    }

    fun submitRolePasscode(input: String) {
        val target = _pendingProtectedRole.value ?: return
        viewModelScope.launch {
            val authResult = repository.verifyRolePasscode(target, input)
            if (authResult.success) {
                cooldownTickerJob?.cancel()
                _cooldownSeconds.value = 0
                when (target) {
                    UserRole.TEACHER -> {
                        _isTeacherUnlocked.value = true
                        // Never touch _isAdminUnlocked here
                    }
                    UserRole.ADMIN -> {
                        _isAdminUnlocked.value = true
                        _isTeacherUnlocked.value = true
                    }
                    UserRole.STUDENT -> Unit
                }
                _activeRole.value = target
                _pendingProtectedRole.value = null
                _passcodeError.value = null
            } else {
                _passcodeError.value = authResult.errorMessage ?: "Incorrect ${target.label} passcode."
                if (authResult.cooldownSeconds > 0) {
                    startCooldownTicker(target, authResult.cooldownSeconds)
                }
            }
        }
    }

    private fun syncCooldownTicker(role: UserRole) {
        val remaining = repository.remainingCooldownSeconds(role)
        if (remaining > 0) {
            startCooldownTicker(role, remaining)
        } else {
            cooldownTickerJob?.cancel()
            _cooldownSeconds.value = 0
        }
    }

    private fun startCooldownTicker(role: UserRole, initialSeconds: Int) {
        cooldownTickerJob?.cancel()
        _cooldownSeconds.value = initialSeconds
        cooldownTickerJob = viewModelScope.launch {
            while (true) {
                val left = repository.remainingCooldownSeconds(role)
                _cooldownSeconds.value = left
                if (left <= 0) {
                    _passcodeError.value = null
                    break
                }
                delay(1000L)
            }
        }
    }

    fun switchActiveStudent(studentId: String) {
        val cloudUid = syncRepo?.cloudUid?.value?.takeIf { it.isNotBlank() }
        _activeStudentId.value = cloudUid ?: studentId
    }

    fun createNewStudentSlot(): String {
        val cloudUid = syncRepo?.cloudUid?.value?.takeIf { it.isNotBlank() }
        if (cloudUid != null) {
            _activeStudentId.value = cloudUid
            return cloudUid
        }
        val nextId = "student_${UUID.randomUUID().toString().take(8)}"
        _activeStudentId.value = nextId
        return nextId
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    // --- STUDENT REGISTRATION ---

    fun saveStudentRegistration(
        fullName: String,
        semester: String,
        rollNumber: String,
        preferredLanguage: ExamLanguage,
        asNewStudent: Boolean = false
    ) {
        viewModelScope.launch {
            val cloudUid = syncRepo?.cloudUid?.value?.takeIf { it.isNotBlank() }
            val targetId = when {
                cloudUid != null -> cloudUid
                asNewStudent -> "student_${UUID.randomUUID().toString().take(8)}"
                else -> _activeStudentId.value
            }
            val res = repository.saveStudentProfile(
                studentId = targetId,
                fullName = fullName,
                semester = semester,
                rollNumber = rollNumber,
                preferredLanguageCode = preferredLanguage.code,
                email = syncRepo?.cloudEmail?.value.orEmpty()
            )
            res.onSuccess { savedId ->
                _activeStudentId.value = savedId
                _snackbarMessage.value = if (cloudUid != null) {
                    "Student profile synced: $fullName (students/$savedId)"
                } else {
                    "Student profile ready: $fullName"
                }
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "saveStudentProfile")
            }
        }
    }

    fun updateLanguagePreference(lang: ExamLanguage) {
        viewModelScope.launch {
            repository.updatePreferredLanguage(_activeStudentId.value, lang.code)
        }
    }

    fun uploadProfilePicture(uri: Uri) {
        if (_isUploadingPhoto.value) return
        viewModelScope.launch {
            _isUploadingPhoto.value = true
            val targetId = syncRepo?.cloudUid?.value?.takeIf { it.isNotBlank() }
                ?: when (_activeRole.value) {
                    UserRole.ADMIN -> "local_admin"
                    UserRole.TEACHER -> "local_teacher"
                    else -> _activeStudentId.value
                }
            val res = repository.uploadAndSaveProfilePicture(
                uri = uri,
                targetId = targetId,
                activeRole = _activeRole.value
            )
            _isUploadingPhoto.value = false
            res.onSuccess {
                _snackbarMessage.value = "Profile picture updated successfully."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(
                    err,
                    "uploadProfilePicture",
                    CloudSyncErrorType.UPLOAD_FAILED
                )
            }
        }
    }

    // --- EXAM BUILDER & AI OCR ---

    fun openNewExamBuilder(mode: String = "manual") {
        ocrJob?.cancel()
        _ocrBitmaps.value = emptyList()
        _ocrExtractionState.value = null
        _ocrProgress.value = OcrProgressState()
        _translationDiagnostics.value = if (_autoTranslateBilingual.value) {
            TranslationDiagnosticsState(status = TranslationStatus.IDLE)
        } else {
            TranslationDiagnosticsState(status = TranslationStatus.DISABLED)
        }
        _builderSeed.value = ExamBuilderSeed(
            existingExam = null,
            drafts = emptyList(),
            initialMode = mode
        )
    }

    fun setAutoTranslateBilingual(enabled: Boolean) {
        _autoTranslateBilingual.value = enabled
        val curDiag = _translationDiagnostics.value
        if (!enabled && curDiag.status != TranslationStatus.FAILED) {
            _translationDiagnostics.value = curDiag.copy(status = TranslationStatus.DISABLED)
        } else if (enabled && curDiag.status == TranslationStatus.DISABLED) {
            _translationDiagnostics.value = curDiag.copy(status = TranslationStatus.IDLE)
        }
        val latest = instituteSettings.value
        viewModelScope.launch {
            repository.saveSettings(latest.copy(autoTranslateBilingual = enabled))
        }
    }

    fun openBuilderWithDroppedFiles(
        context: Context,
        imageUris: List<Uri>,
        pdfUri: Uri?,
        denseMode: Boolean = false
    ) {
        ocrJob?.cancel()
        _ocrBitmaps.value = emptyList()
        _ocrExtractionState.value = UiState.Loading
        _ocrProgress.value = OcrProgressState(isScanning = true, stageLabel = "Preparing 10-page OCR chunks...")
        _builderSeed.value = ExamBuilderSeed(
            existingExam = null,
            drafts = emptyList(),
            initialMode = if (pdfUri != null) "pdf" else "image"
        )
        val translate = _autoTranslateBilingual.value
        if (pdfUri != null) {
            processPdfForExam(context, pdfUri, denseMode = denseMode, append = false, autoTranslateBilingual = translate)
        } else if (imageUris.isNotEmpty()) {
            processImagesForExam(context, imageUris, denseMode = denseMode, append = false, autoTranslateBilingual = translate)
        }
    }

    fun openEditExamBuilder(exam: Exam, role: UserRole) {
        viewModelScope.launch {
            ocrJob?.cancel()
            _ocrBitmaps.value = emptyList()
            _ocrExtractionState.value = null
            _ocrProgress.value = OcrProgressState()
            val qRes = repository.getExamQuestionsForSession(exam.id, role)
            val kRes = repository.getAnswerKeyForEditor(exam.id)
            val keyMap = kRes.getOrNull()?.answers.orEmpty()
            val drafts = qRes.getOrNull().orEmpty().map { q ->
                val optA = q.options.firstOrNull { it.key == "A" }
                val optB = q.options.firstOrNull { it.key == "B" }
                val optC = q.options.firstOrNull { it.key == "C" }
                val optD = q.options.firstOrNull { it.key == "D" }
                QuestionDraft(
                    id = q.id,
                    questionEn = q.questionEn,
                    questionBn = q.questionBn,
                    optionAEn = optA?.textEn.orEmpty(),
                    optionABn = optA?.textBn.orEmpty(),
                    optionBEn = optB?.textEn.orEmpty(),
                    optionBBn = optB?.textBn.orEmpty(),
                    optionCEn = optC?.textEn.orEmpty(),
                    optionCBn = optC?.textBn.orEmpty(),
                    optionDEn = optD?.textEn.orEmpty(),
                    optionDBn = optD?.textBn.orEmpty(),
                    correctOption = keyMap[q.id].orEmpty(),
                    marks = q.marks
                )
            }
            _translationDiagnostics.value = if (!(exam.allowEnglish && exam.allowBengali)) {
                TranslationDiagnosticsState(status = TranslationStatus.DISABLED)
            } else {
                val completeCount = drafts.count { it.questionEn.isNotBlank() && it.questionBn.isNotBlank() }
                val missingErr = ExamDomainHelpers.validateGeneralSubjectTranslations(
                    titleEn = exam.titleEn,
                    titleBn = exam.titleBn,
                    instructionsEn = exam.instructionsEn,
                    instructionsBn = exam.instructionsBn,
                    allowEnglish = exam.allowEnglish,
                    allowBengali = exam.allowBengali,
                    drafts = drafts
                )
                TranslationDiagnosticsState(
                    status = when {
                        drafts.isEmpty() -> TranslationStatus.IDLE
                        missingErr == null -> TranslationStatus.SUCCESS
                        else -> TranslationStatus.FAILED
                    },
                    successCount = completeCount,
                    failureCount = (drafts.size - completeCount).coerceAtLeast(if (missingErr != null) 1 else 0),
                    totalCount = drafts.size,
                    lastError = missingErr
                )
            }
            _builderSeed.value = ExamBuilderSeed(
                existingExam = exam,
                drafts = drafts,
                initialMode = "manual"
            )
        }
    }

    fun closeExamBuilder() {
        ocrJob?.cancel()
        _builderSeed.value = null
        _ocrBitmaps.value = emptyList()
        _ocrExtractionState.value = null
        _ocrProgress.value = OcrProgressState()
    }

    fun cancelOcrExtraction() {
        ocrJob?.cancel()
        val current = _ocrProgress.value
        _ocrProgress.value = current.copy(
            isScanning = false,
            stageLabel = "Scan stopped (${current.extractedCount} question(s) kept)"
        )
    }

    fun processPdfForExam(
        context: Context,
        uri: Uri,
        denseMode: Boolean = false,
        append: Boolean = false,
        autoTranslateBilingual: Boolean = _autoTranslateBilingual.value,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL
    ) {
        ocrJob?.cancel()
        ocrJob = viewModelScope.launch {
            _ocrExtractionState.value = UiState.Loading
            if (!append) _ocrBitmaps.value = emptyList()
            _ocrDiagnostics.value = _ocrDiagnostics.value.copy(
                engineStatus = "Scanning PDF...",
                lastError = null
            )

            // 1. Stage PDF deterministically into Local Vault -> sync to Firebase Storage -> OCR from stable local URI
            val stagedRes = repository.stageCloudUriLocally(
                uri = uri,
                category = StorageCategory.QUESTION_PAPER_PDF,
                fileName = "paper_${System.currentTimeMillis()}.pdf",
                mimeType = "application/pdf"
            )
            val stagedRecord = stagedRes.getOrNull()
            val ocrUri = stagedRecord?.let { Uri.fromFile(File(it.localCachePath)) } ?: uri
            if (stagedRecord != null) {
                val bucket = storageRepo?.configuredBucketName().orEmpty()
                _storageDiagnostics.value = _storageDiagnostics.value.copy(
                    storageBucketName = bucket,
                    uploadPath = stagedRecord.storagePath,
                    fileLocation = stagedRecord.localCachePath,
                    uploadResult = "Staged locally (${stagedRecord.sizeBytes} bytes) • Syncing to Storage...",
                    lastTestedAtMillis = System.currentTimeMillis()
                )
                launch {
                    val syncRes = repository.syncCloudRecord(stagedRecord)
                    syncRes.onSuccess { synced ->
                        _storageDiagnostics.value = _storageDiagnostics.value.copy(
                            storageBucketName = bucket,
                            uploadPath = synced.storagePath,
                            fileLocation = "${synced.localCachePath} (Cloud: gs://$bucket/${synced.storagePath})",
                            storageRulesStatus = "Verified & Synced",
                            uploadResult = "SUCCESS (${synced.sizeBytes} bytes)",
                            downloadUrlResult = synced.downloadUrl.ifBlank { "Unavailable" },
                            lastTestedAtMillis = System.currentTimeMillis()
                        )
                    }.onFailure { err ->
                        _storageDiagnostics.value = _storageDiagnostics.value.copy(
                            storageBucketName = bucket,
                            uploadPath = stagedRecord.storagePath,
                            fileLocation = stagedRecord.localCachePath,
                            storageRulesStatus = if (err.localizedMessage?.contains("Permission Denied", ignoreCase = true) == true) {
                                "Denied by storage.rules"
                            } else {
                                "Storage bucket/rules check needed (Local OCR active)"
                            },
                            uploadResult = err.localizedMessage ?: "Cloud sync unavailable (Local vault active)",
                            downloadUrlResult = "Local Vault Ready (Cloud URL unavailable)",
                            lastTestedAtMillis = System.currentTimeMillis()
                        )
                    }
                }
            }

            val countRes = aiExtractor.getPdfPageCount(context, ocrUri)
            val totalPages = countRes.getOrElse { err ->
                val msg = err.localizedMessage ?: "Failed to read PDF."
                _ocrProgress.value = OcrProgressState(isScanning = false, stageLabel = msg)
                _ocrExtractionState.value = UiState.Error(msg)
                val prev = _ocrDiagnostics.value
                _ocrDiagnostics.value = prev.copy(
                    engineStatus = "Error • PDF Unreadable",
                    totalAttempts = prev.totalAttempts + 1,
                    lastError = msg
                )
                _snackbarMessage.value = msg
                return@launch
            }.coerceAtLeast(1)

            val batchId = System.currentTimeMillis()
            val totalChunks = (totalPages + OCR_PAGE_CHUNK_SIZE - 1) / OCR_PAGE_CHUNK_SIZE
            val previewMutex = Mutex()
            val pdfRenderMutex = Mutex()
            val previewList = if (append) _ocrBitmaps.value.toMutableList() else mutableListOf()

            _ocrProgress.value = OcrProgressState(
                isScanning = true,
                currentPage = 0,
                totalPages = totalPages,
                currentChunk = 1,
                totalChunks = totalChunks,
                extractedCount = 0,
                stageLabel = "Preparing $totalChunks chunk(s) ($totalPages PDF pages • Local OCR)...",
                appendBatchId = batchId,
                appendToExisting = append
            )

            val pipelineResult = aiExtractor.runBatchedOcrPipeline(
                totalPages = totalPages,
                chunkSize = OCR_PAGE_CHUNK_SIZE,
                maxParallelPages = OCR_MAX_PARALLEL_PAGES,
                maxQuestionsPerDocument = Int.MAX_VALUE,
                autoTranslateBilingual = autoTranslateBilingual,
                subjectMode = subjectMode,
                onProgress = { prog ->
                    _ocrProgress.value = OcrProgressState(
                        isScanning = true,
                        currentPage = prog.completedPages,
                        totalPages = prog.totalPages,
                        currentChunk = prog.chunkIndex,
                        totalChunks = prog.totalChunks,
                        extractedCount = prog.extractedCount,
                        stageLabel = prog.stageLabel,
                        appendBatchId = batchId,
                        appendToExisting = append,
                        averageConfidence = prog.averageConfidence,
                        engineLabel = prog.engineLabel
                    )
                },
                onChunkCompleted = { partialOutput ->
                    _ocrExtractionState.value = UiState.Success(partialOutput)
                },
                extractPage = { pageIdx ->
                    val pageBmpRes = pdfRenderMutex.withLock {
                        aiExtractor.renderSinglePdfPage(context, ocrUri, pageIdx, targetWidth = 2000)
                    }
                    val pageBmp = pageBmpRes.getOrElse { err -> return@runBatchedOcrPipeline Result.failure(err) }
                    val keptForPreview = previewMutex.withLock {
                        if (previewList.size < 24) {
                            previewList.add(pageBmp)
                            _ocrBitmaps.value = previewList.toList()
                            true
                        } else {
                            false
                        }
                    }
                    try {
                        aiExtractor.extractSinglePage(
                            bitmap = pageBmp,
                            pageIndex = pageIdx,
                            sourceLabel = "PDF question paper",
                            denseMode = denseMode
                        )
                    } finally {
                        if (!keptForPreview && !pageBmp.isRecycled) {
                            pageBmp.recycle()
                        }
                    }
                }
            )

            pipelineResult.onSuccess { finalOut ->
                val resolvedTransMode = if (subjectMode != SubjectLanguageMode.GENERAL) {
                    subjectMode
                } else {
                    ExamDomainHelpers.inferSubjectLanguageMode(finalOut.suggestedSubject)
                }
                val translationActive = autoTranslateBilingual && (resolvedTransMode == SubjectLanguageMode.GENERAL)
                val transFailed = finalOut.translationError != null
                _translationDiagnostics.value = when {
                    !translationActive -> TranslationDiagnosticsState(
                        status = TranslationStatus.DISABLED,
                        totalCount = finalOut.questions.size,
                        engineUsed = "Disabled"
                    )
                    transFailed -> TranslationDiagnosticsState(
                        status = TranslationStatus.UNAVAILABLE,
                        sourceLanguage = finalOut.translationSourceLanguage.ifBlank { "English" },
                        targetLanguage = finalOut.translationTargetLanguage.ifBlank { "Bengali (বাংলা)" },
                        successCount = finalOut.translationSuccessCount,
                        failureCount = finalOut.translationFailureCount.coerceAtLeast(1),
                        totalCount = finalOut.questions.size,
                        lastError = ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG +
                            (finalOut.translationError?.takeIf {
                                !it.contains(ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG, ignoreCase = true)
                            }?.let { " ($it)" } ?: ""),
                        engineUsed = finalOut.translationEngineUsed.ifBlank { "Unavailable" },
                        cacheHits = finalOut.translationCacheHits
                    )
                    else -> TranslationDiagnosticsState(
                        status = TranslationStatus.SUCCESS,
                        sourceLanguage = finalOut.translationSourceLanguage.ifBlank { "English" },
                        targetLanguage = finalOut.translationTargetLanguage.ifBlank { "Bengali (বাংলা)" },
                        successCount = finalOut.translationSuccessCount,
                        failureCount = 0,
                        totalCount = finalOut.questions.size,
                        lastError = null,
                        engineUsed = finalOut.translationEngineUsed.ifBlank { "Local (On-Device)" },
                        cacheHits = finalOut.translationCacheHits
                    )
                }
                _ocrExtractionState.value = UiState.Success(finalOut)
                _ocrProgress.value = OcrProgressState(
                    isScanning = false,
                    currentPage = totalPages,
                    totalPages = totalPages,
                    currentChunk = totalChunks,
                    totalChunks = totalChunks,
                    extractedCount = finalOut.questions.size,
                    stageLabel = if (transFailed) {
                        "OCR ready (${finalOut.questions.size} Qs) • ${ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG}"
                    } else {
                        "Completed $totalPages page(s) in $totalChunks chunk(s) • ${finalOut.questions.size} Qs ready" +
                            when {
                                resolvedTransMode == SubjectLanguageMode.BENGALI_SUBJECT -> " (বাংলা Only)"
                                resolvedTransMode == SubjectLanguageMode.ENGLISH_SUBJECT -> " (English Only)"
                                autoTranslateBilingual -> " (EN + বাংলা)"
                                else -> " (Original language)"
                            }
                    },
                    appendBatchId = batchId,
                    appendToExisting = append,
                    averageConfidence = finalOut.averageConfidence,
                    engineLabel = finalOut.engineUsed
                )
                if (transFailed) {
                    _snackbarMessage.value = ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
                }
                val prev = _ocrDiagnostics.value
                _ocrDiagnostics.value = prev.copy(
                    engineStatus = "Active • ${finalOut.engineUsed}",
                    totalAttempts = prev.totalAttempts + 1,
                    successfulRuns = prev.successfulRuns + 1,
                    imagesProcessed = prev.imagesProcessed + finalOut.pagesProcessed,
                    questionsExtracted = prev.questionsExtracted + finalOut.questions.size,
                    lastError = if (transFailed) ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG else null
                )
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "No questions could be extracted from the PDF."
                _ocrProgress.value = OcrProgressState(
                    isScanning = false,
                    totalPages = totalPages,
                    stageLabel = msg
                )
                _ocrExtractionState.value = UiState.Error(msg)
                val prev = _ocrDiagnostics.value
                _ocrDiagnostics.value = prev.copy(
                    engineStatus = "Warning • Extraction Failed",
                    totalAttempts = prev.totalAttempts + 1,
                    imagesProcessed = prev.imagesProcessed + totalPages,
                    lastError = msg
                )
                _snackbarMessage.value = msg
            }
        }
    }

    fun processImageForExam(
        context: Context,
        uri: Uri,
        denseMode: Boolean = false,
        append: Boolean = false,
        autoTranslateBilingual: Boolean = _autoTranslateBilingual.value,
        storageCategory: StorageCategory = StorageCategory.OCR_IMAGE,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL
    ) {
        processImagesForExam(
            context = context,
            uris = listOf(uri),
            denseMode = denseMode,
            append = append,
            autoTranslateBilingual = autoTranslateBilingual,
            storageCategory = storageCategory,
            subjectMode = subjectMode
        )
    }

    fun processImagesForExam(
        context: Context,
        uris: List<Uri>,
        denseMode: Boolean = false,
        append: Boolean = false,
        autoTranslateBilingual: Boolean = _autoTranslateBilingual.value,
        storageCategory: StorageCategory = StorageCategory.OCR_IMAGE,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL
    ) {
        if (uris.isEmpty()) return

        ocrJob?.cancel()
        ocrJob = viewModelScope.launch {
            _ocrExtractionState.value = UiState.Loading
            if (!append) _ocrBitmaps.value = emptyList()
            _ocrDiagnostics.value = _ocrDiagnostics.value.copy(
                engineStatus = "Scanning Image(s)...",
                lastError = null
            )

            // Stage images / camera captures deterministically into Local Vault before OCR & Cloud Storage sync
            val stagedUris = uris.mapIndexed { idx, imgUri ->
                val staged = repository.stageCloudUriLocally(
                    uri = imgUri,
                    category = storageCategory,
                    fileName = "${storageCategory.folderName}_${System.currentTimeMillis()}_$idx.jpg",
                    mimeType = "image/jpeg"
                ).getOrNull()
                if (staged != null && idx < 10) {
                    val bucket = storageRepo?.configuredBucketName().orEmpty()
                    _storageDiagnostics.value = _storageDiagnostics.value.copy(
                        storageBucketName = bucket,
                        uploadPath = staged.storagePath,
                        fileLocation = staged.localCachePath,
                        uploadResult = "Staged locally (${staged.sizeBytes} bytes) • Syncing to Storage...",
                        lastTestedAtMillis = System.currentTimeMillis()
                    )
                    launch {
                        repository.syncCloudRecord(staged).onSuccess { synced ->
                            _storageDiagnostics.value = _storageDiagnostics.value.copy(
                                storageBucketName = bucket,
                                uploadPath = synced.storagePath,
                                fileLocation = "${synced.localCachePath} (Cloud: gs://$bucket/${synced.storagePath})",
                                storageRulesStatus = "Verified & Synced",
                                uploadResult = "SUCCESS (${synced.sizeBytes} bytes)",
                                downloadUrlResult = synced.downloadUrl.ifBlank { "Unavailable" },
                                lastTestedAtMillis = System.currentTimeMillis()
                            )
                        }.onFailure { err ->
                            _storageDiagnostics.value = _storageDiagnostics.value.copy(
                                storageBucketName = bucket,
                                uploadPath = staged.storagePath,
                                fileLocation = staged.localCachePath,
                                storageRulesStatus = if (err.localizedMessage?.contains("Permission Denied", ignoreCase = true) == true) {
                                    "Denied by storage.rules"
                                } else {
                                    "Storage bucket/rules check needed (Local OCR active)"
                                },
                                uploadResult = err.localizedMessage ?: "Cloud sync unavailable (Local vault active)",
                                downloadUrlResult = "Local Vault Ready (Cloud URL unavailable)",
                                lastTestedAtMillis = System.currentTimeMillis()
                            )
                        }
                    }
                }
                staged?.let { Uri.fromFile(File(it.localCachePath)) } ?: imgUri
            }

            val batchId = System.currentTimeMillis()
            val totalImages = stagedUris.size
            val totalChunks = (totalImages + OCR_PAGE_CHUNK_SIZE - 1) / OCR_PAGE_CHUNK_SIZE
            val previewMutex = Mutex()
            val previewList = if (append) _ocrBitmaps.value.toMutableList() else mutableListOf()

            _ocrProgress.value = OcrProgressState(
                isScanning = true,
                currentPage = 0,
                totalPages = totalImages,
                currentChunk = 1,
                totalChunks = totalChunks,
                extractedCount = 0,
                stageLabel = "Preparing $totalChunks chunk(s) ($totalImages image(s))...",
                appendBatchId = batchId,
                appendToExisting = append
            )

            val pipelineResult = aiExtractor.runBatchedOcrPipeline(
                totalPages = totalImages,
                chunkSize = OCR_PAGE_CHUNK_SIZE,
                maxParallelPages = OCR_MAX_PARALLEL_PAGES,
                maxQuestionsPerDocument = Int.MAX_VALUE,
                autoTranslateBilingual = autoTranslateBilingual,
                subjectMode = subjectMode,
                onProgress = { prog ->
                    _ocrProgress.value = OcrProgressState(
                        isScanning = true,
                        currentPage = prog.completedPages,
                        totalPages = prog.totalPages,
                        currentChunk = prog.chunkIndex,
                        totalChunks = prog.totalChunks,
                        extractedCount = prog.extractedCount,
                        stageLabel = prog.stageLabel,
                        appendBatchId = batchId,
                        appendToExisting = append,
                        averageConfidence = prog.averageConfidence,
                        engineLabel = prog.engineLabel
                    )
                },
                onChunkCompleted = { partialOutput ->
                    _ocrExtractionState.value = UiState.Success(partialOutput)
                },
                extractPage = { idx ->
                    val bmpRes = aiExtractor.decodeScaledBitmap(context, stagedUris[idx], maxDimension = 2200)
                    val bitmap = bmpRes.getOrElse { err -> return@runBatchedOcrPipeline Result.failure(err) }
                    val keptForPreview = previewMutex.withLock {
                        if (previewList.size < 24) {
                            previewList.add(bitmap)
                            _ocrBitmaps.value = previewList.toList()
                            true
                        } else {
                            false
                        }
                    }
                    try {
                        aiExtractor.extractSinglePage(
                            bitmap = bitmap,
                            pageIndex = idx,
                            sourceLabel = "scanned question paper image",
                            denseMode = denseMode
                        )
                    } finally {
                        if (!keptForPreview && !bitmap.isRecycled) {
                            bitmap.recycle()
                        }
                    }
                }
            )

            pipelineResult.onSuccess { finalOut ->
                val resolvedTransMode = if (subjectMode != SubjectLanguageMode.GENERAL) {
                    subjectMode
                } else {
                    ExamDomainHelpers.inferSubjectLanguageMode(finalOut.suggestedSubject)
                }
                val translationActive = autoTranslateBilingual && (resolvedTransMode == SubjectLanguageMode.GENERAL)
                val transFailed = finalOut.translationError != null
                _translationDiagnostics.value = when {
                    !translationActive -> TranslationDiagnosticsState(
                        status = TranslationStatus.DISABLED,
                        totalCount = finalOut.questions.size,
                        engineUsed = "Disabled"
                    )
                    transFailed -> TranslationDiagnosticsState(
                        status = TranslationStatus.UNAVAILABLE,
                        sourceLanguage = finalOut.translationSourceLanguage.ifBlank { "English" },
                        targetLanguage = finalOut.translationTargetLanguage.ifBlank { "Bengali (বাংলা)" },
                        successCount = finalOut.translationSuccessCount,
                        failureCount = finalOut.translationFailureCount.coerceAtLeast(1),
                        totalCount = finalOut.questions.size,
                        lastError = ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG +
                            (finalOut.translationError?.takeIf {
                                !it.contains(ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG, ignoreCase = true)
                            }?.let { " ($it)" } ?: ""),
                        engineUsed = finalOut.translationEngineUsed.ifBlank { "Unavailable" },
                        cacheHits = finalOut.translationCacheHits
                    )
                    else -> TranslationDiagnosticsState(
                        status = TranslationStatus.SUCCESS,
                        sourceLanguage = finalOut.translationSourceLanguage.ifBlank { "English" },
                        targetLanguage = finalOut.translationTargetLanguage.ifBlank { "Bengali (বাংলা)" },
                        successCount = finalOut.translationSuccessCount,
                        failureCount = 0,
                        totalCount = finalOut.questions.size,
                        lastError = null,
                        engineUsed = finalOut.translationEngineUsed.ifBlank { "Local (On-Device)" },
                        cacheHits = finalOut.translationCacheHits
                    )
                }
                _ocrExtractionState.value = UiState.Success(finalOut)
                _ocrProgress.value = OcrProgressState(
                    isScanning = false,
                    currentPage = totalImages,
                    totalPages = totalImages,
                    currentChunk = totalChunks,
                    totalChunks = totalChunks,
                    extractedCount = finalOut.questions.size,
                    stageLabel = if (transFailed) {
                        "OCR ready (${finalOut.questions.size} Qs) • ${ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG}"
                    } else {
                        "Completed $totalImages image(s) in $totalChunks chunk(s) • ${finalOut.questions.size} Qs ready" +
                            when {
                                resolvedTransMode == SubjectLanguageMode.BENGALI_SUBJECT -> " (বাংলা Only)"
                                resolvedTransMode == SubjectLanguageMode.ENGLISH_SUBJECT -> " (English Only)"
                                autoTranslateBilingual -> " (EN + বাংলা)"
                                else -> " (Original language)"
                            }
                    },
                    appendBatchId = batchId,
                    appendToExisting = append,
                    averageConfidence = finalOut.averageConfidence,
                    engineLabel = finalOut.engineUsed
                )
                if (transFailed) {
                    _snackbarMessage.value = ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
                }
                val prev = _ocrDiagnostics.value
                _ocrDiagnostics.value = prev.copy(
                    engineStatus = "Active • ${finalOut.engineUsed}",
                    totalAttempts = prev.totalAttempts + 1,
                    successfulRuns = prev.successfulRuns + 1,
                    imagesProcessed = prev.imagesProcessed + finalOut.pagesProcessed,
                    questionsExtracted = prev.questionsExtracted + finalOut.questions.size,
                    lastError = if (transFailed) ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG else null
                )
            }.onFailure { err ->
                val msg = err.localizedMessage
                    ?: "OCR could not detect questions. Try turning ON 'Dense Paper (40–100 Qs/page)'."
                _ocrProgress.value = OcrProgressState(
                    isScanning = false,
                    totalPages = totalImages,
                    stageLabel = msg
                )
                _ocrExtractionState.value = UiState.Error(msg)
                val prev = _ocrDiagnostics.value
                _ocrDiagnostics.value = prev.copy(
                    engineStatus = "Warning • Extraction Failed",
                    totalAttempts = prev.totalAttempts + 1,
                    imagesProcessed = prev.imagesProcessed + totalImages,
                    lastError = msg
                )
                _snackbarMessage.value = msg
            }
        }
    }

    fun runOcrDiagnosticSelfTest() {
        if (_ocrDiagnostics.value.isTesting) return
        viewModelScope.launch {
            _ocrDiagnostics.value = _ocrDiagnostics.value.copy(
                isTesting = true,
                engineStatus = "Running Diagnostic Test..."
            )
            val testBitmap = renderDiagnosticSampleBitmap()
            val res = try {
                aiExtractor.extractSinglePage(
                    bitmap = testBitmap,
                    pageIndex = 0,
                    sourceLabel = "OCR Test Center Self-Test",
                    denseMode = false,
                    enableCloudVisionFallback = false
                )
            } finally {
                if (!testBitmap.isRecycled) testBitmap.recycle()
            }
            val prev = _ocrDiagnostics.value
            res.onSuccess { extracted ->
                _ocrDiagnostics.value = prev.copy(
                    isTesting = false,
                    engineStatus = "Verified • ${extracted.engineUsed}",
                    totalAttempts = prev.totalAttempts + 1,
                    successfulRuns = prev.successfulRuns + 1,
                    imagesProcessed = prev.imagesProcessed + 1,
                    questionsExtracted = prev.questionsExtracted + extracted.questions.size,
                    lastError = null
                )
                _snackbarMessage.value = "OCR Self-Test passed: ${extracted.questions.size} question(s) extracted via ${extracted.engineUsed}."
            }.onFailure { err ->
                val errMsg = err.localizedMessage ?: "On-device OCR self-test failed."
                _ocrDiagnostics.value = prev.copy(
                    isTesting = false,
                    engineStatus = "Error • Self-Test Failed",
                    totalAttempts = prev.totalAttempts + 1,
                    imagesProcessed = prev.imagesProcessed + 1,
                    lastError = errMsg
                )
                _snackbarMessage.value = "OCR Self-Test error: $errMsg"
            }
        }
    }

    fun runStorageDiagnostic(testCloudUpload: Boolean = true) {
        if (_storageDiagnostics.value.isRunning) return
        viewModelScope.launch {
            _storageDiagnostics.value = _storageDiagnostics.value.copy(
                isRunning = true,
                uploadResult = "Running Storage Diagnostic..."
            )
            val report = repository.runStorageDiagnostic(testCloudUpload = testCloudUpload)
            _storageDiagnostics.value = report
            _snackbarMessage.value = if (report.uploadResult.startsWith("SUCCESS")) {
                "Storage Diagnostic Passed (${report.storageBucketName})"
            } else {
                "Storage Diagnostic: ${report.uploadResult}"
            }
        }
    }

    private fun renderDiagnosticSampleBitmap(): Bitmap {
        val width = 1080
        val height = 760
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 30f
            typeface = android.graphics.Typeface.SANS_SERIF
        }
        val lines = listOf(
            "VIDYASAGAR DIAGNOSTIC PAPER",
            "1. What is the SI unit of force?",
            "a) Newton    b) Joule",
            "c) Watt      d) Pascal",
            "2. What is the chemical formula of water?",
            "a) H2O       b) CO2",
            "c) NaCl      d) O2"
        )
        var y = 80f
        lines.forEach { line ->
            canvas.drawText(line, 60f, y, paint)
            y += 78f
        }
        return bmp
    }

    fun translateAllDrafts(
        drafts: List<QuestionDraft>,
        onTranslated: (List<QuestionDraft>) -> Unit,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL,
        titleEn: String = "",
        instructionsEn: String = "",
        onHeaderTranslated: ((titleEn: String, titleBn: String, instructionsEn: String, instructionsBn: String, drafts: List<QuestionDraft>) -> Unit)? = null
    ) {
        if (drafts.isEmpty()) return
        if (subjectMode != SubjectLanguageMode.GENERAL) {
            _translationDiagnostics.value = _translationDiagnostics.value.copy(
                status = TranslationStatus.DISABLED,
                lastError = null
            )
            _snackbarMessage.value = "Auto-translation is disabled for ${subjectMode.label}."
            return
        }
        viewModelScope.launch {
            _isTranslating.value = true
            val isBnSource = drafts.all { it.questionBn.isNotBlank() && it.questionEn.isBlank() }
            _translationDiagnostics.value = TranslationDiagnosticsState(
                status = TranslationStatus.TRANSLATING,
                sourceLanguage = if (isBnSource) "Bengali (বাংলা)" else "English",
                targetLanguage = if (isBnSource) "English" else "Bengali (বাংলা)",
                totalCount = drafts.size,
                lastError = null
            )
            val res = aiExtractor.translateExamBilingualBatch(
                rawTitle = titleEn,
                rawInstructions = instructionsEn,
                drafts = drafts,
                subjectMode = subjectMode
            )
            _isTranslating.value = false
            res.onSuccess { batchOut ->
                _translationDiagnostics.value = TranslationDiagnosticsState(
                    status = TranslationStatus.SUCCESS,
                    sourceLanguage = batchOut.sourceLanguage,
                    targetLanguage = batchOut.targetLanguage,
                    successCount = batchOut.successCount,
                    failureCount = 0,
                    totalCount = batchOut.drafts.size,
                    lastError = null,
                    engineUsed = batchOut.engineUsed,
                    cacheHits = batchOut.cacheHits
                )
                onTranslated(batchOut.drafts)
                onHeaderTranslated?.invoke(
                    batchOut.titleEn,
                    batchOut.titleBn,
                    batchOut.instructionsEn,
                    batchOut.instructionsBn,
                    batchOut.drafts
                )
                _snackbarMessage.value = "Synced English & বাংলা for ${batchOut.drafts.size} question(s) via ${batchOut.engineUsed}."
            }.onFailure { err ->
                val ex = err as? TranslationFailureException
                val errMsg = err.localizedMessage ?: ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
                _translationDiagnostics.value = TranslationDiagnosticsState(
                    status = TranslationStatus.UNAVAILABLE,
                    sourceLanguage = ex?.sourceLanguage ?: if (isBnSource) "Bengali (বাংলা)" else "English",
                    targetLanguage = ex?.targetLanguage ?: if (isBnSource) "English" else "Bengali (বাংলা)",
                    successCount = ex?.successCount ?: 0,
                    failureCount = (ex?.failureCount ?: drafts.size).coerceAtLeast(1),
                    totalCount = drafts.size,
                    lastError = if (errMsg.contains(ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG, ignoreCase = true)) {
                        errMsg
                    } else {
                        "${ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG} ($errMsg)"
                    },
                    engineUsed = ex?.engineUsed ?: "Unavailable",
                    cacheHits = ex?.cacheHits ?: 0
                )
                if (ex != null && ex.partialDrafts.size == drafts.size && ex.successCount > 0) {
                    onTranslated(ex.partialDrafts)
                    onHeaderTranslated?.invoke(
                        ex.titleEn,
                        ex.titleBn,
                        ex.instructionsEn,
                        ex.instructionsBn,
                        ex.partialDrafts
                    )
                }
                _snackbarMessage.value = ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
            }
        }
    }

    fun translateQuestionDraft(
        draft: QuestionDraft,
        onTranslated: (QuestionDraft) -> Unit,
        subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL
    ) {
        if (subjectMode != SubjectLanguageMode.GENERAL) {
            _translationDiagnostics.value = _translationDiagnostics.value.copy(
                status = TranslationStatus.DISABLED
            )
            _snackbarMessage.value = "Auto-translation is disabled for ${subjectMode.label}."
            return
        }
        viewModelScope.launch {
            _isTranslating.value = true
            val isBnSource = draft.questionBn.isNotBlank() && draft.questionEn.isBlank()
            _translationDiagnostics.value = _translationDiagnostics.value.copy(
                status = TranslationStatus.TRANSLATING,
                sourceLanguage = if (isBnSource) "Bengali (বাংলা)" else "English",
                targetLanguage = if (isBnSource) "English" else "Bengali (বাংলা)",
                lastError = null
            )
            val res = aiExtractor.translateQuestionBilingual(draft, subjectMode = subjectMode)
            _isTranslating.value = false
            res.onSuccess { translated ->
                val prev = _translationDiagnostics.value
                _translationDiagnostics.value = prev.copy(
                    status = TranslationStatus.SUCCESS,
                    successCount = prev.successCount + 1,
                    totalCount = maxOf(prev.totalCount, prev.successCount + 1),
                    lastError = null
                )
                onTranslated(translated)
                _snackbarMessage.value = "English & Bengali translations synced."
            }.onFailure { err ->
                val errMsg = err.localizedMessage ?: ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
                val prev = _translationDiagnostics.value
                _translationDiagnostics.value = prev.copy(
                    status = TranslationStatus.UNAVAILABLE,
                    failureCount = prev.failureCount + 1,
                    totalCount = maxOf(prev.totalCount, prev.successCount + prev.failureCount + 1),
                    lastError = if (errMsg.contains(ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG, ignoreCase = true)) {
                        errMsg
                    } else {
                        "${ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG} ($errMsg)"
                    },
                    engineUsed = "Unavailable"
                )
                _snackbarMessage.value = ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
            }
        }
    }

    fun launchSampleJavaExamVerification() {
        viewModelScope.launch {
            createAndVerifySampleJavaExam(publish = false)
        }
    }

    suspend fun createAndVerifySampleJavaExam(
        publish: Boolean = false
    ): Result<String> {
        if (!hasTeacherOrAdminAccess()) {
            val msg = "Teacher or Administrator authentication required."
            _snackbarMessage.value = msg
            return Result.failure(IllegalStateException(msg))
        }
        val sampleTitleEn = "Java Fundamentals Verification Quiz"
        val sampleInstructionsEn = "Read each question carefully and choose the correct answer."
        val sampleDrafts = listOf(
            QuestionDraft(
                id = "q_java_sample_1",
                questionEn = "What is Java?",
                questionBn = "",
                optionAEn = "A high-level programming language",
                optionABn = "",
                optionBEn = "A relational database",
                optionBBn = "",
                optionCEn = "An operating system",
                optionCBn = "",
                optionDEn = "A web browser",
                optionDBn = "",
                correctOption = "A",
                marks = 2,
                questionNumber = 1,
                origin = "manual"
            )
        )
        _isTranslating.value = true
        _translationDiagnostics.value = TranslationDiagnosticsState(
            status = TranslationStatus.TRANSLATING,
            sourceLanguage = "English",
            targetLanguage = "Bengali (বাংলা)",
            totalCount = sampleDrafts.size,
            sampleExamTitle = sampleTitleEn
        )
        val transRes = aiExtractor.translateExamBilingualBatch(
            rawTitle = sampleTitleEn,
            rawInstructions = sampleInstructionsEn,
            drafts = sampleDrafts,
            subjectMode = SubjectLanguageMode.GENERAL
        )
        _isTranslating.value = false

        if (transRes.isFailure) {
            val err = transRes.exceptionOrNull()
            val ex = err as? TranslationFailureException
            val errMsg = err?.localizedMessage ?: ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
            _translationDiagnostics.value = TranslationDiagnosticsState(
                status = TranslationStatus.UNAVAILABLE,
                sourceLanguage = ex?.sourceLanguage ?: "English",
                targetLanguage = ex?.targetLanguage ?: "Bengali (বাংলা)",
                successCount = ex?.successCount ?: 0,
                failureCount = (ex?.failureCount ?: sampleDrafts.size).coerceAtLeast(1),
                totalCount = sampleDrafts.size,
                lastError = "${ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG} ($errMsg)",
                sampleExamTitle = sampleTitleEn,
                engineUsed = ex?.engineUsed ?: "Unavailable",
                cacheHits = ex?.cacheHits ?: 0
            )
            val teacherIdFallback = syncRepo?.cloudUid?.value
                ?: if (hasAdminAccess()) "local_admin" else "local_teacher"
            val teacherLabelFallback = if (hasAdminAccess()) "Administrator" else "Faculty"
            val partialDrafts = ex?.partialDrafts ?: sampleDrafts
            val savedDraftRes = repository.saveExamWithQuestionsAndKey(
                existingExamId = null,
                titleEn = sampleTitleEn,
                titleBn = ex?.titleBn.orEmpty(),
                subject = "Computer Science",
                semester = "Semester 1",
                examDate = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()),
                durationMinutes = 30,
                passPercentage = 40,
                allowEnglish = true,
                allowBengali = true,
                publishImmediately = false,
                drafts = partialDrafts,
                teacherId = teacherIdFallback,
                teacherName = teacherLabelFallback,
                instructionsEn = sampleInstructionsEn,
                instructionsBn = ex?.instructionsBn.orEmpty()
            )
            _builderSeed.value = ExamBuilderSeed(
                existingExam = Exam(
                    id = savedDraftRes.getOrDefault(""),
                    titleEn = sampleTitleEn,
                    titleBn = ex?.titleBn.orEmpty(),
                    subject = "Computer Science",
                    semester = "Semester 1",
                    instructionsEn = sampleInstructionsEn,
                    instructionsBn = ex?.instructionsBn.orEmpty(),
                    allowEnglish = true,
                    allowBengali = true
                ),
                drafts = partialDrafts,
                initialMode = "manual"
            )
            _snackbarMessage.value = ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG
            return if (publish) {
                Result.failure(err ?: IllegalStateException(ExamDomainHelpers.TRANSLATION_UNAVAILABLE_MSG))
            } else {
                savedDraftRes
            }
        }

        val batchOut = transRes.getOrThrow()
        _translationDiagnostics.value = TranslationDiagnosticsState(
            status = TranslationStatus.SUCCESS,
            sourceLanguage = batchOut.sourceLanguage,
            targetLanguage = batchOut.targetLanguage,
            successCount = batchOut.successCount,
            failureCount = 0,
            totalCount = batchOut.drafts.size,
            lastError = null,
            sampleExamTitle = batchOut.titleEn.ifBlank { sampleTitleEn },
            engineUsed = batchOut.engineUsed,
            cacheHits = batchOut.cacheHits
        )

        val teacherId = syncRepo?.cloudUid?.value
            ?: if (hasAdminAccess()) "local_admin" else "local_teacher"
        val teacherLabel = if (hasAdminAccess()) "Administrator" else "Faculty"
        val finalTitleEn = batchOut.titleEn.ifBlank { sampleTitleEn }
        val finalInstrEn = batchOut.instructionsEn.ifBlank { sampleInstructionsEn }

        val saveRes = repository.saveExamWithQuestionsAndKey(
            existingExamId = null,
            titleEn = finalTitleEn,
            titleBn = batchOut.titleBn,
            subject = "Computer Science",
            semester = "Semester 1",
            examDate = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()),
            durationMinutes = 30,
            passPercentage = 40,
            allowEnglish = true,
            allowBengali = true,
            publishImmediately = publish,
            drafts = batchOut.drafts,
            teacherId = teacherId,
            teacherName = teacherLabel,
            instructionsEn = finalInstrEn,
            instructionsBn = batchOut.instructionsBn
        )
        return saveRes.onSuccess { savedExamId ->
            val savedExam = Exam(
                id = savedExamId,
                titleEn = finalTitleEn,
                titleBn = batchOut.titleBn,
                subject = "Computer Science",
                semester = "Semester 1",
                durationMinutes = 30,
                passPercentage = 40,
                status = if (publish) "published" else "draft",
                teacherId = teacherId,
                teacherName = teacherLabel,
                questionCount = batchOut.drafts.size,
                totalMarks = batchOut.drafts.sumOf { it.marks },
                allowEnglish = true,
                allowBengali = true,
                instructionsEn = finalInstrEn,
                instructionsBn = batchOut.instructionsBn
            )
            _builderSeed.value = ExamBuilderSeed(
                existingExam = savedExam,
                drafts = batchOut.drafts,
                initialMode = "manual"
            )
            _snackbarMessage.value = "Sample Java exam verified & saved (${batchOut.drafts.firstOrNull()?.questionBn.orEmpty()})."
        }.onFailure { err ->
            _snackbarMessage.value = err.localizedMessage ?: "Failed to save sample Java exam."
        }
    }

    fun polishDraftsWithAi(
        drafts: List<QuestionDraft>,
        rawOcrText: String = "",
        onPolished: (List<QuestionDraft>) -> Unit
    ) {
        if (drafts.isEmpty() || _isPolishingWithAi.value) return
        viewModelScope.launch {
            _isPolishingWithAi.value = true
            val res = aiExtractor.polishDraftsWithGemini(drafts, rawOcrText)
            _isPolishingWithAi.value = false
            res.onSuccess { cleaned ->
                onPolished(cleaned)
                _snackbarMessage.value = "AI cleaned and formatted ${cleaned.size} OCR question(s)."
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage
                    ?: "AI cleanup unavailable right now — local OCR questions kept intact."
            }
        }
    }

    fun saveQuestionsToBank(
        drafts: List<QuestionDraft>,
        subject: String,
        semester: String,
        setName: String
    ) {
        if (!hasTeacherOrAdminAccess()) {
            _snackbarMessage.value = "Teacher or Administrator authentication required."
            return
        }
        viewModelScope.launch {
            val teacherId = syncRepo?.cloudUid?.value
                ?: if (hasAdminAccess()) "local_admin" else "local_teacher"
            val res = repository.saveQuestionsToBank(
                drafts = drafts,
                subject = subject,
                semester = semester,
                setName = setName,
                teacherId = teacherId
            )
            res.onSuccess { count ->
                _snackbarMessage.value = "Saved $count question(s) to Question Bank ($setName)."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "saveQuestionsToBank")
            }
        }
    }

    fun deleteQuestionBankItem(itemId: String) {
        if (!hasTeacherOrAdminAccess()) {
            _snackbarMessage.value = "Teacher or Administrator authentication required."
            return
        }
        viewModelScope.launch {
            repository.deleteQuestionBankItem(itemId).onSuccess {
                _snackbarMessage.value = "Removed question from Question Bank."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "deleteQuestionBankItem")
            }
        }
    }

    fun deleteQuestionBankSet(setName: String) {
        if (!hasTeacherOrAdminAccess()) {
            _snackbarMessage.value = "Teacher or Administrator authentication required."
            return
        }
        viewModelScope.launch {
            repository.deleteQuestionBankSet(setName).onSuccess {
                _snackbarMessage.value = "Deleted question set \"$setName\"."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "deleteQuestionBankSet")
            }
        }
    }

    fun saveExam(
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
        teacherName: String,
        instructionsEn: String = "",
        instructionsBn: String = "",
        onSuccess: () -> Unit
    ) {
        if (!hasTeacherOrAdminAccess()) {
            _snackbarMessage.value = "Teacher or Administrator authentication required."
            return
        }
        viewModelScope.launch {
            val teacherId = syncRepo?.cloudUid?.value
                ?: if (hasAdminAccess()) "local_admin" else "local_teacher"
            val res = repository.saveExamWithQuestionsAndKey(
                existingExamId = existingExamId,
                titleEn = titleEn,
                titleBn = titleBn,
                subject = subject,
                semester = semester,
                examDate = examDate,
                durationMinutes = durationMinutes,
                passPercentage = passPercentage,
                allowEnglish = allowEnglish,
                allowBengali = allowBengali,
                publishImmediately = publishImmediately,
                drafts = drafts,
                teacherId = teacherId,
                teacherName = teacherName,
                instructionsEn = instructionsEn,
                instructionsBn = instructionsBn
            )
            res.onSuccess {
                val cloudOffline = syncRepo != null && !syncRepo.isCloudConnected.value
                _snackbarMessage.value = when {
                    publishImmediately && cloudOffline ->
                        "Published locally ONLY (offline). Sign in with Cloud Sign-In on Role Portal to deliver to Student devices & Web."
                    publishImmediately ->
                        "Exam published live to Firestore with configured language papers."
                    cloudOffline ->
                        "Exam draft saved locally (offline)."
                    else ->
                        "Exam draft saved & synced."
                }
                closeExamBuilder()
                onSuccess()
            }.onFailure { err ->
                val errMsg = surfaceCloudFailure(err, "saveExam")
                if (errMsg == ExamDomainHelpers.BENGALI_TRANSLATION_INCOMPLETE_MSG) {
                    val prev = _translationDiagnostics.value
                    _translationDiagnostics.value = prev.copy(
                        status = TranslationStatus.FAILED,
                        lastError = errMsg
                    )
                }
                _snackbarMessage.value = errMsg
            }
        }
    }

    fun updateExamStatus(examId: String, status: String) {
        if (!hasTeacherOrAdminAccess()) {
            _snackbarMessage.value = "Teacher or Administrator authentication required."
            return
        }
        viewModelScope.launch {
            val res = repository.updateExamStatus(examId, status)
            res.onSuccess {
                val cloudOffline = syncRepo != null && !syncRepo.isCloudConnected.value
                _snackbarMessage.value = if (status == "published" && cloudOffline) {
                    "Published locally ONLY (offline). Sign in with Cloud Sign-In on Role Portal to sync to Student devices & Web."
                } else {
                    "Exam status updated to ${status.uppercase()}."
                }
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "updateExamStatus")
            }
        }
    }

    fun deleteExam(examId: String) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can delete exams."
            return
        }
        viewModelScope.launch {
            val res = repository.deleteExam(examId)
            res.onSuccess {
                _snackbarMessage.value = "Exam and all linked records deleted."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "deleteExam")
            }
        }
    }

    // --- STUDENT EXAM TAKING, WALL-CLOCK TIMER RESUME & ANTI-CHEATING ---

    fun startExamSession(
        exam: Exam,
        studentName: String,
        semester: String,
        chosenLanguage: ExamLanguage
    ) {
        if (exam.status == "locked") {
            _snackbarMessage.value = "This exam is currently locked by the Administrator."
            return
        }
        val studentId = syncRepo?.cloudUid?.value?.takeIf { it.isNotBlank() } ?: _activeStudentId.value
        if (_activeStudentId.value != studentId) {
            _activeStudentId.value = studentId
        }
        val resolvedLang = ExamDomainHelpers.resolveAllowedExamLanguage(chosenLanguage, exam)

        viewModelScope.launch {
            val subRes = repository.startOrResumeSubmission(
                exam = exam,
                studentId = studentId,
                studentName = studentName,
                semester = semester,
                languageCode = resolvedLang.code
            )
            val submission = subRes.getOrElse { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "startExamSession")
                return@launch
            }
            if (submission.status == "submitted" || submission.status == "evaluated") {
                _snackbarMessage.value = "This student has already submitted this examination."
                return@launch
            }

            // Compute exact remaining time from original startedAtMillis (never resets across restarts/unlocks)
            val remaining = ExamDomainHelpers.computeRemainingSeconds(
                startedAtMillis = submission.startedAtMillis,
                durationMinutes = exam.durationMinutes
            )
            if (remaining <= 0) {
                repository.submitExam(
                    exam = exam,
                    studentId = studentId,
                    submissionId = submission.id,
                    answers = submission.answers,
                    languageCode = resolvedLang.code,
                    studentName = studentName,
                    semester = semester
                ).onSuccess { outcome ->
                    _snackbarMessage.value = if (outcome.evaluated) {
                        "Time already expired! Your saved answers were auto-submitted and evaluated."
                    } else {
                        "Time already expired! Submitted - Awaiting Evaluation."
                    }
                }.onFailure { err ->
                    _snackbarMessage.value = surfaceCloudFailure(err, "autoSubmitExpiredExam")
                }
                return@launch
            }

            val qRes = repository.getExamQuestionsForSession(exam.id, UserRole.STUDENT)
            val questions = qRes.getOrElse { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to load exam questions."
                return@launch
            }
            if (questions.isEmpty()) {
                _snackbarMessage.value = "No published questions found for this exam."
                return@launch
            }

            val sessionLang = ExamDomainHelpers.resolveAllowedExamLanguage(
                ExamLanguage.fromCode(submission.language),
                exam
            )

            _activeExamSession.value = ActiveExamSession(
                exam = exam,
                questions = questions,
                language = sessionLang,
                answers = submission.answers,
                remainingSeconds = remaining,
                startedAtMillis = submission.startedAtMillis
            )
            startCountdownTimer()
        }
    }

    private fun startCountdownTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                val session = _activeExamSession.value ?: break
                val liveSub = activeSubmissionState.value
                if (session.isSubmittedDone || session.isSubmitting) break
                if (liveSub != null && (liveSub.status == "submitted" || liveSub.status == "evaluated")) {
                    break
                }

                // Always derive remaining time from original wall-clock startedAtMillis
                val remaining = ExamDomainHelpers.computeRemainingSeconds(
                    startedAtMillis = session.startedAtMillis,
                    durationMinutes = session.exam.durationMinutes
                )
                if (liveSub != null && liveSub.status != "in_progress") {
                    // Locked — wait for Admin unlock without resetting timer
                    continue
                }

                _activeExamSession.value = session.copy(remainingSeconds = remaining)
                if (remaining == 0) {
                    submitActiveExam(autoSubmitted = true)
                    break
                }
            }
        }
    }

    fun selectAnswer(questionId: String, optionKey: String) {
        val session = _activeExamSession.value ?: return
        val liveSub = activeSubmissionState.value
        if (liveSub != null && liveSub.status != "in_progress") return
        val updated = session.answers.toMutableMap().apply { put(questionId, optionKey) }
        _activeExamSession.value = session.copy(answers = updated)

        val sId = syncRepo?.cloudUid?.value?.takeIf { it.isNotBlank() } ?: _activeStudentId.value
        val subId = "${session.exam.id}_$sId"
        viewModelScope.launch {
            repository.saveSubmissionAnswers(
                submissionId = subId,
                answers = updated,
                languageCode = session.language.code
            ).onFailure { err ->
                surfaceCloudFailure(err, "saveSubmissionAnswers")
            }
        }
    }

    fun switchActiveExamLanguage(lang: ExamLanguage) {
        val session = _activeExamSession.value ?: return
        if (!ExamDomainHelpers.isLanguageSwitchAllowed(session.exam)) {
            val forced = ExamDomainHelpers.resolveAllowedExamLanguage(lang, session.exam)
            _activeExamSession.value = session.copy(language = forced)
            return
        }
        _activeExamSession.value = session.copy(language = lang)
    }

    fun triggerAntiCheatViolation(violationType: String, studentName: String, semester: String) {
        val session = _activeExamSession.value ?: return
        if (session.isSubmittedDone || session.isSubmitting) return
        val settings = instituteSettings.value
        if (!settings.autoLockOnSwitch && !settings.antiCheatStrictMode) return
        val liveSub = activeSubmissionState.value
        if (liveSub != null && liveSub.status != "in_progress") return

        val sId = syncRepo?.cloudUid?.value?.takeIf { it.isNotBlank() } ?: _activeStudentId.value
        viewModelScope.launch {
            repository.recordViolationAndLock(
                exam = session.exam,
                studentId = sId,
                submissionId = "${session.exam.id}_$sId",
                studentName = studentName,
                semester = semester,
                violationType = violationType
            ).onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "recordViolationAndLock")
            }
        }
    }

    fun submitActiveExam(
        autoSubmitted: Boolean = false,
        studentNameFallback: String = "Student",
        semesterFallback: String = "Semester 1"
    ) {
        val session = _activeExamSession.value ?: return
        if (session.isSubmitting || session.isSubmittedDone) return
        timerJob?.cancel()
        _activeExamSession.value = session.copy(isSubmitting = true)

        val sId = syncRepo?.cloudUid?.value?.takeIf { it.isNotBlank() } ?: _activeStudentId.value
        viewModelScope.launch {
            val student = (studentProfile.value as? UiState.Success)?.data
            val sName = student?.fullName?.takeIf { it.isNotBlank() } ?: studentNameFallback
            val sSem = student?.semester?.takeIf { it.isNotBlank() } ?: semesterFallback

            val subId = "${session.exam.id}_$sId"
            val res = repository.submitExam(
                exam = session.exam,
                studentId = sId,
                submissionId = subId,
                answers = session.answers,
                languageCode = session.language.code,
                studentName = sName,
                semester = sSem
            )
            res.onSuccess { outcome ->
                _activeExamSession.value = session.copy(
                    isSubmitting = false,
                    isSubmittedDone = true,
                    isAwaitingEvaluation = !outcome.evaluated
                )
                _snackbarMessage.value = if (outcome.evaluated) {
                    if (autoSubmitted) {
                        "Time expired! Exam auto-submitted and evaluated."
                    } else {
                        "Exam submitted and evaluated!"
                    }
                } else {
                    if (autoSubmitted) {
                        "Time expired! Submitted - Awaiting Evaluation."
                    } else {
                        "Submitted - Awaiting Evaluation"
                    }
                }
            }.onFailure { err ->
                _activeExamSession.value = session.copy(isSubmitting = false)
                _snackbarMessage.value = surfaceCloudFailure(err, "submitActiveExam")
            }
        }
    }

    fun exitExamSession() {
        timerJob?.cancel()
        _activeExamSession.value = null
    }

    // --- ADMIN / TEACHER OPERATIONS (RBAC ENFORCED) ---

    fun evaluatePendingSubmissions() {
        if (!hasTeacherOrAdminAccess()) {
            _snackbarMessage.value = "Staff authorization required."
            return
        }
        viewModelScope.launch {
            val res = repository.evaluateAllPendingSubmissions()
            res.onSuccess { count ->
                _snackbarMessage.value = if (count > 0) {
                    "Evaluated $count submission(s) and updated Merit Ranks."
                } else {
                    "All submitted exams with available answer keys are already evaluated."
                }
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "evaluatePendingSubmissions")
            }
        }
    }

    fun resolveViolation(violation: ViolationRecord, action: String) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can resolve anti-cheat locks."
            return
        }
        viewModelScope.launch {
            val res = repository.resolveViolation(violation, action)
            res.onSuccess {
                val msg = when (action) {
                    "unlock" -> "Exam unlocked for ${violation.studentName} (remaining timer preserved)."
                    "submit" -> "Exam force-submitted for ${violation.studentName}."
                    "fail" -> "Marked ${violation.studentName} as Failed."
                    else -> "Violation updated."
                }
                _snackbarMessage.value = msg
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "resolveViolation($action)")
            }
        }
    }

    fun deleteViolation(violation: ViolationRecord) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can delete violation records."
            return
        }
        viewModelScope.launch {
            repository.deleteViolation(violation).onSuccess {
                _snackbarMessage.value = "Deleted violation record for ${violation.studentName}."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "deleteViolation")
            }
        }
    }

    fun clearViolationHistory() {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can clear violation history."
            return
        }
        viewModelScope.launch {
            repository.clearViolationHistory().onSuccess { clearedCount ->
                _snackbarMessage.value = if (clearedCount > 0) {
                    "Cleared $clearedCount violation record(s) and restored affected student statuses."
                } else {
                    "Violation history is already empty."
                }
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "clearViolationHistory")
            }
        }
    }

    fun overrideResultMarks(
        result: ExamResult,
        mode: String,
        amount: Double,
        reason: String,
        adminName: String
    ) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can override marks."
            return
        }
        viewModelScope.launch {
            val res = repository.overrideResultMarks(result, mode, amount, reason, adminName)
            res.onSuccess {
                _snackbarMessage.value = "Marks updated, logged, and Merit Ranks recalculated."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "overrideResultMarks")
            }
        }
    }

    fun generateAndSaveReport(
        reportType: String,
        title: String,
        examId: String,
        semester: String,
        results: List<ExamResult>
    ) {
        if (!hasTeacherOrAdminAccess()) {
            _snackbarMessage.value = "Staff authorization required."
            return
        }
        viewModelScope.launch {
            val count = results.size
            val avgPct = if (count > 0) results.map { it.percentage }.average() else 0.0
            val highest = results.maxOfOrNull { it.finalMarks } ?: 0.0
            val summary = buildString {
                append("$title | Participants: $count | Avg: ${String.format("%.1f", avgPct)}% | Top Score: $highest\n")
                results.take(25).forEach { r ->
                    append("#${r.rank} ${r.studentName} (${r.semester} • ${r.subject}): ${r.finalMarks}/${r.totalMarks} (${r.status.uppercase()})\n")
                }
            }
            val res = repository.createReport(
                reportType = reportType,
                title = title,
                examId = examId,
                semester = semester,
                summaryText = summary,
                totalParticipants = count,
                averagePercentage = avgPct,
                highestMarks = highest
            )
            res.onSuccess {
                _snackbarMessage.value = "Report archived to Reports registry."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "generateAndSaveReport")
            }
        }
    }

    fun assignUserRole(targetUser: UserProfile, newRole: UserRole, department: String) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can change user roles."
            return
        }
        viewModelScope.launch {
            val res = repository.assignUserRole(targetUser, newRole, department)
            res.onSuccess {
                _snackbarMessage.value = "${targetUser.displayName} is now ${newRole.label}."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "assignUserRole")
            }
        }
    }

    fun inviteAdminByEmail(email: String, fullName: String, onSuccess: () -> Unit = {}) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can add or invite Admins."
            return
        }
        viewModelScope.launch {
            val res = repository.inviteAdminByEmail(email, fullName)
            res.onSuccess {
                _snackbarMessage.value = "Admin access granted/invited for ${email.trim().lowercase()}."
                onSuccess()
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "inviteAdminByEmail")
            }
        }
    }

    fun removeAdminInvite(email: String) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can revoke Admin invites."
            return
        }
        viewModelScope.launch {
            repository.removeAdminInvite(email).onSuccess {
                _snackbarMessage.value = "Removed pending Admin invite for $email."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "removeAdminInvite")
            }
        }
    }

    fun updateSettings(settings: InstituteSettings) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can modify Institute Settings."
            return
        }
        viewModelScope.launch {
            val res = repository.saveSettings(settings)
            res.onSuccess {
                _snackbarMessage.value = "Institute settings saved permanently."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "updateSettings")
            }
        }
    }

    fun updateTeacherPasscode(
        currentPasscode: String?,
        newPasscode: String,
        onSuccess: () -> Unit = {}
    ) {
        if (!hasAdminAccess() && !_isTeacherUnlocked.value) {
            _snackbarMessage.value = "Authentication required."
            return
        }
        viewModelScope.launch {
            val res = repository.updateTeacherPasscode(
                newPasscode = newPasscode,
                currentPasscode = currentPasscode,
                authorizedByAdmin = hasAdminAccess()
            )
            res.onSuccess {
                _snackbarMessage.value = "Teacher portal passcode updated."
                onSuccess()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to update Teacher passcode."
            }
        }
    }

    fun updateAdminPasscode(
        currentPasscode: String,
        newPasscode: String,
        onSuccess: () -> Unit = {}
    ) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can change the Admin passcode."
            return
        }
        viewModelScope.launch {
            val res = repository.updateAdminPasscode(currentPasscode, newPasscode)
            res.onSuccess {
                _snackbarMessage.value = "Administrator passcode updated."
                onSuccess()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to update Admin passcode."
            }
        }
    }

    // --- CLOUD STORAGE VAULT ACTIONS ---

    fun uploadFileToCloudVault(
        uri: Uri,
        category: StorageCategory,
        fileName: String,
        mimeType: String
    ) {
        viewModelScope.launch {
            val res = repository.uploadCloudUri(uri, category, fileName, mimeType)
            res.onSuccess { record ->
                _snackbarMessage.value = if (record.syncedToCloud) {
                    "Uploaded to Cloud Storage: ${record.fileName}"
                } else {
                    "Saved to Vault (${record.fileName}) — sign in to sync to Cloud"
                }
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "uploadFileToCloudVault", CloudSyncErrorType.UPLOAD_FAILED)
            }
        }
    }

    fun uploadLocalFileToCloudVault(
        file: File,
        category: StorageCategory,
        mimeType: String
    ) {
        viewModelScope.launch {
            repository.uploadCloudFile(file, category, mimeType).onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "uploadLocalFileToCloudVault", CloudSyncErrorType.UPLOAD_FAILED)
            }
        }
    }

    fun deleteCloudFile(record: CloudFileRecord) {
        if (!hasAdminAccess()) {
            _snackbarMessage.value = "Only Administrators can delete stored vault files."
            return
        }
        viewModelScope.launch {
            val res = repository.deleteCloudFile(record)
            res.onSuccess {
                _snackbarMessage.value = "Deleted ${record.fileName} from Storage Vault."
            }.onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "deleteCloudFile", CloudSyncErrorType.UPLOAD_FAILED)
            }
        }
    }

    fun getCloudFilePreviewUri(
        record: CloudFileRecord,
        onReady: (Uri) -> Unit
    ) {
        viewModelScope.launch {
            val res = repository.getCloudFilePreviewUri(record)
            res.onSuccess(onReady).onFailure { err ->
                _snackbarMessage.value = surfaceCloudFailure(err, "getCloudFilePreviewUri", CloudSyncErrorType.UPLOAD_FAILED)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        cooldownTickerJob?.cancel()
        syncRepo?.stopSync()
        aiExtractor.close()
    }
}
