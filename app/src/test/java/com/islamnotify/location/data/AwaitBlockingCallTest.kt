package com.islamnotify.location.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AwaitBlockingCallTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() = scope.cancel()

    /** Documents why awaitBlockingCall exists: this is what the old geocoder code relied on. */
    @Test
    fun withTimeoutAroundBlockingCall_doesNotReturnOnTime() = runBlocking {
        val start = System.nanoTime()
        try {
            withTimeout(200) { withContext(Dispatchers.IO) { Thread.sleep(1_500) } }
        } catch (_: TimeoutCancellationException) {
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("returned after $elapsedMs ms", elapsedMs >= 1_400)
    }

    @Test
    fun hungCall_returnsNullOnTime() = runBlocking {
        val start = System.nanoTime()
        val result = awaitBlockingCall(scope, 200) { Thread.sleep(3_000); "late" }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertNull(result)
        assertTrue("returned after $elapsedMs ms", elapsedMs < 1_000)
    }

    @Test
    fun fastCall_returnsValue() = runBlocking {
        assertEquals("ok", awaitBlockingCall(scope, 1_000) { "ok" }?.getOrNull())
    }

    @Test
    fun failingCall_returnsFailure() = runBlocking {
        val result = awaitBlockingCall(scope, 1_000) { throw IOException("grpc failed") }
        assertTrue(result!!.exceptionOrNull() is IOException)
    }
}
