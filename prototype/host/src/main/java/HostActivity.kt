package com.valghora.shrimpl.proto

import android.app.*
import android.content.*
import android.content.pm.*
import android.graphics.*
import android.graphics.drawable.Icon
import android.os.*
import android.view.ViewGroup
import android.webkit.*
import android.widget.*

private class Question(val key: String, val text: String)

class HostActivity : Activity() {
    private lateinit var col: LinearLayout
    private lateinit var pluginInfo: TextView
    private lateinit var pluginStep: TextView
    private lateinit var pluginSettings: LinearLayout
    private lateinit var log: TextView
    private lateinit var link: PluginLink
    private val answers by lazy { getSharedPreferences("answers", 0) }
    private val questions = mutableListOf<Question>()
    private val handler = Handler(Looper.getMainLooper())
    private var ownWeb: WebView? = null
    /** The questions about taskbars and window sizes make no sense on a phone. */
    private val big by lazy { packageManager.hasSystemFeature("android.hardware.type.pc") || resources.configuration.smallestScreenWidthDp >= 600 }

    private lateinit var router: TextView

    /** The Wi-Fi's own router is always on the device's own subnet, the only one Android protects. */
    private fun openRouter() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val held = Build.VERSION.SDK_INT >= 37 && checkSelfPermission(android.Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
        val all = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { it to cm.getLinkProperties(n) } }
        val vpn = all.any { it.first.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) }
        val lan = all.firstOrNull { (c, _) -> !c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) && (c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) }?.second
        val own = lan?.linkAddresses?.filter { it.address is java.net.Inet4Address }
        val gateway = lan?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is java.net.Inet4Address }?.gateway?.hostAddress
        Report.line("Networks: VPN $vpn, own address $own, router $gateway, permission held $held")
        router.text = when {
            gateway == null -> "No Wi-Fi router found. Connect to Wi-Fi and try again."
            held -> "The permission is already on, so this tests nothing. Uninstall this app, install it again and tap the button first."
            else -> "Router: $gateway${if (vpn) ". A VPN is on: turn it off and try again for a clear result." else ""}"
        }
        if (gateway != null && !held) startActivity(site("d").intent(this, "http://$gateway/", "router button"))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val pad = (20 * resources.displayMetrics.density).toInt()
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(col) })
        if (big) { googlebook(); return }
        text("A throwaway app that answers questions for the plugin work. It isn't Shrimpl and doesn't look like it. Go from top to bottom, answer Yes or No, then tap Copy report at the end.")

        head("Home network test (the only one left)")
        text("Use Wi-Fi. Tap the button, allow it when Android asks, and wait 15 seconds. If a certificate question comes, tap Continue. Then tap Copy report at the bottom.")
        row("Open this network's router" to { openRouter() })
        router = text("")

        head("1. Separate windows")
        text("Open the first three sites. Each opens in its own window.")
        row(*sites.take(3).map { s -> "Open ${s.name}" to { startActivity(s.intent(this, TestServer.page(s))) } }.toTypedArray())
        if (big) ask("taskbar", "Does the taskbar show each site with its own icon?")
        if (big) ask("taskbarname", "Point at those icons in the taskbar. Does each one show its site's name?")
        ask("recents", "Does Recents show each site with its own icon and name?")
        ask("again", "Tap Open Apple pie again. Does its window come back, instead of a second one?")

        head("2. Kept apart, memory, crashes")
        row("Tile test pages" to { tile({ TestServer.page(it) }) }, "Tile real sites" to { tile({ it.real }) }, "Long work" to { withPlugin { link.long(300) } }, "Finish" to { finish() })
        text("In a site's window, tap Popup. Then come back here.")
        row("Shrimpl's own page" to { ownPage() }, "Remove Clover" to { Report.line("Removing c"); Profiles.remove(this, site("c")); deleteNow() })
        text("Now memory. Each button opens windows one after the other. When no new one appears, wait 20 seconds, then come back.")
        row("Open 1 real site" to { open(1) }, "Open 3" to { open(3) }, "Open 8" to { open(8) })
        text("In one of those windows, tap Crash page. Wait for the page to load again, then tap Crash all.")
        ask("crashpage", "Crash page: did the page load again by itself, with its window still open?")
        ask("crashall", "Crash all: is this window still open afterwards?")
        text("Then open Clover once more with the button in 1.")

        head("3. Shortcuts")
        row("Add shortcut for Apple pie" to { pin("a") }, "Add shortcut for Blueberry" to { pin("b") })
        ask("pinhome", "Is the shortcut on the home screen, with the site's own icon?")
        ask("pinbadge", "Does the shortcut carry a small second icon, the prototype's own, on its corner?")
        if (big) ask("pinbar", "Can the shortcut also sit in the taskbar?")
        text("Close Apple pie's window, then open it from the shortcut.")
        ask("pinopen", "Does the shortcut open Apple pie in its own window?")
        if (big) ask("pinsize", "Does it open at about 1000 x 700, not full screen?")
        text("Tap Add shortcut for Apple pie again.")
        ask("pintwice", "Does Android ask again although the shortcut exists?")
        ask("pindouble", "Are there two shortcuts for Apple pie now?")
        if (big) row("Open Blueberry at 600 x 800" to { sized() })
        if (big) ask("sized", "Did Blueberry open tall and narrow?")

        head("4. Notifications")
        text("Open Apple pie and Blueberry, tap Notify in both, then tap each notification.")
        ask("notifytwo", "Were there two notifications, one for each site?")
        ask("notifyicon", "Did each one show its own site's icon?")
        ask("notifyheading", "Were both under one shared heading, Shrimpl Prototype?")
        ask("notifytap", "Did each one open its own site's window?")

        head("5. Plugin")
        pluginInfo = text(""); pluginStep = text("")
        link = PluginLink(this) { s -> runOnUiThread { pluginStep.text = s } }
        row("Approve and run the automatic checks" to { withPlugin { link.automatic() } })
        text("Next, an install. If Android wants permission for the plugin first, allow it and come back.")
        row("Install through the plugin" to { withPlugin { link.install() } }, "Show the question again" to { link.lastQuestion?.let(link::ask) })
        ask("question", "Did you see only Android's own question, no screen of the plugin's?")
        ask("named", "Did Android's question name the app \"Proto installed app\"?")
        ask("drawershown", "Open the list of all apps. Do you see Prototype plugin there?")
        row("End Shrimpl halfway" to { withPlugin { link.endShrimpl() } }); text("This window closes. Open Shrimpl Prototype again and wait 10 seconds.")
        text("The plugin's settings, drawn here:"); pluginSettings = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; col.addView(pluginSettings)
        row("Load settings" to { withPlugin { loadSettings("settings", null, null) } })

        head("6. A site on your home network (Android 17)")
        text("First open the address in Chrome on this device. Use one that works there, or the result says nothing.")
        val address = EditText(this).apply { hint = "http://192.168.1.10:8080"; isSingleLine = true; inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI }; col.addView(address)
        row("Open in a site window" to { address.text.toString().trim().takeIf { it.isNotEmpty() }?.let { startActivity(site("d").intent(this, it)) } })
        ask("homechrome", "Does the same address open in Chrome on this device?")
        ask("homeasked", "Did Android ask whether to allow devices on your network?")
        ask("homeloaded", "Did the page load in the site window in the end?")
        text("If the page didn't load and Android didn't ask, tap this, allow it, then open the address again.")
        row("Ask Android for the network permission" to { if (Build.VERSION.SDK_INT >= 37) requestPermissions(arrayOf(android.Manifest.permission.ACCESS_LOCAL_NETWORK), 9) })

        head("Report")
        val note = EditText(this).apply { hint = "Anything else you noticed"; setText(answers.getString("note", "")) }; col.addView(note)
        row("Copy report" to { answers.edit().putString("note", note.text.toString()).commit(); copy() }, "Clear" to { Report.file.delete(); answers.edit().clear().commit(); recreate() })
        log = text("").apply { typeface = Typeface.MONOSPACE; textSize = 12f; setTextIsSelectable(true) }

        pluginInfo.text = runCatching { link.find() }.getOrElse { "Plugin search failed: $it" }; link.afterStart()
    }

    /** What only a Googlebook can show. Everything that can be measured goes into the report by itself. */
    private fun googlebook() {
        Report.line("Android can make apps from websites (WebAppManager): " + if (Build.VERSION.SDK_INT >= 37) runCatching { getSystemService(android.content.pm.webapp.WebAppManager::class.java)?.isAvailable() }.toString() else "needs API 37")
        text("A throwaway app for the questions only a Googlebook can answer. It isn't Shrimpl and doesn't look like it. Go from top to bottom. Screenshots help wherever something looks odd.")

        head("1. Four sites and the taskbar")
        row("Open four sites" to { tile({ it.real }) })
        text("Wait until all four windows show their page, about 30 seconds.")
        ask("title", "Does each window's title bar show the site's own icon and name (Apple pie, Blueberry, Clover, Dandelion), with nothing covering them?")
        ask("oneicon", "Do all four share one icon in the taskbar?")
        text("Click that taskbar icon once, and take a screenshot of what it shows.")
        ask("pictures", "Does it show each window with a picture?")
        ask("picturesright", "Does each picture show the right page, with none of them blank?")
        ask("picturenames", "Is there a name under or on each picture that tells the sites apart?")
        text("Right-click that taskbar icon, and take a screenshot of its menu. Don't select anything in it.")
        text("Open the overview of all windows.")
        ask("overview", "Does it show each site's own name there?")

        head("2. A site's shortcut")
        row("Add shortcut for Apple pie" to { pin("a") })
        ask("pinned", "Did you get a shortcut with a red A?")
        ask("pinbar", "Can you put that shortcut in the taskbar?")
        text("Close Apple pie's window and leave Blueberry open. Then open Apple pie from the shortcut, in the taskbar if it went there.")
        ask("pinopen", "Did it open Apple pie, and not another site's window?")

        head("3. Several desktops")
        text("Skip this if you don't use them. Move Apple pie's window to another desktop, go back to this one, and click the taskbar icon.")
        ask("desktops", "Can you still get to Apple pie from there?")

        head("4. Does work go on in the background?")
        text("This needs the second app, Prototype plugin. Each part takes 8 minutes, and you can use the Googlebook meanwhile. Don't open Shrimpl Prototype until they are over.")
        pluginInfo = text(""); pluginStep = text("")
        link = PluginLink(this) { s -> runOnUiThread { pluginStep.text = s } }
        text("First part: select the button, then open Chrome or another app in full screen, so it covers this window. Come back after 8 minutes and wait 10 seconds.")
        row("Start, then cover this window" to { withPlugin { link.long(1500, "covered") } })
        text("Second part: select the button, then minimize this window. Come back after 8 minutes and wait 10 seconds.")
        row("Start, then minimize this window" to { withPlugin { link.long(1500, "minimized") } })

        head("Report")
        val note = EditText(this).apply { hint = "Anything else you noticed"; setText(answers.getString("note", "")) }; col.addView(note)
        row("Copy report" to { answers.edit().putString("note", note.text.toString()).commit(); copy() }, "Clear" to { Report.file.delete(); answers.edit().clear().commit(); recreate() })
        log = text("").apply { typeface = Typeface.MONOSPACE; textSize = 12f; setTextIsSelectable(true) }
        pluginInfo.text = runCatching { link.find() }.getOrElse { "Plugin search failed: $it" }; link.afterStart()
    }

    /** Apart from [handler], which stops when this window pauses, as it may under the ones being opened. */
    private val opener = Handler(Looper.getMainLooper())

    /** Test pages or real sites in four windows side by side, all visible. */
    private fun tile(url: (Site) -> String, big: Int = 0) {
        val b = windowManager.maximumWindowMetrics.bounds; val w = b.width() / 2; val h = (b.height() - 120) / 2
        sites.take(4).forEachIndexed { i, s -> opener.postDelayed({
            val r = if (big > 0) Rect(40, 40, 40 + big, 40 + b.height() * 2 / 3) else Rect(i % 2 * w + 8, i / 2 * h + 48, i % 2 * w + w - 8, i / 2 * h + h + 32)
            startActivity(s.intent(this, url(s), "tile"), ActivityOptions.makeBasic().setLaunchBounds(r).toBundle())
        }, i * 4000L) }
    }

    private val actions = HashMap<String, () -> Unit>()
    /** Presses a button by its name, for a run without a finger. */
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); i.getStringExtra("press")?.let { actions[it]?.invoke() ?: Report.line("no button $it") } }

    override fun onStart() { super.onStart(); link.visible = true }
    override fun onStop() { link.visible = false; super.onStop() }
    override fun onResume() { super.onResume(); if (link.provider == null) pluginInfo.text = runCatching { link.find() }.getOrElse { "Plugin search failed: $it" }; tick() }
    override fun onPause() { handler.removeCallbacksAndMessages(null); super.onPause() }
    private fun tick() { log.text = if (Report.file.exists()) Report.file.readText().lines().takeLast(60).joinToString("\n") else ""; handler.postDelayed(::tick, 1500) }

    private fun text(s: String) = TextView(this).apply { text = s; textSize = 15f; setPadding(0, 8, 0, 8) }.also(col::addView)
    private fun head(s: String) = TextView(this).apply { text = s; textSize = 21f; setTypeface(typeface, Typeface.BOLD); setPadding(0, 48, 0, 8) }.also(col::addView)
    /** Buttons one under the other, so long names fit a phone. */
    private fun row(vararg b: Pair<String, () -> Unit>) { for ((t, f) in b) { actions[t] = f }; for ((t, f) in b) col.addView(Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } }, LinearLayout.LayoutParams(-2, -2)) }
    private fun ask(key: String, q: String) {
        questions += Question(key, q); text(q).setTypeface(null, Typeface.BOLD)
        val g = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        for (a in listOf("Yes", "No", "Can't tell")) g.addView(RadioButton(this).apply { text = a; id = android.view.View.generateViewId(); isChecked = answers.getString(key, "") == a; setOnClickListener { answers.edit().putString(key, a).apply() } })
        col.addView(g)
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { super.onRequestPermissionsResult(c, p, r); Report.line("Asked from Shrimpl: ${p.toList()} ${r.map { it == 0 }}") }

    private fun withPlugin(f: () -> Unit) { if (link.provider == null) pluginInfo.text = runCatching { link.find() }.getOrElse { "Plugin search failed: $it" }; if (link.provider != null) f() }

    private fun open(n: Int) { Report.line("Opening $n real sites"); startActivity(sites[0].intent(this, sites[0].real).putExtra("next", sites.take(n).drop(1).joinToString("") { it.id })) }
    private fun sized() { val d = resources.displayMetrics.density; startActivity(site("b").intent(this, from = "host with a size"), ActivityOptions.makeBasic().setLaunchBounds(Rect((80 * d).toInt(), (40 * d).toInt(), (680 * d).toInt(), (840 * d).toInt())).toBundle()) }

    private fun deleteNow() = Toast.makeText(this, "Clover's data goes at the next start of the site windows", Toast.LENGTH_LONG).show()

    /** Shrimpl's own WebView next to :sites: the same address, in this process's own folder. */
    private fun ownPage() {
        ownWeb?.let { col.removeView(it); it.destroy() }
        ownWeb = WebView(this).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; webViewClient = PageClient("own")
            webChromeClient = object : WebChromeClient() { override fun onConsoleMessage(m: ConsoleMessage) = checkFound(m.message(), "shrimpl") }
            loadUrl("https://proto.test/?site=shrimpl")
        }
        col.addView(ownWeb, 1, LinearLayout.LayoutParams(-1, 300))
    }

    private fun pin(id: String) {
        val s = site(id); val sm = getSystemService(ShortcutManager::class.java)
        Report.line("Shortcut ${s.id}: launcher can add ${sm.isRequestPinShortcutSupported}, pinned before ${sm.pinnedShortcuts.map { it.id }}")
        if (!sm.isRequestPinShortcutSupported) return
        val info = ShortcutInfo.Builder(this, "site-${s.id}").setShortLabel(s.name).setIcon(Icon.createWithAdaptiveBitmap(s.bitmap(432))).setIntent(s.intent(this, from = "shortcut")).build()
        val yes = PendingIntent.getBroadcast(this, 0, Intent(this, PinnedReceiver::class.java).setData(s.uri), PendingIntent.FLAG_IMMUTABLE)
        val r = runCatching { sm.requestPinShortcut(info, yes.intentSender) }; Report.line("requestPinShortcut: $r")
    }

    private fun loadSettings(method: String, key: String?, value: String?) { kotlin.concurrent.thread {
        val r = runCatching { link.call(method, key, value?.let { Bundle().apply { putString("value", it) } }).getString("json")!! }
        Report.check(if (key == null) "Settings read from the plugin" else "Setting $key changed in the plugin", r.isSuccess, r.exceptionOrNull()?.toString() ?: "")
        runOnUiThread {
            pluginSettings.removeAllViews(); val a = org.json.JSONArray(r.getOrNull() ?: "[]")
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); val v = o.getString("value")
                pluginSettings.addView(when (o.getString("type")) {
                    "switch" -> Switch(this).apply { text = o.getString("title"); isChecked = v == "true"; setOnClickListener { loadSettings("set", o.getString("key"), isChecked.toString()) } }
                    "choice" -> Button(this).apply { text = "${o.getString("title")}: $v"; isAllCaps = false; val c = o.getJSONArray("choices"); setOnClickListener { val n = (0 until c.length()).map(c::getString); loadSettings("set", o.getString("key"), n[(n.indexOf(v) + 1) % n.size]) } }
                    else -> TextView(this).apply { text = "${o.getString("title")}: $v" }
                }, ViewGroup.LayoutParams(-2, -2)) }
        }
    } }

    private fun copy() {
        val s = buildString { appendLine("Shrimpl prototype report 3, ${Build.MODEL}, ${if (big) "large screen" else "phone"}, pc=${packageManager.hasSystemFeature("android.hardware.type.pc")}"); questions.forEach { appendLine("${it.key}: ${answers.getString(it.key, "not answered")}  (${it.text})") }; appendLine("note: ${answers.getString("note", "")}"); appendLine(); append(if (Report.file.exists()) Report.file.readText() else "") }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("report", s))
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), "Send the report"))
    }
}
