package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.CrashReport
import com.example.domain.model.IntegrationType
import com.example.domain.model.Issue
import com.example.domain.model.Project
import com.example.domain.model.SystemNotification
import com.example.domain.model.UserAccount
import com.example.domain.model.isSimulatedQa
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CrashRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class DashboardUiState(
    val isAuthenticated: Boolean = false,
    val currentUser: UserAccount? = null,
    val projects: List<Project> = emptyList(),
    val selectedProjectId: String? = null,
    val recentCrashes: List<CrashReport> = emptyList(),
    val recentIssues: List<Issue> = emptyList(),
    val crashCount: Int = 0,
    val notifications: List<SystemNotification> = emptyList(),
    val unreadNotificationCount: Int = 0,
    val projectCount: Int = 0,
    val applicationCount: Int = 0,
    val issueCount: Int = 0,
    val isCloudConfigured: Boolean = true,
    val isLoading: Boolean = false,
    val error: String? = null,
    val notificationActionError: String? = null,
    val isNotificationActionInProgress: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(
    private val repository: CrashRepository,
    private val authRepository: AuthRepository,
    private val isCloudConfigured: Boolean = true
) : ViewModel() {

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    private val _refreshTrigger = MutableStateFlow(0)
    private val _notificationActionError = MutableStateFlow<String?>(null)
    private val _isNotificationActionInProgress = MutableStateFlow(false)
    private var notificationActionJob: Job? = null
    private var notificationActionGeneration = 0L

    private val dashboardDataState: StateFlow<DashboardUiState> = authRepository.currentUser
        .map { user -> user?.takeIf { it.id.isNotBlank() } }
        .distinctUntilChangedBy { it?.id }
        .onEach {
            notificationActionGeneration += 1
            notificationActionJob?.cancel()
            notificationActionJob = null
            _isNotificationActionInProgress.value = false
            _selectedProjectId.value = null
            _notificationActionError.value = null
        }
        .flatMapLatest { user ->
            if (user == null) {
                flowOf(
                    DashboardUiState(
                        isAuthenticated = false,
                        currentUser = null,
                        isCloudConfigured = isCloudConfigured,
                        isLoading = false
                    )
                )
            } else {
                _refreshTrigger.flatMapLatest {
                    val projectsFlow = projectsForAuthenticatedUser(user.id, repository::getProjectsForUser)
                    val notifsFlow = combine(
                        repository.getNotifications(),
                        repository.getUnreadNotificationCount()
                    ) { notifs, unread ->
                        notifs to unread
                    }

                    combine(
                        projectsFlow,
                        repository.getAllApplications(),
                        repository.getAllCrashes(),
                        repository.getAllIssues(),
                        notifsFlow,
                        _selectedProjectId
                    ) { values ->
                        @Suppress("UNCHECKED_CAST")
                        val userProjects = values[0] as List<Project>
                        @Suppress("UNCHECKED_CAST")
                        val allApps = values[1] as List<com.example.domain.model.Application>
                        @Suppress("UNCHECKED_CAST")
                        val allCrashes = values[2] as List<CrashReport>
                        @Suppress("UNCHECKED_CAST")
                        val allIssues = values[3] as List<com.example.domain.model.Issue>
                        @Suppress("UNCHECKED_CAST")
                        val notifData = values[4] as Pair<List<SystemNotification>, Int>
                        val requestedProjectId = values[5] as String?

                        val activeProjectId = requestedProjectId?.takeIf { id ->
                            userProjects.any { it.id == id }
                        }
                        if (requestedProjectId != null && activeProjectId == null) {
                            DashboardUiState(
                                isAuthenticated = true,
                                currentUser = user,
                                projects = userProjects,
                                selectedProjectId = requestedProjectId,
                                isCloudConfigured = isCloudConfigured,
                                isLoading = false,
                                error = ERROR_PROJECT_UNAVAILABLE
                            )
                        } else {
                            val scopedProjectIds = if (activeProjectId != null) {
                                setOf(activeProjectId)
                            } else {
                                userProjects.map { it.id }.toSet()
                            }
    
                            val userApps = allApps.filter { it.projectId in scopedProjectIds }
                            val userCrashes = allCrashes.filter { it.projectId in scopedProjectIds && !it.isSimulatedQa() }
                            val userIssues = allIssues.filter {
                                it.projectId in scopedProjectIds && it.source != IntegrationType.INTERNAL_QA
                            }
    
                            DashboardUiState(
                                isAuthenticated = true,
                                currentUser = user,
                                projects = userProjects,
                                selectedProjectId = activeProjectId,
                                recentCrashes = userCrashes
                                    .sortedWith(compareByDescending<CrashReport> { it.timestamp }.thenByDescending { it.id })
                                    .take(10),
                                crashCount = userCrashes.size,
                                recentIssues = userIssues
                                    .sortedWith(compareByDescending<Issue> { it.lastOccurrence }.thenByDescending { it.id })
                                    .take(5),
                                notifications = notifData.first,
                                unreadNotificationCount = notifData.second,
                                projectCount = userProjects.size,
                                applicationCount = userApps.size,
                                issueCount = userIssues.size,
                                isCloudConfigured = isCloudConfigured,
                                isLoading = false,
                                error = null
                            )
                        }
                    }
                        .onStart {
                            emit(
                                DashboardUiState(
                                    isAuthenticated = true,
                                    currentUser = user,
                                    selectedProjectId = _selectedProjectId.value,
                                    isCloudConfigured = isCloudConfigured,
                                    isLoading = true
                                )
                            )
                        }
                        .catch { failure ->
                            if (failure is CancellationException) throw failure
                            emit(
                                DashboardUiState(
                                    isAuthenticated = true,
                                    currentUser = user,
                                    isCloudConfigured = isCloudConfigured,
                                    isLoading = false,
                                    error = safeLoadError(failure)
                                )
                            )
                        }
                }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            DashboardUiState(isCloudConfigured = isCloudConfigured, isLoading = true)
        )

    val uiState: StateFlow<DashboardUiState> = combine(
        dashboardDataState,
        _notificationActionError,
        _isNotificationActionInProgress
    ) { state, actionError, actionInProgress ->
        state.copy(
            notificationActionError = actionError,
            isNotificationActionInProgress = actionInProgress
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        DashboardUiState(isCloudConfigured = isCloudConfigured, isLoading = true)
    )

    fun selectProject(projectId: String?) {
        _selectedProjectId.value = projectId?.takeIf { it.isNotBlank() }
    }

    fun refresh() {
        _refreshTrigger.update { it + 1 }
    }

    fun markNotificationAsRead(notificationId: String, onSuccess: () -> Unit = {}) {
        runNotificationAction(onSuccess) {
            repository.markNotificationAsRead(notificationId)
        }
    }

    fun markAllNotificationsAsRead() {
        runNotificationAction {
            repository.markAllNotificationsAsRead()
        }
    }

    fun clearAllNotifications() {
        runNotificationAction {
            repository.clearNotifications()
        }
    }

    fun dismissNotificationActionError() {
        _notificationActionError.value = null
    }

    private fun runNotificationAction(
        onSuccess: () -> Unit = {},
        action: suspend () -> Unit
    ) {
        if (!_isNotificationActionInProgress.compareAndSet(false, true)) return
        val generation = notificationActionGeneration
        _notificationActionError.value = null
        val job = viewModelScope.launch {
            var succeeded = false
            try {
                action()
                succeeded = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == notificationActionGeneration) {
                    _notificationActionError.value = ERROR_NOTIFICATION_ACTION
                }
            } finally {
                if (generation == notificationActionGeneration) {
                    _isNotificationActionInProgress.value = false
                }
            }
            if (succeeded && generation == notificationActionGeneration) onSuccess()
        }
        notificationActionJob = job
        job.invokeOnCompletion {
            if (notificationActionJob === job) notificationActionJob = null
            if (generation == notificationActionGeneration) {
                _isNotificationActionInProgress.value = false
            }
        }
    }

    private fun safeLoadError(failure: Throwable): String {
        val raw = failure.message.orEmpty()
        return when {
            raw.contains("expired", ignoreCase = true) -> ERROR_SESSION_EXPIRED
            raw.contains("connect", ignoreCase = true) || raw.contains("timeout", ignoreCase = true) -> ERROR_CONNECTION
            else -> ERROR_LOAD
        }
    }

    companion object {
        const val ERROR_SESSION_EXPIRED = "SESSION_EXPIRED"
        const val ERROR_CONNECTION = "CONNECTION_FAILED"
        const val ERROR_LOAD = "LOAD_FAILED"
        const val ERROR_PROJECT_UNAVAILABLE = "PROJECT_UNAVAILABLE"
        const val ERROR_NOTIFICATION_ACTION = "NOTIFICATION_ACTION_FAILED"
    }
}
