package com.gecko.core.network

import java.net.InetAddress
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class LocalCleartextOnlyInterceptorTest {
    private val client = OkHttpClient.Builder()
        .addInterceptor(OkHttpClientProvider.localCleartextOnlyInterceptor())
        .build()

    @Test fun plainHttpReachesALocalServer() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            val response = client.newCall(Request.Builder().url(server.url("/v1/models")).build()).execute()
            assertEquals("ok", response.body?.string())
        }
    }

    @Test fun aRedirectToPlainHttpOnAPublicHostIsNotFollowed() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(307)
                .setHeader("Location", "http://public.example.com:${server.port}/v1/models"))
            server.enqueue(MockResponse().setBody("leaked"))
            val real = OkHttpClientProvider.create().newBuilder()
                .dns(object : Dns {
                    override fun lookup(hostname: String) = listOf(InetAddress.getLoopbackAddress())
                }).build()
            try {
                real.newCall(Request.Builder().url("http://127.0.0.1:${server.port}/v1/models")
                    .header("x-api-key", "secret").build()).execute().close()
                fail("Expected the redirect to be refused")
            } catch (refused: InsecureEndpointException) {
                assertEquals("public.example.com", refused.host)
            }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun plainHttpToAPublicHostIsRefusedBeforeSending() {
        try {
            client.newCall(Request.Builder().url("http://api.example.com/v1/models").build()).execute()
            fail("Expected the request to be refused")
        } catch (refused: InsecureEndpointException) {
            assertEquals("api.example.com", refused.host)
        }
    }
}
