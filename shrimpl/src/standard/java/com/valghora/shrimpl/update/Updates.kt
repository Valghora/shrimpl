package com.valghora.shrimpl.update

import com.valghora.shrimpl.apkbuilder.InstallResult
import android.content.Context
import androidx.core.content.edit
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.update.Release
import com.valghora.shrimpl.core.update.UpdateFrequency
import com.valghora.shrimpl.backend.Installers
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shrimpl's own updates (docs/SHRIMPL_SPEC.md R14): checks GitHub's latest release, keeps what it
 * found across restarts, and downloads, checks and installs a newer one with the chosen install method.
 * [installedCode] is this build's version code (R11.8); [debug] builds can't take a release, which is
 * signed with another key. [preReleases]: whether a check counts pre-releases (R14.8). [saveFrequency] keeps a new
 * Update check frequency.
 */
class Updates(
    context: Context,
    private val installers: Installers,
    private val installedCode: Int,
    private val debug: Boolean,
    private val preReleases: () -> Boolean = { false },
    private val saveFrequency: (UpdateFrequency) -> Unit = {},
    private val fetch: Fetch = Fetch(::httpGet),
) : SelfUpdates {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("shrimpl_updates", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _status = MutableStateFlow(load())

    override val status: StateFlow<UpdateStatus> = _status.asStateFlow()
    override val notice = R.string.update_notice

    init {
        scope.launch {
            installers.session.questions.collect { questions ->
                val asking = questions.any { it.work == INSTALL }
                _status.update { it.copy(asking = asking) }
            }
        }
    }

    /** The version code the background check last notified about, so each release notifies once (R14.5). */
    var notifiedCode: Int
        get() = prefs.getInt(KEY_NOTIFIED, 0)
        set(value) = prefs.edit { putInt(KEY_NOTIFIED, value) }

    /**
     * Asks GitHub for the latest release, or the newest one with pre-releases (R14.8), and records what it found
     * (R14.1); returns it. One that is stopped, as Android does with a background check once the connection is lost, records
     * nothing, and the next can start.
     */
    suspend fun check(): UpdateResult {
        if (_status.value.refused) return UpdateResult.UpToDate
        // The background check and the UI can both call this: only the one that claims CHECKING looks up.
        val before = _status.getAndUpdate { if (it.work == null) it.copy(work = UpdateWork.CHECKING) else it }
        if (before.work != null) return before.result ?: UpdateResult.UpToDate
        var recorded = false
        try {
            val result = withContext(Dispatchers.IO) {
                var counted = preReleases()
                var found = lookUp(counted)
                // The setting changed meanwhile, so the answer is to the wrong question.
                while (counted != preReleases()) {
                    counted = !counted
                    found = lookUp(counted)
                }
                found
            }
            // Refused while this looked: what it found is never offered.
            if (_status.value.refused) return UpdateResult.UpToDate
            record(result, System.currentTimeMillis())
            recorded = true
            return result
        } finally {
            // Recording a result ends the work as well, and by now another check may have begun.
            if (!recorded) _status.update { it.copy(work = null) }
        }
    }

    override fun checkNow() = request(UpdateRequest.Check)

    override fun install(release: Release) = request(UpdateRequest.Install(release))

    override fun checkEvery(frequency: UpdateFrequency) {
        val request = UpdateRequest.CheckEvery(frequency)
        // Turning the checks off needs nobody's leave.
        if (frequency == UpdateFrequency.DISABLED) run(request) else request(request)
    }

    /** Does [request], or has the user asked first whether they allow updates at all (R14.9). */
    private fun request(request: UpdateRequest) {
        when {
            _status.value.allowed -> run(request)
            // A restored backup's frequency is kept for when updates come back.
            _status.value.refused -> if (request is UpdateRequest.CheckEvery) run(request)
            else -> _status.update { it.copy(question = request) }
        }
    }

    override fun allow() {
        prefs.edit { putBoolean(KEY_ALLOWED, true) }
        _status.getAndUpdate { it.copy(allowed = true, refused = false, question = null) }.question?.let(::run)
    }

    override fun refuse() {
        prefs.edit { putBoolean(KEY_ALLOWED, false) }
        _status.update { it.copy(allowed = false, refused = true, question = null) }
        forget()
        schedule(UpdateFrequency.DISABLED)
    }

    override fun decline() = _status.update { it.copy(question = null) }

    private fun run(request: UpdateRequest) = when (request) {
        UpdateRequest.Check -> checkAgain()
        is UpdateRequest.Install -> update(request.release)
        is UpdateRequest.CheckEvery -> {
            saveFrequency(request.frequency)
            schedule(request.frequency)
        }
    }

    /** Starts [check] in Shrimpl's own scope, so leaving the screen doesn't stop it. */
    override fun checkAgain() {
        scope.launch { check() }
    }

    override fun forget() {
        prefs.edit { remove(KEY_KIND) }
        UpdateNotification.withdraw(appContext)
        _status.update { it.copy(result = null, installError = null) }
    }

    /** Hides [release]'s Home notice until a newer release (R14.4), and its notification (R14.5). */
    override fun dismiss(release: Release) {
        prefs.edit { putInt(KEY_DISMISSED, release.code) }
        UpdateNotification.withdraw(appContext)
        _status.update { it.copy(dismissedCode = release.code) }
    }

    /**
     * Downloads [release], checks it against its published SHA-256, and installs it with the chosen
     * method (R14.6). Shrimpl is replaced when the install succeeds; a failure is kept in [UpdateStatus.installError].
     * While Android asks about it, its question comes back instead: another one of Shrimpl's can have closed it, or
     * the user, which Android tells nobody (R6.5).
     */
    private fun update(release: Release) {
        installers.session.questions.value.firstOrNull { it.work == INSTALL }?.let { return installers.session.show(it) }
        val before = _status.getAndUpdate { if (it.work == null) it.copy(work = UpdateWork.DOWNLOADING, installError = null) else it }
        if (before.work != null) return
        UpdateNotification.withdraw(appContext)
        scope.launch {
            val failure = when {
                debug -> appContext.getString(R.string.update_error_debug)
                else -> {
                    when (val download = withContext(Dispatchers.IO) { download(release) }) {
                        is Downloaded.Ready -> {
                            _status.update { it.copy(work = UpdateWork.INSTALLING) }
                            when (val result = installSafely(download.apk)) {
                                InstallResult.Success, InstallResult.Cancelled -> null
                                InstallResult.NeedsUnknownSources -> appContext.getString(R.string.update_error_unknown_sources)
                                is InstallResult.Failure -> result.message
                            }
                        }
                        is Downloaded.Failed -> download.reason
                    }
                }
            }
            // The release stays on offer; the failure shows under it until the next try.
            _status.update { it.copy(work = null, installError = failure) }
        }
    }

    // This scope has no exception handler, so an installer's exception would end the process: it
    // becomes the failure shown under the release instead (R14.6).
    private suspend fun installSafely(apk: java.io.File): InstallResult = try {
        installers.preferred().install(apk, INSTALL)
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        InstallResult.Failure(e.message ?: e.javaClass.simpleName)
    }

    private fun lookUp(preReleases: Boolean): UpdateResult {
        val answer = try {
            fetchText(if (preReleases) Releases.RECENT else Releases.LATEST)
        } catch (_: IOException) {
            return UpdateResult.Failed(appContext.getString(R.string.update_error_unreachable))
        }
        return when {
            answer.status == HttpURLConnection.HTTP_NOT_FOUND -> UpdateResult.Failed(appContext.getString(R.string.update_error_no_release))
            answer.status != HttpURLConnection.HTTP_OK -> UpdateResult.Failed(appContext.getString(R.string.update_error_http, answer.status))
            else -> when (val release = if (preReleases) Releases.newest(answer.text) else Releases.parse(answer.text)) {
                null -> UpdateResult.Failed(appContext.getString(R.string.update_error_no_apk))
                else -> if (release.code > installedCode) UpdateResult.Available(release) else UpdateResult.UpToDate
            }
        }
    }

    private class Text(val status: Int, val text: String)

    private fun fetchText(url: String): Text {
        var text = ""
        val status = fetch.get(url) { body ->
            text = ByteArrayOutputStream().also { body.copyAtMost(it, MAX_TEXT_BYTES) }.toByteArray().decodeToString()
        }
        return Text(status, text)
    }

    private sealed interface Downloaded {
        data class Ready(val apk: File) : Downloaded

        data class Failed(val reason: String) : Downloaded
    }

    private fun download(release: Release): Downloaded {
        val folder = File(appContext.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val apk = File(folder, Releases.apkName(release.version))
        return try {
            val sums = fetchText(release.checksumUrl).takeIf { it.status == HttpURLConnection.HTTP_OK }
                ?: return Downloaded.Failed(appContext.getString(R.string.update_error_download))
            val expected = Releases.checksumFor(sums.text, apk.name)
                ?: return Downloaded.Failed(appContext.getString(R.string.update_error_checksum))
            // Straight to the file, so the APK is never held in memory.
            val status = fetch.get(release.apkUrl) { body -> apk.outputStream().use { body.copyAtMost(it, MAX_APK_BYTES) } }
            if (status != HttpURLConnection.HTTP_OK) return Downloaded.Failed(appContext.getString(R.string.update_error_download))
            if (apk.inputStream().use(Releases::sha256) != expected) {
                apk.delete()
                Downloaded.Failed(appContext.getString(R.string.update_error_checksum))
            } else {
                Downloaded.Ready(apk)
            }
        } catch (_: IOException) {
            apk.delete()
            Downloaded.Failed(appContext.getString(R.string.update_error_download))
        }
    }

    override fun schedule(frequency: UpdateFrequency) =
        UpdateSchedule.apply(appContext, if (_status.value.refused) UpdateFrequency.DISABLED else frequency)

    /** Records a check's [result] at [time]; also how tests put the status in a given state. */
    fun record(result: UpdateResult, time: Long) {
        prefs.edit {
            putLong(KEY_CHECKED, time)
            when (result) {
                UpdateResult.UpToDate -> putString(KEY_KIND, KIND_UP_TO_DATE)
                is UpdateResult.Available -> {
                    putString(KEY_KIND, KIND_AVAILABLE)
                    putString(KEY_VERSION, result.release.version)
                    putInt(KEY_CODE, result.release.code)
                    putString(KEY_APK, result.release.apkUrl)
                    putString(KEY_SUMS, result.release.checksumUrl)
                    putString(KEY_PAGE, result.release.pageUrl)
                }
                is UpdateResult.Failed -> putString(KEY_KIND, KIND_FAILED).putString(KEY_FAILURE, result.reason)
            }
        }
        _status.update { it.copy(lastChecked = time, result = result, work = null) }
    }

    private fun load(): UpdateStatus {
        val result = when (prefs.getString(KEY_KIND, null)) {
            KIND_UP_TO_DATE -> UpdateResult.UpToDate
            KIND_AVAILABLE -> Release(
                version = prefs.getString(KEY_VERSION, null).orEmpty(),
                code = prefs.getInt(KEY_CODE, 0),
                apkUrl = prefs.getString(KEY_APK, null).orEmpty(),
                checksumUrl = prefs.getString(KEY_SUMS, null).orEmpty(),
                pageUrl = prefs.getString(KEY_PAGE, null).orEmpty(),
            ).takeIf { it.code > installedCode }?.let(UpdateResult::Available) ?: UpdateResult.UpToDate
            KIND_FAILED -> UpdateResult.Failed(prefs.getString(KEY_FAILURE, null).orEmpty())
            else -> null
        }
        return UpdateStatus(
            lastChecked = prefs.getLong(KEY_CHECKED, 0L).takeIf { it > 0 },
            result = result,
            dismissedCode = prefs.getInt(KEY_DISMISSED, 0),
            allowed = prefs.getBoolean(KEY_ALLOWED, false),
            refused = prefs.contains(KEY_ALLOWED) && !prefs.getBoolean(KEY_ALLOWED, false),
        )
    }

    /** Fetches a URL: returns its HTTP status and, when it is 200, hands its body to `read` first. */
    fun interface Fetch {
        fun get(url: String, read: (InputStream) -> Unit): Int
    }

    companion object {
        /** What Android's question about an update is known by, among those of the builds (R6.5). */
        internal const val INSTALL = "shrimpl-update"

        /** GitHub's API asks clients to name themselves; a generic name, as no user detail is sent. */
        private const val USER_AGENT = "Shrimpl"
        private const val TIMEOUT_MS = 15_000

        /** The release API's answer and checksum files are a few kilobytes. */
        private const val MAX_TEXT_BYTES = 1L shl 20

        /** Shrimpl's APK is tens of megabytes; this bounds what a bad answer can write to the cache. */
        private const val MAX_APK_BYTES = 256L shl 20

        /** Copies this stream to [out]; an [IOException] once it passes [limit] bytes. */
        private fun InputStream.copyAtMost(out: OutputStream, limit: Long) {
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = read(buffer)
                if (read < 0) return
                total += read
                if (total > limit) throw IOException("Answer is over $limit bytes")
                out.write(buffer, 0, read)
            }
        }

        private fun httpGet(url: String, read: (InputStream) -> Unit): Int {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            if (url.startsWith("https://api.github.com/")) connection.setRequestProperty("Accept", "application/vnd.github+json")
            try {
                val status = connection.responseCode
                if (status == HttpURLConnection.HTTP_OK) connection.inputStream.use(read)
                return status
            } finally {
                connection.disconnect()
            }
        }

        private const val KEY_CHECKED = "last_checked"
        private const val KEY_KIND = "result"
        private const val KEY_VERSION = "version"
        private const val KEY_CODE = "code"
        private const val KEY_APK = "apk_url"
        private const val KEY_SUMS = "checksum_url"
        private const val KEY_PAGE = "page_url"
        private const val KEY_FAILURE = "failure"
        private const val KEY_DISMISSED = "dismissed_code"

        /** The answer to whether updates are allowed (R14.9); absent until there is one. */
        private const val KEY_ALLOWED = "allowed"
        private const val KEY_NOTIFIED = "notified_code"
        private const val KIND_UP_TO_DATE = "up_to_date"
        private const val KIND_AVAILABLE = "available"
        private const val KIND_FAILED = "failed"
    }
}
