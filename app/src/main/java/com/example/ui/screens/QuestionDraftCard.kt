package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.QuestionDraft
import com.example.data.model.SubjectLanguageMode
import com.example.ui.components.ObsidianCardContainer
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldPass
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
fun QuestionDraftEditorCard(
    index: Int,
    draft: QuestionDraft,
    isTranslating: Boolean,
    subjectMode: SubjectLanguageMode = SubjectLanguageMode.GENERAL,
    languageViewFilter: String = "both", // "both" | "en" | "bn"
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    canMergeWithNext: Boolean = false,
    onUpdate: (QuestionDraft) -> Unit,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    onDuplicate: () -> Unit = {},
    onMergeWithNext: () -> Unit = {},
    onSaveToBank: () -> Unit = {},
    onTranslate: () -> Unit,
    onRemove: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val startsBlank = draft.questionEn.isBlank() && draft.questionBn.isBlank()
    var isExpanded by remember(draft.id) { mutableStateOf(startsBlank) }
    var showBengaliFields by remember(draft.id, subjectMode, languageViewFilter) {
        mutableStateOf(
            subjectMode == SubjectLanguageMode.BENGALI_SUBJECT ||
                languageViewFilter == "bn" ||
                draft.questionBn.isNotBlank()
        )
    }

    val effectiveView = when (subjectMode) {
        SubjectLanguageMode.BENGALI_SUBJECT -> "bn"
        SubjectLanguageMode.ENGLISH_SUBJECT -> "en"
        SubjectLanguageMode.GENERAL -> languageViewFilter
    }

    ObsidianCardContainer {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusBadge(
                    text = "Q${index + 1}",
                    color = SkyBlueBright,
                    containerColor = SkyBlueMuted
                )
                if (draft.questionNumber > 0 && draft.questionNumber != index + 1) {
                    StatusBadge(
                        text = "#${draft.questionNumber}",
                        color = TextPrimary,
                        containerColor = ObsidianCard
                    )
                }
                if (draft.correctOption in listOf("A", "B", "C", "D")) {
                    StatusBadge(
                        text = "Key: ${draft.correctOption}",
                        color = EmeraldPass,
                        containerColor = EmeraldContainer
                    )
                } else {
                    StatusBadge(
                        text = "Select Key",
                        color = AmberWarn,
                        containerColor = AmberContainer
                    )
                }
                if (draft.sourcePage > 0) {
                    val confPct = (draft.ocrConfidence * 100).toInt().coerceIn(10, 100)
                    val isLow = draft.ocrConfidence < 0.78f
                    StatusBadge(
                        text = "P${draft.sourcePage} • $confPct%",
                        color = if (isLow) AmberWarn else TextSecondary,
                        containerColor = if (isLow) AmberContainer else ObsidianCard
                    )
                } else if (draft.origin == "bank") {
                    StatusBadge(
                        text = "Bank",
                        color = SkyBlueBright,
                        containerColor = SkyBlueMuted
                    )
                } else if (draft.origin == "bulk") {
                    StatusBadge(
                        text = "Bulk",
                        color = EmeraldPass,
                        containerColor = EmeraldContainer
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { isExpanded = !isExpanded },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Filled.Check else Icons.Filled.Edit,
                        contentDescription = if (isExpanded) "Done editing" else "Edit text",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isExpanded) "Done" else "Edit")
                }
                if (subjectMode == SubjectLanguageMode.GENERAL) {
                    IconButton(
                        onClick = onTranslate,
                        enabled = !isTranslating,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("translate_q_${draft.id}")
                    ) {
                        Icon(Icons.Filled.Translate, contentDescription = "AI Translate EN/BN", tint = SkyBlueBright)
                    }
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_q_${draft.id}")
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete Question", tint = RoseAlert)
                }
            }
        }

        // Secondary Quick Actions Bar (Reorder, Duplicate, Merge Split OCR Question, Save to Question Bank)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onMoveUp,
                enabled = canMoveUp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("move_up_${draft.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = "Move question up",
                    tint = if (canMoveUp) TextPrimary else TextMuted.copy(alpha = 0.35f)
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("move_down_${draft.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Move question down",
                    tint = if (canMoveDown) TextPrimary else TextMuted.copy(alpha = 0.35f)
                )
            }
            TextButton(
                onClick = onDuplicate,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("duplicate_${draft.id}")
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp), tint = SkyBlueBright)
                Spacer(Modifier.width(4.dp))
                Text("Duplicate", color = SkyBlueBright, style = MaterialTheme.typography.labelMedium)
            }
            if (canMergeWithNext) {
                TextButton(
                    onClick = onMergeWithNext,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("merge_next_${draft.id}")
                ) {
                    Icon(Icons.Filled.MergeType, contentDescription = null, modifier = Modifier.size(16.dp), tint = AmberWarn)
                    Spacer(Modifier.width(4.dp))
                    Text("Merge Next", color = AmberWarn, style = MaterialTheme.typography.labelMedium)
                }
            }
            TextButton(
                onClick = onSaveToBank,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_q_bank_${draft.id}")
            ) {
                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(15.dp), tint = EmeraldPass)
                Spacer(Modifier.width(4.dp))
                Text("Save Bank", color = EmeraldPass, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (!isExpanded) {
            when (effectiveView) {
                "bn" -> {
                    val bnStem = draft.questionBn.ifBlank {
                        if (subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "প্রশ্ন লিখুন" else "(বাংলা অনুবাদ নেই — Sync বা Edit চাপুন)"
                    }
                    Text(
                        text = bnStem,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (draft.questionBn.isNotBlank()) TextPrimary else AmberWarn,
                        fontWeight = FontWeight.Medium
                    )
                }
                "en" -> {
                    val enStem = draft.questionEn.ifBlank {
                        if (subjectMode == SubjectLanguageMode.ENGLISH_SUBJECT) "Untitled question" else "(English version missing — tap Sync or Edit)"
                    }
                    Text(
                        text = enStem,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (draft.questionEn.isNotBlank()) TextPrimary else AmberWarn,
                        fontWeight = FontWeight.Medium
                    )
                }
                else -> {
                    val mainStem = draft.questionEn.ifBlank { draft.questionBn }.ifBlank { "Untitled question" }
                    Text(
                        text = mainStem,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    if (draft.questionBn.isNotBlank() && draft.questionEn.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = draft.questionBn,
                            style = MaterialTheme.typography.bodySmall,
                            color = SkyBlueBright,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            CompactOptionsGrid(
                draft = draft,
                effectiveView = effectiveView,
                onSelectCorrect = { chosen ->
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                    onUpdate(draft.copy(correctOption = chosen))
                }
            )
        } else {
            Spacer(Modifier.height(6.dp))
            val showEnFields = effectiveView != "bn"
            val showBnFields = when (effectiveView) {
                "en" -> false
                "bn" -> true
                else -> showBengaliFields
            }

            if (showEnFields) {
                OutlinedTextField(
                    value = draft.questionEn,
                    onValueChange = { onUpdate(draft.copy(questionEn = it)) },
                    label = { Text("Question (English)") },
                    colors = draftFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_q_en_${draft.id}")
                )
                Spacer(Modifier.height(8.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (subjectMode == SubjectLanguageMode.GENERAL && effectiveView == "both") {
                    TextButton(
                        onClick = { showBengaliFields = !showBengaliFields },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(if (showBengaliFields) "Hide Bengali (বাংলা) Fields" else "Edit Bengali (বাংলা) Version")
                    }
                } else {
                    Text(
                        text = if (effectiveView == "bn") "বাংলা প্রশ্ন ও বিকল্প" else "English Question & Options",
                        style = MaterialTheme.typography.labelMedium,
                        color = SkyBlueBright
                    )
                }
                OutlinedTextField(
                    value = draft.marks.toString(),
                    onValueChange = { txt ->
                        onUpdate(draft.copy(marks = txt.toIntOrNull()?.coerceIn(1, 100) ?: 1))
                    },
                    label = { Text(if (effectiveView == "bn" && subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) "নম্বর" else "Marks") },
                    singleLine = true,
                    colors = draftFieldColors(),
                    modifier = Modifier.width(90.dp)
                )
            }

            if (showBnFields) {
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = draft.questionBn,
                    onValueChange = { onUpdate(draft.copy(questionBn = it)) },
                    label = { Text("বাংলা প্রশ্ন") },
                    colors = draftFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_q_bn_${draft.id}")
                )
            }

            Spacer(Modifier.height(10.dp))
            OptionEditorRow("A", "ক", draft.optionAEn, draft.optionABn, showEnFields, showBnFields,
                onEn = { onUpdate(draft.copy(optionAEn = it)) },
                onBn = { onUpdate(draft.copy(optionABn = it)) }
            )
            OptionEditorRow("B", "খ", draft.optionBEn, draft.optionBBn, showEnFields, showBnFields,
                onEn = { onUpdate(draft.copy(optionBEn = it)) },
                onBn = { onUpdate(draft.copy(optionBBn = it)) }
            )
            OptionEditorRow("C", "গ", draft.optionCEn, draft.optionCBn, showEnFields, showBnFields,
                onEn = { onUpdate(draft.copy(optionCEn = it)) },
                onBn = { onUpdate(draft.copy(optionCBn = it)) }
            )
            OptionEditorRow("D", "ঘ", draft.optionDEn, draft.optionDBn, showEnFields, showBnFields,
                onEn = { onUpdate(draft.copy(optionDEn = it)) },
                onBn = { onUpdate(draft.copy(optionDBn = it)) }
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = if (effectiveView == "bn" && subjectMode == SubjectLanguageMode.BENGALI_SUBJECT) {
                "সঠিক উত্তর * (নম্বর: ${draft.marks})"
            } else {
                "Correct Answer * (Marks: ${draft.marks})"
            },
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("A", "B", "C", "D").forEach { key ->
                val selected = draft.correctOption == key
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) EmeraldContainer else ObsidianElevated,
                    border = BorderStroke(1.dp, if (selected) EmeraldPass else ObsidianBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            onUpdate(draft.copy(correctOption = key))
                        }
                        .testTag("draft_key_${draft.id}_$key")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = key,
                            color = if (selected) EmeraldPass else TextSecondary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactOptionsGrid(
    draft: QuestionDraft,
    effectiveView: String,
    onSelectCorrect: (String) -> Unit
) {
    fun pickOpt(en: String, bn: String): String = when (effectiveView) {
        "bn" -> bn.ifBlank { if (en.isNotBlank()) en else "—" }
        "en" -> en.ifBlank { if (bn.isNotBlank()) bn else "—" }
        else -> en.ifBlank { bn }
    }
    val items = listOf(
        Triple("A", if (effectiveView == "bn") "ক" else "A", pickOpt(draft.optionAEn, draft.optionABn)),
        Triple("B", if (effectiveView == "bn") "খ" else "B", pickOpt(draft.optionBEn, draft.optionBBn)),
        Triple("C", if (effectiveView == "bn") "গ" else "C", pickOpt(draft.optionCEn, draft.optionCBn)),
        Triple("D", if (effectiveView == "bn") "ঘ" else "D", pickOpt(draft.optionDEn, draft.optionDBn))
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { (key, displayKey, optText) ->
                    val isSelected = draft.correctOption == key
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) EmeraldContainer.copy(alpha = 0.65f) else ObsidianCard.copy(alpha = 0.7f),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) EmeraldPass.copy(alpha = 0.7f) else ObsidianBorder.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectCorrect(key) }
                            .testTag("draft_compact_opt_${draft.id}_$key")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = "$displayKey) $optText",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) EmeraldPass else TextSecondary,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionEditorRow(
    key: String,
    bnKey: String,
    enText: String,
    bnText: String,
    showEnglish: Boolean,
    showBengali: Boolean,
    onEn: (String) -> Unit,
    onBn: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 3.dp)) {
        if (showEnglish) {
            OutlinedTextField(
                value = enText,
                onValueChange = onEn,
                label = { Text("Option $key (EN)") },
                singleLine = true,
                colors = draftFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (showBengali) {
            OutlinedTextField(
                value = bnText,
                onValueChange = onBn,
                label = { Text("বাংলা অপশন $bnKey ($key)") },
                singleLine = true,
                colors = draftFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun draftFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = SkyBluePrimary,
    unfocusedBorderColor = ObsidianBorder,
    focusedLabelColor = SkyBlueBright,
    unfocusedLabelColor = TextMuted
)
