package com.gecko.feature.chat

import com.gecko.core.model.chat.ChatDraft
import com.gecko.domain.repository.ConversationRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DraftEditorState(val conversationId: String? = null, val loaded: Boolean = false,
    val draft: ChatDraft = ChatDraft(), val error: String? = null, val revision: Long = 0L)

/** One ordered queue prevents a chat switch from loading before the preceding save finishes. */
class DraftController(private val repository: ConversationRepository, scope: CoroutineScope) {
    private sealed interface Command {
        data class Load(val id: String?, val revision: Long) : Command
        data class Save(val id: String?, val draft: ChatDraft, val revision: Long) : Command
    }
    private val commands = Channel<Command>(Channel.UNLIMITED)
    private val mutableState = MutableStateFlow(DraftEditorState())
    val state = mutableState.asStateFlow()

    init {
        scope.launch {
            repository.dataRevision.collect { revision ->
                if (mutableState.value.revision != revision) load(null)
            }
        }
        scope.launch {
            for (command in commands) {
                try {
                    when (command) {
                        is Command.Load -> {
                            val draft = repository.getDraft(command.id)
                            if (command.revision == repository.dataRevision.value &&
                                mutableState.value.conversationId == command.id && !mutableState.value.loaded)
                                mutableState.value = DraftEditorState(command.id, true, draft, revision = command.revision)
                        }
                        is Command.Save -> {
                            repository.saveDraft(command.id, command.draft, command.revision)
                            if (command.revision == repository.dataRevision.value && mutableState.value.conversationId == command.id)
                                mutableState.value = mutableState.value.copy(error = null)
                        }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    val id = when (command) { is Command.Load -> command.id; is Command.Save -> command.id }
                    if (mutableState.value.conversationId == id) mutableState.value = mutableState.value.copy(
                        error = "Couldn't save or restore this draft. Keep Gecko open and try again.")
                }
            }
        }
        load(null)
    }

    fun load(id: String?) {
        val revision = repository.dataRevision.value
        mutableState.value = DraftEditorState(conversationId = id, revision = revision)
        commands.trySend(Command.Load(id, revision))
    }

    fun save(id: String?, draft: ChatDraft, revision: Long = mutableState.value.revision) {
        if (revision != repository.dataRevision.value) return
        if (mutableState.value.conversationId == id)
            mutableState.value = mutableState.value.copy(draft = draft)
        commands.trySend(Command.Save(id, draft, revision))
    }
}
