package com.jsquared.zaudio.data.api

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** A throwaway server on 127.0.0.1 for one test. Routes are "METHOD /path". */
class LocalServer : AutoCloseable {
    data class Seen(
        val method: String,
        val path: String,
        val query: String?,
        val authorization: String?,
        val contentLength: String?,
        val body: String,
    )

    val seen = CopyOnWriteArrayList<Seen>()
    private val routes = ConcurrentHashMap<String, (HttpExchange) -> Unit>()
    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
    val baseUrl: String

    init {
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    fun on(method: String, path: String, status: Int = 200, body: String = "") {
        routes["$method $path"] = { exchange -> reply(exchange, status, body.toByteArray(Charsets.UTF_8)) }
    }

    fun onRoute(method: String, path: String, handler: (HttpExchange) -> Unit) {
        routes["$method $path"] = handler
    }

    fun reply(exchange: HttpExchange, status: Int, bytes: ByteArray) {
        exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
        if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
        exchange.close()
    }

    private fun handle(exchange: HttpExchange) {
        val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        val uri = exchange.requestURI
        seen += Seen(
            method = exchange.requestMethod,
            path = uri.path,
            query = uri.rawQuery,
            authorization = exchange.requestHeaders.getFirst("Authorization"),
            contentLength = exchange.requestHeaders.getFirst("Content-Length"),
            body = body,
        )
        val route = routes["${exchange.requestMethod} ${uri.path}"]
        if (route == null) {
            reply(exchange, 404, "Not Found".toByteArray(Charsets.UTF_8))
        } else {
            route(exchange)
        }
    }

    override fun close() {
        server.stop(0)
    }
}
