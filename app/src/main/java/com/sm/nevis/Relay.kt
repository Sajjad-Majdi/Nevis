package com.sm.nevis

import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * The Cloudflare relay the speech model comes through (`myproxy`: `<address>/<host>/<path>`). RELAY_SECRET is this app's
 * own token.
 *
 * Iranian DNS does not resolve *.workers.dev, but Cloudflare's edge still serves the relay on its own IPs as long as
 * the TLS name is right. So when the name will not resolve, the connection goes to an edge IP with the relay's name in
 * the TLS handshake (SNI), the Host header and the certificate check. The IP that worked is kept for the session.
 */
object Relay {
    val base = BuildConfig.RELAY_URL.trimEnd('/')
    private val host = base.substringAfter("://").substringBefore('/')
    private val origin = "https://$host"

    /** Cloudflare edge IPs that answered for the relay from Iran (2026-10-07), then wider anycast ranges. */
    private val EDGE = listOf("104.21.48.230", "172.67.188.85", "104.16.1.1", "104.17.2.2", "104.18.3.3",
        "104.19.4.4", "104.24.5.5", "188.114.96.9", "190.93.244.11")

    @Volatile private var pinned: String? = null

    fun owns(url: String) = base.isNotEmpty() && url.startsWith("$origin/")

    /**
     * A connected request to [url] on the relay with the secret set; [setup] adds the rest (method, Range, timeouts).
     * Tries plain DNS first, then the edge IPs, and returns the first that connects.
     */
    fun open(url: String, stop: () -> Boolean, setup: (HttpURLConnection) -> Unit): HttpURLConnection {
        val path = url.removePrefix(origin)
        if (pinned == null && resolves()) {
            // A filter may answer the name with an address of its own: then the edge IPs get their turn.
            val c = (URL(url).openConnection() as HttpURLConnection).also { prep(it, setup) }
            try { c.connect(); return c } catch (_: IOException) { c.disconnect() }
        }
        var last: IOException? = null
        for (ip in listOfNotNull(pinned) + EDGE.filter { it != pinned }) {
            if (stop()) throw IOException("stopped")
            val c = viaIp(ip, path).also { prep(it, setup) }
            try {
                c.connect()
                pinned = ip
                return c
            } catch (e: IOException) { last = e; c.disconnect() }
        }
        throw last ?: IOException("relay unreachable")
    }

    private fun resolves() = runCatching { InetAddress.getAllByName(host).isNotEmpty() }.getOrDefault(false)

    private fun prep(c: HttpURLConnection, setup: (HttpURLConnection) -> Unit) {
        c.setRequestProperty("x-proxy-token", BuildConfig.RELAY_SECRET)
        setup(c)
    }

    private fun viaIp(ip: String, path: String): HttpURLConnection =
        (URL("https://$ip$path").openConnection() as HttpsURLConnection).apply {
            sslSocketFactory = Sni(host)
            hostnameVerifier = javax.net.ssl.HostnameVerifier { _, session -> HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session) }
            setRequestProperty("Host", host)
            connectTimeout = 6_000
        }

    /** The default TLS sockets, with the relay's name put in the handshake instead of the IP. */
    private class Sni(private val name: String) : SSLSocketFactory() {
        private val d = HttpsURLConnection.getDefaultSSLSocketFactory()
        override fun getDefaultCipherSuites(): Array<String> = d.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = d.supportedCipherSuites
        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket = d.createSocket(s, name, port, autoClose)
        override fun createSocket(host: String, port: Int): Socket = d.createSocket(host, port)
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = d.createSocket(host, port, local, localPort)
        override fun createSocket(host: InetAddress, port: Int): Socket = d.createSocket(host, port)
        override fun createSocket(address: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = d.createSocket(address, port, local, localPort)
    }
}
