package com.twizted.studio

import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CancellationException

internal const val MAX_MODEL_FILE_BYTES: Long = 32L * 1024L * 1024L * 1024L
private const val MODEL_COPY_BUFFER_BYTES = 1024 * 1024

/**
 * Copies a model stream without ever writing bytes beyond the configured safety limit.
 * The progress callback receives the cumulative number of bytes successfully written.
 *
 * At the limit, one additional byte may be read to determine whether the stream overflows.
 * Only the permitted portion is written before an overflow is reported.
 */
internal suspend fun copyModelStreamBounded(
    input: InputStream,
    output: OutputStream,
    maxBytes: Long = MAX_MODEL_FILE_BYTES,
    onProgress: suspend (Long) -> Unit = {}
): Long {
    require(maxBytes >= 0L) { "Maximum model size cannot be negative." }
    val buffer = ByteArray(MODEL_COPY_BUFFER_BYTES)
    var copied = 0L
    while (true) {
        val remaining = maxBytes - copied
        val readLimit = minOf(buffer.size.toLong(), remaining + if (remaining < Long.MAX_VALUE) 1L else 0L).toInt()
        val count = input.read(buffer, 0, readLimit)
        if (count < 0) break
        if (count == 0) continue

        val permitted = minOf(count.toLong(), remaining).toInt()
        if (permitted > 0) {
            output.write(buffer, 0, permitted)
            copied += permitted
            onProgress(copied)
        }
        require(count == permitted) {
            "Model exceeds the ${maxBytes}-byte safety limit."
        }
    }
    return copied
}

/**
 * Converts ordinary failures into a Result while preserving coroutine cancellation.
 * Cancellation must propagate so a cancelled transfer cannot continue as a normal failure.
 */
internal inline fun <T> runCatchingNonCancellation(block: () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        Result.failure(failure)
    }
}
