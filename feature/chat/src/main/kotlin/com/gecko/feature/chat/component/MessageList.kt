package com.gecko.feature.chat.component

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.tween
import com.gecko.core.designsystem.theme.GeckoMotion
import com.gecko.core.designsystem.theme.LocalGeckoMotionEnabled
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gecko.core.model.chat.ChatMessage
import com.gecko.core.model.error.GeckoError
import com.gecko.core.model.chat.MessageRole
import com.gecko.core.model.chat.MessageStatus
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable

@Composable
fun MessageList(
    messages: List<ChatMessage>,
    editingMessageId: String?,
    onBeginEdit: (String) -> Unit,
    onSubmitEdit: (String) -> Unit,
    onCancelEdit: () -> Unit,
    onRegenerate: () -> Unit,
    onShowError: (GeckoError) -> Unit,
    modifier: Modifier = Modifier,
    isGenerating: Boolean = false,
    /** Without a connection nothing can be sent, so Edit and Regenerate have nothing to offer. */
    connected: Boolean = true,
) {
    val listState = rememberLazyListState()
    val motion = LocalGeckoMotionEnabled.current
    val scope = rememberCoroutineScope()
    val lastAssistantId = remember(messages) { messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.id }

    val lastMessage = messages.lastOrNull()
    val lastMessageId = lastMessage?.id

    // Persistence already batches stream updates. Render each update immediately instead of
    // running a second timer that restarts on tokens and keeps typing after completion.
    val lastVisibleContent = lastMessage?.content.orEmpty()

    // `reverseLayout` is what keeps a reply that's being written glued to the bottom of the
    // screen, and it does it structurally rather than by chasing the text with scroll calls.
    //
    // A normal LazyColumn anchors to the *top*: it holds the first visible item still, so a
    // growing message extends downwards, out of sight, and every new word has to be answered
    // with another scroll — which is a fight the list wins, because it re-anchors on every
    // re-measure. Reversed, the anchor is the bottom edge: the newest message sits against it
    // and grows upward, so the words being written stay exactly where the reader is looking and
    // no scrolling happens at all. Scrolling away still works normally, and nothing yanks the
    // view back, because there is no auto-scroll left to fight.
    val isAtBottom by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
    }

    // Resending an edited message removes everything below it, so ask before losing any of that.
    var pendingEdit by rememberSaveable(editingMessageId) { mutableStateOf<String?>(null) }
    val repliesBelowEdit = remember(messages, editingMessageId) {
        val edited = messages.indexOfFirst { it.id == editingMessageId }
        if (edited < 0) 0 else messages.drop(edited + 1).count { it.content.isNotBlank() || it.generatedImageBase64 != null }
    }
    pendingEdit?.let { edit ->
        ConfirmDeleteDialog(
            title = "Send the edited message?",
            explanation = if (repliesBelowEdit == 1) "The message below it will be deleted and replaced with a new answer. This can't be undone."
                else "The $repliesBelowEdit messages below it will be deleted and replaced with a new answer. This can't be undone.",
            confirmLabel = "Delete and send",
            onConfirm = { pendingEdit = null; onSubmitEdit(edit) },
            onDismiss = { pendingEdit = null },
        )
    }

    val reader = rememberReadAloud()
    androidx.compose.runtime.CompositionLocalProvider(LocalReadAloud provides reader) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.widthIn(max = 800.dp).fillMaxWidth().fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(18.dp),
            ) {
                // Emitted first, so under `reverseLayout` it lands at the very bottom: breathing room
                // between the newest message and the composer.
                item(key = "bottom-spacing") { Spacer(Modifier.padding(bottom = 4.dp)) }

                // Reversed to match the reversed layout, so the newest message is the one pinned to
                // the bottom. `asReversed()` is a view over the same list, not a copy.
                items(messages.asReversed(), key = { it.id }) { message ->
                    MessageBubble(
                        message = message,
                        visibleContent = if (message.id == lastMessageId) lastVisibleContent else message.content,
                        isEditing = message.id == editingMessageId,
                        isLastAssistantMessage = connected && message.id == lastAssistantId,
                        onBeginEdit = { onBeginEdit(message.id) },
                        onSubmitEdit = { if (repliesBelowEdit > 0) pendingEdit = it else onSubmitEdit(it) },
                        onCancelEdit = onCancelEdit,
                        onRegenerate = onRegenerate,
                        onShowError = onShowError,
                        actionsEnabled = connected && !isGenerating,
                        // Fade new items only. Placement/size animation would fight a growing stream.
                        modifier = if (motion) Modifier.animateItem(
                            fadeInSpec = tween(GeckoMotion.DURATION_STANDARD),
                            placementSpec = null, fadeOutSpec = null,
                        ) else Modifier,
                    )
                }
            }

            ScrollToBottomFab(
                visible = !isAtBottom && messages.isNotEmpty(),
                onClick = { scope.launch { listState.animateScrollToItem(0) } },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            )
        }
    }
}
