package com.gecko.core.network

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

    @Test fun plainHttpToAPublicHostIsRefusedBeforeSending() {
        try {
            client.newCall(Request.Builder().url("http://api.example.com/v1/models").build()).execute()
            fail("Expected the request to be refused")
        } catch (refused: InsecureEndpointException) {
            assertEquals("api.example.com", refused.host)
        }
    }
}
