package com.gecko.core.network

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory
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

    private val public4 = InetAddress.getByName("203.0.113.7")
    private val public6 = InetAddress.getByName("2001:db8::7")
    private val private4 = InetAddress.getByName("192.168.1.20")

    /**
     * The app's own client, on a network where every name resolves to [addresses]. Whatever address
     * it picks, the connection really goes to [server], so anything sent shows up there.
     */
    private fun clientWhereNamesResolveTo(server: MockWebServer, addresses: List<InetAddress>, dialled: MutableList<InetAddress>) =
        OkHttpClientProvider.create(systemDns = object : Dns {
            override fun lookup(hostname: String) = addresses
        }).newBuilder().socketFactory(object : SocketFactory() {
            override fun createSocket() = object : Socket() {
                override fun connect(endpoint: SocketAddress, timeout: Int) {
                    dialled += (endpoint as InetSocketAddress).address
                    super.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), server.port), timeout)
                }
            }
            override fun createSocket(host: String, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: String, port: Int, from: InetAddress, fromPort: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress, port: Int, from: InetAddress, fromPort: Int) = throw UnsupportedOperationException()
        }).build()

    private fun request(url: String) = Request.Builder().url(url).header("x-api-key", "secret").build()

    @Test fun aLocalLookingNameThatLeadsToThePublicInternetSendsNothing() {
        for (name in listOf("nas", "ollama.local", "box.internal")) for (address in listOf(public4, public6)) {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("leaked"))
                val client = clientWhereNamesResolveTo(server, listOf(address), mutableListOf())
                try {
                    client.newCall(request("http://$name:11434/v1/models")).execute().close()
                    fail("Expected $name at $address to be refused")
                } catch (refused: InsecureEndpointException) {
                    assertEquals(name, refused.host)
                }
                assertEquals(0, server.requestCount)
            }
        }
    }

    @Test fun aLocalNameWithAPublicIpv6AddressTooIsReachedPrivately() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            val dialled = mutableListOf<InetAddress>()
            val client = clientWhereNamesResolveTo(server, listOf(public6, private4), dialled)
            assertEquals("ok", client.newCall(request("http://nas:11434/v1/models")).execute().body?.string())
            assertEquals(listOf(private4), dialled)
        }
    }

    @Test fun aProxyIsNotTrustedToKeepANameOnTheLocalNetwork() {
        MockWebServer().use { proxy ->
            repeat(2) { proxy.enqueue(MockResponse().setBody("proxied")) }
            val client = OkHttpClientProvider.create().newBuilder().proxy(proxy.toProxyAddress()).build()
            try {
                client.newCall(request("http://nas:11434/v1/models")).execute().close()
                fail("Expected the proxied name to be refused")
            } catch (refused: InsecureEndpointException) {
                assertEquals("nas", refused.host)
            }
            assertEquals(0, proxy.requestCount)
            assertEquals("proxied", client.newCall(request("http://192.168.1.20:11434/v1/models")).execute().body?.string())
        }
    }
}
