package com.gecko.core.data.repository

import com.gecko.core.database.entity.DraftEntity
import com.gecko.core.database.dao.DraftDao
import com.gecko.core.model.chat.DocumentAttachment
import com.gecko.core.model.chat.ChatDraft
import com.gecko.core.common.dispatchers.DispatcherProvider
import com.gecko.core.common.util.newId
import com.gecko.core.data.mapper.toDomain
import com.gecko.core.data.mapper.toEntity
import com.gecko.core.database.dao.ConversationDao
import com.gecko.core.database.dao.MessageDao
import com.gecko.core.model.chat.ChatMessage
import com.gecko.core.model.conversation.Conversation
import com.gecko.core.model.provider.ProviderId
import com.gecko.domain.repository.ConversationRepository
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class ConversationRepositoryImpl @Inject constructor(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val dispatchers: DispatcherProvider,
    private val draftDao: DraftDao,
) : ConversationRepository {
    private val draftMutex = Mutex()
    private val mutableDataRevision = MutableStateFlow(0L)
    override val dataRevision = mutableDataRevision.asStateFlow()

    override suspend fun getDraft(conversationId: String?): ChatDraft {
        val row = draftDao.get(conversationId.orEmpty()) ?: return ChatDraft()
        return ChatDraft(row.text, row.imageBase64,
            row.documentName?.let { name -> row.documentText?.let { text ->
                DocumentAttachment(name, text, row.documentPageCount)
            } })
    }

    override suspend fun saveDraft(conversationId: String?, draft: ChatDraft, revision: Long) = draftMutex.withLock {
        if (revision != dataRevision.value) return@withLock
        if (conversationId != null && conversationDao.getById(conversationId) == null) return@withLock
        if (draft.isEmpty) draftDao.delete(conversationId.orEmpty())
        else draftDao.save(DraftEntity(conversationId.orEmpty(), draft.text,
            draft.imageBase64, draft.document?.name, draft.document?.text, draft.document?.pageCount))
    }

    override fun observeConversations(): Flow<List<Conversation>> =
        conversationDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun searchConversations(query: String): Flow<List<Conversation>> =
        conversationDao.search(query.escapeLikeWildcards()).map { entities -> entities.map { it.toDomain() } }

    override suspend fun getConversation(id: String): Conversation? = withContext(dispatchers.io) {
        conversationDao.getById(id)?.toDomain()
    }

    override suspend fun createConversation(providerId: ProviderId?, modelId: String?): Conversation =
        withContext(dispatchers.io) {
            val now = Instant.now()
            val conversation = Conversation(
                id = newId(),
                title = "New chat",
                createdAt = now,
                updatedAt = now,
                pinned = false,
                providerId = providerId,
                modelId = modelId,
            )
            conversationDao.upsert(conversation.toEntity())
            conversation
        }

    override suspend fun renameConversation(id: String, title: String) = withContext(dispatchers.io) {
        conversationDao.rename(id, title, Instant.now().toEpochMilli())
    }

    override suspend fun setPinned(id: String, pinned: Boolean) = withContext(dispatchers.io) {
        conversationDao.setPinned(id, pinned, Instant.now().toEpochMilli())
    }

    override suspend fun touchConversation(id: String) = withContext(dispatchers.io) {
        conversationDao.touch(id, Instant.now().toEpochMilli())
    }

    override suspend fun deleteConversation(id: String) = withContext(dispatchers.io) {
        draftMutex.withLock {
            draftDao.delete(id)
            conversationDao.deleteById(id)
        }
    }

    override suspend fun deleteAllConversations() = withContext(dispatchers.io) {
        draftMutex.withLock {
            // Finish the wipe and notify editors together, even if the settings screen closes.
            withContext(NonCancellable) {
                draftDao.deleteAll()
                conversationDao.deleteAll()
                mutableDataRevision.value = mutableDataRevision.value + 1
            }
        }
    }

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        messageDao.observeMessages(conversationId).map { entities -> entities.map { it.toDomain() } }

    override suspend fun saveMessage(message: ChatMessage) = withContext(dispatchers.io) {
        messageDao.upsert(message.toEntity())
    }

    override suspend fun deleteMessage(id: String) = withContext(dispatchers.io) {
        messageDao.deleteById(id)
    }

    override suspend fun deleteMessagesAfter(conversationId: String, after: Instant) = withContext(dispatchers.io) {
        messageDao.deleteAfter(conversationId, after.toEpochMilli())
    }
}

/** Escapes SQL LIKE wildcards so a literal `%`/`_`/`\` in search text is matched literally
 * rather than as a wildcard — paired with `ConversationDao.search`'s `ESCAPE '\'` clause. */
private fun String.escapeLikeWildcards(): String =
    replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
