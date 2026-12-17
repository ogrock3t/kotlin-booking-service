package ru.booking.user

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.util.UUID

enum class ProfileRole { PARTICIPANT, ADMIN, UNKNOWN }

data class User(val id: Long, val name: String, val email: String, val role: ProfileRole, val active: Boolean, val version: Long)

class UserEnrollment(val user: User, val apiKey: String)

data class EnrollmentRecord(val user: User, val fingerprint: ByteArray, val keyHash: ByteArray)

@Repository
class UserRepository(private val jdbc: JdbcClient) {
    private val profileMapper =
        RowMapper { row, _ ->
            val role = row.getString("role")
            User(
                row.getLong("id"),
                row.getString("name"),
                row.getString("email"),
                ProfileRole.entries.firstOrNull { it.name == role } ?: ProfileRole.UNKNOWN,
                row.getBoolean("active"),
                row.getLong("version"),
            )
        }

    fun find(
        id: Long,
        lock: Boolean = false,
    ): User? {
        val locking = if (lock) " FOR UPDATE" else ""
        return jdbc.sql("SELECT * FROM users WHERE id = :id$locking")
            .param("id", id).query(profileMapper).optional().orElse(null)
    }

    fun findActiveByKeyHash(
        keyHash: ByteArray,
        scheme: Int,
    ): User? =
        jdbc.sql("SELECT * FROM users WHERE api_key_hash = :hash AND key_scheme = :scheme AND active")
            .param("hash", keyHash).param("scheme", scheme)
            .query(profileMapper).optional().orElse(null)

    fun lockByEmail(email: String): User? =
        jdbc.sql("SELECT * FROM users WHERE email = :email FOR UPDATE").param("email", email)
            .query(profileMapper).optional().orElse(null)

    fun passwordDigest(email: String): ByteArray? =
        jdbc.sql("SELECT password_digest FROM users WHERE email = :email AND active AND password_digest IS NOT NULL")
            .param("email", email).query { row, _ -> row.getBytes("password_digest") }.optional().orElse(null)

    fun setPassword(id: Long, digest: ByteArray) {
        jdbc.sql("UPDATE users SET password_digest = :digest WHERE id = :id")
            .param("id", id).param("digest", digest).update()
    }

    fun createSession(userId: Long, tokenHash: ByteArray) {
        jdbc.sql(
            "INSERT INTO user_sessions (user_id, token_hash, expires_at) VALUES (:id, :hash, now() + interval '8 hours')",
        ).param("id", userId).param("hash", tokenHash).update()
        jdbc.sql("DELETE FROM user_sessions WHERE expires_at <= now()").update()
    }

    fun findBySession(tokenHash: ByteArray): User? =
        jdbc.sql(
            """
            SELECT u.* FROM users u JOIN user_sessions s ON u.id = s.user_id
            WHERE s.token_hash = :hash AND s.expires_at > now() AND u.active
            """.trimIndent(),
        ).param("hash", tokenHash).query(profileMapper).optional().orElse(null)

    fun clearSessions(id: Long) {
        jdbc.sql("DELETE FROM user_sessions WHERE user_id = :id").param("id", id).update()
    }

    fun migrateActiveKey(
        legacyHash: ByteArray,
        newHash: ByteArray,
    ): User? =
        jdbc.sql(
            """
            UPDATE users SET api_key_hash = :newHash, key_scheme = 2
            WHERE api_key_hash = :legacyHash AND key_scheme = 1 AND active
            RETURNING *
            """.trimIndent(),
        ).param("newHash", newHash).param("legacyHash", legacyHash).query(profileMapper).optional().orElse(null)

    fun list(
        limit: Int,
        offset: Long,
        afterId: Long,
    ): List<User> =
        jdbc.sql("SELECT * FROM users WHERE id > :afterId ORDER BY id LIMIT :limit OFFSET :offset")
            .param("limit", limit).param("offset", offset).param("afterId", afterId)
            .query(profileMapper).list()

    fun findEnrollment(id: UUID): EnrollmentRecord? =
        jdbc.sql("SELECT * FROM users WHERE creation_id = :id").param("id", id)
            .query { row, index ->
                EnrollmentRecord(
                    checkNotNull(profileMapper.mapRow(row, index)),
                    row.getBytes("creation_fingerprint"),
                    row.getBytes("api_key_hash"),
                )
            }.optional().orElse(null)

    fun create(
        data: ProfileData,
        role: ProfileRole,
        keyHash: ByteArray,
        creationId: UUID? = null,
        fingerprint: ByteArray? = null,
    ): User {
        require(role != ProfileRole.UNKNOWN)
        return jdbc.sql(
            """
            INSERT INTO users (name, email, role, api_key_hash, key_scheme, creation_id, creation_fingerprint)
            VALUES (:name, :email, :role, :hash, 2, :creationId, :fingerprint)
            RETURNING *
            """.trimIndent(),
        )
            .param("name", data.name).param("email", data.email).param("role", role.name).param("hash", keyHash)
            .param("creationId", creationId).param("fingerprint", fingerprint)
            .query(profileMapper).single()
    }

    fun update(
        id: Long,
        data: ProfileData,
    ): User =
        jdbc.sql(
            """
            UPDATE users SET name = :name, email = :email, version = version + 1, updated_at = clock_timestamp()
            WHERE id = :id RETURNING *
            """.trimIndent(),
        )
            .param("id", id).param("name", data.name).param("email", data.email).query(profileMapper).single()

    fun deactivate(id: Long) {
        jdbc.sql("UPDATE users SET active = false, version = version + 1, updated_at = clock_timestamp() WHERE id = :id")
            .param("id", id).update()
    }

    fun rotateKey(
        id: Long,
        keyHash: ByteArray,
    ): User =
        jdbc.sql(
            """
            UPDATE users SET api_key_hash = :hash, key_scheme = 2, version = version + 1, updated_at = clock_timestamp()
            WHERE id = :id RETURNING *
            """.trimIndent(),
        ).param("id", id).param("hash", keyHash).query(profileMapper).single()

    fun lock(key: String) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", key).query().listOfRows()
    }

    fun hasAdmin(): Boolean = jdbc.sql("SELECT EXISTS (SELECT 1 FROM users WHERE role = 'ADMIN')").query(Boolean::class.java).single()
}
