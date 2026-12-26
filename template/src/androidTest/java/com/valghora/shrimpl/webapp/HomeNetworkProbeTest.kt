package com.valghora.shrimpl.webapp

import android.content.pm.PackageManager
import android.net.http.SslError
import android.os.SystemClock
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What Android does when a web app without, then with, the local network permission connects to another
 * device. It measures and always fails, so its report shows every answer. The other device is the
 * emulator's host at 10.0.2.2, whose adb server (port 5037) accepts connections and speaks no TLS: a
 * connection that gets through ends in a TLS error, and a blocked one in a timeout or a refusal.
 */
@RunWith(AndroidJUnit4::class)
class HomeNetworkProbeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val report = StringBuilder()

    @Test
    fun measure() {
        note("addresses", ownAddresses().joinToString())
        round("before")
        device.executeShellCommand("pm grant ${context.packageName} $PERMISSION")
        SystemClock.sleep(2_000)
        round("granted")
        fail(report.toString())
    }

    private fun round(name: String) {
        note("$name: permission", if (context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED) "granted" else "not granted")
        note("$name: socket to host", connect(HOST, PORT))
        ServerSocket(0).use { server ->
            thread(isDaemon = true) { runCatching { while (true) server.accept().close() } }
            note("$name: socket to 127.0.0.1", connect("127.0.0.1", server.localPort))
            ownAddresses().forEach { note("$name: socket to own $it", connect(it, server.localPort)) }
            note("$name: page at 127.0.0.1", load("https://127.0.0.1:${server.localPort}/"))
        }
        note("$name: page at host", load("https://$HOST:$PORT/"))
        withProfile(WebApp.profile.copy(startUrl = "https://$HOST:$PORT/")) {
            ActivityScenario.launch(MainActivity::class.java).use {
                answerPermissionPrompt("^allow$", 5_000)
                SystemClock.sleep(20_000)
                device.executeShellCommand("mkdir -p $EVIDENCE")
                device.executeShellCommand("screencap -p $EVIDENCE/home-network-$name.png")
            }
        }
    }

    private fun note(what: String, answer: String) {
        report.append('\n').append(what).append(" = ").append(answer)
    }

    private fun timed(block: () -> String): String {
        val start = SystemClock.elapsedRealtime()
        val answer = block()
        return "$answer (${SystemClock.elapsedRealtime() - start} ms)"
    }

    private fun connect(host: String, port: Int) = timed {
        runCatching { Socket().use { it.connect(InetSocketAddress(host, port), 15_000) } }.fold({ "connected" }, { "$it; cause ${it.cause}" })
    }

    private fun load(url: String) = timed {
        val done = CountDownLatch(1)
        var answer = "nothing after $PAGE_LIMIT_S s"
        lateinit var web: WebView
        instrumentation.runOnMainSync {
            web = WebView(context)
            web.webViewClient = object : WebViewClient() {
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) = finish("${error.errorCode} ${error.description}")

                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel()
                    finish("certificate error")
                }

                private fun finish(text: String) {
                    if (done.count > 0) answer = text
                    done.countDown()
                }
            }
            web.loadUrl(url)
        }
        done.await(PAGE_LIMIT_S, TimeUnit.SECONDS)
        instrumentation.runOnMainSync { web.destroy() }
        answer
    }

    private fun ownAddresses() = NetworkInterface.getNetworkInterfaces().toList()
        .flatMap { it.inetAddresses.toList() }
        .filter { it is Inet4Address && !it.isLoopbackAddress }
        .mapNotNull { it.hostAddress }

    private companion object {
        const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        const val HOST = "10.0.2.2"
        const val PORT = 5037
        const val PAGE_LIMIT_S = 180L
        const val EVIDENCE = "/data/local/tmp/evidence"
    }
}
