package com.gecko.feature.chat.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import com.gecko.core.designsystem.component.GeckoTextButton
import com.gecko.core.designsystem.theme.geckoPopIn

/** Opens on the chat's current title, selected so typing replaces it. */
@Composable
internal fun RenameChatDialog(currentTitle: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var title by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(currentTitle, TextRange(0, currentTitle.length)))
    }
    val focus = remember { FocusRequester() }
    val save = { if (title.text.isNotBlank()) onRename(title.text.trim()) }
    AlertDialog(
        modifier = Modifier.geckoPopIn(),
        onDismissRequest = onDismiss,
        title = { Text("Rename chat") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { GeckoTextButton(onClick = save, enabled = title.text.isNotBlank()) { Text("Save") } },
        dismissButton = { GeckoTextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Deleting messages can't be undone, so every path that does it goes through here first. */
@Composable
internal fun ConfirmDeleteDialog(title: String, explanation: String, confirmLabel: String,
    onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        modifier = Modifier.geckoPopIn(),
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(explanation) },
        confirmButton = {
            GeckoTextButton(onClick = onConfirm) { Text(confirmLabel, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { GeckoTextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
