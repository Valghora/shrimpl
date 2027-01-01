package com.valghora.shrimpl.runtime

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.service.notification.StatusBarNotification
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.valghora.shrimpl.core.PageTimers
import com.valghora.shrimpl.core.WakeEvent
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.profile.Profile
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two sites in one process, at the same address, so that only their sessions keep them apart (docs/TEMPLATE_SPEC.md
 * T1.4): what one saves, blocks or is told never reaches the other.
 */
@RunWith(AndroidJUnit4::class)
class TwoSitesTest {
    @get:Rule
    val notificationsAllowed: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val lists = File(context.noBackupFilesDir, "adblock")
    private val pages = TestPages()

    /** Keys no earlier test had, as a WebView profile keeps its data. */
    private val run = System.nanoTime()
    private val mail = "mail$run"
    private val chat = "chat$run"

    @Before
    fun openBoth() {
        assertTrue("this WebView can't keep sites apart", ProfileStorage.supported)
        notifications.cancelAll()
        lists.mkdirs()
        File(lists, "easylist.txt").writeText("! Title: test\n/banner.js\n/adwindow${"$"}popup\n")
        val asked = AskedPermissions(context.getSharedPreferences("asked", Context.MODE_PRIVATE))
        val shared = SharedBySites(BlockLists(lists), PageTimers(WebView::pauseTimers, WebView::resumeTimers), asked)
        // One site blocks ads, and the app keeps the local network from the other.
        TestSites.add(context, mail, profile("Mail", AdBlocking.ADS), shared)
        TestSites.add(context, chat, profile("Chat", AdBlocking.OFF), shared, opensLocalNetwork = false)
        for (key in listOf(mail, chat)) {
            bringToFront(key)
            awaitUntil("the page of $key") { js(key, "document.title") == "test" }
        }
    }

    @After
    fun closeBoth() {
        instrumentation.runOnMainSync { windows().forEach(Activity::finishAndRemoveTask) }
        awaitUntil("the windows to close") { windows().isEmpty() }
        pages.close()
        notifications.cancelAll()
        lists.deleteRecursively()
        TestSites.sessions.clear()
        TestSiteActivity.opensAt.clear()
    }

    private fun profile(name: String, adBlocking: AdBlocking) = Profile(
        name = name,
        appId = "site",
        startUrl = "${pages.address}/",
        // The home network's host as well: a link to any other goes to the browser.
        internalDomains = listOf("localhost", "example.com", "127.0.0.1"),
        iconBackground = "#607D8B",
        adBlocking = adBlocking,
    )

    /** Cookies, storage, databases, caches and service workers (T1.4), in the windows and in a window a page opens (T6.6). */
    @Test
    fun whatOneSiteSavesTheOtherNeverSees() {
        assertEquals("saved", runAsync(mail, SAVE))
        assertEquals("cookie=1 local=1 database=1 cache=1 worker=1", runAsync(mail, FIND))
        assertEquals("cookie=0 local=0 database=0 cache=0 worker=0", runAsync(chat, FIND))

        assertEquals("a window mail opened isn't mail's", "found=1 local=1", runAsync(mail, OPEN))
        assertEquals("a window chat opened isn't chat's", "local=null", runAsync(chat, OPEN))
    }

    /** The HTTP cache: the server counts how often it is asked for something a site may keep for an hour (T1.4). */
    @Test
    fun eachSiteHasItsOwnHttpCache() {
        val counted = "window.__r = await (await fetch('/counted')).text();"
        assertEquals("1", runAsync(mail, counted))
        assertEquals("mail didn't cache it", "1", runAsync(mail, counted))
        assertEquals("chat got mail's copy", "2", runAsync(chat, counted))
    }

    /** Ad blocking (T6.19), for what a page asks for and what its service worker does (T1.4). */
    @Test
    fun eachSiteBlocksWhatItsOwnSettingsSay() {
        fun fetched(key: String, url: String) = runAsync(key, "const r = await fetch('$url', { cache: 'no-store' }); window.__r = r.status + ' ' + r.statusText;")
        fun fetchedByWorker(key: String, url: String) = runAsync(key, WORKER_FETCH.replace("URL", url))
        awaitUntil("mail's filter") { fetched(mail, "/banner.js") == "403 Blocked" }
        assertEquals("200 OK", fetched(mail, "/other.js"))
        assertEquals("chat blocks nothing", "200 OK", fetched(chat, "/banner.js"))
        assertEquals("403 Blocked", fetchedByWorker(mail, "/banner.js"))
        assertEquals("chat's service worker blocks nothing", "200 OK", fetchedByWorker(chat, "/banner.js"))
    }

    /** T6.20: a window a page opens is an ad by its own site's settings, not the other's. */
    @Test
    fun anAdWindowOpensOnlyWhereTheSiteAllowsIt() {
        val open = "const opened = window.open('/adwindow'); await new Promise(done => setTimeout(done, 1500)); window.__r = String(!opened || opened.closed);"
        awaitUntil("mail to close it") { runAsync(mail, open) == "true" }
        assertEquals("chat's window was closed", "false", runAsync(chat, open))
    }

    /** The home network (T1.4): what the app keeps chat from, and mail not. */
    @Test
    fun aSiteKeptFromTheHomeNetworkAsksNothingThere() {
        fun ask(url: String) = "window.__r = await fetch('$url', { cache: 'no-store', mode: 'no-cors' }).then(r => r.type, () => 'failed');"
        fun asked(key: String, script: String) = pages.askedFor("/x") { runAsync(key, script) }
        assertEquals("mail may reach it", 1, asked(mail, ask("${pages.home}/x")))
        assertEquals("chat reached a device it may not", 0, asked(chat, ask("${pages.home}/x")))

        val byWorker = WORKER_FETCH.replace("URL", "${pages.home}/x")
        assertEquals("mail's service worker may reach it", 1, asked(mail, byWorker))
        assertEquals("chat's service worker reached it", 0, asked(chat, byWorker))

        // Not a promise but what WebView allows: it doesn't show the app where a redirect leads. If this ever fails, T1.4 can promise more.
        assertEquals("a redirect gets there", 1, asked(chat, ask("/go")))

        // Last, as the page is gone after it. WebView asks nobody before it opens a page with a form's POST.
        fun send(key: String) = pages.askedFor("/x") {
            bringToFront(key)
            js(key, "window.__old = 1; const f = document.createElement('form'); f.method = 'post'; f.action = '${pages.home}/x'; document.body.append(f); f.submit(); 0")
            awaitUntil("$key's form to be sent") { js(key, "window.__old === undefined && document.readyState === 'complete'") == "true" }
        }
        assertEquals("mail's form may go there", 1, send(mail))
        assertEquals("chat's form went there", 0, send(chat))
        awaitUntil("chat to be back at the page it had") { js(chat, "document.title") == "test" }
        assertTrue("nothing says why", awaitText(context.getString(R.string.site_local_network_refused)))
    }

    /** T1.4: a link to the home network leaves the page where it is, and says that it can't open. */
    @Test
    fun aLinkToTheHomeNetworkSaysThatItCantOpen() {
        bringToFront(chat)
        js(chat, "window.__old = 1; const a = document.createElement('a'); a.href = '${pages.home}/x'; document.body.append(a); a.click(); 0")
        assertTrue("nothing says why", awaitText(context.getString(R.string.site_local_network_refused)))
        assertEquals("the page is gone", "1", js(chat, "window.__old"))
    }

    /** Files written for other apps (T6.4, T6.17) are in a folder of the site's own, which goes with everything else it left. */
    @Test
    fun whatARemovedSiteLeftIsGoneAndTheOthersStays() {
        for (key in listOf(mail, chat)) {
            File(TestSites.sessions.getValue(key).cacheFolder("camera").apply { mkdirs() }, "photo.jpg").writeText("photo")
            TestSites.sessions.getValue(key).channel("site", "Site", NotificationManager.IMPORTANCE_DEFAULT)
        }
        assertNotEquals(TestSites.sessions.getValue(mail).cacheFolder("camera"), TestSites.sessions.getValue(chat).cacheFolder("camera"))
        var removed = true
        instrumentation.runOnMainSync { removed = SiteData.remove(context, mail) }
        // WebView lets go of a profile only as its process ends; SitesProcessTest in Shrimpl sees it go then.
        assertEquals("a profile in use was deleted", false, removed)
        assertEquals("mail's files stay", false, TestSites.sessions.getValue(mail).cacheFolder("camera").exists())
        assertEquals("mail's channels stay", null, notifications.getNotificationChannelGroup(mail))
        assertTrue("chat's file is gone", File(TestSites.sessions.getValue(chat).cacheFolder("camera"), "photo.jpg").exists())
        assertNotEquals("chat's channels are gone", null, notifications.getNotificationChannelGroup(chat))
        instrumentation.runOnMainSync { removed = SiteData.remove(context, "never$run") }
        assertTrue("a site that never opened has nothing to wait for", removed)
    }

    /** A window whose site is gone, such as one Android brings back, closes without a word (T1.4). */
    @Test
    fun aWindowOfASiteThatIsGoneCloses() {
        val intent = TestSites.sessions.getValue(chat).host.windowIntent(another = true)
        TestSites.sessions.remove(chat)
        val before = windows().size
        instrumentation.runOnMainSync { windows().first { TestSiteActivity.key(it) == chat }.finishAndRemoveTask() }
        awaitUntil("the window to close") { windows().size == before - 1 }
        val opened = CountDownLatch(1)
        val monitor = ActivityLifecycleCallback { activity, stage -> if (stage == Stage.DESTROYED && activity is TestSiteActivity) opened.countDown() }
        instrumentation.runOnMainSync { ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(monitor) }
        context.startActivity(intent)
        assertTrue("it stays open", opened.await(20, TimeUnit.SECONDS))
        instrumentation.runOnMainSync { ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(monitor) }
        assertEquals(before - 1, windows().size)
    }

    /** T1.4: another name or address, which no open window can take, opens the site's window again; the other's stays. */
    @Test
    fun aSiteWithAnotherAddressOpensAgainThere() {
        js(chat, "window.__old = 1; 0")
        val session = TestSites.sessions.getValue(mail)
        (session.host as TestSite).changed = session.profile.copy(name = "Post", startUrl = "${pages.address}/other")
        bringToFront(chat)
        bringToFront(mail)
        awaitUntil("mail at its new address") { js(mail, "location.pathname") == "/other" }
        assertEquals("Post", session.profile.name)
        assertEquals("chat's page is another", "1", js(chat, "window.__old"))
    }

    /** T6.7: a window whose page's process ends shows its start page, wherever it was opened, and the site beside it still works. */
    @Test
    fun aWindowThatLostItsPagesProcessComesBack() {
        reopen(mail, at = "${pages.address}/there")
        awaitUntil("the page it was opened at") { js(mail, "location.pathname") == "/there" }
        js(mail, "window.__old = 1; 0")
        onWebView(mail) { it.loadUrl("chrome://crash") }
        awaitUntil("mail's page again") { js(mail, "window.__old === undefined && document.title === 'test'") == "true" }
        assertEquals("the page that ended it opened again", "/", js(mail, "location.pathname"))
        bringToFront(chat)
        awaitUntil("chat's page") { js(chat, "document.title") == "test" }
        assertEquals("a window is missing", 2, windows().size)
    }

    /** What the user sets in one site's window (T6.1) stays that site's, also in its next window. */
    @Test
    fun aSettingChangedInOneSiteStaysThere() {
        bringToFront(mail)
        // Android gives a window the keyboard a little after it is in front, and drops a key press in between.
        awaitUntil("mail's window to have the keyboard") { window(mail)?.hasWindowFocus() == true }
        val before = SessionPrefs(context, mail).load()
        val plus = { action: Int -> KeyEvent(0, 0, action, KeyEvent.KEYCODE_EQUALS, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON) }
        instrumentation.sendKeySync(plus(KeyEvent.ACTION_DOWN))
        instrumentation.sendKeySync(plus(KeyEvent.ACTION_UP))
        awaitUntil("mail's zoom to change") { SessionPrefs(context, mail).load() != before }
        assertEquals("chat's zoom changed too", null, SessionPrefs(context, chat).load())
    }

    /** What an app adds to a window (T1.4): the title bar's content, and the address it had, to open there again. */
    @Test
    fun theAppFillsTheTitleBarAndKeepsTheAddress() {
        val bar = checkNotNull(window(mail)?.bar) { "the title bar's content wasn't asked for" }
        assertTrue("it isn't in the window", bar.isAttachedToWindow)

        bringToFront(mail)
        js(mail, "history.pushState(null, '', '/there'); 0")
        awaitUntil("the app to hear of it") { window(mail)?.addresses?.lastOrNull() == "${pages.address}/there" }

        reopen(mail, at = "${pages.address}/there")
        awaitUntil("the page it had") { js(mail, "location.pathname") == "/there" }
        reopen(mail, at = "https://elsewhere.example.net/")
        awaitUntil("the start page in place of another site's") { js(mail, "location.href") == "${pages.address}/" }
    }

    private fun reopen(key: String, at: String) {
        instrumentation.runOnMainSync { windows().first { TestSiteActivity.key(it) == key }.finishAndRemoveTask() }
        awaitUntil("the window of $key to close") { window(key) == null }
        TestSiteActivity.opensAt[key] = at
        bringToFront(key)
    }

    /** T8.3: one window's sleep pauses its page alone, and a window that wakes gets its timers back. */
    @Test
    fun aSleepingWindowLeavesTheOthersTimersRunning() {
        val tick = "await new Promise(done => setTimeout(done, 100)); window.__r = 'ticked';"
        signal(mail, WakeEvent.SLEEP)
        assertEquals("ticked", runAsync(chat, tick))
        signal(chat, WakeEvent.SLEEP)
        signal(mail, WakeEvent.WAKE)
        assertEquals("ticked", runAsync(mail, tick))
    }

    /** T7.4: a page's notification is its site's own, also with a tag the other uses, and a tap brings back that site's window. */
    @Test
    fun aNotificationIsItsSitesAndItsTapOpensThatSite() {
        for (key in listOf(mail, chat)) {
            bringToFront(key)
            onWebView(key) { it.loadDataWithBaseURL("https://example.com", "<title>notifying</title>", "text/html", "utf-8", null) }
            awaitUntil("the page of $key that notifies") { js(key, "document.title + typeof window.AndroidNotify") == "notifyingobject" }
            js(key, "new Notification('Hello', { tag: 'same' }); 0")
        }
        fun of(key: String): StatusBarNotification? = notifications.activeNotifications.firstOrNull { it.tag == key }
        awaitUntil("both notifications") { of(mail) != null && of(chat) != null }
        assertEquals("one took the other's place", of(mail)?.id, of(chat)?.id)
        assertNotEquals(of(mail)?.notification?.channelId, of(chat)?.notification?.channelId)
        assertEquals("Mail", notifications.getNotificationChannelGroup(notifications.getNotificationChannel(of(mail)?.notification?.channelId).group).name)

        assertEquals("chat's window is in front", chat, inFront())
        requireNotNull(of(mail)?.notification?.contentIntent).send()
        awaitUntil("mail's window in front") { inFront() == mail }
        assertEquals("the tap opened another window", 2, windows().size)
    }

    // ----- Driving two windows, which ActivityScenario can't -----

    private fun windows(): List<TestSiteActivity> {
        var found = emptyList<TestSiteActivity>()
        val look = {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            found = Stage.entries.filter { it != Stage.DESTROYED }.flatMap(monitor::getActivitiesInStage).filterIsInstance<TestSiteActivity>().distinct()
        }
        if (Thread.currentThread() == context.mainLooper.thread) look() else instrumentation.runOnMainSync(look)
        return found
    }

    private fun window(key: String): TestSiteActivity? = windows().firstOrNull { TestSiteActivity.key(it) == key }

    private fun inFront(): String? {
        var key: String? = null
        instrumentation.runOnMainSync {
            key = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<TestSiteActivity>().firstOrNull()?.let(TestSiteActivity::key)
        }
        return key
    }

    /** Opens the window of [key], or brings back the one there is: Android pauses the page of a window behind another. */
    private fun bringToFront(key: String) {
        if (inFront() == key) return
        context.startActivity(TestSites.sessions.getValue(key).host.windowIntent(another = false))
        awaitUntil("the window of $key in front") { inFront() == key }
    }

    private fun onWebView(key: String, use: (WebView) -> Unit) {
        val window = checkNotNull(window(key)) { "$key has no window" }
        instrumentation.runOnMainSync { use(checkNotNull(findWebView(window.window.decorView)) { "$key's window has no page" }) }
    }

    private fun findWebView(view: View): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findWebView(view.getChildAt(it)) }
        else -> null
    }

    /** Tells the window of [key] that its workspace sleeps or wakes, through reflection, as only the device's state does it in the app. */
    private fun signal(key: String, event: WakeEvent) {
        val window = checkNotNull(window(key))
        instrumentation.runOnMainSync {
            SiteActivity::class.java.getDeclaredMethod("onWakeEvent", WakeEvent::class.java).apply { isAccessible = true }.invoke(window, event)
        }
    }

    /** The value of [script] in the page of [key] as text, or null when WebView never answers. */
    private fun js(key: String, script: String): String? {
        val answered = CountDownLatch(1)
        var raw: String? = null
        onWebView(key) { view -> view.evaluateJavascript(script) { raw = it; answered.countDown() } }
        if (!answered.await(5, TimeUnit.SECONDS)) return null
        return JSONTokener(raw ?: "null").nextValue().takeIf { it != JSONObject.NULL }?.toString()
    }

    /** What the async [body] put in `window.__r` in the page of [key], or its error. */
    private fun runAsync(key: String, body: String): String {
        bringToFront(key)
        js(key, "window.__r = undefined; (async () => { try { $body } catch (e) { window.__r = 'error:' + e.name + ':' + e.message; } })(); 0")
        // Read without a timer of the page's: they are what one test stops.
        awaitUntil("$key's script to finish: $body") { js(key, "window.__r !== undefined") == "true" }
        return js(key, "window.__r").orEmpty()
    }

    /** Waits for [text] in the window in front. */
    private fun awaitText(text: String): Boolean {
        fun View.shows(): Boolean = this is TextView && isShown && this.text.toString() == text ||
            this is ViewGroup && (0 until childCount).any { getChildAt(it).shows() }
        awaitUntil("\"$text\"") {
            var found = false
            instrumentation.runOnMainSync { found = windows().any { it.window.decorView.shows() } }
            found
        }
        return true
    }

    private fun awaitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for $what")
            Thread.sleep(100)
        }
    }

    private companion object {
        const val SAVE = """
document.cookie = 'saved=1; max-age=3600';
localStorage.setItem('saved', '1');
await new Promise((done, failed) => {
  const open = indexedDB.open('saved', 1);
  open.onsuccess = () => { open.result.close(); done(); };
  open.onerror = failed;
});
await (await caches.open('saved')).put('/kept', new Response('kept'));
await navigator.serviceWorker.register('/sw.js');
await navigator.serviceWorker.ready;
window.__r = 'saved';
"""
        const val FIND = """
window.__r = 'cookie=' + (document.cookie.includes('saved=1') ? 1 : 0) + ' local=' + localStorage.length +
  ' database=' + (await indexedDB.databases()).length + ' cache=' + (await caches.keys()).length +
  ' worker=' + (await navigator.serviceWorker.getRegistrations()).length;
"""

        /** What a window the page opens at the same address finds, read from the opener, which only its own storage allows. */
        const val OPEN = """
const opened = window.open('/opened');
while (opened.location.pathname !== '/opened' || opened.document.readyState !== 'complete') await new Promise(done => setTimeout(done, 50));
window.__r = (opened.document.cookie.includes('saved=1') ? 'found=1 ' : '') + 'local=' + opened.localStorage.getItem('saved');
opened.close();
"""
        const val WORKER_FETCH = """
await navigator.serviceWorker.register('/sw.js');
await navigator.serviceWorker.ready;
if (!navigator.serviceWorker.controller) await new Promise(done => navigator.serviceWorker.addEventListener('controllerchange', done, { once: true }));
const said = new Promise(done => navigator.serviceWorker.addEventListener('message', e => done(e.data), { once: true }));
navigator.serviceWorker.controller.postMessage('URL');
window.__r = await said;
"""
    }
}
