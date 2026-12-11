package com.example.presentation.ui.screens.teamchat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ExecutionStep
import com.example.domain.model.ModelTeam
import com.example.domain.model.TeamInstruction

enum class InstructionType(val labelAr: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    TO_LEADER("توجيه القائد", Icons.Default.Psychology),
    TO_MEMBER("مهمة لعضو", Icons.Default.Person),
    BROADCAST("ملاحظة للفريق كله", Icons.Default.Campaign),
    REQUEST_REVIEW("طلب مراجعة", Icons.Default.FactCheck),
    RETRY_STEP("إعادة تنفيذ مهمة", Icons.Default.Replay)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamInstructionDialog(
    team: ModelTeam,
    steps: List<ExecutionStep>,
    onDismiss: () -> Unit,
    onSendInstruction: (TeamInstruction) -> Unit
) {
    var selectedType by remember { mutableStateOf(InstructionType.TO_LEADER) }
    var instructionText by remember { mutableStateOf("") }
    var selectedMemberId by remember { mutableStateOf(team.members.firstOrNull()?.id ?: "") }
    var selectedStepId by remember { mutableStateOf(steps.firstOrNull()?.id ?: "") }
    var critiqueFocus by remember { mutableStateOf("الأمان والأخطاء والحالات النادرة") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(selectedType.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("توجيه الفريق", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text("ماذا تريد؟", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InstructionType.values().forEach { type ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { selectedType = type; validationError = null },
                                leadingIcon = { Icon(type.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text(type.labelAr, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                when (selectedType) {
                    InstructionType.TO_LEADER -> {
                        item {
                            Text("توجيهك للقائد (${team.members.find { it.id == team.leaderMemberId }?.name ?: team.members.firstOrNull()?.name ?: "غير محدد"}):", style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.height(4.dp))
                            OutlinedTextField(
                                value = instructionText,
                                onValueChange = { instructionText = it; validationError = null },
                                placeholder = { Text("مثال: ركّز على الأمان واختبر النتيجة قبل إنهائها…") },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("instruction_leader_input")
                            )
                        }
                    }

                    InstructionType.TO_MEMBER -> {
                        item {
                            Text("اختر العضو:", style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.height(4.dp))
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(team.members) { member ->
                                    FilterChip(
                                        selected = selectedMemberId == member.id,
                                        onClick = { selectedMemberId = member.id },
                                        label = { Text("${member.name} (${member.role.labelAr})", style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = instructionText,
                                onValueChange = { instructionText = it; validationError = null },
                                label = { Text("ما المهمة؟") },
                                placeholder = { Text("اكتب ما تريد من هذا العضو إنجازه…") },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp).testTag("instruction_member_input")
                            )
                        }
                    }

                    InstructionType.BROADCAST -> {
                        item {
                            Text("ملاحظة للفريق كله:", style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.height(4.dp))
                            OutlinedTextField(
                                value = instructionText,
                                onValueChange = { instructionText = it; validationError = null },
                                placeholder = { Text("مثال: لا تستخدم حلولاً غير موثوقة، واختبر كل خطوة…") },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("instruction_broadcast_input")
                            )
                        }
                    }

                    InstructionType.REQUEST_REVIEW -> {
                        item {
                            Text("ما الذي تريد مراجعته؟", style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.height(4.dp))
                            OutlinedTextField(
                                value = critiqueFocus,
                                onValueChange = { critiqueFocus = it },
                                label = { Text("موضوع المراجعة") },
                                modifier = Modifier.fillMaxWidth().testTag("instruction_critique_focus_input")
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("سيراجع الفريق النتيجة ويرسل لك ملاحظاته.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    InstructionType.RETRY_STEP -> {
                        item {
                            if (steps.isEmpty()) {
                                Text("لا توجد مهمة سابقة لإعادتها.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("اختر المهمة:", style = MaterialTheme.typography.labelSmall)
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    steps.forEach { step ->
                                        FilterChip(
                                            selected = selectedStepId == step.id,
                                            onClick = { selectedStepId = step.id },
                                            label = { Text("${step.memberName}: ${step.task.take(40)}", style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (validationError != null) {
                    item {
                        Text(validationError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (selectedType) {
                        InstructionType.TO_LEADER -> {
                            if (instructionText.isBlank()) {
                                validationError = "اكتب توجيهك للقائد أولاً"
                                return@Button
                            }
                            onSendInstruction(TeamInstruction.ToLeader(instructionText))
                        }
                        InstructionType.TO_MEMBER -> {
                            if (instructionText.isBlank()) {
                                validationError = "اكتب المهمة أولاً"
                                return@Button
                            }
                            onSendInstruction(TeamInstruction.ToMember(selectedMemberId, instructionText))
                        }
                        InstructionType.BROADCAST -> {
                            if (instructionText.isBlank()) {
                                validationError = "اكتب الملاحظة أولاً"
                                return@Button
                            }
                            onSendInstruction(TeamInstruction.BroadcastAll(instructionText))
                        }
                        InstructionType.REQUEST_REVIEW -> {
                            onSendInstruction(TeamInstruction.RequestReview(critiqueFocus = critiqueFocus))
                        }
                        InstructionType.RETRY_STEP -> {
                            if (selectedStepId.isBlank()) {
                                validationError = "اختر المهمة أولاً"
                                return@Button
                            }
                            onSendInstruction(TeamInstruction.RetryStep(selectedStepId))
                        }
                    }
                },
                modifier = Modifier.testTag("confirm_send_instruction_button")
            ) {
                Text("إرسال")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
