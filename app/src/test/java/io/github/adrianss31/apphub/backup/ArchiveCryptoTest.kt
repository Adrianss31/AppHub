package io.github.adrianss31.apphub.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class ArchiveCryptoTest {

    @Test
    fun encryptDecryptRoundtrip() {
        val plain = "AppHub secret payload 12345!".repeat(100).toByteArray()
        val encrypted = ArchiveCrypto.encryptBytes(plain, "super-secret-pass")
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
}
