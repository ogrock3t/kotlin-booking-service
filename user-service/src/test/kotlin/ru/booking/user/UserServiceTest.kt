package ru.booking.user

import jakarta.validation.Validation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.Answers
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import ru.booking.shared.ConflictException
import ru.booking.shared.ValidationException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class UserServiceTest {
    @TempDir
    lateinit var temporary: Path

    private val repository = mock(UserRepository::class.java)
    private val database =
        mock(UserDatabase::class.java) { invocation ->
            if (invocation.method.name == "read" || invocation.method.name == "write") {
                invocation.getArgument<() -> Any?>(0)()
            } else {
                Answers.RETURNS_DEFAULTS.answer(invocation)
            }
        }
    private val settings = mock(UserSettings::class.java)

    @Test
    fun `validation rejects unsafe names email without a dotted domain and oversized pages`() {
        withService { users, _ ->
            assertThrows(ValidationException::class.java) { users.create("Alice\nAdmin", "alice@example.com", null) }
            assertThrows(ValidationException::class.java) { users.create("Alice", "alice@localhost", null) }
            assertThrows(ValidationException::class.java) { users.list(0, null, 101) }
            assertThrows(ValidationException::class.java) { users.list(100_001, null) }
            assertThrows(ValidationException::class.java) { users.list(1, 10) }
            assertNull(users.findByKey("short"))
            verifyNoInteractions(repository)
        }
    }

    @Test
    fun `stale versions and writes to non-participants are rejected under lock`() {
        withService { users, _ ->
            val participant = User(1, "Alice", "alice@example.com", ProfileRole.PARTICIPANT, true, 2)
            `when`(repository.find(1, true)).thenReturn(participant)
            assertThrows(ConflictException::class.java) { users.update(1, "Alice", "alice@example.com", 1) }
            `when`(repository.find(1, true)).thenReturn(participant.copy(role = ProfileRole.UNKNOWN))
            assertThrows(ConflictException::class.java) { users.rotate(1) }
        }
    }

    @Test
    fun `enrollment keys are prefixed deterministic and domain-separated`() {
        withService { _, keys ->
            val id = UUID.randomUUID()
            val key = keys.enrollmentKey(id)
            assertTrue(key.startsWith("bk_u_"))
            assertEquals(key, keys.enrollmentKey(id))
            assertFalse(keys.hash(key).contentEquals(keys.legacyHash(key)))
            assertFalse(keys.newKey() == keys.newKey())
        }
    }

    private fun withService(test: (UserService, UserKeys) -> Unit) {
        val pepper = Files.write(temporary.resolve("pepper"), ByteArray(32) { 4 })
        `when`(settings.pepperFile).thenReturn(pepper.toString())
        `when`(settings.pageSize).thenReturn(10)
        `when`(settings.maxPageOffset).thenReturn(10_000)
        `when`(settings.demoAdminEmail).thenReturn("")
        `when`(settings.demoClientEmail).thenReturn("")
        val keys = UserKeys(settings)
        Validation.buildDefaultValidatorFactory().use { factory ->
            test(UserService(repository, database, keys, factory.validator, settings), keys)
        }
    }
}
