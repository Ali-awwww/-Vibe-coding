package com.example.presentation.viewmodel

import com.example.util.bugreport.CrashDialogPhrases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.11 (ر-3 + ر-5): extraction covers SIGSEGV and ANR, extracts always
 * (even short pasted text), and ANR phrases no longer classify as a crash.
 * Pure JVM — no Robolectric needed.
 */
class MyAppsDiagnosisExtractionTest {

    private val target = "com.example.target"
    private val other = "com.example.other"

    private fun fatalReport(pkg: String, exception: String): String = buildString {
        appendLine("beginning of /dev/log/main")
        appendLine("01-01 00:00:00.000  1234  1234 D SomeTag: unrelated log line")
        appendLine("FATAL EXCEPTION: main")
        appendLine("Process: $pkg, PID: 1234")
        appendLine(exception)
        appendLine("\tat $pkg.MainActivity.onCreate(MainActivity.kt:42)")
        appendLine("end of report")
    }

    @Test
    fun `two crashes in one report extracts only the target crash`() {
        // Realistic separation: in a real bug report the two crashes are
        // hundreds of lines apart, so the 50-line pre-context window of
        // the target crash never reaches the other app's crash.
        val filler = (1..60).joinToString("\n") { "filler log line $it" }
        val report = fatalReport(other, "java.lang.RuntimeException: other app blew up") +
            "\n" + filler + "\n" + fatalReport(target, "java.lang.NullPointerException: target blew up")
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("NullPointerException"))
        assertFalse(section.contains("other app blew up"))
        assertFalse(section.contains(other))
    }

    @Test
    fun `short pasted text is still extracted around the target anchor`() {
        // Short (<= 30k chars) pasted text used to pass through whole,
        // leaking the other app's crash to Gemini.
        val filler = (1..60).joinToString("\n") { "filler log line $it" }
        val report = fatalReport(other, "java.lang.RuntimeException: other app blew up") +
            "\n" + filler + "\n" + fatalReport(target, "java.lang.IllegalStateException: target blew up")
        assertTrue(report.length <= MyAppsDiagnosisConfig.MAX_ANALYSIS_CHARS)
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("IllegalStateException"))
        assertFalse(section.contains("other app blew up"))
    }

    @Test
    fun `sigsegv tombstone is extracted with the native signal`() {
        val report = buildString {
            appendLine("some unrelated logcat lines")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("Build fingerprint: 'brand/device:13'")
            appendLine("Revision: '0'")
            appendLine("ABI: 'arm64'")
            appendLine("Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0")
            appendLine("    #00 pc 000000000001234  /data/app/$target/lib/arm64/libnative.so")
        }
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("Fatal signal 11 (SIGSEGV)"))
        assertTrue(section.contains("libnative.so"))
        assertEquals("SIGSEGV", extractExceptionType(section))
    }

    @Test
    fun `anr section is extracted around ANR in target package`() {
        val report = buildString {
            appendLine("unrelated log lines from other apps")
            appendLine("ANR in $target")
            appendLine("PID: 1234")
            appendLine("Reason: Input dispatching timed out")
            appendLine("Load: 3.5 / 2.1 / 1.0")
            appendLine("\"main\" prio=5 tid=1 Runnable")
        }
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("ANR in $target"))
        assertTrue(section.contains("Input dispatching timed out"))
        assertEquals("ANR", extractExceptionType(section))
    }

    @Test
    fun `no anchor returns the text as-is instead of inventing an extraction`() {
        val plain = "just some pasted log lines with no crash marker at all"
        assertEquals(plain, extractCrashSection(plain, target))
    }

    @Test
    fun `fifty lines of pre-crash context are kept`() {
        val before = (1..100).joinToString("\n") { "context line $it" }
        val report = "$before\n" + fatalReport(target, "java.lang.RuntimeException: boom")
        val section = extractCrashSection(report, target)
        // Exactly 50 lines before the anchor line are kept: the 2 report
        // lines plus context lines 53..100; line 52 and earlier are cut.
        assertTrue(section.contains("context line 100"))
        assertTrue(section.contains("context line 53"))
        // Exact-line match: substring checks would false-positive here
        // ("context line 1" is a prefix of "context line 100").
        assertFalse(section.lines().contains("context line 52"))
        assertFalse(section.lines().contains("context line 1"))
    }

    @Test
    fun `fatal exception type is still extracted`() {
        val section = extractCrashSection(fatalReport(target, "java.lang.NullPointerException: boom"), target)
        assertEquals("java.lang.NullPointerException", extractExceptionType(section))
    }

    // ---- ر-5: ANR phrases are separate from crash phrases ----

    @Test
    fun `anr dialog is not a crash dialog`() {
        val anrTexts = listOf("تطبيق واتساب لا يستجيب", "App isn't responding")
        assertEquals(CrashDialogPhrases.DialogKind.ANR, CrashDialogPhrases.detectDialogKind(anrTexts))
        assertFalse(CrashDialogPhrases.containsCrashPhrase(anrTexts))
        assertTrue(CrashDialogPhrases.containsAnrPhrase(anrTexts))
    }

    @Test
    fun `crash dialog is still a crash dialog`() {
        val crashTexts = listOf("توقف التطبيق عن العمل")
        assertEquals(CrashDialogPhrases.DialogKind.CRASH, CrashDialogPhrases.detectDialogKind(crashTexts))
        assertTrue(CrashDialogPhrases.containsCrashPhrase(crashTexts))
        assertFalse(CrashDialogPhrases.containsAnrPhrase(crashTexts))
    }

    @Test
    fun `crash wins when both phrases appear`() {
        val texts = listOf("التطبيق لا يستجيب", "توقف التطبيق")
        assertEquals(CrashDialogPhrases.DialogKind.CRASH, CrashDialogPhrases.detectDialogKind(texts))
    }

    @Test
    fun `empty screen texts detect no dialog`() {
        assertEquals(CrashDialogPhrases.DialogKind.NONE, CrashDialogPhrases.detectDialogKind(emptyList()))
        assertFalse(CrashDialogPhrases.containsCrashPhrase(emptyList()))
        assertFalse(CrashDialogPhrases.containsAnrPhrase(emptyList()))
    }

    // ---- ر-4: first-aid steps are ordered cheapest to most expensive ----

    @Test
    fun `first aid steps are ordered force-stop first clear-data last`() {
        val ordered = FirstAidStep.ORDERED
        assertEquals(FirstAidStep.FORCE_STOP, ordered.first())
        assertEquals(FirstAidStep.CLEAR_DATA, ordered.last())
        assertEquals(6, ordered.size)
        assertTrue(FirstAidStep.CLEAR_DATA.isLastResort)
        assertFalse(FirstAidStep.FORCE_STOP.isLastResort)
        assertFalse(FirstAidStep.CLEAR_CACHE.isLastResort)
    }

    // ---- جولة إصلاح ثانية (D1/D3/D4/D7/D8) ----

    @Test
    fun `target crash first other crash later is truncated at the next anchor D1`() {
        // Mirror of the builder's other-first test: the tester proved the
        // forward leak — target first + other 60 lines later leaked the
        // other crash into the section sent to Gemini.
        val filler = (1..60).joinToString("\n") { "filler log line $it" }
        val report = fatalReport(target, "java.lang.NullPointerException: target blew up") +
            "\n" + filler + "\n" + fatalReport(other, "java.lang.RuntimeException: other app blew up")
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("NullPointerException"))
        assertFalse(section.contains("other app blew up"))
        assertFalse(section.contains(other))
    }

    @Test
    fun `two crashes for the same app keep only the first D1`() {
        val filler = (1..60).joinToString("\n") { "filler log line $it" }
        val report = fatalReport(target, "java.lang.RuntimeException: first boom") +
            "\n" + filler + "\n" + fatalReport(target, "java.lang.IllegalStateException: second boom")
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("first boom"))
        assertFalse(section.contains("second boom"))
    }

    @Test
    fun `sigsegv for target then fatal for other is truncated at the other fatal D1`() {
        val sig = buildString {
            appendLine("some unrelated logcat lines")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("Build fingerprint: 'brand/device:13'")
            appendLine("Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0")
            appendLine("    #00 pc 000000000001234  /data/app/$target/lib/arm64/libnative.so")
        }
        val filler = (1..60).joinToString("\n") { "filler log line $it" }
        val report = sig + "\n" + filler + "\n" +
            fatalReport(other, "java.lang.RuntimeException: other app blew up")
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("Fatal signal 11 (SIGSEGV)"))
        assertFalse(section.contains("other app blew up"))
    }

    @Test
    fun `other app fatal only is not attributed to the target D3`() {
        val report = fatalReport(other, "java.lang.RuntimeException: other only")
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.NONE, extraction.anchorKind)
        assertEquals(-1, extraction.anchorOffsetInSection)
        // No target anchor: the text is returned unanchored, as-is.
        assertEquals(report, extraction.section)
        // And no exception type is attributed to the target.
        assertNull(extractExceptionType(extraction))
    }

    @Test
    fun `other app anr only is not attributed to the target D3`() {
        val report = "log\nANR in $other\nReason: Input dispatching timed out\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.NONE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
    }

    @Test
    fun `fatal preceded by anr in pre-context keeps the fatal exception type D4`() {
        // Mirror of the tester's E14: an ANR line for another app inside
        // the 50-line pre-window used to make a Java crash type as "ANR".
        val pre = buildString {
            for (i in 1..10) appendLine("context line $i")
            appendLine("ANR in $other")
            for (i in 11..20) appendLine("context line $i")
        }
        val report = pre + fatalReport(target, "java.lang.RuntimeException: boom")
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.RuntimeException", extractExceptionType(extraction))
        // The legacy section-only overload agrees (last anchor wins).
        assertEquals("java.lang.RuntimeException", extractExceptionType(extraction.section))
    }

    @Test
    fun `section is exactly max chars when the other crash is far beyond the window D8`() {
        // Mirror of the tester's follow-up repro: target FATAL first, the
        // other crash 40_000 chars later — the old section was 30_027.
        val bigFiller = "x".repeat(40_000) + "\n"
        val report = fatalReport(target, "java.lang.NullPointerException: target blew up") +
            "\n" + bigFiller + "\n" + fatalReport(other, "java.lang.RuntimeException: other app blew up")
        val section = extractCrashSection(report, target)
        assertEquals(MyAppsDiagnosisConfig.MAX_ANALYSIS_CHARS, section.length)
        assertTrue(section.contains("target blew up"))
        assertFalse(section.contains("other app blew up"))
    }

    @Test
    fun `section is exactly max chars when the pre-window alone overflows the cap D8`() {
        // 100 lines of 100-char context before the anchor: the old section
        // was pre-window (50 lines) + 30_000 chars after the anchor.
        val before = (1..100).joinToString("\n") { "c".repeat(100) }
        val after = "y".repeat(40_000)
        val report = "$before\n" + fatalReport(target, "java.lang.RuntimeException: boom") + after
        val section = extractCrashSection(report, target)
        assertEquals(MyAppsDiagnosisConfig.MAX_ANALYSIS_CHARS, section.length)
        assertTrue(section.contains("java.lang.RuntimeException: boom"))
    }

    @Test
    fun `anr phrase without n't is detected D7`() {
        val texts = listOf("App is not responding")
        assertEquals(CrashDialogPhrases.DialogKind.ANR, CrashDialogPhrases.detectDialogKind(texts))
        assertTrue(CrashDialogPhrases.containsAnrPhrase(texts))
        assertFalse(CrashDialogPhrases.containsCrashPhrase(texts))
    }

    @Test
    fun `crash still wins over not responding phrase D7`() {
        val texts = listOf("App is not responding", "توقف التطبيق")
        assertEquals(CrashDialogPhrases.DialogKind.CRASH, CrashDialogPhrases.detectDialogKind(texts))
    }
}
