package com.example.data.repository

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LiveAgentTransportCancellationTest {

    @Test
    fun cancellationIsRethrownInsteadOfConvertedToFailure() {
        val cancellation = CancellationException("transport cancelled")

        val thrown = try {
            runCatchingCancellable { throw cancellation }
            null
        } catch (error: CancellationException) {
            error
        }

        assertSame(cancellation, thrown)
    }

    @Test
    fun ordinaryTransportFailureIsReturnedAsFailure() {
        val failure = IllegalStateException("Shizuku unavailable")

        val result = runCatchingCancellable<String> { throw failure }

        assertSame(failure, result.exceptionOrNull())
    }

    @Test
    fun successfulTransportResultIsPreserved() {
        assertEquals("ready", runCatchingCancellable { "ready" }.getOrNull())
    }
}
