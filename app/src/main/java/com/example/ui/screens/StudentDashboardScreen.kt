package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import com.example.R
import com.example.data.model.Exam
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.ExamLanguage
import com.example.data.model.ExamResult
import com.example.data.model.StudentProfile
import com.example.data.model.SubjectLanguageMode
import com.example.data.model.Submission
import com.example.data.model.UiState
import com.example.data.model.displayInstructions
import com.example.data.model.displayTitle
import com.example.data.model.subjectLanguageMode
import com.example.ui.components.AdaptiveDashboardShell
import com.example.ui.components.DashboardKpiCard
import com.example.ui.components.DashboardNavItem
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.components.StudentPerformanceChartCard
import com.example.ui.components.UserAvatar
import com.example.ui.components.statusColorsFor
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TealAccent
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletAccent
import com.example.utils.ReportExportHelper
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun StudentDashboardScreen(
    student: StudentProfile,
    preferredLanguage: ExamLanguage,
    examsState: UiState<List<Exam>>,
    submissionsState: UiState<List<Submission>>,
    resultsState: UiState<List<ExamResult>>,
    rankingsState: UiState<List<ExamResult>>,
    onStartExam: (Exam, ExamLanguage) -> Unit,
    onEditRegistration: () -> Unit,
    onSwitchRole: () -> Unit,
    isCloudConnected: Boolean = true,
    isUploadingPhoto: Boolean = false,
    onUploadPhoto: (Uri) -> Unit = {}
) {
    BackHandler { onSwitchRole() }

    val context = LocalContext.current
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadPhoto(uri)
        }
    }
    var selectedSection by remember { mutableStateOf("exams") }
    var showAllSemesters by remember { mutableStateOf(false) }
    var examForLanguagePick by remember { mutableStateOf<Exam?>(null) }
    var chosenLangForExam by remember(preferredLanguage) { mutableStateOf(preferredLanguage) }

    val navItems = listOf(
        DashboardNavItem("exams", "Dashboard", Icons.Filled.Dashboard),
        DashboardNavItem("history", "Exam History", Icons.Filled.History),
        DashboardNavItem("results", "My Results", Icons.Filled.BarChart),
        DashboardNavItem("rankings", "Rankings", Icons.Filled.EmojiEvents)
    )

    val allExams = (examsState as? UiState.Success)?.data.orEmpty()
    val semesterExams = remember(allExams, student.semester) {
        ExamDomainHelpers.filterExamsBySemester(allExams, student.semester)
    }
    val displayedAvailableExams = remember(allExams, semesterExams, showAllSemesters) {
        if (showAllSemesters) allExams else semesterExams
    }
    val submissions = (submissionsState as? UiState.Success)?.data.orEmpty()
    val myResults = (resultsState as? UiState.Success)?.data.orEmpty()
    val rankings = (rankingsState as? UiState.Success)?.data.orEmpty()

    var rankingGroupMode by remember { mutableStateOf("exam") } // "exam" | "subject"
    var rankingSemesterFilter by remember(student.semester) { mutableStateOf(student.semester.ifBlank { "All" }) }
    var rankingExamFilter by remember { mutableStateOf("All") }

    val semesterOptions = remember(rankings, student.semester) {
        (listOf("All", student.semester) + rankings.map { it.semester })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }
    val examTitles = remember(rankings) {
        listOf("All") + rankings.map { it.examTitle }.filter { it.isNotBlank() }.distinct()
    }
    val filteredRankings = remember(rankings, rankingSemesterFilter, rankingExamFilter) {
        rankings.filter { r ->
            (rankingSemesterFilter == "All" ||
                ExamDomainHelpers.normalizeSemesterKey(r.semester) ==
                ExamDomainHelpers.normalizeSemesterKey(rankingSemesterFilter)) &&
                (rankingExamFilter == "All" || r.examTitle == rankingExamFilter)
        }
    }
    val subjectRankEntries = remember(filteredRankings) {
        ExamDomainHelpers.computeSubjectRankings(filteredRankings)
            .associateBy { it.id }
    }
    val displayedRankings = remember(filteredRankings, rankingGroupMode, subjectRankEntries) {
        if (rankingGroupMode == "subject") {
            filteredRankings.sortedWith(
                compareBy<ExamResult> { it.subject }
                    .thenBy { subjectRankEntries[it.id]?.subjectRank ?: Int.MAX_VALUE }
                    .thenByDescending { it.percentage }
            )
        } else {
            filteredRankings.sortedWith(
                compareBy<ExamResult> { it.examTitle }
                    .thenBy { if (it.rank <= 0) Int.MAX_VALUE else it.rank }
                    .thenByDescending { it.percentage }
            )
        }
    }

    val pageTitle = navItems.firstOrNull { it.key == selectedSection }?.label ?: "Dashboard"

    AdaptiveDashboardShell(
        instituteName = "VIDYASAGAR INSTITUTE",
        pageTitle = pageTitle,
        roleTitle = student.fullName,
        roleSubtitle = student.semester,
        navItems = navItems,
        selectedKey = selectedSection,
        bottomNavKeys = listOf("exams", "history", "results", "rankings"),
        onSelectItem = { selectedSection = it.key },
        onSwitchRole = onSwitchRole,
        logoutLabel = "Switch Role",
        roleIcon = Icons.Filled.School,
        topBarActions = {
            UserAvatar(
                photoUrl = student.photoUrl,
                displayName = student.fullName,
                size = 40.dp,
                isUploading = isUploadingPhoto,
                editable = true,
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.testTag("student_topbar_avatar")
            )
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onEditRegistration) {
                Text("Class", color = SkyBlueBright)
            }
            TextButton(onClick = onSwitchRole) {
                Icon(
                    imageVector = Icons.Filled.SwapHoriz,
                    contentDescription = "Switch Role",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Sections", color = TextSecondary)
            }
        }
    ) { isWideLaptop, screenWidthDp ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 1220.dp)
                .padding(horizontal = if (isWideLaptop) 28.dp else 16.dp, vertical = 18.dp)
                .testTag("student_dashboard_list"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (selectedSection) {
                "exams" -> {
                    item {
                        ObsidianCardContainer(highlighted = true) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                UserAvatar(
                                    photoUrl = student.photoUrl,
                                    displayName = student.fullName,
                                    size = 64.dp,
                                    isUploading = isUploadingPhoto,
                                    editable = true,
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier.testTag("student_profile_card_avatar")
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Keep Shining, ${student.fullName.substringBefore(" ")}!",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${student.semester}${if (student.rollNumber.isNotBlank()) " • Roll: ${student.rollNumber}" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SkyBlueBright
                                    )
                                    Text(
                                        text = "Consistent daily effort turns big goals into reality.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                                OutlinedButton(
                                    onClick = onEditRegistration,
                                    border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.55f)),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Change Class", color = SkyBlueBright)
                                }
                            }
                        }
                    }
                    item {
                        val evaluatedResults = myResults.filter {
                            it.published && (it.status == "passed" || it.status == "failed")
                        }
                        val avgPct = if (evaluatedResults.isEmpty()) 0 else evaluatedResults.map { it.percentage }.average().roundToInt()
                        val bestRank = evaluatedResults.filter { it.rank > 0 }.minOfOrNull { it.rank }
                        val columns = if (screenWidthDp >= 760) 4 else 2
                        val tiles = listOf(
                            Triple("Available Exams", semesterExams.count { it.status == "published" }.toString(), SkyBluePrimary to Icons.AutoMirrored.Filled.Assignment),
                            Triple("Attempts", submissions.size.toString(), VioletAccent to Icons.Filled.History),
                            Triple("Avg Score", "$avgPct%", TealAccent to Icons.AutoMirrored.Filled.TrendingUp),
                            Triple("Best Rank", bestRank?.let { "#$it" } ?: "-", AmberWarn to Icons.Filled.EmojiEvents)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            tiles.chunked(columns).forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    rowItems.forEach { (label, value, style) ->
                                        DashboardKpiCard(
                                            label = label,
                                            value = value,
                                            icon = style.second,
                                            accent = style.first,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        SectionHeader(
                            title = if (showAllSemesters) {
                                "Available Examinations (All)"
                            } else {
                                "Available Examinations (${student.semester})"
                            },
                            subtitle = buildString {
                                append(student.fullName)
                                append(
                                    if (showAllSemesters) {
                                        " • Showing all semesters"
                                    } else {
                                        " • Matched to ${student.semester}"
                                    }
                                )
                                if (!isCloudConnected) {
                                    append(" • Offline local mode")
                                }
                            },
                            trailing = if (allExams.isNotEmpty()) {
                                {
                                    FilterChip(
                                        selected = showAllSemesters,
                                        onClick = { showAllSemesters = !showAllSemesters },
                                        label = {
                                            Text(
                                                if (showAllSemesters) {
                                                    "All (${allExams.size})"
                                                } else {
                                                    "Show all (${allExams.size})"
                                                }
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SkyBlueMuted,
                                            selectedLabelColor = SkyBlueBright
                                        ),
                                        modifier = Modifier.testTag("show_all_semesters_chip")
                                    )
                                }
                            } else {
                                null
                            }
                        )
                    }

                    if (displayedAvailableExams.isEmpty()) {
                        item {
                            val emptyMsg = when {
                                !isCloudConnected ->
                                    "No published exams in local cache for ${student.semester}. Return to Role Portal and tap Cloud Sign-In to sync exams published by Teachers."
                                allExams.isNotEmpty() ->
                                    "${allExams.size} published exam(s) exist in other semesters. Tap 'Show all semesters' above to view them."
                                else ->
                                    "No published exams for ${student.semester} yet. Switch to Teacher/Admin role to create & publish an exam."
                            }
                            EmptyExamsCard(emptyMsg)
                        }
                    } else {
                        items(displayedAvailableExams, key = { it.id }) { exam ->
                            val existingSub = submissions.firstOrNull { it.examId == exam.id }
                            val matchingResult = myResults.firstOrNull { it.examId == exam.id }
                            val isEvaluatedWithMarks = matchingResult != null &&
                                matchingResult.published &&
                                (matchingResult.status == "passed" || matchingResult.status == "failed")
                            val isPendingEvaluation = (existingSub?.status == "submitted") ||
                                (existingSub?.status == "evaluated" && !isEvaluatedWithMarks) ||
                                (matchingResult != null && !isEvaluatedWithMarks)
                            val (color, container) = statusColorsFor(exam.status)
                            ObsidianCardContainer {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        val primaryTitle = exam.displayTitle(preferredLanguage)
                                        Text(primaryTitle, style = MaterialTheme.typography.titleMedium)
                                        if (exam.allowEnglish && exam.allowBengali) {
                                            val secondary = if (preferredLanguage == ExamLanguage.BENGALI) exam.titleEn else exam.titleBn
                                            if (secondary.isNotBlank() && secondary != primaryTitle) {
                                                Text(secondary, style = MaterialTheme.typography.bodySmall, color = SkyBlueBright)
                                            }
                                        }
                                    }
                                    StatusBadge(exam.status, color, container)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "${exam.subject} • ${exam.semester} • ${exam.examDate}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Text(
                                    "${exam.questionCount} Questions • ${exam.totalMarks} Marks • ${exam.durationMinutes} min",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                                Spacer(Modifier.height(12.dp))
                                val alreadyDone = isPendingEvaluation ||
                                    existingSub?.status == "submitted" ||
                                    existingSub?.status == "evaluated"
                                Button(
                                    onClick = { examForLanguagePick = exam },
                                    enabled = exam.status == "published" && !alreadyDone,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SkyBluePrimary,
                                        contentColor = ObsidianBlack
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("start_exam_${exam.id}")
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = when {
                                            exam.status == "locked" -> "Locked by Administrator"
                                            isEvaluatedWithMarks -> "Evaluated"
                                            alreadyDone -> "Submitted - Awaiting Evaluation"
                                            existingSub?.status == "locked" -> "Exam Locked (Check Status)"
                                            existingSub?.status == "in_progress" -> "Resume Exam"
                                            else -> "Start Exam"
                                        },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
                "history" -> {
                    item { SectionHeader("Exam History", "Your recorded attempts and lock statuses") }
                    if (submissions.isEmpty()) {
                        item { EmptyExamsCard("You haven't attempted any exams yet.") }
                    } else {
                        items(submissions, key = { it.id }) { sub ->
                            val examTitle = allExams.firstOrNull { it.id == sub.examId }
                                ?.displayTitle(ExamLanguage.fromCode(sub.language)) ?: sub.examId
                            val matchRes = myResults.firstOrNull { it.examId == sub.examId }
                            val hasMarks = matchRes != null && matchRes.published &&
                                (matchRes.status == "passed" || matchRes.status == "failed")
                            val awaitingEval = sub.status == "submitted" ||
                                (sub.status == "evaluated" && !hasMarks)
                            val badgeText = if (awaitingEval) "Submitted - Awaiting Evaluation" else sub.status
                            val (color, container) = statusColorsFor(if (awaitingEval) "submitted" else sub.status)
                            ObsidianCardContainer {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(examTitle, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "Language: ${ExamLanguage.fromCode(sub.language).nativeLabel} • Answered: ${sub.answers.size}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                    StatusBadge(badgeText, color, container)
                                }
                            }
                        }
                    }
                }
                "results" -> {
                    item { SectionHeader("My Results", "Performance chart, official marks & merit ranks") }
                    if (myResults.isEmpty()) {
                        item { EmptyExamsCard("Results appear here after submission.") }
                    } else {
                        val evaluatedForChart = myResults.filter {
                            it.published && (it.status == "passed" || it.status == "failed")
                        }
                        if (evaluatedForChart.isNotEmpty()) {
                            item {
                                StudentPerformanceChartCard(results = evaluatedForChart)
                            }
                        }
                        items(myResults, key = { it.id }) { res ->
                            val isEvaluated = res.published && (res.status == "passed" || res.status == "failed")
                            val badgeLabel = if (isEvaluated) res.status else "Submitted - Awaiting Evaluation"
                            val (color, container) = statusColorsFor(if (isEvaluated) res.status else "submitted")
                            ObsidianCardContainer(highlighted = isEvaluated && res.status == "passed") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(res.examTitle, style = MaterialTheme.typography.titleMedium)
                                        Text("${res.subject} • ${res.semester}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    StatusBadge(badgeLabel, color, container)
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (isEvaluated) {
                                            "Marks: ${res.finalMarks}/${res.totalMarks}"
                                        } else {
                                            "Marks: Awaiting Evaluation"
                                        },
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = if (isEvaluated) SkyBlueBright else AmberWarn
                                    )
                                    Text(
                                        text = if (isEvaluated) {
                                            String.format(Locale.US, "%.1f%%", res.percentage)
                                        } else {
                                            "Pending"
                                        },
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = color
                                    )
                                    Text(
                                        if (isEvaluated && res.rank > 0) "Rank #${res.rank}" else "Pending",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = AmberWarn
                                    )
                                }
                                if (isEvaluated) {
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                ReportExportHelper.generateResultsPdf(
                                                    context,
                                                    "Student Scorecard - ${res.examTitle}",
                                                    "${res.studentName} (${res.semester})",
                                                    listOf(res)
                                                ).onSuccess { uri ->
                                                    ReportExportHelper.shareFile(context, uri, "application/pdf", "Export Result PDF")
                                                }
                                            },
                                            border = BorderStroke(1.dp, ObsidianBorder),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("PDF")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val summary = ReportExportHelper.buildMeritShareSummary(res.examTitle, listOf(res))
                                                val pdfUri = ReportExportHelper.generateResultsPdf(
                                                    context,
                                                    "Result - ${res.examTitle}",
                                                    res.studentName,
                                                    listOf(res)
                                                ).getOrNull()
                                                ReportExportHelper.shareToWhatsApp(context, pdfUri, "application/pdf", summary)
                                            },
                                            border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                                            Spacer(Modifier.width(4.dp))
                                            Text("WhatsApp", color = SkyBlueBright)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                "rankings" -> {
                    item { SectionHeader("Merit Rankings", "Filter by Exam, Subject & Semester") }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = rankingGroupMode == "exam",
                                    onClick = { rankingGroupMode = "exam" },
                                    label = { Text("Per Exam") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SkyBlueMuted,
                                        selectedLabelColor = SkyBlueBright
                                    )
                                )
                                FilterChip(
                                    selected = rankingGroupMode == "subject",
                                    onClick = { rankingGroupMode = "subject" },
                                    label = { Text("Per Subject") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SkyBlueMuted,
                                        selectedLabelColor = SkyBlueBright
                                    )
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                semesterOptions.forEach { sem ->
                                    FilterChip(
                                        selected = rankingSemesterFilter.equals(sem, ignoreCase = true),
                                        onClick = { rankingSemesterFilter = sem },
                                        label = { Text(sem) }
                                    )
                                }
                            }
                            if (examTitles.size > 2) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    examTitles.forEach { title ->
                                        FilterChip(
                                            selected = rankingExamFilter == title,
                                            onClick = { rankingExamFilter = title },
                                            label = { Text(title) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (displayedRankings.isEmpty()) {
                        item { EmptyExamsCard("No rankings match the selected filters yet.") }
                    } else {
                        items(displayedRankings, key = { it.id }) { r ->
                            val effectiveRank = if (rankingGroupMode == "subject") {
                                subjectRankEntries[r.id]?.subjectRank ?: r.rank
                            } else {
                                r.rank
                            }
                            ObsidianCardContainer(highlighted = effectiveRank in 1..3) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        StatusBadge(
                                            text = if (rankingGroupMode == "subject") "Subj #$effectiveRank" else "Rank $effectiveRank",
                                            color = if (effectiveRank == 1) AmberWarn else SkyBlueBright,
                                            containerColor = SkyBlueMuted
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            Text(r.studentName, style = MaterialTheme.typography.titleMedium)
                                            Text("${r.examTitle} • ${r.subject} • ${r.semester}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            "${r.finalMarks}/${r.totalMarks}",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = SkyBlueBright,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            String.format(Locale.US, "%.1f%%", r.percentage),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = EmeraldPass
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Choose Medium Before Starting Exam (English Medium / Bengali Medium for General; Language-Locked for Bengali/English Subject)
    examForLanguagePick?.let { exam ->
        LaunchedEffect(exam.id) {
            chosenLangForExam = ExamDomainHelpers.resolveAllowedExamLanguage(preferredLanguage, exam)
        }
        val effectiveLang = ExamDomainHelpers.resolveAllowedExamLanguage(chosenLangForExam, exam)
        val examMode = exam.subjectLanguageMode()
        val isBengaliOnly = examMode == SubjectLanguageMode.BENGALI_SUBJECT
        val isDualLanguage = ExamDomainHelpers.isLanguageSwitchAllowed(exam)

        AlertDialog(
            onDismissRequest = { examForLanguagePick = null },
            containerColor = ObsidianCard,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Translate, contentDescription = null, tint = SkyBluePrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            isBengaliOnly -> "বাংলা নির্দেশিকা"
                            isDualLanguage -> "Choose Exam Medium"
                            else -> "English Subject Exam"
                        }
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isBengaliOnly) {
                            "${exam.displayTitle(ExamLanguage.BENGALI)} • ${exam.durationMinutes} মিনিট • প্রোক্টরড"
                        } else {
                            "${exam.displayTitle(effectiveLang)} • ${exam.durationMinutes} min • Proctored"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    val localizedInstructions = exam.displayInstructions(effectiveLang)
                    if (localizedInstructions.isNotBlank()) {
                        Text(
                            text = localizedInstructions,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.testTag("preexam_custom_instructions")
                        )
                    }
                    if (isBengaliOnly) {
                        Text(
                            text = "বাংলা নির্দেশিকা: সকল প্রশ্ন ও বিকল্প শুধুমাত্র বাংলায় থাকবে। উত্তর বাংলাতেই দিতে হবে এবং পরীক্ষা চলাকালীন অ্যাপ পরিবর্তন করবেন না।",
                            style = MaterialTheme.typography.bodySmall,
                            color = SkyBlueBright,
                            modifier = Modifier.testTag("bengali_preexam_directives")
                        )
                    } else if (!isDualLanguage) {
                        Text(
                            text = "Teacher locked this exam to English Medium only.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SkyBlueBright
                        )
                    } else {
                        Text(
                            text = "Select your preferred medium before starting the exam:",
                            style = MaterialTheme.typography.labelSmall,
                            color = SkyBlueBright
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (exam.allowEnglish) {
                            FilterChip(
                                selected = effectiveLang == ExamLanguage.ENGLISH,
                                onClick = { chosenLangForExam = ExamLanguage.ENGLISH },
                                label = { Text("English Medium") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("medium_english_chip")
                            )
                        }
                        if (exam.allowBengali) {
                            FilterChip(
                                selected = effectiveLang == ExamLanguage.BENGALI,
                                onClick = { chosenLangForExam = ExamLanguage.BENGALI },
                                label = {
                                    Text(
                                        if (isBengaliOnly) "শুধুমাত্র বাংলা" else "Bengali Medium (বাংলা)"
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("medium_bengali_chip")
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = exam
                        val launchLang = effectiveLang
                        examForLanguagePick = null
                        onStartExam(target, launchLang)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary, contentColor = ObsidianBlack),
                    modifier = Modifier.testTag("begin_exam_button")
                ) {
                    Text(if (isBengaliOnly) "পরীক্ষা শুরু করুন" else "Begin Exam", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { examForLanguagePick = null }) {
                    Text(if (isBengaliOnly) "বাতিল" else "Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
fun EmptyExamsCard(message: String) {
    ObsidianCardContainer {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_exams),
                contentDescription = message,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(160.dp, 120.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
            Text(message, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
    }
}
