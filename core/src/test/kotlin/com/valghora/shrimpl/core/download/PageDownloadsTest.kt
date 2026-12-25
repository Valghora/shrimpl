package com.valghora.shrimpl.core.download

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Page-made downloads (docs/TEMPLATE_SPEC.md T6.15): file names and the chunked transfer. */
class PageDownloadsTest {

    private class Sink(val name: String, val type: String, private val failOn: String? = null) : PageFileSink {
        val bytes = ByteArrayOutputStream()
        var finished = false
        var abandoned = 0

        override fun write(bytes: ByteArray) {
            if (failOn == "write") throw IOException("disk full")
            this.bytes.write(bytes)
        }

        override fun finish() {
            if (failOn == "finish") throw IOException("can't publish")
            finished = true
        }

        override fun abandon() {
            abandoned++
        }
    }

    private val opened = mutableListOf<Sink>()

    private fun downloads(failOn: String? = null, refuse: Boolean = false) =
        PageDownloads { name, type -> if (refuse) null else Sink(name, type, failOn).also(opened::add) }

    private fun start(id: Int, name: String, type: String) = """{"t":"start","id":$id,"name":"$name","type":"$type"}"""
    private fun chunk(id: Int, bytes: ByteArray) = """{"t":"chunk","id":$id,"data":"${Base64.getEncoder().encodeToString(bytes)}"}"""
    private fun end(id: Int) = """{"t":"end","id":$id}"""

    /** A message from the page [downloads] are of in most tests. */
    private fun PageDownloads<Sink>.handle(message: String) = handle(message, "page")

    private fun failed(id: Int, name: String) = listOf(TransferEvent.Failed(id, name))

    @Test
    fun aFileArrivesInChunksAndIsSavedWhole() {
        val downloads = downloads()
        assertEquals(listOf(TransferEvent.Started(1, "drawing.png")), downloads.handle(start(1, "drawing.png", "image/png")))
        assertTrue(downloads.handle(chunk(1, byteArrayOf(1, 2, 3))).isEmpty())
        assertTrue(downloads.handle(chunk(1, byteArrayOf(4))).isEmpty())
        val saved = downloads.handle(end(1))
        val sink = opened.single()
        assertEquals(listOf(TransferEvent.Saved(1, "drawing.png", sink)), saved)
        assertEquals("image/png", sink.type)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), sink.bytes.toByteArray())
        assertTrue(sink.finished)
    }

    @Test
    fun transfersAreKeptApart() {
        val downloads = downloads()
        downloads.handle(start(1, "a.txt", "text/plain"))
        downloads.handle(start(2, "b.txt", "text/plain"))
        downloads.handle(chunk(2, byteArrayOf(2)))
        downloads.handle(chunk(1, byteArrayOf(1)))
        assertEquals(listOf(TransferEvent.Saved(2, "b.txt", opened[1])), downloads.handle(end(2)))
        assertArrayEquals(byteArrayOf(1), opened[0].bytes.toByteArray())
    }

    /** A page that is reloaded or closed sends no more, not even that its file failed. */
    @Test
    fun aPageThatGoesEndsItsTransfersAndNoOthers() {
        val downloads = downloads()
        downloads.handle(start(1, "a.txt", "text/plain"), "page")
        downloads.handle(start(2, "b.txt", "text/plain"), "popup")
        downloads.handle(start(3, "c.txt", "text/plain"), "page")
        assertEquals(failed(1, "a.txt") + failed(3, "c.txt"), downloads.pageGone("page"))
        assertEquals(listOf(1, 0, 1), opened.map { it.abandoned })
        assertTrue("they went twice", downloads.pageGone("page").isEmpty())
        assertTrue("a late part counts", downloads.handle(chunk(1, byteArrayOf(1)), "page").isEmpty())
        assertEquals(listOf(TransferEvent.Saved(2, "b.txt", opened[1])), downloads.handle(end(2), "popup"))
    }

    @Test
    fun aNamelessUntypedFileGetsAFallbackNameAndType() {
        val downloads = downloads()
        downloads.handle("""{"t":"start","id":1}""")
        assertEquals("download", opened.single().name)
        assertEquals("application/octet-stream", opened.single().type)
    }

    @Test
    fun thePageReportingAnErrorAbandonsTheFile() {
        val downloads = downloads()
        downloads.handle(start(1, "a.png", "image/png"))
        assertEquals(failed(1, "a.png"), downloads.handle("""{"t":"error","id":1}"""))
        assertEquals(1, opened.single().abandoned)
        // An error before the file started (the page couldn't read it) still names it.
        assertEquals(failed(2, "b.svg"), downloads.handle("""{"t":"error","id":2,"name":"b","type":"image/svg+xml"}"""))
    }

    @Test
    fun aFailedWriteOrFinishAbandonsTheFile() {
        val writes = downloads(failOn = "write")
        writes.handle(start(1, "a.png", "image/png"))
        assertEquals(failed(1, "a.png"), writes.handle(chunk(1, byteArrayOf(1))))
        assertTrue(writes.handle(end(1)).isEmpty())
        val finishes = downloads(failOn = "finish")
        finishes.handle(start(1, "b.png", "image/png"))
        assertEquals(failed(1, "b.png"), finishes.handle(end(1)))
        assertEquals(listOf(1, 1), opened.map { it.abandoned })
    }

    @Test
    fun badDataAbandonsTheFile() {
        val downloads = downloads()
        downloads.handle(start(1, "a.png", "image/png"))
        assertEquals(failed(1, "a.png"), downloads.handle("""{"t":"chunk","id":1,"data":"%%%"}"""))
        assertEquals(1, opened.single().abandoned)
    }

    @Test
    fun aSinkThatCannotOpenFailsAtOnce() {
        assertEquals(failed(1, "a.png"), downloads(refuse = true).handle(start(1, "a.png", "image/png")))
    }

    /** Only a page that sends messages of its own does this. The file that never ends is said to have failed. */
    @Test
    fun aRestartedTransferAbandonsTheEarlierFile() {
        val downloads = downloads()
        downloads.handle(start(1, "a.png", "image/png"))
        assertEquals(failed(1, "a.png") + TransferEvent.Started(1, "b.png"), downloads.handle(start(1, "b.png", "image/png")))
        assertEquals(listOf(1, 0), opened.map { it.abandoned })
    }

    @Test
    fun malformedOrUnknownMessagesAreIgnored() {
        val downloads = downloads()
        listOf("not json", """{"t":"start"}""", """{"t":"pause","id":1}""", chunk(9, byteArrayOf(1)), end(9)).forEach {
            assertTrue(it, downloads.handle(it).isEmpty())
        }
        assertTrue(opened.isEmpty())
    }

    @Test
    fun namesAreMadeSafe() {
        assertEquals("drawing.png", PageDownloads.fileName("drawing.png", "image/png"))
        assertEquals("drawing.png", PageDownloads.fileName("drawing", "image/png"))
        assertEquals("report.csv", PageDownloads.fileName("report", "text/csv; charset=utf-8"))
        assertEquals("notes", PageDownloads.fileName("notes", "application/x-unknown"))
        assertEquals("evil.sh", PageDownloads.fileName("../../evil.sh", null))
        assertEquals("evil.sh", PageDownloads.fileName("C:\\temp\\evil.sh", null))
        assertEquals("a_b_c.txt", PageDownloads.fileName("a:b?c.txt", null))
        assertEquals("tab_.txt", PageDownloads.fileName("tab\t.txt", null))
        assertEquals("download.svg", PageDownloads.fileName("  ..  ", "image/svg+xml"))
        assertEquals("download", PageDownloads.fileName(null, null))
    }

    @Test
    fun longNamesKeepTheirExtension() {
        val long = PageDownloads.fileName("x".repeat(300) + ".excalidraw", null)
        assertEquals(120, long.length)
        assertTrue(long.endsWith(".excalidraw"))
        val bare = PageDownloads.fileName("y".repeat(300), null)
        assertEquals("y".repeat(120), bare)
        val short = PageDownloads.fileName("z".repeat(200) + ".png", null)
        assertEquals("z".repeat(116) + ".png", short)
    }
}
