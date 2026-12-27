package com.gecko.domain.usecase

import com.gecko.core.model.chat.ChatEvent
import com.gecko.core.model.chat.ChatMessage
import com.gecko.core.model.chat.FinishReason
import com.gecko.core.model.chat.MessageRole
import com.gecko.core.model.chat.MessageStatus
import com.gecko.core.model.provider.ProviderId
import com.gecko.domain.usecase.fakes.FakeChatCompletionRepository
import com.gecko.domain.usecase.fakes.FakeConversationRepository
import com.gecko.core.model.error.ErrorKind
import com.gecko.core.model.error.GeckoError
import java.time.Instant
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RegenerateResponseUseCaseTest {

    @Test
    fun removesLastAssistantMessageBeforeResending() = runTest {
        val conversationRepo = FakeConversationRepository()
        val conversation = conversationRepo.createConversation(ProviderId.OPENAI, "gpt-4o")
        val userMessage = ChatMessage(
            id = "u1",
            conversationId = conversation.id,
            role = MessageRole.USER,
            content = "Hi",
            createdAt = Instant.EPOCH,
            status = MessageStatus.COMPLETE,
        )
        val oldAssistantMessage = userMessage.copy(id = "a1", role = MessageRole.ASSISTANT, content = "Old reply", createdAt = Instant.EPOCH.plusSeconds(1))
        conversationRepo.saveMessage(userMessage)
        conversationRepo.saveMessage(oldAssistantMessage)

        val chatRepo = FakeChatCompletionRepository(
            flowBuilder = { flowOf(ChatEvent.Started(), ChatEvent.ContentDelta("New reply"), ChatEvent.Completed(FinishReason.STOP, null)) },
        )
        val useCase = RegenerateResponseUseCase(conversationRepo, SendChatMessageUseCase(conversationRepo, chatRepo))

        useCase(conversation.id, "config-1", ProviderId.OPENAI, "gpt-4o", streaming = true).collect { }

        val messages = conversationRepo.observeMessages(conversation.id).first()
        assertFalse(messages.any { it.id == "a1" })
        assertEquals("New reply", messages.single { it.role == MessageRole.ASSISTANT }.content)
        assertEquals(listOf(userMessage), chatRepo.lastRequest?.third)
    }

    private val question = ChatMessage("u1", "", MessageRole.USER, "Hi", Instant.EPOCH, MessageStatus.COMPLETE)
    private val oldAnswer = question.copy(id = "a1", role = MessageRole.ASSISTANT, content = "Old reply",
        createdAt = Instant.EPOCH.plusSeconds(1))

    /** Regenerates [old] against a provider that behaves like [reply]; returns what's left in the chat. */
    private suspend fun regenerate(old: ChatMessage, reply: Flow<ChatEvent>,
        run: suspend (Flow<ChatEvent>) -> Unit = { it.collect {} }): List<ChatMessage> {
        val repo = FakeConversationRepository()
        val chatId = repo.createConversation(ProviderId.OPENAI, "gpt-4o").id
        repo.saveMessage(question.copy(conversationId = chatId))
        repo.saveMessage(old.copy(conversationId = chatId))
        val useCase = RegenerateResponseUseCase(repo, SendChatMessageUseCase(repo, FakeChatCompletionRepository(flowBuilder = { reply })))
        run(useCase(chatId, "config-1", ProviderId.OPENAI, "gpt-4o", streaming = true))
        return repo.observeMessages(chatId).first()
    }

    @Test
    fun aFailedReplyLeavesTheOldAnswerInPlace() = runTest {
        val left = regenerate(oldAnswer, flowOf(ChatEvent.Started(), ChatEvent.ContentDelta("Half a"),
            ChatEvent.Error(GeckoError(ErrorKind.Offline))))
        assertEquals(listOf("Hi", "Old reply"), left.map { it.content })
    }

    @Test
    fun aCrashedReplyLeavesTheOldAnswerInPlace() = runTest {
        val left = regenerate(oldAnswer, flow { throw IllegalStateException("Broken") }) { flow ->
            assertTrue(runCatching { flow.collect {} }.exceptionOrNull() is IllegalStateException)
        }
        assertEquals(listOf("Hi", "Old reply"), left.map { it.content })
    }

    @Test
    fun aStoppedReplyLeavesTheOldAnswerInPlace() = runTest {
        val left = regenerate(oldAnswer, flow { emit(ChatEvent.ContentDelta("Half a")); awaitCancellation() }) { flow ->
            val job = launch { flow.collect {} }
            runCurrent()
            job.cancelAndJoin()
        }
        assertEquals(listOf("Hi", "Old reply"), left.map { it.content })
    }

    @Test
    fun anEmptyReplyLeavesTheOldAnswerInPlace() = runTest {
        val left = regenerate(oldAnswer, flowOf(ChatEvent.Started(), ChatEvent.Completed(FinishReason.STOP, null)))
        assertEquals(listOf("Hi", "Old reply"), left.map { it.content })
    }

    @Test
    fun retryingAFailedReplyDoesNotPileUpErrors() = runTest {
        val failed = oldAnswer.copy(content = "", status = MessageStatus.ERROR, errorKind = ErrorKind.RateLimited)
        val left = regenerate(failed, flowOf(ChatEvent.Error(GeckoError(ErrorKind.Offline))))
        assertEquals(listOf(null, ErrorKind.Offline), left.map { it.errorKind })
    }
}
