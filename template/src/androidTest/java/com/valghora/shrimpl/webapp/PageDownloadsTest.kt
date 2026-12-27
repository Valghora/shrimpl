package com.valghora.shrimpl.webapp

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import android.service.notification.StatusBarNotification
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.runtime.R
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Page-made downloads (docs/TEMPLATE_SPEC.md T6.15) in the real WebView: a `blob:` or `data:` link
 * the page clicks ends up as a finished file in Downloads, with the name and bytes the page made, and the
 * window in front says so.
 * Found by hand before: sites such as Excalidraw export this way.
 */
@RunWith(AndroidJUnit4::class)
class PageDownloadsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val resolver: ContentResolver get() = context.contentResolver
    private val created = mutableListOf<String>()

    /** Allowed before a window opens, which would otherwise start with Android's question over it (T7.5). */
    @Before
    fun allowNotifications() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        notifications.cancelAll()
    }

    @After
    fun removeDownloads() {
        notifications.cancelAll()
        created.forEach { resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${MediaStore.Downloads.DISPLAY_NAME} = ?", arrayOf(it)) }
    }

    /** The finished (not pending) Downloads entry called [name], once it exists. */
    private fun awaitDownload(name: String): Uri {
        created += name
        var found: Uri? = null
        awaitUntil("$name to appear in Downloads", 30_000) {
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.IS_PENDING),
                "${MediaStore.Downloads.DISPLAY_NAME} = ?",
                arrayOf(name),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && cursor.getInt(1) == 0) {
                    found = MediaStore.Downloads.EXTERNAL_CONTENT_URI.buildUpon().appendPath(cursor.getLong(0).toString()).build()
                }
            }
            found != null
        }
        return requireNotNull(found)
    }

    private fun read(uri: Uri): ByteArray = requireNotNull(resolver.openInputStream(uri)).use { it.readBytes() }

    private fun withPage(block: (PageDriver) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        PageDriver(scenario).also { it.loadTestPage() }.let(block)
    }

    /** The link is revoked right after the click, as sites do: the template must have taken the file by then. */
    @Test
    fun aBlobDownloadLandsInDownloads() = withPage { page ->
        val name = "shrimp-blob-${System.nanoTime()}.txt"
        page.runAsync(
            """
            const blob = new Blob(['hello from a blob'], { type: 'text/plain' });
            const a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = '$name';
            document.body.appendChild(a);
            a.click();
            URL.revokeObjectURL(a.href);
            window.__r = 'clicked';
            """,
        )
        assertEquals("hello from a blob", String(read(awaitDownload(name))))
        assertTrue("the window doesn't say so", awaitText(context.getString(R.string.site_download_saved, name)))
        assertTrue("no Open", awaitText(context.getString(R.string.site_action_open)))
        assertTrue("a notification says it too", notifications.activeNotifications.none { it.title == name })
    }

    /** With the window hidden, nothing on it would be seen, so a notification says that the file is there. */
    @Test
    fun aDownloadDoneInTheBackgroundIsANotification() = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        val page = PageDriver(scenario).also { it.loadTestPage() }
        val name = "shrimp-hidden-${System.nanoTime()}.txt"
        page.runAsync(
            """
            const a = document.createElement('a');
            a.href = URL.createObjectURL(new Blob(['made while hidden'], { type: 'text/plain' }));
            a.download = '$name';
            document.body.appendChild(a);
            window.__download = a;
            window.__r = 'ready';
            """,
        )
        scenario.moveToState(Lifecycle.State.CREATED)
        page.js("window.__download.click(); 0")
        assertEquals("made while hidden", String(read(awaitDownload(name))))
        awaitUntil("its notification", 15_000) { notifications.activeNotifications.any { it.title == name } }
        val posted = notifications.activeNotifications.first { it.title == name }.notification
        assertEquals(context.getString(R.string.site_notification_saved), posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    }

    /** Each file saved has its own notification, which opens it, also when the page gives two the same name. */
    @Test
    fun twoFilesOfOneNameAreTwoNotifications() = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        val page = PageDriver(scenario).also { it.loadTestPage() }
        val stem = "shrimp-twice-${System.nanoTime()}"
        page.runAsync(
            """
            window.__save = text => {
              const a = document.createElement('a');
              a.href = URL.createObjectURL(new Blob([text], { type: 'text/plain' }));
              a.download = '$stem.txt';
              document.body.appendChild(a);
              a.click();
            };
            window.__r = 'ready';
            """,
        )
        scenario.moveToState(Lifecycle.State.CREATED)
        page.js("window.__save('first'); 0")
        assertEquals("first", String(read(awaitDownload("$stem.txt"))))
        page.js("window.__save('second'); 0")
        assertEquals("second", String(read(awaitDownload("$stem (1).txt"))))
        awaitUntil("a notification for each", 15_000) { notifications.activeNotifications.count { it.title == "$stem.txt" } == 2 }
    }

    /** One file that arrives at once says nothing about another that is still on its way. */
    @Test
    fun aQuickDownloadLeavesTheMessageOfASlowOne() = withPage { page ->
        val slow = "shrimp-slow-${System.nanoTime()}.txt"
        val quick = "shrimp-quick-${System.nanoTime()}.txt"
        fun send(message: String) = "AndroidDownload.postMessage(JSON.stringify($message));"
        page.js(
            send("{ t: 'start', id: 901, name: '$slow', type: 'text/plain' }") +
                send("{ t: 'start', id: 902, name: '$quick', type: 'text/plain' }") + send("{ t: 'end', id: 902 }") + "0",
        )
        awaitDownload(quick)
        assertTrue("nothing says that the slow one is on its way", awaitText(context.getString(R.string.site_download_started, slow)))
        page.js(send("{ t: 'end', id: 901 }") + "0")
        awaitDownload(slow)
        assertTrue("nothing says that it arrived", awaitText(context.getString(R.string.site_download_saved, slow)))
    }

    /** What a page was still sending never arrives once it is gone, and it can't say so itself. */
    @Test
    fun aReloadEndsADownloadOnItsWay() = withPage { page ->
        val name = "shrimp-reloaded-${System.nanoTime()}.txt"
        page.js("AndroidDownload.postMessage(JSON.stringify({ t: 'start', id: 903, name: '$name', type: 'text/plain' })); 0")
        assertTrue("nothing says that it is on its way", awaitText(context.getString(R.string.site_download_started, name)))
        page.loadTestPage()
        assertTrue("nothing says that it failed", awaitText(context.getString(R.string.site_download_failed, name)))
    }

    @Test
    fun twoFailedFilesOfOneNameAreTwoNotifications() = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        val page = PageDriver(scenario).also { it.loadTestPage() }
        val name = "shrimp-failed-${System.nanoTime()}.txt"
        scenario.moveToState(Lifecycle.State.CREATED)
        for (id in 904..905) page.js("AndroidDownload.postMessage(JSON.stringify({ t: 'error', id: $id, name: '$name' })); 0")
        awaitUntil("a notification for each", 15_000) { notifications.activeNotifications.count { it.title == name } == 2 }
    }

    private val StatusBarNotification.title: String? get() = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    @Test
    fun aDataDownloadLandsInDownloads() = withPage { page ->
        val name = "shrimp-data-${System.nanoTime()}.csv"
        page.runAsync(
            """
            const a = document.createElement('a');
            a.href = 'data:text/csv;base64,' + btoa('a,b\n1,2\n');
            a.download = '$name';
            document.body.appendChild(a);
            a.click();
            window.__r = 'clicked';
            """,
        )
        assertEquals("a,b\n1,2\n", String(read(awaitDownload(name))))
    }

    /** More than one 512 KiB part: every byte arrives, in order. */
    @Test
    fun aLargeDownloadArrivesWhole() = withPage { page ->
        val name = "shrimp-large-${System.nanoTime()}.bin"
        val size = 3 * 1024 * 1024 + 123
        page.runAsync(
            """
            const bytes = new Uint8Array($size);
            for (let i = 0; i < bytes.length; i++) bytes[i] = i % 251;
            const a = document.createElement('a');
            a.href = URL.createObjectURL(new Blob([bytes], { type: 'application/octet-stream' }));
            a.download = '$name';
            document.body.appendChild(a);
            a.click();
            window.__r = 'clicked';
            """,
        )
        assertArrayEquals(ByteArray(size) { (it % 251).toByte() }, read(awaitDownload(name)))
    }

    /** A name with a path in it can't escape Downloads (T6.15): only its last part is used. */
    @Test
    fun aNameWithAPathIsMadeSafe() = withPage { page ->
        val name = "shrimp-safe-${System.nanoTime()}.txt"
        page.runAsync(
            """
            const a = document.createElement('a');
            a.href = URL.createObjectURL(new Blob(['x'], { type: 'text/plain' }));
            a.download = '../../evil/$name';
            document.body.appendChild(a);
            a.click();
            window.__r = 'clicked';
            """,
        )
        assertEquals("x", String(read(awaitDownload(name))))
    }
}
