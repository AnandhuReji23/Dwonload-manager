package com.turbo.download.download.engine

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Thread-safe positional file writer backed by FileChannel.write(buffer, position).
 * Uses non-overlapping byte-offset writes directly into the staging file to avoid
 * holding full files in memory or duplicating multi-gigabyte files during assembly.
 */
class FileWriter(
    val file: File
) : Closeable {

    private val lifecycleLock = ReentrantLock()
    private var raf: RandomAccessFile? = null
    private var channel: FileChannel? = null
    @Volatile
    private var closed = false

    fun open(expectedTotalBytes: Long) {
        lifecycleLock.withLock {
            if (channel != null && channel!!.isOpen) return
            file.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val accessFile = RandomAccessFile(file, "rw")
            if (expectedTotalBytes > 0L && accessFile.length() != expectedTotalBytes) {
                // Only set length on fresh files or when shrinking an oversized corrupt file
                if (accessFile.length() == 0L || accessFile.length() > expectedTotalBytes) {
                    accessFile.setLength(expectedTotalBytes)
                }
            }
            raf = accessFile
            channel = accessFile.channel
            closed = false
        }
    }

    /**
     * Writes [length] bytes from [buffer] at exact file [offset], enforcing strict
     * [allowedMinOffset]..[allowedMaxOffset] bounds so two segment workers can never overlap.
     */
    fun writeAt(
        offset: Long,
        buffer: ByteArray,
        length: Int,
        allowedMinOffset: Long,
        allowedMaxOffset: Long
    ) {
        if (length <= 0) return
        if (offset < allowedMinOffset) {
            throw IOException("Segment write violation: offset $offset precedes segment start $allowedMinOffset.")
        }
        if (allowedMaxOffset >= 0L && (offset + length - 1L) > allowedMaxOffset) {
            throw IOException("Segment write violation: range $offset..${offset + length - 1} exceeds segment end $allowedMaxOffset.")
        }

        val ch = channel ?: throw IOException("FileWriter channel is not open.")
        if (closed || !ch.isOpen) throw IOException("FileWriter channel is closed.")

        val byteBuffer = ByteBuffer.wrap(buffer, 0, length)
        var currentPos = offset
        while (byteBuffer.hasRemaining()) {
            val written = ch.write(byteBuffer, currentPos)
            if (written <= 0) {
                throw IOException("Failed to write bytes to temporary file at offset $currentPos.")
            }
            currentPos += written
        }
    }

    fun flushToDisk() {
        lifecycleLock.withLock {
            val ch = channel
            if (ch != null && ch.isOpen) {
                runCatching { ch.force(false) }
            }
        }
    }

    override fun close() {
        lifecycleLock.withLock {
            if (closed) return
            closed = true
            runCatching { channel?.force(true) }
            runCatching { channel?.close() }
            runCatching { raf?.close() }
            channel = null
            raf = null
        }
    }
}
