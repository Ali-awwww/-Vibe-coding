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
        assertEquals("SIGSEGV", extractExceptionType(extractCrash(report, target)))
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
        assertEquals("ANR", extractExceptionType(extractCrash(report, target)))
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
        val extraction = extractCrash(fatalReport(target, "java.lang.NullPointerException: boom"), target)
        assertEquals("java.lang.NullPointerException", extractExceptionType(extraction))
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

    // ---- v1.0.12 (N1/N2) ----

    @Test
    fun `tombstone anchor keeps the following signal line and pc lines N1 G5`() {
        // Exact repro of the tester's G5: the tombstone block mentions the
        // target package in the pid/tid/name line BEFORE the Fatal signal
        // line, so the stars anchor wins — and D1 used to truncate the
        // section AT the signal line, losing it and the pc/fault-addr
        // lines from the section sent to Gemini (type stayed SIGSEGV).
        // The pc lines use system libraries (no package in the path), as
        // in a real tombstone: the package appears only in the pid line,
        // so the SIGSEGV branch does not claim the block first.
        val report = buildString {
            appendLine("some unrelated logcat lines")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("Build fingerprint: 'brand/device:13'")
            appendLine("Revision: '0'")
            appendLine("ABI: 'arm64'")
            appendLine("pid: 1234, tid: 1234, name: $target  >>> $target <<<")
            appendLine("Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0")
            appendLine("    #00 pc 000000000001234  /apex/com.android.runtime/lib64/bionic/libc.so")
            appendLine("    #01 pc 000000000005678  /apex/com.android.runtime/lib64/bionic/libc.so (offset)")
            appendLine("backtrace:")
            appendLine("    #00 pc 000000000001234  /apex/com.android.runtime/lib64/bionic/libc.so")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("Fatal signal 11 (SIGSEGV)"))
        assertTrue(extraction.section.contains("fault addr 0x0"))
        assertTrue(extraction.section.contains("#00 pc 000000000001234"))
        assertTrue(extraction.section.contains("libc.so"))
    }

    @Test
    fun `tombstone anchor still truncates at a later other-app crash after the signal N1`() {
        // The signal line is kept, but a FATAL for another app AFTER the
        // tombstone block must still be cut (D1 behaviour preserved).
        val tombstone = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 1234, tid: 1234, name: $target  >>> $target <<<")
            appendLine("Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0")
            appendLine("    #00 pc 000000000001234  /apex/com.android.runtime/lib64/bionic/libc.so")
        }
        val filler = (1..60).joinToString("\n") { "filler log line $it" }
        val report = tombstone + "\n" + filler + "\n" +
            fatalReport(other, "java.lang.RuntimeException: other app blew up")
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("Fatal signal 11 (SIGSEGV)"))
        assertTrue(section.contains("#00 pc 000000000001234"))
        assertFalse(section.contains("other app blew up"))
        assertFalse(section.contains(other))
    }

    @Test
    fun `same-line anchor stays in section N2 documented limit`() {
        // The tester's G6 (manufactured edge): one line holding both
        // "FATAL EXCEPTION: main" and "ANR in <other>". The same-line
        // truncation was ATTEMPTED in this cycle and REVERTED: it cut the
        // section to "FATAL EXCEPTION: main " alone, losing the target's
        // own exception lines below it. Real bug reports put each anchor
        // on its own line, so this stays a documented limit, not a fix.
        val report = "FATAL EXCEPTION: main ANR in $other\n" +
            "Process: $target, PID: 1234\n" +
            "java.lang.NullPointerException: target blew up\n"
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("NullPointerException"))
        assertTrue(section.contains("ANR in $other"))
    }

    @Test
    fun `normal fatal line is not truncated N2 regression`() {
        // A normal FATAL line followed by its stack trace keeps the whole
        // section — the reverted same-line search must not have cut it.
        val report = fatalReport(target, "java.lang.NullPointerException: boom")
        val section = extractCrashSection(report, target)
        assertEquals(report, section)
        assertTrue(section.contains("at $target.MainActivity.onCreate"))
    }

    // ---- جولة إصلاح ثانية v1.0.12 (D1/N3) ----

    @Test
    fun `other tombstone first target second extracts only the target tombstone D1 round 2`() {
        // Exact repro of the tester's D1 (QaSigsegvProbe V1 / QaExtract1012
        // case 9): the other's tombstone first, 60 filler lines, then the
        // target's tombstone. Before the fix the section sent to Gemini
        // was the OTHER's crash whole (kind SIGSEGV, fault 0x1111) and
        // the target's own crash was cut out entirely.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("Fatal signal 11 (SIGSEGV), code 1, fault addr 0x1111")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
            for (i in 1..60) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            appendLine("Fatal signal 11 (SIGSEGV), code 1, fault addr 0x2222")
            appendLine("    #00 pc 00000000000bbbbb  /system/lib/libtarget.so")
        }
        val extraction = extractCrash(report, target)
        // The package evidence for the other block is its pid line, which
        // the tombstone branch owns — the SIGSEGV branch must not claim
        // it via the target's later tombstone. Kind stays TOMBSTONE (N1)
        // and the type stays SIGSEGV.
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("fault addr 0x2222"))
        assertFalse(extraction.section.contains("fault addr 0x1111"))
        assertFalse(extraction.section.contains(other))
    }

    @Test
    fun `target tombstone first other second still extracts only the target D1 round 2`() {
        // Control (QaSigsegvProbe V2): target first, other second — was
        // already correct before the fix and must stay correct.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            appendLine("Fatal signal 11 (SIGSEGV), code 1, fault addr 0x2222")
            appendLine("    #00 pc 00000000000bbbbb  /system/lib/libtarget.so")
            for (i in 1..60) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("Fatal signal 11 (SIGSEGV), code 1, fault addr 0x1111")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("fault addr 0x2222"))
        assertFalse(extraction.section.contains("fault addr 0x1111"))
    }

    @Test
    fun `other sigsegv only plus unrelated later target mention is not attributed as target sigsegv D1 round 2`() {
        // Control (QaSigsegvProbe V3): the other's SIGSEGV alone, plus a
        // later unrelated log line mentioning the target package
        // («Start proc <target>»). Before the fix that stray mention
        // inside the 4000-char window was enough to anchor the other's
        // signal line as the target's SIGSEGV. After the fix the
        // anchor is the package mention itself (PACKAGE fallback) and
        // no SIGSEGV type is attributed to the target.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("Fatal signal 11 (SIGSEGV), code 1, fault addr 0x1111")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
            appendLine("I/ActivityManager: Start proc $target for activity")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
        assertTrue(extraction.section.substring(extraction.anchorOffsetInSection).startsWith(target))
    }

    @Test
    fun `anr phrase inside an exception message does not truncate the target stack trace N3 round 2`() {
        // Exact repro of the tester's N3 (QaAnrSubstringProbe): the
        // target's FATAL message itself contains «ANR in <other>» and
        // two frames follow — before the fix the section ended
        // mid-message («...IllegalStateException: ») and both frames
        // were lost.
        val report = "FATAL EXCEPTION: main\n" +
            "Process: $target, PID: 1234\n" +
            "java.lang.RuntimeException: boom\n" +
            "Caused by: java.lang.IllegalStateException: ANR in $other detected during init\n" +
            " at $target.Deep.stack(Deep.kt:99)\n" +
            " at $target.Main.run(Main.kt:42)\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.RuntimeException", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("Deep.stack(Deep.kt:99)"))
        assertTrue(extraction.section.contains("Main.run(Main.kt:42)"))
    }

    @Test
    fun `real line-start anr anchor still truncates the section N3 round 2`() {
        // Control (QaAnrSubstringProbe): a genuine ANR anchor line (the
        // line STARTS with «ANR in ») after the target's FATAL must
        // still cut the section there — the target's frame is kept and
        // the other app's crash is cut.
        val report = "FATAL EXCEPTION: main\n" +
            "Process: $target, PID: 1234\n" +
            "java.lang.RuntimeException: boom\n" +
            " at $target.Main.run(Main.kt:42)\n" +
            "ANR in $other\n" +
            "java.lang.RuntimeException: other\n"
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("Main.run(Main.kt:42)"))
        assertFalse(section.contains(other))
    }

    // ---- جولة إصلاح ثالثة v1.0.12 (F1/F7) ----

    @Test
    fun `other fatal plus stray target mention within 2000 chars is not attributed as target fatal F1 round 3`() {
        // Exact repro of the re-reviewer's F1 probe: the other app's
        // FATAL, then ordinary log lines, then a stray «Start proc
        // <target>» line well inside the old +2000 window. Before the
        // fix the other's FATAL anchored as the target's (kind FATAL,
        // type NullPointerException). After the fix the FATAL branch
        // only trusts the crash block itself (Process: line + frames),
        // so the anchor falls back to the package mention itself.
        val report = buildString {
            appendLine("FATAL EXCEPTION: main")
            appendLine("Process: $other, PID: 111")
            appendLine("java.lang.NullPointerException: other blew up")
            appendLine(" at $other.Main.run(Main.kt:10)")
            appendLine(" at $other.App.onCreate(App.kt:20)")
            for (i in 0..9) appendLine("unrelated log line $i")
            appendLine("I/ActivityManager: Start proc $target for activity")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
        assertTrue(extraction.section.substring(extraction.anchorOffsetInSection).startsWith(target))
    }

    @Test
    fun `other fatal plus stray target mention beyond 2000 chars stays unattributed F1 control round 3`() {
        // Control of the re-reviewer's F2 probe: the same stray mention
        // pushed beyond 2000 chars. It was already PACKAGE/null before
        // the fix (the +2000 window was the mechanism) and must stay so.
        val report = buildString {
            appendLine("FATAL EXCEPTION: main")
            appendLine("Process: $other, PID: 111")
            appendLine("java.lang.NullPointerException: other blew up")
            appendLine(" at $other.Main.run(Main.kt:10)")
            for (i in 0..119) appendLine("unrelated log line number $i padding padding")
            appendLine("I/ActivityManager: Start proc $target for activity")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
    }

    @Test
    fun `target fatal still anchors via its process line F1 round 3`() {
        // The target's own FATAL must keep anchoring exactly as before.
        val extraction = extractCrash(fatalReport(target, "java.lang.NullPointerException: target blew up"), target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.NullPointerException", extractExceptionType(extraction))
    }

    @Test
    fun `target fatal still anchors via stack frames alone F1 round 3`() {
        // Frames are evidence too (per the reviewer's prescription):
        // the Process: line names the other app, but a target frame is
        // on the stack, so the FATAL still anchors to the target.
        val report = "FATAL EXCEPTION: main\n" +
            "Process: $other, PID: 111\n" +
            "java.lang.RuntimeException: other blew up\n" +
            " at $target.Helper.call(Helper.kt:5)\n" +
            " at $other.Main.run(Main.kt:10)\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.RuntimeException", extractExceptionType(extraction))
    }

    @Test
    fun `target package only in the exception message does not attribute the other fatal F1 round 3`() {
        // Deliberate narrowing beyond the reviewer's probe: an exception
        // MESSAGE naming the target («failed to launch <target>») is
        // not evidence — the crash belongs to whoever threw it (the
        // Process: line + frames say the other app). The anchor falls
        // back to the package mention itself, with no crash type.
        val report = "FATAL EXCEPTION: main\n" +
            "Process: $other, PID: 111\n" +
            "java.lang.RuntimeException: failed to launch $target/.MainActivity\n" +
            " at $other.Main.run(Main.kt:10)\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
    }

    @Test
    fun `target fatal after other tombstone keeps fatal-first ordering F1 round 3`() {
        // FATAL-first ordering vs SIGSEGV/tombstone is unchanged: the
        // other app's tombstone first, the target's FATAL second — the
        // FATAL branch still claims the target's crash (kind FATAL).
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("Fatal signal 11 (SIGSEGV), code 1, fault addr 0x1111")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
            appendLine("FATAL EXCEPTION: main")
            appendLine("Process: $target, PID: 1234")
            appendLine("java.lang.NullPointerException: target blew up")
            appendLine(" at $target.Main.run(Main.kt:42)")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.NullPointerException", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("NullPointerException"))
    }

    @Test
    fun `logcat-prefixed target fatal still anchors F1 round 3`() {
        // Real logcat lines carry a brief prefix («E/AndroidRuntime: »);
        // the Process: line and frames under it still count as evidence.
        // v1.0.13: the exception TYPE is now extracted too — the FATAL
        // type regex skips the optional logcat prefix before the type.
        val report = "E/AndroidRuntime: FATAL EXCEPTION: main\n" +
            "E/AndroidRuntime: Process: $target, PID: 1234\n" +
            "E/AndroidRuntime: java.lang.NullPointerException: boom\n" +
            "E/AndroidRuntime: \tat $target.Main.run(Main.kt:42)\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.NullPointerException", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("Main.run(Main.kt:42)"))
    }

    @Test
    fun `threadtime-prefixed target fatal returns its exception type v1 0 13`() {
        // Threadtime form of the same case: «01-01 00:00:00.000  1234
        // 1234 E AndroidRuntime: » before the exception line.
        val report = "01-01 00:00:00.000  1234  1234 E AndroidRuntime: FATAL EXCEPTION: main\n" +
            "01-01 00:00:00.000  1234  1234 E AndroidRuntime: Process: $target, PID: 1234\n" +
            "01-01 00:00:00.000  1234  1234 E AndroidRuntime: java.lang.IllegalStateException: boom\n" +
            "01-01 00:00:00.000  1234  1234 E AndroidRuntime: \tat $target.Main.run(Main.kt:42)\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.IllegalStateException", extractExceptionType(extraction))
    }

    @Test
    fun `logcat-prefixed other fatal plus stray target mention is not attributed F1 round 3`() {
        // The F1 probe in brief-logcat form: the other app's FATAL is
        // prefixed throughout, then a stray target mention follows.
        val report = "E/AndroidRuntime: FATAL EXCEPTION: main\n" +
            "E/AndroidRuntime: Process: $other, PID: 111\n" +
            "E/AndroidRuntime: java.lang.NullPointerException: other blew up\n" +
            "E/AndroidRuntime: \tat $other.Main.run(Main.kt:10)\n" +
            "unrelated log line 0\n" +
            "I/ActivityManager: Start proc $target for activity\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
    }

    @Test
    fun `logcat-prefixed anr line truncates the section F7 round 3`() {
        // Exact repro of the re-reviewer's F7 probe: the target's FATAL
        // followed by an ANR line for the other app in logcat brief
        // form. Round 2's line-start-only match stopped truncating
        // here; after the fix the prefixed line cuts the section again
        // and the other app's crash text stays out.
        val report = "FATAL EXCEPTION: main\n" +
            "Process: $target, PID: 1234\n" +
            "java.lang.RuntimeException: boom\n" +
            " at $target.Main.run(Main.kt:42)\n" +
            "I/ActivityManager: ANR in $other\n" +
            "java.lang.RuntimeException: other\n"
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("Main.run(Main.kt:42)"))
        assertFalse(section.contains("java.lang.RuntimeException: other"))
        assertFalse(section.contains(other))
    }

    @Test
    fun `threadtime-prefixed anr line truncates the section F7 round 3`() {
        // The same F7 case in bugreport threadtime form
        // («MM-DD HH:MM:SS.mmm  PID  TID L Tag: ANR in ...»).
        val report = "FATAL EXCEPTION: main\n" +
            "Process: $target, PID: 1234\n" +
            "java.lang.RuntimeException: boom\n" +
            " at $target.Main.run(Main.kt:42)\n" +
            "01-01 00:00:00.000  1234  1234 I ActivityManager: ANR in $other\n" +
            "java.lang.RuntimeException: other\n"
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("Main.run(Main.kt:42)"))
        assertFalse(section.contains("java.lang.RuntimeException: other"))
        assertFalse(section.contains(other))
    }

    @Test
    fun `logcat-prefixed exception message containing anr still does not truncate F7 N3 round 3`() {
        // The N3 guard survives the F7 widening: a message line that
        // itself carries a logcat prefix («E/AndroidRuntime: Caused
        // by: ...: ANR in <other> ...») must still NOT truncate — the
        // prefix has to sit immediately before «ANR in », with the
        // message text in between it does not count.
        val report = "FATAL EXCEPTION: main\n" +
            "Process: $target, PID: 1234\n" +
            "java.lang.RuntimeException: boom\n" +
            "E/AndroidRuntime: Caused by: java.lang.IllegalStateException: ANR in $other detected during init\n" +
            " at $target.Deep.stack(Deep.kt:99)\n" +
            " at $target.Main.run(Main.kt:42)\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.RuntimeException", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("Deep.stack(Deep.kt:99)"))
        assertTrue(extraction.section.contains("Main.run(Main.kt:42)"))
    }

    // ---- جولة إصلاح ثالثة v1.0.12 (R2-D1) ----

    // Realistic debuggerd tombstone body (mirrors the retester's
    // QaRetest2b.realisticBody): registers + backtrace + stack +
    // memory map, so the signal line sits far from the block end.
    private fun realisticTombstoneBody(lib: String, fault: String, mapLines: Int): String = buildString {
        appendLine("Build fingerprint: 'google/pixel/pixel:14/XY/1:user/release-keys'")
        appendLine("Revision: '0'")
        appendLine("ABI: 'arm64'")
        appendLine("Timestamp: 2026-12-03 10:00:00.000000")
        appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr $fault")
        appendLine("Cause: null pointer dereference")
        appendLine("    x0  0000000000000000  x1  0000000000000001")
        appendLine("    x2  0000000000000002  x3  0000000000000003")
        appendLine("backtrace:")
        appendLine("    #00 pc 0000000000012345  $lib")
        appendLine("    #01 pc 0000000000067890  /system/lib/libbar.so")
        appendLine("    #02 pc 00000000000abcdef  /system/lib/libbaz.so")
        appendLine("stack:")
        for (i in 0..19) appendLine("    #$i 0000007f00000000  /system/lib/libc.so")
        appendLine("memory map:")
        for (i in 0 until mapLines) appendLine("    12c00000-12c01000 r-- /system/lib/libmap$i.so")
    }

    @Test
    fun `other real-format tombstone plus stray target mention extracts only the target tombstone R2-D1 round 3`() {
        // Exact repro of the retester's C2: the other app's tombstone
        // in real debuggerd format («signal 11 (SIGSEGV)», never
        // «Fatal signal») + a stray target mention between the blocks.
        // Before the fix tombstoneAttributionEnd knew only the logcat
        // form, so the evidence window fell back to the whole block
        // and the other's crash anchored as the target's.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("Build fingerprint: 'google/pixel/pixel:14/XY/1:user/release-keys'")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x1111")
            appendLine("backtrace:")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
            appendLine("I/ActivityManager: Start proc $target for activity")
            for (i in 0..9) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x2222")
            appendLine("backtrace:")
            appendLine("    #00 pc 00000000000bbbbb  /system/lib/libtarget.so")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        // The attributed crash is the target's: from the anchor onward
        // the section holds the target fault only. (The whole section
        // still contains the other fault addr in the 50-line pre-context
        // window — the blocks are only ~17 lines apart — which is
        // pre-context text, not attribution; cf. the re-reviewer's F3
        // judgment that raw text in the section is not attribution.)
        val fromAnchor = extraction.section.substring(extraction.anchorOffsetInSection)
        assertTrue(fromAnchor.contains("fault addr 0x2222"))
        assertFalse(fromAnchor.contains("fault addr 0x1111"))
        assertFalse(fromAnchor.contains(other))
    }

    @Test
    fun `other real-format tombstone realistic length plus stray mention extracts only the target R2-D1 round 3`() {
        // The retester's C2r: same as C2 but with realistic-length
        // blocks. Here the other block's signal line sits ~58 lines
        // before the target anchor — outside the 50-line pre-context
        // window — so the whole section holds the target fault only.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            append(realisticTombstoneBody("/system/lib/libother.so", "0x1111", 20))
            appendLine("I/ActivityManager: Start proc $target for activity")
            for (i in 0..9) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            append(realisticTombstoneBody("/system/lib/libtarget.so", "0x2222", 20))
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("fault addr 0x2222"))
        assertFalse(extraction.section.contains("fault addr 0x1111"))
        assertFalse(extraction.section.contains(other))
    }

    @Test
    fun `single real-format tombstone plus later target mention is not attributed R2-D1 round 3`() {
        // The retester's C2b: one real-format tombstone for the other
        // app, no second «***», and the target mention later inside
        // the old +4000 fallback window. After the fix the tombstone
        // evidence is the signal line + pc lines only, so the anchor
        // falls back to the package mention itself, with no type.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            append(realisticTombstoneBody("/system/lib/libother.so", "0x1111", 5))
            for (i in 0..9) appendLine("unrelated log line $i")
            appendLine("I/ActivityManager: Start proc $target for activity")
            for (i in 0..9) appendLine("more log line $i")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
        // From the PACKAGE anchor (the mention itself) onward, no
        // crash of the other app is attributed.
        val fromAnchor = extraction.section.substring(extraction.anchorOffsetInSection)
        assertFalse(fromAnchor.contains("fault addr 0x1111"))
        assertTrue(fromAnchor.startsWith(target))
    }

    @Test
    fun `target real-format tombstone first other second still extracts only the target R2-D1 round 3`() {
        // Control: target first, other second, both in real debuggerd
        // format — was already correct before the fix and must stay so.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x2222")
            appendLine("    #00 pc 00000000000bbbbb  /system/lib/libtarget.so")
            for (i in 0..59) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x1111")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("fault addr 0x2222"))
        assertFalse(extraction.section.contains("fault addr 0x1111"))
        assertFalse(extraction.section.contains(other))
    }

    @Test
    fun `real-format tombstones with no mention between extract only the target R2-D1 round 3`() {
        // Control (the retester's C3r): real format, realistic-length
        // blocks, no target mention between them — the target's own
        // tombstone anchors, and the other fault addr stays out of the
        // whole section (its signal line is outside the pre-window).
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            append(realisticTombstoneBody("/system/lib/libother.so", "0x1111", 20))
            for (i in 0..9) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            append(realisticTombstoneBody("/system/lib/libtarget.so", "0x2222", 20))
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("fault addr 0x2222"))
        assertFalse(extraction.section.contains("fault addr 0x1111"))
        assertFalse(extraction.section.contains(other))
    }

    @Test
    fun `headerless real-format sigsegv with package only in pc so path still attributes R2-D1 round 3`() {
        // Pins the SIGSEGV-branch half of the fix: no «***» header,
        // so only the SIGSEGV branch can claim the block — and it must
        // recognise the debuggerd «signal 11 (SIGSEGV)» line, not just
        // the logcat «Fatal signal» form (the F6 shape, real format).
        val report = "pid: 222, tid: 222, name: unknown\n" +
            "signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x2222\n" +
            "    #00 pc 00000000000bbbbb  /data/app/$target/lib/arm64/libtarget.so\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.SIGSEGV, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("fault addr 0x2222"))
        assertTrue(extraction.section.contains("libtarget.so"))
    }

    @Test
    fun `target fatal truncates at a later real-format signal line R2-D1 round 3`() {
        // Pins the findNextCrashAnchorIndex half of the fix: a
        // header-less real-format signal line after the target's FATAL
        // must cut the section there (before the fix only the logcat
        // «Fatal signal» form was a next-anchor, so the other app's
        // fault addr leaked into the section).
        val report = "FATAL EXCEPTION: main\n" +
            "Process: $target, PID: 1234\n" +
            "java.lang.RuntimeException: boom\n" +
            " at $target.Main.run(Main.kt:42)\n" +
            "pid: 111, tid: 111, name: $other\n" +
            "signal 11 (SIGSEGV), code 1, fault addr 0x1111\n" +
            "    #00 pc 00000000000aaaaa  /system/lib/libother.so\n"
        val section = extractCrashSection(report, target)
        assertTrue(section.contains("Main.run(Main.kt:42)"))
        assertFalse(section.contains("fault addr 0x1111"))
    }

    // ---- v1.0.13 (R2-D4 / F3-D1 / C1 / 371) ----

    @Test
    fun `tombstone anchor is the header line start not inside the stars line v1 0 13`() {
        // Latent bug exposed by the R2-D4 trim: the tombstone search
        // matched "*** *** ***" inside the header line itself (every 4
        // chars), so the anchor landed at offset 52 and the trim then
        // cut the section from mid-line (F4: len 262 -> 210). The
        // header must anchor at its line start and the section must
        // keep the full header line.
        val stars = "*** ".repeat(16).trim()
        val report = "$stars\n" +
            "pid: 222, tid: 222, name: $target\n" +
            "Fatal signal 11 (SIGSEGV), code 1, fault addr 0x2222\n" +
            "    #00 pc 00000000000bbbbb  /system/lib/libc.so\n" +
            "    #01 pc 00000000000ccccc  /system/lib/libart.so\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals(0, extraction.anchorOffsetInSection)
        assertTrue(extraction.section.startsWith(stars))
        assertEquals(report.length, extraction.section.length)
    }

    @Test
    fun `short gap real-format tombstones full section contains no other crash text C2 v1 0 13`() {
        // Exact repro of the tester's C2 probe (QaRetest2): two
        // real-format tombstones 10 filler lines apart, with a stray
        // target mention between them. Before the fix the anchor+type
        // were already right (TOMBSTONE/SIGSEGV) but the FULL section —
        // the text sent to Gemini — still contained the other's fault
        // addr (the 50-line pre-context window reached back into the
        // other's block). After the fix the pre-context is trimmed at
        // the end of the previous crash block, so the full section is
        // clean.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("Build fingerprint: 'google/pixel/pixel:14/XY/1:user/release-keys'")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x1111")
            appendLine("backtrace:")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
            appendLine("I/ActivityManager: Start proc $target for activity")
            for (i in 0 until 10) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x2222")
            appendLine("backtrace:")
            appendLine("    #00 pc 00000000000bbbbb  /system/lib/libtarget.so")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("fault addr 0x2222"))
        assertFalse(extraction.section.contains("fault addr 0x1111"))
        assertFalse(extraction.section.contains(other))
        assertFalse(extraction.section.contains("libother.so"))
    }

    @Test
    fun `short gap real-format tombstones no mention full section contains no other crash text C3 v1 0 13`() {
        // Control of C2 (QaRetest2 C3): real format, NO target mention
        // between the blocks — the target's own block must anchor and
        // the full section must contain no text of the other's crash.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x1111")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
            for (i in 0 until 10) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            appendLine("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x2222")
            appendLine("    #00 pc 00000000000bbbbb  /system/lib/libtarget.so")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("fault addr 0x2222"))
        assertFalse(extraction.section.contains("fault addr 0x1111"))
        assertFalse(extraction.section.contains(other))
    }

    @Test
    fun `short gap other fatal then target fatal full section contains no other crash text Da v1 0 13`() {
        // Exact repro of the tester's Da probe (QaRetest2): the other's
        // FATAL, a stray target mention, then the target's own FATAL
        // 20 filler lines later. Before the fix the full section kept
        // «other boom»; after the fix the pre-context is trimmed at the
        // end of the other's FATAL block.
        val report = buildString {
            appendLine("FATAL EXCEPTION: main")
            appendLine("Process: $other, PID: 111")
            appendLine("java.lang.RuntimeException: other boom")
            appendLine(" at $other.Main.run(Main.kt:1)")
            for (i in 0 until 20) appendLine("filler log line $i abcdefghij")
            appendLine("I/ActivityManager: Start proc $target for activity")
            appendLine("FATAL EXCEPTION: main")
            appendLine("Process: $target, PID: 222")
            appendLine("java.lang.NullPointerException: target boom")
            appendLine(" at $target.Main.run(Main.kt:42)")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.FATAL, extraction.anchorKind)
        assertEquals("java.lang.NullPointerException", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("target boom"))
        assertFalse(extraction.section.contains("other boom"))
        assertFalse(extraction.section.contains(other))
    }

    @Test
    fun `other fatal plus stray target mention full section contains no other crash text Db v1 0 13`() {
        // Exact repro of the tester's Db probe (QaRetest2): the other's
        // FATAL + a stray target mention, NO second FATAL. The anchor
        // stays the package mention itself (PACKAGE/null), and after the
        // fix the section is trimmed to the mention line — the other's
        // «other boom» no longer reaches Gemini.
        val report = buildString {
            appendLine("FATAL EXCEPTION: main")
            appendLine("Process: $other, PID: 111")
            appendLine("java.lang.RuntimeException: other boom")
            appendLine(" at $other.Main.run(Main.kt:1)")
            for (i in 0 until 20) appendLine("filler log line $i abcdefghij")
            appendLine("I/ActivityManager: Start proc $target for activity")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
        assertFalse(extraction.section.contains("other boom"))
        assertFalse(extraction.section.contains(other))
        assertTrue(extraction.section.substring(extraction.anchorOffsetInSection).startsWith(target))
    }

    @Test
    fun `single real-format tombstone plus stray target mention full section contains no other crash text C2b v1 0 13`() {
        // Exact repro of the tester's C2b probe (QaRetest2b): ONE
        // realistic tombstone of the other app, then a stray target
        // mention, no second tombstone. Before the fix the PACKAGE
        // section was the whole +4000 window — the other's fault addr
        // included. After the fix the section is trimmed to the mention
        // line itself.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            append(realisticTombstoneBody("/system/lib/libother.so", "0x1111", 5))
            for (i in 0 until 10) appendLine("unrelated log line $i")
            appendLine("I/ActivityManager: Start proc $target for activity")
            for (i in 0 until 10) appendLine("more log line $i")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
        assertFalse(extraction.section.contains("fault addr 0x1111"))
        assertFalse(extraction.section.contains(other))
        assertFalse(extraction.section.contains("libother.so"))
    }

    @Test
    fun `signal-less tombstone with stray target mention is not attributed C1 v1 0 13`() {
        // Exact repro of the tester's C1 probe (QaRetest2): the other's
        // tombstone has NO signal line in any form, a stray target
        // mention sits inside the block, and the target's own
        // (signal-less) tombstone follows. Before the fix the whole
        // window counted as evidence, so the mention attributed the
        // other's block to the target. After the fix the evidence for a
        // signal-less block is the name line + pc lines only, so the
        // other's block is skipped and the target's own block anchors.
        val report = buildString {
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 111, tid: 111, name: $other")
            appendLine("    #00 pc 00000000000aaaaa  /system/lib/libother.so")
            appendLine("I/ActivityManager: Start proc $target for activity")
            for (i in 0 until 10) appendLine("unrelated log line $i")
            appendLine("*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***")
            appendLine("pid: 222, tid: 222, name: $target")
            appendLine("    #00 pc 00000000000bbbbb  /system/lib/libtarget.so")
        }
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.TOMBSTONE, extraction.anchorKind)
        assertEquals("SIGSEGV", extractExceptionType(extraction))
        assertTrue(extraction.section.contains("libtarget.so"))
        assertFalse(extraction.section.contains("libother.so"))
        assertFalse(extraction.section.contains(other))
    }

    @Test
    fun `signal phrase plus package on same log line is not a sigsegv anchor C-c2 v1 0 13`() {
        // Exact repro of the tester's C-c2 (QaFinal): an INFO log line
        // that merely MENTIONS «signal 11 (SIGSEGV)» and the target
        // package in one sentence. Before the fix it anchored as the
        // target's SIGSEGV (kind SIGSEGV, anchor at offset 22); after
        // the fix a signal line must start the line or follow a full
        // logcat prefix, so this is a plain package mention.
        val report = "I/Chat: user reported signal 11 (SIGSEGV) seen in $target module yesterday\n" +
            "D/App: normal log line\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
    }

    @Test
    fun `signal phrase in comment plus package on later line stays unattributed C-c1 v1 0 13`() {
        // Control of C-c2 (QaFinal C-c1): the phrase alone in a comment,
        // the package on ANOTHER line. Already PACKAGE/null before the
        // fix and must stay so.
        val report = "D/Notes: remember signal 11 (SIGSEGV) means a segfault, see docs\n" +
            "I/ActivityManager: Start proc $target for activity\n"
        val extraction = extractCrash(report, target)
        assertEquals(CrashAnchorKind.PACKAGE, extraction.anchorKind)
        assertNull(extractExceptionType(extraction))
    }

    // ---- 371: redaction before Gemini (v1.0.13) ----

    @Test
    fun `diagnosis prompt scrubs bearer token google key and url token 371 v1 0 13`() {
        // A section carrying live-looking secrets — a Bearer token, an
        // AIzaSy key, and a URL with ?token= — must reach the prompt
        // with NONE of the full secret values, while the crash markers
        // (exception type, target frame) survive intact for diagnosis.
        val bearerToken = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789"
        val googleKey = "AIzaSy" + "A".repeat(33)
        val urlToken = "x7K9mQ2pL4nR8sT1vW"
        val section = "FATAL EXCEPTION: main\n" +
            "Process: $target, PID: 222\n" +
            "java.lang.NullPointerException: boom at https://example.com/crash?token=$urlToken\n" +
            "Authorization: Bearer $bearerToken\n" +
            "apiKey=$googleKey\n" +
            " at $target.Main.run(Main.kt:42)\n"
        val prompt = buildMyAppsDiagnosisPrompt(
            DiagnosisTarget(packageName = target, label = "Target", versionName = "1.0"),
            DiagnosisOutcome.CRASHED,
            section
        )
        assertFalse(prompt.contains(bearerToken))
        assertFalse(prompt.contains(googleKey))
        assertFalse(prompt.contains(urlToken))
        assertTrue(prompt.contains("NullPointerException"))
        assertTrue(prompt.contains("Main.run(Main.kt:42)"))
    }

    @Test
    fun `scrubber masks openrouter key and keeps crash markers 371 v1 0 13`() {
        val openRouterKey = "sk-or-v1-" + "a".repeat(64)
        val section = "signal 11 (SIGSEGV), code 1, fault addr 0x2222\n" +
            "key=$openRouterKey\n" +
            "    #00 pc 00000000000bbbbb  /system/lib/libtarget.so\n"
        val scrubbed = scrubSecretsFromCrashSection(section)
        assertFalse(scrubbed.contains(openRouterKey))
        assertTrue(scrubbed.contains("fault addr 0x2222"))
        assertTrue(scrubbed.contains("libtarget.so"))
    }

    @Test
    fun `scrubber redacts json quoted api key and token 371 v1 0 13 fix`() {
        // Fix round (QA blocker D-D2): JSON-quoted keys leaked before —
        // the patterns required [: =] immediately after the key name, but
        // JSON puts a closing quote between the name and the colon.
        val apiKeyVal = "AbCdEfGhIjKlMnOpQrStUvWx"
        val tokenVal = "123456789012345678901234567890"
        val json = "{\"api_key\": \"$apiKeyVal\", \"token\": \"$tokenVal\"}"
        val scrubbed = scrubSecretsFromCrashSection(json)
        assertFalse(scrubbed.contains(apiKeyVal))
        assertFalse(scrubbed.contains(tokenVal))
    }

    @Test
    fun `scrubber redacts spaced equals key forms 371 v1 0 13 fix`() {
        // Fix round (reviewer F2): the common written form `apiKey = …`
        // (spaces around `=`) leaked before — same root cause as D-D2.
        val apiKeyVal = "AbCdEfGhIjKlMnOpQrStUvWx"
        val tokenVal = "123456789012345678901234567890"
        val secretVal = "ZxYwVuTsRqPoNmLkJiHgFeDcBa"
        val section = "apiKey = $apiKeyVal\n" +
            "api_key = $apiKeyVal\n" +
            "token = $tokenVal\n" +
            "secret = $secretVal\n"
        val scrubbed = scrubSecretsFromCrashSection(section)
        assertFalse(scrubbed.contains(apiKeyVal))
        assertFalse(scrubbed.contains(tokenVal))
        assertFalse(scrubbed.contains(secretVal))
    }

    @Test
    fun `diagnosis prompt for anr keeps the anr warning 371 v1 0 13`() {
        // The prompt-builder refactor must not drop the ANR warning
        // (v1.0.11 ر-5): a freeze is analysed as a freeze, not a crash.
        val prompt = buildMyAppsDiagnosisPrompt(
            DiagnosisTarget(packageName = target, label = "Target"),
            DiagnosisOutcome.ANR,
            "ANR in $target\n"
        )
        assertTrue(prompt.contains("تجمّد"))
        assertTrue(prompt.contains("غير معروف"))
    }
}
