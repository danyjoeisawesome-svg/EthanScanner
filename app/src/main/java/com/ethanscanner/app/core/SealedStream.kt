package com.ethanscanner.app.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class WrongPassword : IOException("Wrong password, or the backup file is damaged.")

/** Password-protected stream for backups. AES-256-GCM in 256 KB pieces, so size is not limited by memory. */
object SealedStream {
    private val MAGIC = "ETHANBK1".toByteArray()
    private const val ROUNDS = 310_000
    private const val PIECE = 256 * 1024

    private fun key(password: CharArray, salt: ByteArray, rounds: Int) = SecretKeySpec(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password, salt, rounds, 256)).encoded, "AES")

    // The key is unique per file (random salt), so a plain counter is a safe nonce.
    private fun cipher(mode: Int, key: SecretKeySpec, n: Long, last: Boolean) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(n).array()))
        updateAAD(byteArrayOf(if (last) 1 else 0))
    }

    fun writer(raw: OutputStream, password: CharArray): OutputStream {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val out = DataOutputStream(raw)
        out.write(MAGIC); out.write(salt); out.writeInt(ROUNDS)
        val key = key(password, salt, ROUNDS)
        return object : OutputStream() {
            private val buf = ByteArray(PIECE); private var used = 0; private var n = 0L; private var closed = false
            private fun flushPiece(last: Boolean) {
                val sealed = cipher(Cipher.ENCRYPT_MODE, key, n++, last).doFinal(buf, 0, used)
                out.writeByte(if (last) 1 else 0); out.writeInt(sealed.size); out.write(sealed); used = 0
            }
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                var o = off; var left = len
                while (left > 0) {
                    if (used == PIECE) flushPiece(false)
                    val k = minOf(left, PIECE - used)
                    System.arraycopy(b, o, buf, used, k); used += k; o += k; left -= k
                }
            }
            override fun close() { if (!closed) { closed = true; flushPiece(true); out.close() } }
        }
    }

    /** Every piece is authenticated before use; a cut-off file fails instead of ending early. */
    fun reader(raw: InputStream, password: CharArray): InputStream {
        val src = DataInputStream(raw)
        val head = ByteArray(MAGIC.size); val salt = ByteArray(16)
        val rounds = try { src.readFully(head); src.readFully(salt); src.readInt() } catch (e: IOException) { throw IOException("This is not an EthanScanner backup.") }
        if (!head.contentEquals(MAGIC) || rounds !in 100_000..2_000_000) throw IOException("This is not an EthanScanner backup.")
        val key = key(password, salt, rounds)
        return object : InputStream() {
            private var buf = ByteArray(0); private var at = 0; private var n = 0L; private var last = false
            private fun more(): Boolean {
                while (at == buf.size) {
                    if (last) return false
                    try {
                        val flag = src.readByte().toInt() == 1; val size = src.readInt()
                        if (size !in 16..PIECE + 16) throw WrongPassword()
                        val sealed = ByteArray(size); src.readFully(sealed)
                        buf = cipher(Cipher.DECRYPT_MODE, key, n++, flag).doFinal(sealed); at = 0; last = flag
                    } catch (e: Exception) { throw WrongPassword() }
                }
                return true
            }
            override fun read(): Int = if (more()) buf[at++].toInt() and 255 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (!more()) return -1
                val k = minOf(len, buf.size - at); System.arraycopy(buf, at, b, off, k); at += k; return k
            }
            override fun close() = src.close()
        }
    }
}
