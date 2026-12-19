package com.hisaabkitaab.lock

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The PIN is never stored, only a salted, slow hash of it (PBKDF2 with HMAC-SHA256). The stored
 * text carries its own method, rounds and salt, so a later version can raise the rounds and still
 * check PINs saved by this one: `pbkdf2-sha256:<rounds>:<salt>:<hash>` (salt and hash in Base64).
 *
 * A 4 to 8 digit PIN has few possible values, so the hash only slows down someone who copied the
 * database; what protects the app itself is [Throttle]. Pure, so it is tested on the JVM.
 */
object PinHash {
    private const val METHOD = "pbkdf2-sha256"
    const val ROUNDS = 200_000
    private const val SALT_BYTES = 16
    private const val HASH_BITS = 256

    /** A new stored form of [pin], with a fresh random salt. */
    fun create(pin: String, rounds: Int = ROUNDS, random: SecureRandom = SecureRandom()): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        return listOf(METHOD, rounds.toString(), b64(salt), b64(derive(pin, salt, rounds))).joinToString(":")
    }

    /** Whether [pin] is the one [stored] was made from. False for unreadable stored text. */
    fun matches(pin: String, stored: String): Boolean {
        val parts = stored.split(':')
        if (parts.size != 4 || parts[0] != METHOD) return false
        val rounds = parts[1].toIntOrNull()?.takeIf { it in 1..10_000_000 } ?: return false
        val salt = unb64(parts[2]) ?: return false
        val expected = unb64(parts[3]) ?: return false
        return MessageDigest.isEqual(derive(pin, salt, rounds), expected) // constant time
    }

    private fun derive(pin: String, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, rounds, HASH_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().withoutPadding().encodeToString(bytes)
    private fun unb64(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text)
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** What a PIN must be: 4 to 8 digits. */
object PinRules {
    const val MIN = 4
    const val MAX = 8

    fun problem(pin: String): String? = when {
        pin.any { !it.isDigit() } -> "A PIN is digits only"
        pin.length < MIN -> "Use at least $MIN digits"
        pin.length > MAX -> "Use at most $MAX digits"
        else -> null
    }
}

/**
 * How long to wait after wrong PINs. The first [FREE_TRIES] wrong tries cost nothing; then each
 * wrong try makes you wait, starting at 30 seconds and doubling up to 15 minutes. A right PIN
 * clears it. Calm on purpose: never wipes data, never locks you out for good.
 */
object Throttle {
    const val FREE_TRIES = 4
    const val FIRST_WAIT_SECONDS = 30L
    const val MAX_WAIT_SECONDS = 15 * 60L

    /** Seconds to wait after the [failures]th wrong PIN in a row. */
    fun waitAfter(failures: Int): Long {
        if (failures <= FREE_TRIES) return 0
        val doublings = (failures - FREE_TRIES - 1).coerceAtMost(10)
        return (FIRST_WAIT_SECONDS shl doublings).coerceAtMost(MAX_WAIT_SECONDS)
    }

    /**
     * Seconds still to wait at [nowMillis] for a wait that ends at [untilMillis]. A wait longer
     * than the longest possible one means the phone's clock went back; it is cut to the longest.
     */
    fun remaining(untilMillis: Long, nowMillis: Long): Long {
        if (untilMillis <= nowMillis) return 0
        val ms = (untilMillis - nowMillis).coerceAtMost(MAX_WAIT_SECONDS * 1000)
        return (ms + 999) / 1000
    }
}
