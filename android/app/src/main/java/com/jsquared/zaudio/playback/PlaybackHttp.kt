package com.jsquared.zaudio.playback

import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/**
 * The one HTTP client for playback and artwork. It follows the active account: a server with
 * "trust all certificates" gets a client without host or certificate checks, and the client is
 * rebuilt when the account changes. Account headers go only to the account's own host: they are added
 * per hop, so a redirect to another host does not carry them along.
 */
internal object PlaybackHttp {
    private val lock = Any()
    private var builtFor: Pair<Boolean, String?>? = null
    private var built: OkHttpClient? = null

    fun client(): OkHttpClient = synchronized(lock) {
        val key = PlaybackSessionHeaders.trustAllCertificates to PlaybackSessionHeaders.host
        built?.takeIf { builtFor == key } ?: build(key.first).also {
            built = it
            builtFor = key
        }
    }

    private fun build(trustAll: Boolean): OkHttpClient {
        val builder = OkHttpClient.Builder().addNetworkInterceptor { chain ->
            val request = chain.request()
            val accountHost = PlaybackSessionHeaders.host
            if (accountHost != null && request.url.host == accountHost) {
                val requestBuilder = request.newBuilder()
                PlaybackSessionHeaders.headers.forEach { (key, value) -> requestBuilder.header(key, value) }
                chain.proceed(requestBuilder.build())
            } else {
                chain.proceed(request)
            }
        }
        if (trustAll) {
            val trustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf(trustManager), null)
            builder.sslSocketFactory(sslContext.socketFactory, trustManager)
            builder.hostnameVerifier { _, _ -> true }
        }
        return builder.build()
    }
}
