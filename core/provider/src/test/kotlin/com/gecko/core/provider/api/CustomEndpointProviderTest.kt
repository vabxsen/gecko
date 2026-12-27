package com.gecko.core.provider.api

import com.gecko.core.model.error.ErrorKind
import com.gecko.core.model.error.GeckoException
import com.gecko.core.model.provider.ProviderId
import com.gecko.core.network.OkHttpClientProvider
import java.net.ServerSocket
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomEndpointProviderTest {
    private val factory = ProviderFactory(OkHttpClientProvider.create())

    /** A port that was free a moment ago, so connecting to it is refused. */
    private fun closedPort(): Int = ServerSocket(0).use { it.localPort }

    @Test fun aLocalServerThatIsDownIsNamedInsteadOfBlamingTheInternet() = runTest {
        val provider = factory.create(ProviderId.OPENAI, "test-key", "http://127.0.0.1:${closedPort()}/v1")

        val listError = (provider.listModels().exceptionOrNull() as GeckoException).error
        assertEquals(ErrorKind.ServerUnreachable, listError.kind)
        assertEquals("127.0.0.1", listError.endpointHost)

        val probeError = provider.probeChat("local-model")!!.error
        assertEquals(ErrorKind.ServerUnreachable, probeError.kind)
        assertEquals("127.0.0.1", probeError.endpointHost)
    }

    @Test fun plainHttpToAPublicHostExplainsItselfWithoutSending() = runTest {
        val provider = factory.create(ProviderId.OPENAI, "test-key", "http://api.example.com/v1")

        val error = (provider.listModels().exceptionOrNull() as GeckoException).error
        assertEquals(ErrorKind.InsecureEndpoint, error.kind)
        assertEquals("api.example.com", error.endpointHost)
    }
}
