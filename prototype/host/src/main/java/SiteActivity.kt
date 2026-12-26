package com.valghora.shrimpl.proto

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.*
import android.view.*
import android.webkit.*
import android.widget.*
import androidx.webkit.*
import java.io.ByteArrayInputStream

private const val HOME = "https://proto.test/"
private val openWindows = LinkedHashSet<SiteActivity>()

/** The same address for every site, served here, so only the profile can keep them apart. */
fun page(path: String?): WebResourceResponse {
    val sw = path == "/sw.js"
    val body = if (sw) "self.addEventListener('fetch',()=>{})" else """<!doctype html><meta name=viewport content="width=device-width"><style>:root{color-scheme:light dark}body{font:18px system-ui;padding:24px}</style>
<h2 id=t>Test page</h2><p id=o></p><script>
const me=new URLSearchParams(location.search).get('site'), popup=location.pathname=='/popup';
(async()=>{
 const ls=localStorage.getItem('mark'), ck=(document.cookie.match(/mark=(\w+)/)||[])[1]||null;
 const db=await new Promise(r=>{const q=indexedDB.open('d',1);q.onupgradeneeded=()=>q.result.createObjectStore('s');q.onsuccess=()=>{const g=q.result.transaction('s').objectStore('s').get('mark');g.onsuccess=()=>r(g.result||null)}});
 if(!popup){localStorage.setItem('mark',me);document.cookie='mark='+me+';max-age=9999999;path=/';
  await new Promise(r=>{const q=indexedDB.open('d',1);q.onsuccess=()=>{const t=q.result.transaction('s','readwrite');t.objectStore('s').put(me,'mark');t.oncomplete=r}});}
 let worker='none'; if(!popup) try{await navigator.serviceWorker.register('/sw.js');worker='registered'}catch(e){worker=String(e)}
 document.getElementById('t').textContent=(popup?'Popup of ':'Test page of ')+me;
 document.getElementById('o').textContent='Found: '+[ls,ck,db].join(', ');
 console.log('PROTO '+JSON.stringify({me,popup,ls,ck,db,worker}));
})()</script>"""
    return WebResourceResponse(if (sw) "text/javascript" else "text/html", "utf-8", ByteArrayInputStream(body.toByteArray()))
}

open class PageClient(val who: String) : WebViewClient() {
    override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = if (r.url.host == "proto.test") page(r.url.path) else null
    override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { Report.line("Page process gone in $who"); return true }
}

/** Checks what a page found: only its own site's marks, or none yet. */
fun checkFound(message: String, expected: String): Boolean {
    if (!message.startsWith("PROTO ")) return false
    val o = org.json.JSONObject(message.removePrefix("PROTO "))
    val found = listOf("ls", "ck", "db").map { if (o.isNull(it)) null else o.getString(it) }
    val popup = o.getBoolean("popup")
    val ok = if (popup) found.all { it == expected } else found.all { it == null || it == expected }
    Report.check(if (popup) "Popup has its site's data ($expected)" else "Site $expected sees only its own data", ok, "storage, cookie, database = $found, service worker ${o.optString("worker")}")
    return true
}

class SiteActivity : Activity() {
    private lateinit var site: Site
    private lateinit var web: WebView
    private lateinit var box: FrameLayout
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        actionBar?.hide()  // It would cover the row drawn in the title bar.
        site = site(intent.data?.schemeSpecificPart)
        openWindows += this
        val m = windowManager.currentWindowMetrics
        val dp = resources.displayMetrics.density
        Report.line("Window of ${site.id} opened from ${intent.getStringExtra("from")}: ${(m.bounds.width() / dp).toInt()} x ${(m.bounds.height() / dp).toInt()} dp at ${m.bounds.left},${m.bounds.top}, freeform or split ${isInMultiWindowMode}, task $taskId")
        title = site.name
        describe()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setOnApplyWindowInsetsListener { _, i -> placeTitle(this, i); i } }
        val bar = LinearLayout(this)
        fun button(t: String, f: () -> Unit) { actions[t] = f; bar.addView(Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } }) }
        button("Popup") { web.evaluateJavascript("window.open('/popup?site=${site.id}')", null) }
        button("Notify") { notifyUser() }
        button("Reload") { web.reload() }
        button("Crash page") { Report.line("Crash page tapped"); web.loadUrl("chrome://crash") }
        button("Crash all") { Report.line("Crashing :sites with ${openWindows.size} windows open"); throw RuntimeException("prototype: crash on purpose") }
        root.addView(titleBar())
        root.addView(HorizontalScrollView(this).apply { addView(bar) })
        status = TextView(this).apply { text = site.name; setPadding(24, 0, 24, 8) }; root.addView(status)
        box = FrameLayout(this); root.addView(box, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        makeWeb(); load(intent)
    }

    private lateinit var titleRow: LinearLayout
    private var caption = "none"

    /** The site's icon and name beside Android's own chip, in the site's color. */
    private fun titleBar(): View {
        val dark = intent.getBooleanExtra("dark", site.id in "bd"); val color = if (dark) Color.rgb(32, 33, 36) else Color.rgb(232, 240, 254)
        titleRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color)
            addView(ImageView(context).apply { setImageBitmap(site.bitmap()) }, LinearLayout.LayoutParams(40, 40))
            addView(TextView(context).apply { text = site.name; textSize = 14f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(16, 0, 0, 0); setTextColor(if (dark) Color.WHITE else Color.rgb(32, 33, 36)) })
        }
        val clear = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND; val light = WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
        window.decorView.post { window.insetsController?.setSystemBarsAppearance(clear or if (dark) 0 else light, clear or light) }
        return titleRow
    }

    /** Android's own parts of the bar are what [WindowInsets.getBoundingRects] gives; the site goes between them. */
    private fun placeTitle(root: View, i: WindowInsets) {
        val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); val bar = i.getInsets(WindowInsets.Type.captionBar()).top
        val taken = i.getBoundingRects(WindowInsets.Type.captionBar()); val width = root.width.takeIf { it > 0 } ?: windowManager.currentWindowMetrics.bounds.width()
        val left = taken.filter { it.left < width / 2 }.maxOfOrNull { it.right } ?: 0; val right = taken.filter { it.left >= width / 2 }.minOfOrNull { it.left } ?: width
        if (caption != "$bar $taken") { caption = "$bar $taken"; Report.line("Title bar of ${site.id}: $bar px high, window $width px wide, Android's own parts $taken, free from $left to $right") }
        titleRow.visibility = if (bar > 0) View.VISIBLE else View.GONE
        titleRow.setPadding(left + 16, 0, (width - right).coerceAtLeast(0), 0); titleRow.layoutParams = LinearLayout.LayoutParams(-1, maxOf(bar, 1))
        root.setPadding(b.left, if (bar > 0) 0 else b.top, b.right, b.bottom)
    }

    private val actions = HashMap<String, () -> Unit>()

    private fun describe() {
        val icon = site.bitmap()
        if (Build.VERSION.SDK_INT >= 37) setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(site.name).setIcon(Icon.createWithBitmap(icon)).build())
        else { @Suppress("DEPRECATION") setTaskDescription(ActivityManager.TaskDescription(site.name, icon)) }
    }

    private fun newWeb(): WebView = WebView(this).also {
        WebViewCompat.setProfile(it, Profiles.of(this, site))
        it.settings.javaScriptEnabled = true; it.settings.domStorageEnabled = true; it.settings.setSupportMultipleWindows(true); it.settings.javaScriptCanOpenWindowsAutomatically = true
        it.webChromeClient = Chrome()
    }

    private fun makeWeb() {
        web = newWeb()
        val profile = WebViewCompat.getProfile(web)
        profile.serviceWorkerController.setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(r: WebResourceRequest): WebResourceResponse? {
                if (r.url.host != "proto.test") return null
                Report.line("Service worker request of ${site.id} reached its own profile's client"); return page(r.url.path)
            }
        })
        web.webViewClient = Client()
        box.removeAllViews(); box.addView(web)
    }

    private var answeredAt = 0L
    private var blockedTries = 0
    private val measuring = Runnable { measure() }
    private fun sinceAnswer() = if (answeredAt == 0L) "permission not asked in this window" else "${SystemClock.elapsedRealtime() - answeredAt} ms after the permission was given"

    /** How long Android's network filter takes to learn of the permission just given: a new plain connection every 50 ms. */
    private fun watchFilter() {
        val u = android.net.Uri.parse(intent.getStringExtra("url") ?: return); val port = if (u.port > 0) u.port else if (u.scheme == "https") 443 else 80
        kotlin.concurrent.thread {
            var n = 0; var last: Throwable? = null
            while (SystemClock.elapsedRealtime() - answeredAt < 10_000) {
                n++
                last = runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress(u.host, port), 150) } }.exceptionOrNull()
                if (last !is java.net.SocketTimeoutException) { Report.line("Plain connection got through at try $n, ${sinceAnswer()}: ${last ?: "works"}"); return@thread }
                Thread.sleep(50)
            }
            Report.line("Plain connection still blocked after $n tries, ${sinceAnswer()}: $last")
        }
    }

    /** The permission's state and a plain connection, next to what the page reports (question 6). */
    private fun probe(url: String) {
        val u = android.net.Uri.parse(url); val port = if (u.port > 0) u.port else if (u.scheme == "https") 443 else 80
        val held = Build.VERSION.SDK_INT >= 37 && checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
        kotlin.concurrent.thread {
            val t = SystemClock.elapsedRealtime()
            val r = runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress(u.host, port), 5000) } }
            Report.line("Network permission held $held; plain connection to ${u.host}:$port ${r.exceptionOrNull() ?: "works"} after ${SystemClock.elapsedRealtime() - t} ms")
        }
    }

    private fun load(i: Intent) { i.getStringExtra("url")?.let { if (site.id == "d" && it != site.real) probe(it) }; loadPage(i) }
    private fun loadPage(i: Intent) = web.loadUrl(i.getStringExtra("url") ?: "$HOME?site=${site.id}")

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); i.getStringExtra("press")?.let { actions[it]!!(); return }; setIntent(i); Report.line("Window of ${site.id} brought back from ${i.getStringExtra("from")}, task $taskId"); if (i.getStringExtra("url") != null && ::web.isInitialized) load(i) }
    override fun onDestroy() { openWindows -= this; if (::web.isInitialized) web.destroy(); super.onDestroy() }

    inner class Chrome : WebChromeClient() {
        override fun onConsoleMessage(m: ConsoleMessage) = checkFound(m.message(), site.id) || TestServer.check(m.message())
        override fun onCreateWindow(v: WebView, d: Boolean, g: Boolean, msg: Message): Boolean {
            val p = newWeb(); p.webViewClient = PageClient("popup")
            Dialog(this@SiteActivity).apply { setTitle("Popup"); setContentView(p, ViewGroup.LayoutParams(900, 700)); setOnDismissListener { p.destroy() }; show() }
            (msg.obj as WebView.WebViewTransport).webView = p; msg.sendToTarget(); return true
        }
    }

    inner class Client : PageClient("main") {
        override fun onPageFinished(v: WebView, url: String) {
            if (site.id == "d") Report.line("Page finished in d: $url, title ${v.title}, ${sinceAnswer()}")
            // Each window opens the next one, as Android creates only the windows it shows.
            intent.getStringExtra("next")?.takeIf { it.isNotEmpty() }?.let { n -> intent.removeExtra("next"); val s = site(n.take(1)); startActivity(s.intent(this@SiteActivity, s.real, "the window before it").putExtra("next", n.drop(1))) }
            handler.removeCallbacks(measuring); handler.postDelayed(measuring, 15_000) }
        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
            if (!r.isForMainFrame) return
            Report.line("Page error in ${site.id}: ${e.errorCode} ${e.description} for ${r.url}")
            if ("LOCAL_NETWORK" in e.description.toString() && Build.VERSION.SDK_INT >= 37) {
                Report.check("Home network error reaches a site window as in a web app", true)
                if (checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.ACCESS_LOCAL_NETWORK), 7)
                else if (++blockedTries <= 20) {
                    Report.line("Still blocked although the permission is held, try $blockedTries, ${sinceAnswer()}")
                    handler.postDelayed({ if (!isDestroyed) web.reload() }, 250)
                } else Report.line("Still blocked after 20 tries, ${sinceAnswer()}; given up")
            }
        }
        override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: android.net.http.SslError) {
            Report.line("Certificate can't be verified in ${site.id}: error ${e.primaryError}, from ${e.certificate.issuedBy.cName}, for ${e.url}")
            AlertDialog.Builder(this@SiteActivity).setTitle("Continue to this site?").setMessage("The certificate of ${android.net.Uri.parse(e.url).host} can't be verified.")
                .setPositiveButton("Continue") { _, _ -> Report.line("Certificate: Continue"); h.proceed() }.setNegativeButton("Cancel") { _, _ -> Report.line("Certificate: Cancel"); h.cancel() }.setOnCancelListener { h.cancel() }.show()
        }
        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            Report.line("Page process gone in ${site.id} (crash ${d.didCrash()}), ${openWindows.size} windows open"); web.destroy(); makeWeb(); load(intent); return true
        }
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(c, p, r)
        Report.line("Android's answer for ${p.toList()}: ${r.map { it == 0 }}"); if (c == 7 && r.firstOrNull() == 0) { answeredAt = SystemClock.elapsedRealtime(); blockedTries = 0; watchFilter(); web.reload() }; if (c == 8) notifyUser()
    }

    /** Page processes belong to other users of the system, so only the free memory shows them. */
    private fun measure() {
        val am = getSystemService(ActivityManager::class.java); val mi = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        Report.line("Memory with ${openWindows.size} windows: :sites ${Debug.getPss() / 1024} MB, free on the device ${mi.availMem / 1048576} of ${mi.totalMem / 1048576} MB")
    }

    private fun notifyUser() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 8); return }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("site-${site.id}", site.name, NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(this, 0, site.intent(this, from = "notification"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Every site uses the page's tag "chat": the site's ID keeps them apart.
        nm.notify("${site.id}:chat", 1, Notification.Builder(this, "site-${site.id}").setSmallIcon(Icon.createWithBitmap(site.mark())).setLargeIcon(site.bitmap()).setContentTitle(site.name).setContentText("Tap: this must open ${site.name}").setContentIntent(tap).setAutoCancel(true).setGroup("site-${site.id}").build())
        handler.postDelayed({ Report.line("Notifications showing: ${nm.activeNotifications.filter { it.tag != null }.map { it.tag }}") }, 1000)
    }
}
