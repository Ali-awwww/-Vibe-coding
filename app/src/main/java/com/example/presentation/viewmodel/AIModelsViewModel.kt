package com.example.presentation.viewmodel

import androidx.lifecycle.ViewModel
import com.example.R
import androidx.lifecycle.viewModelScope
import com.example.domain.model.*
import com.example.domain.repository.AIModelRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

data class AIModelsUiState(
    val isAuthenticated: Boolean = false,
    val providers: List<AIProvider> = emptyList(),
    val models: List<AIModel> = emptyList(),
    val selectedProvider: AIProvider? = null,
    val isLoading: Boolean = false,
    val isLoadError: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val defaultModelId: String? = null,
    val freeOnly: Boolean = true,
    val autoSelectFree: Boolean = true,
    val recentLogs: List<AIUsageLog> = emptyList(),
    val totalCost: Double = 0.0,
    val successCount: Int = 0,
    val failedCount: Int = 0,
    val lastSuccessAt: Long? = null,
    val hasUnpricedUsage: Boolean = false,
    val feedbackMessageResId: Int? = null
)

class AIModelsViewModel(
    private val aiModelRepository: AIModelRepository,
    private val authRepository: com.example.domain.repository.AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AIModelsUiState())
    val uiState: StateFlow<AIModelsUiState> = _uiState.asStateFlow()
    private val currentUser = authRepository.currentUser.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val refreshTrigger = MutableStateFlow(0)
    private val activeOperations = MutableStateFlow(0)
    private var observedUserId: String? = null

    init {
        viewModelScope.launch {
            currentUser
                .map { user -> user?.takeIf { it.id.isNotBlank() } }
                .distinctUntilChangedBy { it?.id }
                .flatMapLatest { user ->
                    if (user == null) {
                        flowOf(AIModelsUiState(isAuthenticated = false))
                    } else {
                        refreshTrigger.flatMapLatest {
                            val userId = user.id
                            val usageWindowStart = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000L
                            val source = combine(
                                aiModelRepository.getProviders(userId),
                                aiModelRepository.getUserSettings(userId),
                                aiModelRepository.getRecentUsageLogs(userId),
                                aiModelRepository.getTotalCost(userId, usageWindowStart),
                                aiModelRepository.hasUnpricedUsageSince(userId, usageWindowStart)
                            ) { providers, settings, logs, cost, hasUnpricedUsage ->
                                val freeOnly = settings?.freeOnly ?: true
                                val models = aiModelRepository.getAllAvailableModels(userId, freeOnly).first()
                                val defaultModelId = aiModelRepository.getDefaultModel(userId)
                                    ?.id
                                    ?.takeIf { availableId -> models.any { it.id == availableId } }
                                AIModelsUiState(
                                    isAuthenticated = true,
                                    providers = providers,
                                    models = models,
                                    recentLogs = logs,
                                    totalCost = cost ?: 0.0,
                                    defaultModelId = defaultModelId,
                                    freeOnly = freeOnly,
                                    autoSelectFree = settings?.autoSelectFree ?: true,
                                    successCount = logs.count { it.isSuccess },
                                    failedCount = logs.count { !it.isSuccess },
                                    lastSuccessAt = logs.firstOrNull { it.isSuccess }?.timestamp,
                                    hasUnpricedUsage = hasUnpricedUsage
                                )
                            }
                                .onStart { emit(AIModelsUiState(isAuthenticated = true, isLoading = true)) }
                                .catch {
                                    emit(
                                        AIModelsUiState(
                                            isAuthenticated = true,
                                            isLoadError = true,
                                            error = LOAD_ERROR,
                                            feedbackMessageResId = R.string.ai_models_feedback_load_error
                                        )
                                    )
                                }

                            combine(source, activeOperations) { state, count ->
                                state.copy(isLoading = state.isLoading || count > 0)
                            }
                        }
                    }
                }
                .collect { state ->
                    val activeUserId = currentUserId()
                    if (activeUserId != observedUserId) {
                        observedUserId = activeUserId
                        _uiState.value = state
                    } else {
                        _uiState.update { current ->
                            state.copy(
                                error = current.error,
                                message = current.message,
                                feedbackMessageResId = current.feedbackMessageResId
                            )
                        }
                    }
                }
        }
    }

    fun refresh() {
        _uiState.update {
            it.copy(isLoadError = false, error = null, message = null, feedbackMessageResId = null)
        }
        refreshTrigger.update { it + 1 }
    }

    fun addProvider(name: String, type: AIProviderType, apiKey: String, baseUrl: String? = null) {
        val userId = requireAuthenticatedUserId() ?: return
        val normalizedName = name.trim()
        val normalizedKey = apiKey.trim()
        if (normalizedName.isEmpty() || normalizedKey.isEmpty()) {
            _uiState.update {
                it.copy(
                    error = INPUT_ERROR,
                    message = null,
                    feedbackMessageResId = R.string.ai_models_feedback_input_error
                )
            }
            return
        }
        // v1.0.13: يُولَّد معرّف المزود هنا (لا داخل العملية) ليُمرَّر
        // إلى runOperation — فتُحلّ رسالة MISCONFIGURED بحسب نوعه.
        val providerId = UUID.randomUUID().toString()
        viewModelScope.launch {
            runOperation(
                userId,
                "تم حفظ المزود ومزامنة نماذجه بنجاح.",
                "تعذر حفظ المزود أو مزامنة نماذجه. تحقق من المفتاح والاتصال.",
                R.string.ai_models_feedback_add_success,
                R.string.ai_models_feedback_add_failure,
                providerId = providerId
            ) {
                val provider = AIProvider(
                    id = providerId,
                    userId = userId,
                    name = normalizedName,
                    type = type,
                    apiKey = normalizedKey,
                    baseUrl = baseUrl?.trim()?.takeIf { it.isNotEmpty() },
                    status = AIProviderStatus.DISCONNECTED
                )
                aiModelRepository.addProvider(provider)
                val result = aiModelRepository.syncModels(userId, provider.id)
                if (result.isFailure) {
                    markProviderFailure(userId, provider.id, result.exceptionOrNull())
                    throw result.exceptionOrNull() ?: IllegalStateException()
                }
            }
        }
    }

    fun deleteProvider(providerId: String) {
        val userId = requireAuthenticatedUserId() ?: return
        viewModelScope.launch {
            runOperation(
                userId,
                "تم حذف المزود ونماذجه.",
                "تعذر حذف المزود. أعد المحاولة.",
                R.string.ai_models_feedback_delete_success,
                R.string.ai_models_feedback_delete_failure,
                providerId = providerId
            ) {
                aiModelRepository.deleteProvider(userId, providerId)
            }
        }
    }

    /**
     * تعديل مفتاح مزود قائم (v1.0.12 F3): يحدّث المفتاح وحده — يبقى
     * معرّف المزود ونماذجه المتزامنة كما هي، خلاف الحذف وإعادة الإضافة.
     * المفتاح الفارغ يُرفض قبل أي طلب (كما في addProvider)؛ وبعد الحفظ
     * يعيد المستخدم اختبار الاتصال أو مزامنة النماذج بالمفتاح الجديد.
     */
    fun updateProviderKey(providerId: String, apiKey: String) {
        val userId = requireAuthenticatedUserId() ?: return
        val normalizedKey = apiKey.trim()
        if (normalizedKey.isEmpty()) {
            _uiState.update {
                it.copy(
                    error = INPUT_ERROR,
                    message = null,
                    feedbackMessageResId = R.string.ai_models_feedback_input_error
                )
            }
            return
        }
        viewModelScope.launch {
            runOperation(
                userId,
                "تم تحديث مفتاح المزود. اختبر الاتصال أو حدّث النماذج بالمفتاح الجديد.",
                "تعذر تحديث مفتاح المزود. تحقق من المفتاح وأعد المحاولة.",
                R.string.ai_models_feedback_edit_key_success,
                R.string.ai_models_feedback_edit_key_failure,
                providerId = providerId
            ) {
                aiModelRepository.updateProviderApiKey(userId, providerId, normalizedKey)
            }
        }
    }

    fun syncModels(providerId: String) {
        val userId = requireAuthenticatedUserId() ?: return
        viewModelScope.launch {
            runOperation(
                userId,
                "تم تحديث قائمة النماذج.",
                "تعذر تحديث النماذج. تحقق من اتصال المزود.",
                R.string.ai_models_feedback_sync_success,
                R.string.ai_models_feedback_sync_failure,
                providerId = providerId
            ) {
                val result = aiModelRepository.syncModels(userId, providerId)
                if (result.isFailure) {
                    markProviderFailure(userId, providerId, result.exceptionOrNull())
                    throw result.exceptionOrNull() ?: IllegalStateException()
                }
            }
        }
    }

    fun testConnection(providerId: String) {
        val userId = requireAuthenticatedUserId() ?: return
        viewModelScope.launch {
            runOperation(
                userId,
                "نجح اختبار الاتصال الفعلي بالمزود.",
                "تعذر اختبار اتصال المزود. تحقق من المفتاح والاتصال.",
                R.string.ai_models_feedback_test_success,
                R.string.ai_models_feedback_test_failure,
                providerId = providerId
            ) {
                val result = aiModelRepository.testConnection(userId, providerId)
                if (result.isFailure) {
                    markProviderFailure(userId, providerId, result.exceptionOrNull())
                    throw result.exceptionOrNull() ?: IllegalStateException()
                }
                aiModelRepository.updateProviderStatus(
                    userId, providerId, AIProviderStatus.CONNECTED, System.currentTimeMillis()
                )
            }
        }
    }

    fun setDefaultModel(modelId: String) {
        val userId = requireAuthenticatedUserId() ?: return
        viewModelScope.launch {
            runOperation(
                userId,
                "تم حفظ النموذج الافتراضي.",
                "تعذر حفظ النموذج الافتراضي.",
                R.string.ai_models_feedback_default_success,
                R.string.ai_models_feedback_default_failure
            ) {
                aiModelRepository.setDefaultModel(userId, modelId)
            }
        }
    }

    fun toggleFreeOnly(freeOnly: Boolean) {
        val userId = requireAuthenticatedUserId() ?: return
        viewModelScope.launch {
            runOperation(
                userId,
                "تم تحديث إعداد النماذج المجانية.",
                "تعذر حفظ إعداد النماذج المجانية.",
                R.string.ai_models_feedback_free_success,
                R.string.ai_models_feedback_free_failure
            ) {
                val current = aiModelRepository.getUserSettings(userId).first()
                aiModelRepository.updateUserSettings(
                    (current ?: AIUserSettings(userId = userId)).copy(
                        freeOnly = freeOnly,
                        lastModified = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun toggleAutoSelect(autoSelect: Boolean) {
        val userId = requireAuthenticatedUserId() ?: return
        viewModelScope.launch {
            runOperation(
                userId,
                "تم تحديث إعداد الاختيار الذكي.",
                "تعذر حفظ إعداد الاختيار الذكي.",
                R.string.ai_models_feedback_auto_success,
                R.string.ai_models_feedback_auto_failure
            ) {
                val current = aiModelRepository.getUserSettings(userId).first()
                aiModelRepository.updateUserSettings(
                    (current ?: AIUserSettings(userId = userId)).copy(
                        autoSelectFree = autoSelect,
                        lastModified = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun clearFeedback() {
        _uiState.update {
            it.copy(error = null, message = null, feedbackMessageResId = null)
        }
    }

    fun clearError() = clearFeedback()

    private fun currentUserId(): String? = currentUser.value?.id?.takeIf { it.isNotBlank() }
    private fun requireAuthenticatedUserId(): String? {
        val userId = currentUserId()
        if (userId == null) {
            _uiState.update {
                it.copy(
                    error = AUTH_REQUIRED_ERROR,
                    message = null,
                    feedbackMessageResId = R.string.ai_models_feedback_auth_required
                )
            }
        }
        return userId
    }
    private fun isCurrentUser(userId: String): Boolean = currentUserId() == userId

    private suspend fun markProviderFailure(userId: String, providerId: String, failure: Throwable?) {
        val status = when ((failure as? AIProviderOperationException)?.kind) {
            AIProviderFailureKind.RATE_LIMITED -> AIProviderStatus.RATE_LIMITED
            AIProviderFailureKind.UNSUPPORTED -> AIProviderStatus.UNSUPPORTED
            else -> AIProviderStatus.ERROR
        }
        try {
            aiModelRepository.updateProviderStatus(userId, providerId, status, System.currentTimeMillis())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Preserve the original provider-operation failure for the user.
        }
    }

    private suspend fun runOperation(
        userId: String,
        successMessage: String,
        failureMessage: String,
        successMessageResId: Int,
        failureMessageResId: Int,
        providerId: String? = null,
        action: suspend () -> Unit
    ) {
        activeOperations.update { it + 1 }
        try {
            action()
            if (isCurrentUser(userId)) {
                _uiState.update {
                    it.copy(
                        error = null,
                        message = successMessage,
                        feedbackMessageResId = successMessageResId
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (isCurrentUser(userId)) {
                // v1.0.13 (F3 MISCONFIGURED scope): زر «تعديل المفتاح»
                // موجود لبطاقة OpenRouter فقط (AIModelsComponents:
                // canEditKey) — فالرسالة تشير إليه فقط حين يكون
                // المزود الفاشل OpenRouter؛ ولمزود بلا زر تُستخدم
                // صياغة محايدة لا تشير إلى زر غير موجود. بلا سياق
                // مزود (null) تُحفظ الصياغة الحالية (سلوك v1.0.12).
                val canEditKey = providerId?.let { id ->
                    _uiState.value.providers.firstOrNull { it.id == id }?.type
                }?.let { it == AIProviderType.OPEN_ROUTER }
                val safeMessage = failure.toProviderFailureMessage(canEditKey) ?: failureMessage
                val safeMessageResId = failure.toProviderFailureResource(canEditKey) ?: failureMessageResId
                _uiState.update {
                    it.copy(
                        error = safeMessage,
                        message = null,
                        feedbackMessageResId = safeMessageResId
                    )
                }
            }
        } finally {
            activeOperations.update { (it - 1).coerceAtLeast(0) }
        }
    }

    private fun Throwable.toProviderFailureResource(canEditKey: Boolean? = null): Int? =
        when ((this as? AIProviderOperationException)?.kind) {
            // v1.0.13 (F3 MISCONFIGURED scope): صياغة تشير إلى زر
            // التعديل فقط حين يكون للمزود زر فعلاً (OpenRouter).
            AIProviderFailureKind.MISCONFIGURED ->
                if (canEditKey == false) R.string.ai_models_failure_misconfigured_no_edit
                else R.string.ai_models_failure_misconfigured
            AIProviderFailureKind.INVALID_CREDENTIALS -> R.string.ai_models_failure_invalid_credentials
            AIProviderFailureKind.ACCESS_DENIED -> R.string.ai_models_failure_access_denied
            AIProviderFailureKind.QUOTA_EXCEEDED -> R.string.ai_models_failure_quota_exceeded
            AIProviderFailureKind.RATE_LIMITED -> R.string.ai_models_failure_rate_limited
            AIProviderFailureKind.TIMEOUT -> R.string.ai_models_failure_timeout
            AIProviderFailureKind.EMPTY_RESPONSE -> R.string.ai_models_failure_empty_response
            AIProviderFailureKind.NETWORK -> R.string.ai_models_failure_network
            AIProviderFailureKind.SERVICE_UNAVAILABLE -> R.string.ai_models_failure_service_unavailable
            AIProviderFailureKind.UNSUPPORTED -> R.string.ai_models_failure_unsupported
            AIProviderFailureKind.UNKNOWN, null -> null
        }

    private fun Throwable.toProviderFailureMessage(canEditKey: Boolean? = null): String? =
        when ((this as? AIProviderOperationException)?.kind) {
            // F3 (v1.0.12): رسالة MISCONFIGURED تشير إلى إجراء التعديل —
            // كان المستخدم يُقال له «البيانات غير مكتملة» بلا أي طريق
            // سوى الحذف (الذي يحذف النماذج أيضاً) وإعادة الإضافة.
            // v1.0.13: الإشارة إلى زر التعديل فقط حين يكون للمزود زر
            // فعلاً (OpenRouter)؛ وإلا صياغة محايدة بلا زر.
            AIProviderFailureKind.MISCONFIGURED ->
                if (canEditKey == false) "بيانات المزود أو مفتاح API غير مكتملة. تحقق من إعدادات المزود ثم أعد المحاولة — لا حاجة لحذف المزود."
                else "بيانات المزود أو مفتاح API غير مكتملة. عدّل مفتاح المزود من بطاقته («تعديل المفتاح») ثم أعد المحاولة — لا حاجة لحذف المزود."
            AIProviderFailureKind.INVALID_CREDENTIALS -> "مفتاح API غير صالح أو منتهي الصلاحية."
            AIProviderFailureKind.ACCESS_DENIED -> "المزود رفض صلاحيات مفتاح API."
            AIProviderFailureKind.QUOTA_EXCEEDED -> "رصيد المزود أو حصته غير كافية."
            AIProviderFailureKind.RATE_LIMITED -> "وصلت إلى حد الطلبات لدى المزود. انتظر ثم أعد المحاولة."
            AIProviderFailureKind.TIMEOUT -> "انتهت مهلة الاتصال بالمزود."
            AIProviderFailureKind.EMPTY_RESPONSE -> "استجاب المزود دون محتوى صالح."
            AIProviderFailureKind.NETWORK -> "تعذر الوصول إلى المزود. تحقق من اتصال الشبكة."
            AIProviderFailureKind.SERVICE_UNAVAILABLE -> "خدمة المزود غير متاحة حالياً."
            AIProviderFailureKind.UNSUPPORTED -> "نوع المزود هذا غير مدعوم حالياً."
            AIProviderFailureKind.UNKNOWN, null -> null
        }

    private companion object {
        const val LOAD_ERROR = "تعذر تحميل إعدادات مزودي الذكاء الاصطناعي."
        const val INPUT_ERROR = "أدخل اسم المزود ومفتاح API."
        const val AUTH_REQUIRED_ERROR = "يرجى تسجيل الدخول لإدارة مزودي الذكاء الاصطناعي."
    }
}
