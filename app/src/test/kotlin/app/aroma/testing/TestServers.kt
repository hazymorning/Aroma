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

internal fun testServer(answer: (RecordedRequest) -> MockResponse): MockWebServer =
    MockWebServer().apply {
        serverSocketFactory = SendingAtOnce
        dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
            }
        start()
    }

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
