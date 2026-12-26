package com.gecko.feature.chat

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import com.gecko.core.designsystem.theme.GeckoTheme
import com.gecko.core.model.preferences.UserPreferences
import com.gecko.core.model.provider.*
import com.gecko.core.testing.fake.*
import com.gecko.domain.usecase.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MissingConnectionFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun turningTheOnlyConnectionOffExplainsItselfAndOffersTheFix() = runBlocking {
        val conversations = FakeConversationRepository()
        val providers = FakeProviderConfigRepository()
        val id = providers.addProvider(ProviderId.OPENROUTER, "OpenRouter").getOrThrow()
        providers.setHasApiKey(id, true)
        providers.setVerifiedModel(id, "openrouter/free")
        providers.setConnectionStatus(id, ConnectionStatus.Success)
        val prefs = FakeUserPreferencesRepository(UserPreferences(defaultProviderConfigId = id, defaultModelId = "openrouter/free"))
        val completions = FakeChatCompletionRepository()
        val send = SendChatMessageUseCase(conversations, completions)
        val vm = ChatViewModel(conversations, providers, prefs, send,
            RegenerateResponseUseCase(conversations, send), EditAndResendMessageUseCase(conversations, send),
            ConnectProviderUseCase(completions, providers, prefs))
        val store = ViewModelStore().apply { put("chat", vm) }
        var opened = 0
        try {
            compose.setContent { GeckoTheme { ChatScreen({}, {}, viewModel = vm, onManageConnections = { opened++ }) } }
            compose.waitUntil(10_000) { vm.uiState.value.canSend }
            compose.runOnIdle { vm.sendMessage("Hello") }
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Regenerate response").fetchSemanticsNodes().isNotEmpty() }

            providers.setEnabled(id, false)
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Your AI connection is off").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.onNodeWithContentDescription("Regenerate response").assertDoesNotExist()
            compose.onNodeWithContentDescription("Edit message").assertIsNotEnabled()
            compose.onNodeWithText("Open AI connections").performClick()
            compose.runOnIdle { assertEquals(1, opened) }

            providers.setEnabled(id, true)
            compose.waitUntil(10_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        } finally { compose.runOnIdle { store.clear() } }
        Unit
    }
}
