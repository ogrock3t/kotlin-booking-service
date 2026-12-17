package ru.booking.user

import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Component
class UserKeys(settings: UserSettings) {
    private val pepper =
        Files.readAllBytes(Path.of(settings.pepperFile)).also {
            require(it.size == 32) { "USER_KEY_PEPPER_FILE must contain exactly 32 random bytes" }
        }
    private val mac = ThreadLocal.withInitial { Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(pepper, algorithm)) } }
    private val random = ThreadLocal.withInitial(::SecureRandom)
    private val format = Regex("[A-Za-z0-9_-]{32,128}")

    fun valid(key: String) = format.matches(key)

    fun newKey(): String = encode(ByteArray(32).also(random.get()::nextBytes))

    fun newSession(): String = encode(ByteArray(32).also(random.get()::nextBytes), SESSION_PREFIX)

    fun isSession(key: String) = key.startsWith(SESSION_PREFIX)

    fun enrollmentKey(id: UUID): String = encode(sign("enrollment", id.toString()))

    fun profileFingerprint(data: ProfileData): ByteArray = sign("profile", "${data.name}\u0000${data.email}")

    fun hash(key: String): ByteArray = sign("auth", key)

    fun legacyHash(key: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())

    private fun sign(
        purpose: String,
        text: String,
    ): ByteArray = mac.get().doFinal("$purpose\u0000$text".toByteArray())

    private fun encode(bytes: ByteArray, prefix: String = "bk_u_"): String =
        prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private companion object {
        const val SESSION_PREFIX = "bk_s_"
    }
}
