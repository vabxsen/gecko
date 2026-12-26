package com.gecko.domain.usecase

import javax.inject.Inject

import com.gecko.core.model.chat.ChatEvent
import com.gecko.core.model.chat.MessageRole
import com.gecko.core.model.provider.ProviderId
import com.gecko.domain.repository.ConversationRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import com.gecko.core.model.chat.ChatMessage
import com.gecko.core.model.chat.MessageStatus
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.withContext

/**
 * Asks for a new version of the most recent assistant reply.
 *
 * The old reply is only discarded once a new one has fully arrived. If the new one fails, comes
 * back empty, or is stopped halfway, it's the new one that goes and the old answer stays.
 */
class RegenerateResponseUseCase @Inject constructor(
    private val conversationRepository: ConversationRepository,
    private val sendChatMessageUseCase: SendChatMessageUseCase,
) {
    suspend operator fun invoke(
        conversationId: String,
        configId: String,
        providerId: ProviderId,
        modelId: String,
        streaming: Boolean,
    ): Flow<ChatEvent> {
        val messages = conversationRepository.observeMessages(conversationId).first()
        val previous = messages.lastOrNull { it.role == MessageRole.ASSISTANT }
        val history = messages.filterNot { it.id == previous?.id }
        val reply = flow {
            emitAll(sendChatMessageUseCase(conversationId, configId, providerId, modelId, history, streaming))
        }
        if (previous == null) return reply
        val existingIds = messages.map { it.id }.toSet()
        return reply.onCompletion {
            withContext(NonCancellable) { keepTheBetterReply(conversationId, previous, existingIds) }
        }
    }

    private suspend fun keepTheBetterReply(conversationId: String, previous: ChatMessage, existingIds: Set<String>) {
        val replacement = conversationRepository.observeMessages(conversationId).first()
            .lastOrNull { it.role == MessageRole.ASSISTANT && it.id !in existingIds } ?: return
        val succeeded = replacement.status == MessageStatus.COMPLETE && replacement.hasAnswer
        // An earlier failure with nothing in it isn't an answer worth protecting.
        val discarded = if (succeeded || !previous.hasAnswer) previous else replacement
        conversationRepository.deleteMessage(discarded.id)
    }

    private val ChatMessage.hasAnswer: Boolean get() = content.isNotBlank() || generatedImageBase64 != null
}
