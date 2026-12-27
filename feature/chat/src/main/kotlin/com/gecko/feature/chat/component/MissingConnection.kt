package com.gecko.feature.chat.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gecko.core.designsystem.component.GeckoButton
import com.gecko.core.model.provider.ProviderConfig

/** Why nothing can be sent right now, and what to do about it. */
internal enum class MissingConnection(val title: String, val fix: String, val action: String) {
    NONE_SAVED("No AI connected", "Connect an AI to keep chatting.", "Connect your AI"),
    TURNED_OFF("Your AI connection is off", "Turn it on to keep chatting.", "Open AI connections"),
    NEEDS_KEY("Your AI connection needs a key", "Add its key to keep chatting.", "Open AI connections"),
}

/** Null when at least one saved connection can be used. */
internal fun missingConnection(configs: List<ProviderConfig>): MissingConnection? = when {
    configs.any { it.enabled && it.hasApiKey } -> null
    configs.isEmpty() -> MissingConnection.NONE_SAVED
    configs.any { it.hasApiKey } -> MissingConnection.TURNED_OFF
    else -> MissingConnection.NEEDS_KEY
}

/** Takes the message box's place in an existing chat, instead of leaving a blank gap there. */
@Composable
internal fun MissingConnectionNotice(missing: MissingConnection, onFix: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(missing.title, style = MaterialTheme.typography.titleMedium)
            Text(missing.fix, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            GeckoButton(onClick = onFix, modifier = Modifier.padding(top = 8.dp).fillMaxWidth()) { Text(missing.action) }
        }
    }
}
