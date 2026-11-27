package io.github.adrianss31.apphub.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class ArchiveCryptoTest {

    @Test
    fun encryptDecryptRoundtrip() {
        val plain = "AppHub secret payload 12345!".repeat(100).toByteArray()
        val encrypted = ArchiveCrypto.encryptBytes(plain, "super-secret-pass")
        assertEquals(2.toByte(), encrypted[4])
        val decrypted = ArchiveCrypto.decryptBytes(encrypted, "super-secret-pass")
        assertArrayEquals(plain, decrypted)
    }

    @Test
    fun openEncryptingStreamRoundtrip() {
        val plain = "Streaming multi-chunk payload 0123456789abcdef".repeat(2000).toByteArray()
        val out = ByteArrayOutputStream()
        ArchiveCrypto.openEncryptingStream(out, "stream-pass").use { enc ->
            enc.write(plain, 0, 1234)
            enc.write(plain, 1234, plain.size - 1234)
        }
        val decrypted = ArchiveCrypto.decryptBytes(out.toByteArray(), "stream-pass")
        assertArrayEquals(plain, decrypted)
    }

    @Test
    fun multiChunkRoundtripOverTwoAndHalfMegabytes() {
        val size = 2 * ArchiveCrypto.DEFAULT_CHUNK_SIZE + 512 * 1024 + 37
        val plain = ByteArray(size) { i -> ((i * 31) xor (i ushr 7)).toByte() }
        val out = ByteArrayOutputStream(size + 4096)
        ArchiveCrypto.openEncryptingStream(out, "large-backup-pass").use { enc ->
            var offset = 0
            while (offset < plain.size) {
                val len = minOf(65536, plain.size - offset)
                enc.write(plain, offset, len)
                offset += len
            }
        }
        val decrypted = ArchiveCrypto.decryptBytes(out.toByteArray(), "large-backup-pass")
        assertArrayEquals(plain, decrypted)
    }

    @Test
    fun exactChunkBoundaryAndEmptyPayloadsRoundtrip() {
        val exactChunk = ByteArray(ArchiveCrypto.DEFAULT_CHUNK_SIZE) { (it % 251).toByte() }
        val decChunk = ArchiveCrypto.decryptBytes(
            ArchiveCrypto.encryptBytes(exactChunk, "boundary-pass"),
            "boundary-pass",
        )
        assertArrayEquals(exactChunk, decChunk)

        val empty = ByteArray(0)
        val decEmpty = ArchiveCrypto.decryptBytes(
            ArchiveCrypto.encryptBytes(empty, "empty-pass"),
            "empty-pass",
        )
        assertArrayEquals(empty, decEmpty)
    }

    @Test
    fun wrongPassphraseThrows() {
        val encrypted = ArchiveCrypto.encryptBytes("hello".toByteArray(), "right-pass")
        assertThrows(IOException::class.java) {
            ArchiveCrypto.decryptBytes(encrypted, "wrong-pass")
        }
    }

    @Test
    fun tamperedCiphertextThrows() {
        val encrypted = ArchiveCrypto.encryptBytes("hello world".toByteArray(), "pass")
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 0xFF).toByte()
        assertThrows(IOException::class.java) {
            ArchiveCrypto.decryptBytes(encrypted, "pass")
        }
    }

    @Test
    fun tamperedMiddleChunkThrows() {
        val size = ArchiveCrypto.DEFAULT_CHUNK_SIZE + 64 * 1024
        val plain = ByteArray(size) { (it and 0xFF).toByte() }
        val encrypted = ArchiveCrypto.encryptBytes(plain, "tamper-pass")
        // Header (41B) + 1st chunk payload puts offset inside chunk #0 ciphertext
        val targetIndex = 41 + 1024
        encrypted[targetIndex] = (encrypted[targetIndex].toInt() xor 0x5A).toByte()
        assertThrows(IOException::class.java) {
            ArchiveCrypto.decryptBytes(encrypted, "tamper-pass")
        }
    }

    @Test
    fun truncatedArchiveThrows() {
        val size = ArchiveCrypto.DEFAULT_CHUNK_SIZE + 32 * 1024
        val plain = ByteArray(size) { (it and 0xFF).toByte() }
        val encrypted = ArchiveCrypto.encryptBytes(plain, "trunc-pass")
        val truncated = encrypted.copyOf(encrypted.size - 10)
        assertThrows(IOException::class.java) {
            ArchiveCrypto.decryptBytes(truncated, "trunc-pass")
        }
    }

    @Test
    fun legacyV1ArchiveRemainsDecryptable() {
        val plain = "Legacy AppHub v1 archive compatibility payload".repeat(20).toByteArray()
        val pass = "legacy-pass"
        val rng = SecureRandom()
        val salt = ByteArray(16).also(rng::nextBytes)
        val iv = ByteArray(12).also(rng::nextBytes)
        val iterations = 10_000
        val keySpec = SecretKeySpec(
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(pass.toCharArray(), salt, iterations, 256))
                .encoded,
            "AES",
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
        }
        val ciphertext = cipher.doFinal(plain)
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeBytes("AHUB")
            writeByte(1)
            write(salt)
            write(iv)
            writeInt(iterations)
            write(ciphertext)
            flush()
        }
        val decrypted = ArchiveCrypto.decryptBytes(out.toByteArray(), pass)
        assertArrayEquals(plain, decrypted)
    }
}
