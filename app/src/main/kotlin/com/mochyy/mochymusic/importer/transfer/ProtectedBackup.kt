package com.mochyy.mochymusic.importer.transfer

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Local compact backup v1. A fresh key per file, AES-GCM per bounded frame, monotonically
 * increasing nonce and a mandatory authenticated empty frame. Never import the temporary
 * plaintext until open() has verified the terminal frame and consumed the entire file.
 */
internal object ProtectedBackup {
    private const val CHUNK = 256 * 1024
    private val magic = "SWAGBAK1".toByteArray()

    private fun derive(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        try {
            val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return try { SecretKeySpec(encoded, "AES") } finally { encoded.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    private fun frame(mode: Int, key: SecretKey, index: Long, bytes: ByteArray, length: Int): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val nonce = ByteBuffer.allocate(12).putInt(1).putLong(index).array()
        cipher.init(mode, key, GCMParameterSpec(128, nonce))
        cipher.updateAAD(magic)
        return cipher.doFinal(bytes, 0, length)
    }

    fun seal(input: InputStream, output: OutputStream, password: CharArray) {
        require(password.size >= 12)
        val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val key = derive(password, salt)
        val writer = DataOutputStream(output)
        writer.write(magic)
        writer.write(salt)
        val buffer = ByteArray(CHUNK)
        var index = 0L
        while (true) {
            val size = input.read(buffer)
            if (size == 0) continue
            val sealed = frame(Cipher.ENCRYPT_MODE, key, index++, buffer, size.coerceAtLeast(0))
            writer.writeInt(sealed.size)
            writer.write(sealed)
            if (size < 0) break
        }
        writer.flush()
    }

    fun open(input: InputStream, output: OutputStream, password: CharArray) {
        val reader = DataInputStream(input)
        require(ByteArray(magic.size).also { reader.readFully(it) }.contentEquals(magic)) {
            "Неизвестный формат защищённой копии"
        }
        val salt = ByteArray(32).also { reader.readFully(it) }
        val key = derive(password, salt)
        val buffer = ByteArray(CHUNK + 16)
        var index = 0L
        while (true) {
            val length = reader.readInt()
            require(length in 16..buffer.size)
            reader.readFully(buffer, 0, length)
            val plain = frame(Cipher.DECRYPT_MODE, key, index++, buffer, length)
            if (plain.isEmpty()) {
                require(reader.read() == -1)
                return
            }
            output.write(plain)
        }
    }
}
