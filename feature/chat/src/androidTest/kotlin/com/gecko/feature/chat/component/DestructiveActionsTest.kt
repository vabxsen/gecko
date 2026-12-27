package com.gecko.feature.chat.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.gecko.core.model.chat.*
import com.gecko.core.model.conversation.Conversation
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class DestructiveActionsTest {
    @get:Rule val compose = createComposeRule()

    private val chat = Conversation("chat", "New chat", Instant.EPOCH, Instant.EPOCH, false, null, null)
    private var renamed: String? = null
    private var deleted: String? = null

    private fun showDrawer(shown: () -> Conversation) = compose.setContent { MaterialTheme {
        ConversationDrawerContent(listOf(shown()), null, "", {}, {}, {},
            { _, title -> renamed = title }, { deleted = it }, { _, _ -> }, {})
    } }

    private fun menu(item: String) {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText(item).performClick()
    }

    @Test fun renameStartsFromTheCurrentTitleAndCanBeCancelled() {
        val shown = mutableStateOf(chat)
        showDrawer { shown.value }
        // A chat is created as "New chat" and gets its real title a moment later.
        compose.runOnIdle { shown.value = chat.copy(title = "Holiday plans") }
        menu("Rename")
        compose.onNode(hasSetTextAction()).assertTextContains("Holiday plans")
        compose.onNode(hasSetTextAction()).performTextReplacement("Something else")
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertNull(renamed) }

        menu("Rename")
        compose.onNode(hasSetTextAction()).assertTextContains("Holiday plans")
        compose.onNode(hasSetTextAction()).performTextReplacement("Trip to Rome")
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals("Trip to Rome", renamed) }
    }

    @Test fun deletingAChatAsksFirst() {
        showDrawer { chat.copy(title = "Holiday plans") }
        menu("Delete")
        compose.onNodeWithText("Delete chat?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertNull(deleted) }
        menu("Delete")
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle { assertEquals("chat", deleted) }
    }

    private fun message(id: Int, role: MessageRole, text: String) =
        ChatMessage("m$id", "chat", role, text, Instant.EPOCH.plusSeconds(id.toLong()), MessageStatus.COMPLETE)

    @Test fun resendingAnEditAsksBeforeDeletingWhatFollows() {
        var submitted: String? = null
        val messages = listOf(message(1, MessageRole.USER, "First question"), message(2, MessageRole.ASSISTANT, "An answer"),
            message(3, MessageRole.USER, "Follow-up"))
        compose.setContent { MaterialTheme { MessageList(messages, "m1", {}, { submitted = it }, {}, {}, {}) } }
        compose.onNode(hasSetTextAction()).performTextReplacement("Better question")
        compose.onNodeWithText("Send").performClick()
        compose.onNodeWithText("The 2 messages below it", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("Cancel").onLast().performClick()
        compose.runOnIdle { assertNull(submitted) }
        compose.onNode(hasSetTextAction()).assertTextContains("Better question")
        compose.onNodeWithText("Send").performClick()
        compose.onNodeWithText("Delete and send").performClick()
        compose.runOnIdle { assertEquals("Better question", submitted) }
    }

    @Test fun resendingTheNewestMessageDoesNotAsk() {
        var submitted: String? = null
        compose.setContent { MaterialTheme {
            MessageList(listOf(message(1, MessageRole.USER, "Question")), "m1", {}, { submitted = it }, {}, {}, {})
        } }
        compose.onNodeWithText("Send").performClick()
        compose.runOnIdle { assertEquals("Question", submitted) }
    }
}
