package ru.booking.user

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal class UserPasswords {
    private val random = SecureRandom()
    private val dummyDigest = ByteArray(SALT_BYTES + HASH_BITS / Byte.SIZE_BITS).also(random::nextBytes)

    fun hash(password: String): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        return salt + derive(password, salt)
    }

    fun matches(password: String, digest: ByteArray?): Boolean {
        val expected = digest ?: dummyDigest
        val salt = expected.copyOfRange(0, SALT_BYTES)
        return MessageDigest.isEqual(salt + derive(password, salt), expected) && digest != null
    }

    private fun derive(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, HASH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256
        private const val ITERATIONS = 600_000
    }
}
