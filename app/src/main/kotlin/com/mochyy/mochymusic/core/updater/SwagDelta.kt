package com.mochyy.mochymusic.core.updater

import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal suspend fun restoreSwagApk(base: File, delta: File, output: File, size: Long, expected: String) {
    require(size in 1L..(250L * 1024 * 1024) && delta.length() < size)
    val digest = MessageDigest.getInstance("SHA-256")
    val bytes = ByteArray(65536)
    DataInputStream(delta.inputStream().buffered()).use { input ->
        require(input.readInt() == 0x53574731)
        val sourceHash = ByteArray(32)
        input.readFully(sourceHash)
        RandomAccessFile(base, "r").use { file ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = file.read(bytes)
                if (n < 0) break
                digest.update(bytes, 0, n)
            }
            require(digest.digest().contentEquals(sourceHash))
            var remaining = size
            var commands = 0
            output.outputStream().buffered().use { out ->
                while (remaining > 0) {
                    require(++commands <= 100000)
                    val offset = input.readInt()
                    var length = input.readInt()
                    require(length > 0 && length.toLong() <= remaining)
                    require(offset == -1 || (offset >= 0 && offset.toLong() + length <= file.length()))
                    if (offset >= 0) file.seek(offset.toLong())
                    while (length > 0) {
                        currentCoroutineContext().ensureActive()
                        val n = minOf(length, bytes.size)
                        if (offset < 0) input.readFully(bytes, 0, n) else file.readFully(bytes, 0, n)
                        out.write(bytes, 0, n)
                        digest.update(bytes, 0, n)
                        length -= n
                        remaining -= n
                    }
                }
                require(input.read() == -1)
            }
            require(digest.digest().joinToString("") { "%02x".format(it) } == expected)
        }
    }
}
