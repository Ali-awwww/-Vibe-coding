package com.example.presentation.ui.screens.teamchat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AssignmentInd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ModelTeam

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectTaskAssignmentDialog(
    team: ModelTeam,
    onDismiss: () -> Unit,
    onConfirmAssign: (memberId: String, taskPrompt: String) -> Unit,
    initialMemberId: String? = null
) {
    var selectedMemberId by remember(initialMemberId) {
        mutableStateOf(
            team.members.firstOrNull { it.id == initialMemberId }?.id
                ?: team.members.firstOrNull()?.id ?: ""
        )
    }
    var taskPrompt by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AssignmentInd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("مهمة لعضو", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("اختر العضو:", style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(team.members) { member ->
                        FilterChip(
                            selected = selectedMemberId == member.id,
                            onClick = { selectedMemberId = member.id },
                            label = { Text(member.name, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                val targetMember = team.members.find { it.id == selectedMemberId }
                if (targetMember != null) {
                    Text("الدور: ${targetMember.role.labelAr} • النموذج: ${targetMember.modelId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }

                OutlinedTextField(
                    value = taskPrompt,
                    onValueChange = { taskPrompt = it; validationError = null },
                    label = { Text("ما المهمة؟") },
                    placeholder = { Text("اكتب ما تريد من هذا العضو إنجازه…") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp)
                        .testTag("direct_assign_task_prompt_input")
                )

                if (validationError != null) {
                    Text(validationError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedMemberId.isBlank()) {
                        validationError = "اختر العضو أولاً"
                        return@Button
                    }
                    if (taskPrompt.isBlank()) {
                        validationError = "اكتب المهمة أولاً"
                        return@Button
                    }
                    onConfirmAssign(selectedMemberId, taskPrompt)
                },
                modifier = Modifier.testTag("confirm_assign_task_button")
            ) {
                Text("بدء المهمة")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
