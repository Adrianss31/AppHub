package io.github.adrianss31.apphub.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Authenticated encryption for `.apphub` archives:
 * Format:
 * - 4 bytes magic: "AHUB"
 * - 1 byte version: 0x01
 * - 16 bytes salt
 * - 12 bytes GCM IV
 * - 4 bytes big-endian PBKDF2 iteration count
 * - AES-256-GCM ciphertext + 16-byte authentication tag
 */
object ArchiveCrypto {

    private val MAGIC = byteArrayOf('A'.code.toByte(), 'H'.code.toByte(), 'U'.code.toByte(), 'B'.code.toByte())
    private const val VERSION: Byte = 1
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val DEFAULT_ITERATIONS = 120_000
    private const val BUFFER_SIZE = 32 * 1024

    fun encryptFile(sourceFile: File, output: OutputStream, passphrase: String) {
        require(passphrase.isNotEmpty()) { "La password non può essere vuota" }
        FileInputStream(sourceFile).use { input ->
            encryptStream(input, output, passphrase)
        }
    }

    fun encryptBytes(plain: ByteArray, passphrase: String): ByteArray {
        val baos = ByteArrayOutputStream()
        ByteArrayInputStream(plain).use { input ->
            encryptStream(input, baos, passphrase)
        }
        return baos.toByteArray()
    }

    fun openEncryptingStream(output: OutputStream, passphrase: String): OutputStream {
        require(passphrase.isNotEmpty()) { "La password non può essere vuota" }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(rng::nextBytes)
        val iv = ByteArray(IV_BYTES).also(rng::nextBytes)
        val key = deriveKey(passphrase, salt, DEFAULT_ITERATIONS)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))

        val headerOut = DataOutputStream(output)
        headerOut.write(MAGIC)
        headerOut.writeByte(VERSION.toInt())
        headerOut.write(salt)
        headerOut.write(iv)
        headerOut.writeInt(DEFAULT_ITERATIONS)
        headerOut.flush()

        return object : OutputStream() {
            private var closed = false
            private val oneByte = ByteArray(1)

            override fun write(b: Int) {
                oneByte[0] = b.toByte()
                write(oneByte, 0, 1)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len <= 0) return
                val outBytes = cipher.update(b, off, len)
                if (outBytes != null && outBytes.isNotEmpty()) {
                    output.write(outBytes)
                }
            }

            override fun flush() {
                output.flush()
            }

            override fun close() {
                if (closed) return
                closed = true
                try {
                    val finalBlock = cipher.doFinal()
                    if (finalBlock != null && finalBlock.isNotEmpty()) {
                        output.write(finalBlock)
                    }
                    output.flush()
                } finally {
                    output.close()
                }
            }
        }
    }

    fun encryptStream(input: InputStream, output: OutputStream, passphrase: String) {
        require(passphrase.isNotEmpty()) { "La password non può essere vuota" }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(rng::nextBytes)
        val iv = ByteArray(IV_BYTES).also(rng::nextBytes)
        val key = deriveKey(passphrase, salt, DEFAULT_ITERATIONS)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))

        val headerOut = DataOutputStream(output)
        headerOut.write(MAGIC)
        headerOut.writeByte(VERSION.toInt())
        headerOut.write(salt)
        headerOut.write(iv)
        headerOut.writeInt(DEFAULT_ITERATIONS)
        headerOut.flush()

        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            val encryptedChunk = cipher.update(buffer, 0, read)
            if (encryptedChunk != null && encryptedChunk.isNotEmpty()) {
                output.write(encryptedChunk)
            }
        }
        val finalBlock = cipher.doFinal()
        if (finalBlock != null && finalBlock.isNotEmpty()) {
            output.write(finalBlock)
        }
        output.flush()
    }

    fun decryptToFile(input: InputStream, destFile: File, passphrase: String) {
        require(passphrase.isNotEmpty()) { "Inserisci la password del backup" }
        destFile.parentFile?.mkdirs()
        val tmp = File(destFile.parentFile, "${destFile.name}.dec_tmp")
        tmp.delete()
        try {
            FileOutputStream(tmp).use { out ->
                decryptStream(input, out, passphrase)
                out.fd.sync()
            }
            if (destFile.exists()) destFile.delete()
            if (!tmp.renameTo(destFile)) {
                tmp.copyTo(destFile, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    fun decryptBytes(encrypted: ByteArray, passphrase: String): ByteArray {
        val baos = ByteArrayOutputStream()
        ByteArrayInputStream(encrypted).use { input ->
            decryptStream(input, baos, passphrase)
        }
        return baos.toByteArray()
    }

    fun decryptStream(input: InputStream, output: OutputStream, passphrase: String) {
        require(passphrase.isNotEmpty()) { "Inserisci la password del backup" }
        val dataIn = DataInputStream(input)
        val magic = ByteArray(4)
        dataIn.readFully(magic)
        if (!magic.contentEquals(MAGIC)) {
            throw IOException("File non valido: non è un archivio AppHub (.apphub)")
        }
        val version = dataIn.readByte()
        if (version != VERSION) {
            throw IOException("Versione archivio non supportata: $version")
        }
        val salt = ByteArray(SALT_BYTES)
        dataIn.readFully(salt)
        val iv = ByteArray(IV_BYTES)
        dataIn.readFully(iv)
        val iterations = dataIn.readInt()
        if (iterations !in 10_000..2_000_000) {
            throw IOException("Parametri di cifratura non validi")
        }

        val key = deriveKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))

        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = dataIn.read(buffer)
            if (read <= 0) break
            val decryptedChunk = cipher.update(buffer, 0, read)
            if (decryptedChunk != null && decryptedChunk.isNotEmpty()) {
                output.write(decryptedChunk)
            }
        }
        try {
            val finalBlock = cipher.doFinal()
            if (finalBlock != null && finalBlock.isNotEmpty()) {
                output.write(finalBlock)
            }
            output.flush()
        } catch (e: Exception) {
            throw IOException("Password errata o file danneggiato", e)
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val bytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }
}
