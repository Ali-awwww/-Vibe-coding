package com.example.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.VibeDesignTokens
import com.example.util.PastedCrashAnalyzer
import com.example.util.PastedCrashExplanation
import com.example.util.PastedCrashKind

/**
 * قيمة فورية بلا حساب: الصق نص عطل فيُشرح بالعربية البسيطة فوراً على
 * الهاتف نفسه، ثم دعوة هادئة لإنشاء حساب. قرار واحد في الشاشة.
 */
@Composable
fun TryCrashScreen(
    isSignedIn: Boolean,
    onBack: () -> Unit,
    onCreateAccount: () -> Unit,
    onOpenDashboard: () -> Unit,
    initialText: String = ""
) {
    var text by rememberSaveable { mutableStateOf(initialText) }
    var analyzedText by rememberSaveable { mutableStateOf(initialText) }
    var showEmptyHint by rememberSaveable { mutableStateOf(false) }
    val explanation = remember(analyzedText) {
        if (analyzedText.isBlank()) null else PastedCrashAnalyzer.analyze(analyzedText)
    }
    val notRecognized = analyzedText.isNotBlank() && explanation == null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VibeDesignTokens.Color.SpaceBackground)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("try_crash_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.try_crash_back),
                    tint = VibeDesignTokens.Color.TextPrimary
                )
            }
            Text(
                text = stringResource(R.string.try_crash_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = VibeDesignTokens.Color.TextPrimary
            )
        }
        Text(
            text = stringResource(R.string.try_crash_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = VibeDesignTokens.Color.TextMuted
        )

        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                showEmptyHint = false
            },
            label = { Text(stringResource(R.string.try_crash_input_label)) },
            placeholder = { Text(stringResource(R.string.try_crash_input_hint)) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 150.dp)
                .testTag("try_crash_input"),
            minLines = 6,
            shape = RoundedCornerShape(VibeDesignTokens.Shape.Control),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = VibeDesignTokens.Color.TextPrimary,
                unfocusedTextColor = VibeDesignTokens.Color.TextPrimary,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedBorderColor = VibeDesignTokens.Color.Cyan,
                unfocusedBorderColor = VibeDesignTokens.Color.TextMuted.copy(alpha = 0.55f),
                focusedLabelColor = VibeDesignTokens.Color.Cyan,
                unfocusedLabelColor = VibeDesignTokens.Color.TextMuted,
                cursorColor = VibeDesignTokens.Color.Cyan
            )
        )
        if (showEmptyHint) {
            Text(
                text = stringResource(R.string.try_crash_empty_input),
                style = MaterialTheme.typography.bodySmall,
                color = VibeDesignTokens.Color.Warning,
                modifier = Modifier.testTag("try_crash_empty_hint")
            )
        }

        Button(
            onClick = {
                if (text.isBlank()) {
                    showEmptyHint = true
                } else {
                    analyzedText = text
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("try_crash_analyze_button"),
            colors = ButtonDefaults.buttonColors(
                containerColor = VibeDesignTokens.Color.Cyan,
                contentColor = VibeDesignTokens.Color.OnCyan
            )
        ) {
            Text(
                text = stringResource(R.string.try_crash_analyze_button),
                fontWeight = FontWeight.Bold
            )
        }
        OutlinedButton(
            onClick = {
                text = PastedCrashAnalyzer.SAMPLE_CRASH
                analyzedText = PastedCrashAnalyzer.SAMPLE_CRASH
                showEmptyHint = false
            },
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("try_crash_sample_button")
        ) {
            Text(
                text = stringResource(R.string.try_crash_sample_button),
                color = VibeDesignTokens.Color.TextPrimary
            )
        }

        if (notRecognized) {
            TryCrashCard(testTag = "try_crash_not_recognized") {
                Text(
                    text = stringResource(R.string.try_crash_not_recognized_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = VibeDesignTokens.Color.Warning
                )
                Text(
                    text = stringResource(R.string.try_crash_not_recognized_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = VibeDesignTokens.Color.TextPrimary
                )
            }
        }

        if (explanation != null) {
            TryCrashResult(explanation)
            TryCrashCard(testTag = "try_crash_next_step") {
                Text(
                    text = stringResource(R.string.try_crash_create_account_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = VibeDesignTokens.Color.TextPrimary
                )
                Text(
                    text = stringResource(
                        if (isSignedIn) R.string.try_crash_open_dashboard_body
                        else R.string.try_crash_create_account_body
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = VibeDesignTokens.Color.TextMuted
                )
                Button(
                    onClick = if (isSignedIn) onOpenDashboard else onCreateAccount,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("try_crash_next_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VibeDesignTokens.Color.Violet,
                        contentColor = VibeDesignTokens.Color.TextPrimary
                    )
                ) {
                    Text(
                        text = stringResource(
                            if (isSignedIn) R.string.try_crash_open_dashboard_button
                            else R.string.try_crash_create_account_button
                        ),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun TryCrashCard(testTag: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
        colors = CardDefaults.cardColors(containerColor = VibeDesignTokens.Color.SpacePanel)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) { content() }
    }
}

@Composable
private fun TryCrashResult(explanation: PastedCrashExplanation) {
    val (titleRes, causeRes, stepRes) = kindStrings(explanation.kind)
    TryCrashCard(testTag = "try_crash_result") {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = VibeDesignTokens.Color.TextPrimary
        )
        TryCrashSection(R.string.try_crash_cause_label, stringResource(causeRes))
        TryCrashSection(R.string.try_crash_first_step_label, stringResource(stepRes))
        if (explanation.location != null) {
            TryCrashSection(R.string.try_crash_location_label, explanation.location)
        }
        TryCrashSection(
            R.string.try_crash_technical_label,
            listOf(explanation.exceptionType, explanation.message)
                .filter { it.isNotBlank() }.joinToString(": ")
        )
        if (explanation.rootCauseType != null &&
            explanation.rootCauseType != explanation.exceptionType
        ) {
            TryCrashSection(R.string.try_crash_root_cause_label, explanation.rootCauseType)
        }
        Text(
            text = stringResource(R.string.try_crash_honesty_note),
            style = MaterialTheme.typography.bodySmall,
            color = VibeDesignTokens.Color.TextMuted
        )
    }
}

@Composable
private fun TryCrashSection(labelRes: Int, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = VibeDesignTokens.Color.Cyan
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = VibeDesignTokens.Color.TextPrimary
        )
    }
}

private fun kindStrings(kind: PastedCrashKind): Triple<Int, Int, Int> = when (kind) {
    PastedCrashKind.NULL_POINTER -> Triple(
        R.string.try_crash_kind_null_pointer_title,
        R.string.try_crash_kind_null_pointer_cause,
        R.string.try_crash_kind_null_pointer_step
    )
    PastedCrashKind.INDEX_OUT_OF_BOUNDS -> Triple(
        R.string.try_crash_kind_index_title,
        R.string.try_crash_kind_index_cause,
        R.string.try_crash_kind_index_step
    )
    PastedCrashKind.CLASS_CAST -> Triple(
        R.string.try_crash_kind_class_cast_title,
        R.string.try_crash_kind_class_cast_cause,
        R.string.try_crash_kind_class_cast_step
    )
    PastedCrashKind.ILLEGAL_STATE -> Triple(
        R.string.try_crash_kind_illegal_state_title,
        R.string.try_crash_kind_illegal_state_cause,
        R.string.try_crash_kind_illegal_state_step
    )
    PastedCrashKind.ILLEGAL_ARGUMENT -> Triple(
        R.string.try_crash_kind_illegal_argument_title,
        R.string.try_crash_kind_illegal_argument_cause,
        R.string.try_crash_kind_illegal_argument_step
    )
    PastedCrashKind.NUMBER_FORMAT -> Triple(
        R.string.try_crash_kind_number_format_title,
        R.string.try_crash_kind_number_format_cause,
        R.string.try_crash_kind_number_format_step
    )
    PastedCrashKind.ACTIVITY_NOT_FOUND -> Triple(
        R.string.try_crash_kind_activity_not_found_title,
        R.string.try_crash_kind_activity_not_found_cause,
        R.string.try_crash_kind_activity_not_found_step
    )
    PastedCrashKind.SECURITY -> Triple(
        R.string.try_crash_kind_security_title,
        R.string.try_crash_kind_security_cause,
        R.string.try_crash_kind_security_step
    )
    PastedCrashKind.NETWORK -> Triple(
        R.string.try_crash_kind_network_title,
        R.string.try_crash_kind_network_cause,
        R.string.try_crash_kind_network_step
    )
    PastedCrashKind.OUT_OF_MEMORY -> Triple(
        R.string.try_crash_kind_out_of_memory_title,
        R.string.try_crash_kind_out_of_memory_cause,
        R.string.try_crash_kind_out_of_memory_step
    )
    PastedCrashKind.STACK_OVERFLOW -> Triple(
        R.string.try_crash_kind_stack_overflow_title,
        R.string.try_crash_kind_stack_overflow_cause,
        R.string.try_crash_kind_stack_overflow_step
    )
    PastedCrashKind.VERSION_MISMATCH -> Triple(
        R.string.try_crash_kind_version_mismatch_title,
        R.string.try_crash_kind_version_mismatch_cause,
        R.string.try_crash_kind_version_mismatch_step
    )
    PastedCrashKind.INFLATE -> Triple(
        R.string.try_crash_kind_inflate_title,
        R.string.try_crash_kind_inflate_cause,
        R.string.try_crash_kind_inflate_step
    )
    PastedCrashKind.DATABASE -> Triple(
        R.string.try_crash_kind_database_title,
        R.string.try_crash_kind_database_cause,
        R.string.try_crash_kind_database_step
    )
    PastedCrashKind.CONCURRENT_MODIFICATION -> Triple(
        R.string.try_crash_kind_concurrent_title,
        R.string.try_crash_kind_concurrent_cause,
        R.string.try_crash_kind_concurrent_step
    )
    PastedCrashKind.TIMEOUT_ANR -> Triple(
        R.string.try_crash_kind_timeout_title,
        R.string.try_crash_kind_timeout_cause,
        R.string.try_crash_kind_timeout_step
    )
    PastedCrashKind.NATIVE -> Triple(
        R.string.try_crash_kind_native_title,
        R.string.try_crash_kind_native_cause,
        R.string.try_crash_kind_native_step
    )
    PastedCrashKind.UNKNOWN -> Triple(
        R.string.try_crash_kind_unknown_title,
        R.string.try_crash_kind_unknown_cause,
        R.string.try_crash_kind_unknown_step
    )
}
