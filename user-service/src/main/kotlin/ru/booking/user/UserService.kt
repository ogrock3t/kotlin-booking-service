package ru.booking.user

import jakarta.validation.Validator
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.postgresql.util.PSQLException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import ru.booking.shared.ConflictException
import ru.booking.shared.NotFoundException
import ru.booking.shared.ValidationException
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

data class ProfileData(
    @field:NotBlank @field:Size(max = 100) val name: String,
    @field:NotBlank @field:Size(max = 254) @field:Email val email: String,
)

data class UserPage(val content: List<User>, val page: Int, val size: Int, val hasNext: Boolean)

enum class BootstrapResult { CREATED, EXISTING, MISSING_KEY, EMAIL_IN_USE }

class DuplicateEmailException : RuntimeException("Email is already in use")

class UserSession(val user: User, val token: String)

@Service
class UserService(
    private val repository: UserRepository,
    private val database: UserDatabase,
    private val keys: UserKeys,
    private val validator: Validator,
    private val settings: UserSettings,
) {
    private val passwords = UserPasswords()
    private val demoAccounts = mapOf(
        "admin" to (canonicalEmail(settings.demoAdminEmail) to ProfileRole.ADMIN),
        "client" to (canonicalEmail(settings.demoClientEmail) to ProfileRole.PARTICIPANT),
    ).filterValues { (email, _) -> email.isNotEmpty() }

    fun find(id: Long): User {
        requireId(id)
        return database.read { requireUser(id) }
    }

    fun findByKey(apiKey: String): User? {
        if (!keys.valid(apiKey)) return null
        val hash = keys.hash(apiKey)
        if (keys.isSession(apiKey)) {
            database.read { repository.findBySession(hash) }?.let { return it }
        }
        val legacyHash = keys.legacyHash(apiKey)
        val (user, legacy) =
            database.read {
                repository.findActiveByKeyHash(hash, 2)?.let { return@read it to false }
                repository.findActiveByKeyHash(legacyHash, 1)?.let { it to true }
            } ?: return null
        if (user.role == ProfileRole.UNKNOWN) return null
        if (!legacy) return user
        return database.write {
            repository.migrateActiveKey(legacyHash, hash) ?: repository.findActiveByKeyHash(hash, 2)
        }
    }

    fun signIn(login: String, password: String): UserSession? {
        val name = canonicalEmail(login)
        val demo = demoAccounts[name]
        val email = demo?.first ?: name
        if (email.length !in 1..254 || (!isRegularPassword(password) && (demo == null || name != password))) return null
        val digest = database.read { repository.passwordDigest(email) }
        if (!passwords.matches(password, digest) || digest == null) return null
        return database.write {
            // Serialize issuance with password changes, email changes and deactivation.
            val user = repository.lockByEmail(email) ?: return@write null
            if (!user.active || user.role == ProfileRole.UNKNOWN ||
                (demo != null && user.role != demo.second) ||
                !MessageDigest.isEqual(digest, repository.passwordDigest(email))
            ) {
                return@write null
            }
            val token = keys.newSession()
            repository.createSession(user.id, keys.hash(token))
            UserSession(user, token)
        }
    }

    fun setPassword(id: Long, password: String) {
        requireId(id)
        val demo = demoAccounts[password].takeUnless { isRegularPassword(password) }
        if (!isRegularPassword(password) && demo == null) {
            throw ValidationException("Password must contain 12 to 128 characters")
        }
        val digest = passwords.hash(password)
        database.write {
            val user = requireUser(id, lock = true)
            if (!user.active) throw ConflictException("User $id is inactive")
            if (demo != null && demo != (user.email to user.role)) {
                throw ValidationException("Password must contain 12 to 128 characters")
            }
            repository.setPassword(id, digest)
            repository.clearSessions(id)
        }
    }

    fun list(
        page: Int,
        afterId: Long?,
        pageSize: Int = settings.pageSize,
    ): UserPage {
        val offset = page.toLong() * pageSize
        if (pageSize !in 1..100 || page < 0 || offset > settings.maxPageOffset ||
            (afterId != null && (afterId < 0 || page != 0))
        ) {
            throw ValidationException("Invalid pagination. Use afterId for deep pagination")
        }
        val rows = database.read { repository.list(pageSize + 1, offset, afterId ?: 0) }
        return UserPage(rows.take(pageSize), page, pageSize, rows.size > pageSize)
    }

    fun create(
        name: String,
        email: String,
        idempotencyKey: String?,
    ): UserEnrollment {
        val data = profileData(name, email)
        val creationId = idempotencyKey?.let(::creationId)
        return handleEmailConflict {
            database.write {
                if (creationId == null) {
                    val apiKey = keys.newKey()
                    UserEnrollment(repository.create(data, ProfileRole.PARTICIPANT, keys.hash(apiKey)), apiKey)
                } else {
                    enroll(data, creationId)
                }
            }
        }
    }

    private fun enroll(
        data: ProfileData,
        id: UUID,
    ): UserEnrollment {
        repository.lock("users/enrollment/$id")
        val apiKey = keys.enrollmentKey(id)
        val fingerprint = keys.profileFingerprint(data)
        val digest = keys.hash(apiKey)
        val existing = repository.findEnrollment(id)
        if (existing == null) {
            return UserEnrollment(repository.create(data, ProfileRole.PARTICIPANT, digest, id, fingerprint), apiKey)
        }
        if (!MessageDigest.isEqual(existing.fingerprint, fingerprint)) {
            throw ConflictException("Idempotency-Key was used with different user data")
        }
        if (!existing.user.active || !MessageDigest.isEqual(existing.keyHash, digest)) {
            throw ConflictException("The original enrollment key is no longer active")
        }
        return UserEnrollment(existing.user, apiKey)
    }

    fun update(
        id: Long,
        name: String,
        email: String,
        expectedVersion: Long,
    ): User {
        requireId(id)
        if (expectedVersion <= 0) throw ValidationException("A positive profile version is required")
        val data = profileData(name, email)
        return handleEmailConflict {
            database.write {
                val user = requireParticipant(id, "changed")
                if (!user.active) throw ConflictException("User $id is inactive")
                if (user.version != expectedVersion) throw ConflictException("User $id has changed. Reload the profile and retry")
                repository.update(id, data)
            }
        }
    }

    fun deactivate(id: Long) {
        requireId(id)
        database.write {
            if (requireParticipant(id, "deactivated").active) {
                repository.deactivate(id)
                repository.clearSessions(id)
            }
        }
    }

    fun rotate(id: Long): UserEnrollment {
        requireId(id)
        return database.write {
            if (!requireParticipant(id, "given a new key").active) throw ConflictException("User $id is inactive")
            val apiKey = keys.newKey()
            UserEnrollment(repository.rotateKey(id, keys.hash(apiKey)), apiKey)
        }
    }

    fun bootstrapAdmin(
        name: String,
        email: String,
        apiKey: String,
    ): BootstrapResult {
        val data = profileData(name, email)
        if (apiKey.isNotBlank() && !keys.valid(apiKey)) throw ValidationException("Invalid bootstrap API key format")
        if (database.read(repository::hasAdmin)) return BootstrapResult.EXISTING
        if (apiKey.isBlank()) return BootstrapResult.MISSING_KEY
        return try {
            handleEmailConflict {
                database.write {
                    repository.lock("users/bootstrap")
                    if (repository.hasAdmin()) {
                        BootstrapResult.EXISTING
                    } else {
                        repository.create(data, ProfileRole.ADMIN, keys.hash(apiKey))
                        BootstrapResult.CREATED
                    }
                }
            }
        } catch (_: DuplicateEmailException) {
            BootstrapResult.EMAIL_IN_USE
        }
    }

    fun rotateAdminKey(
        email: String,
        apiKey: String,
    ): Boolean {
        if (!keys.valid(apiKey)) throw ValidationException("A valid USER_ADMIN_API_KEY is required for administrator key rotation")
        val canonicalEmail = email.trim(::isEdgeSpace).lowercase(Locale.ROOT)
        return database.write {
            val admin = repository.lockByEmail(canonicalEmail)
            if (admin?.role != ProfileRole.ADMIN || !admin.active) {
                throw ValidationException("USER_ADMIN_EMAIL must identify an active administrator for rotation")
            }
            val hash = keys.hash(apiKey)
            if (repository.findActiveByKeyHash(hash, 2)?.id == admin.id) return@write false
            repository.rotateKey(admin.id, hash)
            true
        }
    }

    private fun requireParticipant(
        id: Long,
        operation: String,
    ): User {
        val user = requireUser(id, lock = true)
        if (user.role != ProfileRole.PARTICIPANT) throw ConflictException("Only participant profiles can be $operation")
        return user
    }

    private fun requireUser(
        id: Long,
        lock: Boolean = false,
    ): User = repository.find(id, lock) ?: throw NotFoundException("User $id not found")

    private fun requireId(id: Long) {
        if (id <= 0) throw ValidationException("User ID must be positive")
    }

    private fun profileData(
        name: String,
        email: String,
    ): ProfileData {
        val data = ProfileData(name.trim(::isEdgeSpace), email.trim(::isEdgeSpace).lowercase(Locale.ROOT))
        val invalid = validator.validate(data).mapTo(sortedSetOf()) { it.propertyPath.toString() }
        if (data.name.any(::isUnsafeNameCharacter)) invalid += "name"
        val domain = data.email.substringAfterLast('@', "")
        if ('.' !in domain || domain.endsWith('.')) invalid += "email"
        if (invalid.isNotEmpty()) throw ValidationException("Invalid user fields: ${invalid.joinToString()}")
        return data
    }

    private fun isEdgeSpace(char: Char): Boolean =
        char.isWhitespace() || Character.isSpaceChar(char) || char == '\u200B' || char == '\uFEFF'

    private fun canonicalEmail(value: String): String = value.trim(::isEdgeSpace).lowercase(Locale.ROOT)

    private fun isRegularPassword(password: String): Boolean = password.length in 12..128 && password.isNotBlank()

    private fun isUnsafeNameCharacter(char: Char): Boolean =
        char.isISOControl() || Character.getType(char) in
            setOf(
                Character.FORMAT.toInt(), Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt(),
            )

    private fun creationId(value: String): UUID {
        val id = runCatching { UUID.fromString(value) }.getOrNull()
        if (id == null || !id.toString().equals(value, ignoreCase = true)) {
            throw ValidationException("Idempotency-Key must be a UUID")
        }
        return id
    }

    private fun <T> handleEmailConflict(operation: () -> T): T {
        try {
            return operation()
        } catch (error: DataIntegrityViolationException) {
            val violation =
                generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<PSQLException>().firstOrNull()
            if (violation?.serverErrorMessage?.constraint == "uq_users_email") throw DuplicateEmailException()
            throw error
        }
    }
}
