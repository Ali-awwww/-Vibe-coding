package com.example.presentation.viewmodel

import com.example.domain.model.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var authRepo: FakeAuthRepository
    private lateinit var crashRepo: FakeCrashRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepo = FakeAuthRepository()
        crashRepo = FakeCrashRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `signed out user skips repository reads and emits unauthenticated state`() = runTest {
        val viewModel = DashboardViewModel(crashRepo, authRepo, isCloudConfigured = false)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }

        val state = viewModel.uiState.value
        assertFalse(state.isAuthenticated)
        assertFalse(state.isCloudConfigured)
        assertEquals(0, crashRepo.getProjectsForUserCalls)
        assertEquals(0, crashRepo.getAllApplicationsCalls)
        assertEquals(0, crashRepo.getAllCrashesCalls)
        assertEquals(0, crashRepo.getAllIssuesCalls)
    }

    @Test
    fun `selecting active project scopes applications issues and crashes`() = runTest {
        val user = UserAccount(id = "user-1", email = "dev@vibe.io", displayName = "Ali")
        authRepo.userFlow.value = user
        crashRepo.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "user-1"),
            Project(id = "p2", name = "Beta", ownerId = "user-1")
        )
        crashRepo.applications.value = listOf(
            Application(id = "a1", projectId = "p1", name = "App 1", packageName = "com.a1"),
            Application(id = "a2", projectId = "p2", name = "App 2", packageName = "com.a2"),
            Application(id = "a3", projectId = "p2", name = "App 3", packageName = "com.a3")
        )
        crashRepo.issues.value = listOf(
            Issue(id = "i1", projectId = "p1", title = "NPE"),
            Issue(id = "i2", projectId = "p2", title = "OOM")
        )
        crashRepo.crashes.value = listOf(
            CrashReport(id = "c1", projectId = "p1", exceptionType = "NPE"),
            CrashReport(id = "c2", projectId = "p2", exceptionType = "OOM"),
            CrashReport(id = "c3", projectId = "p2", exceptionType = "ISE")
        )

        val viewModel = DashboardViewModel(crashRepo, authRepo, isCloudConfigured = true)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }

        val allState = viewModel.uiState.value
        assertTrue(allState.isAuthenticated)
        assertNull(allState.selectedProjectId)
        assertEquals(2, allState.projectCount)
        assertEquals(3, allState.applicationCount)
        assertEquals(2, allState.issueCount)
        assertEquals(3, allState.recentCrashes.size)

        viewModel.selectProject("p2")
        val scopedState = viewModel.uiState.value
        assertEquals("p2", scopedState.selectedProjectId)
        assertEquals(2, scopedState.projectCount)
        assertEquals(2, scopedState.applicationCount)
        assertEquals(1, scopedState.issueCount)
        assertEquals(listOf("c3", "c2"), scopedState.recentCrashes.map { it.id })
    }

    @Test
    fun accountSwitchClearsPreviousProjectScopeAndNotificationError() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "first@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p1", name = "First", ownerId = "user-1"))
        crashRepo.notifications.value = listOf(
            SystemNotification(id = "n1", projectId = "p1", title = "Crash", message = "Review crash")
        )

        val viewModel = DashboardViewModel(crashRepo, authRepo)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }

        viewModel.selectProject("p1")
        assertEquals("p1", viewModel.uiState.value.selectedProjectId)

        crashRepo.failNextNotificationAction = IllegalStateException("private provider detail")
        viewModel.markNotificationAsRead("n1")
        advanceUntilIdle()
        assertEquals(
            DashboardViewModel.ERROR_NOTIFICATION_ACTION,
            viewModel.uiState.value.notificationActionError
        )

        authRepo.userFlow.value = UserAccount(id = "user-2", email = "second@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p2", name = "Second", ownerId = "user-2"))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isAuthenticated)
        assertNull(viewModel.uiState.value.selectedProjectId)
        assertNull(viewModel.uiState.value.error)
        assertNull(viewModel.uiState.value.notificationActionError)
        assertEquals(1, viewModel.uiState.value.projectCount)
    }

    @Test
    fun accountSwitchCancelsInFlightNotificationActionAndSuppressesItsCallback() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "first@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p1", name = "First", ownerId = "user-1"))
        crashRepo.notifications.value = listOf(
            SystemNotification(id = "n1", projectId = "p1", title = "Crash", message = "Review crash")
        )
        val actionGate = CompletableDeferred<Unit>()
        crashRepo.notificationActionGate = actionGate

        val viewModel = DashboardViewModel(crashRepo, authRepo)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
        var successCallbacks = 0

        viewModel.markNotificationAsRead("n1") { successCallbacks++ }
        assertTrue(viewModel.uiState.value.isNotificationActionInProgress)

        authRepo.userFlow.value = UserAccount(id = "user-2", email = "second@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p2", name = "Second", ownerId = "user-2"))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isNotificationActionInProgress)
        assertNull(viewModel.uiState.value.notificationActionError)
        assertFalse(crashRepo.notifications.value.single().isRead)
        assertEquals(0, successCallbacks)

        actionGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(0, successCallbacks)
    }

    @Test
    fun `crash summary counts all authorized reports and shows the newest ten in order`() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "dev@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "user-1"))
        val realCrashes = (0L..11L).map { timestamp ->
            CrashReport(
                id = "crash-$timestamp",
                projectId = "p1",
                timestamp = timestamp
            )
        }
        crashRepo.crashes.value = realCrashes.reversed() + CrashReport(
            id = "qa-only",
            projectId = "p1",
            timestamp = 99L,
            source = IntegrationType.INTERNAL_QA
        )

        val viewModel = DashboardViewModel(crashRepo, authRepo, isCloudConfigured = true)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }

        val state = viewModel.uiState.value
        assertEquals(12, state.crashCount)
        assertEquals(10, state.recentCrashes.size)
        assertEquals(
            (11L downTo 2L).map { "crash-$it" },
            state.recentCrashes.map { it.id }
        )
        assertFalse(state.recentCrashes.any { it.id == "qa-only" })
    }

    @Test
    fun `dashboard counts and orders real issues while excluding internal QA`() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "dev@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "user-1"))
        val realIssues = (0L..6L).map { timestamp ->
            Issue(id = "issue-$timestamp", projectId = "p1", title = "Issue $timestamp", lastOccurrence = timestamp)
        }
        crashRepo.issues.value = realIssues.reversed() + Issue(
            id = "qa-issue", projectId = "p1", title = "QA issue",
            lastOccurrence = 99L, source = IntegrationType.INTERNAL_QA
        )
        val viewModel = DashboardViewModel(crashRepo, authRepo, isCloudConfigured = true)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }

        val state = viewModel.uiState.value
        assertEquals(7, state.issueCount)
        assertEquals(5, state.recentIssues.size)
        assertEquals((6L downTo 2L).map { "issue-$it" }, state.recentIssues.map { it.id })
        assertFalse(state.recentIssues.any { it.id == "qa-issue" })
    }

    @Test
    fun selectedProjectRevocationFailsClosedInsteadOfExpandingToAllProjects() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "dev@vibe.io")
        val project1 = Project(id = "p1", name = "Alpha", ownerId = "user-1")
        val project2 = Project(id = "p2", name = "Beta", ownerId = "user-1")
        crashRepo.projects.value = listOf(project1, project2)
        crashRepo.applications.value = listOf(
            Application(id = "a1", projectId = "p1", name = "App 1", packageName = "com.a1"),
            Application(id = "a2", projectId = "p2", name = "App 2", packageName = "com.a2")
        )
        crashRepo.issues.value = listOf(
            Issue(id = "i1", projectId = "p1"),
            Issue(id = "i2", projectId = "p2")
        )
        crashRepo.crashes.value = listOf(
            CrashReport(id = "c1", projectId = "p1"),
            CrashReport(id = "c2", projectId = "p2")
        )

        val viewModel = DashboardViewModel(crashRepo, authRepo)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
        viewModel.selectProject("p1")
        assertEquals(1, viewModel.uiState.value.applicationCount)
        assertEquals(1, viewModel.uiState.value.issueCount)
        assertEquals(1, viewModel.uiState.value.crashCount)

        crashRepo.projects.value = listOf(project2)

        val revokedState = viewModel.uiState.value
        assertEquals(DashboardViewModel.ERROR_PROJECT_UNAVAILABLE, revokedState.error)
        assertEquals("p1", revokedState.selectedProjectId)
        assertEquals(0, revokedState.applicationCount)
        assertEquals(0, revokedState.issueCount)
        assertEquals(0, revokedState.crashCount)
        assertTrue(revokedState.recentIssues.isEmpty())
        assertTrue(revokedState.recentCrashes.isEmpty())
    }

    @Test
    fun refreshReopensStreamsWithoutDroppingTheSelectedProjectScope() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "dev@vibe.io")
        crashRepo.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "user-1"),
            Project(id = "p2", name = "Beta", ownerId = "user-1")
        )

        val viewModel = DashboardViewModel(crashRepo, authRepo)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
        viewModel.selectProject("p2")
        val issueReadsBeforeRefresh = crashRepo.getAllIssuesCalls

        viewModel.refresh()

        assertEquals("p2", viewModel.uiState.value.selectedProjectId)
        assertEquals(issueReadsBeforeRefresh + 1, crashRepo.getAllIssuesCalls)
    }

    @Test
    fun `stream failure emits user safe error and refresh recovers`() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "dev@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "user-1"))
        crashRepo.failNextProjectsLoad = IllegalStateException("Firestore HTTP 500 internal trace secret")

        val viewModel = DashboardViewModel(crashRepo, authRepo, isCloudConfigured = true)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }

        val failedState = viewModel.uiState.value
        assertFalse(failedState.isLoading)
        assertEquals(DashboardViewModel.ERROR_LOAD, failedState.error)
        assertFalse(failedState.error!!.contains("secret"))

        viewModel.refresh()
        val recoveredState = viewModel.uiState.value
        assertNull(recoveredState.error)
        assertEquals(1, recoveredState.projectCount)
    }

    @Test
    fun dashboardDerivesUnreadCountFromSingleNotificationSubscription() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "dev@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "user-1"))
        crashRepo.notifications.value = listOf(
            SystemNotification(id = "read", projectId = "p1", title = "Read", message = "Done", isRead = true),
            SystemNotification(id = "unread", projectId = "p1", title = "Unread", message = "Review", isRead = false)
        )

        val viewModel = DashboardViewModel(crashRepo, authRepo)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }

        assertEquals(1, crashRepo.getNotificationsCalls)
        assertEquals(0, crashRepo.getUnreadNotificationCountCalls)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)

        crashRepo.notifications.value = crashRepo.notifications.value + SystemNotification(
            id = "unread-2",
            projectId = "p1",
            title = "Second unread",
            message = "Review too",
            isRead = false
        )

        assertEquals(2, viewModel.uiState.value.unreadNotificationCount)
        assertEquals(1, crashRepo.getNotificationsCalls)
        assertEquals(0, crashRepo.getUnreadNotificationCountCalls)
    }

    @Test
    fun notificationMutationsExposeSafeFailuresAndUpdateReactiveState() = runTest {
        authRepo.userFlow.value = UserAccount(id = "user-1", email = "dev@vibe.io")
        crashRepo.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "user-1"))
        crashRepo.notifications.value = listOf(
            SystemNotification(id = "n1", projectId = "p1", title = "Crash", message = "A crash needs review"),
            SystemNotification(id = "n2", projectId = "p1", title = "Fix", message = "A fix is ready")
        )

        val viewModel = DashboardViewModel(crashRepo, authRepo)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
        var successCallbacks = 0

        crashRepo.failNextNotificationAction = IllegalStateException("provider token must not reach UI")
        viewModel.markNotificationAsRead("n1") { successCallbacks++ }
        advanceUntilIdle()

        assertEquals(DashboardViewModel.ERROR_NOTIFICATION_ACTION, viewModel.uiState.value.notificationActionError)
        assertFalse(viewModel.uiState.value.isNotificationActionInProgress)
        assertEquals(0, successCallbacks)
        assertFalse(crashRepo.notifications.value.first { it.id == "n1" }.isRead)

        viewModel.dismissNotificationActionError()
        assertNull(viewModel.uiState.value.notificationActionError)

        viewModel.markNotificationAsRead("n1") { successCallbacks++ }
        advanceUntilIdle()
        assertEquals(1, successCallbacks)
        assertTrue(crashRepo.notifications.value.first { it.id == "n1" }.isRead)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)

        viewModel.markAllNotificationsAsRead()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertTrue(viewModel.uiState.value.notifications.all { it.isRead })

        crashRepo.failNextNotificationAction = IllegalStateException("private backend detail")
        viewModel.clearAllNotifications()
        advanceUntilIdle()
        assertEquals(DashboardViewModel.ERROR_NOTIFICATION_ACTION, viewModel.uiState.value.notificationActionError)
        assertEquals(2, viewModel.uiState.value.notifications.size)

        viewModel.clearAllNotifications()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.notifications.isEmpty())
        assertNull(viewModel.uiState.value.notificationActionError)
    }
}
