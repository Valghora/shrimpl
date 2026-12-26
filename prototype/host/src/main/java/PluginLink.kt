package com.valghora.shrimpl.proto

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.*
import android.content.pm.*
import android.os.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.*
import kotlin.concurrent.thread

fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

/** What Shrimpl would do with an approved plugin app: call it, watch its work, and survive its end. */
val slowBy = 1L

class PluginLink(private val host: Activity, private val onStep: (String) -> Unit) {
    private val calls = Executors.newCachedThreadPool()
    private val prefs = host.getSharedPreferences("work", 0)
    var provider: ProviderInfo? = null

    /** Android ends a frozen process that gets a call, so nothing is called while Shrimpl is covered. */
    @Volatile var visible = true
    private fun awaitVisible() { val t = SystemClock.elapsedRealtime(); var waited = false; while (!visible) { waited = true; Thread.sleep(200) }; if (waited) Report.line("Shrimpl was covered or hidden for ${(SystemClock.elapsedRealtime() - t) / 1000} s, then called the plugin again") }

    fun find(): String {
        val pm = host.packageManager
        val found = pm.queryIntentContentProviders(Intent("com.valghora.shrimpl.proto.action.PLUGIN"), PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        val p = found.firstOrNull()?.providerInfo ?: return "No plugin installed"
        provider = p
        val cert = pm.getPackageInfo(p.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners[0].toByteArray()
        val launcher = host.getSystemService(LauncherApps::class.java).getActivityList(p.packageName, Process.myUserHandle())
        Report.line("Plugin's entries among the launcher's apps: ${launcher.map { it.componentName.shortClassName }}, launch intent ${pm.getLaunchIntentForPackage(p.packageName)}")
        return "Plugin: ${p.applicationInfo.loadLabel(pm)}\n${p.packageName}\nCertificate ${sha(cert).take(16)}\nFrom its manifest: protocol ${p.metaData.getInt("protocol")}, ID ${p.metaData.getString("pluginId")}, kind ${p.metaData.getString("kind")}"
    }

    fun client(): ContentProviderClient = host.contentResolver.acquireUnstableContentProviderClient(provider!!.authority) ?: throw IllegalStateException("no connection")

    /** One call with a time limit: a call can't be interrupted, so Shrimpl stops waiting. */
    fun call(method: String, arg: String? = null, extras: Bundle? = null, limitMs: Long = 5000, on: ContentProviderClient? = null): Bundle {
        val f = calls.submit(Callable { val c = on ?: client(); try { c.call(method, arg, extras)!! } finally { if (on == null) c.close() } })
        return try { f.get(if (method == "hang") limitMs else limitMs * slowBy, TimeUnit.MILLISECONDS) } catch (e: ExecutionException) { throw e.cause!! }
    }

    private fun work(apps: Int, bytesEach: Int): ByteArray {
        val icon = android.util.Base64.encodeToString(ByteArray(bytesEach * 3 / 4).also(java.security.SecureRandom()::nextBytes), android.util.Base64.NO_WRAP)
        return (1..apps).joinToString(",", "{\"apps\":[", "]}") { "{\"name\":\"App $it\",\"icon\":\"$icon\"}" }.toByteArray()
    }

    /** Writes the work down first, then starts it through a descriptor: a pipe, or a file. */
    fun start(mode: String, apps: Int, bytesEach: Int, pipe: Boolean, on: ContentProviderClient? = null): Pair<String, ByteArray> {
        val id = UUID.randomUUID().toString(); val bytes = work(apps, bytesEach)
        prefs.edit().putString(id, mode).commit()
        val fd = if (pipe) { val (r, w) = ParcelFileDescriptor.createPipe(); thread { runCatching { ParcelFileDescriptor.AutoCloseOutputStream(w).use { it.write(bytes) } } }; r }
        else { val f = File(host.cacheDir, id); f.writeBytes(bytes); ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).also { f.delete() } }
        val r = call("start", id, Bundle().apply { putParcelable("work", fd); putString("mode", mode) }, on = on)
        fd.close()
        if (r.getString("accepted") == null) throw IllegalStateException("not accepted: $r")
        return id to bytes
    }

    fun progress(id: String, on: ContentProviderClient? = null): Pair<JSONObject, Bundle> { awaitVisible(); val b = call("progress", id, on = on); b.classLoader = javaClass.classLoader; return JSONObject(b.getString("json") ?: "{}") to b }
    fun done(id: String) { call("acknowledge", id); prefs.edit().remove(id).commit() }

    fun automatic() = thread {
        fun step(name: String, f: () -> Unit) { onStep(name); try { f() } catch (e: Throwable) { Report.check(name, false, e.toString()) } }
        step("info") { val b = call("info"); Report.check("Plugin answers and knows its caller", b.getString("caller") == host.packageName, "protocol ${b.getInt("protocol")}") }
        for (pipe in listOf(false, true)) step("Descriptor read after call() returned, ${if (pipe) "pipe" else "file"}, 50 apps") {
            val (id, bytes) = start("read", 50, if (slowBy > 1) 25_000 else 60_000, pipe)
            var o = JSONObject(); for (i in 1..60 * slowBy) { Thread.sleep(500); o = progress(id).first; if (o.optString("state") in listOf("done", "failed")) break }
            Report.check("50 apps through a ${if (pipe) "pipe" else "file"}, read after call() returned", o.optString("sha") == sha(bytes), "${bytes.size / 1024} KB sent, ${o.optInt("bytes") / 1024} KB read, ${o.optInt("apps")} apps ${o.optString("why")}")
            done(id)
        }
        step("Plugin ends inside a call") {
            val e = runCatching { call("dieInCall") }.exceptionOrNull()
            Report.check("Shrimpl stays up when the plugin ends inside a call", e is DeadObjectException, e.toString())
        }
        step("Plugin ends halfway through its work") {
            val held = client(); val (id, _) = start("slow", 10, 100, false, held); Thread.sleep(3000)
            call("die", on = held); Thread.sleep(1500)
            val e = runCatching { progress(id, held) }.exceptionOrNull(); held.close()
            val (o, b) = progress(id)
            Report.check("After the plugin ended, its work is reported as interrupted", b.getBoolean("interrupted"), "old connection: $e, step ${o.optInt("step")} of 10")
            done(id)
        }
        step("Plugin that doesn't answer") {
            val t = SystemClock.elapsedRealtime(); val e = runCatching { call("hang", limitMs = 3000) }.exceptionOrNull()
            Report.check("Shrimpl stops waiting for a plugin that doesn't answer", e is TimeoutException, "after ${SystemClock.elapsedRealtime() - t} ms")
        }
        onStep("Automatic checks finished")
    }

    /** An install that asks Android's question, next to other work, so a paused plugin would show as a gap. */
    fun install() = thread {
        try {
            val held = client()
            val (slow, _) = start("slow", 40, 100, false, held)
            val (id, _) = start("install", 1, 100, false, held)
            var shown: String? = null; var o: JSONObject; val from = SystemClock.elapsedRealtime()
            while (true) {
                Thread.sleep(700)
                val (json, b) = progress(id, held); o = json
                onStep("Install: ${o.optString("state")} ${o.optString("what")}; other work: step ${progress(slow, held).first.optInt("step")} of 40")
                val q = b.getParcelable("question", PendingIntent::class.java); lastQuestion = q
                if (q != null && shown != o.optString("what")) { shown = o.optString("what"); host.runOnUiThread { ask(q) } }
                if (b.getBoolean("interrupted")) { Report.line("Plugin ended during the install, installer session alive ${b.getBoolean("sessionAlive")}"); break }
                if (o.optString("state") in listOf("done", "failed", "cancelled") || SystemClock.elapsedRealtime() - from > 600_000) break
            }
            lastQuestion = null
            val v = runCatching { host.packageManager.getPackageInfo("com.valghora.shrimpl.proto.app", 0).longVersionCode }.getOrNull()
            Report.check("Install through the plugin", o.optString("state") == "done" && v != null, "$o, version on the device $v")
            done(id)
            while (progress(slow, held).let { it.first.optString("state") !in listOf("done", "failed") && !it.second.getBoolean("interrupted") }) Thread.sleep(700)
            val s = progress(slow, held).first
            Report.line("Work next to the install, state ${s.optString("state")}: longest step ${s.optLong("longestStepMs")} ms, about 1000 if Android never paused the plugin")
            done(slow); held.close(); onStep("Install finished: ${o.optString("state")}")
        } catch (e: Throwable) { Report.check("Install through the plugin", false, e.toString()); onStep("Install failed: $e") }
    }

    /** Work of [seconds] steps of a second each, watched only while Shrimpl is visible: a paused plugin shows as one long step. */
    fun long(seconds: Int, how: String = "") = thread {
        try {
            val held = client(); val (id, _) = start("slow", seconds, 100, false, held)
            Report.line("Long work of $seconds steps started $how"); onStep("Working. You can $how the window now.".replace("covered", "cover").replace("minimized", "minimize"))
            while (true) {
                Thread.sleep(700); val away = !visible; val from = SystemClock.elapsedRealtime()
                // A pause counts only once the step it was in is over.
                val gone = if (away) { awaitVisible(); val g = (SystemClock.elapsedRealtime() - from) / 1000; Thread.sleep(3000); g } else 0
                val (o, b) = progress(id, held)
                if (away) { val s = "Work with the window $how for $gone s: step ${o.optInt("step")}, longest step ${o.optLong("longestStepMs")} ms, interrupted ${b.getBoolean("interrupted")}"; Report.line(s); onStep(s) }
                if (b.getBoolean("interrupted") || o.optString("state") in listOf("done", "failed")) { Report.line("Long work: ${o.optString("state")}, interrupted ${b.getBoolean("interrupted")}, step ${o.optInt("step")} of $seconds, longest step ${o.optLong("longestStepMs")} ms"); break }
            }
            done(id); held.close()
        } catch (e: Throwable) { Report.check("Long work", false, e.toString()) }
    }

    @Volatile var lastQuestion: PendingIntent? = null
    fun ask(q: PendingIntent) {
        val ok = q.isActivity && q.creatorPackage == provider!!.packageName && q.creatorUid == provider!!.applicationInfo.uid
        Report.check("The question comes from the plugin itself", ok); if (!ok) return
        val options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
        runCatching { q.send(host, 0, null, null, null, null, options.toBundle()) }.onFailure { Report.check("Showing Android's question", false, it.toString()) }
    }

    fun endShrimpl() = thread {
        start("slow", 8, 100, false); Thread.sleep(2000)
        Report.line("Shrimpl ends itself halfway through the plugin's work"); Process.killProcess(Process.myPid())
    }

    /** Shrimpl's start: compares what it wrote down with what the plugin still has. */
    fun afterStart() = thread {
        val saved = prefs.all.keys.toList(); if (saved.isEmpty() || provider == null) return@thread
        try {
            val still = call("unfinished").getStringArrayList("ids").orEmpty()
            for (id in saved) {
                if (id !in still) { Report.line("Saved work ${id.take(8)} is unknown to the plugin"); prefs.edit().remove(id).commit(); continue }
                var o = progress(id); for (i in 1..30) { if (o.first.optString("state") in listOf("done", "failed", "cancelled") || o.second.getBoolean("interrupted")) break; Thread.sleep(700); o = progress(id) }
                Report.check("Work fetched after Shrimpl ended", o.first.optString("state") == "done", "${prefs.getString(id, "")}: ${o.first}, interrupted ${o.second.getBoolean("interrupted")}"); done(id)
            }
            onStep("Fetched ${saved.size} saved work")
        } catch (e: Throwable) { Report.check("Work fetched after Shrimpl ended", false, e.toString()) }
    }
}
