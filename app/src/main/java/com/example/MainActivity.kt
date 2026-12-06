package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ai.AiExamExtractor
import com.example.data.ai.DualTranslationCacheStore
import com.example.data.ai.RoomTranslationCacheStore
import com.example.data.firebase.FirebaseStorageRepository
import com.example.data.firebase.FirestoreSyncRepository
import com.example.data.firebase.configureAppCheck
import com.example.data.local.ExamDatabase
import com.example.data.model.ExamLanguage
import com.example.data.model.StorageCategory
import com.example.data.model.UiState
import com.example.data.model.UserRole
import com.example.data.repository.ExamRepository
import com.example.ui.components.CloudErrorBanner
import com.example.ui.screens.AdminAndTeacherHomeScreen
import com.example.ui.screens.ExamTakingScreen
import com.example.ui.screens.RolePortalScreen
import com.example.ui.screens.StudentDashboardScreen
import com.example.ui.screens.StudentRegistrationScreen
import com.example.ui.screens.TeacherExamBuilderScreen
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VidyasagarTheme
import com.example.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure App Check for Firebase AI Logic (Gemini OCR & bilingual translation)
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            VidyasagarTheme {
                VidyasagarApp()
            }
        }
    }
}

@Composable
private fun VidyasagarApp() {
    val context = LocalContext.current
    val viewModel: MainViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val database = ExamDatabase.getInstance(app)
                val dao = database.examDao()
                val syncRepo = FirestoreSyncRepository(app)
                val storageRepo = FirebaseStorageRepository(app, dao)
                val repo = ExamRepository(
                    database = database,
                    dao = dao,
                    cloudSync = syncRepo,
                    storageRepo = storageRepo
                )
                MainViewModel(
                    repository = repo,
                    aiExtractor = AiExamExtractor(
                        translationCache = DualTranslationCacheStore(
                            roomStore = RoomTranslationCacheStore(dao),
                            cloudSync = syncRepo
                        )
                    ),
                    syncRepo = syncRepo,
                    storageRepo = storageRepo,
                    dao = dao
                )
            }
        }
    )

    val activeRole by viewModel.activeRole.collectAsStateWithLifecycle()
    val pendingProtectedRole by viewModel.pendingProtectedRole.collectAsStateWithLifecycle()
    val passcodeError by viewModel.passcodeError.collectAsStateWithLifecycle()
    val cooldownSeconds by viewModel.cooldownSeconds.collectAsStateWithLifecycle()
    val activeStudentId by viewModel.activeStudentId.collectAsStateWithLifecycle()
    val userProfileState by viewModel.userProfile.collectAsStateWithLifecycle()
    val studentProfileState by viewModel.studentProfile.collectAsStateWithLifecycle()
    val settings by viewModel.instituteSettings.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val isCloudConnected by viewModel.isCloudConnected.collectAsStateWithLifecycle()
    val cloudEmail by viewModel.cloudEmail.collectAsStateWithLifecycle()
    val cloudRole by viewModel.cloudRole.collectAsStateWithLifecycle()
    val cloudError by viewModel.cloudError.collectAsStateWithLifecycle()
    val isSigningIn by viewModel.isSigningIn.collectAsStateWithLifecycle()

    val examsState by viewModel.examsState.collectAsStateWithLifecycle()
    val studentSubmissionsState by viewModel.studentSubmissionsState.collectAsStateWithLifecycle()
    val studentResultsState by viewModel.studentResultsState.collectAsStateWithLifecycle()
    val rankingsState by viewModel.publishedRankingsState.collectAsStateWithLifecycle()

    val allResultsState by viewModel.allResultsState.collectAsStateWithLifecycle()
    val allSubmissionsState by viewModel.allSubmissionsState.collectAsStateWithLifecycle()
    val violationsState by viewModel.violationsState.collectAsStateWithLifecycle()
    val reportsState by viewModel.reportsState.collectAsStateWithLifecycle()
    val allUsersState by viewModel.allUsersState.collectAsStateWithLifecycle()
    val allStudentsState by viewModel.allStudentsState.collectAsStateWithLifecycle()
    val allTeachersState by viewModel.allTeachersState.collectAsStateWithLifecycle()
    val cloudFilesState by viewModel.cloudFilesState.collectAsStateWithLifecycle()

    val activeExamSession by viewModel.activeExamSession.collectAsStateWithLifecycle()
    val activeSubmission by viewModel.activeSubmissionState.collectAsStateWithLifecycle()
    val builderSeed by viewModel.builderSeed.collectAsStateWithLifecycle()
    val ocrBitmaps by viewModel.ocrBitmaps.collectAsStateWithLifecycle()
    val ocrState by viewModel.ocrExtractionState.collectAsStateWithLifecycle()
    val ocrProgress by viewModel.ocrProgress.collectAsStateWithLifecycle()
    val autoTranslateBilingual by viewModel.autoTranslateBilingual.collectAsStateWithLifecycle()
    val isTranslating by viewModel.isTranslating.collectAsStateWithLifecycle()
    val questionBankState by viewModel.questionBankState.collectAsStateWithLifecycle()
    val isPolishingWithAi by viewModel.isPolishingWithAi.collectAsStateWithLifecycle()
    val ocrDiagnostics by viewModel.ocrDiagnostics.collectAsStateWithLifecycle()
    val translationDiagnostics by viewModel.translationDiagnostics.collectAsStateWithLifecycle()
    val storageDiagnostics by viewModel.storageDiagnostics.collectAsStateWithLifecycle()
    val activePhotoUrl by viewModel.activePhotoUrl.collectAsStateWithLifecycle()
    val isUploadingPhoto by viewModel.isUploadingPhoto.collectAsStateWithLifecycle()
    val adminInvites by viewModel.adminInvitesState.collectAsStateWithLifecycle()

    var editingStudentProfile by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val exams = (examsState as? UiState.Success)?.data.orEmpty()
    val allStudents = (allStudentsState as? UiState.Success)?.data.orEmpty()
    val studentProfile = (studentProfileState as? UiState.Success)?.data
    val userProfile = (userProfileState as? UiState.Success)?.data
    val prefLang = ExamLanguage.fromCode(
        userProfile?.preferredLanguage?.ifBlank { settings.preferredLanguage } ?: settings.preferredLanguage
    )

    Scaffold(
        containerColor = ObsidianBlack,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                activeExamSession != null -> {
                    val sName = studentProfile?.fullName?.takeIf { it.isNotBlank() } ?: "Student"
                    val sSem = studentProfile?.semester?.takeIf { it.isNotBlank() } ?: "Semester 1"
                    val liveActiveResult = (studentResultsState as? UiState.Success)?.data
                        ?.firstOrNull { it.examId == activeExamSession?.exam?.id }
                    ExamTakingScreen(
                        session = activeExamSession!!,
                        liveSubmission = activeSubmission,
                        studentName = sName,
                        semester = sSem,
                        antiCheatEnabled = settings.antiCheatStrictMode || settings.autoLockOnSwitch,
                        antiCheatStrictMode = settings.antiCheatStrictMode,
                        onSelectAnswer = { qId, opt -> viewModel.selectAnswer(qId, opt) },
                        onSwitchLanguage = { lang -> viewModel.switchActiveExamLanguage(lang) },
                        onViolationDetected = { type ->
                            viewModel.triggerAntiCheatViolation(type, sName, sSem)
                        },
                        onSubmitExam = {
                            viewModel.submitActiveExam(
                                autoSubmitted = false,
                                studentNameFallback = sName,
                                semesterFallback = sSem
                            )
                        },
                        onExitAfterDone = { viewModel.exitExamSession() },
                        liveResult = liveActiveResult
                    )
                }

            builderSeed != null -> {
                val teacherName = if (activeRole == UserRole.ADMIN) "Administrator" else "Faculty"
                TeacherExamBuilderScreen(
                    seed = builderSeed!!,
                    teacherName = teacherName,
                    settings = settings,
                    ocrBitmaps = ocrBitmaps,
                    ocrState = ocrState,
                    ocrProgress = ocrProgress,
                    autoTranslateBilingual = autoTranslateBilingual,
                    onToggleAutoTranslate = { enabled -> viewModel.setAutoTranslateBilingual(enabled) },
                    isTranslating = isTranslating,
                    questionBankItems = (questionBankState as? UiState.Success)?.data.orEmpty(),
                    isPolishingWithAi = isPolishingWithAi,
                    onPickPdf = { uri, denseMode, append ->
                        viewModel.processPdfForExam(
                            context, uri,
                            denseMode = denseMode,
                            append = append,
                            autoTranslateBilingual = autoTranslateBilingual
                        )
                    },
                    onPickImages = { uris, denseMode, append ->
                        viewModel.processImagesForExam(
                            context, uris,
                            denseMode = denseMode,
                            append = append,
                            autoTranslateBilingual = autoTranslateBilingual
                        )
                    },
                    onPickPdfWithMode = { uri, denseMode, append, subjectMode ->
                        viewModel.processPdfForExam(
                            context, uri,
                            denseMode = denseMode,
                            append = append,
                            autoTranslateBilingual = autoTranslateBilingual,
                            subjectMode = subjectMode
                        )
                    },
                    onPickImagesWithMode = { uris, denseMode, append, subjectMode ->
                        viewModel.processImagesForExam(
                            context, uris,
                            denseMode = denseMode,
                            append = append,
                            autoTranslateBilingual = autoTranslateBilingual,
                            subjectMode = subjectMode
                        )
                    },
                    onPickCameraImagesWithMode = { uris, denseMode, append, subjectMode ->
                        viewModel.processImagesForExam(
                            context, uris,
                            denseMode = denseMode,
                            append = append,
                            autoTranslateBilingual = autoTranslateBilingual,
                            storageCategory = StorageCategory.CAMERA_CAPTURE,
                            subjectMode = subjectMode
                        )
                    },
                    onCancelOcr = { viewModel.cancelOcrExtraction() },
                    onPolishWithAi = { list, rawText, cb -> viewModel.polishDraftsWithAi(list, rawText, cb) },
                    onSaveToQuestionBank = { list, subj, sem, setName ->
                        viewModel.saveQuestionsToBank(list, subj, sem, setName)
                    },
                    onDeleteBankItem = { itemId -> viewModel.deleteQuestionBankItem(itemId) },
                    onDeleteBankSet = { setName -> viewModel.deleteQuestionBankSet(setName) },
                    onTranslateDraft = { draft, cb -> viewModel.translateQuestionDraft(draft, cb) },
                    onTranslateAllDrafts = { list, cb -> viewModel.translateAllDrafts(list, cb) },
                    onTranslateDraftWithMode = { draft, mode, cb ->
                        viewModel.translateQuestionDraft(draft, subjectMode = mode, onTranslated = cb)
                    },
                    onTranslateAllDraftsWithMode = { list, mode, cb ->
                        viewModel.translateAllDrafts(list, subjectMode = mode, onTranslated = cb)
                    },
                    onSaveExam = { existingId, tEn, tBn, subj, sem, dt, dur, pass, en, bn, pub, drafts, tName ->
                        viewModel.saveExam(
                            existingId, tEn, tBn, subj, sem, dt, dur, pass, en, bn, pub, drafts, tName
                        ) {}
                    },
                    translationDiagnostics = translationDiagnostics,
                    onTranslateHeaderAndDrafts = { tEn, _, iEn, _, list, mode, onDone ->
                        viewModel.translateAllDrafts(
                            drafts = list,
                            onTranslated = {},
                            subjectMode = mode,
                            titleEn = tEn,
                            instructionsEn = iEn,
                            onHeaderTranslated = onDone
                        )
                    },
                    onSaveExamWithInstructions = { existingId, tEn, tBn, subj, sem, dt, dur, pass, en, bn, pub, drafts, tName, iEn, iBn ->
                        viewModel.saveExam(
                            existingId, tEn, tBn, subj, sem, dt, dur, pass, en, bn, pub, drafts, tName, iEn, iBn
                        ) {}
                    },
                    onCreateSampleJavaExam = { viewModel.launchSampleJavaExamVerification() },
                    onBack = { viewModel.closeExamBuilder() }
                )
            }

            activeRole == null -> {
                RolePortalScreen(
                    settings = settings,
                    examCount = exams.size,
                    studentCount = allStudents.size,
                    isCloudConnected = isCloudConnected,
                    cloudEmail = cloudEmail,
                    cloudRole = cloudRole,
                    isSigningIn = isSigningIn,
                    userPhotoUrl = activePhotoUrl,
                    userDisplayName = studentProfile?.fullName?.ifBlank { userProfile?.displayName ?: "" }
                        ?: userProfile?.displayName.orEmpty(),
                    isUploadingPhoto = isUploadingPhoto,
                    onUploadProfilePhoto = { uri -> viewModel.uploadProfilePicture(uri) },
                    onGoogleSignIn = { viewModel.signInWithGoogle(context) },
                    onGoogleSignOut = { viewModel.signOutGoogle(context) },
                    onSelectRole = { role -> viewModel.selectRole(role) }
                )
            }

            activeRole == UserRole.STUDENT -> {
                if (studentProfile == null || editingStudentProfile) {
                    StudentRegistrationScreen(
                        initialName = studentProfile?.fullName.orEmpty(),
                        initialSemester = studentProfile?.semester ?: "Class X",
                        initialRoll = studentProfile?.rollNumber.orEmpty(),
                        initialLanguage = prefLang,
                        existingStudents = if (isCloudConnected) listOfNotNull(studentProfile) else allStudents,
                        activeStudentId = activeStudentId,
                        onSelectExistingStudent = { chosenId ->
                            viewModel.switchActiveStudent(chosenId)
                            editingStudentProfile = false
                        },
                        onSave = { name, sem, roll, lang, asNew ->
                            viewModel.saveStudentRegistration(name, sem, roll, lang, asNew)
                            editingStudentProfile = false
                        },
                        onSwitchRole = {
                            editingStudentProfile = false
                            viewModel.selectRole(null)
                        },
                        isCloudConnected = isCloudConnected,
                        initialPhotoUrl = studentProfile?.photoUrl?.ifBlank { activePhotoUrl } ?: activePhotoUrl,
                        isUploadingPhoto = isUploadingPhoto,
                        onUploadPhoto = { uri -> viewModel.uploadProfilePicture(uri) }
                    )
                } else {
                    StudentDashboardScreen(
                        student = studentProfile.copy(
                            photoUrl = studentProfile.photoUrl.ifBlank { activePhotoUrl }
                        ),
                        preferredLanguage = prefLang,
                        examsState = examsState,
                        submissionsState = studentSubmissionsState,
                        resultsState = studentResultsState,
                        rankingsState = rankingsState,
                        onStartExam = { exam, lang ->
                            viewModel.startExamSession(
                                exam = exam,
                                studentName = studentProfile.fullName,
                                semester = studentProfile.semester,
                                chosenLanguage = lang
                            )
                        },
                        onEditRegistration = { editingStudentProfile = true },
                        onSwitchRole = { viewModel.selectRole(null) },
                        isCloudConnected = isCloudConnected,
                        isUploadingPhoto = isUploadingPhoto,
                        onUploadPhoto = { uri -> viewModel.uploadProfilePicture(uri) }
                    )
                }
            }

            else -> {
                val currentRole = activeRole ?: UserRole.TEACHER
                AdminAndTeacherHomeScreen(
                    role = currentRole,
                    settings = settings,
                    examsState = examsState,
                    allResultsState = allResultsState,
                    allSubmissionsState = allSubmissionsState,
                    violationsState = violationsState,
                    reportsState = reportsState,
                    allUsersState = allUsersState,
                    allStudentsState = allStudentsState,
                    allTeachersState = allTeachersState,
                    cloudFilesState = cloudFilesState,
                    autoTranslateBilingual = autoTranslateBilingual,
                    onToggleAutoTranslate = { enabled -> viewModel.setAutoTranslateBilingual(enabled) },
                    onOpenNewExam = { mode -> viewModel.openNewExamBuilder(mode) },
                    onDropQuestionPaper = { imageUris, pdfUri ->
                        viewModel.openBuilderWithDroppedFiles(context, imageUris, pdfUri)
                    },
                    onEditExam = { exam -> viewModel.openEditExamBuilder(exam, currentRole) },
                    onUpdateExamStatus = { id, status -> viewModel.updateExamStatus(id, status) },
                    onDeleteExam = { id -> viewModel.deleteExam(id) },
                    onEvaluatePending = { viewModel.evaluatePendingSubmissions() },
                    onResolveViolation = { viol, action -> viewModel.resolveViolation(viol, action) },
                    onOverrideMarks = { res, mode, amt, reason ->
                        viewModel.overrideResultMarks(res, mode, amt, reason, currentRole.label)
                    },
                    onSaveReport = { type, title, examId, sem, list ->
                        viewModel.generateAndSaveReport(type, title, examId, sem, list)
                    },
                    onSaveSettings = { updated -> viewModel.updateSettings(updated) },
                    onUpdateTeacherPasscode = { curr, next, onDone ->
                        viewModel.updateTeacherPasscode(curr, next, onDone)
                    },
                    onUpdateAdminPasscode = { curr, next, onDone ->
                        viewModel.updateAdminPasscode(curr, next, onDone)
                    },
                    onUploadVaultUri = { uri, category, fileName, mimeType ->
                        viewModel.uploadFileToCloudVault(uri, category, fileName, mimeType)
                    },
                    onDeleteCloudFile = { record -> viewModel.deleteCloudFile(record) },
                    onPreviewCloudFile = { record ->
                        viewModel.getCloudFilePreviewUri(record) { previewUri ->
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(previewUri, record.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, "Open ${record.fileName}"))
                            }.onFailure {
                                viewModel.showMessage("No app available to open ${record.fileName}.")
                            }
                        }
                    },
                    onArchiveExportedFile = { file, category, mimeType ->
                        viewModel.uploadLocalFileToCloudVault(file, category, mimeType)
                    },
                    onAssignUserRole = { target, newRole, dept ->
                        viewModel.assignUserRole(target, newRole, dept)
                    },
                    onSwitchToStudentMode = { viewModel.selectRole(UserRole.STUDENT) },
                    onOpenRolePortal = { viewModel.selectRole(null) },
                    onNotify = { msg -> viewModel.showMessage(msg) },
                    ocrDiagnostics = ocrDiagnostics,
                    onRunOcrSelfTest = { viewModel.runOcrDiagnosticSelfTest() },
                    storageDiagnostics = storageDiagnostics,
                    onRunStorageDiagnostic = { viewModel.runStorageDiagnostic() },
                    onDeleteViolation = { viol -> viewModel.deleteViolation(viol) },
                    onClearViolationHistory = { viewModel.clearViolationHistory() },
                    activePhotoUrl = activePhotoUrl,
                    isUploadingPhoto = isUploadingPhoto,
                    onUploadPhoto = { uri -> viewModel.uploadProfilePicture(uri) },
                    adminInvites = adminInvites,
                    onInviteAdmin = { email, fullName, onDone ->
                        viewModel.inviteAdminByEmail(email, fullName, onDone)
                    },
                    onRemoveAdminInvite = { email -> viewModel.removeAdminInvite(email) }
                )
            }
        }
            cloudError?.let { event ->
                CloudErrorBanner(
                    event = event,
                    onDismiss = { viewModel.dismissCloudError() },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }

    pendingProtectedRole?.let { targetRole ->
        StaffPasscodeDialog(
            targetRole = targetRole,
            errorMessage = passcodeError,
            cooldownSeconds = cooldownSeconds,
            onInputChange = { viewModel.clearPasscodeError() },
            onDismiss = { viewModel.dismissPasscodePrompt() },
            onSubmit = { passcode -> viewModel.submitRolePasscode(passcode) }
        )
    }
}

@Composable
private fun StaffPasscodeDialog(
    targetRole: UserRole,
    errorMessage: String?,
    cooldownSeconds: Int = 0,
    onInputChange: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var passcode by remember(targetRole) { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val subtitleRes = if (targetRole == UserRole.ADMIN) {
        R.string.admin_passcode_subtitle
    } else {
        R.string.teacher_passcode_subtitle
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianCard,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Protected Portal",
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Unlock ${targetRole.label}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(subtitleRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = passcode,
                    onValueChange = {
                        passcode = it
                        onInputChange()
                    },
                    label = { Text("${targetRole.label} Passcode") },
                    singleLine = true,
                    enabled = cooldownSeconds <= 0,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (cooldownSeconds <= 0) onSubmit(passcode) }
                    ),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (visible) "Hide passcode" else "Show passcode",
                                tint = SkyBlueBright
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SkyBluePrimary,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedLabelColor = SkyBlueBright
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyUp && event.key == Key.Enter && cooldownSeconds <= 0) {
                                onSubmit(passcode)
                                true
                            } else false
                        }
                        .testTag("staff_passcode_input")
                )
                if (cooldownSeconds > 0) {
                    Text(
                        text = "Rate-limit cooldown active: retry in ${cooldownSeconds}s",
                        color = AmberWarn,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("staff_passcode_cooldown")
                    )
                }
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = RoseAlert,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("staff_passcode_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(passcode) },
                enabled = cooldownSeconds <= 0,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SkyBluePrimary,
                    contentColor = ObsidianBlack
                ),
                modifier = Modifier.testTag("staff_passcode_unlock_button")
            ) {
                Text(
                    text = if (cooldownSeconds > 0) "Locked (${cooldownSeconds}s)" else "Unlock",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("staff_passcode_cancel_button")
            ) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
