package com.gecko.core.common.net

import java.net.InetAddress
import java.net.URI

/** Why a custom base URL can't be saved. */
enum class BaseUrlProblem {
    /** Not an absolute http(s) address with a host. */
    NotAUrl,

    /** Plain http:// to a host outside the user's own network — the key would cross the internet unencrypted. */
    InsecureRemoteHost,
}

/**
 * Where an API key may travel over plain http://.
 *
 * Self-hosted servers (Ollama, LM Studio, a llama.cpp box) usually speak only http:// on the local
 * network, and refusing them outright made custom base URLs useless for exactly the people who
 * need them. Anything that could be on the public internet still has to use https://.
 *
 * An address the user types is judged by its text alone ([isLocalNetworkHost]): resolving a name to
 * decide would itself leak it, and a public name can point at a private address anyway. A name can
 * also be local-looking and still lead to the internet, so the network client checks the address it
 * actually connected to as well ([isLocalNetworkAddress]).
 */
object EndpointPolicy {

    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
    private val NUMERIC_HOST = Regex("""\d+|0x[0-9a-f]*""")
    private val LOCAL_SUFFIXES = listOf(".localhost", ".local", ".lan", ".home.arpa", ".internal")

    fun isLocalNetworkHost(rawHost: String): Boolean {
        val host = rawHost.trim().removePrefix("[").removeSuffix("]").trimEnd('.').lowercase()
        if (host.isEmpty()) return false
        if (host == "localhost" || LOCAL_SUFFIXES.any(host::endsWith)) return true
        if (IPV4.matches(host) || ':' in host) return isLocalNetworkLiteral(host)
        // A single-label name ("nas", "gaming-pc") only resolves on the local network. A bare number
        // isn't a name: resolvers read 134744072 and 0x08080808 as the public address 8.8.8.8.
        return '.' !in host && !NUMERIC_HOST.matches(host)
    }

    /** Whether [rawHost] is itself a local IP address, rather than a name that has to be looked up. */
    fun isLocalNetworkLiteral(rawHost: String): Boolean {
        val host = rawHost.trim().removePrefix("[").removeSuffix("]")
        if (IPV4.matches(host)) return isPrivateIpv4(host)
        // A literal never triggers a DNS lookup; anything with a colon here can only be one.
        return ':' in host && runCatching { InetAddress.getByName(host) }.getOrNull()?.let(::isLocalNetworkAddress) == true
    }

    /** Whether an address that was looked up or connected to is on the user's own network. */
    fun isLocalNetworkAddress(address: InetAddress): Boolean {
        val bytes = address.address
        if (bytes.size == 4) return isPrivateIpv4(bytes.joinToString(".") { (it.toInt() and 0xFF).toString() })
        return address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress ||
            // Unique local addresses, fc00::/7 — IPv6's equivalent of 192.168.x.x.
            bytes.first().toInt() and 0xFE == 0xFC
    }

    /** The host of a custom base URL when it's on the user's own network, otherwise null. */
    fun localHostOf(rawUrl: String?): String? =
        rawUrl?.let { runCatching { URI(it.trim()).host }.getOrNull() }
            ?.removePrefix("[")?.removeSuffix("]")?.takeIf(::isLocalNetworkHost)

    /** Null when [rawUrl] is blank (meaning "use the default") or safe to use. */
    fun validateBaseUrl(rawUrl: String): BaseUrlProblem? {
        val url = rawUrl.trim()
        if (url.isEmpty()) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return BaseUrlProblem.NotAUrl
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return BaseUrlProblem.NotAUrl
        return when (uri.scheme?.lowercase()) {
            "https" -> null
            "http" -> if (isLocalNetworkHost(host)) null else BaseUrlProblem.InsecureRemoteHost
            else -> BaseUrlProblem.NotAUrl
        }
    }

    private fun isPrivateIpv4(host: String): Boolean {
        val parts = host.split('.')
        // Some resolvers read a leading zero as octal, so 010.0.0.1 can mean the public 8.0.0.1.
        if (parts.any { it.length > 1 && it.startsWith('0') }) return false
        val octets = parts.map { it.toInt() }
        if (octets.any { it > 255 }) return false
        val (a, b) = octets
        return a == 127 || a == 10 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 169 && b == 254) ||
            // Carrier-grade NAT range, which is also where Tailscale puts its devices.
            (a == 100 && b in 64..127)
    }
}
