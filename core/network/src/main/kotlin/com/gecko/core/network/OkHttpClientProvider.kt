package com.gecko.core.network

import com.gecko.core.common.net.EndpointPolicy
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor

/**
 * Builds the shared OkHttp client used by every [com.gecko.core.provider.api.AiProvider].
 * [callTimeout] is disabled since streaming responses can legitimately stay open for a long
 * time and cancellation is the caller's responsibility (e.g. "stop generation"). [readTimeout]
 * is a *per-read* idle timeout, not a total-call cap — it resets on every byte received, so it
 * bounds "connection stalled with no data at all" without limiting how long a healthy stream
 * can run.
 */
object OkHttpClientProvider {

    fun create(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .addInterceptor(localCleartextOnlyInterceptor())
        // Again per hop: the interceptor above only sees the original address, not where a server
        // redirects to, and OkHttp keeps x-api-key headers and the message body across redirects.
        .addNetworkInterceptor(localCleartextOnlyInterceptor())
        .addInterceptor(redactingLoggingInterceptor())
        .build()

    /**
     * The platform allows cleartext so self-hosted servers on the user's network can work; this
     * is what keeps that from extending to the internet. It runs before the request is sent, so a
     * key aimed at a public http:// address never leaves the device.
     */
    internal fun localCleartextOnlyInterceptor() = Interceptor { chain ->
        val url = chain.request().url
        if (!url.isHttps && !EndpointPolicy.isLocalNetworkHost(url.host)) throw InsecureEndpointException(url.host)
        chain.proceed(chain.request())
    }

    private fun redactingLoggingInterceptor(): HttpLoggingInterceptor =
        HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
            redactHeader("Authorization")
            redactHeader("x-api-key")
            redactHeader("x-goog-api-key")
        }
}

/** A plain http:// request to a host outside the local network, refused before sending. */
class InsecureEndpointException(val host: String) :
    IOException("Refused to send a request to $host over plain http://")
