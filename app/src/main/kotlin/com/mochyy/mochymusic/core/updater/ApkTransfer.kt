package com.mochyy.mochymusic.core.updater

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection

internal fun mirrorFor(url: String): String? {
    val prefix = "https://github.com/SosnovskiyBogdan/SWAG/releases/download/v"
    if (!url.startsWith(prefix)) return null
    val version = url.removePrefix(prefix).substringBefore('/')
    if (!Regex("""\d+\.\d+\.\d+""").matches(version) || url != "$prefix$version/SWAG-$version.apk") return null
    return "https://raw.githubusercontent.com/SosnovskiyBogdan/SWAG/v$version/apk/SWAG-$version.apk"
}

internal fun requiredUpdateSpace(
    size: Long,
    partial: Long,
    patch: Long = 0L,
): Long {
    require(size in 1..(250L * 1024 * 1024) && patch in 0..size)
    return size - partial.coerceIn(0L, size) + patch + 1024 * 1024
}

internal fun matchesReleaseDigest(
    file: File,
    expected: String?,
): Boolean {
    if (expected == null) return true // Older releases only have an APK signature.
    if (!expected.matches(Regex("[a-fA-F0-9]{64}"))) return false
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }.equals(expected, ignoreCase = true)
}

internal suspend fun transferApk(
    url: String,
    file: File,
    size: Long,
    limit: Long,
    progress: (Float) -> Unit,
    open: (String, Long) -> HttpURLConnection,
) {
    require(size <= limit)
    val routes = listOfNotNull(url, mirrorFor(url), url)
    val buffer = ByteArray(64 * 1024)
    for ((attempt, route) in routes.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (size > 0 && file.length() == size) return
        // A server can reject all range requests. The final attempt must be a clean GET.
        val offset = if (attempt == routes.lastIndex) 0L else file.length().takeIf { it in 1 until size } ?: 0L
        try {
            val conn = open(route, offset)
            try {
                conn.saveApk(file, offset, size, limit, buffer, attempt == 0 && routes.size == 3, progress)
                return
            } finally {
                conn.disconnect()
            }
        } catch (e: IOException) {
            if (attempt == routes.lastIndex) throw e
        }
    }
}

private fun HttpURLConnection.responseStart(
    offset: Long,
    size: Long,
): Long {
    val code = responseCode
    if (code == HttpURLConnection.HTTP_OK) return 0L
    if (code != HttpURLConnection.HTTP_PARTIAL) throw IOException("HTTP $code")
    if (offset == 0L || getHeaderField("Content-Range") != "bytes $offset-${size - 1}/$size") {
        throw IOException("Некорректный диапазон APK")
    }
    return offset
}

private suspend fun HttpURLConnection.saveApk(
    file: File,
    offset: Long,
    size: Long,
    limit: Long,
    buffer: ByteArray,
    monitorSpeed: Boolean,
    progress: (Float) -> Unit,
) {
    val start = responseStart(offset, size)
    val total = if (size > 0) size else contentLengthLong
    if (total > limit) throw IOException("Слишком большой APK")
    val tracker = TransferProgress(start, total, monitorSpeed, progress)
    if (start > 0) tracker.report(start)
    var written = start
    inputStream.use { input ->
        FileOutputStream(file, start > 0).use { output ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                written += n
                if (written > limit || (total > 0 && written > total)) throw IOException("Неверный размер APK")
                output.write(buffer, 0, n)
                if (written == total) return
                tracker.update(written)
            }
        }
    }
    if (written == 0L || (total > 0 && written != total)) throw IOException("Загрузка APK прервана")
}

private class TransferProgress(
    start: Long,
    private val total: Long,
    private val monitorSpeed: Boolean,
    private val progress: (Float) -> Unit,
) {
    private var sampleStart = System.nanoTime()
    private var sampleBytes = start
    private var reported = 0L

    fun report(written: Long) {
        if (total > 0) progress((written.toFloat() / total).coerceAtMost(0.99f))
    }

    fun update(written: Long) {
        val now = System.nanoTime()
        if (now - reported > REPORT_INTERVAL_NS) {
            report(written)
            reported = now
        }
        // Measure recent throughput so a fast first burst cannot hide a stalled route.
        val elapsed = now - sampleStart
        if (!monitorSpeed || elapsed < SAMPLE_INTERVAL_NS) return
        val bytesPerSecond = (written - sampleBytes) * 1e9 / elapsed
        if (bytesPerSecond < MIN_BYTES_PER_SECOND && total - written > MIN_REMAINING_BYTES) {
            throw IOException("Медленный источник APK")
        }
        sampleStart = now
        sampleBytes = written
    }

    private companion object {
        const val REPORT_INTERVAL_NS = 100_000_000L
        const val SAMPLE_INTERVAL_NS = 4_000_000_000L
        const val MIN_BYTES_PER_SECOND = 150_000
        const val MIN_REMAINING_BYTES = 1024 * 1024
    }
}

internal fun deltaMirror(
    apk: String,
    base: String,
): String? {
    if (!Regex("""\d+\.\d+\.\d+""").matches(base)) return null
    val folder = mirrorFor(apk)?.substringBeforeLast('/') ?: return null
    return "$folder/from-$base.swagd"
}
