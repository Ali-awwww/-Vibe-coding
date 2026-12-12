package com.example.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.example.presentation.ui.components.MainBottomBar
import com.example.presentation.ui.components.MainSection
import com.example.presentation.ui.components.UpdateSection
import com.example.presentation.ui.components.navigateToMainSection
import com.example.presentation.viewmodel.DeleteAccountError
import com.example.presentation.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onSignOut: () -> Unit,
    navController: NavController
) {
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val deleteAccountState by viewModel.deleteAccountState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showSignOutDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var deleteConfirmText by remember { mutableStateOf("") }
    // التنبيهات: مفتاح واحد للعطل الجديد والملخص الصباحي معاً.
    val alertStore = remember { com.example.alerts.CrashAlertStore(context) }
    var alertsEnabled by remember { mutableStateOf(alertStore.enabled) }
    var notificationsAllowed by remember {
        mutableStateOf(com.example.alerts.CrashAlertNotifier.canNotify(context))
    }
    val notificationPermissionLauncher =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { granted ->
            notificationsAllowed = granted &&
                com.example.alerts.CrashAlertNotifier.canNotify(context)
        }

    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    val profileName = currentUser?.displayName?.takeIf(String::isNotBlank)
        ?: currentUser?.email?.substringBefore('@')?.takeIf(String::isNotBlank)
        ?: stringResource(
            if (currentUser == null) R.string.settings_profile_not_signed_in
            else R.string.settings_profile_name_unavailable
        )
    val profileEmail = currentUser?.email?.takeIf(String::isNotBlank)
        ?: stringResource(R.string.settings_profile_email_unavailable)
    val profileInitial = currentUser?.displayName?.takeIf(String::isNotBlank)?.firstOrNull()?.uppercaseChar()?.toString()
        ?: currentUser?.email?.takeIf(String::isNotBlank)?.firstOrNull()?.uppercaseChar()?.toString()
        ?: "—"
    val lastLoginValue = currentUser?.lastLoginAt?.takeIf { it > 0L }
        ?.let { dateFormat.format(Date(it)) }
        ?: stringResource(R.string.settings_last_login_unavailable)
    val sessionStatus = stringResource(
        if (currentUser != null) R.string.settings_authenticated_session
        else R.string.settings_no_active_session
    )

    Scaffold(
        bottomBar = {
            MainBottomBar(
                current = MainSection.SETTINGS,
                onSelect = { section -> navController.navigateToMainSection(section) }
            )
        },
        topBar = {
            // شاشة رئيسية بشريط سفلي: لا سهم رجوع.
            TopAppBar(
                title = { Text("الإعدادات") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Profile Card
            Text(stringResource(R.string.settings_profile_section_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    profileInitial,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                profileName,
                                modifier = Modifier.testTag("settings_profile_name"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                profileEmail,
                                modifier = Modifier.testTag("settings_profile_email"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!currentUser?.organization.isNullOrBlank()) {
                                Text(
                                    "الفريق: ${currentUser?.organization}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_last_login, lastLoginValue),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(end = 8.dp).testTag("settings_last_login"),
                            color = MaterialTheme.colorScheme.outline
                        )

                        Surface(
                            color = if (currentUser != null) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(if (currentUser != null) Icons.Default.VerifiedUser else Icons.Default.Info, null, modifier = Modifier.size(14.dp))
                                Text(
                                    sessionStatus,
                                    modifier = Modifier.testTag("settings_session_status"),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // Security & Privacy System Status
            Text("حماية حسابك وبياناتك", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SecurityStatusRow(
                        title = "حماية مفاتيحك السرية",
                        description = "محفوظة مشفّرة ولا تظهر لأحد",
                        statusText = "مفعّلة",
                        isGood = true
                    )
                    HorizontalDivider()
                    SecurityStatusRow(
                        title = "خصوصية مشاريعك",
                        description = "لا يراها إلا أنت ومن تسمح له",
                        statusText = "محمي",
                        isGood = true
                    )
                    HorizontalDivider()
                    SecurityStatusRow(
                        title = "إخفاء البيانات الشخصية",
                        description = stringResource(R.string.settings_pii_scrubbing_description),
                        statusText = stringResource(R.string.settings_pii_scrubbing_status),
                        isGood = false,
                        isNeutral = true
                    )
                    HorizontalDivider()
                    SecurityStatusRow(
                        title = "التأكد من مصدر التنبيهات",
                        description = "نتحقق أن كل تنبيه جاء من مصدره الحقيقي",
                        statusText = "مفعّل",
                        isGood = true
                    )
                    HorizontalDivider()
                    SecurityStatusRow(
                        title = "منع الإغراق بالطلبات",
                        description = stringResource(R.string.settings_rate_limit_description),
                        statusText = stringResource(R.string.settings_rate_limit_status),
                        isGood = false,
                        isNeutral = true
                    )
                }
            }

            // Developer Sandbox
            Text("تجربة آمنة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "بيانات التجربة متوقفة الآن حتى لا تختلط ببياناتك الحقيقية. لن تصل أي بيانات تجريبية إلى مشاريعك.",
                        modifier = Modifier.fillMaxWidth().testTag("settings_sandbox_disabled"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = { navController.navigate(com.example.presentation.navigation.Screen.ProductQualityCenter) },
                        modifier = Modifier.fillMaxWidth().testTag("settings_open_quality_center")
                    ) {
                        Icon(Icons.Default.FactCheck, null)
                        Spacer(Modifier.width(8.dp))
                        Text("فحص جودة التطبيق قبل النشر")
                    }

                }
            }


            Spacer(Modifier.height(16.dp))

            // تطبيقاتنا
            Button(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://apps-showcase.pages.dev")).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }) }, modifier = Modifier.fillMaxWidth().testTag("settings_open_our_apps")) { Icon(Icons.Default.Apps, null); Spacer(Modifier.width(8.dp)); Text("تطبيقاتنا") }
        UpdateSection()

            // Share the app (honest growth: no popups, no invented store link).
            // The rate button appears only when a real store URL is configured
            // in settings_store_url after publishing; until then it stays hidden
            // and the share text carries no link at all.
            Text(
                stringResource(R.string.settings_share_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        stringResource(R.string.settings_share_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val storeUrl = stringResource(R.string.settings_store_url).trim()
                        .takeIf { it.startsWith("https://") }
                    val shareText = stringResource(R.string.settings_share_text) +
                        (storeUrl?.let { "\n$it" } ?: "")
                    val shareChooserTitle =
                        stringResource(R.string.settings_share_chooser_title)

                    Button(
                        onClick = {
                            val sendIntent = android.content.Intent(
                                android.content.Intent.ACTION_SEND
                            ).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                            }
                            runCatching {
                                context.startActivity(
                                    android.content.Intent.createChooser(
                                        sendIntent,
                                        shareChooserTitle
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("settings_share_button")
                    ) {
                        Icon(Icons.Default.Share, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_share_button))
                    }

                    if (storeUrl != null) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(storeUrl)
                                        ).apply {
                                            addFlags(
                                                android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                                            )
                                        }
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                                .testTag("settings_rate_button")
                        ) {
                            Icon(Icons.Default.Star, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_rate_button))
                        }
                    }
                }
            }

            // التنبيهات: عطل مهم جديد وملخص صباحي، بمفتاح واحد واضح.
            Text(
                stringResource(R.string.settings_alerts_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        stringResource(R.string.settings_alerts_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.settings_alerts_switch),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Switch(
                            checked = alertsEnabled,
                            onCheckedChange = { enabled ->
                                alertsEnabled = enabled
                                alertStore.enabled = enabled
                                if (enabled) {
                                    com.example.alerts.CrashAlertScheduler.schedule(
                                        context,
                                        reanchorMorning = true
                                    )
                                    if (android.os.Build.VERSION.SDK_INT >=
                                        android.os.Build.VERSION_CODES.TIRAMISU &&
                                        !notificationsAllowed
                                    ) {
                                        notificationPermissionLauncher.launch(
                                            android.Manifest.permission.POST_NOTIFICATIONS
                                        )
                                    }
                                } else {
                                    com.example.alerts.CrashAlertScheduler.cancel(context)
                                }
                            },
                            modifier = Modifier.testTag("settings_alerts_switch")
                        )
                    }
                    if (alertsEnabled && !notificationsAllowed) {
                        Text(
                            stringResource(R.string.settings_alerts_permission_denied),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("settings_alerts_permission_denied")
                        )
                    }
                }
            }

            // نماذج ومفاتيح الذكاء: مدخل مباشر من الإعدادات.
            Text(
                stringResource(R.string.settings_ai_models_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        stringResource(R.string.settings_ai_models_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            navController.navigate(
                                com.example.presentation.navigation.Screen.AIModels
                            )
                        },
                        modifier = Modifier.fillMaxWidth().testTag("settings_open_ai_models")
                    ) {
                        Icon(Icons.Default.Psychology, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_ai_models_title))
                    }
                }
            }

            // Sign Out Button
            Button(
                onClick = { showSignOutDialog = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Default.Logout, null)
                Spacer(Modifier.width(8.dp))
                Text("تسجيل الخروج")
            }

            // Delete account (store requirement: in-app account deletion)
            if (currentUser != null) {
                Text(
                    stringResource(R.string.settings_delete_account_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            stringResource(R.string.settings_delete_account_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        deleteAccountState.error?.let { error ->
                            Text(
                                text = stringResource(
                                    when (error) {
                                        DeleteAccountError.REAUTHENTICATION_REQUIRED ->
                                            R.string.settings_delete_account_error_reauth
                                        DeleteAccountError.NETWORK_UNAVAILABLE ->
                                            R.string.settings_delete_account_error_network
                                        DeleteAccountError.FAILED ->
                                            R.string.settings_delete_account_error_failed
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("settings_delete_account_error")
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.clearDeleteAccountError()
                                deleteConfirmText = ""
                                showDeleteAccountDialog = true
                            },
                            enabled = !deleteAccountState.isDeleting,
                            modifier = Modifier.fillMaxWidth().testTag("settings_delete_account_button"),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Default.DeleteForever, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_delete_account_button))
                        }
                    }
                }
            }

            Text(
                text = stringResource(
                    R.string.settings_app_version,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 4.dp, bottom = 8.dp)
                    .testTag("settings_app_version_text")
            )
        }

        // Sign out confirm dialog
        if (showSignOutDialog) {
            AlertDialog(
                onDismissRequest = { showSignOutDialog = false },
                title = { Text("تسجيل الخروج") },
                text = { Text("هل تريد تسجيل الخروج من حسابك؟") },
                confirmButton = {
                    Button(
                        onClick = {
                            showSignOutDialog = false
                            onSignOut()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("تسجيل الخروج")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSignOutDialog = false }) { Text("إلغاء") }
                }
            )
        }

        // Delete account confirm dialog: typing the confirm word prevents accidents.
        if (showDeleteAccountDialog) {
            val confirmWord = stringResource(R.string.settings_delete_account_confirm_word)
            AlertDialog(
                onDismissRequest = {
                    if (!deleteAccountState.isDeleting) showDeleteAccountDialog = false
                },
                title = { Text(stringResource(R.string.settings_delete_account_dialog_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.settings_delete_account_dialog_text))
                        if (deleteAccountState.isDeleting) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text(
                                    stringResource(R.string.settings_delete_account_deleting),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        } else {
                            OutlinedTextField(
                                value = deleteConfirmText,
                                onValueChange = { deleteConfirmText = it },
                                label = { Text(stringResource(R.string.settings_delete_account_confirm_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                                    .testTag("settings_delete_account_confirm_field")
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.deleteAccount { success ->
                                showDeleteAccountDialog = false
                                deleteConfirmText = ""
                                // On success the auth-state observer leaves the
                                // signed-in area; on failure the error shows in
                                // the delete section.
                                if (success) onSignOut()
                            }
                        },
                        enabled = !deleteAccountState.isDeleting &&
                            deleteConfirmText.trim() == confirmWord,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("settings_delete_account_confirm_button")
                    ) {
                        Text(stringResource(R.string.settings_delete_account_confirm_button))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showDeleteAccountDialog = false },
                        enabled = !deleteAccountState.isDeleting
                    ) { Text(stringResource(R.string.settings_delete_account_cancel)) }
                }
            )
        }
    }
}

@Composable
fun SecurityStatusRow(
    title: String,
    description: String,
    statusText: String,
    isGood: Boolean,
    isNeutral: Boolean = false
) {
    val statusContainerColor = when {
        isGood -> Color(0xFFE8F5E9)
        isNeutral -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val statusForegroundColor = when {
        isGood -> Color(0xFF1B5E20)
        isNeutral -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onErrorContainer
    }
    val statusIconTint = when {
        isGood -> Color(0xFF2E7D32)
        isNeutral -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.error
    }
    val statusIcon = when {
        isGood -> Icons.Default.CheckCircle
        isNeutral -> Icons.Default.Info
        else -> Icons.Default.Warning
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Surface(
            color = statusContainerColor,
            shape = RoundedCornerShape(6.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    statusIcon,
                    null,
                    tint = statusIconTint,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    statusText,
                    color = statusForegroundColor,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
