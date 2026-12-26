package com.valghora.shrimpl.proto

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.*
import android.util.Log
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.io.File
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID

/** One log for both processes: short appends to one file. */
object Report {
    lateinit var file: File
    fun line(s: String) {
        Log.i("Proto", s)
        java.io.FileOutputStream(file, true).use { it.write("${LocalTime.now().truncatedTo(ChronoUnit.SECONDS)} $s\n".toByteArray()) }
    }
    fun check(name: String, ok: Boolean, detail: String = "") = line((if (ok) "PASS " else "FAIL ") + name + if (detail.isEmpty()) "" else ": $detail")
}

class Site(val id: String, val name: String, val color: Int, val real: String) {
    val uri: Uri get() = Uri.parse("site:$id")
    fun bitmap(px: Int = 216): Bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); c.drawColor(color)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = px * .45f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        c.drawText(id.uppercase(), px / 2f, px * .66f, p)
    }
    fun mark(): Bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).drawText(id.uppercase(), 48f, 80f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 90f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD })
    }
    fun intent(c: Context, url: String? = null, from: String = "host") = Intent(Intent.ACTION_VIEW, uri, c, SiteActivity::class.java).putExtra("url", url).putExtra("from", from)
}

val sites = listOf(
    Site("a", "Apple pie", 0xFFC62828.toInt(), "https://en.wikipedia.org/"), Site("b", "Blueberry", 0xFF1565C0.toInt(), "https://excalidraw.com/"),
    Site("c", "Clover", 0xFF2E7D32.toInt(), "https://www.openstreetmap.org/"), Site("d", "Dandelion", 0xFFF9A825.toInt(), "https://news.ycombinator.com/"),
    Site("e", "Eggplant", 0xFF6A1B9A.toInt(), "https://developer.android.com/"), Site("f", "Fig", 0xFF4E342E.toInt(), "https://github.com/"),
    Site("g", "Grape", 0xFF283593.toInt(), "https://web.dev/"), Site("h", "Hazelnut", 0xFFEF6C00.toInt(), "https://www.mozilla.org/"),
)
fun site(id: String?) = sites.first { it.id == id }

/** Each site's random profile name, and the profiles to delete at the next start of :sites. Written by the main process. */
object Profiles {
    private fun f(c: Context, n: String) = File(File(c.filesDir, "profiles").apply { mkdirs() }, n)
    fun of(c: Context, s: Site): String { val f = f(c, s.id); if (!f.exists()) f.writeText(UUID.randomUUID().toString()); return f.readText() }
    fun remove(c: Context, s: Site) { val old = of(c, s); f(c, "delete").appendText(old + "\n"); f(c, s.id).delete(); of(c, s) }
    fun pending(c: Context) = f(c, "delete").takeIf { it.exists() }?.readLines().orEmpty().filter { it.isNotBlank() }
    fun cleared(c: Context) { f(c, "delete").delete() }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Report.file = File(filesDir, "report.txt")
        val name = getProcessName()
        if (name.endsWith(":sites")) {
            WebView.setDataDirectorySuffix("sites")
            Report.line(":sites started, pid ${Process.myPid()}, WebView ${WebView.getCurrentWebViewPackage()?.versionName}")
            TestServer.start()
            Report.check("WebView has profiles", WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) for (old in Profiles.pending(this)) {
                val r = runCatching { ProfileStore.getInstance().deleteProfile(old) }
                Report.check("Removed site's profile deleted at the next start", r.isSuccess && old !in ProfileStore.getInstance().allProfileNames, r.toString())
                Profiles.cleared(this)
            }
        } else Report.line("Shrimpl started, pid ${Process.myPid()}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), pc=${packageManager.hasSystemFeature("android.hardware.type.pc")}")
    }
}

/**
 * One address for every site, over the loopback, so service workers and the HTTP cache are WebView's own.
 * /cached answers with a number that goes up with each request and may be kept for a day: a site that sees another
 * site's number shares its cache.
 */
object TestServer {
    fun page(s: Site) = "http://localhost:18080/?site=${s.id}"
    private val served = java.util.concurrent.atomic.AtomicInteger()
    private const val WORKER = """self.addEventListener('install',e=>self.skipWaiting());self.addEventListener('activate',e=>e.waitUntil(clients.claim()));
self.addEventListener('fetch',e=>{const u=new URL(e.request.url);
 if(u.pathname=='/keep')e.respondWith(caches.open('w').then(c=>c.put('/mark',new Response(u.searchParams.get('v')))).then(()=>new Response('kept')));
 if(u.pathname=='/who')e.respondWith(caches.open('w').then(c=>c.match('/mark')).then(r=>r||new Response('')));});"""
    private const val PAGE = """<!doctype html><meta name=viewport content="width=device-width"><style>:root{color-scheme:light dark}body{font:18px system-ui;padding:24px}</style><h2 id=t>Test page</h2><p id=o></p><script>
const me=new URLSearchParams(location.search).get('site');const text=u=>fetch(u).then(r=>r.text());
(async()=>{try{
 const ls=localStorage.getItem('mark'),ck=(document.cookie.match(/mark=(\w+)/)||[])[1]||null;
 localStorage.setItem('mark',me);document.cookie='mark='+me+';max-age=9999999;path=/';
 await navigator.serviceWorker.register('/sw.js');await navigator.serviceWorker.ready;
 if(!navigator.serviceWorker.controller)await new Promise(r=>navigator.serviceWorker.addEventListener('controllerchange',r));
 const sw=await text('/who')||null;await text('/keep?v='+me);const after=await text('/who');
 const cached=await text('/cached');
 document.getElementById('t').textContent='Test page of '+me;document.getElementById('o').textContent='Found: '+[ls,ck,sw].join(', ')+'; number '+cached;
 console.log('SERVED '+JSON.stringify({me,ls,ck,sw,after,cached}));
}catch(e){console.log('SERVED '+JSON.stringify({me,error:String(e)}))}})()</script>"""

    fun start() = kotlin.concurrent.thread(isDaemon = true) {
        val server = java.net.ServerSocket(18080, 50, java.net.InetAddress.getByName("127.0.0.1"))
        while (true) { val s = server.accept(); kotlin.concurrent.thread(isDaemon = true) { runCatching { s.use(::answer) } } }
    }

    private fun answer(s: java.net.Socket) {
        val r = s.getInputStream().bufferedReader(); val path = r.readLine().split(" ")[1].substringBefore('?'); while (r.readLine().isNotEmpty()) Unit
        val (type, body, keep) = when (path) {
            "/" -> Triple("text/html", PAGE, "no-store"); "/sw.js" -> Triple("text/javascript", WORKER, "no-store")
            "/cached" -> Triple("text/plain", served.incrementAndGet().toString(), "max-age=86400"); else -> Triple("text/plain", "", "no-store")
        }
        val b = body.toByteArray()
        s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nCache-Control: $keep\r\nConnection: close\r\n\r\n".toByteArray() + b)
    }

    private val numbers = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Judges what a page found. What the worker kept is read back at once, so a worker that does nothing fails. */
    fun check(message: String): Boolean {
        if (!message.startsWith("SERVED ")) return false
        val o = org.json.JSONObject(message.removePrefix("SERVED ")); val me = o.getString("me")
        if (o.has("error")) { Report.check("Test page of $me", false, o.getString("error")); return true }
        val found = listOf("ls", "ck", "sw").map { if (o.isNull(it)) null else o.getString(it) }; val n = o.getString("cached")
        Report.check("Site $me sees only its own storage, cookie and worker data", found.all { it == null || it == me }, found.toString())
        Report.check("The worker of $me keeps data", o.getString("after") == me, o.getString("after"))
        val others = numbers.filterKeys { it != me }
        Report.check("Site $me has its own HTTP cache", n !in others.values, "number $n, others $others")
        numbers.put(me, n)?.let { Report.check("The HTTP cache of $me works at all", it == n, "$it, then $n") }
        return true
    }
}

class PinnedReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { Report.file = File(c.filesDir, "report.txt"); Report.line("Launcher said yes to the shortcut ${i.data}") } }
