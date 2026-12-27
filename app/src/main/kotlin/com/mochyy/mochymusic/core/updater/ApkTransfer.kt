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
        val offset = file.length().takeIf { it in 1 until size } ?: 0L
        try {
            val conn = open(route, offset)
            try {
                val resume = conn.responseCode == 206
                if (resume && (offset == 0L || conn.getHeaderField("Content-Range") != "bytes $offset-${size-1}/$size")) {
                    throw IOException("Некорректный диапазон APK")
                }
                val start = if (resume) offset else 0L
                val total = if (size > 0) size else conn.contentLengthLong
                if (total > limit) throw IOException("Слишком большой APK")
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
