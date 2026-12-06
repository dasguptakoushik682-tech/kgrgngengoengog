package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.QuestionBankItem
import com.example.data.model.QuestionDraft
import com.example.ui.components.StatusBadge
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPass
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.RoseAlert
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun QuestionBankBrowserDialog(
    bankItems: List<QuestionBankItem>,
    initialSubjectFilter: String = "",
    initialSemesterFilter: String = "",
    onImportSelected: (List<QuestionDraft>) -> Unit,
    onDeleteBankItem: (String) -> Unit,
    onDeleteBankSet: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedSubject by remember { mutableStateOf(initialSubjectFilter.trim()) }
    var selectedSemester by remember { mutableStateOf(initialSemesterFilter.trim()) }
    var selectedSet by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateMapOf<String, Boolean>() }

    val subjects = remember(bankItems) {
        bankItems.map { it.subject.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val semesters = remember(bankItems) {
        bankItems.map { it.semester.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val sets = remember(bankItems) {
        bankItems.map { it.setName.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    // Reset filter if initial value is not present in bank so user never lands on an unexpectedly empty list
    if (selectedSubject.isNotBlank() && subjects.none { it.equals(selectedSubject, ignoreCase = true) }) {
        selectedSubject = ""
    }
    if (selectedSemester.isNotBlank() && semesters.none { it.equals(selectedSemester, ignoreCase = true) }) {
        selectedSemester = ""
    }

    val filtered = remember(bankItems, searchQuery, selectedSubject, selectedSemester, selectedSet) {
        val q = searchQuery.trim().lowercase()
        bankItems.filter { item ->
            val matchSubject = selectedSubject.isBlank() || item.subject.equals(selectedSubject, ignoreCase = true)
            val matchSem = selectedSemester.isBlank() || item.semester.equals(selectedSemester, ignoreCase = true)
            val matchSet = selectedSet.isBlank() || item.setName.equals(selectedSet, ignoreCase = true)
            val matchQuery = q.isBlank() ||
                item.questionEn.lowercase().contains(q) ||
                item.questionBn.lowercase().contains(q) ||
                item.subject.lowercase().contains(q) ||
                item.setName.lowercase().contains(q)
            matchSubject && matchSem && matchSet && matchQuery
        }
    }

    val selectedCount = filtered.count { selectedIds[it.id] == true }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ObsidianCard,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, ObsidianBorder),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .widthIn(max = 820.dp)
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Reusable Question Bank (${bankItems.size})",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Subject & Semester Question Sets • Import to combine with OCR or manual Qs",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Question Bank", tint = TextPrimary)
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = SkyBluePrimary) },
                    label = { Text("Search questions, subject, or set") },
                    singleLine = true,
                    colors = bankFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("question_bank_search_input")
                )

                // Subject Filter Chips
                if (subjects.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedSubject.isBlank(),
                            onClick = { selectedSubject = "" },
                            label = { Text("All Subjects") },
                            colors = bankChipColors(),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        subjects.forEach { subj ->
                            FilterChip(
                                selected = selectedSubject.equals(subj, ignoreCase = true),
                                onClick = { selectedSubject = if (selectedSubject.equals(subj, true)) "" else subj },
                                label = { Text(subj) },
                                colors = bankChipColors(),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }

                // Semester Filter Chips
                if (semesters.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedSemester.isBlank(),
                            onClick = { selectedSemester = "" },
                            label = { Text("All Semesters") },
                            colors = bankChipColors(),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        semesters.forEach { sem ->
                            FilterChip(
                                selected = selectedSemester.equals(sem, ignoreCase = true),
                                onClick = { selectedSemester = if (selectedSemester.equals(sem, true)) "" else sem },
                                label = { Text(sem) },
                                colors = bankChipColors(),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }

                // Question Set Filter Chips
                if (sets.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = selectedSet.isBlank(),
                            onClick = { selectedSet = "" },
                            label = { Text("All Sets") },
                            colors = bankChipColors(),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        sets.forEach { setName ->
                            FilterChip(
                                selected = selectedSet.equals(setName, ignoreCase = true),
                                onClick = { selectedSet = if (selectedSet.equals(setName, true)) "" else setName },
                                label = { Text(setName) },
                                colors = bankChipColors(),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }

                // Quick Select Bar
                if (filtered.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                val allSelected = selectedCount == filtered.size
                                filtered.forEach { selectedIds[it.id] = !allSelected }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                if (selectedCount == filtered.size) "Clear Selection" else "Select All (${filtered.size})"
                            )
                        }
                        if (selectedSet.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    onDeleteBankSet(selectedSet)
                                    selectedSet = ""
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Delete Set", color = RoseAlert)
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ObsidianElevated,
                                border = BorderStroke(1.dp, ObsidianBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(Icons.Filled.BookmarkAdded, contentDescription = null, tint = SkyBluePrimary, modifier = Modifier.size(32.dp))
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = if (bankItems.isEmpty()) {
                                            "No questions saved in the Question Bank yet. Tap 'Save Bank' on any question or 'Save Set to Bank' to build reusable subject sets."
                                        } else {
                                            "No bank questions match the active Subject/Semester/Set filters."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    } else {
                        items(filtered, key = { it.id }) { item ->
                            val isChecked = selectedIds[item.id] == true
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isChecked) SkyBlueMuted.copy(alpha = 0.45f) else ObsidianElevated,
                                border = BorderStroke(1.dp, if (isChecked) SkyBluePrimary else ObsidianBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedIds[item.id] = !isChecked }
                                    .testTag("bank_item_${item.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked -> selectedIds[item.id] = checked }
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.horizontalScroll(rememberScrollState())
                                        ) {
                                            StatusBadge(item.subject, SkyBlueBright, SkyBlueMuted)
                                            StatusBadge(item.semester, TextPrimary, ObsidianCard)
                                            if (item.setName.isNotBlank()) {
                                                StatusBadge(item.setName, EmeraldPass, EmeraldContainer)
                                            }
                                            if (item.correctOption in listOf("A", "B", "C", "D")) {
                                                StatusBadge("Key: ${item.correctOption}", EmeraldPass, EmeraldContainer)
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = item.questionEn.ifBlank { item.questionBn },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "A) ${item.optionAEn.ifBlank { item.optionABn }}   B) ${item.optionBEn.ifBlank { item.optionBBn }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteBankItem(item.id) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete from bank", tint = RoseAlert)
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Close", color = TextSecondary)
                    }
                    Button(
                        onClick = {
                            val chosen = filtered.filter { selectedIds[it.id] == true }.map { it.toQuestionDraft() }
                            if (chosen.isNotEmpty()) {
                                onImportSelected(chosen)
                                onDismiss()
                            }
                        },
                        enabled = selectedCount > 0,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SkyBluePrimary,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("import_bank_questions_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Selected ($selectedCount)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun SaveToQuestionBankDialog(
    questionCount: Int,
    initialSubject: String,
    initialSemester: String,
    initialSetName: String,
    onConfirmSave: (subject: String, semester: String, setName: String) -> Unit,
    onDismiss: () -> Unit
) {
    var subject by remember { mutableStateOf(initialSubject.ifBlank { "General Studies" }) }
    var semester by remember { mutableStateOf(initialSemester.ifBlank { "Semester 1" }) }
    var setName by remember { mutableStateOf(initialSetName.ifBlank { "${subject.trim()} Set" }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianCard,
        title = {
            Text(
                text = "Save $questionCount Question(s) to Bank",
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Organize by Subject, Semester, and Question Set Name for quick reuse in future exams.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("Subject *") },
                    singleLine = true,
                    colors = bankFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_bank_subject_input")
                )
                OutlinedTextField(
                    value = semester,
                    onValueChange = { semester = it },
                    label = { Text("Semester *") },
                    singleLine = true,
                    colors = bankFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_bank_semester_input")
                )
                OutlinedTextField(
                    value = setName,
                    onValueChange = { setName = it },
                    label = { Text("Question Set Name *") },
                    singleLine = true,
                    colors = bankFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_bank_set_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmSave(subject.trim(), semester.trim(), setName.trim())
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SkyBluePrimary,
                    contentColor = ObsidianBlack
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_save_bank_button")
            ) {
                Text("Save to Bank", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun bankChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = SkyBlueMuted,
    selectedLabelColor = SkyBlueBright
)

@Composable
private fun bankFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = SkyBluePrimary,
    unfocusedBorderColor = ObsidianBorder,
    focusedLabelColor = SkyBlueBright,
    unfocusedLabelColor = TextMuted
)
