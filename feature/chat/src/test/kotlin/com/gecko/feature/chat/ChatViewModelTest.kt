package com.gecko.feature.chat

import app.cash.turbine.test
import com.gecko.core.model.chat.ChatEvent
import com.gecko.core.model.chat.ChatMessage
import com.gecko.core.model.error.ErrorKind
import com.gecko.core.model.error.GeckoError
import com.gecko.core.model.chat.FinishReason
import com.gecko.core.model.chat.MessageRole
import com.gecko.core.model.chat.MessageStatus
import com.gecko.core.model.preferences.UserPreferences
import com.gecko.core.model.provider.ModelInfo
import com.gecko.core.model.provider.ProviderId
import com.gecko.core.testing.fake.FakeChatCompletionRepository
import com.gecko.core.testing.fake.FakeConversationRepository
import com.gecko.core.testing.fake.FakeProviderConfigRepository
import com.gecko.core.testing.fake.FakeUserPreferencesRepository
import com.gecko.core.testing.rule.MainDispatcherRule
import com.gecko.domain.usecase.EditAndResendMessageUseCase
import com.gecko.domain.usecase.ConnectProviderUseCase
import com.gecko.domain.usecase.RegenerateResponseUseCase
import com.gecko.domain.usecase.SendChatMessageUseCase
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    @Test fun cancellingBeforePersistenceKeepsTextAndDocumentDraft() = runTest {
        val conversations = FakeConversationRepository()
        val viewModel = buildViewModel(conversationRepository = conversations)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        val draft = com.gecko.core.model.chat.ChatDraft("Keep this",
            document = com.gecko.core.model.chat.DocumentAttachment("notes.txt", "Source", null))
        viewModel.drafts.save(null, draft)
        advanceUntilIdle()
        conversations.beforeSaveMessage = { kotlinx.coroutines.awaitCancellation() }
        val result = kotlinx.coroutines.CompletableDeferred<Boolean>()
        backgroundScope.launch { result.complete(viewModel.submitMessage(draft.text, null, draft.document)) }
        runCurrent()
        assertFalse(result.isCompleted)
        assertEquals(draft, conversations.getDraft(null))
        viewModel.stopGeneration()
        runCurrent()
        assertFalse(result.await())
        assertEquals(draft, viewModel.drafts.state.value.draft)
        assertEquals(draft, conversations.getDraft(null))
        assertTrue(viewModel.uiState.value.messages.isEmpty())
        assertTrue(viewModel.uiState.value.conversations.isEmpty())
    }

    @Test fun localSaveFailurePreservesTheDraft() = runTest {
        val conversations = FakeConversationRepository()
        val viewModel = buildViewModel(conversationRepository = conversations)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        val draft = com.gecko.core.model.chat.ChatDraft("Keep me", "image")
        viewModel.drafts.save(null, draft)
        advanceUntilIdle()
        conversations.beforeSaveMessage = { error("Disk full") }
        assertFalse(viewModel.submitMessage(draft.text, draft.imageBase64))
        advanceUntilIdle()
        assertEquals(draft, conversations.getDraft(null))
        assertEquals(draft, viewModel.drafts.state.value.draft)
        assertNull(viewModel.uiState.value.currentConversationId)
        assertTrue(viewModel.uiState.value.conversations.isEmpty())
    }

    @Test fun successfulPersistenceClearsDraftBeforeProviderFinishes() = runTest {
        val conversations = FakeConversationRepository()
        val completions = FakeChatCompletionRepository(flowBuilder = { flow { kotlinx.coroutines.awaitCancellation() } })
        val viewModel = buildViewModel(conversationRepository = conversations, chatCompletionRepository = completions)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        viewModel.drafts.save(null, com.gecko.core.model.chat.ChatDraft("Hello"))
        assertTrue(viewModel.submitMessage("Hello", null))
        runCurrent()
        assertTrue(conversations.getDraft(null).isEmpty)
        assertTrue(viewModel.uiState.value.isGenerating)
        assertEquals("Hello", viewModel.uiState.value.messages.first().content)
        viewModel.stopGeneration()
        runCurrent()
    }

    @Test fun deletingAllDataResetsTheOpenChatAndAllowsSendingAgain() = runTest {
        val conversations = FakeConversationRepository()
        val viewModel = buildViewModel(conversationRepository = conversations)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        viewModel.sendMessage("Old conversation")
        advanceUntilIdle()
        val oldId = viewModel.uiState.value.currentConversationId!!
        viewModel.drafts.save(oldId, com.gecko.core.model.chat.ChatDraft("Delete me"))
        advanceUntilIdle()
        conversations.deleteAllConversations()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.currentConversationId)
        assertTrue(viewModel.drafts.state.value.draft.isEmpty)
        assertTrue(viewModel.sendMessage("Fresh conversation"))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.currentConversationId != oldId)
        assertEquals("Fresh conversation", viewModel.uiState.value.messages.first().content)
    }

    @Test fun textOnlyModelRejectsImagesWithoutConsumingTheDraft() = runTest {
        val providers = FakeProviderConfigRepository()
        val conversations = FakeConversationRepository()
        val completions = FakeChatCompletionRepository()
        val viewModel = buildViewModel(conversationRepository = conversations,
            providerConfigRepository = providers, chatCompletionRepository = completions)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        providers.saveModels(viewModel.uiState.value.selectedConfigId!!,
            listOf(ModelInfo(ProviderId.OPENROUTER, "gpt-4o", "Text only", 8192, true, false)))
        val draft = com.gecko.core.model.chat.ChatDraft("Describe this", "image")
        viewModel.drafts.save(null, draft)
        assertFalse(viewModel.submitMessage(draft.text, draft.imageBase64))
        advanceUntilIdle()
        assertEquals(ErrorKind.ImagesNotSupported, viewModel.uiState.value.error?.kind)
        assertEquals(draft, conversations.getDraft(null))
        assertNull(completions.lastRequest)
        assertTrue(viewModel.uiState.value.conversations.isEmpty())
    }

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(kotlinx.coroutines.test.StandardTestDispatcher())

    private suspend fun buildViewModel(
        conversationRepository: FakeConversationRepository = FakeConversationRepository(),
        providerConfigRepository: FakeProviderConfigRepository = FakeProviderConfigRepository(),
        chatCompletionRepository: FakeChatCompletionRepository = FakeChatCompletionRepository(),
        defaultProviderId: ProviderId? = ProviderId.OPENAI,
        defaultModelId: String? = "gpt-4o",
    ): ChatViewModel {
        val defaultConfigId = defaultProviderId?.let {
            providerConfigRepository.addProvider(it, it.displayName).getOrThrow().also { id ->
                providerConfigRepository.setHasApiKey(id, true)
                providerConfigRepository.setVerifiedModel(id, defaultModelId)
            }
        }
        val userPreferencesRepository = FakeUserPreferencesRepository(
            UserPreferences(defaultProviderConfigId = defaultConfigId, defaultModelId = defaultModelId),
        )
        return ChatViewModel(
            conversationRepository = conversationRepository,
            providerConfigRepository = providerConfigRepository,
            userPreferencesRepository = userPreferencesRepository,
            sendChatMessageUseCase = SendChatMessageUseCase(conversationRepository, chatCompletionRepository),
            regenerateResponseUseCase = RegenerateResponseUseCase(
                conversationRepository,
                SendChatMessageUseCase(conversationRepository, chatCompletionRepository),
            ),
            editAndResendMessageUseCase = EditAndResendMessageUseCase(
                conversationRepository,
                SendChatMessageUseCase(conversationRepository, chatCompletionRepository),
            ),
            connectProviderUseCase = ConnectProviderUseCase(chatCompletionRepository, providerConfigRepository, userPreferencesRepository),
        )
    }

    @Test
    fun staysInLoadingUntilSavedSettingsAreRead() = runTest {
        val viewModel = buildViewModel()
        assertTrue(viewModel.uiState.value.isLoading)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals("gpt-4o", viewModel.uiState.value.selectedModelId)
    }

    @Test
    fun aFailedRegenerationBringsTheOldAnswerBackAndSaysWhy() = runTest {
        var reply = flow { emit(ChatEvent.ContentDelta("Good answer")); emit(ChatEvent.Completed(FinishReason.STOP, null)) }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val viewModel = buildViewModel(chatCompletionRepository = FakeChatCompletionRepository(flowBuilder = { reply }))
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        viewModel.sendMessage("Hello")
        advanceUntilIdle()

        reply = flow { emit(ChatEvent.ContentDelta("Half")); gate.await(); emit(ChatEvent.Error(GeckoError(ErrorKind.Offline))) }
        viewModel.regenerate()
        advanceUntilIdle()
        assertEquals(listOf("Hello", "Half"), viewModel.uiState.value.messages.map { it.content })

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("Hello", "Good answer"), viewModel.uiState.value.messages.map { it.content })
        assertEquals(ErrorKind.Offline, viewModel.uiState.value.error?.kind)
        assertFalse(viewModel.uiState.value.isGenerating)
    }

    /** Opens a chat that was left with a half-written reply when the app was killed. */
    private suspend fun kotlinx.coroutines.test.TestScope.reopenAfterKill(answeredBefore: Boolean): List<ChatMessage> {
        val conversations = FakeConversationRepository()
        val chatId = conversations.createConversation(null, null).id
        val question = ChatMessage("u", chatId, MessageRole.USER, "Hello", java.time.Instant.EPOCH, MessageStatus.COMPLETE)
        conversations.saveMessage(question)
        if (answeredBefore) conversations.saveMessage(question.copy(id = "a", role = MessageRole.ASSISTANT, content = "Good answer"))
        conversations.saveMessage(question.copy(id = "h", role = MessageRole.ASSISTANT, content = "Half", status = MessageStatus.STREAMING))
        val viewModel = buildViewModel(conversationRepository = conversations)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        viewModel.selectConversation(chatId)
        advanceUntilIdle()
        return viewModel.uiState.value.messages
    }

    @Test
    fun aReplyCutOffByTheAppClosingBecomesStopped() = runTest {
        assertEquals(listOf("Hello" to MessageStatus.COMPLETE, "Half" to MessageStatus.STOPPED),
            reopenAfterKill(answeredBefore = false).map { it.content to it.status })
    }

    @Test
    fun aRegenerationCutOffByTheAppClosingLeavesOnlyTheOldAnswer() = runTest {
        assertEquals(listOf("Hello", "Good answer"), reopenAfterKill(answeredBefore = true).map { it.content })
    }

    @Test
    fun aSuccessfulRegenerationReplacesTheAnswer() = runTest {
        var text = "First answer"
        val viewModel = buildViewModel(chatCompletionRepository = FakeChatCompletionRepository(flowBuilder = {
            flow { emit(ChatEvent.ContentDelta(text)); emit(ChatEvent.Completed(FinishReason.STOP, null)) }
        }))
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        viewModel.sendMessage("Hello")
        advanceUntilIdle()
        text = "Second answer"
        viewModel.regenerate()
        advanceUntilIdle()
        assertEquals(listOf("Hello", "Second answer"), viewModel.uiState.value.messages.map { it.content })
    }

    @Test
    fun stoppingBeforeGenerationStartsDoesNotLeaveChatBusy() = runTest {
        val viewModel = buildViewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.sendMessage("Hello")
        viewModel.stopGeneration()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isGenerating)
        assertTrue(viewModel.sendMessage("Try again"))
        advanceUntilIdle()
    }

    @Test
    fun rapidSendTapsAcceptOnlyOneMessage() = runTest {
        val conversations = FakeConversationRepository()
        val viewModel = buildViewModel(conversationRepository = conversations)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(viewModel.sendMessage("First"))
        assertFalse(viewModel.sendMessage("Duplicate"))
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.conversations.size)
        assertEquals(listOf("First", "Hi"), viewModel.uiState.value.messages.map { it.content })
    }

    @Test
    fun sendingImmediatelyAfterSwitchingChatsUsesTheCorrectHistory() = runTest {
        val conversations = FakeConversationRepository()
        val completions = FakeChatCompletionRepository()
        val viewModel = buildViewModel(conversationRepository = conversations, chatCompletionRepository = completions)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        viewModel.sendMessage("First conversation")
        advanceUntilIdle()
        val firstId = viewModel.uiState.value.currentConversationId!!
        viewModel.startNewConversation()
        viewModel.sendMessage("Second conversation")
        advanceUntilIdle()

        viewModel.selectConversation(firstId)
        viewModel.sendMessage("Follow up")
        advanceUntilIdle()

        assertEquals(listOf("First conversation", "Hi", "Follow up"), completions.lastRequest!!.third.map { it.content })
        assertTrue(completions.lastRequest!!.third.all { it.conversationId == firstId })
    }

    @Test
    fun unexpectedGenerationFailureIsShownAndDoesNotLeaveChatBusy() = runTest {
        val completions = FakeChatCompletionRepository(flowBuilder = { flow { throw IllegalStateException("Failed") } })
        val viewModel = buildViewModel(chatCompletionRepository = completions)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.sendMessage("Hello")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isGenerating)
        assertEquals(ErrorKind.Unknown, viewModel.uiState.value.error?.kind)
    }

    @Test
    fun disablingTheSelectedKeyAdoptsAnotherUsableKey() = runTest {
        val providers = FakeProviderConfigRepository()
        val first = providers.addGoogleKeyWith("gemini-pro-latest")
        val second = providers.addGoogleKeyWith("gemini-pro-latest")
        val viewModel = buildViewModel(providerConfigRepository = providers, defaultProviderId = null)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(first, viewModel.uiState.value.selectedConfigId)

        providers.setEnabled(first, false)
        advanceUntilIdle()

        assertEquals(second, viewModel.uiState.value.selectedConfigId)
    }

    @Test
    fun sendingFirstMessageCreatesConversationAndPersistsBothTurns() = runTest {
        val conversationRepository = FakeConversationRepository()
        val chatCompletionRepository = FakeChatCompletionRepository(
            flowBuilder = { flow { emit(ChatEvent.Started()); emit(ChatEvent.ContentDelta("Hi there")); emit(ChatEvent.Completed(FinishReason.STOP, null)) } },
        )
        val viewModel = buildViewModel(conversationRepository = conversationRepository, chatCompletionRepository = chatCompletionRepository)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.sendMessage("Hello")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, state.conversations.size)
        assertEquals(2, state.messages.size)
        assertEquals(MessageRole.USER, state.messages[0].role)
        assertEquals("Hello", state.messages[0].content)
        assertEquals(MessageRole.ASSISTANT, state.messages[1].role)
        assertEquals("Hi there", state.messages[1].content)
        assertEquals(MessageStatus.COMPLETE, state.messages[1].status)
        assertEquals(false, state.isGenerating)
    }

    @Test
    fun sendingWithoutProviderSelectedIsANoop() = runTest {
        val conversationRepository = FakeConversationRepository()
        val viewModel = buildViewModel(
            conversationRepository = conversationRepository,
            defaultProviderId = null,
            defaultModelId = null,
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.sendMessage("Hello")
        advanceUntilIdle()

        assertEquals(0, viewModel.uiState.value.conversations.size)
    }

    @Test
    fun stoppingGenerationMarksMessageStopped() = runTest {
        val conversationRepository = FakeConversationRepository()
        val chatCompletionRepository = FakeChatCompletionRepository(
            flowBuilder = {
                flow {
                    emit(ChatEvent.Started())
                    emit(ChatEvent.ContentDelta("Partial"))
                    kotlinx.coroutines.delay(Long.MAX_VALUE / 2)
                }
            },
        )
        val viewModel = buildViewModel(conversationRepository = conversationRepository, chatCompletionRepository = chatCompletionRepository)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.sendMessage("Hello")
        runCurrent()
        viewModel.stopGeneration()
        advanceUntilIdle()

        val assistant = viewModel.uiState.value.messages.last()
        assertEquals(MessageStatus.STOPPED, assistant.status)
        assertEquals("Partial", assistant.content)
    }

    @Test
    fun errorEventSurfacesAsAnExplainableError() = runTest {
        val chatCompletionRepository = FakeChatCompletionRepository(
            flowBuilder = {
                flow { emit(ChatEvent.Started()); emit(ChatEvent.Error(GeckoError(ErrorKind.RateLimited, "boom"))) }
            },
        )
        val viewModel = buildViewModel(chatCompletionRepository = chatCompletionRepository)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.sendMessage("Hello")
        advanceUntilIdle()

        // The kind is what drives the dialog's copy and its fix button, so it's the part that
        // has to survive — the raw provider text is only supporting detail.
        assertEquals(ErrorKind.RateLimited, viewModel.uiState.value.error?.kind)
        assertEquals("boom", viewModel.uiState.value.error?.technicalDetail)

        viewModel.dismissError()
        runCurrent()
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun regenerateReplacesLastAssistantMessage() = runTest {
        val conversationRepository = FakeConversationRepository()
        var replyCount = 0
        val chatCompletionRepository = FakeChatCompletionRepository(
            flowBuilder = {
                replyCount++
                flow { emit(ChatEvent.Started()); emit(ChatEvent.ContentDelta("Reply $replyCount")); emit(ChatEvent.Completed(FinishReason.STOP, null)) }
            },
        )
        val viewModel = buildViewModel(conversationRepository = conversationRepository, chatCompletionRepository = chatCompletionRepository)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.sendMessage("Hello")
        advanceUntilIdle()
        viewModel.regenerate()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.messages.size)
        assertEquals("Reply 2", state.messages[1].content)
    }

    @Test
    fun sendingWhileAlreadyGeneratingIsANoop() = runTest {
        val conversationRepository = FakeConversationRepository()
        var invocationCount = 0
        val chatCompletionRepository = FakeChatCompletionRepository(
            flowBuilder = {
                invocationCount++
                flow {
                    emit(ChatEvent.Started())
                    kotlinx.coroutines.delay(Long.MAX_VALUE / 2)
                }
            },
        )
        val viewModel = buildViewModel(conversationRepository = conversationRepository, chatCompletionRepository = chatCompletionRepository)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.sendMessage("Hello")
        runCurrent()
        assertEquals(true, viewModel.uiState.value.isGenerating)

        val messagesAfterFirstSend = viewModel.uiState.value.messages.size

        viewModel.sendMessage("Second, while still generating")
        viewModel.regenerate()
        runCurrent()

        assertEquals(1, invocationCount)
        assertEquals(messagesAfterFirstSend, viewModel.uiState.value.messages.size)
    }

    private fun geminiModel(id: String) = ModelInfo(
        providerId = ProviderId.GOOGLE,
        modelId = id,
        displayName = id,
        contextWindowTokens = 1_000_000,
        supportsStreaming = true,
        supportsImages = true,
    )

    /**
     * Adds an enabled, keyed Google config with [modelIds] already cached. `gemini-pro-latest` is
     * on the curated shortlist; anything else lands in the "Show all models" remainder.
     */
    private suspend fun FakeProviderConfigRepository.addGoogleKeyWith(vararg modelIds: String): String {
        val configId = addProvider(ProviderId.GOOGLE, "Gemini").getOrThrow()
        setHasApiKey(configId, true)
        saveModels(configId, modelIds.map(::geminiModel))
        return configId
    }

    @Test
    fun aCatalogAloneNeverActivatesAnUntestedModel() = runTest {
        val providers = FakeProviderConfigRepository()
        val vm = buildViewModel(providerConfigRepository = providers, defaultProviderId = null, defaultModelId = null)
        backgroundScope.launch { vm.uiState.collect {} }
        providers.addGoogleKeyWith("gemini-pro-latest", "gemini-experimental-x")
        advanceUntilIdle()
        assertNull(vm.uiState.value.selectedModelId)
        assertFalse(vm.uiState.value.canSend)
    }

    @Test
    fun switchingToVerifiedConnectionDoesNotProbeOrPickFromItsCatalog() = runTest {
        val providers = FakeProviderConfigRepository()
        val chat = FakeChatCompletionRepository()
        val vm = buildViewModel(providerConfigRepository = providers, chatCompletionRepository = chat)
        backgroundScope.launch { vm.uiState.collect {} }
        val id = providers.addGoogleKeyWith("gemini-pro-latest", "gemini-experimental-x")
        providers.setVerifiedModel(id, "gemini-experimental-x")
        providers.setConnectionStatus(id, com.gecko.core.model.provider.ConnectionStatus.Success)
        advanceUntilIdle()
        vm.selectConnection(id)
        advanceUntilIdle()
        assertEquals(id, vm.uiState.value.selectedConfigId)
        assertEquals("gemini-experimental-x", vm.uiState.value.selectedModelId)
        assertNull(chat.lastRequest)
    }

    @Test
    fun failedConnectionSwitchPreservesTheWorkingSelection() = runTest {
        val providers = FakeProviderConfigRepository()
        val chat = FakeChatCompletionRepository(fetchModelsResult = Result.failure(IllegalStateException("Offline")))
        val vm = buildViewModel(providerConfigRepository = providers, chatCompletionRepository = chat)
        backgroundScope.launch { vm.uiState.collect {} }
        val id = providers.addGoogleKeyWith("gemini-pro-latest")
        advanceUntilIdle()
        val previous = vm.uiState.value.selectedConfigId
        vm.selectConnection(id)
        advanceUntilIdle()
        assertEquals(previous, vm.uiState.value.selectedConfigId)
        assertEquals("gpt-4o", vm.uiState.value.selectedModelId)
        assertEquals(id, vm.uiState.value.error?.configId)
        assertTrue(vm.uiState.value.loadingModelConfigIds.isEmpty())
    }

    @Test
    fun retryingAConnectionErrorChecksTheKeyAgainWithoutCreatingAChat() = runTest {
        val providers = FakeProviderConfigRepository()
        val conversations = FakeConversationRepository()
        var attempts = 0
        val chat = FakeChatCompletionRepository(
            fetchModelsResult = Result.success(listOf(geminiModel("gemini-pro-latest"))),
            flowBuilder = {
                attempts++
                kotlinx.coroutines.flow.flowOf(ChatEvent.Error(GeckoError(ErrorKind.Offline)))
            },
        )
        val vm = buildViewModel(providerConfigRepository = providers, conversationRepository = conversations,
            chatCompletionRepository = chat, defaultProviderId = null, defaultModelId = null)
        backgroundScope.launch { vm.uiState.collect {} }
        val id = providers.addGoogleKeyWith("gemini-pro-latest")
        advanceUntilIdle()
        vm.selectConnection(id)
        advanceUntilIdle()
        vm.dismissError()
        vm.retryAfterError()
        advanceUntilIdle()
        assertEquals(2, attempts)
        assertTrue(vm.uiState.value.messages.isEmpty())
        assertNull(vm.uiState.value.currentConversationId)
    }

    @Test
    fun missingCatalogNeverReplacesTheVerifiedModel() = runTest {
        val providers = FakeProviderConfigRepository()
        val vm = buildViewModel(providerConfigRepository = providers)
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        providers.saveModels(vm.uiState.value.selectedConfigId!!, listOf(geminiModel("another-model")))
        advanceUntilIdle()
        assertEquals("gpt-4o", vm.uiState.value.selectedModelId)
    }

    @Test
    fun everyEnabledKeysCatalogIsExposedAtOnceNotJustTheSelectedOne() = runTest {
        val providerConfigRepository = FakeProviderConfigRepository()
        val viewModel = buildViewModel(
            providerConfigRepository = providerConfigRepository,
            defaultProviderId = null,
            defaultModelId = null,
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        val googleId = providerConfigRepository.addGoogleKeyWith("gemini-pro-latest")
        val openAiId = providerConfigRepository.addProvider(ProviderId.OPENAI, "OpenAI").getOrThrow()
        providerConfigRepository.setHasApiKey(openAiId, true)
        providerConfigRepository.saveModels(
            openAiId,
            listOf(geminiModel("gpt-4o").copy(providerId = ProviderId.OPENAI)),
        )
        advanceUntilIdle()

        val catalog = viewModel.uiState.value.modelCatalog
        assertEquals(listOf("gemini-pro-latest"), catalog[googleId]?.map { it.modelId })
        assertEquals(listOf("gpt-4o"), catalog[openAiId]?.map { it.modelId })
    }

    @Test
    fun anUnverifiedConnectionIsCheckedOnlyWhenChosen() = runTest {
        val providerConfigRepository = FakeProviderConfigRepository()
        val chatCompletionRepository = FakeChatCompletionRepository(
            fetchModelsResult = Result.success(listOf(geminiModel("gemini-pro-latest"))),
        )
        val viewModel = buildViewModel(
            providerConfigRepository = providerConfigRepository,
            chatCompletionRepository = chatCompletionRepository,
            defaultProviderId = null,
            defaultModelId = null,
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        val configId = providerConfigRepository.addProvider(ProviderId.GOOGLE, "Gemini").getOrThrow()
        providerConfigRepository.setHasApiKey(configId, true)
        advanceUntilIdle()

        assertNull(chatCompletionRepository.lastRequest)
        assertNull(viewModel.uiState.value.selectedModelId)
        viewModel.selectConnection(configId)
        advanceUntilIdle()
        assertEquals("gemini-pro-latest", viewModel.uiState.value.selectedModelId)
        assertEquals(
            listOf("gemini-pro-latest"),
            viewModel.uiState.value.modelCatalog[configId]?.map { it.modelId },
        )
        assertEquals(emptySet<String>(), viewModel.uiState.value.loadingModelConfigIds)
    }

    @Test
    fun modelSelectorObservesEnabledProviders() = runTest {
        val providerConfigRepository = FakeProviderConfigRepository()
        val viewModel = buildViewModel(providerConfigRepository = providerConfigRepository, defaultProviderId = null)

        viewModel.uiState.test {
            var state = awaitItem()
            assertEquals(0, state.enabledProviders.size)

            val configId = providerConfigRepository.addProvider(ProviderId.OPENAI, "OpenAI").getOrThrow()
            providerConfigRepository.setEnabled(configId, true)
            providerConfigRepository.setHasApiKey(configId, true)

            state = awaitItem()
            while (state.enabledProviders.isEmpty()) state = awaitItem()
            assertEquals(1, state.enabledProviders.size)
            assertEquals(ProviderId.OPENAI, state.enabledProviders.first().providerId)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
