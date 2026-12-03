package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.Integration
import com.example.domain.model.IntegrationType
import com.example.domain.model.Issue
import com.example.domain.model.IssueStatus
import com.example.domain.model.Project
import com.example.domain.repository.CrashRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class IssueKey(val projectId: String, val issueId: String)

data class IssuesUiState(
    val projects: List<Project> = emptyList(),
    val selectedProject: Project? = null,
    val issues: List<Issue> = emptyList(),
    val isLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val error: String? = null,
    val isAllProjectsScope: Boolean = false,
    val lastSyncAt: Long? = null,
    val updatingIssueKeys: Set<IssueKey> = emptySet(),
    val statusUpdateError: String? = null
)

class IssuesViewModel(
    private val repository: CrashRepository,
    private val initialProjectId: String? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(IssuesUiState())
    val uiState: StateFlow<IssuesUiState> = _uiState.asStateFlow()

    private var projectsJob: Job? = null
    private var issuesJob: Job? = null
    private var syncTimeJob: Job? = null
    private var syncJob: Job? = null
    private var syncGeneration = 0L
    private var scopeGeneration = 0L
    private var observedAllProjectIds: Set<String>? = null
    private var initialSelectionResolved = false
    private var projectsLoadFailed = false

    init {
        loadProjects()
    }

    private fun loadProjects() {
        projectsJob?.cancel()
        projectsLoadFailed = false
        _uiState.update { it.copy(isLoading = true, error = null) }
        projectsJob = viewModelScope.launch {
            repository.getProjects()
                .catch { failure ->
                    if (failure is CancellationException) throw failure
                    projectsLoadFailed = true
                    _uiState.update { it.copy(isLoading = false, error = ERROR_LOAD) }
                }
                .collect { projects ->
                    projectsLoadFailed = false
                    _uiState.update { it.copy(projects = projects) }
                    if (!initialSelectionResolved) {
                        if (initialProjectId == null) {
                            initialSelectionResolved = true
                            selectAllProjects()
                        } else {
                            val requestedProject = projects.firstOrNull { it.id == initialProjectId }
                            if (requestedProject != null) {
                                initialSelectionResolved = true
                                selectProject(requestedProject)
                            } else {
                                _uiState.update { it.copy(isLoading = false, error = ERROR_PROJECT_UNAVAILABLE) }
                            }
                        }
                    } else {
                        val state = _uiState.value
                        val selectedId = state.selectedProject?.id
                        if (selectedId != null && projects.none { it.id == selectedId }) {
                            onScopeChanged()
                            issuesJob?.cancel()
                            syncTimeJob?.cancel()
                            observedAllProjectIds = null
                            _uiState.update {
                                it.copy(
                                    selectedProject = null,
                                    isAllProjectsScope = false,
                                    issues = emptyList(),
                                    lastSyncAt = null,
                                    isLoading = false,
                                    error = ERROR_PROJECT_UNAVAILABLE
                                )
                            }
                        } else if (state.isAllProjectsScope) {
                            observeSyncTime(projects, selectedProjectId = null)
                            observeAllProjectsIssues(projects)
                        } else if (selectedId != null) {
                            val currentProject = projects.firstOrNull { it.id == selectedId }
                            if (currentProject != null && currentProject != state.selectedProject) {
                                _uiState.update { it.copy(selectedProject = currentProject) }
                            }
                            observeSyncTime(projects, selectedProjectId = selectedId)
                        }
                    }
                }
        }
    }

    fun selectAllProjects() {
        onScopeChanged()
        initialSelectionResolved = true
        observedAllProjectIds = null
        issuesJob?.cancel()
        val projects = _uiState.value.projects
        _uiState.update {
            it.copy(
                selectedProject = null,
                isAllProjectsScope = true,
                lastSyncAt = null,
                isLoading = true,
                error = null
            )
        }
        observeSyncTime(projects, selectedProjectId = null)
        observeAllProjectsIssues(projects)
    }

    fun selectProject(project: Project) {
        onScopeChanged()
        initialSelectionResolved = true
        val authorizedProject = _uiState.value.projects.firstOrNull { it.id == project.id }
        if (authorizedProject == null) {
            issuesJob?.cancel()
            syncTimeJob?.cancel()
            observedAllProjectIds = null
            _uiState.update {
                it.copy(
                    selectedProject = null,
                    isAllProjectsScope = false,
                    issues = emptyList(),
                    lastSyncAt = null,
                    isLoading = false,
                    error = ERROR_PROJECT_UNAVAILABLE
                )
            }
            return
        }
        observedAllProjectIds = null
        issuesJob?.cancel()
        val projects = _uiState.value.projects
        _uiState.update {
            it.copy(
                selectedProject = authorizedProject,
                isAllProjectsScope = false,
                lastSyncAt = null,
                isLoading = true,
                error = null
            )
        }
        observeSyncTime(projects, selectedProjectId = project.id)
        issuesJob = viewModelScope.launch {
            repository.getIssues(project.id)
                .catch { failure ->
                    if (failure is CancellationException) throw failure
                    _uiState.update { it.copy(isLoading = false, error = ERROR_LOAD) }
                }
                .collect { issues ->
                    _uiState.update {
                        it.copy(
                            issues = issues.filter { issue -> issue.source != IntegrationType.INTERNAL_QA }
                                .sortedByDescending { issue -> issue.lastOccurrence },
                            isLoading = false,
                            error = null
                        )
                    }
                }
        }
    }

    fun retry() {
        val currentState = _uiState.value
        if (currentState.error == ERROR_PROJECT_UNAVAILABLE) {
            // A revoked project is not consent to broaden the view to every project.
            // The live project stream is already observed; the user must choose a new scope.
            if (!initialSelectionResolved && initialProjectId != null) loadProjects()
            return
        }
        if (currentState.error == ERROR_SYNC) {
            syncIssues()
            return
        }
        if (projectsLoadFailed) {
            loadProjects()
            return
        }
        val selected = _uiState.value.selectedProject
        if (selected == null) {
            if (initialProjectId != null && !_uiState.value.isAllProjectsScope) loadProjects()
            else selectAllProjects()
        } else {
            selectProject(selected)
        }
    }


    private fun observeAllProjectsIssues(projects: List<Project>) {
        val projectIds = projects.map { it.id }.filter { it.isNotBlank() }.toSet()
        if (observedAllProjectIds == projectIds) return

        onScopeChanged()
        observedAllProjectIds = projectIds
        issuesJob?.cancel()
        _uiState.update {
            it.copy(
                issues = emptyList(),
                isLoading = projectIds.isNotEmpty(),
                error = null
            )
        }
        if (projectIds.isEmpty()) {
            _uiState.update { it.copy(isLoading = false) }
            return
        }

        issuesJob = viewModelScope.launch {
            repository.getAllIssues()
                .map { issues ->
                    issues.filter {
                        it.projectId in projectIds && it.source != IntegrationType.INTERNAL_QA
                    }.sortedByDescending { it.lastOccurrence }
                }
                .catch { failure ->
                    if (failure is CancellationException) throw failure
                    _uiState.update { it.copy(isLoading = false, error = ERROR_LOAD) }
                }
                .collect { issues ->
                    _uiState.update { it.copy(issues = issues, isLoading = false, error = null) }
                }
        }
    }

    private fun observeSyncTime(projects: List<Project>, selectedProjectId: String?) {
        syncTimeJob?.cancel()
        val scopedProjects = selectedProjectId?.let { id ->
            projects.filter { it.id == id }
        } ?: projects
        if (scopedProjects.isEmpty()) {
            _uiState.update { it.copy(lastSyncAt = null) }
            return
        }
        val integrationFlows = scopedProjects.map { repository.getIntegrations(it.id) }
        syncTimeJob = viewModelScope.launch {
            combine(integrationFlows) { snapshots ->
                snapshots.asList()
                    .flatten()
                    .filterNot { it.type == IntegrationType.INTERNAL_QA }
                    .mapNotNull(Integration::lastSyncedAt)
                    .maxOrNull()
            }
                .catch { failure ->
                    if (failure is CancellationException) throw failure
                    _uiState.update { it.copy(lastSyncAt = null) }
                }
                .collect { timestamp ->
                    _uiState.update { it.copy(lastSyncAt = timestamp) }
                }
        }
    }

    fun updateIssueStatus(projectId: String, issueId: String, status: IssueStatus) {
        val state = _uiState.value
        val issue = state.issues.firstOrNull { it.projectId == projectId && it.id == issueId } ?: return
        val issueKey = IssueKey(projectId, issueId)
        if (issue.status == status || issueKey in state.updatingIssueKeys) return

        val generation = scopeGeneration
        _uiState.update {
            it.copy(
                updatingIssueKeys = it.updatingIssueKeys + issueKey,
                statusUpdateError = null
            )
        }
        viewModelScope.launch {
            try {
                repository.updateIssueStatus(projectId, issueId, status)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == scopeGeneration) {
                    _uiState.update { it.copy(statusUpdateError = ERROR_UPDATE) }
                }
            } finally {
                // A completion from an older project scope must not clear a same-ID
                // update indicator started after the user switched projects.
                if (generation == scopeGeneration) {
                    _uiState.update { it.copy(updatingIssueKeys = it.updatingIssueKeys - issueKey) }
                }
            }
        }
    }

    fun dismissStatusUpdateError() {
        _uiState.update { it.copy(statusUpdateError = null) }
    }

    private fun onScopeChanged() {
        scopeGeneration += 1
        cancelSync()
        _uiState.update { it.copy(updatingIssueKeys = emptySet(), statusUpdateError = null) }
    }

    private fun cancelSync() {
        syncGeneration += 1
        syncJob?.cancel()
        syncJob = null
        _uiState.update { state ->
            if (state.isSyncing) state.copy(isSyncing = false) else state
        }
    }

    fun syncIssues() {
        val state = _uiState.value
        if (state.isSyncing || syncJob?.isActive == true) return
        val projectsToSync = state.selectedProject?.let(::listOf)
            ?: if (state.isAllProjectsScope) state.projects else emptyList()
        if (projectsToSync.isEmpty()) return

        val generation = ++syncGeneration
        _uiState.update { it.copy(isSyncing = true, error = null) }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                var failed = false
                for (project in projectsToSync) {
                    val result = repository.syncCrashes(project.id)
                    if (generation != syncGeneration) return@launch
                    if (result.isFailure) failed = true
                }
                if (generation == syncGeneration && failed) {
                    _uiState.update { it.copy(error = ERROR_SYNC) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == syncGeneration) {
                    _uiState.update { it.copy(error = ERROR_SYNC) }
                }
            } finally {
                if (generation == syncGeneration) {
                    _uiState.update { it.copy(isSyncing = false) }
                    syncJob = null
                }
            }
        }
        syncJob = job
        job.start()
    }

    companion object {
        const val ERROR_PROJECT_UNAVAILABLE = "PROJECT_UNAVAILABLE"
        const val ERROR_LOAD = "LOAD_FAILED"
        const val ERROR_SYNC = "SYNC_FAILED"
        const val ERROR_UPDATE = "ISSUE_STATUS_UPDATE_FAILED"
    }
}
