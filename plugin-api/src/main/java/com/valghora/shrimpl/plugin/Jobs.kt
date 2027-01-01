package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import android.content.Context
import android.util.AtomicFile
import android.util.Log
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
import java.io.IOException

/**
 * The work a plugin does for Shrimpl, and what became of it (docs/SHRIMPL_SPEC.md R17.4). It is written down as it goes, and kept until Shrimpl
 * says that it has heard of it: either process can end at any time. Work that this process finds and doesn't do was interrupted,
 * and isn't taken up again by itself. Two Shrimpls can use one plugin, and each knows only its own work.
 */
internal class Jobs(context: Context) {
    private val folder = File(context.noBackupFilesDir, "shrimpl-plugin/work")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val running = mutableMapOf<String, Running>()

    /** Starts the work [id], once: Shrimpl asks again when it didn't hear the answer. */
    @Synchronized
    fun start(id: String, sites: List<Site>, caller: String, maker: AppMaker) {
        val name = name(caller, id)
        if (name in running || file(name).baseFile.exists()) return
        val work = Running(id, sites, caller, name)
        work.write()
        running[name] = work
        work.job = scope.launch {
            val why = try {
                maker.work(work)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Also an Error, such as a lack of memory or of code that is still to be written, which would end the process and look as if the user had cancelled.
                PluginException(PluginError.FAILED, "${e.javaClass.simpleName}: ${e.message}", e).logged().message
            }
            work.close { SiteResult.Failed(why ?: "The plugin didn't say how it ended.") }
        }.also { job -> job.invokeOnCompletion { if (job.isCancelled) work.close { SiteResult.Cancelled } } }
    }

    /** Each site's progress and what Android asks, of work that is running or was. */
    @Synchronized
    fun progress(caller: String, id: String): Message {
        val name = name(caller, id)
        running[name]?.let { return it.message() }
        val sites = read(name).map { if (it.result == null) it.copy(result = SiteResult.Interrupted) else it }
        return Message(json("sites" to JSONArray(sites.map(SiteProgress::json)), "over" to true))
    }

    @Synchronized
    fun cancel(caller: String, id: String) {
        running[name(caller, id)]?.job?.cancel()
    }

    @Synchronized
    fun unfinished(caller: String): List<String> = (running.keys + folder.list().orEmpty().filter { it.endsWith(SUFFIX) }.map { it.removeSuffix(SUFFIX) })
        .distinct().filter { it.startsWith(caller + OF) }.map { it.removePrefix(caller + OF) }

    /** Shrimpl has heard how [id] ended. Work that still runs is kept. */
    @Synchronized
    fun acknowledge(caller: String, id: String) {
        val name = name(caller, id)
        if (running[name]?.isOver() == false) return
        running -= name
        file(name).delete()
    }

    /** What the work [id] of [caller], which chose the id, is called here. */
    private fun name(caller: String, id: String): String {
        if (!ID.matches(id)) throw PluginException(PluginError.BAD_REQUEST, "The work's name isn't one.")
        return caller + OF + id
    }

    private fun file(name: String) = AtomicFile(File(folder, name + SUFFIX))

    private fun read(name: String): List<SiteProgress> = reading {
        try {
            JSONObject(file(name).readFully().decodeToString()).getJSONArray("sites").objects().map(::siteProgress)
        } catch (e: FileNotFoundException) {
            throw PluginException(PluginError.BAD_REQUEST, "There is no such work.", e)
        }
    }

    private inner class Running(override val id: String, override val sites: List<Site>, override val caller: String, private val name: String) : SiteJob {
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

        /** An end is written down before Shrimpl can hear of it, and counts once. With full storage only this process knows it. */
        private fun change(id: String, change: (SiteProgress) -> SiteProgress): Unit = synchronized(this@Jobs) {
            val now = progress.getValue(id)
            if (now.result != null) return
            val next = change(now)
            progress[id] = next
            if (next.result != null) {
                questions -= id
                try {
                    write()
                } catch (e: IOException) {
                    Log.w(PluginApi.TAG, "Can't write down how the work ended: ${e.message}")
                }
            }
        }

        fun isOver() = progress.values.all { it.result != null }

        fun message() = Message(json("sites" to JSONArray(progress.values.map(SiteProgress::json)), "over" to isOver()), intents = questions.toMap())

        fun write() {
            folder.mkdirs()
            val file = file(name)
            val out = file.startWrite()
            try {
                out.write(json("sites" to JSONArray(progress.values.map(SiteProgress::json))).toString().toByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        }
    }

    companion object {
        private const val SUFFIX = ".json"

        /** Between a caller and its work's id, in neither of which it can be. */
        private const val OF = "~"
        private val ID = Regex("[A-Za-z0-9-]{1,64}")

        // One for the process, which outlives the service: a service ends when nothing is bound to it, and its work must not.
        @Volatile
        private var instance: Jobs? = null

        fun of(context: Context): Jobs = instance ?: synchronized(this) { instance ?: Jobs(context.applicationContext).also { instance = it } }

        /** As when the process ends, for tests: nothing is cleaned up, and the next one knows only what is written down. */
        internal fun endProcess() = synchronized(this) { instance = null }
    }
}
