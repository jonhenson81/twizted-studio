package com.twizted.studio

import java.io.InputStream
import java.io.OutputStream

internal const val MAX_MODEL_FILE_BYTES: Long = 32L * 1024L * 1024L * 1024L
private const val MODEL_COPY_BUFFER_BYTES = 1024 * 1024

/**
 * Copies a model stream without ever writing bytes beyond the configured safety limit.
 * The progress callback receives the cumulative number of bytes successfully written.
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
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        require(count.toLong() <= maxBytes - copied) {
            "Model exceeds the ${maxBytes}-byte safety limit."
        }
        output.write(buffer, 0, count)
        copied += count
        onProgress(copied)
    }
    return copied
}
