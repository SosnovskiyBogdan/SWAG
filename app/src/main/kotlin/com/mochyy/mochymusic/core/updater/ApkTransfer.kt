package com.mochyy.mochymusic.core.updater

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun mirrorFor(url: String): String? {
    val prefix = "https://github.com/SosnovskiyBogdan/SWAG/releases/download/v"
    if (!url.startsWith(prefix)) return null
    val version = url.removePrefix(prefix).substringBefore('/')
    if (!Regex("""\d+\.\d+\.\d+""").matches(version) || url != "$prefix$version/SWAG-$version.apk") return null
    return "https://raw.githubusercontent.com/SosnovskiyBogdan/SWAG/v$version/apk/SWAG-$version.apk"
}

internal fun requiredUpdateSpace(size: Long, partial: Long, patch: Long = 0L): Long {
    require(size in 1..(250L * 1024 * 1024) && patch in 0..size)
    return size - partial.coerceIn(0L, size) + patch + 1024 * 1024
}

internal fun matchesReleaseDigest(file: File, expected: String?): Boolean {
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
    url: String, file: File, size: Long, limit: Long, progress: (Float) -> Unit,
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
                val code = conn.responseCode
                if (code != 200 && code != 206) throw IOException("HTTP $code")
                val resume = code == 206
                if (resume && (offset == 0L || conn.getHeaderField("Content-Range") != "bytes $offset-${size-1}/$size")) {
                    throw IOException("Некорректный диапазон APK")
                }
                val start = if (resume) offset else 0L
                val total = if (size > 0) size else conn.contentLengthLong
                if (total > limit) throw IOException("Слишком большой APK")
                if (start > 0 && total > 0) progress((start.toFloat() / total).coerceAtMost(0.99f))
                var sampleStart = System.nanoTime()
                var sampleBytes = start
                var reported = 0L
                var written = start
                conn.inputStream.use { input ->
                    FileOutputStream(file, resume).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            written += n
                            if (written > limit || (total > 0 && written > total)) throw IOException("Неверный размер APK")
                            output.write(buffer, 0, n)
                            if (written == total) return
                            val now = System.nanoTime()
                            if (total > 0 && now - reported > 100_000_000L) {
                                progress((written.toFloat() / total).coerceAtMost(0.99f))
                                reported = now
                            }
                            // Check recent throughput so a fast first burst cannot hide a stalled route.
                            if (attempt == 0 && routes.size == 3 && now - sampleStart >= 4_000_000_000L) {
                                if ((written - sampleBytes) * 1e9 / (now - sampleStart) < 150_000 &&
                                    total - written > 1024 * 1024) throw IOException("Медленный источник APK")
                                sampleStart = now
                                sampleBytes = written
                            }
                        }
                    }
                }
                if (written == 0L || (total > 0 && written != total)) throw IOException("Загрузка APK прервана")
                return
            } finally {
                conn.disconnect()
            }
        } catch (e: IOException) {
            if (attempt == routes.lastIndex) throw e
        }
    }
}

internal fun deltaMirror(apk: String, base: String): String? {
    if (!Regex("""\d+\.\d+\.\d+""").matches(base)) return null
    val folder = mirrorFor(apk)?.substringBeforeLast('/') ?: return null
    return "$folder/from-$base.swagd"
}
