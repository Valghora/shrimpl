package com.valghora.shrimpl.proto.plugin

import android.app.Activity
import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInstaller
import android.database.Cursor
import android.net.Uri
import android.os.*
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** The work, written down so it survives the end of the process. One JSON file per work ID. */
object Works {
    private fun dir(c: Context) = File(c.filesDir, "works").apply { mkdirs() }
    @Synchronized fun get(c: Context, id: String): JSONObject? = File(dir(c), id).takeIf { it.exists() }?.let { JSONObject(it.readText()) }
    @Synchronized fun put(c: Context, id: String, change: JSONObject.() -> Unit) {
        val o = get(c, id) ?: JSONObject(); o.change()
        val tmp = File(dir(c), "$id.tmp"); tmp.writeText(o.toString()); tmp.renameTo(File(dir(c), id))
    }
    fun all(c: Context) = dir(c).list().orEmpty().filter { !it.endsWith(".tmp") }
    fun drop(c: Context, id: String) { File(dir(c), id).delete() }
}

/** PIDs change with the process, so work left by an earlier one can be told apart. */
val questions = java.util.concurrent.ConcurrentHashMap<String, Intent>()

class PluginProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val c = context!!
        val caller = checkCaller(c)
        Log.i("ProtoPlugin", "call $method from $caller")
        return when (method) {
            "info" -> Bundle().apply { putInt("protocol", 1); putString("pluginId", "proto"); putString("name", "Prototype plugin"); putInt("pid", Process.myPid()); putString("caller", caller) }
            "start" -> start(c, arg!!, extras!!)
            "progress" -> progress(c, arg!!)
            "cancel" -> { Works.get(c, arg!!)?.optInt("session", -1)?.takeIf { it >= 0 }?.let { s -> runCatching { c.packageManager.packageInstaller.abandonSession(s) } }; Works.put(c, arg) { put("state", "cancelled") }; Bundle() }
            "unfinished" -> Bundle().apply { putStringArrayList("ids", ArrayList(Works.all(c))) }
            "acknowledge" -> { Works.drop(c, arg!!); Bundle() }
            "settings" -> settings(c)
            "set" -> { c.getSharedPreferences("s", 0).edit().putString(arg!!, extras!!.getString("value")).commit(); settings(c) }
            "die" -> { Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 200); Bundle() }
            "dieInCall" -> { Process.killProcess(Process.myPid()); Bundle() }
            "hang" -> { Thread.sleep(30_000); Bundle() }
            else -> Bundle().apply { putString("error", "unknown call") }
        }
    }

    /** Uid, package and certificate, read here and never taken from the request. */
    private fun checkCaller(c: Context): String {
        val uid = Binder.getCallingUid()
        val name = c.packageManager.getPackagesForUid(uid)?.singleOrNull() ?: throw SecurityException("no single package for $uid")
        if (name != "com.valghora.shrimpl.proto") throw SecurityException("not for $name")
        val mine = c.packageManager.getPackageInfo(c.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners[0].toByteArray()
        if (!c.packageManager.hasSigningCertificate(name, MessageDigest.getInstance("SHA-256").digest(mine), android.content.pm.PackageManager.CERT_INPUT_SHA256)) throw SecurityException("wrong certificate")
        return name
    }

    private fun start(c: Context, id: String, extras: Bundle): Bundle {
        if (Works.get(c, id) != null) return Bundle().apply { putString("already", "yes") }
        val fd = extras.getParcelable("work", ParcelFileDescriptor::class.java)!!
        val mode = extras.getString("mode")
        Works.put(c, id) { put("state", "reading"); put("pid", Process.myPid()) }
        // Read after call() has returned: the question is whether the descriptor survives it.
        Thread {
            Thread.sleep(700)
            try {
                val bytes = ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
                val o = JSONObject(String(bytes))
                Works.put(c, id) { put("bytes", bytes.size); put("apps", o.getJSONArray("apps").length()); put("sha", sha(bytes)) }
                if (mode == "slow") {
                    var last = SystemClock.elapsedRealtime(); var gap = 0L
                    for (i in 1..o.getJSONArray("apps").length()) {
                        val now = SystemClock.elapsedRealtime(); gap = maxOf(gap, now - last); last = now
                        Works.put(c, id) { put("state", "building"); put("step", i); put("longestStepMs", gap) }; Thread.sleep(1000)
                    }
                    Works.put(c, id) { put("state", "done") }
                } else if (mode == "install") install(c, id) else Works.put(c, id) { put("state", "done") }
            } catch (e: Exception) { Works.put(c, id) { put("state", "failed"); put("why", e.toString()) } }
        }.start()
        return Bundle().apply { putString("accepted", "yes") }
    }

    private fun install(c: Context, id: String) {
        Works.put(c, id) { put("state", "installing") }
        if (!c.packageManager.canRequestPackageInstalls()) {
            questions[id] = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))
            Works.put(c, id) { put("state", "question"); put("what", "Allow installs from this plugin") }
            while (!c.packageManager.canRequestPackageInstalls()) { Thread.sleep(500); if (Works.get(c, id)?.optString("state") == "cancelled") return }
            questions.remove(id)
        }
        val pi = c.packageManager.packageInstaller
        val s = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        Works.put(c, id) { put("state", "installing"); put("session", s) }
        pi.openSession(s).use { session ->
            session.openWrite("base.apk", 0, -1).use { out -> c.assets.open("dummy.apk").use { it.copyTo(out) }; session.fsync(out) }
            session.commit(StatusReceiver.sender(c, id, s))
        }
    }

    private fun progress(c: Context, id: String): Bundle {
        val w = Works.get(c, id) ?: return Bundle().apply { putString("error", "unknown work") }
        val running = w.optInt("pid") == Process.myPid()
        val b = Bundle()
        b.putString("json", w.toString())
        // A new process: the work was interrupted unless Android still has the installer session.
        if (!running && w.optString("state") !in listOf("done", "failed", "cancelled")) {
            val session = w.optInt("session", -1)
            b.putBoolean("interrupted", true); b.putBoolean("sessionAlive", session >= 0 && c.packageManager.packageInstaller.getSessionInfo(session) != null)
        }
        if (questions.containsKey(id)) {
            val options = android.app.ActivityOptions.makeBasic().setPendingIntentCreatorBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_DENIED)
            b.putParcelable("question", PendingIntent.getActivity(c, id.hashCode(), Intent(c, QuestionActivity::class.java).setData(Uri.parse("work:$id")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT, options.toBundle()))
        }
        return b
    }

    private fun settings(c: Context): Bundle {
        val p = c.getSharedPreferences("s", 0)
        val list = JSONArray()
            .put(JSONObject().put("key", "keep").put("type", "switch").put("title", "Keep build files").put("value", p.getString("keep", "false")))
            .put(JSONObject().put("key", "speed").put("type", "choice").put("title", "Build speed").put("choices", JSONArray(listOf("Slow", "Fast"))).put("value", p.getString("speed", "Slow")))
            .put(JSONObject().put("key", "note").put("type", "note").put("title", "Set in the plugin's process, drawn by Shrimpl").put("value", "pid ${Process.myPid()}"))
        return Bundle().apply { putString("json", list.toString()) }
    }

    override fun query(u: Uri, a: Array<out String>?, b: String?, d: Array<out String>?, e: String?): Cursor? = throw UnsupportedOperationException()
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = throw UnsupportedOperationException()
}

fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

class StatusReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.data!!.schemeSpecificPart
        when (val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, 1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> { questions[id] = i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!; Works.put(c, id) { put("state", "question"); put("what", "Android asks whether to install") } }
            PackageInstaller.STATUS_SUCCESS -> { questions.remove(id); Works.put(c, id) { put("state", "done"); put("answeredTo", Process.myPid()) } }
            else -> { questions.remove(id); Works.put(c, id) { put("state", if (status == PackageInstaller.STATUS_FAILURE_ABORTED) "cancelled" else "failed"); put("why", i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)) } }
        }
    }
    companion object {
        fun sender(c: Context, id: String, session: Int): IntentSender = PendingIntent.getBroadcast(c, session, Intent(c, StatusReceiver::class.java).setData(Uri.parse("work:$id")), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender
    }
}

class QuestionActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b != null) return
        val q = questions[intent.data!!.schemeSpecificPart]
        if (q == null) finish() else startActivityForResult(Intent(q), 1)
    }
    @Deprecated("throwaway") override fun onActivityResult(r: Int, c: Int, d: Intent?) { super.onActivityResult(r, c, d); finish() }
}
