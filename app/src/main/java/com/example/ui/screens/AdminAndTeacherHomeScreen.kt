package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminInvite
import com.example.data.model.CloudFileRecord
import com.example.data.model.Exam
import com.example.data.model.ExamReport
import com.example.data.model.ExamResult
import com.example.data.model.InstituteSettings
import com.example.data.model.StorageCategory
import com.example.data.model.StorageDiagnosticReport
import com.example.data.model.StudentProfile
import com.example.data.model.Submission
import com.example.data.model.TeacherProfile
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.ViolationRecord
import com.example.data.model.displayTitle
import com.example.data.model.subjectLanguageMode
import com.example.ui.components.AdaptiveDashboardShell
import com.example.ui.components.DashboardNavItem
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.components.UserAvatar
import com.example.ui.components.statusColorsFor
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.OcrDiagnosticsState
import java.io.File

@Composable
fun AdminAndTeacherHomeScreen(
    role: UserRole,
    settings: InstituteSettings,
    examsState: UiState<List<Exam>>,
    allResultsState: UiState<List<ExamResult>>,
    allSubmissionsState: UiState<List<Submission>>,
    violationsState: UiState<List<ViolationRecord>>,
    reportsState: UiState<List<ExamReport>>,
    allUsersState: UiState<List<UserProfile>>,
    allStudentsState: UiState<List<StudentProfile>>,
    allTeachersState: UiState<List<TeacherProfile>>,
    cloudFilesState: UiState<List<CloudFileRecord>> = UiState.Success(emptyList()),
    autoTranslateBilingual: Boolean = true,
    onToggleAutoTranslate: (Boolean) -> Unit = {},
    onOpenNewExam: (String) -> Unit,
    onDropQuestionPaper: (List<Uri>, Uri?) -> Unit = { _, _ -> },
    onEditExam: (Exam) -> Unit,
    onUpdateExamStatus: (String, String) -> Unit,
    onDeleteExam: (String) -> Unit,
    onEvaluatePending: () -> Unit,
    onResolveViolation: (ViolationRecord, String) -> Unit,
    onOverrideMarks: (ExamResult, String, Double, String) -> Unit,
    onSaveReport: (String, String, String, String, List<ExamResult>) -> Unit,
    onSaveSettings: (InstituteSettings) -> Unit,
    onUpdatePasscode: (String, String, () -> Unit) -> Unit = { _, _, _ -> },
    onUpdateTeacherPasscode: (String?, String, () -> Unit) -> Unit = { _, _, _ -> },
    onUpdateAdminPasscode: (String, String, () -> Unit) -> Unit = { _, _, _ -> },
    onUploadVaultUri: (Uri, StorageCategory, String, String) -> Unit = { _, _, _, _ -> },
    onDeleteCloudFile: (CloudFileRecord) -> Unit = {},
    onPreviewCloudFile: (CloudFileRecord) -> Unit = {},
    onArchiveExportedFile: (File, StorageCategory, String) -> Unit = { _, _, _ -> },
    onAssignUserRole: (UserProfile, UserRole, String) -> Unit,
    onSwitchToStudentMode: () -> Unit,
    onOpenRolePortal: () -> Unit,
    onNotify: (String) -> Unit,
    ocrDiagnostics: OcrDiagnosticsState = OcrDiagnosticsState(),
    onRunOcrSelfTest: () -> Unit = {},
    storageDiagnostics: StorageDiagnosticReport = StorageDiagnosticReport(),
    onRunStorageDiagnostic: () -> Unit = {},
    onDeleteViolation: (ViolationRecord) -> Unit = {},
    onClearViolationHistory: () -> Unit = {},
    activePhotoUrl: String = "",
    isUploadingPhoto: Boolean = false,
    onUploadPhoto: (Uri) -> Unit = {},
    adminInvites: List<AdminInvite> = emptyList(),
    onInviteAdmin: (email: String, fullName: String, onSuccess: () -> Unit) -> Unit = { _, _, _ -> },
    onRemoveAdminInvite: (email: String) -> Unit = {}
) {
    BackHandler { onOpenRolePortal() }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadPhoto(uri)
        }
    }

    var selectedSection by remember(role) { mutableStateOf("dashboard") }
    var selectedReportType by remember { mutableStateOf("ranking") }
    var reportSemester by remember { mutableStateOf("All") }
    var reportExamId by remember { mutableStateOf("") }
    var reportStudentId by remember { mutableStateOf("") }
    var reportSubject by remember { mutableStateOf("") }

    var rankingMode by remember { mutableStateOf("exam") }
    var rankingSemester by remember { mutableStateOf("All") }
    var rankingExamId by remember { mutableStateOf("All") }
    var rankingSubject by remember { mutableStateOf("All") }

    var selectedClassFilter by remember { mutableStateOf("All") }
    var selectedStudentProfile by remember { mutableStateOf<StudentProfile?>(null) }

    var overrideTarget by remember { mutableStateOf<ExamResult?>(null) }
    var examToDelete by remember { mutableStateOf<Exam?>(null) }

    val exams = (examsState as? UiState.Success)?.data.orEmpty()
    val results = (allResultsState as? UiState.Success)?.data.orEmpty()
    val submissions = (allSubmissionsState as? UiState.Success)?.data.orEmpty()
    val violations = (violationsState as? UiState.Success)?.data.orEmpty()
    val reports = (reportsState as? UiState.Success)?.data.orEmpty()
    val users = (allUsersState as? UiState.Success)?.data.orEmpty()
    val students = (allStudentsState as? UiState.Success)?.data.orEmpty()
    val teachers = (allTeachersState as? UiState.Success)?.data.orEmpty()
    val cloudFiles = (cloudFilesState as? UiState.Success)?.data.orEmpty()

    val navItems = buildList {
        add(DashboardNavItem("dashboard", "Dashboard", Icons.Filled.Dashboard))
        add(DashboardNavItem("exams", "Manage Exams", Icons.AutoMirrored.Filled.Assignment))
        add(DashboardNavItem("create_exam", "Create Exam", Icons.Filled.NoteAdd, isAction = true))
        add(DashboardNavItem("results", "Results", Icons.Filled.BarChart))
        add(DashboardNavItem("rankings", "Rankings", Icons.Filled.EmojiEvents))
        add(DashboardNavItem("monitor", "Monitor", Icons.Filled.Monitor))
        add(DashboardNavItem("students", "Students", Icons.Filled.People))
        if (role == UserRole.ADMIN) {
            add(DashboardNavItem("settings", "Settings", Icons.Filled.Settings))
        }
    }

    val pageTitle = navItems.firstOrNull { it.key == selectedSection }?.label ?: "Dashboard"

    AdaptiveDashboardShell(
        instituteName = settings.instituteName,
        pageTitle = pageTitle,
        roleTitle = role.label,
        roleSubtitle = if (role == UserRole.ADMIN) "Administrator" else "Faculty Examiner",
        navItems = navItems,
        selectedKey = selectedSection,
        bottomNavKeys = listOf("dashboard", "exams", "results", "monitor"),
        onSelectItem = { item ->
            if (item.key == "create_exam") {
                onOpenNewExam("manual")
            } else {
                selectedSection = item.key
            }
        },
        onSwitchRole = onOpenRolePortal,
        logoutLabel = "Logout",
        roleIcon = Icons.Filled.Shield,
        topBarActions = {
            UserAvatar(
                photoUrl = activePhotoUrl,
                displayName = role.label,
                size = 40.dp,
                isUploading = isUploadingPhoto,
                editable = true,
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.testTag("staff_topbar_avatar")
            )
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onSwitchToStudentMode) {
                Icon(
                    imageVector = Icons.Filled.School,
                    contentDescription = "Student View",
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Student", color = SkyBlueBright)
            }
            TextButton(onClick = onOpenRolePortal) {
                Icon(
                    imageVector = Icons.Filled.SwapHoriz,
                    contentDescription = "Sections",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Sections", color = TextSecondary)
            }
        },
        floatingActionButton = {
            if (selectedSection == "dashboard" || selectedSection == "exams") {
                FloatingActionButton(
                    onClick = { onOpenNewExam("manual") },
                    containerColor = SkyBluePrimary,
                    contentColor = ObsidianBlack,
                    modifier = Modifier.testTag("create_exam_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Create Exam")
                }
            }
        }
    ) { isWideLaptop, screenWidthDp ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 1220.dp)
                .padding(horizontal = if (isWideLaptop) 28.dp else 16.dp, vertical = 18.dp)
                .testTag("admin_dashboard_list"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (selectedSection) {
                "dashboard" -> adminDashboardOverviewContent(
                    screenWidthDp = screenWidthDp,
                    exams = exams,
                    students = students,
                    submissions = submissions,
                    results = results,
                    violations = violations,
                    autoTranslateBilingual = autoTranslateBilingual,
                    onToggleAutoTranslate = onToggleAutoTranslate,
                    onEvaluatePending = onEvaluatePending,
                    onOpenNewExam = onOpenNewExam,
                    onDropQuestionPaper = onDropQuestionPaper,
                    onNotify = onNotify,
                    onNavigateSection = { selectedSection = it },
                    ocrDiagnostics = ocrDiagnostics,
                    onRunOcrSelfTest = onRunOcrSelfTest,
                    storageDiagnostics = storageDiagnostics,
                    onRunStorageDiagnostic = onRunStorageDiagnostic
                )
                "exams" -> {
                    item {
                        SectionHeader(
                            title = "Manage Examinations (${exams.size})",
                            subtitle = if (role == UserRole.ADMIN) {
                                "Edit, publish, lock/unlock, or delete exams"
                            } else {
                                "Edit, publish, or lock/unlock exams"
                            },
                            trailing = {
                                Button(
                                    onClick = { onOpenNewExam("manual") },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SkyBluePrimary,
                                        contentColor = ObsidianBlack
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("+ Create", fontWeight = FontWeight.Bold)
                                }
                            }
                        )
                    }
                    if (exams.isEmpty()) {
                        item { EmptyExamsCard("Create your first bilingual exam using Manual, PDF, or Camera OCR.") }
                    } else {
                        items(exams, key = { it.id }) { exam ->
                            val (color, container) = statusColorsFor(exam.status)
                            ObsidianCardContainer {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        val primaryTitle = exam.displayTitle()
                                        Text(primaryTitle, style = MaterialTheme.typography.titleMedium)
                                        if (exam.titleBn.isNotBlank() && exam.titleBn != primaryTitle) {
                                            Text(exam.titleBn, style = MaterialTheme.typography.bodySmall, color = SkyBlueBright)
                                        }
                                    }
                                    StatusBadge(exam.status, color, container)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "${exam.subject} • ${exam.subjectLanguageMode().label} • ${exam.semester} • ${exam.examDate}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Text(
                                    "${exam.questionCount} Qs • ${exam.totalMarks} Marks • ${exam.durationMinutes} min",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onEditExam(exam) },
                                        border = BorderStroke(1.dp, ObsidianBorder),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Edit", modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Edit")
                                    }

                                    if (exam.status == "draft") {
                                        Button(
                                            onClick = { onUpdateExamStatus(exam.id, "published") },
                                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPass, contentColor = ObsidianBlack),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.Publish, contentDescription = "Publish", modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Publish", fontWeight = FontWeight.Bold)
                                        }
                                    } else if (exam.status == "published") {
                                        OutlinedButton(
                                            onClick = { onUpdateExamStatus(exam.id, "locked") },
                                            border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.6f)),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.Lock, contentDescription = "Lock", modifier = Modifier.size(15.dp), tint = AmberWarn)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Lock", color = AmberWarn)
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { onUpdateExamStatus(exam.id, "published") },
                                            border = BorderStroke(1.dp, EmeraldPass.copy(alpha = 0.6f)),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.LockOpen, contentDescription = "Unlock", modifier = Modifier.size(15.dp), tint = EmeraldPass)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Unlock", color = EmeraldPass)
                                        }
                                    }

                                    if (role == UserRole.ADMIN) {
                                        IconButton(onClick = { examToDelete = exam }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Delete Exam", tint = RoseAlert)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                "results" -> adminResultsAndReportsContent(
                    role = role,
                    results = results,
                    reports = reports,
                    passPercentage = settings.passPercentage,
                    selectedReportType = selectedReportType,
                    onSelectReportType = { selectedReportType = it },
                    onEvaluatePending = onEvaluatePending,
                    onRequestOverride = { overrideTarget = it },
                    onSaveReport = onSaveReport,
                    onNotify = onNotify,
                    exams = exams,
                    students = students,
                    selectedSemester = reportSemester,
                    onSelectSemester = { reportSemester = it },
                    selectedExamId = reportExamId,
                    onSelectExamId = { reportExamId = it },
                    selectedStudentId = reportStudentId,
                    onSelectStudentId = { reportStudentId = it },
                    selectedSubject = reportSubject,
                    onSelectSubject = { reportSubject = it },
                    onArchiveExportedFile = onArchiveExportedFile
                )
                "rankings" -> adminRankingsTabContent(
                    results = results,
                    onNotify = onNotify,
                    exams = exams,
                    rankingMode = rankingMode,
                    onSelectRankingMode = { rankingMode = it },
                    selectedSemester = rankingSemester,
                    onSelectSemester = { rankingSemester = it },
                    selectedExamId = rankingExamId,
                    onSelectExamId = { rankingExamId = it },
                    selectedSubject = rankingSubject,
                    onSelectSubject = { rankingSubject = it }
                )
                "monitor" -> adminMonitoringTabContent(
                    role = role,
                    violations = violations,
                    submissions = submissions,
                    students = students,
                    onResolveViolation = onResolveViolation,
                    onDeleteViolation = onDeleteViolation,
                    onClearViolationHistory = onClearViolationHistory
                )
                "students" -> adminStudentsTabContent(
                    students = students,
                    submissions = submissions,
                    results = results,
                    selectedClassFilter = selectedClassFilter,
                    onSelectClassFilter = { selectedClassFilter = it },
                    onSelectStudent = { selectedStudentProfile = it }
                )
                "settings" -> if (role == UserRole.ADMIN) {
                    adminSettingsTabContent(
                        settings = settings,
                        users = users,
                        teachers = teachers,
                        students = students,
                        onSaveSettings = onSaveSettings,
                        onUpdateTeacherPasscode = { current, next, onDone ->
                            onUpdateTeacherPasscode(current, next, onDone)
                        },
                        onUpdateAdminPasscode = { current, next, onDone ->
                            onUpdateAdminPasscode(current, next, onDone)
                            onUpdatePasscode(current, next, onDone)
                        },
                        cloudFiles = cloudFiles,
                        onUploadVaultUri = onUploadVaultUri,
                        onDeleteCloudFile = onDeleteCloudFile,
                        onPreviewCloudFile = onPreviewCloudFile,
                        onAssignRole = onAssignUserRole,
                        adminInvites = adminInvites,
                        onInviteAdmin = onInviteAdmin,
                        onRemoveAdminInvite = onRemoveAdminInvite
                    )
                }
            }
        }
    }

    selectedStudentProfile?.let { chosenStudent ->
        val studentAttempts = submissions.count { it.studentId == chosenStudent.id || it.studentId == chosenStudent.userId }
        val studentRes = results.filter { it.studentId == chosenStudent.id || it.studentId == chosenStudent.userId }
        StudentProfileDetailDialog(
            student = chosenStudent,
            attemptCount = studentAttempts,
            results = studentRes,
            onDismiss = { selectedStudentProfile = null }
        )
    }

    overrideTarget?.let { target ->
        MarksOverrideDialog(
            result = target,
            onDismiss = { overrideTarget = null },
            onConfirm = { mode, amt, reason ->
                onOverrideMarks(target, mode, amt, reason)
                overrideTarget = null
            }
        )
    }

    examToDelete?.let { exam ->
        AlertDialog(
            onDismissRequest = { examToDelete = null },
            containerColor = ObsidianCard,
            title = { Text("Delete Examination?") },
            text = { Text("Delete \"${exam.titleEn}\" along with its questions and answer key?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteExam(exam.id)
                        examToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseAlert)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { examToDelete = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
