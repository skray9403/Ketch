package com.linroid.ketch.core.file

import com.linroid.ketch.api.log.KetchLogger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Lock-free positional [FileAccessor] for Android and JVM regular file paths backed by
 * [FileChannel] (via [RandomAccessFile], compatible with all Android API levels).
 *
 * Unlike [PathFileAccessor], which serializes every write through `limitedParallelism(1)`,
 * [FileChannel.write] / [FileChannel.read] with an explicit byte offset map directly to POSIX
 * `pwrite`/`pread` and execute concurrently across non-overlapping download segments without
 * seeking or contending on a single writer thread.
 */
internal class FileChannelFileAccessor(
  path: String,
  private val ioDispatcher: CoroutineDispatcher,
) : FileAccessor {
  private val log = KetchLogger("FileAccessor")
  private val file = File(path)
  private val openLock = Any()

  @Volatile
  private var raf: RandomAccessFile? = null

  @Volatile
  private var channel: FileChannel? = null

  private fun getOrCreateChannel(): FileChannel {
    channel?.let { if (it.isOpen) return it }
    synchronized(openLock) {
      channel?.let { if (it.isOpen) return it }
      val parent = file.parentFile
      if (parent != null && !parent.exists()) {
        log.d { "Creating directories: $parent" }
        parent.mkdirs()
      }
      log.d { "Opening file channel: $file" }
      val openedRaf = RandomAccessFile(file, "rw")
      val openedChannel = openedRaf.channel
      raf = openedRaf
      channel = openedChannel
      return openedChannel
    }
  }

  override suspend fun writeAt(offset: Long, data: ByteArray) {
    if (data.isEmpty()) return
    withContext(ioDispatcher) {
      val ch = getOrCreateChannel()
      val buf = ByteBuffer.wrap(data)
      var pos = offset
      while (buf.hasRemaining()) {
        val written = ch.write(buf, pos)
        if (written <= 0) break
        pos += written
      }
    }
  }

  override suspend fun readAt(
    offset: Long,
    buffer: ByteArray,
    bufferOffset: Int,
    byteCount: Int,
  ): Int {
    if (byteCount == 0) return 0
    return withContext(ioDispatcher) {
      val ch = getOrCreateChannel()
      val buf = ByteBuffer.wrap(buffer, bufferOffset, byteCount)
      var total = 0
      var pos = offset
      while (buf.hasRemaining()) {
        val n = ch.read(buf, pos)
        if (n < 0) break
        if (n == 0) break
        total += n
        pos += n
      }
      if (total == 0) -1 else total
    }
  }

  override suspend fun flush() {
    withContext(ioDispatcher) {
      channel?.let { ch ->
        if (ch.isOpen) ch.force(false)
      }
    }
  }

  override fun close() {
    synchronized(openLock) {
      val ch = channel
      val r = raf
      channel = null
      raf = null
      if (ch != null) {
        log.d { "Closing file channel: $file" }
        runCatching { ch.close() }
      }
      if (r != null) {
        runCatching { r.close() }
      }
    }
  }

  override suspend fun delete() {
    withContext(ioDispatcher) {
      close()
      if (file.exists()) {
        log.d { "Deleting file: $file" }
        file.delete()
      }
    }
  }

  override suspend fun size(): Long = withContext(ioDispatcher) {
    channel?.takeIf { it.isOpen }?.size() ?: if (file.exists()) file.length() else 0L
  }

  override suspend fun preallocate(size: Long) {
    if (size < 0) return
    log.d { "Preallocating $size bytes: $file" }
    withContext(ioDispatcher) {
      val ch = getOrCreateChannel()
      val current = ch.size()
      when {
        size > current -> {
          // Extend via a single sparse byte write at size - 1 to support >2 GB files safely.
          val oneByte = ByteBuffer.wrap(byteArrayOf(0))
          var pos = size - 1
          while (oneByte.hasRemaining()) {
            val written = ch.write(oneByte, pos)
            if (written <= 0) break
            pos += written
          }
        }
        size < current -> ch.truncate(size)
      }
    }
  }
}
