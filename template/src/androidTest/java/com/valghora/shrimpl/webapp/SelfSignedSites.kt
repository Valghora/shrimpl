package com.valghora.shrimpl.webapp

import android.util.Log
import android.webkit.WebView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.valghora.shrimpl.core.build.SigningKey
import com.valghora.shrimpl.core.build.SigningKeys
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import org.junit.Assume.assumeTrue

/**
 * Answers every https address WebView opens with one small page under [key]'s certificate, which no authority signed.
 * It is WebView's proxy, so neither the hosts nor a network need to exist.
 */
class SelfSignedSites : AutoCloseable {
    @Volatile var key: SigningKey = newKey()

    // By its number: Android's getLoopbackAddress() is the IPv6 one, which the proxy's address below isn't.
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    init {
        assumeTrue("this WebView takes no proxy", WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE))
        thread(name = "self-signed sites", isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                thread(isDaemon = true) {
                    // WebView hangs up on a certificate it turns down, so a failed handshake is expected here.
                    runCatching { socket.use(::answer) }.onFailure { Log.i(TAG, "Connection ended: $it") }
                }
            }
        }
        // WebView takes a proxy only once it has started, which its first instance does.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { WebView(instrumentation.targetContext).destroy() }
        val proxy = ProxyConfig.Builder().addProxyRule("http://127.0.0.1:${server.localPort}").build()
        change { done -> ProxyController.getInstance().setProxyOverride(proxy, Runnable::run, done) }
    }

    fun newCertificate() {
        key = newKey()
    }

    private fun answer(socket: Socket) {
        val request = readHead(socket)
        Log.i(TAG, "Asked for ${request.lineSequence().first()}")
        if (!request.startsWith("CONNECT ")) return
        socket.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".toByteArray())
        val password = CharArray(0)
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("site", key.privateKey, password, arrayOf(key.certificate))
        }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        val context = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
        (context.socketFactory.createSocket(socket, null, socket.port, true) as SSLSocket).use { secure ->
            secure.useClientMode = false
            readHead(secure)
            val page = "<!doctype html><title>site</title><p id=\"site\">self-signed</p>"
            secure.outputStream.write(
                "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${page.length}\r\nConnection: close\r\n\r\n$page".toByteArray(),
            )
        }
    }

    /** A request's first line and headers, up to the empty line that ends them. */
    private fun readHead(socket: Socket): String {
        val head = StringBuilder()
        val input = socket.getInputStream()
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next == -1) throw IOException("The connection ended")
            head.append(next.toChar())
        }
        return head.toString()
    }

    override fun close() {
        change { done -> ProxyController.getInstance().clearProxyOverride(Runnable::run, done) }
        server.close()
    }

    private fun change(set: (Runnable) -> Unit) {
        val latch = CountDownLatch(1)
        set(latch::countDown)
        check(latch.await(10, TimeUnit.SECONDS)) { "WebView didn't take the proxy" }
    }

    private companion object {
        const val TAG = "SelfSignedSites"

        fun newKey() = SigningKeys.generate()
    }
}
