package com.gecko.core.provider.internal

import com.gecko.core.model.error.ErrorKind
import com.gecko.core.network.InsecureEndpointException
import com.gecko.core.network.sse.SseException
import java.net.ConnectException
import java.net.UnknownServiceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpErrorsTest {
    @Test
    fun permissionFailureIsNotMistakenForAnInvalidKey() {
        assertEquals(ErrorKind.PermissionDenied, classifyProviderError(403, "Access denied", null).kind)
        assertEquals(ErrorKind.InvalidApiKey, classifyProviderError(401, "Invalid key", null).kind)
        assertEquals(ErrorKind.InvalidApiKey, classifyProviderError(400, "API key not valid", null).kind)
    }

    @Test
    fun refusedCleartextIsNotReportedAsBeingOffline() {
        val ours = InsecureEndpointException("api.example.com")
        val platform = UnknownServiceException("CLEARTEXT communication to 10.0.0.9 not permitted by network security policy")
        val streamed = SseException(message = "failed", httpCode = null, cause = ours)
        listOf(ours, platform, streamed).forEach {
            assertEquals(ErrorKind.InsecureEndpoint, it.toGeckoError().kind)
            assertFalse(RetryPolicy.isRetryableThrowable(it))
        }
    }

    @Test
    fun aConnectionThatNeverOpenedIsStillOfflineAndRetried() {
        val refused = ConnectException("Failed to connect to /127.0.0.1:9")
        assertEquals(ErrorKind.Offline, refused.toGeckoError().kind)
        assertTrue(RetryPolicy.isRetryableThrowable(refused))
    }
}
