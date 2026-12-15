package com.valghora.shrimpl.install

import java.io.InputStream
import java.util.concurrent.TimeUnit

/** Shared by the shell-based installers: runs `pm`, feeding stdin, and reads its result. */
internal object PmShell {
    private const val TIMEOUT_MINUTES = 5L

    /** Output of [command] with [stdin] piped in, as "exit=N" plus output (the shape IShellService returns). */
    fun run(command: List<String>, stdin: InputStream? = null): String {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        stdin?.use { input -> process.outputStream.use { input.copyTo(it) } } ?: process.outputStream.close()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
            process.destroyForcibly()
            return "exit=-1\ntimed out"
        }
        return "exit=${process.exitValue()}\n$output"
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
