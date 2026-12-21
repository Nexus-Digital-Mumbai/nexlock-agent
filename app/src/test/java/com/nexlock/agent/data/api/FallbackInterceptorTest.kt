package com.nexlock.agent.data.api

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class FallbackInterceptorTest {
    /** Minimal HTTP server: answers every request with [code] and [body]. */
    private class Stub(code: Int, body: String) : AutoCloseable {
        private val socket = ServerSocket(0)
        val port = socket.localPort
        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val c = runCatching { socket.accept() }.getOrNull() ?: break
                    c.use {
                        val reader = it.getInputStream().bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        it.getOutputStream().write(
                            "HTTP/1.1 $code X\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()
                        )
                    }
                }
            }
        }
        override fun close() = socket.close()
    }

    private fun get(primaryPort: Int, fallback: Stub): String {
        val client = OkHttpClient.Builder()
            .addInterceptor(NetworkModule.fallbackInterceptor("http://127.0.0.1:${fallback.port}/".toHttpUrl()))
            .build()
        return client.newCall(Request.Builder().url("http://127.0.0.1:$primaryPort/api/v1/x").build())
            .execute().use { it.body!!.string() }
    }

    @Test fun primaryOk_noFallback() = Stub(200, "primary").use { p -> Stub(200, "fallback").use { f -> assertEquals("primary", get(p.port, f)) } }

    @Test fun primary502_usesFallback() = Stub(502, "bad gateway").use { p -> Stub(200, "fallback").use { f -> assertEquals("fallback", get(p.port, f)) } }

    @Test fun primaryDown_usesFallback() {
        val deadPort = ServerSocket(0).use { it.localPort }
        Stub(200, "fallback").use { f -> assertEquals("fallback", get(deadPort, f)) }
    }

    @Test fun primary401_noFallback() = Stub(401, "unauthorized").use { p -> Stub(200, "fallback").use { f -> assertEquals("unauthorized", get(p.port, f)) } }
}
