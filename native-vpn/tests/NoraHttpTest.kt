package com.v2ray.ang.ui.main

import android.app.Activity
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.util.HttpUtil
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock

class NoraHttpTest {
    private val request = UrlContentRequest("https://example.org/sub", httpPort = 10808,
        proxyUsername = "test", proxyPassword = "test", requestHeaders = "{}", userAgent = "Nora")

    @Test fun neverResendAfterTheFirstResponseEvenOnAnEmptyOrUnreadableBody() {
        var calls = 0
        assertEquals("", NoraHttp.subscription(request) { _, received -> calls++; received(); "" })
        assertEquals(1, calls)
        assertThrows(IOException::class.java) {
            NoraHttp.subscription(request) { _, received ->
                calls++
                received()
                throw IOException("incomplete")
            }
        }
        assertEquals(2, calls)
    }

    @Test fun unavailableProxyMayFallBackOnceWithoutPassingProxyCredentials() {
        val calls = mutableListOf<UrlContentRequest>()
        val result = NoraHttp.subscription(request) { attempt, received ->
            calls.add(attempt)
            if (attempt.httpPort != 0) throw IOException("proxy unavailable")
            received()
            "ok"
        }
        assertEquals("ok", result)
        val direct = request.copy(httpPort = 0, proxyUsername = null, proxyPassword = null)
        assertEquals(listOf(request, direct), calls)
        calls.clear()
        assertThrows(IOException::class.java) {
            NoraHttp.subscription(direct) { attempt, _ -> calls.add(attempt); throw IOException() }
        }
        assertEquals(listOf(direct), calls)
    }

    @Test fun byteLimitRejectsRatherThanTruncatingAResponse() {
        "نورا".toResponseBody().use { assertEquals("نورا", NoraHttp.readBounded(it, 8)) }
        "نورا".toResponseBody().use {
            assertThrows(IOException::class.java) { NoraHttp.readBounded(it, 7) }
        }
    }

    @Test fun slowTrickleCannotHoldSubscriptionRefreshUntilEveryByteArrives() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val local = request.copy(url = "http://127.0.0.1:${server.localPort}/sub",
                timeout = 800, httpPort = 0, proxyUsername = null, proxyPassword = null)
            val started = System.nanoTime()
            val fetch = async(Dispatchers.IO) {
                runCatching { HttpUtil.getUrlContentWithUserAgent(local) }.exceptionOrNull()
            }
            server.accept().use { peer ->
                peer.soTimeout = 5_000
                val reader = peer.getInputStream().bufferedReader()
                while (!reader.readLine().isNullOrEmpty()) { /* drain request headers */ }
                peer.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n".toByteArray())
                val trickle = launch(Dispatchers.IO) {
                    repeat(100) {
                        try {
                            peer.getOutputStream().write(65)
                            peer.getOutputStream().flush()
                            kotlinx.coroutines.delay(80)
                        } catch (_: IOException) { return@launch }
                    }
                }
                try {
                    assertTrue(kotlinx.coroutines.withTimeout(3_500) { fetch.await() } is IOException)
                    assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 3_500)
                } finally {
                    peer.close()
                    trickle.cancelAndJoin()
                }
            }
        }
    }

    @Test fun leavingWhileAwaitingTheExitIpClosesTheActualSocket() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val url = "http://127.0.0.1:${server.localPort}/"
            val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build()
            val call = client.newCall(Request.Builder().url(url).build())
            val job = launch(start = CoroutineStart.UNDISPATCHED) { NoraHttp.exitBody(call) }
            server.accept().use { peer ->
                peer.soTimeout = 5_000
                val reader = peer.getInputStream().bufferedReader()
                while (!reader.readLine().isNullOrEmpty()) { /* drain request headers */ }
                job.cancelAndJoin()
                assertTrue(call.isCanceled())
                assertEquals(-1, reader.read())
            }
        }
    }

    @Test fun backgroundCancelsRedirectedSubscriptionAndInvalidatesItsVisit() = runBlocking<Unit> {
        val activity = mock<Activity>()
        NoraVisits.onActivityStarted(activity)
        try {
            val visit = NoraVisits.token()
            ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 5_000
                val local = request.copy(url = "http://127.0.0.1:${server.localPort}/start",
                    httpPort = 0, proxyUsername = null, proxyPassword = null)
                val headers = CountDownLatch(1)
                val fetch = async(Dispatchers.IO) {
                    runCatching {
                        NoraHttp.subscription(local) { attempt, received ->
                            HttpUtil.getUrlContentWithUserAgent(attempt, { headers.countDown() }, visit, received)
                        }
                    }.exceptionOrNull()
                }
                for (path in listOf("/start", "/final")) {
                    server.accept().use { peer ->
                        peer.soTimeout = 5_000
                        val reader = peer.getInputStream().bufferedReader()
                        assertTrue(reader.readLine().startsWith("GET $path "))
                        while (!reader.readLine().isNullOrEmpty()) { /* drain request headers */ }
                        if (path == "/start") {
                            peer.getOutputStream().write(
                                "HTTP/1.1 302 Found\r\nLocation: /final\r\nContent-Length: 0\r\n\r\n".toByteArray())
                        } else {
                            peer.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 50\r\n\r\n".toByteArray())
                            assertTrue(headers.await(5, TimeUnit.SECONDS))
                            NoraVisits.onActivityStopped(activity)
                            assertEquals(-1, reader.read())
                        }
                    }
                }
                assertTrue(fetch.await() is IOException)
            }
            NoraVisits.onActivityStarted(activity)
            assertThrows(CancellationException::class.java) { NoraVisits.checkToken(visit) }
        } finally {
            NoraVisits.onActivityStopped(activity)
        }
    }
}
