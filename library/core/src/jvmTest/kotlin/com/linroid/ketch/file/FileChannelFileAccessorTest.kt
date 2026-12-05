package com.linroid.ketch.file

import com.linroid.ketch.core.file.FileChannelFileAccessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class FileChannelFileAccessorTest {

  @Test
  fun concurrentMultiSegmentWritesPreserveEveryByte() = runTest {
    val dir = Files.createTempDirectory("ketch-fc-test").toFile()
    val target = File(dir, "nested/sub/payload.bin")
    val accessor = FileChannelFileAccessor(target.absolutePath, Dispatchers.IO)
    val segmentCount = 8
    val segmentSize = 65_536
    val totalSize = (segmentCount * segmentSize).toLong()

    try {
      accessor.preallocate(totalSize)
      assertEquals(totalSize, accessor.size())

      (0 until segmentCount).map { seg ->
        async(Dispatchers.IO) {
          val block = ByteArray(segmentSize) { idx -> ((seg * 31 + idx) and 0xFF).toByte() }
          accessor.writeAt(seg.toLong() * segmentSize, block)
        }
      }.awaitAll()

      accessor.flush()
      assertEquals(totalSize, accessor.size())

      val expected = ByteArray(segmentCount * segmentSize) { i ->
        val seg = i / segmentSize
        val idx = i % segmentSize
        ((seg * 31 + idx) and 0xFF).toByte()
      }
      val actual = ByteArray(expected.size)
      var offset = 0
      while (offset < actual.size) {
        val n = accessor.readAt(offset.toLong(), actual, offset, actual.size - offset)
        if (n <= 0) break
        offset += n
      }
      assertEquals(expected.size, offset)
      assertContentEquals(expected, actual)
    } finally {
      accessor.delete()
      dir.deleteRecursively()
    }
  }
}
