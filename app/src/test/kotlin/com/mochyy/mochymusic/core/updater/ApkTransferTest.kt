package com.mochyy.mochymusic.core.updater

import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ApkTransferTest {
    @Test fun updateSpaceAndDigest() {
        assertEquals(1024L * 1024 + 300L, requiredUpdateSpace(500, 200))
        assertEquals(1024L * 1024 + 600L, requiredUpdateSpace(500, 0, 100))
        val file = File.createTempFile("apk", ".tmp")
        try {
            file.writeText("abc")
            val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
            assertTrue(matchesReleaseDigest(file, hash))
            file.appendText("d")
            assertFalse(matchesReleaseDigest(file, hash))
            assertFalse(matchesReleaseDigest(file, "oops"))
        } finally { file.delete() }
    }
    @Test fun deltaPath() {
        val apk = "https://github.com/SosnovskiyBogdan/SWAG/releases/download/v11.2.0/SWAG-11.2.0.apk"
        check(deltaMirror(apk, "11.1.0") == "https://raw.githubusercontent.com/SosnovskiyBogdan/SWAG/v11.2.0/apk/from-11.1.0.swagd")
        check(deltaMirror(apk, "../x") == null)
        check(deltaMirror(apk.replace("github.com","example.org"), "11.1.0") == null)
    }
    private val url = "https://github.com/SosnovskiyBogdan/SWAG/releases/download/v10.5.5/SWAG-10.5.5.apk"
    private val bytes = ByteArray(4096) { it.toByte() }
    private fun response(payload: ByteArray, range: String? = null) = object : HttpURLConnection(URI.create(this@ApkTransferTest.url).toURL()) {
        override fun connect() {}
        override fun usingProxy() = false
        override fun disconnect() {}
        override fun getResponseCode() = if (range == null) 200 else 206
        override fun getHeaderField(name: String?) = range
        override fun getInputStream() = payload.inputStream()
    }

    @Test fun switchAfterTruncation() = runBlocking {
        val file = File.createTempFile("apk", ".part")
        try {
            val offsets = mutableListOf<Long>()
            transferApk(url, file, 4096L, 5000L, {}) { link, start ->
                offsets.add(start)
                if (link == url) response(bytes.copyOf(100))
                else response(bytes.copyOfRange(100,4096), "bytes 100-4095/4096")
            }
            assertEquals(listOf(0L, 100L), offsets)
            assertArrayEquals(bytes, file.readBytes())
        } finally { file.delete() }
    }

    @Test fun badRangeIsRejectedAndFullResponseReplacesPartial() = runBlocking {
        val file = File.createTempFile("apk", ".part")
        try {
            file.writeBytes(ByteArray(80))
            var calls = 0
            transferApk(url, file, 4096L, 5000L, {}) { _, start ->
                assertEquals(80L, start)
                if (++calls == 1) response(bytes, "bytes 0-4095/4096") else response(bytes)
            }
            assertEquals(2, calls)
            assertArrayEquals(bytes, file.readBytes())
        } finally { file.delete() }
    }

    @Test fun rangeRejectedByBothHostsRestartsCleanly() = runBlocking {
        val file = File.createTempFile("apk", ".part")
        try {
            file.writeBytes(ByteArray(80))
            val offsets = mutableListOf<Long>()
            transferApk(url, file, 4096L, 5000L, {}) { _, start ->
                offsets.add(start)
                if (start != 0L) throw java.io.IOException("416")
                response(bytes)
            }
            assertEquals(listOf(80L, 80L, 0L), offsets)
            assertArrayEquals(bytes, file.readBytes())
        } finally { file.delete() }
    }

    @Test fun betaRetriesWithoutStableMirror() = runBlocking {
        val beta = url.replace("10.5.5", "12.0.BETA")
        assertNull(mirrorFor(beta))
        val file = File.createTempFile("apk", ".part")
        try {
            file.writeBytes(ByteArray(80))
            val offsets = mutableListOf<Long>()
            transferApk(beta, file, 4096L, 5000L, {}) { route, offset ->
                assertEquals(beta, route)
                offsets.add(offset)
                if (offset > 0) throw java.io.IOException("416")
                response(bytes)
            }
            assertEquals(listOf(80L, 0L), offsets)
            assertArrayEquals(bytes, file.readBytes())
        } finally { file.delete() }
    }

    @Test fun restrictMirrorToRelease() {
        assertNull(mirrorFor("$url?x"))
        assertNull(mirrorFor(url.replace("SWAG/", "other/")))
        assertEquals("https://raw.githubusercontent.com/SosnovskiyBogdan/SWAG/v10.5.5/apk/SWAG-10.5.5.apk",mirrorFor(url))
    }
}
