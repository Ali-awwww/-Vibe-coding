package com.example.presentation.ui.screens

import android.content.res.Configuration
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.domain.model.Issue
import com.example.domain.model.IssueStatus
import com.example.domain.model.IntegrationType
import com.example.domain.model.Project
import com.example.domain.model.Severity
import com.example.domain.repository.CrashRepository
import com.example.presentation.viewmodel.FakeCrashRepository
import com.example.presentation.navigation.Screen
import com.example.presentation.viewmodel.IssuesViewModel
import com.example.ui.theme.CrashIntelligenceTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class IssuesScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun syncButtonIsDisabledWhenRequestedProjectIsUnavailable() {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
        }
        val viewModel = IssuesViewModel(backing, initialProjectId = "missing")

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(
                    navController = rememberNavController(),
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("تحديث المشكلات").assertIsNotEnabled()
        composeRule.onNodeWithText(
            "المشكلة تجمع الأعطال المتشابهة. افتحها لترى أعطالها، ثم افتح عطلاً لإصلاحه."
        ).assertIsDisplayed()
    }

    @Test
    fun selectingProjectInFilterDialogChangesVisibleIssueList() {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(
                Project(id = "p1", name = "Alpha", ownerId = "u1"),
                Project(id = "p2", name = "Beta", ownerId = "u1")
            )
            issues.value = listOf(
                Issue(id = "i1", projectId = "p1", title = "Alpha issue", source = IntegrationType.SENTRY),
                Issue(id = "i2", projectId = "p2", title = "Beta issue", source = IntegrationType.BUGSNAG)
            )
        }
        val viewModel = IssuesViewModel(backing)

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(
                    navController = rememberNavController(),
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()

        // الشريط السفلي الثابت وترويسة النطاق قلّصا ارتفاع القائمة،
        // فبطاقة المشكلة الواحدة أطول من الجزء المرئي: مرّر لكل عنصر
        // قبل التأكد منه بدل افتراض ظهور البطاقتين معاً.
        composeRule.onNodeWithText("Alpha issue").assertIsDisplayed()
        composeRule.onNodeWithText("المشروع: Alpha").assertIsDisplayed()
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("سنتري"))
        composeRule.onNodeWithText("سنتري").assertIsDisplayed()
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("Beta issue"))
        composeRule.onNodeWithText("Beta issue").assertIsDisplayed()
        composeRule.onNodeWithText("المشروع: Beta").assertIsDisplayed()
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("باغسناغ"))
        composeRule.onNodeWithText("باغسناغ").assertIsDisplayed()
        composeRule.onNodeWithText("غيّر المشروع").performClick()
        composeRule.onNodeWithTag("issues_scope_project_p2").performClick()
        composeRule.waitForIdle()

        // موضع التمرير السابق قد يبقى بعد تصفية القائمة لبطاقة واحدة،
        // فنمرّر لاسم التطبيق (أعلى العنوان في البطاقة) أولاً.
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("المشروع: Beta"))
        composeRule.onNodeWithText("المشروع: Beta").assertIsDisplayed()
        composeRule.onNodeWithText("Beta issue").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha issue").assertDoesNotExist()
        composeRule.onNodeWithText("المشروع: Alpha").assertDoesNotExist()
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("باغسناغ"))
        composeRule.onNodeWithText("باغسناغ").assertIsDisplayed()
        composeRule.onNodeWithText("سنتري").assertDoesNotExist()
    }

    @Test
    fun tappingIssueOpensCrashesFilteredToThatIssueWithoutAnEmptyApplicationFilter() {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
            issues.value = listOf(
                Issue(id = "i1", projectId = "p1", applicationId = "", title = "IllegalStateException")
            )
        }
        val viewModel = IssuesViewModel(backing)

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = Screen.Issues()) {
                    composable<Screen.Issues> {
                        IssuesScreen(navController = navController, viewModel = viewModel)
                    }
                    composable<Screen.Crashes> { entry ->
                        val route: Screen.Crashes = entry.toRoute()
                        Text("crashes:${route.projectId}:${route.applicationId ?: "all"}:${route.exceptionType ?: "any"}")
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("IllegalStateException").performClick()
        composeRule.onNodeWithText("crashes:p1:all:IllegalStateException").assertIsDisplayed()
    }

    @Test
    fun loadingStateIsNotPresentedAsAnEmptyIssueList() {
        val pendingProjects = CompletableDeferred<List<Project>>()
        val backing = FakeCrashRepository()
        // IssuesViewModel.loadProjects() collects repository.getProjects(), NOT
        // getProjectsForUser(...): delaying the latter never delayed the load,
        // so the fake's projects flow (empty) was collected immediately,
        // isLoading cleared at once and the loading indicator never appeared.
        // Delay the flow the ViewModel actually reads.
        val delayedRepository = object : CrashRepository by backing {
            override fun getProjects(): Flow<List<Project>> = flow {
                emit(pendingProjects.await())
            }
        }
        val viewModel = IssuesViewModel(delayedRepository)

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(
                    navController = rememberNavController(),
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("issues_loading_indicator").assertExists()
        composeRule.onNodeWithTag("issues_empty_state").assertDoesNotExist()

        // Complete with a project (not an empty list): with zero projects the
        // screen shows the no-projects state, never the empty-issues state
        // this test asserts after loading. One project and no issues is the
        // state the test's name describes.
        pendingProjects.complete(listOf(Project(id = "p1", name = "Alpha", ownerId = "u1")))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("issues_loading_indicator").assertDoesNotExist()
        composeRule.onNodeWithTag("issues_empty_state").assertIsDisplayed()
    }

    @Test
    fun screenRendersArabicLabelsInRtlLayoutDirection() {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
            issues.value = listOf(
                Issue(id = "i1", projectId = "p1", title = "Alpha issue", source = IntegrationType.SENTRY)
            )
        }
        val viewModel = IssuesViewModel(backing)

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                val baseContext = LocalContext.current
                val arabicConfiguration = Configuration(baseContext.resources.configuration).apply {
                    setLocale(java.util.Locale("ar"))
                }
                val arabicContext = baseContext.createConfigurationContext(arabicConfiguration)
                CompositionLocalProvider(
                    LocalContext provides arabicContext,
                    LocalConfiguration provides arabicConfiguration,
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    IssuesScreen(
                        navController = rememberNavController(),
                        viewModel = viewModel
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("المشروع: Alpha").assertIsDisplayed()
        composeRule.onNodeWithText("سنتري").assertIsDisplayed()
    }

    @Test
    fun noProjectsStateOffersNavigationToProjects() {
        val viewModel = IssuesViewModel(FakeCrashRepository())
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = Screen.Issues()) {
                    composable<Screen.Issues> {
                        IssuesScreen(navController = navController, viewModel = viewModel)
                    }
                    composable<Screen.Projects> {
                        Text("projects destination")
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("issues_no_projects_state").assertIsDisplayed()
        composeRule.onNodeWithText("الذهاب إلى تطبيقاتي").performClick()
        composeRule.onNodeWithText("projects destination").assertIsDisplayed()
    }

    @Test
    fun issueFiltersCombineSeverityStatusAndSourceAndCanBeCleared() {
        val project = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(project)
            issues.value = listOf(
                Issue(id = "i1", projectId = project.id, title = "Issue One", severity = Severity.HIGH, status = IssueStatus.NEW, source = IntegrationType.SENTRY),
                Issue(id = "i2", projectId = project.id, title = "Issue Two", severity = Severity.LOW, status = IssueStatus.RESOLVED, source = IntegrationType.BUGSNAG),
                Issue(id = "i3", projectId = project.id, title = "Issue Three", severity = Severity.HIGH, status = IssueStatus.RESOLVED, source = IntegrationType.SENTRY),
                Issue(id = "i4", projectId = project.id, title = "Issue Four", severity = Severity.HIGH, status = IssueStatus.RESOLVED, source = IntegrationType.BUGSNAG),
                Issue(id = "i5", projectId = project.id, title = "Issue Five", severity = Severity.LOW, status = IssueStatus.NEW, source = null)
            )
        }
        val viewModel = IssuesViewModel(backing, initialProjectId = project.id)
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(navController = rememberNavController(), viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("issues_filter_severity").performClick()
        composeRule.onNodeWithTag("issues_filter_severity_HIGH").performClick()
        // Same viewport reason as below: with three matches the card order
        // depends on lastOccurrence millisecond ties, so scroll Issue One
        // into view instead of assuming it sorts first.
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("Issue One"))
        composeRule.onNodeWithText("Issue One").assertIsDisplayed()
        composeRule.onNodeWithText("Issue Two").assertDoesNotExist()

        composeRule.onNodeWithTag("issues_filter_status").performClick()
        composeRule.onNodeWithTag("issues_filter_status_RESOLVED").performClick()
        composeRule.onNodeWithText("Issue One").assertDoesNotExist()
        // "Issue Three" and "Issue Four" both pass the HIGH + RESOLVED filter
        // (HIGH, RESOLVED, SENTRY / BUGSNAG) and are present in the list, but
        // only the first card fits this viewport, so scroll each into view
        // before asserting — the same pattern this test already uses for
        // "Issue Four" at the end of the test. Scrolling (not reordering the
        // assertions) also keeps the test robust to which of the two sorts
        // first: filtered order depends on lastOccurrence millisecond ties.
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("Issue Three"))
        composeRule.onNodeWithText("Issue Three").assertIsDisplayed()
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("Issue Four"))
        composeRule.onNodeWithText("Issue Four").assertIsDisplayed()

        composeRule.onNodeWithTag("issues_filter_source").performClick()
        composeRule.onNodeWithTag("issues_filter_source_SENTRY").performClick()
        composeRule.onNodeWithText("Issue Three").assertIsDisplayed()
        composeRule.onNodeWithText("Issue Four").assertDoesNotExist()
        composeRule.onNodeWithText("إظهار الكل").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("Issue Two"))
        composeRule.onNodeWithText("Issue Two").assertIsDisplayed()

        composeRule.onNodeWithTag("issues_filter_severity").performClick()
        composeRule.onNodeWithTag("issues_filter_severity_CRITICAL").performClick()
        composeRule.onNodeWithTag("issues_filtered_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("لا مشكلات بهذا الاختيار.").assertIsDisplayed()

        composeRule.onNodeWithText("إظهار الكل").performClick()
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("Issue One"))
        composeRule.onNodeWithText("Issue One").assertIsDisplayed()
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("Issue Four"))
        composeRule.onNodeWithText("Issue Four").assertIsDisplayed()

        composeRule.onNodeWithTag("issues_filter_source").performClick()
        composeRule.onNodeWithTag("issues_filter_source_UNKNOWN").performClick()
        composeRule.onNodeWithText("Issue Five").assertIsDisplayed()
        composeRule.onNodeWithText("Issue One").assertDoesNotExist()
    }

    @Test
    fun filtersRemainReachableAtCompactWidthAndLargeFontScale() {
        val project = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(project)
            issues.value = listOf(Issue(id = "i1", projectId = project.id, title = "Compact issue"))
        }
        val viewModel = IssuesViewModel(backing, initialProjectId = project.id)
        composeRule.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = 320
                screenHeightDp = 640
                fontScale = 1.3f
            }
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalDensity provides Density(density.density, 1.3f)
            ) {
                Box(Modifier.width(320.dp).height(640.dp)) {
                    CrashIntelligenceTheme(darkTheme = true) {
                        IssuesScreen(navController = rememberNavController(), viewModel = viewModel)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("issues_filter_row").assertIsDisplayed()
        composeRule.onNodeWithTag("issues_filter_row").performTouchInput { swipeLeft() }
        composeRule.onNodeWithTag("issues_filter_source").assertIsDisplayed()
    }

    @Test
    fun revokedProjectOffersExplicitScopeSelection() {
        val firstProject = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val remainingProject = Project(id = "p2", name = "Beta", ownerId = "u1")
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(firstProject, remainingProject)
            issues.value = listOf(
                Issue(id = "i1", projectId = firstProject.id),
                Issue(id = "i2", projectId = remainingProject.id)
            )
        }
        val viewModel = IssuesViewModel(backing, initialProjectId = firstProject.id)
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(navController = rememberNavController(), viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()

        backing.projects.value = listOf(remainingProject)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("اختر مشروعاً").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("issues_scope_all_projects").assertIsDisplayed()
        composeRule.onNodeWithTag("issues_scope_project_p2").assertIsDisplayed()
    }

    @Test
    fun changingIssueStatusPersistsAndUpdatesTheVisibleBadge() {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
            issues.value = listOf(Issue(id = "i1", projectId = "p1", status = IssueStatus.NEW))
        }
        val viewModel = IssuesViewModel(backing, initialProjectId = "p1")
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(navController = rememberNavController(), viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("تغيير حال المشكلة").performClick()
        composeRule.onNodeWithTag("issues_status_option_RESOLVED").performClick()
        // تعليم المشكلة «أُصلحت» يطلب تأكيداً أولاً
        composeRule.onNodeWithTag("confirm_action_confirm").performClick()
        composeRule.waitForIdle()

        assertEquals(IssueStatus.RESOLVED, backing.issues.value.single().status)
        composeRule.onNodeWithText("تم حلها").assertIsDisplayed()
    }

    @Test
    fun failedIssueStatusUpdateShowsAnErrorWithoutChangingTheStatus() {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
            issues.value = listOf(Issue(id = "i1", projectId = "p1", status = IssueStatus.NEW))
            failNextWrite = IllegalStateException("offline")
        }
        val viewModel = IssuesViewModel(backing, initialProjectId = "p1")
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(navController = rememberNavController(), viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("تغيير حال المشكلة").performClick()
        composeRule.onNodeWithTag("issues_status_option_RESOLVED").performClick()
        composeRule.onNodeWithTag("confirm_action_confirm").performClick()
        composeRule.waitForIdle()

        assertEquals(IssueStatus.NEW, backing.issues.value.single().status)
        composeRule.onNodeWithTag("issues_status_update_error").assertIsDisplayed()
    }

    @Test
    fun syncFailureWithoutCachedIssuesIsNotPresentedAsAHealthyEmptyState() {
        val project = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(project)
        }
        val offlineRepository = object : CrashRepository by backing {
            override suspend fun syncCrashes(projectId: String): Result<Unit> =
                Result.failure(IllegalStateException("offline"))
        }
        val viewModel = IssuesViewModel(offlineRepository, initialProjectId = project.id)

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(
                    navController = rememberNavController(),
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("تحديث المشكلات").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("issues_error_card").assertIsDisplayed()
        // بطاقة الخطأ وترويسة النطاق والشريط السفلي تترك مساحة قصيرة،
        // فبطاقة الحالة تحت الطية جزئياً: مرّر إليها وإلى نصها.
        composeRule.onNodeWithTag("issues_sync_empty_state").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("issues_empty_state").assertDoesNotExist()
        composeRule.onNodeWithText(
            "تعذّر التحديث ولا مشكلات محفوظة لعرضها، تحقق من اتصالك وحاول مجدداً."
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun offlineSyncFailureShowsRetryAndRetainsTheCurrentIssues() {
        val project = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(project)
            issues.value = listOf(Issue(id = "i1", projectId = project.id, title = "Offline issue"))
        }
        var syncCalls = 0
        val offlineRepository = object : CrashRepository by backing {
            override suspend fun syncCrashes(projectId: String): Result<Unit> {
                syncCalls++
                return Result.failure(IllegalStateException("offline"))
            }
        }
        val viewModel = IssuesViewModel(offlineRepository, initialProjectId = project.id)
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(navController = rememberNavController(), viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("تحديث المشكلات").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("تعذّر تحديث بعض المشاريع، حاول مجدداً.").assertIsDisplayed()
        composeRule.onNodeWithText("حاول مجدداً").assertIsDisplayed()
        composeRule.onNodeWithText("Offline issue").assertIsDisplayed()

        composeRule.onNodeWithText("حاول مجدداً").performClick()
        composeRule.waitForIdle()
        assertEquals(2, syncCalls)
        composeRule.onNodeWithText("Offline issue").assertIsDisplayed()
    }

    @Test
    fun loadFailureShowsRetryInsteadOfAHealthyEmptyState() {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
        }
        val failingRepository = object : CrashRepository by backing {
            override fun getAllIssues(): Flow<List<Issue>> = flow {
                throw IllegalStateException("offline")
            }
        }
        val viewModel = IssuesViewModel(failingRepository)

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(
                    navController = rememberNavController(),
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("غيّر المشروع").assertExists()
        composeRule.onNodeWithContentDescription("تحديث المشكلات").assertExists()
        composeRule.onNodeWithText("تعذّر تحميل المشكلات، تحقق من اتصالك وحاول مجدداً.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("لا مشكلات، أحسنت!").assertDoesNotExist()
    }
    @Test
    fun allProjectsScopeRendersSameIssueIdFromDifferentProjectsWithoutDuplicateLazyKeys() {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(
                Project(id = "p1", name = "Alpha", ownerId = "u1"),
                Project(id = "p2", name = "Beta", ownerId = "u1")
            )
            // Firestore issue IDs are only unique inside a project subcollection.
            issues.value = listOf(
                Issue(id = "shared-issue", projectId = "p1", title = "Alpha duplicate ID"),
                Issue(id = "shared-issue", projectId = "p2", title = "Beta duplicate ID")
            )
        }
        val viewModel = IssuesViewModel(backing)

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(
                    navController = rememberNavController(),
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Alpha duplicate ID").assertIsDisplayed()
        // البطاقة الثانية تحت الطية بعد الشريط السفلي الثابت.
        composeRule.onNodeWithTag("issues_list").performScrollToNode(hasText("Beta duplicate ID"))
        composeRule.onNodeWithText("Beta duplicate ID").assertIsDisplayed()
    }

}
