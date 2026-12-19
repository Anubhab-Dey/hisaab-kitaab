package com.hisaabkitaab.backup

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** SHA-256 helpers. A hash is always 64 lowercase hex characters. */
object Sha256 {
    private val HEX = Regex("[0-9a-f]{64}")

    fun isValid(hash: String): Boolean = HEX.matches(hash)

    fun of(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    fun of(file: File): String = file.inputStream().use { copy(it, Discard).sha256 }

    /** OutputStream.nullOutputStream() needs Android 13; this works on 8. */
    private object Discard : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    /**
     * Copies [input] to [output] while hashing it. Stops with [TooLargeException] as soon as more
     * than [limit] bytes arrive, so a file can never be bigger than the backup said it was.
     */
    fun copy(input: InputStream, output: OutputStream, limit: Long = Long.MAX_VALUE): Hashed {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            size += n
            if (size > limit) throw TooLargeException()
            digest.update(buffer, 0, n)
            output.write(buffer, 0, n)
        }
        return Hashed(digest.digest().toHex(), size)
    }

    data class Hashed(val sha256: String, val size: Long)

    class TooLargeException : Exception("More bytes than expected")

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
