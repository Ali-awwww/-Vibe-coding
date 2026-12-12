package com.example.presentation.ui.screens.teams

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.model.*
import com.example.presentation.viewmodel.ModelTeamsUiState
import com.example.ui.theme.VibeDesignTokens

@Composable
internal fun CreateTeamWizard(
    uiState: ModelTeamsUiState,
    onUpdateInfo: (name: String, description: String, goal: String) -> Unit,
    onSelectCollaborationStyle: (CollaborationStyle) -> Unit,
    onUpdateSettings: (TeamSettings) -> Unit,
    onUpdateGovernance: (TeamGovernanceSettings) -> Unit,
    onAddMember: (AIModel, TeamRole) -> Unit,
    onRemoveMember: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onOpenModels: () -> Unit = {}
) {
    var showAdvanced by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .imePadding()
            .testTag("create_team_wizard_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TeamCyberPanel(
                modifier = Modifier.fillMaxWidth(),
                borderColor = VibeDesignTokens.Color.Violet.copy(alpha = 0.5f)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "أنشئ فريقك خطوة بخطوة",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = VibeDesignTokens.Color.TextPrimary
                    )
                    Text(
                        text = "اكتب اسم الفريق وهدفه، ثم اختر أعضاءه. ضبط العمل والتكلفة اختياري في الأسفل.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VibeDesignTokens.Color.TextMuted
                    )
                }
            }
        }

        item {
            TeamCyberPanel(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TeamSectionHeader(title = "اسم الفريق وهدفه", badge = "مطلوب")

                    OutlinedTextField(
                        value = uiState.newTeamName,
                        onValueChange = { onUpdateInfo(it, uiState.newTeamDescription, uiState.newTeamGoal) },
                        label = { Text("اسم الفريق (مطلوب)") },
                        isError = uiState.nameError != null,
                        supportingText = uiState.nameError?.let { msg -> { Text(msg) } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("team_name_input")
                    )

                    OutlinedTextField(
                        value = uiState.newTeamDescription,
                        onValueChange = { onUpdateInfo(uiState.newTeamName, it, uiState.newTeamGoal) },
                        label = { Text("وصف قصير (اختياري)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("team_description_input")
                    )

                    OutlinedTextField(
                        value = uiState.newTeamGoal,
                        onValueChange = { onUpdateInfo(uiState.newTeamName, uiState.newTeamDescription, it) },
                        label = { Text("ماذا تريد من الفريق؟") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("team_goal_input")
                    )
                }
            }
        }

        item {
            TeamSectionHeader(
                title = "أعضاء الفريق",
                badge = "${uiState.selectedMembers.size}"
            )
            if (uiState.membersError != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = uiState.membersError,
                    style = MaterialTheme.typography.bodySmall,
                    color = VibeDesignTokens.Color.Error,
                    modifier = Modifier.testTag("team_members_error_text")
                )
            }
        }

        if (uiState.selectedMembers.isEmpty()) {
            item {
                TeamCyberPanel(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = VibeDesignTokens.Color.Grid
                ) {
                    Text(
                        text = "لا أعضاء بعد. اختر نموذجاً من الأسفل وحدّد دوره.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VibeDesignTokens.Color.TextMuted
                    )
                }
            }
        } else {
            items(uiState.selectedMembers, key = { it.id }) { member ->
                val isConnected = member.providerId in uiState.connectedProviderIds
                TeamCyberPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("selected_member_${member.id}"),
                    borderColor = if (isConnected) VibeDesignTokens.Color.Success.copy(alpha = 0.4f) else VibeDesignTokens.Color.Warning.copy(alpha = 0.4f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Psychology,
                            contentDescription = null,
                            tint = if (isConnected) VibeDesignTokens.Color.Success else VibeDesignTokens.Color.Warning
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = member.name,
                                fontWeight = FontWeight.Bold,
                                color = VibeDesignTokens.Color.TextPrimary
                            )
                            Text(
                                text = "${member.role.labelAr} • ${if (isConnected) "متصل الآن" else "غير متصل بعد"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = VibeDesignTokens.Color.TextMuted
                            )
                        }
                        IconButton(
                            onClick = { onRemoveMember(member.id) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("remove_member_${member.id}")
                        ) {
                            Icon(Icons.Default.RemoveCircleOutline, contentDescription = "إزالة العضو", tint = VibeDesignTokens.Color.Error)
                        }
                    }
                }
            }
        }

        item {
            TeamSectionHeader(
                title = "اختر عضواً جديداً",
                badge = "${uiState.availableModels.size}"
            )
        }

        if (uiState.availableModels.isEmpty()) {
            item {
                TeamCyberPanel(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = VibeDesignTokens.Color.Warning.copy(alpha = 0.45f)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "لا نماذج جاهزة بعد. أضف نموذجاً أولاً من شاشة «نماذج الذكاء».",
                            style = MaterialTheme.typography.bodySmall,
                            color = VibeDesignTokens.Color.Warning
                        )
                        Button(
                            onClick = onOpenModels,
                            modifier = Modifier.fillMaxWidth().testTag("open_ai_models_button")
                        ) {
                            Text("افتح نماذج الذكاء")
                        }
                    }
                }
            }
        } else {
            items(uiState.availableModels, key = { it.id }) { model ->
                var showRoleDialog by remember { mutableStateOf(false) }
                val isProviderConnected = model.providerId in uiState.connectedProviderIds

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("available_model_card_${model.id}"),
                    onClick = { showRoleDialog = true },
                    shape = RoundedCornerShape(VibeDesignTokens.Shape.Control),
                    colors = CardDefaults.cardColors(containerColor = VibeDesignTokens.Color.SpacePanel),
                    border = BorderStroke(1.dp, VibeDesignTokens.Color.Cyan.copy(alpha = 0.25f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = model.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = VibeDesignTokens.Color.TextPrimary
                            )
                            Text(
                                text = "اضغط لاختيار دوره",
                                style = MaterialTheme.typography.labelSmall,
                                color = VibeDesignTokens.Color.TextMuted
                            )
                        }
                        StatusPill(
                            label = if (isProviderConnected) "متصل الآن" else "غير متصل",
                            accent = if (isProviderConnected) VibeDesignTokens.Color.Success else VibeDesignTokens.Color.Warning
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Default.AddCircleOutline, contentDescription = "اختر دور هذا النموذج", tint = VibeDesignTokens.Color.Cyan)
                    }
                }

                if (showRoleDialog) {
                    AlertDialog(
                        onDismissRequest = { showRoleDialog = false },
                        containerColor = VibeDesignTokens.Color.SpacePanelRaised,
                        title = {
                            Text(
                                text = "اختر دور ${model.name}",
                                color = VibeDesignTokens.Color.TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                                items(TeamRole.values()) { role ->
                                    TextButton(
                                        onClick = {
                                            onAddMember(model, role)
                                            showRoleDialog = false
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("pick_role_${role.name}")
                                    ) {
                                        Text(
                                            text = role.labelAr,
                                            textAlign = TextAlign.Start,
                                            color = VibeDesignTokens.Color.TextPrimary,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showRoleDialog = false }) {
                                Text("إلغاء", color = VibeDesignTokens.Color.TextMuted)
                            }
                        }
                    )
                }
            }
        }

        item {
            OutlinedButton(
                onClick = { showAdvanced = !showAdvanced },
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("create_team_advanced_toggle")
            ) {
                Icon(
                    if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (showAdvanced) "إخفاء خيارات العمل والتكلفة"
                    else "خيارات متقدمة (اختياري): طريقة العمل والتكلفة"
                )
            }
        }

        if (showAdvanced) {
        item {
            TeamSectionHeader(title = "طريقة عمل الفريق", badge = uiState.collaborationStyle.labelAr)
        }

        item {
            CollaborationStyleSelector(
                selectedStyle = uiState.collaborationStyle,
                onStyleSelected = onSelectCollaborationStyle
            )
        }

        item {
            TeamSettingsSection(
                settings = uiState.settings,
                onSettingsChanged = onUpdateSettings
            )
        }

        item {
            TeamGovernanceCreationSection(
                governance = uiState.governance,
                onGovernanceChanged = onUpdateGovernance
            )
        }

        }

    }

    // زر الإنشاء ثابت أسفل الشاشة دائماً، لا يحتاج تمريراً للوصول إليه.
    Surface(
        color = VibeDesignTokens.Color.SpacePanel,
        border = BorderStroke(1.dp, VibeDesignTokens.Color.Grid),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !uiState.isMutating,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("cancel_create_team_button")
                ) {
                    Text("إلغاء")
                }
                Button(
                    onClick = onSave,
                    enabled = !uiState.isMutating,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VibeDesignTokens.Color.Cyan,
                        contentColor = VibeDesignTokens.Color.OnCyan
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .minimumInteractiveComponentSize()
                        .testTag("save_team_button")
                ) {
                    if (uiState.isMutating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = VibeDesignTokens.Color.OnCyan
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("أنشئ الفريق", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    }
}
