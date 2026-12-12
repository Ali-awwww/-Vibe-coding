package com.example.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** قيمة فورية بلا حساب: تحليل محلي لنص عطل ملصوق. */
class PastedCrashAnalyzerTest {

    @Test
    fun sampleCrashExplainsNullPointerWithOwnLocation() {
        val result = PastedCrashAnalyzer.analyze(PastedCrashAnalyzer.SAMPLE_CRASH)
        assertNotNull(result)
        assertEquals(PastedCrashKind.NULL_POINTER, result!!.kind)
        assertEquals("java.lang.NullPointerException", result.exceptionType)
        assertTrue(result.location!!.contains("OrdersScreen.showOrder"))
        assertTrue(result.location!!.contains("OrdersScreen.kt:87"))
    }

    @Test
    fun pastedStackTraceWithoutLogHeaderIsRecognized() {
        val text = """
            java.lang.IndexOutOfBoundsException: Index 5 out of bounds for length 3
                at java.util.ArrayList.get(ArrayList.java:437)
                at com.example.shop.CartScreen.showItem(CartScreen.kt:54)
        """.trimIndent()
        val result = PastedCrashAnalyzer.analyze(text)
        assertNotNull(result)
        assertEquals(PastedCrashKind.INDEX_OUT_OF_BOUNDS, result!!.kind)
        assertTrue(result.location!!.contains("CartScreen.showItem"))
    }

    @Test
    fun rootCauseDrivesTheKind() {
        val text = """
            java.lang.RuntimeException: Unable to start activity
                at android.app.ActivityThread.performLaunchActivity(ActivityThread.java:3600)
            Caused by: java.net.UnknownHostException: Unable to resolve host "api.example.com"
                at com.example.shop.ApiClient.load(ApiClient.kt:31)
        """.trimIndent()
        val result = PastedCrashAnalyzer.analyze(text)
        assertNotNull(result)
        assertEquals(PastedCrashKind.NETWORK, result!!.kind)
        assertEquals("java.net.UnknownHostException", result.rootCauseType)
    }

    @Test
    fun nativeSignalAndAnrAreRecognized() {
        val native = PastedCrashAnalyzer.analyze(
            "Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 123 (main)"
        )
        assertEquals(PastedCrashKind.NATIVE, native?.kind)

        val anr = PastedCrashAnalyzer.analyze(
            "ANR in com.example.shop\nReason: Input dispatching timed out"
        )
        assertEquals(PastedCrashKind.TIMEOUT_ANR, anr?.kind)
        assertTrue(anr!!.message.contains("timed out"))
    }

    @Test
    fun garbageAndEmptyTextAreHonestlyNotRecognized() {
        assertNull(PastedCrashAnalyzer.analyze(""))
        assertNull(PastedCrashAnalyzer.analyze("مرحباً، تطبيقي لا يعمل منذ أمس"))
        assertNull(
            PastedCrashAnalyzer.analyze("سمعت أن Exception كلمة تعني استثناء")
        )
    }

    @Test
    fun unknownExceptionStillExplainsHonestly() {
        val text = """
            com.example.shop.PaymentDeclinedException: card refused
                at com.example.shop.Checkout.pay(Checkout.kt:12)
        """.trimIndent()
        val result = PastedCrashAnalyzer.analyze(text)
        assertNotNull(result)
        assertEquals(PastedCrashKind.UNKNOWN, result!!.kind)
        assertTrue(result.location!!.contains("Checkout.pay"))
    }
}
