package com.gecko.domain.repository

import com.gecko.core.model.chat.ChatDraft
import com.gecko.core.model.chat.ChatMessage
import com.gecko.core.model.conversation.Conversation
import com.gecko.core.model.provider.ProviderId
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface ConversationRepository {
    /** Changes after a data wipe; stale editors must not write deleted drafts back. */
    val dataRevision: StateFlow<Long>
    suspend fun getDraft(conversationId: String?): ChatDraft
    suspend fun saveDraft(conversationId: String?, draft: ChatDraft, revision: Long = dataRevision.value)
    fun observeConversations(): Flow<List<Conversation>>
    fun searchConversations(query: String): Flow<List<Conversation>>
    suspend fun getConversation(id: String): Conversation?
    suspend fun createConversation(providerId: ProviderId?, modelId: String?): Conversation
    suspend fun renameConversation(id: String, title: String)
    suspend fun setPinned(id: String, pinned: Boolean)
    suspend fun touchConversation(id: String)
    suspend fun deleteConversation(id: String)
    suspend fun deleteAllConversations()

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>>
    suspend fun saveMessage(message: ChatMessage)
    suspend fun deleteMessage(id: String)
    suspend fun deleteMessagesAfter(conversationId: String, after: Instant)
}
