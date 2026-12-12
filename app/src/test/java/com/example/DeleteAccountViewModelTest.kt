package com.example

import com.example.domain.model.UserAccount
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.ReauthenticationRequiredException
import com.example.presentation.viewmodel.DeleteAccountError
import com.example.presentation.viewmodel.MainViewModel
import com.google.firebase.FirebaseNetworkException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config
class DeleteAccountViewModelTest {

    @Test
    fun deleteAccountSuccessClearsStateAndReportsCompletion() = runDeleteAccountTest {
        val repository = FakeDeleteAuthRepository().apply {
            deleteResult = Result.success(Unit)
        }
        val viewModel = MainViewModel(repository)
        var completed: Boolean? = null

        viewModel.deleteAccount { completed = it }
        advanceUntilIdle()

        assertEquals(true, completed)
        assertEquals(1, repository.deleteCalls)
        assertFalse(viewModel.deleteAccountState.value.isDeleting)
        assertNull(viewModel.deleteAccountState.value.error)
    }

    @Test
    fun deleteAccountStaleSessionAsksForFreshSignIn() = runDeleteAccountTest {
        val repository = FakeDeleteAuthRepository().apply {
            deleteResult = Result.failure(ReauthenticationRequiredException())
        }
        val viewModel = MainViewModel(repository)
        var completed: Boolean? = null

        viewModel.deleteAccount { completed = it }
        advanceUntilIdle()

        assertEquals(false, completed)
        assertEquals(
            DeleteAccountError.REAUTHENTICATION_REQUIRED,
            viewModel.deleteAccountState.value.error
        )
        assertFalse(viewModel.deleteAccountState.value.isDeleting)
    }

    @Test
    fun deleteAccountNetworkFailureIsReportedAsOffline() = runDeleteAccountTest {
        val repository = FakeDeleteAuthRepository().apply {
            deleteResult = Result.failure(FirebaseNetworkException("offline"))
        }
        val viewModel = MainViewModel(repository)

        viewModel.deleteAccount()
        advanceUntilIdle()

        assertEquals(
            DeleteAccountError.NETWORK_UNAVAILABLE,
            viewModel.deleteAccountState.value.error
        )

        viewModel.clearDeleteAccountError()
        assertNull(viewModel.deleteAccountState.value.error)
        assertTrue(repository.deleteCalls == 1)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun runDeleteAccountTest(block: suspend TestScope.() -> Unit) = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
        block()
    } finally {
        Dispatchers.resetMain()
    }
}

private class FakeDeleteAuthRepository : AuthRepository {
    override val currentUser: Flow<UserAccount?> = MutableStateFlow(null)

    var deleteResult: Result<Unit> = Result.success(Unit)
    var deleteCalls = 0

    override fun getCurrentUserSync(): UserAccount? = null

    override suspend fun signUp(
        email: String,
        password: String,
        displayName: String,
        organization: String
    ): Result<UserAccount> = Result.failure(UnsupportedOperationException())

    override suspend fun signIn(email: String, password: String): Result<UserAccount> =
        Result.failure(UnsupportedOperationException())

    override suspend fun signOut() = Unit

    override suspend fun resetPassword(email: String, newPassword: String): Result<Unit> =
        Result.failure(UnsupportedOperationException())

    override suspend fun signInWithGoogle(idToken: String): Result<Unit> =
        Result.failure(UnsupportedOperationException())

    override suspend fun deleteAccount(): Result<Unit> {
        deleteCalls += 1
        return deleteResult
    }
}
