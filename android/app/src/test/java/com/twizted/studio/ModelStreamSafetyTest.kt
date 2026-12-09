package com.twizted.studio

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelStreamSafetyTest {
    @Test fun copiesStreamAtExactLimit() = runBlocking {
        val output = ByteArrayOutputStream()
        val copied = copyModelStreamBounded(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), output, maxBytes = 4L)
        assertEquals(4L, copied)
        assertEquals(listOf<Byte>(1, 2, 3, 4), output.toByteArray().toList())
    }

    @Test fun rejectsStreamThatExceedsLimitWithoutWritingOverflowBytes() = runBlocking {
        val output = ByteArrayOutputStream()
        val failure = runCatching {
            copyModelStreamBounded(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5)), output, maxBytes = 4L)
        }.exceptionOrNull()
        assertTrue("Expected the size limit to reject the stream", failure is IllegalArgumentException)
        assertEquals(listOf<Byte>(1, 2, 3, 4), output.toByteArray().toList())
    }

    @Test fun acceptsEmptyStreamAtZeroLimit() = runBlocking {
        val output = ByteArrayOutputStream()
        assertEquals(0L, copyModelStreamBounded(ByteArrayInputStream(byteArrayOf()), output, maxBytes = 0L))
        assertTrue(output.toByteArray().isEmpty())
    }

    @Test fun rejectsNegativeLimitBeforeCopying() = runBlocking {
        val output = ByteArrayOutputStream()
        val failure = runCatching {
            copyModelStreamBounded(ByteArrayInputStream(byteArrayOf(1)), output, maxBytes = -1L)
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(output.toByteArray().isEmpty())
    }

    @Test fun propagatesInputFailure() = runBlocking {
        val brokenInput = object : ByteArrayInputStream(byteArrayOf(1, 2)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                throw IOException("simulated source failure")
            }
        }
        val failure = runCatching {
            copyModelStreamBounded(brokenInput, ByteArrayOutputStream(), maxBytes = 4L)
        }.exceptionOrNull()
        assertTrue(failure is IOException)
    }

    @Test fun doesNotSwallowCancellation() {
        val cancellation = CancellationException("transfer cancelled")
        val propagated = runCatching {
            runCatchingNonCancellation { throw cancellation }
        }.exceptionOrNull()
        assertTrue("Cancellation must propagate to the coroutine", propagated === cancellation)
    }
}