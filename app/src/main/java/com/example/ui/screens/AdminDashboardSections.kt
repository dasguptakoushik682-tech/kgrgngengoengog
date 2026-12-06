package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Exam
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.ExamResult
import com.example.data.model.StorageDiagnosticReport
import com.example.data.model.StudentProfile
import com.example.data.model.Submission
import com.example.data.model.ViolationRecord
import android.net.Uri
import com.example.ui.components.DashboardKpiCard
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.QuestionPaperDropZone
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.components.UserAvatar
import com.example.ui.components.statusColorsFor
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.IndigoAccent
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TealAccent
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletAccent
import com.example.ui.viewmodel.OcrDiagnosticsState
import com.example.utils.ReportExportHelper
import java.util.Locale
import kotlin.math.roundToInt

private data class KpiDescriptor(
    val label: String,
    val value: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val accent: androidx.compose.ui.graphics.Color,
    val targetSection: String,
    val testTag: String
)

fun LazyListScope.adminDashboardOverviewContent(
    screenWidthDp: Int,
    exams: List<Exam>,
    students: List<StudentProfile>,
    submissions: List<Submission>,
    results: List<ExamResult>,
    violations: List<ViolationRecord>,
    autoTranslateBilingual: Boolean = true,
    onToggleAutoTranslate: (Boolean) -> Unit = {},
    onEvaluatePending: () -> Unit,
    onOpenNewExam: (String) -> Unit,
    onDropQuestionPaper: (List<Uri>, Uri?) -> Unit,
    onNotify: (String) -> Unit,
    onNavigateSection: (String) -> Unit,
    ocrDiagnostics: OcrDiagnosticsState = OcrDiagnosticsState(),
    onRunOcrSelfTest: () -> Unit = {},
    storageDiagnostics: StorageDiagnosticReport = StorageDiagnosticReport(),
    onRunStorageDiagnostic: () -> Unit = {}
) {
    val activeExamsCount = exams.count { it.status == "published" }
    val activeViolationsCount = violations.count { it.status == "locked" }
    val avgScore = if (results.isEmpty()) 0 else results.map { it.percentage }.average().roundToInt()

    val kpis = listOf(
        KpiDescriptor("Total Exams", exams.size.toString(), Icons.AutoMirrored.Filled.Assignment, SkyBluePrimary, "exams", "kpi_total_exams"),
        KpiDescriptor("Active Exams", activeExamsCount.toString(), Icons.Filled.Schedule, EmeraldPass, "exams", "kpi_active_exams"),
        KpiDescriptor("Students", students.size.toString(), Icons.Filled.People, IndigoAccent, "students", "kpi_students"),
        KpiDescriptor("Submissions", submissions.size.toString(), Icons.Filled.BarChart, VioletAccent, "results", "kpi_submissions"),
        KpiDescriptor("Violations", activeViolationsCount.toString(), Icons.Filled.Warning, AmberWarn, "monitor", "kpi_violations"),
        KpiDescriptor("Avg Score", "$avgScore%", Icons.AutoMirrored.Filled.TrendingUp, TealAccent, "results", "kpi_avg_score")
    )

    // 6-Card KPI Grid: 6 columns on wide laptop (>= 1100dp), 3x2 on tablet/laptop (>= 640dp), 2x3 on mobile
    item {
        val columns = when {
            screenWidthDp >= 1100 -> 6
            screenWidthDp >= 640 -> 3
            else -> 2
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dashboard_kpi_grid"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            kpis.chunked(columns).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowItems.forEach { kpi ->
                        DashboardKpiCard(
                            label = kpi.label,
                            value = kpi.value,
                            icon = kpi.icon,
                            accent = kpi.accent,
                            modifier = Modifier.weight(1f),
                            testTag = kpi.testTag,
                            onClick = { onNavigateSection(kpi.targetSection) }
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    // Two-column Overview Cards: Recent Results & Recent Violations (side-by-side on >= 720dp)
    item {
        val sideBySide = screenWidthDp >= 720
        if (sideBySide) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                RecentResultsOverviewCard(
                    results = results,
                    onViewAll = { onNavigateSection("results") },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                RecentViolationsOverviewCard(
                    violations = violations,
                    onViewAll = { onNavigateSection("monitor") },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RecentResultsOverviewCard(
                    results = results,
                    onViewAll = { onNavigateSection("results") }
                )
                RecentViolationsOverviewCard(
                    violations = violations,
                    onViewAll = { onNavigateSection("monitor") }
                )
            }
        }
    }

    val pendingEval = submissions.count { it.status == "submitted" }
    if (pendingEval > 0) {
        item {
            ObsidianCardContainer(highlighted = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "$pendingEval Submission(s) Awaiting Evaluation",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "Compare against answer keys & generate Merit Ranks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onEvaluatePending,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SkyBluePrimary,
                            contentColor = ObsidianBlack
                        )
                    ) {
                        Text("Auto-Evaluate", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    item {
        SectionHeader(
            title = "Quick Exam Creation",
            subtitle = "Manual builder, PDF question import, or Camera / Image OCR"
        )
    }
    item {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = { onOpenNewExam("manual") },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SkyBluePrimary,
                    contentColor = ObsidianBlack
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Text("Manual", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { onOpenNewExam("pdf") },
                border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                Spacer(Modifier.width(4.dp))
                Text("PDF", color = SkyBlueBright)
            }
            OutlinedButton(
                onClick = { onOpenNewExam("image") },
                border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                Spacer(Modifier.width(4.dp))
                Text("OCR", color = SkyBlueBright)
            }
        }
    }
    item {
        ObsidianCardContainer {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto Bilingual Translation (EN ↔ বাংলা)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (autoTranslateBilingual) {
                            "Enabled: translates extracted questions to both English & Bengali"
                        } else {
                            "Disabled: keeps original extracted language only"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = autoTranslateBilingual,
                    onCheckedChange = onToggleAutoTranslate,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianBlack,
                        checkedTrackColor = SkyBluePrimary
                    ),
                    modifier = Modifier.testTag("dashboard_auto_translate_switch")
                )
            }
        }
    }
    item {
        QuestionPaperDropZone(
            title = "Drop Question Paper(s) Here (Laptop / Desktop)",
            subtitle = "Drag 1 or multiple JPG/PNG page images or a multi-page PDF — analyzed in parallel 10-page chunks (up to 100 questions/doc).",
            testTag = "dashboard_dropzone",
            onFilesReady = onDropQuestionPaper,
            onError = onNotify
        )
    }
    item {
        OcrTestCenterCard(
            diagnostics = ocrDiagnostics,
            onRunSelfTest = onRunOcrSelfTest,
            storageDiagnostics = storageDiagnostics,
            onRunStorageDiagnostic = onRunStorageDiagnostic
        )
    }
}

@Composable
private fun RecentResultsOverviewCard(
    results: List<ExamResult>,
    onViewAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("recent_results_card"),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.BarChart,
                        contentDescription = "Recent Results",
                        tint = SkyBluePrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Recent Results",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "View all",
                    style = MaterialTheme.typography.labelLarge,
                    color = SkyBluePrimary,
                    modifier = Modifier
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(onClick = onViewAll)
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            if (results.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(108.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No submissions yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    results.take(4).forEachIndexed { idx, res ->
                        val (color, container) = statusColorsFor(res.status)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = res.studentName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${res.examTitle} • ${String.format(Locale.US, "%.1f%%", res.percentage)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StatusBadge(res.status, color, container)
                        }
                        if (idx < minOf(results.size, 4) - 1) {
                            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentViolationsOverviewCard(
    violations: List<ViolationRecord>,
    onViewAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("recent_violations_card"),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = "Recent Violations",
                        tint = AmberWarn,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Recent Violations",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "View all",
                    style = MaterialTheme.typography.labelLarge,
                    color = SkyBluePrimary,
                    modifier = Modifier
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(onClick = onViewAll)
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            if (violations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(108.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No violations recorded",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    violations.take(4).forEachIndexed { idx, v ->
                        val (color, container) = statusColorsFor(v.status)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = v.studentName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${v.violationType} • ${v.examTitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberWarn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StatusBadge(v.status, color, container)
                        }
                        if (idx < minOf(violations.size, 4) - 1) {
                            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))
                        }
                    }
                }
            }
        }
    }
}

fun LazyListScope.adminRankingsTabContent(
    results: List<ExamResult>,
    onNotify: (String) -> Unit,
    exams: List<Exam> = emptyList(),
    rankingMode: String = "exam",
    onSelectRankingMode: (String) -> Unit = {},
    selectedSemester: String = "All",
    onSelectSemester: (String) -> Unit = {},
    selectedExamId: String = "All",
    onSelectExamId: (String) -> Unit = {},
    selectedSubject: String = "All",
    onSelectSubject: (String) -> Unit = {}
) {
    val subjectEntries = ExamDomainHelpers.computeSubjectRankings(results)
    val subjectRankLookup = subjectEntries.associateBy { it.id }

    val semesterFiltered = if (selectedSemester == "All" || selectedSemester.isBlank()) {
        results
    } else {
        results.filter { it.semester.equals(selectedSemester, ignoreCase = true) }
    }

    val scopedResults = when (rankingMode) {
        "subject" -> {
            val subScoped = if (selectedSubject == "All" || selectedSubject.isBlank()) {
                semesterFiltered
            } else {
                semesterFiltered.filter { it.subject.equals(selectedSubject, ignoreCase = true) }
            }
            subScoped.map { res ->
                val sRank = subjectRankLookup[res.id]?.subjectRank ?: res.rank
                res to sRank
            }.sortedWith(
                compareBy<Pair<ExamResult, Int>> { if (it.second <= 0) Int.MAX_VALUE else it.second }
                    .thenByDescending { it.first.finalMarks }
                    .thenByDescending { it.first.percentage }
            )
        }
        else -> {
            val exScoped = if (selectedExamId == "All" || selectedExamId.isBlank()) {
                semesterFiltered
            } else {
                semesterFiltered.filter { it.examId == selectedExamId }
            }
            exScoped.map { res ->
                res to res.rank
            }.sortedWith(
                compareBy<Pair<ExamResult, Int>> { if (it.second <= 0) Int.MAX_VALUE else it.second }
                    .thenByDescending { it.first.percentage }
            )
        }
    }

    val rankedForExport = scopedResults.map { (res, displayRank) ->
        if (displayRank > 0) res.copy(rank = displayRank) else res
    }

    item {
        val context = LocalContext.current
        SectionHeader(
            title = if (rankingMode == "subject") "Subject-Wise Merit Rankings" else "Exam-Wise Merit Rankings",
            subtitle = "Filter leaderboard by Exam, Subject, or Semester",
            trailing = {
                if (rankedForExport.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            val title = if (rankingMode == "subject") "Subject Merit Rankings" else "Exam Merit Rankings"
                            ReportExportHelper.generateResultsPdf(
                                context,
                                title,
                                "Vidyasagar Institute Leaderboard",
                                rankedForExport
                            ).onSuccess { uri ->
                                ReportExportHelper.shareFile(context, uri, "application/pdf", "Share Merit List PDF")
                            }.onFailure {
                                onNotify(it.localizedMessage ?: "PDF export failed.")
                            }
                        },
                        border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                        Spacer(Modifier.width(4.dp))
                        Text("Export PDF", color = SkyBlueBright)
                    }
                }
            }
        )
    }

    item {
        val semesters = remember(results, exams) {
            listOf("All") + (results.map { it.semester } + exams.map { it.semester })
                .map { it.trim() }.filter { it.isNotBlank() }.distinct()
        }
        val examOptions = remember(results, exams) {
            val combined = (exams.map { it.id to it.titleEn } + results.map { it.examId to it.examTitle })
                .filter { it.first.isNotBlank() && it.second.isNotBlank() }
                .distinctBy { it.first }
            listOf("All" to "All Exams") + combined
        }
        val subjectOptions = remember(results, exams) {
            listOf("All") + (results.map { it.subject } + exams.map { it.subject })
                .map { it.trim() }.filter { it.isNotBlank() }.distinct()
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = rankingMode == "exam",
                    onClick = { onSelectRankingMode("exam") },
                    label = { Text("Per Exam") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SkyBlueMuted,
                        selectedLabelColor = SkyBlueBright
                    ),
                    modifier = Modifier.testTag("ranking_mode_exam")
                )
                FilterChip(
                    selected = rankingMode == "subject",
                    onClick = { onSelectRankingMode("subject") },
                    label = { Text("Per Subject") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SkyBlueMuted,
                        selectedLabelColor = SkyBlueBright
                    ),
                    modifier = Modifier.testTag("ranking_mode_subject")
                )
            }

            if (semesters.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    semesters.forEach { sem ->
                        FilterChip(
                            selected = selectedSemester == sem,
                            onClick = { onSelectSemester(sem) },
                            label = { Text(if (sem == "All") "All Semesters" else sem) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SkyBlueMuted,
                                selectedLabelColor = SkyBlueBright
                            )
                        )
                    }
                }
            }

            if (rankingMode == "exam" && examOptions.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    examOptions.forEach { (exId, title) ->
                        FilterChip(
                            selected = selectedExamId == exId,
                            onClick = { onSelectExamId(exId) },
                            label = { Text(title) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SkyBlueMuted,
                                selectedLabelColor = SkyBlueBright
                            )
                        )
                    }
                }
            } else if (rankingMode == "subject" && subjectOptions.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    subjectOptions.forEach { subj ->
                        FilterChip(
                            selected = selectedSubject == subj,
                            onClick = { onSelectSubject(subj) },
                            label = { Text(if (subj == "All") "All Subjects" else subj) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SkyBlueMuted,
                                selectedLabelColor = SkyBlueBright
                            )
                        )
                    }
                }
            }
        }
    }

    if (scopedResults.isEmpty()) {
        item {
            EmptyExamsCard("No merit rankings match the selected filters yet.")
        }
    } else {
        items(scopedResults, key = { it.first.id }) { (res, displayRank) ->
            val subjRank = subjectRankLookup[res.id]?.subjectRank ?: 0
            ObsidianCardContainer(highlighted = displayRank in 1..3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        StatusBadge(
                            text = if (displayRank > 0) "Rank #$displayRank" else "Pending",
                            color = if (displayRank == 1) AmberWarn else SkyBlueBright,
                            containerColor = SkyBlueMuted
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(res.studentName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${res.examTitle} • ${res.subject} • ${res.semester}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            if (rankingMode == "exam" && subjRank > 0) {
                                Text(
                                    "Subject Rank: #$subjRank",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SkyBlueBright
                                )
                            } else if (rankingMode == "subject" && res.rank > 0) {
                                Text(
                                    "Exam Rank: #${res.rank}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SkyBlueBright
                                )
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            "${res.finalMarks}/${res.totalMarks}",
                            fontFamily = JetBrainsMonoFontFamily,
                            color = SkyBlueBright,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            String.format(Locale.US, "%.1f%%", res.percentage),
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldPass
                        )
                    }
                }
            }
        }
    }
}

fun LazyListScope.adminStudentsTabContent(
    students: List<StudentProfile>,
    submissions: List<Submission>,
    results: List<ExamResult>,
    selectedClassFilter: String = "All",
    onSelectClassFilter: (String) -> Unit = {},
    onSelectStudent: (StudentProfile) -> Unit = {}
) {
    val presentClasses = students.map { it.semester.trim().ifBlank { "Unassigned" } }.distinct()
    val orderedPresets = ExamDomainHelpers.CLASS_AND_SEMESTER_PRESETS.filter { preset ->
        presentClasses.any { ExamDomainHelpers.normalizeSemesterKey(it) == ExamDomainHelpers.normalizeSemesterKey(preset) }
    }
    val extraClasses = presentClasses.filter { cls ->
        orderedPresets.none { ExamDomainHelpers.normalizeSemesterKey(it) == ExamDomainHelpers.normalizeSemesterKey(cls) }
    }.sorted()
    val distinctClasses = listOf("All") + (orderedPresets + extraClasses).distinct()

    val filteredStudents = if (selectedClassFilter == "All" || selectedClassFilter.isBlank()) {
        students
    } else {
        val targetKey = ExamDomainHelpers.normalizeSemesterKey(selectedClassFilter)
        students.filter {
            ExamDomainHelpers.normalizeSemesterKey(it.semester.ifBlank { "Unassigned" }) == targetKey
        }
    }

    val groupedByClass = filteredStudents
        .groupBy { it.semester.trim().ifBlank { "Unassigned" } }
        .toList()
        .sortedBy { (cls, _) ->
            val idx = ExamDomainHelpers.CLASS_AND_SEMESTER_PRESETS.indexOfFirst {
                ExamDomainHelpers.normalizeSemesterKey(it) == ExamDomainHelpers.normalizeSemesterKey(cls)
            }
            if (idx >= 0) idx else 1000
        }

    item {
        SectionHeader(
            title = "Students by Class (${filteredStudents.size}/${students.size})",
            subtitle = "Tap any student to inspect profile photo, class, attempts & exam scores"
        )
    }

    if (distinctClasses.size > 1) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                distinctClasses.forEach { cls ->
                    val count = if (cls == "All") {
                        students.size
                    } else {
                        students.count {
                            ExamDomainHelpers.normalizeSemesterKey(it.semester.ifBlank { "Unassigned" }) ==
                                ExamDomainHelpers.normalizeSemesterKey(cls)
                        }
                    }
                    FilterChip(
                        selected = selectedClassFilter.equals(cls, ignoreCase = true),
                        onClick = { onSelectClassFilter(cls) },
                        label = { Text(if (cls == "All") "All Classes ($count)" else "$cls ($count)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SkyBlueMuted,
                            selectedLabelColor = SkyBlueBright
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("class_filter_chip_${cls.replace(" ", "_")}")
                    )
                }
            }
        }
    }

    if (filteredStudents.isEmpty()) {
        item {
            EmptyExamsCard("No students found in this Class yet. Students select their Class and add profile pictures in the Student Section.")
        }
    } else {
        groupedByClass.forEach { (className, classStudents) ->
            item(key = "class_header_$className") {
                Text(
                    text = "$className • ${classStudents.size} Student(s)",
                    style = MaterialTheme.typography.titleSmall,
                    color = SkyBlueBright,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(classStudents.sortedBy { it.fullName.lowercase(Locale.US) }, key = { it.id }) { student ->
                val attemptCount = submissions.count { it.studentId == student.id || it.studentId == student.userId }
                val studentResults = results.filter { it.studentId == student.id || it.studentId == student.userId }
                val bestPct = studentResults.maxOfOrNull { it.percentage }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianCard,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onSelectStudent(student) }
                        .testTag("student_directory_card_${student.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            UserAvatar(
                                photoUrl = student.photoUrl,
                                displayName = student.fullName,
                                size = 48.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(student.fullName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    buildString {
                                        append(student.semester.ifBlank { "Class N/A" })
                                        if (student.rollNumber.isNotBlank()) append(" • Roll ${student.rollNumber}")
                                        append(" • $attemptCount Attempt(s)")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (student.email.isNotBlank()) {
                                    Text(
                                        text = student.email,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        if (bestPct != null) {
                            StatusBadge(
                                text = "Best ${String.format(Locale.US, "%.0f%%", bestPct)}",
                                color = SkyBlueBright,
                                containerColor = SkyBlueMuted
                            )
                        } else {
                            StatusBadge(
                                text = "View Profile",
                                color = SkyBlueBright,
                                containerColor = ObsidianCard
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StudentProfileDetailDialog(
    student: StudentProfile,
    attemptCount: Int,
    results: List<ExamResult>,
    onDismiss: () -> Unit
) {
    val evaluated = results.filter { it.status == "passed" || it.status == "failed" }
    val avgPct = if (evaluated.isNotEmpty()) evaluated.map { it.percentage }.average() else null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianCard,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UserAvatar(
                    photoUrl = student.photoUrl,
                    displayName = student.fullName,
                    size = 64.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = student.fullName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = student.semester.ifBlank { "Class not assigned" },
                        style = MaterialTheme.typography.bodySmall,
                        color = SkyBlueBright
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianBlack.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Class / Semester: ${student.semester.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Roll / Reg No: ${student.rollNumber.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        if (student.email.isNotBlank()) {
                            Text(
                                text = "Email: ${student.email}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Text(
                            text = "Exams Attempted: $attemptCount • Evaluated: ${evaluated.size}${avgPct?.let { " • Avg: ${String.format(Locale.US, "%.1f%%", it)}" } ?: ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = SkyBlueBright
                        )
                    }
                }
                Text(
                    text = "Exam Performance History",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (results.isEmpty()) {
                    Text(
                        text = "No submitted exam results recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                } else {
                    results.take(8).forEach { r ->
                        val (col, cont) = statusColorsFor(r.status)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianBlack.copy(alpha = 0.35f),
                            border = BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(r.examTitle, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${r.subject} • ${r.finalMarks}/${r.totalMarks} (${String.format(Locale.US, "%.1f%%", r.percentage)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                                StatusBadge(r.status, col, cont)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary, contentColor = ObsidianBlack),
                modifier = Modifier.testTag("close_student_profile_dialog_button")
            ) {
                Text("Close", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
fun OcrTestCenterCard(
    diagnostics: OcrDiagnosticsState,
    onRunSelfTest: () -> Unit,
    modifier: Modifier = Modifier,
    storageDiagnostics: StorageDiagnosticReport = StorageDiagnosticReport(),
    onRunStorageDiagnostic: () -> Unit = {}
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ocr_test_center_card"),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DocumentScanner,
                        contentDescription = "OCR Test Center",
                        tint = SkyBluePrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "OCR Test Center",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Live OCR diagnostics & end-to-end extraction check",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onRunSelfTest,
                    enabled = !diagnostics.isTesting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SkyBluePrimary,
                        contentColor = ObsidianBlack
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("ocr_self_test_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (diagnostics.isTesting) "Testing..." else "Run OCR Test",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.5f))

            val successRateText = if (diagnostics.totalAttempts == 0) {
                "Ready (0 runs)"
            } else {
                "${diagnostics.successRatePercent}% (${diagnostics.successfulRuns}/${diagnostics.totalAttempts})"
            }
            OcrDiagnosticRow(
                label = "OCR Engine Status",
                value = diagnostics.engineStatus,
                valueColor = if (diagnostics.lastError != null && diagnostics.totalAttempts > diagnostics.successfulRuns) {
                    AmberWarn
                } else {
                    EmeraldPass
                }
            )
            OcrDiagnosticRow(
                label = "OCR Success Rate",
                value = successRateText,
                valueColor = TextPrimary
            )
            OcrDiagnosticRow(
                label = "Images Processed",
                value = diagnostics.imagesProcessed.toString(),
                valueColor = SkyBlueBright
            )
            OcrDiagnosticRow(
                label = "Questions Extracted",
                value = diagnostics.questionsExtracted.toString(),
                valueColor = SkyBlueBright
            )
            OcrDiagnosticRow(
                label = "Last OCR Error",
                value = diagnostics.lastError ?: "None",
                valueColor = if (diagnostics.lastError != null) RoseAlert else TextMuted
            )

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Storage Diagnostic Report",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = storageDiagnostics.verifiedPathsSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onRunStorageDiagnostic,
                    enabled = !storageDiagnostics.isRunning,
                    border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("storage_diagnostic_button")
                ) {
                    Text(
                        text = if (storageDiagnostics.isRunning) "Checking..." else "Run Storage Test",
                        color = SkyBlueBright,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            OcrDiagnosticRow(
                label = "Storage Bucket Name",
                value = storageDiagnostics.storageBucketName.ifBlank { "Not Configured" },
                valueColor = SkyBlueBright
            )
            OcrDiagnosticRow(
                label = "Upload Path",
                value = storageDiagnostics.uploadPath,
                valueColor = TextPrimary
            )
            OcrDiagnosticRow(
                label = "File Location",
                value = storageDiagnostics.fileLocation,
                valueColor = TextSecondary
            )
            OcrDiagnosticRow(
                label = "Storage Rules Status",
                value = storageDiagnostics.storageRulesStatus,
                valueColor = if (storageDiagnostics.storageRulesStatus.contains("Verified", ignoreCase = true) ||
                    storageDiagnostics.storageRulesStatus.contains("Ready", ignoreCase = true)
                ) EmeraldPass else AmberWarn
            )
            OcrDiagnosticRow(
                label = "Upload Result",
                value = storageDiagnostics.uploadResult,
                valueColor = when {
                    storageDiagnostics.uploadResult.startsWith("SUCCESS", ignoreCase = true) -> EmeraldPass
                    storageDiagnostics.uploadResult.contains("Failed", ignoreCase = true) ||
                        storageDiagnostics.uploadResult.contains("Denied", ignoreCase = true) -> AmberWarn
                    else -> TextPrimary
                }
            )
            OcrDiagnosticRow(
                label = "Download URL Result",
                value = storageDiagnostics.downloadUrlResult,
                valueColor = if (storageDiagnostics.downloadUrlResult.startsWith("http", ignoreCase = true)) {
                    EmeraldPass
                } else {
                    TextSecondary
                }
            )
        }
    }
}

@Composable
private fun OcrDiagnosticRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.weight(0.9f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
            color = valueColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.3f)
        )
    }
}
