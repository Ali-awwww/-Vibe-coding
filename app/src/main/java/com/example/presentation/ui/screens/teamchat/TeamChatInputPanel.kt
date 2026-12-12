package com.example.presentation.ui.screens.teamchat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.*
import com.example.ui.theme.VibeDesignTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TeamChatInputPanel(
    teams: List<ModelTeam>,
    selectedTeam: ModelTeam?,
    projects: List<Project>,
    selectedProject: Project?,
    taskPrompt: String,
    attachedFiles: List<AttachedFileContext>,
    currentExecution: TeamExecution?,
    isExecuting: Boolean,
    isPaused: Boolean,
    onSelectTeam: (ModelTeam) -> Unit,
    onSelectProject: (Project?) -> Unit,
    onTaskPromptChange: (String) -> Unit,
    onOpenAttachDialog: () -> Unit,
    onRemoveAttachedFile: (Int) -> Unit,
    onSendTask: () -> Unit,
    onEstimateTask: () -> Unit,
    onPauseTeam: () -> Unit,
    onResumeTeam: () -> Unit,
    onStopTeam: () -> Unit,
    onRetryFailed: () -> Unit,
    onOpenAssignDialog: () -> Unit,
    onOpenChangeAgentDialog: () -> Unit,
    onOpenInstructionDialog: () -> Unit,
    onReviewResultClick: () -> Unit
) {
    var expandedTeamMenu by remember { mutableStateOf(false) }
    var expandedProjectMenu by remember { mutableStateOf(false) }

    val quickTaskTemplates = remember {
        listOf(
            "إصلاح توقف مفاجئ" to "ابحث عن سبب توقف التطبيق فجأة وأصلحه، ثم تحقق أن المشكلة انتهت",
            "مراجعة شاملة" to "راجع التطبيق كاملاً واكتشف الأخطاء ومشكلات الأمان ثم أصلح الأهم أولاً",
            "مزامنة سحابية" to "ابنِ مزامنة سحابية موثوقة تحفظ البيانات وتعمل عند عودة الاتصال",
            "تحسين البيانات" to "نظّم حفظ البيانات في التطبيق واختبره جيداً دون فقدان أي بيانات"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = if (selectedTeam == null) "اختر فريقاً، ثم اكتب المهمة وأرسلها" else "اكتب المهمة ثم أرسلها إلى الفريق",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = VibeDesignTokens.Color.TextPrimary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                OutlinedCard(
                    onClick = { expandedTeamMenu = true },
                    colors = CardDefaults.outlinedCardColors(containerColor = VibeDesignTokens.Color.SpacePanel),
                    border = BorderStroke(1.dp, VibeDesignTokens.Color.Cyan.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("select_team_dropdown_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("الفريق", style = MaterialTheme.typography.labelSmall, color = VibeDesignTokens.Color.TextMuted)
                            Text(
                                text = selectedTeam?.name ?: "اختر الفريق",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = VibeDesignTokens.Color.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = VibeDesignTokens.Color.Cyan)
                    }
                }

                DropdownMenu(
                    expanded = expandedTeamMenu,
                    onDismissRequest = { expandedTeamMenu = false }
                ) {
                    teams.forEach { team ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(team.name, fontWeight = FontWeight.Bold)
                                    Text("${team.members.size} أعضاء • ${team.collaborationStyle.labelAr}", style = MaterialTheme.typography.labelSmall)
                                }
                            },
                            onClick = {
                                onSelectTeam(team)
                                expandedTeamMenu = false
                            }
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                OutlinedCard(
                    onClick = { expandedProjectMenu = true },
                    colors = CardDefaults.outlinedCardColors(containerColor = VibeDesignTokens.Color.SpacePanel),
                    border = BorderStroke(1.dp, VibeDesignTokens.Color.Violet.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("select_project_dropdown_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("المشروع", style = MaterialTheme.typography.labelSmall, color = VibeDesignTokens.Color.TextMuted)
                            Text(
                                text = selectedProject?.name ?: "بدون مشروع",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = VibeDesignTokens.Color.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = VibeDesignTokens.Color.Violet)
                    }
                }

                DropdownMenu(
                    expanded = expandedProjectMenu,
                    onDismissRequest = { expandedProjectMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("بدون مشروع") },
                        onClick = {
                            onSelectProject(null)
                            expandedProjectMenu = false
                        }
                    )
                    projects.forEach { project ->
                        DropdownMenuItem(
                            text = { Text(project.name, fontWeight = FontWeight.Bold) },
                            onClick = {
                                onSelectProject(project)
                                expandedProjectMenu = false
                            }
                        )
                    }
                }
            }
        }

        Text("أفكار سريعة للمهمة", style = MaterialTheme.typography.labelSmall, color = VibeDesignTokens.Color.TextMuted)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(quickTaskTemplates.size) { idx ->
                val (templateLabel, template) = quickTaskTemplates[idx]
                SuggestionChip(
                    onClick = { onTaskPromptChange(template) },
                    label = { Text(templateLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                    icon = { Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(14.dp), tint = VibeDesignTokens.Color.Cyan) }
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
            colors = CardDefaults.cardColors(containerColor = VibeDesignTokens.Color.SpacePanel),
            border = BorderStroke(1.dp, VibeDesignTokens.Color.Cyan.copy(alpha = 0.28f))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ما المهمة؟", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = VibeDesignTokens.Color.TextPrimary)
                    if (taskPrompt.isNotEmpty()) {
                        TextButton(
                            onClick = { onTaskPromptChange("") },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("مسح", style = MaterialTheme.typography.labelSmall, color = VibeDesignTokens.Color.Cyan)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = taskPrompt,
                    onValueChange = onTaskPromptChange,
                    placeholder = { Text("اكتب ما تريد من الفريق إنجازه…") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 220.dp)
                        .testTag("team_task_prompt_input"),
                    shape = RoundedCornerShape(VibeDesignTokens.Shape.Control)
                )

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp), tint = VibeDesignTokens.Color.Cyan)
                        Spacer(Modifier.width(6.dp))
                        Text("الملفات المرفقة: ${attachedFiles.size}", style = MaterialTheme.typography.labelMedium, color = VibeDesignTokens.Color.TextPrimary)
                    }

                    TextButton(
                        onClick = onOpenAttachDialog,
                        modifier = Modifier.testTag("open_attach_dialog_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إرفاق ملف")
                    }
                }

                if (attachedFiles.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        itemsIndexed(attachedFiles) { index, file ->
                            // Display-only pill: the file name itself is not a
                            // button; removal is the explicit close button.
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
                                ) {
                                    Text(
                                        "${file.name} (${file.sizeBytes / 1024} كيلوبايت)",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    IconButton(
                                        onClick = { onRemoveAttachedFile(index) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "إزالة الملف", modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSendTask,
                    enabled = !isExecuting && selectedTeam != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VibeDesignTokens.Color.Cyan,
                        contentColor = VibeDesignTokens.Color.OnCyan
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .minimumInteractiveComponentSize()
                        .testTag("send_team_task_button")
                ) {
                    if (isExecuting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = VibeDesignTokens.Color.OnCyan, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("جارٍ التنفيذ...", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إرسال المهمة", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedButton(
                    onClick = onEstimateTask,
                    enabled = !isExecuting && selectedTeam != null,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("estimate_team_task_button")
                ) {
                    Icon(Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("معرفة الكلفة")
                }
            }

            // «التحكم في العمل» يظهر أثناء التنفيذ أو بعده فقط، لا قبله.
            if (isExecuting || isPaused || currentExecution != null) {
                Text(
                    text = "التحكم في العمل",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = VibeDesignTokens.Color.TextPrimary
                )

                Surface(
                    color = VibeDesignTokens.Color.SpacePanelRaised,
                    shape = RoundedCornerShape(VibeDesignTokens.Shape.Control),
                    border = BorderStroke(1.dp, VibeDesignTokens.Color.Grid),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onPauseTeam,
                            enabled = isExecuting && !isPaused,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = VibeDesignTokens.Color.Warning.copy(alpha = 0.22f)),
                            modifier = Modifier.testTag("pause_team_button")
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إيقاف مؤقت", style = MaterialTheme.typography.labelSmall)
                        }

                        FilledTonalButton(
                            onClick = onResumeTeam,
                            enabled = isPaused,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = VibeDesignTokens.Color.Cyan.copy(alpha = 0.22f)),
                            modifier = Modifier.testTag("resume_team_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("استكمال", style = MaterialTheme.typography.labelSmall)
                        }

                        FilledTonalButton(
                            onClick = onStopTeam,
                            enabled = isExecuting || isPaused,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = VibeDesignTokens.Color.Error.copy(alpha = 0.22f)),
                            modifier = Modifier.testTag("stop_team_button")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إيقاف", style = MaterialTheme.typography.labelSmall)
                        }

                        val hasFailed = currentExecution?.steps?.any { it.status == StepStatus.FAILED } == true
                        FilledTonalButton(
                            onClick = onRetryFailed,
                            enabled = hasFailed && !isExecuting,
                            modifier = Modifier.testTag("retry_failed_tasks_button")
                        ) {
                            Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إعادة المحاولة", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Text(
                text = "خيارات أخرى",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = VibeDesignTokens.Color.TextPrimary
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenAssignDialog,
                    enabled = selectedTeam != null,
                    modifier = Modifier.testTag("assign_task_button")
                ) {
                    Icon(Icons.Default.AssignmentInd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("مهمة لعضو", style = MaterialTheme.typography.labelSmall)
                }

                OutlinedButton(
                    onClick = onOpenChangeAgentDialog,
                    enabled = selectedTeam != null,
                    modifier = Modifier.testTag("change_agent_button")
                ) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تبديل النموذج", style = MaterialTheme.typography.labelSmall)
                }

                OutlinedButton(
                    onClick = onOpenInstructionDialog,
                    enabled = selectedTeam != null,
                    modifier = Modifier.testTag("send_instructions_button")
                ) {
                    Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("توجيه الفريق", style = MaterialTheme.typography.labelSmall)
                }

                Button(
                    onClick = onReviewResultClick,
                    enabled = currentExecution != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VibeDesignTokens.Color.Violet,
                        contentColor = VibeDesignTokens.Color.TextPrimary
                    ),
                    modifier = Modifier.testTag("review_results_button")
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("عرض النتيجة", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
