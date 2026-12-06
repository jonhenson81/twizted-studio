package com.twizted.studio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Performs a bounded, header-only GGUF sanity check.
 * This does not verify tensor payload integrity or model compatibility.
 */
internal fun hasValidGgufHeader(file: File): Boolean = runCatching {
    if (!file.isFile || file.length() < GGUF_HEADER_SIZE) return@runCatching false
    val header = ByteArray(GGUF_HEADER_SIZE)
    file.inputStream().use { input ->
        var offset = 0
        while (offset < header.size) {
            val count = input.read(header, offset, header.size - offset)
            if (count < 0) return@runCatching false
            if (count > 0) offset += count
        }
    }
    if (!header.copyOfRange(0, 4).contentEquals(GGUF_MAGIC)) return@runCatching false
    val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    fields.position(4)
    val version = fields.int
    val tensorCount = fields.long
    val metadataCount = fields.long
    version in 1..3 && tensorCount > 0L && metadataCount >= 0L
}.getOrDefault(false)

private const val GGUF_HEADER_SIZE = 24
private val GGUF_MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())
