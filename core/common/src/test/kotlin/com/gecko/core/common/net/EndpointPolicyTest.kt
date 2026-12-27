package com.gecko.core.common.net

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointPolicyTest {
    @Test fun selfHostedAddressesCountAsLocal() {
        listOf("localhost", "127.0.0.1", "10.0.2.2", "192.168.1.20", "172.16.0.5", "172.31.255.1",
            "169.254.3.4", "100.101.102.103", "::1", "[fe80::1]", "fd12:3456::1", "nas", "ollama.local",
            "pc.lan", "box.home.arpa", "LOCALHOST.").forEach { assertTrue(it, EndpointPolicy.isLocalNetworkHost(it)) }
    }

    @Test fun publicAddressesDoNot() {
        listOf("api.openai.com", "8.8.8.8", "172.32.0.1", "100.128.0.1", "192.169.0.1", "2001:4860::8888",
            "999.1.1.1", "", "evil.local.example.com", "134744072", "0x08080808", "010.0.0.1").forEach { assertFalse(it, EndpointPolicy.isLocalNetworkHost(it)) }
    }

    @Test fun connectedAddressesAreJudgedByRange() {
        fun local(address: String) = EndpointPolicy.isLocalNetworkAddress(InetAddress.getByName(address))
        listOf("127.0.0.1", "10.0.2.2", "192.168.1.20", "172.16.0.5", "100.101.102.103", "::1", "fe80::1", "fd12:3456::1",
            "::ffff:192.168.1.20").forEach { assertTrue(it, local(it)) }
        listOf("8.8.8.8", "172.32.0.1", "203.0.113.7", "0.0.0.0", "2001:4860::8888", "::ffff:8.8.8.8").forEach { assertFalse(it, local(it)) }
    }

    @Test fun onlyAnIpAddressIsALiteral() {
        listOf("192.168.1.20", "::1", "[fd12::1]").forEach { assertTrue(it, EndpointPolicy.isLocalNetworkLiteral(it)) }
        listOf("nas", "localhost", "ollama.local", "8.8.8.8", "2001:4860::8888").forEach { assertFalse(it, EndpointPolicy.isLocalNetworkLiteral(it)) }
    }

    @Test fun plainHttpIsAcceptedOnlyForTheLocalNetwork() {
        assertNull(EndpointPolicy.validateBaseUrl(""))
        assertNull(EndpointPolicy.validateBaseUrl("https://api.example.com/v1"))
        assertNull(EndpointPolicy.validateBaseUrl(" http://192.168.1.20:11434/v1 "))
        assertNull(EndpointPolicy.validateBaseUrl("http://[::1]:1234/v1"))
        assertEquals(BaseUrlProblem.InsecureRemoteHost, EndpointPolicy.validateBaseUrl("http://api.example.com/v1"))
    }

    @Test fun localHostIsReadFromABaseUrl() {
        assertEquals("192.168.1.20", EndpointPolicy.localHostOf("http://192.168.1.20:11434/v1"))
        assertEquals("::1", EndpointPolicy.localHostOf("http://[::1]:1234/v1"))
        listOf(null, "", "not a url", "https://api.example.com/v1").forEach { assertNull(EndpointPolicy.localHostOf(it)) }
    }

    @Test fun incompleteAddressesAreRejected() {
        listOf("api.example.com/v1", "ftp://example.com", "https://", "http//x", "not a url").forEach {
            assertEquals(it, BaseUrlProblem.NotAUrl, EndpointPolicy.validateBaseUrl(it))
        }
    }
}
