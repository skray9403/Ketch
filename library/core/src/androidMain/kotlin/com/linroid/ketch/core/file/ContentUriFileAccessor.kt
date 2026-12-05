package com.linroid.ketch.core.file

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.system.ErrnoException
import android.system.Os
import com.linroid.ketch.api.log.KetchLogger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * [FileAccessor] for Android content URIs (e.g. SAF documents).
 *
 * Uses atomic positional [Os.pwrite] and [Os.pread] so multiple download segments can write
 * concurrently without contending on a single-threaded `lseek` lock. No `DocumentFile` dependency.
 *
 * @param dispatcher dispatcher for blocking I/O operations
 */
internal class ContentUriFileAccessor(
  private val context: Context,
  private val uri: Uri,
  private val dispatcher: CoroutineDispatcher,
) : FileAccessor {

  private val log = KetchLogger("FileAccessor")

  private val pfd = context.contentResolver.openFileDescriptor(uri, "rw")
  private val fileDescriptor = pfd?.fileDescriptor
    ?: throw IOException(
      "Failed to open file descriptor for Uri=$uri; " +
        "the Uri may be invalid or permissions may be missing.",
    )

  init {
    log.d { "Opened file descriptor for uri: $uri" }
  }

  override suspend fun writeAt(offset: Long, data: ByteArray) {
    if (data.isEmpty()) return
    withContext(dispatcher) {
      var byteOffset = 0
      var byteCount = data.size
      var fileOffset = offset
      try {
        while (byteCount > 0) {
          val bytesWritten =
            Os.pwrite(fileDescriptor, data, byteOffset, byteCount, fileOffset)
          if (bytesWritten <= 0) {
            throw IOException("Os.pwrite returned $bytesWritten at offset $fileOffset")
          }
          byteCount -= bytesWritten
          byteOffset += bytesWritten
          fileOffset += bytesWritten
        }
      } catch (e: ErrnoException) {
        throw IOException(e.message).apply { initCause(e) }
      }
    }
  }

  override suspend fun readAt(
    offset: Long,
    buffer: ByteArray,
    bufferOffset: Int,
    byteCount: Int,
  ): Int = withContext(dispatcher) {
    if (byteCount == 0) return@withContext 0
    try {
      val read = Os.pread(fileDescriptor, buffer, bufferOffset, byteCount, offset)
      if (read == 0) -1 else read
    } catch (e: ErrnoException) {
      throw IOException(e.message).apply { initCause(e) }
    }
  }

  override suspend fun flush() {
    withContext(dispatcher) {
      fileDescriptor.sync()
    }
  }

  override fun close() {
    log.d { "Closing uri: $uri" }
    pfd?.close()
  }

  override suspend fun delete() {
    withContext(dispatcher) {
      close()
      log.d { "Deleting document: $uri" }
      DocumentsContract.deleteDocument(context.contentResolver, uri)
    }
  }

  override suspend fun size(): Long = withContext(dispatcher) {
    Os.fstat(fileDescriptor).st_size
  }

  override suspend fun preallocate(size: Long) {
    if (size < 0) return
    if (size == 0L) {
      withContext(dispatcher) { Os.ftruncate(fileDescriptor, 0) }
      return
    }
    log.d { "Preallocating $size bytes for uri: $uri" }
    writeAt(size - 1, byteArrayOf(0))
  }
}
