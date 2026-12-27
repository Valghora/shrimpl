package com.valghora.shrimpl.install

import com.valghora.shrimpl.apkbuilder.InstallResult
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shell installers' process runner (docs/SHRIMPL_SPEC.md R6.1), run against the host's own shell:
 * output is read while stdin is written, a process that stops reading is a result, and one that hangs
 * times out.
 */
class PmShellTest {
    @Test
    fun returnsExitCodeAndOutput() {
        assertEquals("exit=0\nSuccess\n", PmShell.run(listOf("sh", "-c", "echo Success")))
        assertEquals(InstallResult.Success, PmShell.result(PmShell.run(listOf("sh", "-c", "echo Success"))))
    }

    @Test
    fun largeOutputWhileReadingStdinDoesNotBlock() {
        val input = ByteArray(4 * 1024 * 1024) { 'a'.code.toByte() }
        val output = PmShell.run(listOf("cat"), ByteArrayInputStream(input), timeoutMs = 30_000)
        assertEquals("exit=0", output.substringBefore('\n'))
        assertEquals(input.size, output.substringAfter('\n').length)
    }

    @Test
    fun aProcessThatStopsReadingIsAFailedResult() {
        val input = ByteArray(4 * 1024 * 1024)
        val output = PmShell.run(listOf("sh", "-c", "echo Failure; exit 1"), ByteArrayInputStream(input))
        assertEquals(InstallResult.Failure("Failure"), PmShell.result(output))
    }

    @Test
    fun aHangingProcessTimesOut() {
        val output = PmShell.run(listOf("sleep", "30"), timeoutMs = 200)
        assertTrue(output, output.startsWith("exit=-1"))
    }
}
