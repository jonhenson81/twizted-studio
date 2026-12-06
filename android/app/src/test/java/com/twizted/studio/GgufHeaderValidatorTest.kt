package com.twizted.studio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GgufHeaderValidatorTest {
    private fun writeHeader(
        file: File,
        magic: String = "GGUF",
        version: Int = 3,
        tensorCount: Long = 1L,
        metadataCount: Long = 1L
    ) {
        val bytes = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put(magic.toByteArray(Charsets.US_ASCII))
        bytes.putInt(version)
        bytes.putLong(tensorCount)
        bytes.putLong(metadataCount)
        file.writeBytes(bytes.array())
    }

    @Test fun acceptsSupportedGgufVersions() {
        for (version in 1..3) {
            val file = File.createTempFile("twizted-valid-$version", ".gguf")
            try {
                writeHeader(file, version = version)
                assertTrue("Version $version should be accepted", hasValidGgufHeader(file))
            } finally {
                file.delete()
            }
        }
    }

    @Test fun rejectsWrongMagic() {
        val file = File.createTempFile("twizted-magic", ".gguf")
        try {
            writeHeader(file, magic = "NOPE")
            assertFalse(hasValidGgufHeader(file))
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsUnsupportedVersion() {
        val file = File.createTempFile("twizted-version", ".gguf")
        try {
            writeHeader(file, version = 4)
            assertFalse(hasValidGgufHeader(file))
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsZeroTensorCount() {
        val file = File.createTempFile("twizted-tensors", ".gguf")
        try {
            writeHeader(file, tensorCount = 0L)
            assertFalse(hasValidGgufHeader(file))
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsNegativeMetadataCount() {
        val file = File.createTempFile("twizted-metadata", ".gguf")
        try {
            writeHeader(file, metadataCount = -1L)
            assertFalse(hasValidGgufHeader(file))
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsTruncatedHeader() {
        val file = File.createTempFile("twizted-short", ".gguf")
        try {
            file.writeBytes("GGUF".toByteArray(Charsets.US_ASCII))
            assertFalse(hasValidGgufHeader(file))
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsMissingFile() {
        val file = File.createTempFile("twizted-missing", ".gguf")
        file.delete()
        assertFalse(hasValidGgufHeader(file))
    }
}
