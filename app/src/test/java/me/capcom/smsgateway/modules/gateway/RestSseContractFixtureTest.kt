package me.capcom.smsgateway.modules.gateway

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import me.capcom.smsgateway.extensions.configure
import me.capcom.smsgateway.modules.events.ExternalEventType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * JVM-only HTTP fixture. Never invokes the Android service, GatewayApi network
 * client, or the real backend. Exercises application DTO/Gson and OkHttp SSE
 * dependencies without changing production transport or provisioning.
 */
class RestSseContractFixtureTest {
    private val prefix = "/api/mobile/v1"
    private val fixtureAuthorization = "Bearer synthetic-test-only"
    private val gson = GsonBuilder().configure().create()
    private val requestCount = AtomicInteger()
    private val streamCount = AtomicInteger()
    private val queueStatus = AtomicInteger(200)
    private val streamMediaType = AtomicReference("text/event-stream")
    private val lastQuery = AtomicReference<String?>()
    private lateinit var server: HttpServer
    private lateinit var client: OkHttpClient
    private lateinit var base: String

    @Before
    fun startFixture() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        base = "http://127.0.0.1:" + server.address.port + prefix
        server.createContext("/") { exchange ->
            try {
                requestCount.incrementAndGet()
                if (exchange.requestMethod != "GET") {
                    reply(exchange, 405, "text/plain", "")
                } else if (exchange.requestHeaders.getFirst("Authorization") != fixtureAuthorization) {
                    reply(exchange, 401, "application/json", "{}")
                } else {
                    when (exchange.requestURI.path) {
                        "$prefix/message" -> {
                            lastQuery.set(exchange.requestURI.rawQuery)
                            val status = queueStatus.get()
                            if (status == 302) {
                                exchange.responseHeaders.set("Location", "$base/denied")
                            }
                            reply(exchange, status, "application/json",
                                if (status == 200) "[]" else "{}")
                        }
                        "$prefix/events" -> {
                            streamCount.incrementAndGet()
                            val payload = ":keepalive\n\n" +
                                "event: SettingsUpdated\ndata: {}\n\n"
                            reply(exchange, 200, streamMediaType.get(), payload)
                        }
                        else -> reply(exchange, 404, "text/plain", "")
                    }
                }
            } finally {
                exchange.close()
            }
        }
        server.start()
        client = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url
                if (url.scheme != "http" || url.host != "127.0.0.1" ||
                    url.port != server.address.port || request.method != "GET" ||
                    url.encodedPath !in setOf("$prefix/message", "$prefix/events")) {
                    throw IOException("Outside synthetic fixture")
                }
                chain.proceed(request)
            }
            .build()
    }

    @After
    fun stopFixture() {
        if (::client.isInitialized) {
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
        }
        if (::server.isInitialized) server.stop(0)
    }

    private fun reply(exchange: HttpExchange, status: Int, media: String, payload: String) {
        val bytes = payload.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", media)
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun request(path: String, authorization: String? = fixtureAuthorization): Request =
        Request.Builder().url(base + path).apply {
            authorization?.let { header("Authorization", it) }
        }.build()

    @Test
    fun emptyQueueDecodesWithApplicationGson() {
        val order = GatewayApi.ProcessingOrder.FIFO.toString()
        client.newCall(request("/message?order=$order")).execute().use { response ->
            assertEquals(200, response.code)
            val listType = object : TypeToken<List<GatewayApi.Message>>() {}.type
            val messages = gson.fromJson<List<GatewayApi.Message>>(
                requireNotNull(response.body).string(), listType
            )
            assertTrue(messages.isEmpty())
        }
        assertEquals("order=fifo", lastQuery.get())
        assertEquals(1, requestCount.get())
    }

    @Test
    fun missingAndIncorrectFixtureAuthorizationRejected() {
        for (authorization in listOf(null, "Bearer wrong-fixture")) {
            client.newCall(request("/message", authorization)).execute().use {
                assertEquals(401, it.code)
            }
        }
        assertEquals(2, requestCount.get())
    }

    @Test
    fun temporaryFailureIsVisibleWithoutAutomaticRequestRetry() {
        queueStatus.set(503)
        client.newCall(request("/message")).execute().use {
            assertEquals(503, it.code)
        }
        assertEquals(1, requestCount.get())
    }

    @Test
    fun redirectIsNotFollowed() {
        queueStatus.set(302)
        client.newCall(request("/message")).execute().use {
            assertEquals(302, it.code)
        }
        assertEquals(1, requestCount.get())
    }

    private data class StreamResult(
        val opened: Boolean,
        val events: List<Pair<String?, String>>,
        val failureStatus: Int?,
        val failed: Boolean,
        val closed: Boolean
    )

    private fun readStream(authorization: String? = fixtureAuthorization): StreamResult {
        val done = CountDownLatch(1)
        val events = mutableListOf<Pair<String?, String>>()
        var opened = false
        var failed = false
        var closed = false
        var failureStatus: Int? = null
        val source = EventSources.createFactory(client).newEventSource(
            request("/events", authorization),
            object : EventSourceListener() {
                override fun onOpen(eventSource: EventSource, response: Response) {
                    opened = true
                }

                override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                    events.add(type to data)
                }

                override fun onClosed(eventSource: EventSource) {
                    closed = true
                    done.countDown()
                }

                override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                    failed = true
                    failureStatus = response?.code
                    done.countDown()
                }
            }
        )
        try {
            assertTrue("Fixture stream did not terminate", done.await(6, TimeUnit.SECONDS))
            return StreamResult(opened, events.toList(), failureStatus, failed, closed)
        } finally {
            source.cancel()
        }
    }

    @Test
    fun sseKeepaliveIsIgnoredAndTypedEventDecoded() {
        val result = readStream()
        assertTrue(result.opened)
        assertTrue(result.closed)
        assertFalse(result.failed)
        assertEquals(listOf(ExternalEventType.SettingsUpdated.name to "{}"), result.events)
        assertEquals(1, streamCount.get())
    }

    @Test
    fun sseExplicitReconnectAfterEofCreatesNewStream() {
        val first = readStream()
        val second = readStream()
        assertTrue(first.closed && second.closed)
        assertFalse(first.failed || second.failed)
        assertEquals(first.events, second.events)
        assertEquals(1, second.events.size)
        assertEquals(2, streamCount.get())
    }

    @Test
    fun sseUnauthorizedFailsWithoutDispatchingEvents() {
        val result = readStream("Bearer wrong-fixture")
        assertTrue(result.failed)
        assertEquals(401, result.failureStatus)
        assertFalse(result.opened)
        assertTrue(result.events.isEmpty())
        assertEquals(0, streamCount.get())
    }

    @Test
    fun sseUnexpectedContentTypeFailsWithoutDispatchingEvents() {
        streamMediaType.set("application/json")
        val result = readStream()
        assertTrue(result.failed)
        assertFalse(result.opened)
        assertTrue(result.events.isEmpty())
    }
}
