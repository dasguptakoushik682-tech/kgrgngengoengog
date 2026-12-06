package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.Exam
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.ExamReport
import com.example.data.model.ExamResult
import com.example.data.model.StorageCategory
import com.example.data.model.StudentProfile
import com.example.data.model.UserRole
import com.example.ui.components.AdminResultAnalyticsCard
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.components.statusColorsFor
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.utils.ReportExportHelper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FilteredReportDataset(
    val title: String,
    val subtitle: String,
    val examId: String,
    val semester: String,
    val results: List<ExamResult>
)

fun buildFilteredReportDataset(
    reportType: String,
    results: List<ExamResult>,
    selectedSemester: String = "All",
    selectedExamId: String = "",
    selectedStudentId: String = "",
    selectedSubject: String = ""
): FilteredReportDataset {
    val semesterFiltered = if (selectedSemester == "All" || selectedSemester.isBlank()) {
        results
    } else {
        results.filter { it.semester.equals(selectedSemester, ignoreCase = true) }
    }

    return when (reportType) {
        "exam" -> {
            val chosenExamId = selectedExamId.ifBlank {
                semesterFiltered.firstOrNull()?.examId ?: results.firstOrNull()?.examId.orEmpty()
            }
            val list = if (chosenExamId.isBlank()) {
                semesterFiltered
            } else {
                semesterFiltered.filter { it.examId == chosenExamId }
            }.sortedWith(
                compareBy<ExamResult> { if (it.rank <= 0) Int.MAX_VALUE else it.rank }
                    .thenByDescending { it.finalMarks }
            )
            val examLabel = list.firstOrNull()?.examTitle ?: "All Exams"
            FilteredReportDataset(
                title = "Exam Report — $examLabel",
                subtitle = "Exam-filtered results (${list.size} candidate(s))",
                examId = chosenExamId,
                semester = if (selectedSemester == "All") "" else selectedSemester,
                results = list
            )
        }
        "student" -> {
            val chosenStudentId = selectedStudentId.ifBlank {
                semesterFiltered.firstOrNull()?.studentId ?: results.firstOrNull()?.studentId.orEmpty()
            }
            val list = if (chosenStudentId.isBlank()) {
                semesterFiltered
            } else {
                semesterFiltered.filter { it.studentId == chosenStudentId }
            }.sortedByDescending { it.updatedAtMillis }
            val studentLabel = list.firstOrNull()?.studentName ?: "Scholar"
            FilteredReportDataset(
                title = "Student Report — $studentLabel",
                subtitle = "Individual academic transcript (${list.size} exam(s))",
                examId = "",
                semester = list.firstOrNull()?.semester ?: if (selectedSemester == "All") "" else selectedSemester,
                results = list
            )
        }
        "subject" -> {
            val chosenSubject = selectedSubject.ifBlank {
                semesterFiltered.firstOrNull()?.subject ?: results.firstOrNull()?.subject.orEmpty()
            }
            val subjectScoped = if (chosenSubject.isBlank()) {
                semesterFiltered
            } else {
                semesterFiltered.filter { it.subject.equals(chosenSubject, ignoreCase = true) }
            }
            val rankLookup = ExamDomainHelpers.computeSubjectRankings(subjectScoped)
                .associateBy { it.id }
            val list = subjectScoped.map { res ->
                val subjRank = rankLookup[res.id]?.subjectRank ?: res.rank
                res.copy(rank = subjRank)
            }.sortedWith(
                compareBy<ExamResult> { if (it.rank <= 0) Int.MAX_VALUE else it.rank }
                    .thenByDescending { it.finalMarks }
            )
            val subjLabel = chosenSubject.ifBlank { "All Subjects" }
            FilteredReportDataset(
                title = "Subject Report — $subjLabel",
                subtitle = "Subject-wise ranking & analysis (${list.size} record(s))",
                examId = "",
                semester = if (selectedSemester == "All") "" else selectedSemester,
                results = list
            )
        }
        else -> {
            val examScoped = if (selectedExamId.isBlank()) {
                semesterFiltered
            } else {
                semesterFiltered.filter { it.examId == selectedExamId }
            }
            val list = examScoped.sortedWith(
                compareBy<ExamResult> { if (it.rank <= 0) Int.MAX_VALUE else it.rank }
                    .thenByDescending { it.percentage }
            )
            FilteredReportDataset(
                title = "Official Merit Ranking List",
                subtitle = "Merit leaderboard (${list.size} ranked candidate(s))",
                examId = selectedExamId,
                semester = if (selectedSemester == "All") "" else selectedSemester,
                results = list
            )
        }
    }
}

fun LazyListScope.adminResultsAndReportsContent(
    role: UserRole,
    results: List<ExamResult>,
    reports: List<ExamReport>,
    passPercentage: Int,
    selectedReportType: String,
    onSelectReportType: (String) -> Unit,
    onEvaluatePending: () -> Unit,
    onRequestOverride: (ExamResult) -> Unit,
    onSaveReport: (reportType: String, title: String, examId: String, semester: String, filtered: List<ExamResult>) -> Unit,
    onNotify: (String) -> Unit,
    exams: List<Exam> = emptyList(),
    students: List<StudentProfile> = emptyList(),
    selectedSemester: String = "All",
    onSelectSemester: (String) -> Unit = {},
    selectedExamId: String = "",
    onSelectExamId: (String) -> Unit = {},
    selectedStudentId: String = "",
    onSelectStudentId: (String) -> Unit = {},
    selectedSubject: String = "",
    onSelectSubject: (String) -> Unit = {},
    onArchiveExportedFile: (File, StorageCategory, String) -> Unit = { _, _, _ -> }
) {
    val dataset = buildFilteredReportDataset(
        reportType = selectedReportType,
        results = results,
        selectedSemester = selectedSemester,
        selectedExamId = selectedExamId,
        selectedStudentId = selectedStudentId,
        selectedSubject = selectedSubject
    )
    val filteredResults = dataset.results

    item {
        SectionHeader(
            title = "Results, Merit & Reports",
            subtitle = "Auto-evaluation, Marks Override, PDF/Excel & WhatsApp",
            trailing = {
                Button(
                    onClick = onEvaluatePending,
                    colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary, contentColor = ObsidianBlack),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Evaluate All", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    item {
        val context = LocalContext.current

        val availableSemesters = remember(results, exams, students) {
            listOf("All") + (results.map { it.semester } + exams.map { it.semester } + students.map { it.semester })
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
        }
        val availableExams = remember(results, exams) {
            val fromExams = exams.map { it.id to it.titleEn }
            val fromResults = results.map { it.examId to it.examTitle }
            (fromExams + fromResults)
                .filter { it.first.isNotBlank() && it.second.isNotBlank() }
                .distinctBy { it.first }
        }
        val availableStudents = remember(results, students) {
            val fromStudents = students.map { it.id to it.fullName }
            val fromResults = results.map { it.studentId to it.studentName }
            (fromStudents + fromResults)
                .filter { it.first.isNotBlank() && it.second.isNotBlank() }
                .distinctBy { it.first }
        }
        val availableSubjects = remember(results, exams) {
            (results.map { it.subject } + exams.map { it.subject })
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val reportTypes = listOf(
                "ranking" to "Ranking Report",
                "exam" to "Exam Report",
                "student" to "Student Report",
                "subject" to "Subject Report"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                reportTypes.forEach { (key, label) ->
                    FilterChip(
                        selected = selectedReportType == key,
                        onClick = { onSelectReportType(key) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SkyBlueMuted,
                            selectedLabelColor = SkyBlueBright
                        ),
                        modifier = Modifier.testTag("report_type_chip_$key")
                    )
                }
            }

            if (availableSemesters.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableSemesters.forEach { sem ->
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

            when (selectedReportType) {
                "exam", "ranking" -> if (availableExams.isNotEmpty()) {
                    val activeExamId = if (selectedReportType == "exam") {
                        selectedExamId.ifBlank { availableExams.first().first }
                    } else selectedExamId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (selectedReportType == "ranking") {
                            FilterChip(
                                selected = activeExamId.isBlank(),
                                onClick = { onSelectExamId("") },
                                label = { Text("All Exams") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                )
                            )
                        }
                        availableExams.forEach { (exId, exTitle) ->
                            FilterChip(
                                selected = activeExamId == exId,
                                onClick = { onSelectExamId(exId) },
                                label = { Text(exTitle) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                )
                            )
                        }
                    }
                }
                "student" -> if (availableStudents.isNotEmpty()) {
                    val activeStudentId = selectedStudentId.ifBlank { availableStudents.first().first }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableStudents.forEach { (sId, sName) ->
                            FilterChip(
                                selected = activeStudentId == sId,
                                onClick = { onSelectStudentId(sId) },
                                label = { Text(sName) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                )
                            )
                        }
                    }
                }
                "subject" -> if (availableSubjects.isNotEmpty()) {
                    val activeSubject = selectedSubject.ifBlank { availableSubjects.first() }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableSubjects.forEach { subj ->
                            FilterChip(
                                selected = activeSubject.equals(subj, ignoreCase = true),
                                onClick = { onSelectSubject(subj) },
                                label = { Text(subj) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SkyBlueMuted,
                                    selectedLabelColor = SkyBlueBright
                                )
                            )
                        }
                    }
                }
            }

            ObsidianCardContainer(highlighted = true) {
                Text(dataset.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${dataset.subtitle} • Ready to export or share",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            ReportExportHelper.generateResultsPdfWithFile(
                                context,
                                dataset.title,
                                "Generated ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}",
                                filteredResults
                            ).onSuccess { (uri, pdfFile) ->
                                onSaveReport(selectedReportType, dataset.title, dataset.examId, dataset.semester, filteredResults)
                                onArchiveExportedFile(pdfFile, StorageCategory.EXPORTED_PDF, "application/pdf")
                                ReportExportHelper.shareFile(context, uri, "application/pdf", "Export PDF Report")
                            }.onFailure {
                                onNotify(it.localizedMessage ?: "PDF export failed.")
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
                            ReportExportHelper.generateResultsCsvWithFile(context, dataset.title, filteredResults)
                                .onSuccess { (uri, csvFile) ->
                                    onSaveReport(selectedReportType, "${dataset.title} (Excel)", dataset.examId, dataset.semester, filteredResults)
                                    onArchiveExportedFile(csvFile, StorageCategory.GENERATED_REPORT, "text/csv")
                                    ReportExportHelper.shareFile(context, uri, "text/csv", "Export Excel CSV")
                                }.onFailure {
                                    onNotify(it.localizedMessage ?: "Excel export failed.")
                                }
                        },
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.TableView, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Excel")
                    }

                    Button(
                        onClick = {
                            val summary = ReportExportHelper.buildMeritShareSummary(dataset.title, filteredResults)
                            val generated = ReportExportHelper.generateResultsPdfWithFile(
                                context,
                                dataset.title,
                                "Vidyasagar Institute Merit List",
                                filteredResults
                            ).getOrNull()
                            if (generated != null) {
                                onArchiveExportedFile(generated.second, StorageCategory.EXPORTED_PDF, "application/pdf")
                            }
                            ReportExportHelper.shareToWhatsApp(context, generated?.first, "application/pdf", summary)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary, contentColor = ObsidianBlack),
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("WhatsApp", fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (filteredResults.isEmpty()) {
                EmptyExamsCard("No evaluated results match this report filter yet.")
            } else {
                AdminResultAnalyticsCard(
                    results = filteredResults,
                    passPercentage = passPercentage
                )
            }
        }
    }

    if (filteredResults.isNotEmpty()) {
        items(filteredResults, key = { it.id }) { res ->
            val (color, container) = statusColorsFor(res.status)
            ObsidianCardContainer {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (res.rank > 0) {
                                StatusBadge(
                                    text = "Rank ${res.rank}",
                                    color = if (res.rank <= 3) AmberWarn else SkyBlueBright,
                                    containerColor = SkyBlueMuted
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(res.studentName, style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${res.examTitle} • ${res.subject} • ${res.semester}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    StatusBadge(res.status, color, container)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "Score: ${res.finalMarks}/${res.totalMarks} (${String.format(Locale.US, "%.1f%%", res.percentage)})",
                            fontFamily = JetBrainsMonoFontFamily,
                            color = SkyBlueBright
                        )
                        Text(
                            "Correct: ${res.correctCount} | Wrong: ${res.incorrectCount} | Original: ${res.originalMarks}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    if (role == UserRole.ADMIN) {
                        OutlinedButton(
                            onClick = { onRequestOverride(res) },
                            border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = "Override Marks", modifier = Modifier.size(16.dp), tint = SkyBluePrimary)
                            Spacer(Modifier.width(4.dp))
                            Text("Override", color = SkyBlueBright)
                        }
                    }
                }

                if (res.overrideLogs.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("Override Audit Log", style = MaterialTheme.typography.labelSmall, color = AmberWarn)
                            res.overrideLogs.takeLast(3).forEach { log ->
                                Text(
                                    "${log.mode.ifBlank { "Override" }}: ${log.originalMarks} → ${log.updatedMarks} (${log.reason}) by ${log.adminName.ifBlank { "Admin" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (reports.isNotEmpty()) {
        item { SectionHeader("Archived Reports (${reports.size})", "Recent exports saved to database") }
        items(reports.take(5), key = { it.id }) { rep ->
            ObsidianCardContainer {
                Text(rep.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${rep.reportType.uppercase()} • ${rep.totalParticipants} participants • Avg ${String.format(Locale.US, "%.1f%%", rep.averagePercentage)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SkyBlueBright
                )
            }
        }
    }
}

@Composable
fun MarksOverrideDialog(
    result: ExamResult,
    onDismiss: () -> Unit,
    onConfirm: (mode: String, amount: Double, reason: String) -> Unit
) {
    val modes = listOf("Bonus Marks", "Grace Marks", "Increase Marks", "Decrease Marks")
    var selectedMode by remember { mutableStateOf(modes.first()) }
    var amountText by remember { mutableStateOf("2") }
    var reason by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianCard,
        title = { Text("Override Marks — ${result.studentName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Current: ${result.finalMarks}/${result.totalMarks} (Rank ${if (result.rank > 0) "#${result.rank}" else "-"})",
                    style = MaterialTheme.typography.bodySmall,
                    color = SkyBlueBright
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    modes.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { m ->
                                FilterChip(
                                    selected = selectedMode == m,
                                    onClick = { selectedMode = m },
                                    label = { Text(m, maxLines = 1) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SkyBlueMuted,
                                        selectedLabelColor = SkyBlueBright
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Marks Adjustment") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SkyBluePrimary,
                        unfocusedBorderColor = ObsidianBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it; errorText = null },
                    label = { Text("Reason for Audit Log *") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SkyBluePrimary,
                        unfocusedBorderColor = ObsidianBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(errorText.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull()
                    if (amt == null || amt < 0.0) {
                        errorText = "Enter a valid non-negative number."
                        return@Button
                    }
                    if (reason.trim().isEmpty()) {
                        errorText = "Audit reason is required."
                        return@Button
                    }
                    onConfirm(selectedMode, amt, reason)
                },
                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary, contentColor = ObsidianBlack)
            ) {
                Text("Apply & Recalculate Rank", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
