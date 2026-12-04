package com.example.presentation.viewmodel

import com.example.domain.model.Integration
import com.example.domain.model.IntegrationType
import com.example.domain.model.Issue
import com.example.domain.model.IssueStatus
import com.example.domain.model.Project
import com.example.domain.repository.CrashRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IssuesViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var repository: FakeCrashRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeCrashRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun retryAfterProjectListLoadFailureRestartsProjectSubscription() = runTest {
        val backing = FakeCrashRepository().apply {
            projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
            issues.value = listOf(Issue(id = "i1", projectId = "p1"))
        }
        var projectLoadAttempts = 0
        val flakyRepository = object : CrashRepository by backing {
            override fun getProjects(): Flow<List<Project>> = flow {
                projectLoadAttempts++
                if (projectLoadAttempts == 1) throw IllegalStateException("offline")
                emit(backing.projects.value)
            }
        }

        val viewModel = IssuesViewModel(flakyRepository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertEquals(1, projectLoadAttempts)
        assertEquals(IssuesViewModel.ERROR_LOAD, viewModel.uiState.value.error)

        viewModel.retry()

        assertEquals(2, projectLoadAttempts)
        assertTrue(viewModel.uiState.value.isAllProjectsScope)
        assertEquals(listOf("i1"), viewModel.uiState.value.issues.map { it.id })
        assertNull(viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `unscoped route loads issues across all projects`() = runTest {
        repository.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "u1"),
            Project(id = "p2", name = "Beta", ownerId = "u1")
        )
        repository.issues.value = listOf(Issue(id = "i1", projectId = "p1"), Issue(id = "i2", projectId = "p2"))

        val viewModel = IssuesViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertNull(viewModel.uiState.value.selectedProject)
        assertEquals(setOf("i1", "i2"), viewModel.uiState.value.issues.map { it.id }.toSet())
        assertEquals(1, repository.getAllIssuesCalls)
    }

    @Test
    fun internalQaIssuesAreExcludedFromSelectedAndAllProjectScopes() = runTest {
        val firstProject = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val secondProject = Project(id = "p2", name = "Beta", ownerId = "u1")
        repository.projects.value = listOf(firstProject, secondProject)
        repository.issues.value = listOf(
            Issue(id = "real-p1", projectId = firstProject.id, source = IntegrationType.SENTRY),
            Issue(id = "qa-p1", projectId = firstProject.id, source = IntegrationType.INTERNAL_QA),
            Issue(id = "real-p2", projectId = secondProject.id, source = IntegrationType.BUGSNAG),
            Issue(id = "qa-p2", projectId = secondProject.id, source = IntegrationType.INTERNAL_QA)
        )

        val selectedProjectViewModel = IssuesViewModel(repository, initialProjectId = firstProject.id)
        backgroundScope.launch(dispatcher) { selectedProjectViewModel.uiState.collect {} }
        assertEquals(listOf("real-p1"), selectedProjectViewModel.uiState.value.issues.map { it.id })

        val allProjectsViewModel = IssuesViewModel(repository)
        backgroundScope.launch(dispatcher) { allProjectsViewModel.uiState.collect {} }
        assertEquals(
            setOf("real-p1", "real-p2"),
            allProjectsViewModel.uiState.value.issues.map { it.id }.toSet()
        )
    }

    @Test
    fun allProjectsIssuesAreOrderedByMostRecentOccurrenceAcrossProjects() = runTest {
        repository.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "u1"),
            Project(id = "p2", name = "Beta", ownerId = "u1")
        )
        repository.issues.value = listOf(
            Issue(id = "older", projectId = "p1", lastOccurrence = 100L),
            Issue(id = "newest", projectId = "p2", lastOccurrence = 300L),
            Issue(id = "middle", projectId = "p1", lastOccurrence = 200L)
        )

        val viewModel = IssuesViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertEquals(listOf("newest", "middle", "older"), viewModel.uiState.value.issues.map { it.id })
    }

    @Test
    fun `route project id selects the exact project`() = runTest {
        repository.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "u1"),
            Project(id = "p2", name = "Beta", ownerId = "u1")
        )
        repository.issues.value = listOf(Issue(id = "i1", projectId = "p1"), Issue(id = "i2", projectId = "p2"))

        val viewModel = IssuesViewModel(repository, initialProjectId = "p2")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertEquals("p2", viewModel.uiState.value.selectedProject?.id)
        assertEquals(listOf("i2"), viewModel.uiState.value.issues.map { it.id })
        assertEquals(0, repository.getAllIssuesCalls)
    }

    @Test
    fun `unavailable route project does not fall back to another project`() = runTest {
        repository.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
        repository.issues.value = listOf(Issue(id = "i1", projectId = "p1"))

        val viewModel = IssuesViewModel(repository, initialProjectId = "p2")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertNull(viewModel.uiState.value.selectedProject)
        assertTrue(viewModel.uiState.value.issues.isEmpty())
        assertEquals(IssuesViewModel.ERROR_PROJECT_UNAVAILABLE, viewModel.uiState.value.error)
        assertEquals(0, repository.getAllIssuesCalls)
    }

    @Test
    fun retryAfterSelectedProjectRevocationDoesNotBroadenTheScope() = runTest {
        val firstProject = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val remainingProject = Project(id = "p2", name = "Beta", ownerId = "u1")
        repository.projects.value = listOf(firstProject, remainingProject)
        repository.issues.value = listOf(
            Issue(id = "i1", projectId = firstProject.id),
            Issue(id = "i2", projectId = remainingProject.id)
        )
        val viewModel = IssuesViewModel(repository, initialProjectId = firstProject.id)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertEquals(listOf("i1"), viewModel.uiState.value.issues.map { it.id })

        repository.projects.value = listOf(remainingProject)

        assertNull(viewModel.uiState.value.selectedProject)
        assertFalse(viewModel.uiState.value.isAllProjectsScope)
        assertTrue(viewModel.uiState.value.issues.isEmpty())
        assertEquals(IssuesViewModel.ERROR_PROJECT_UNAVAILABLE, viewModel.uiState.value.error)

        viewModel.retry()

        assertFalse(viewModel.uiState.value.isAllProjectsScope)
        assertTrue(viewModel.uiState.value.issues.isEmpty())
        assertEquals(IssuesViewModel.ERROR_PROJECT_UNAVAILABLE, viewModel.uiState.value.error)
        assertEquals(0, repository.getAllIssuesCalls)

        viewModel.selectAllProjects()

        assertTrue(viewModel.uiState.value.isAllProjectsScope)
        assertEquals(listOf("i2"), viewModel.uiState.value.issues.map { it.id })
        assertEquals(1, repository.getAllIssuesCalls)
    }

    @Test
    fun `all projects view exposes the newest successful integration sync time`() = runTest {
        repository.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "u1"),
            Project(id = "p2", name = "Beta", ownerId = "u1")
        )
        repository.integrations.value = listOf(
            Integration(id = "s1", projectId = "p1", name = "Sentry", type = IntegrationType.SENTRY, lastSyncedAt = 100L),
            Integration(id = "s2", projectId = "p2", name = "Bugsnag", type = IntegrationType.BUGSNAG, lastSyncedAt = 300L),
            Integration(id = "qa", projectId = "p2", name = "QA", type = IntegrationType.INTERNAL_QA, lastSyncedAt = 900L)
        )

        val viewModel = IssuesViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertTrue(viewModel.uiState.value.isAllProjectsScope)
        assertEquals(300L, viewModel.uiState.value.lastSyncAt)
    }

    @Test
    fun `project scope reports only that projects successful sync time`() = runTest {
        repository.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "u1"),
            Project(id = "p2", name = "Beta", ownerId = "u1")
        )
        repository.integrations.value = listOf(
            Integration(id = "s1", projectId = "p1", name = "Sentry", type = IntegrationType.SENTRY, lastSyncedAt = 900L),
            Integration(id = "s2", projectId = "p2", name = "Bugsnag", type = IntegrationType.BUGSNAG, lastSyncedAt = 300L)
        )

        val viewModel = IssuesViewModel(repository, initialProjectId = "p2")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertFalse(viewModel.uiState.value.isAllProjectsScope)
        assertEquals(300L, viewModel.uiState.value.lastSyncAt)
    }

    @Test
    fun `successful sync refreshes the visible integration timestamp`() = runTest {
        repository.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
        repository.integrations.value = listOf(
            Integration(id = "s1", projectId = "p1", name = "Sentry", type = IntegrationType.SENTRY, lastSyncedAt = 100L)
        )
        val viewModel = IssuesViewModel(repository, initialProjectId = "p1")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.syncIssues()

        assertNotNull(viewModel.uiState.value.lastSyncAt)
        assertTrue(viewModel.uiState.value.lastSyncAt!! > 100L)
    }

    @Test
    fun allProjectsIssueStreamFollowsTheCurrentAuthorizedProjectSet() = runTest {
        val project1 = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val project2 = Project(id = "p2", name = "Beta", ownerId = "u1")
        val project3 = Project(id = "p3", name = "Gamma", ownerId = "u1")
        repository.projects.value = listOf(project1, project2)
        repository.issues.value = listOf(
            Issue(id = "i1", projectId = "p1"),
            Issue(id = "i2", projectId = "p2"),
            Issue(id = "i3", projectId = "p3")
        )

        val viewModel = IssuesViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertEquals(setOf("i1", "i2"), viewModel.uiState.value.issues.map { it.id }.toSet())

        repository.projects.value = listOf(project2)
        assertEquals(listOf("i2"), viewModel.uiState.value.issues.map { it.id })

        repository.projects.value = listOf(project2, project3)
        assertEquals(setOf("i2", "i3"), viewModel.uiState.value.issues.map { it.id }.toSet())
    }

    @Test
    fun selectedProjectLabelFollowsTheLatestAuthorizedProjectRecord() = runTest {
        val project = Project(id = "p1", name = "Alpha", ownerId = "u1")
        repository.projects.value = listOf(project)

        val viewModel = IssuesViewModel(repository, initialProjectId = "p1")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        repository.projects.value = listOf(project.copy(name = "Renamed Alpha"))

        assertEquals("Renamed Alpha", viewModel.uiState.value.selectedProject?.name)
    }

    @Test
    fun selectingAProjectOutsideTheAuthorizedListFailsClosed() = runTest {
        repository.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
        val viewModel = IssuesViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.selectProject(Project(id = "p2", name = "Foreign", ownerId = "u2"))

        assertNull(viewModel.uiState.value.selectedProject)
        assertTrue(viewModel.uiState.value.issues.isEmpty())
        assertEquals(IssuesViewModel.ERROR_PROJECT_UNAVAILABLE, viewModel.uiState.value.error)
    }

    @Test
    fun issueStatusUpdatePersistsThroughRepositoryAndRefreshesTheSelectedScope() = runTest {
        repository.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
        repository.issues.value = listOf(Issue(id = "i1", projectId = "p1", status = IssueStatus.NEW))
        val viewModel = IssuesViewModel(repository, initialProjectId = "p1")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.updateIssueStatus("p1", "i1", IssueStatus.RESOLVED)

        assertEquals(IssueStatus.RESOLVED, repository.issues.value.single().status)
        assertEquals(IssueStatus.RESOLVED, viewModel.uiState.value.issues.single().status)
        assertTrue(viewModel.uiState.value.updatingIssueKeys.isEmpty())
        assertNull(viewModel.uiState.value.statusUpdateError)
    }

    @Test
    fun failedIssueStatusUpdateKeepsTheExistingStatusAndSurfacesAnError() = runTest {
        repository.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
        repository.issues.value = listOf(Issue(id = "i1", projectId = "p1", status = IssueStatus.NEW))
        repository.failNextWrite = IllegalStateException("offline")
        val viewModel = IssuesViewModel(repository, initialProjectId = "p1")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.updateIssueStatus("p1", "i1", IssueStatus.RESOLVED)

        assertEquals(IssueStatus.NEW, repository.issues.value.single().status)
        assertEquals(IssuesViewModel.ERROR_UPDATE, viewModel.uiState.value.statusUpdateError)
        assertTrue(viewModel.uiState.value.updatingIssueKeys.isEmpty())
    }

    @Test
    fun duplicateIssueIdsOnlyUpdateTheSelectedProjectRecord() = runTest {
        val firstProject = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val secondProject = Project(id = "p2", name = "Beta", ownerId = "u1")
        repository.projects.value = listOf(firstProject, secondProject)
        repository.issues.value = listOf(
            Issue(id = "shared-issue", projectId = firstProject.id, status = IssueStatus.NEW),
            Issue(id = "shared-issue", projectId = secondProject.id, status = IssueStatus.NEW)
        )
        val viewModel = IssuesViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.selectProject(secondProject)
        viewModel.updateIssueStatus(secondProject.id, "shared-issue", IssueStatus.RESOLVED)

        val byProject = repository.issues.value.associateBy { it.projectId }
        assertEquals(IssueStatus.NEW, byProject[firstProject.id]?.status)
        assertEquals(IssueStatus.RESOLVED, byProject[secondProject.id]?.status)
    }

    @Test
    fun previousProjectStatusUpdateCompletionDoesNotClearCurrentScopeIndicator() = runTest {
        val firstProject = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val secondProject = Project(id = "p2", name = "Beta", ownerId = "u1")
        repository.projects.value = listOf(firstProject, secondProject)
        repository.issues.value = listOf(
            Issue(id = "shared-issue", projectId = firstProject.id, status = IssueStatus.NEW),
            Issue(id = "shared-issue", projectId = secondProject.id, status = IssueStatus.NEW)
        )
        val firstUpdateStarted = CompletableDeferred<Unit>()
        val finishFirstUpdate = CompletableDeferred<Unit>()
        val secondUpdateStarted = CompletableDeferred<Unit>()
        val finishSecondUpdate = CompletableDeferred<Unit>()
        var updateCalls = 0
        val delayedRepository = object : CrashRepository by repository {
            override suspend fun updateIssueStatus(projectId: String, issueId: String, status: IssueStatus) {
                when (++updateCalls) {
                    1 -> {
                        firstUpdateStarted.complete(Unit)
                        finishFirstUpdate.await()
                    }
                    2 -> {
                        secondUpdateStarted.complete(Unit)
                        finishSecondUpdate.await()
                    }
                    else -> error("Unexpected status update call")
                }
            }
        }
        val viewModel = IssuesViewModel(delayedRepository, initialProjectId = firstProject.id)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.updateIssueStatus(firstProject.id, "shared-issue", IssueStatus.RESOLVED)
        firstUpdateStarted.await()

        viewModel.selectProject(secondProject)
        runCurrent()
        assertEquals(secondProject.id, viewModel.uiState.value.selectedProject?.id)
        assertEquals(secondProject.id, viewModel.uiState.value.issues.single().projectId)

        viewModel.updateIssueStatus(secondProject.id, "shared-issue", IssueStatus.INVESTIGATING)
        secondUpdateStarted.await()
        assertTrue("The new scope must show its own pending update", IssueKey(secondProject.id, "shared-issue") in viewModel.uiState.value.updatingIssueKeys)

        finishFirstUpdate.complete(Unit)
        runCurrent()

        assertTrue(
            "A completion from the previous scope must not clear the current update indicator",
            IssueKey(secondProject.id, "shared-issue") in viewModel.uiState.value.updatingIssueKeys
        )
        assertNull(viewModel.uiState.value.statusUpdateError)

        finishSecondUpdate.complete(Unit)
        runCurrent()
        assertTrue(viewModel.uiState.value.updatingIssueKeys.isEmpty())
    }

    @Test
    fun retryAfterSyncFailureRepeatsTheSyncOperation() = runTest {
        val backing = FakeCrashRepository()
        backing.projects.value = listOf(Project(id = "p1", name = "Alpha", ownerId = "u1"))
        var syncAttempts = 0
        val flakyRepository = object : CrashRepository by backing {
            override suspend fun syncCrashes(projectId: String): Result<Unit> {
                syncAttempts++
                return if (syncAttempts == 1) {
                    Result.failure(IllegalStateException("offline"))
                } else {
                    Result.success(Unit)
                }
            }
        }

        val viewModel = IssuesViewModel(flakyRepository, initialProjectId = "p1")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.syncIssues()
        assertEquals(IssuesViewModel.ERROR_SYNC, viewModel.uiState.value.error)

        viewModel.retry()

        assertEquals(2, syncAttempts)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun changingSelectedProjectCancelsThePreviousProjectsInFlightSync() = runTest {
        val firstProject = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val secondProject = Project(id = "p2", name = "Beta", ownerId = "u1")
        repository.projects.value = listOf(firstProject, secondProject)
        val syncStarted = CompletableDeferred<String>()
        val cancellationObserved = CompletableDeferred<Unit>()
        val pendingSync = CompletableDeferred<Unit>()
        val trackingRepository = object : CrashRepository by repository {
            override suspend fun syncCrashes(projectId: String): Result<Unit> {
                syncStarted.complete(projectId)
                try {
                    pendingSync.await()
                } catch (cancelled: CancellationException) {
                    cancellationObserved.complete(Unit)
                    throw cancelled
                }
                return Result.failure(IllegalStateException("stale sync failure"))
            }
        }
        val viewModel = IssuesViewModel(trackingRepository, initialProjectId = firstProject.id)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.syncIssues()
        assertEquals(firstProject.id, syncStarted.await())
        assertTrue(viewModel.uiState.value.isSyncing)

        viewModel.selectProject(secondProject)
        cancellationObserved.await()

        assertEquals(secondProject.id, viewModel.uiState.value.selectedProject?.id)
        assertFalse(viewModel.uiState.value.isSyncing)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun removingAuthorizedProjectCancelsAnAllProjectsSync() = runTest {
        val firstProject = Project(id = "p1", name = "Alpha", ownerId = "u1")
        val secondProject = Project(id = "p2", name = "Beta", ownerId = "u1")
        repository.projects.value = listOf(firstProject, secondProject)
        val syncStarted = CompletableDeferred<String>()
        val cancellationObserved = CompletableDeferred<Unit>()
        val pendingSync = CompletableDeferred<Unit>()
        val trackingRepository = object : CrashRepository by repository {
            override suspend fun syncCrashes(projectId: String): Result<Unit> {
                syncStarted.complete(projectId)
                try {
                    pendingSync.await()
                } catch (cancelled: CancellationException) {
                    cancellationObserved.complete(Unit)
                    throw cancelled
                }
                return Result.success(Unit)
            }
        }
        val viewModel = IssuesViewModel(trackingRepository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.syncIssues()
        assertEquals(firstProject.id, syncStarted.await())
        assertTrue(viewModel.uiState.value.isSyncing)

        repository.projects.value = listOf(secondProject)
        cancellationObserved.await()

        assertTrue(viewModel.uiState.value.isAllProjectsScope)
        assertEquals(listOf(secondProject.id), viewModel.uiState.value.projects.map { it.id })
        assertFalse(viewModel.uiState.value.isSyncing)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun syncDoesNotFallBackToAllProjectsWhenTheRequestedProjectIsUnavailable() = runTest {
        repository.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "u1"),
            Project(id = "p2", name = "Beta", ownerId = "u1")
        )
        val syncedProjectIds = mutableListOf<String>()
        val trackingRepository = object : CrashRepository by repository {
            override suspend fun syncCrashes(projectId: String): Result<Unit> {
                syncedProjectIds += projectId
                return Result.success(Unit)
            }
        }
        val viewModel = IssuesViewModel(trackingRepository, initialProjectId = "missing")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertEquals(IssuesViewModel.ERROR_PROJECT_UNAVAILABLE, viewModel.uiState.value.error)
        viewModel.syncIssues()

        assertTrue(syncedProjectIds.isEmpty())
        assertFalse(viewModel.uiState.value.isSyncing)
        assertEquals(IssuesViewModel.ERROR_PROJECT_UNAVAILABLE, viewModel.uiState.value.error)
    }

    @Test
    fun explicitAllProjectsScopeStillSyncsEveryAuthorizedProject() = runTest {
        repository.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "u1"),
            Project(id = "p2", name = "Beta", ownerId = "u1")
        )
        val syncedProjectIds = mutableListOf<String>()
        val trackingRepository = object : CrashRepository by repository {
            override suspend fun syncCrashes(projectId: String): Result<Unit> {
                syncedProjectIds += projectId
                return Result.success(Unit)
            }
        }
        val viewModel = IssuesViewModel(trackingRepository)
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertTrue(viewModel.uiState.value.isAllProjectsScope)
        viewModel.syncIssues()

        assertEquals(setOf("p1", "p2"), syncedProjectIds.toSet())
        assertEquals(2, syncedProjectIds.size)
    }

    @Test
    fun `switching from a project to all projects replaces the scoped issue list`() = runTest {
        repository.projects.value = listOf(
            Project(id = "p1", name = "Alpha", ownerId = "u1"),
            Project(id = "p2", name = "Beta", ownerId = "u1")
        )
        repository.issues.value = listOf(Issue(id = "i1", projectId = "p1"), Issue(id = "i2", projectId = "p2"))

        val viewModel = IssuesViewModel(repository, initialProjectId = "p2")
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        viewModel.selectAllProjects()

        assertNull(viewModel.uiState.value.selectedProject)
        assertEquals(setOf("i1", "i2"), viewModel.uiState.value.issues.map { it.id }.toSet())
    }
}
