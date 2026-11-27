package io.github.adrianss31.apphub.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Authenticated encryption/decryption for `.apphub` backup archives.
 *
 * Format v2 (chunked AES-256-GCM, 1 MB chunks, constant ~2 MB RAM for arbitrary sizes):
 * `[4B MAGIC="AHUB"][1B VERSION=2][16B salt][12B baseIv][4B iterations][4B chunkSize]`
 * followed by 1..N frames:
 * `[4B cipherLen][1B flags (0x00 normal, 0x01 final)][cipherLen bytes ciphertext+16B GCM tag]`
 *
 * Format v1 (legacy single-stream AES-256-GCM) remains supported on decryption.
 */
object ArchiveCrypto {

    private val MAGIC = byteArrayOf(
        'A'.code.toByte(),
        'H'.code.toByte(),
        'U'.code.toByte(),
        'B'.code.toByte(),
    )
    private const val VERSION_V1: Byte = 1
    private const val VERSION_V2: Byte = 2
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = 16
    private const val DEFAULT_ITERATIONS = 120_000
    private const val BUFFER_SIZE = 32 * 1024
    internal const val DEFAULT_CHUNK_SIZE = 1024 * 1024 // 1 MB
    private const val MIN_CHUNK_SIZE = 1024
    private const val MAX_CHUNK_SIZE = 16 * 1024 * 1024
    private const val FLAG_NORMAL: Byte = 0
    private const val FLAG_FINAL: Byte = 1

    fun encryptFile(sourceFile: File, output: OutputStream, passphrase: String) {
        FileInputStream(sourceFile).use { input ->
            encryptStream(input, output, passphrase)
        }
    }

    fun encryptBytes(plain: ByteArray, passphrase: String): ByteArray {
        val out = ByteArrayOutputStream(plain.size + 128)
        encryptStream(ByteArrayInputStream(plain), out, passphrase)
        return out.toByteArray()
    }

    fun openEncryptingStream(output: OutputStream, passphrase: String): OutputStream {
        require(passphrase.isNotEmpty()) { "Passphrase cannot be empty" }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(rng::nextBytes)
        val baseIv = ByteArray(IV_BYTES).also(rng::nextBytes)
        val keySpec = deriveKey(passphrase, salt, DEFAULT_ITERATIONS)

        val headerOut = ByteArrayOutputStream(48)
        DataOutputStream(headerOut).apply {
            write(MAGIC)
            writeByte(VERSION_V2.toInt())
            write(salt)
            write(baseIv)
            writeInt(DEFAULT_ITERATIONS)
            writeInt(DEFAULT_CHUNK_SIZE)
            flush()
        }
        output.write(headerOut.toByteArray())

        return ChunkedGcmOutputStream(
            delegate = output,
            keySpec = keySpec,
            baseIv = baseIv,
            chunkSize = DEFAULT_CHUNK_SIZE,
        )
    }

    fun encryptStream(input: InputStream, output: OutputStream, passphrase: String) {
        openEncryptingStream(output, passphrase).use { chunkedOut ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                if (read > 0) chunkedOut.write(buf, 0, read)
            }
        }
    }

    fun decryptToFile(input: InputStream, destFile: File, passphrase: String) {
        FileOutputStream(destFile).use { out ->
            decryptStream(input, out, passphrase)
        }
    }

    fun decryptBytes(encrypted: ByteArray, passphrase: String): ByteArray {
        val out = ByteArrayOutputStream(encrypted.size)
        decryptStream(ByteArrayInputStream(encrypted), out, passphrase)
        return out.toByteArray()
    }

    fun decryptStream(input: InputStream, output: OutputStream, passphrase: String) {
        require(passphrase.isNotEmpty()) { "Passphrase cannot be empty" }
        val dis = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        try {
            dis.readFully(magic)
        } catch (_: EOFException) {
            throw IOException("File archivio vuoto o non valido")
        }
        if (!magic.contentEquals(MAGIC)) {
            throw IOException("Formato archivio AppHub non valido")
        }
        val version = dis.readByte()
        if (version != VERSION_V1 && version != VERSION_V2) {
            throw IOException("Versione archivio non supportata: $version")
        }
        val salt = ByteArray(SALT_BYTES).also { dis.readFully(it) }
        val baseIv = ByteArray(IV_BYTES).also { dis.readFully(it) }
        val iterations = dis.readInt()
        require(iterations in 10_000..2_000_000) { "Numero iterazioni non valido" }

        val keySpec = deriveKey(passphrase, salt, iterations)

        if (version == VERSION_V1) {
            decryptV1(dis, output, keySpec, baseIv)
        } else {
            val chunkSize = dis.readInt()
            if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) {
                throw IOException("Dimensione blocco non valida: $chunkSize")
            }
            decryptV2(dis, output, keySpec, baseIv, chunkSize)
        }
    }

    private fun decryptV1(
        input: InputStream,
        output: OutputStream,
        keySpec: SecretKeySpec,
        iv: ByteArray,
    ) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        CipherInputStream(input, cipher).use { cis ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = cis.read(buf)
                if (read < 0) break
                if (read > 0) output.write(buf, 0, read)
            }
        }
        output.flush()
    }

    private fun decryptV2(
        dis: DataInputStream,
        output: OutputStream,
        keySpec: SecretKeySpec,
        baseIv: ByteArray,
        chunkSize: Int,
    ) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        var cipherBuf = ByteArray(chunkSize + GCM_TAG_BYTES + 64)
        var plainBuf = ByteArray(chunkSize + 64)
        var chunkIndex = 0L
        var sawFinal = false

        while (true) {
            val cipherLen = try {
                dis.readInt()
            } catch (_: EOFException) {
                throw IOException("Archivio .apphub incompleto o troncato")
            }
            val flags = try {
                dis.readByte()
            } catch (_: EOFException) {
                throw IOException("Archivio .apphub incompleto o troncato")
            }
            if (flags != FLAG_NORMAL && flags != FLAG_FINAL) {
                throw IOException("Flag blocco non valido: $flags")
            }
            if (cipherLen < GCM_TAG_BYTES || cipherLen > chunkSize + 64) {
                throw IOException("Lunghezza blocco non valida: $cipherLen")
            }
            if (cipherLen > cipherBuf.size) {
                cipherBuf = ByteArray(cipherLen)
            }
            try {
                dis.readFully(cipherBuf, 0, cipherLen)
            } catch (_: EOFException) {
                throw IOException("Archivio .apphub incompleto o troncato")
            }

            val nonce = deriveChunkNonce(baseIv, chunkIndex)
            val plainLen = try {
                cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, nonce))
                cipher.updateAAD(buildChunkAad(chunkIndex, flags))

                val neededPlain = cipher.getOutputSize(cipherLen)
                if (neededPlain > plainBuf.size) {
                    plainBuf = ByteArray(neededPlain)
                }
                cipher.doFinal(cipherBuf, 0, cipherLen, plainBuf, 0)
            } catch (e: GeneralSecurityException) {
                throw IOException("Password errata o blocco archivio danneggiato", e)
            }
            if (plainLen > 0) {
                output.write(plainBuf, 0, plainLen)
            }
            chunkIndex++
            if (flags == FLAG_FINAL) {
                sawFinal = true
                break
            }
        }

        if (!sawFinal || dis.read() != -1) {
            throw IOException("Archivio .apphub corrotto o troncato")
        }
        output.flush()
    }

    private fun deriveChunkNonce(baseIv: ByteArray, chunkIndex: Long): ByteArray {
        val nonce = baseIv.copyOf()
        var v = chunkIndex
        for (i in 11 downTo 4) {
            nonce[i] = (nonce[i].toInt() xor (v and 0xFF).toInt()).toByte()
            v = v ushr 8
        }
        return nonce
    }

    private fun buildChunkAad(chunkIndex: Long, flags: Byte): ByteArray {
        val aad = ByteArray(9)
        var v = chunkIndex
        for (i in 7 downTo 0) {
            aad[i] = (v and 0xFF).toByte()
            v = v ushr 8
        }
        aad[8] = flags
        return aad
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private class ChunkedGcmOutputStream(
        private val delegate: OutputStream,
        private val keySpec: SecretKeySpec,
        private val baseIv: ByteArray,
        private val chunkSize: Int,
    ) : OutputStream() {

        private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        private val plainBuf = ByteArray(chunkSize)
        private var outBuf = ByteArray(chunkSize + GCM_TAG_BYTES + 64)
        private val frameHeader = ByteArray(5)
        private var buffered = 0
        private var chunkIndex = 0L
        private var closed = false

        override fun write(b: Int) {
            ensureOpen()
            plainBuf[buffered++] = b.toByte()
            if (buffered == chunkSize) {
                emitChunk(final = false)
            }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            ensureOpen()
            if (off < 0 || len < 0 || off + len > b.size) {
                throw IndexOutOfBoundsException("off=$off len=$len size=${b.size}")
            }
            var cursor = off
            var remaining = len
            while (remaining > 0) {
                val space = chunkSize - buffered
                val copyLen = minOf(space, remaining)
                System.arraycopy(b, cursor, plainBuf, buffered, copyLen)
                buffered += copyLen
                cursor += copyLen
                remaining -= copyLen
                if (buffered == chunkSize) {
                    emitChunk(final = false)
                }
            }
        }

        override fun flush() {
            if (!closed) {
                delegate.flush()
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            try {
                emitChunk(final = true)
                delegate.flush()
            } finally {
                delegate.close()
            }
        }

        private fun emitChunk(final: Boolean) {
            val flags = if (final) FLAG_FINAL else FLAG_NORMAL
            val nonce = deriveChunkNonce(baseIv, chunkIndex)
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, nonce))
            cipher.updateAAD(buildChunkAad(chunkIndex, flags))

            val neededOut = cipher.getOutputSize(buffered)
            if (neededOut > outBuf.size) {
                outBuf = ByteArray(neededOut)
            }
            val cipherLen = cipher.doFinal(plainBuf, 0, buffered, outBuf, 0)

            frameHeader[0] = ((cipherLen ushr 24) and 0xFF).toByte()
            frameHeader[1] = ((cipherLen ushr 16) and 0xFF).toByte()
            frameHeader[2] = ((cipherLen ushr 8) and 0xFF).toByte()
            frameHeader[3] = (cipherLen and 0xFF).toByte()
            frameHeader[4] = flags

            delegate.write(frameHeader)
            if (cipherLen > 0) {
                delegate.write(outBuf, 0, cipherLen)
            }
            buffered = 0
            chunkIndex++
        }

        private fun ensureOpen() {
            if (closed) throw IOException("Stream cifrato già chiuso")
        }
    }
}
