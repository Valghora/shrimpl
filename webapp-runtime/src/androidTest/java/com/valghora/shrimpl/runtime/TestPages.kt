package com.valghora.shrimpl.runtime

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * A web server on the device at `http://localhost`, which browsers trust as they do HTTPS: service workers and the HTTP
 * cache need a real one (docs/TESTING.md). It answers:
 *
 * - `/` with a page, and `/sw.js` with a service worker that fetches what the page asks it to;
 * - `/counted` with how often it was asked, which may be cached;
 * - `/go` by sending the browser on to `/x` at [home];
 * - everything else with "here".
 */
class TestPages : Closeable {
    // By number, as Android's own loopback address is ::1 alone, and a test also asks for 127.0.0.1.
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val counted = AtomicInteger()
    private val asked = ConcurrentLinkedQueue<String>()

    val address = "http://localhost:${socket.localPort}"

    /** The same server under another name: a device on the home network to a page at [address]. */
    val home = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            try {
                while (true) socket.accept().let { thread(isDaemon = true) { answer(it) } }
            } catch (_: SocketException) {
                // Closed: the test is over.
            }
        }
    }

    private fun answer(client: Socket) = client.use {
        val lines = it.getInputStream().bufferedReader()
        val path = lines.readLine()?.split(' ')?.getOrNull(1) ?: return@use
        // The headers end with an empty line; none of them matters here.
        lines.lineSequence().takeWhile(String::isNotEmpty).forEach { _ -> }
        asked += path
        val (type, body) = when (path) {
            "/" -> "text/html" to "<!doctype html><title>test</title><p>test page</p>"
            "/sw.js" -> "text/javascript" to WORKER
            "/counted" -> "text/plain" to "${counted.incrementAndGet()}"
            else -> "text/plain" to "here"
        }
        val status = if (path == "/go") "302 Found\r\nLocation: $home/x" else "200 OK"
        val cache = if (path == "/counted") "max-age=3600" else "no-store"
        it.getOutputStream().write(
            "HTTP/1.1 $status\r\nContent-Type: $type\r\nCache-Control: $cache\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray(),
        )
    }

    /** How often [path] was asked for while [act] ran. */
    fun askedFor(path: String, act: () -> Unit): Int {
        asked.clear()
        act()
        return asked.count { it == path }
    }

    override fun close() = socket.close()

    private companion object {
        const val WORKER = """
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('message', e => e.waitUntil(fetch(e.data, { cache: 'no-store' })
  .then(r => e.source.postMessage(r.status + ' ' + r.statusText), () => e.source.postMessage('failed'))));
"""
    }
}
