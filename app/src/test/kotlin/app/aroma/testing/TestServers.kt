package app.aroma.testing

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import javax.net.ServerSocketFactory

/** A started server that answers every request with [answer]. */
internal fun testServer(answer: (RecordedRequest) -> MockResponse): MockWebServer =
    MockWebServer().apply {
        serverSocketFactory = SendingAtOnce
        dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
            }
        start()
    }

/** Base URL without the trailing slash, as a session stores it. */
internal val MockWebServer.address: String get() = url("/").toString().trimEnd('/')

internal fun json(body: String): MockResponse =
    MockResponse
        .Builder()
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

/** Server-sent events, as Mealie streams import progress. */
internal fun eventStream(body: String): MockResponse =
    MockResponse
        .Builder()
        .addHeader("Content-Type", "text/event-stream")
        .body(body)
        .build()

/**
 * Sets TCP_NODELAY: MockWebServer writes headers and body apart, so Nagle would hold each body for the
 * client's 40 ms delayed ACK on every request after a connection's first.
 */
internal object SendingAtOnce : ServerSocketFactory() {
    override fun createServerSocket(): ServerSocket =
        object : ServerSocket() {
            override fun accept(): Socket = super.accept().apply { tcpNoDelay = true }
        }

    override fun createServerSocket(port: Int): ServerSocket = createServerSocket(port, 0)

    override fun createServerSocket(port: Int, backlog: Int): ServerSocket = createServerSocket(port, backlog, null)

    override fun createServerSocket(port: Int, backlog: Int, address: InetAddress?): ServerSocket =
        createServerSocket().apply { bind(InetSocketAddress(address, port), backlog) }
}
