package com.example.presentation.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.R
import com.example.presentation.navigation.Screen
import com.example.ui.theme.VibeDesignTokens

/** الأقسام الرئيسية الخمسة التي يظهر شريط التنقل السفلي فيها دائماً. */
enum class MainSection {
    HOME,
    MY_APPS,
    CRASHES,
    ISSUES,
    SETTINGS
}

private data class MainSectionItem(
    val section: MainSection,
    val icon: ImageVector,
    val labelRes: Int,
    val testTag: String
)

private val mainSectionItems = listOf(
    MainSectionItem(MainSection.HOME, Icons.Default.Dashboard, R.string.dashboard_nav_home, "main_bottom_bar_home"),
    MainSectionItem(MainSection.MY_APPS, Icons.Default.Folder, R.string.dashboard_nav_my_apps, "main_bottom_bar_my_apps"),
    MainSectionItem(MainSection.CRASHES, Icons.Default.BugReport, R.string.dashboard_nav_crashes, "main_bottom_bar_crashes"),
    MainSectionItem(MainSection.ISSUES, Icons.Default.Warning, R.string.dashboard_nav_issues, "main_bottom_bar_issues"),
    MainSectionItem(MainSection.SETTINGS, Icons.Default.Settings, R.string.dashboard_nav_settings, "main_bottom_bar_settings")
)

/**
 * شريط التنقل السفلي الثابت الواحد للشاشات الرئيسية الخمس.
 * القسم الحالي مميز، والضغط عليه لا يفعل شيئاً حتى لا تتكرر الشاشة.
 */
@Composable
fun MainBottomBar(
    current: MainSection,
    onSelect: (MainSection) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationBar(
        modifier = modifier.testTag("main_bottom_bar"),
        containerColor = VibeDesignTokens.Color.SpacePanel,
        contentColor = VibeDesignTokens.Color.TextPrimary,
        tonalElevation = 0.dp,
        windowInsets = NavigationBarDefaults.windowInsets
    ) {
        val navItemColors = NavigationBarItemDefaults.colors(
            selectedIconColor = VibeDesignTokens.Color.Cyan,
            selectedTextColor = VibeDesignTokens.Color.Cyan,
            indicatorColor = VibeDesignTokens.Color.Cyan.copy(alpha = 0.16f),
            unselectedIconColor = VibeDesignTokens.Color.TextMuted,
            unselectedTextColor = VibeDesignTokens.Color.TextMuted
        )
        mainSectionItems.forEach { item ->
            NavigationBarItem(
                selected = item.section == current,
                onClick = { if (item.section != current) onSelect(item.section) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = {
                    Text(
                        stringResource(item.labelRes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = navItemColors,
                modifier = Modifier.testTag(item.testTag)
            )
        }
    }
}

/**
 * الانتقال إلى قسم رئيسي دون تكديس نسخ مكررة:
 * نرجع أولاً إلى الرئيسية (جذر الأقسام) ثم نفتح القسم المطلوب مرة واحدة،
 * فيبقى في مكدس الرجوع: الرئيسية + قسم واحد على الأكثر.
 */
fun NavController.navigateToMainSection(section: MainSection, projectId: String? = null) {
    val route: Screen = when (section) {
        MainSection.HOME -> Screen.Dashboard
        MainSection.MY_APPS -> Screen.Projects
        MainSection.CRASHES -> Screen.Crashes(projectId = projectId)
        MainSection.ISSUES -> Screen.Issues(projectId)
        MainSection.SETTINGS -> Screen.Settings
    }
    navigate(route) {
        popUpTo<Screen.Dashboard> { inclusive = false }
        launchSingleTop = true
    }
}
