package com.gecko.feature.chat.component

import com.gecko.core.model.provider.ConnectionStatus
import com.gecko.core.model.provider.ProviderConfig
import com.gecko.core.model.provider.ProviderId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MissingConnectionTest {
    private fun config(enabled: Boolean, hasKey: Boolean) =
        ProviderConfig("id", ProviderId.OPENAI, "Test", enabled, null, ConnectionStatus.Success, hasKey)

    @Test fun saysWhatIsActuallyWrong() {
        assertEquals(MissingConnection.NONE_SAVED, missingConnection(emptyList()))
        assertEquals(MissingConnection.TURNED_OFF, missingConnection(listOf(config(enabled = false, hasKey = true))))
        assertEquals(MissingConnection.NEEDS_KEY, missingConnection(listOf(config(enabled = true, hasKey = false))))
    }

    @Test fun oneUsableConnectionIsEnough() {
        assertNull(missingConnection(listOf(config(enabled = false, hasKey = true), config(enabled = true, hasKey = true))))
    }
}
