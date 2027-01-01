package com.valghora.shrimpl.install

import com.valghora.shrimpl.apkbuilder.InstallResult
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Shared by the shell-based installers: runs `pm`, feeding stdin, and reads its result. */
internal object PmShell {
    private val TIMEOUT_MS = TimeUnit.MINUTES.toMillis(5)

    /** How long the stdin and output threads get to finish once the process has ended. */
    private const val DRAIN_MS = 5_000L

    /**
     * Output of [command] with [stdin] piped in, as "exit=N" plus output (the shape IShellService
     * returns), or "exit=-1" when it runs longer than [timeoutMs]. Stdin and output move on threads of
     * their own, so a process that writes before it has read everything can't block, and one that
     * stops reading early is a failed result, not an exception.
     */
    fun run(command: List<String>, stdin: InputStream? = null, timeoutMs: Long = TIMEOUT_MS): String {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val feeder = thread(isDaemon = true, name = "pm-stdin") {
            try {
                process.outputStream.use { out -> stdin?.use { it.copyTo(out) } }
            } catch (_: IOException) {
                // The process closed its stdin, usually by exiting; its exit code and output say why.
            }
        }
        var output = ""
        val reader = thread(isDaemon = true, name = "pm-output") {
            output = try {
                process.inputStream.bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                ""
            }
        }
        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            stdin?.closeQuietly()
            return "exit=-1\ntimed out"
        }
        reader.join(DRAIN_MS)
        feeder.join(DRAIN_MS)
        return "exit=${process.exitValue()}\n$output"
    }

    private fun InputStream.closeQuietly() = try {
        close()
    } catch (_: IOException) {
        // Closed only to release a stuck feeder thread.
    }

    /** "exit=0\nSuccess" -> Success; anything else -> Failure with pm's message. */
    fun result(output: String): InstallResult {
        val exit = output.substringBefore('\n').removePrefix("exit=").toIntOrNull()
        val text = output.substringAfter('\n').trim()
        return if (exit == 0 && text.lines().any { it.trim() == "Success" }) {
            InstallResult.Success
        } else {
            InstallResult.Failure(text.ifEmpty { "pm exited with $exit" })
        }
    }

    /** `pm install` reading an APK of [size] bytes from standard input, replacing an installed copy. */
    fun installCommand(size: Long) = listOf("pm", "install", "-r", "-S", size.toString())

    /**
     * `pm uninstall` for [packageName]. Anything that isn't a package
     * name is rejected, since the command runs in a shell.
     */
    fun uninstallCommand(packageName: String): List<String> {
        require(PACKAGE.matches(packageName)) { "invalid package name" }
        return listOf("pm", "uninstall", packageName)
    }

    private val PACKAGE = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
}
