package com.gecko.core.provider.api

import com.gecko.core.model.provider.ProviderId
import com.gecko.core.provider.anthropic.AnthropicProvider
import com.gecko.core.provider.google.GoogleGeminiProvider
import com.gecko.core.provider.openai.OpenAiProvider
import com.gecko.core.provider.openrouter.OpenRouterProvider
import java.net.URI
import okhttp3.OkHttpClient

/**
 * Builds a fresh [AiProvider] instance for a given provider + API key. Providers are cheap
 * to construct, so callers should create a new one whenever the key/config might have
 * changed rather than caching instances long-term.
 */
class ProviderFactory(private val httpClient: OkHttpClient) {

    fun create(providerId: ProviderId, apiKey: String, baseUrlOverride: String? = null): AiProvider {
        val provider = createDirect(providerId, apiKey, baseUrlOverride)
        val host = baseUrlOverride.normalized()?.let { runCatching { URI(it).host }.getOrNull() }
            ?.removePrefix("[")?.removeSuffix("]")?.takeIf { it.isNotBlank() }
        return if (host != null) CustomEndpointProvider(provider, host) else provider
    }

    private fun createDirect(providerId: ProviderId, apiKey: String, baseUrlOverride: String?): AiProvider = when (providerId) {
        ProviderId.OPENAI -> OpenAiProvider(
            apiKey = apiKey,
            baseUrl = baseUrlOverride.normalized() ?: OpenAiProvider.DEFAULT_BASE_URL,
            httpClient = httpClient,
        )
        ProviderId.ANTHROPIC -> AnthropicProvider(
            apiKey = apiKey,
            baseUrl = baseUrlOverride.normalized() ?: AnthropicProvider.DEFAULT_BASE_URL,
            httpClient = httpClient,
        )
        ProviderId.GOOGLE -> GoogleGeminiProvider(
            apiKey = apiKey,
            baseUrl = baseUrlOverride.normalized() ?: GoogleGeminiProvider.DEFAULT_BASE_URL,
            httpClient = httpClient,
        )
        ProviderId.OPENROUTER -> OpenRouterProvider(
            apiKey = apiKey,
            baseUrl = baseUrlOverride.normalized() ?: OpenRouterProvider.DEFAULT_BASE_URL,
            httpClient = httpClient,
        )
    }

    private fun String?.normalized(): String? = this?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
}
