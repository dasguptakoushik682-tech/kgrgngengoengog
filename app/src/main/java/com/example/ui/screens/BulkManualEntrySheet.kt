package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.ExamDomainHelpers
import com.example.data.model.QuestionDraft
import com.example.data.model.SubjectLanguageMode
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
import java.util.UUID

@Composable
fun BulkManualEntryDialog(
    startingQuestionCount: Int,
    defaultSubject: String,
    defaultSemester: String,
    subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL,
    onAddQuestion: (QuestionDraft, alsoSaveToBank: Boolean, setName: String) -> Unit,
    onDismiss: () -> Unit
) {
    var sessionAddedCount by remember { mutableIntStateOf(0) }
    var questionText by remember { mutableStateOf("") }
    var questionBnText by remember { mutableStateOf("") }
    var optA by remember { mutableStateOf("") }
    var optB by remember { mutableStateOf("") }
    var optC by remember { mutableStateOf("") }
    var optD by remember { mutableStateOf("") }
    var correctOption by remember { mutableStateOf("A") }
    var marksText by remember { mutableStateOf("1") }
    var showBengaliField by remember(subjectMode) { mutableStateOf(subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) }
    var alsoSaveToBank by remember { mutableStateOf(false) }
    var bankSetName by remember {
        mutableStateOf(
            defaultSubject.trim().ifBlank { "Bulk Exam" } + " Set"
        )
    }
    var validationError by remember { mutableStateOf<String?>(null) }
    var lastAddedFeedback by remember { mutableStateOf<String?>(null) }

    val qFocus = remember { FocusRequester() }
    val aFocus = remember { FocusRequester() }
    val bFocus = remember { FocusRequester() }
    val cFocus = remember { FocusRequester() }
    val dFocus = remember { FocusRequester() }
    val marksFocus = remember { FocusRequester() }

    LaunchedEffect(sessionAddedCount) {
        runCatching { qFocus.requestFocus() }
    }

    val totalAfterAdd = startingQuestionCount + sessionAddedCount
    val nextNumber = totalAfterAdd + 1
    val atLimit = totalAfterAdd >= ExamDomainHelpers.MAX_EXAM_QUESTIONS

    fun submitCurrent(resetFields: Boolean) {
        if (atLimit) {
            validationError = "Maximum ${ExamDomainHelpers.MAX_EXAM_QUESTIONS} questions reached for this exam."
            return
        }
        val cleanQ = questionText.trim()
        val cleanQBn = questionBnText.trim()
        if (cleanQ.isBlank() && cleanQBn.isBlank()) {
            validationError = "Enter question text before moving to the next question."
            return
        }
        val draft = when (subjectMode) {
            SubjectLanguageMode.BENGALI_SUBJECT -> QuestionDraft(
                id = "q_${UUID.randomUUID().toString().take(8)}",
                questionEn = "",
                questionBn = cleanQBn.ifBlank { cleanQ },
                optionAEn = "",
                optionABn = optA.trim().ifBlank { "বিকল্প ক" },
                optionBEn = "",
                optionBBn = optB.trim().ifBlank { "বিকল্প খ" },
                optionCEn = "",
                optionCBn = optC.trim().ifBlank { "বিকল্প গ" },
                optionDEn = "",
                optionDBn = optD.trim().ifBlank { "বিকল্প ঘ" },
                correctOption = correctOption,
                marks = marksText.toIntOrNull()?.coerceIn(1, 100) ?: 1,
                questionNumber = nextNumber,
                sourcePage = 0,
                ocrConfidence = 1.0f,
                origin = "bulk"
            )
            SubjectLanguageMode.ENGLISH_SUBJECT -> QuestionDraft(
                id = "q_${UUID.randomUUID().toString().take(8)}",
                questionEn = cleanQ.ifBlank { cleanQBn },
                questionBn = "",
                optionAEn = optA.trim().ifBlank { "Option A" },
                optionABn = "",
                optionBEn = optB.trim().ifBlank { "Option B" },
                optionBBn = "",
                optionCEn = optC.trim().ifBlank { "Option C" },
                optionCBn = "",
                optionDEn = optD.trim().ifBlank { "Option D" },
                optionDBn = "",
                correctOption = correctOption,
                marks = marksText.toIntOrNull()?.coerceIn(1, 100) ?: 1,
                questionNumber = nextNumber,
                sourcePage = 0,
                ocrConfidence = 1.0f,
                origin = "bulk"
            )
            SubjectLanguageMode.GENERAL -> QuestionDraft(
                id = "q_${UUID.randomUUID().toString().take(8)}",
                questionEn = cleanQ.ifBlank { cleanQBn },
                questionBn = cleanQBn,
                optionAEn = optA.trim().ifBlank { "Option A" },
                optionABn = "",
                optionBEn = optB.trim().ifBlank { "Option B" },
                optionBBn = "",
                optionCEn = optC.trim().ifBlank { "Option C" },
                optionCBn = "",
                optionDEn = optD.trim().ifBlank { "Option D" },
                optionDBn = "",
                correctOption = correctOption,
                marks = marksText.toIntOrNull()?.coerceIn(1, 100) ?: 1,
                questionNumber = nextNumber,
                sourcePage = 0,
                ocrConfidence = 1.0f,
                origin = "bulk"
            )
        }
        onAddQuestion(draft, alsoSaveToBank, bankSetName)
        sessionAddedCount += 1
        validationError = null
        lastAddedFeedback = "Saved Q#$nextNumber! Ready for Q#${nextNumber + 1}."
        if (resetFields) {
            questionText = ""
            questionBnText = ""
            optA = ""
            optB = ""
            optC = ""
            optD = ""
            // Keep marks and bank toggle for rapid repeat entry
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ObsidianCard,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SkyBluePrimary.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 700.dp)
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Bulk Manual Question Entry",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Fast sequential entry • Keyboard Next ready",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Bulk Entry", tint = TextPrimary)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        text = "Entering Q#$nextNumber",
                        color = SkyBlueBright,
                        containerColor = SkyBlueMuted
                    )
                    StatusBadge(
                        text = "$sessionAddedCount added in batch",
                        color = EmeraldPass,
                        containerColor = EmeraldContainer
                    )
                }

                if (lastAddedFeedback != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = EmeraldContainer,
                        border = BorderStroke(1.dp, EmeraldPass.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = EmeraldPass, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(lastAddedFeedback.orEmpty(), color = EmeraldPass, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (validationError != null) {
                    Text(
                        text = validationError.orEmpty(),
                        color = RoseAlert,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (subjectMode != SubjectLanguageMode.BENGALI_SUBJECT) {
                    OutlinedTextField(
                        value = questionText,
                        onValueChange = {
                            questionText = it
                            validationError = null
                        },
                        label = { Text("Question $nextNumber *") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { runCatching { aFocus.requestFocus() } }),
                        colors = bulkFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(qFocus)
                            .testTag("bulk_question_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (subjectMode) {
                        SubjectLanguageMode.GENERAL -> {
                            TextButton(
                                onClick = { showBengaliField = !showBengaliField },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(if (showBengaliField) "Hide Bengali Field" else "+ Add Bengali (বাংলা) Question")
                            }
                        }
                        SubjectLanguageMode.BENGALI_SUBJECT -> {
                            Text(
                                text = "শুধুমাত্র বাংলা প্রশ্ন (Bengali Mode)",
                                style = MaterialTheme.typography.labelMedium,
                                color = SkyBlueBright
                            )
                        }
                        SubjectLanguageMode.ENGLISH_SUBJECT -> {
                            Text(
                                text = "English Only Mode",
                                style = MaterialTheme.typography.labelMedium,
                                color = SkyBlueBright
                            )
                        }
                    }
                    OutlinedTextField(
                        value = marksText,
                        onValueChange = { marksText = it.filter { ch -> ch.isDigit() } },
                        label = { Text(if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "নম্বর" else "Marks") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        colors = bulkFieldColors(),
                        modifier = Modifier
                            .width(96.dp)
                            .focusRequester(marksFocus)
                            .testTag("bulk_marks_input")
                    )
                }

                if (showBengaliField && subjectMode != SubjectLanguageMode.ENGLISH_SUBJECT) {
                    OutlinedTextField(
                        value = questionBnText,
                        onValueChange = {
                            questionBnText = it
                            validationError = null
                        },
                        label = { Text("প্রশ্ন $nextNumber (বাংলা)") },
                        colors = bulkFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .let { mod ->
                                if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) {
                                    mod.focusRequester(qFocus).testTag("bulk_question_input")
                                } else {
                                    mod
                                }
                            }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = optA,
                        onValueChange = { optA = it },
                        label = { Text(if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "বিকল্প ক (A)" else "Option A") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { runCatching { bFocus.requestFocus() } }),
                        colors = bulkFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(aFocus)
                            .testTag("bulk_option_a_input")
                    )
                    OutlinedTextField(
                        value = optB,
                        onValueChange = { optB = it },
                        label = { Text(if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "বিকল্প খ (B)" else "Option B") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { runCatching { cFocus.requestFocus() } }),
                        colors = bulkFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(bFocus)
                            .testTag("bulk_option_b_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = optC,
                        onValueChange = { optC = it },
                        label = { Text(if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "বিকল্প গ (C)" else "Option C") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { runCatching { dFocus.requestFocus() } }),
                        colors = bulkFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(cFocus)
                            .testTag("bulk_option_c_input")
                    )
                    OutlinedTextField(
                        value = optD,
                        onValueChange = { optD = it },
                        label = { Text(if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "বিকল্প ঘ (D)" else "Option D") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { runCatching { marksFocus.requestFocus() } }),
                        colors = bulkFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(dFocus)
                            .testTag("bulk_option_d_input")
                    )
                }

                Text("Correct Answer Key", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("A", "B", "C", "D").forEach { key ->
                        val selected = correctOption == key
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) EmeraldContainer else ObsidianElevated,
                            border = BorderStroke(1.dp, if (selected) EmeraldPass else ObsidianBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clickable { correctOption = key }
                                .testTag("bulk_key_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = key,
                                    color = if (selected) EmeraldPass else TextSecondary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianElevated,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Also Save to Question Bank", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                Text(
                                    text = "${defaultSubject.ifBlank { "General" }} • ${defaultSemester.ifBlank { "Semester 1" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                            Switch(
                                checked = alsoSaveToBank,
                                onCheckedChange = { alsoSaveToBank = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianBlack,
                                    checkedTrackColor = SkyBluePrimary
                                )
                            )
                        }
                        if (alsoSaveToBank) {
                            OutlinedTextField(
                                value = bankSetName,
                                onValueChange = { bankSetName = it },
                                label = { Text("Question Set Name") },
                                singleLine = true,
                                colors = bulkFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { submitCurrent(resetFields = true) },
                        enabled = !atLimit,
                        border = BorderStroke(1.dp, SkyBluePrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("bulk_add_another_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyBlueBright)
                        Spacer(Modifier.width(4.dp))
                        Text("Add Another Question", color = SkyBlueBright, maxLines = 1)
                    }

                    Button(
                        onClick = { submitCurrent(resetFields = true) },
                        enabled = !atLimit,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SkyBluePrimary,
                            contentColor = ObsidianBlack
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("bulk_next_question_button")
                    ) {
                        Text("Next Question", fontWeight = FontWeight.Bold, maxLines = 1)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("bulk_done_button")
                ) {
                    Text(
                        text = if (sessionAddedCount > 0) "Done & Review ($sessionAddedCount Added)" else "Close",
                        color = EmeraldPass,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun bulkFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = SkyBluePrimary,
    unfocusedBorderColor = ObsidianBorder,
    focusedLabelColor = SkyBlueBright,
    unfocusedLabelColor = TextMuted
)
