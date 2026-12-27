package com.gecko.core.provider.api

import com.gecko.core.common.net.EndpointPolicy
import com.gecko.core.model.chat.ChatEvent
import com.gecko.core.model.chat.ChatMessage
import com.gecko.core.model.error.ErrorKind
import com.gecko.core.model.error.GeckoError
import com.gecko.core.model.error.GeckoException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Names the custom server in connection failures. Without it, a self-hosted server that was
 * simply switched off came back as "No internet connection — couldn't reach OpenAI", which sent
 * people to check Wi-Fi that was fine, about a provider they weren't using.
 *
 * Every member is overridden on purpose: interface delegation would forward [probeChat]'s default
 * body to [delegate], whose `sendMessage` bypasses this wrapper.
 */
internal class CustomEndpointProvider(
    private val delegate: AiProvider,
    private val host: String,
) : AiProvider by delegate {

    private val isLocalNetwork = EndpointPolicy.isLocalNetworkHost(host)

    override suspend fun sendMessage(messages: List<ChatMessage>, model: String, stream: Boolean): Flow<ChatEvent> =
        delegate.sendMessage(messages, model, stream).map { event ->
            if (event is ChatEvent.Error) event.copy(error = event.error.forEndpoint()) else event
        }

    override suspend fun listModels() = delegate.listModels().forEndpoint()

    override suspend fun testConnection() = delegate.testConnection().forEndpoint()

    override suspend fun probeChat(model: String): ChatEvent.Error? =
        delegate.probeChat(model)?.let { it.copy(error = it.error.forEndpoint()) }

    private fun <T> Result<T>.forEndpoint(): Result<T> {
        val error = (exceptionOrNull() as? GeckoException)?.error ?: return this
        return Result.failure(GeckoException(error.forEndpoint()))
    }

    private fun GeckoError.forEndpoint(): GeckoError = when (kind) {
        // A server on the local network doesn't need the internet, so "offline" is the wrong story.
        ErrorKind.Offline -> if (isLocalNetwork) copy(kind = ErrorKind.ServerUnreachable, endpointHost = host)
            else copy(endpointHost = host)
        ErrorKind.ServerUnreachable, ErrorKind.InsecureEndpoint -> copy(endpointHost = host)
        else -> this
    }
}
