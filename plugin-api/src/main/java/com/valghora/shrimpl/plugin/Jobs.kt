package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/**
 * The work a plugin does for Shrimpl, and what became of it (docs/SHRIMPL_SPEC.md R17.4). It is written down as it goes, and kept until Shrimpl
 * says that it has heard of it: either process can end at any time. Work that this process finds and doesn't do was interrupted,
 * and isn't taken up again by itself.
 */
internal class Jobs(context: Context) {
    private val folder = File(context.noBackupFilesDir, "shrimpl-plugin/work")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val running = mutableMapOf<String, Running>()

    /** Starts the work [id], once: Shrimpl asks again when it didn't hear the answer. */
    @Synchronized
    fun start(id: String, sites: List<Site>, caller: String, opener: SiteOpener) {
        if (id in running || file(id).baseFile.exists()) return
        val work = Running(id, sites, caller)
        work.write()
        running[id] = work
        work.job = scope.launch {
            val why = try {
                opener.work(work)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PluginException(PluginError.FAILED, "${e.javaClass.simpleName}: ${e.message}", e).logged().message
            }
            work.close { SiteResult.Failed(why ?: "The plugin didn't say how it ended.") }
        }.also { job -> job.invokeOnCompletion { if (job.isCancelled) work.close { SiteResult.Cancelled } } }
    }

    /** Each site's progress and what Android asks, of work that is running or was. */
    @Synchronized
    fun progress(id: String): Message {
        running[id]?.let { return it.message() }
        val sites = read(id).map { if (it.result == null) it.copy(result = SiteResult.Interrupted) else it }
        return Message(json("sites" to JSONArray(sites.map(SiteProgress::json)), "over" to true))
    }

    @Synchronized
    fun cancel(id: String) {
        running[id]?.job?.cancel()
    }

    @Synchronized
    fun unfinished(): List<String> = (running.keys + folder.list().orEmpty().filter { it.endsWith(SUFFIX) }.map { it.removeSuffix(SUFFIX) }).distinct()

    /** Shrimpl has heard how [id] ended. Work that still runs is kept. */
    @Synchronized
    fun acknowledge(id: String) {
        if (running[id]?.isOver() == false) return
        running -= id
        file(id).delete()
    }

    /** The file of the work [id], which another app chose. */
    private fun file(id: String): AtomicFile {
        if (!ID.matches(id)) throw PluginException(PluginError.BAD_REQUEST, "The work's name isn't one.")
        return AtomicFile(File(folder, id + SUFFIX))
    }

    private fun read(id: String): List<SiteProgress> = reading {
        try {
            JSONObject(file(id).readFully().decodeToString()).getJSONArray("sites").objects().map(::siteProgress)
        } catch (e: FileNotFoundException) {
            throw PluginException(PluginError.BAD_REQUEST, "There is no such work.", e)
        }
    }

    private inner class Running(override val id: String, override val sites: List<Site>, override val caller: String) : SiteJob {
        var job: Job? = null
        private val progress = sites.associate { it.id to SiteProgress(it.id, SiteStep.WORKING, null) }.toMutableMap()
        private val questions = mutableMapOf<String, PendingIntent>()

        override fun step(site: Site, step: SiteStep) = change(site.id) { it.copy(step = step) }

        override fun ask(site: Site, question: PendingIntent?) = synchronized(this@Jobs) {
            if (question == null) questions -= site.id else questions[site.id] = question
        }

        override fun ended(site: Site, result: SiteResult) = change(site.id) { it.copy(result = result) }

        /** Ends what has no result yet. */
        fun close(result: () -> SiteResult) = synchronized(this@Jobs) { sites.forEach { site -> change(site.id) { it.copy(result = result()) } } }

        /** An end is written down before Shrimpl can hear of it, and counts once. */
        private fun change(id: String, change: (SiteProgress) -> SiteProgress): Unit = synchronized(this@Jobs) {
            val now = progress.getValue(id)
            if (now.result != null) return
            val next = change(now)
            progress[id] = next
            if (next.result != null) {
                questions -= id
                write()
            }
        }

        fun isOver() = progress.values.all { it.result != null }

        fun message() = Message(json("sites" to JSONArray(progress.values.map(SiteProgress::json)), "over" to isOver()), intents = questions.toMap())

        fun write() {
            folder.mkdirs()
            val file = file(id)
            val out = file.startWrite()
            try {
                out.write(json("sites" to JSONArray(progress.values.map(SiteProgress::json))).toString().toByteArray())
                file.finishWrite(out)
            } catch (e: java.io.IOException) {
                file.failWrite(out)
                throw e
            }
        }
    }

    companion object {
        private const val SUFFIX = ".json"
        private val ID = Regex("[A-Za-z0-9-]{1,64}")

        // One for the process, which outlives the service: a service ends when nothing is bound to it, and its work must not.
        @Volatile
        private var instance: Jobs? = null

        fun of(context: Context): Jobs = instance ?: synchronized(this) { instance ?: Jobs(context.applicationContext).also { instance = it } }

        /** As when the process ends, for tests: nothing is cleaned up, and the next one knows only what is written down. */
        internal fun endProcess() = synchronized(this) { instance = null }
    }
}
