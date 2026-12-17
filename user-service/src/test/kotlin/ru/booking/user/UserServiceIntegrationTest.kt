package ru.booking.user

import io.grpc.ManagedChannel
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.health.v1.HealthCheckRequest
import io.grpc.health.v1.HealthCheckResponse.ServingStatus
import io.grpc.health.v1.HealthGrpc
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.awaitility.Awaitility.await
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import ru.booking.contract.users.v1.ListUsersRequest
import ru.booking.contract.users.v1.ResolveActorRequest
import ru.booking.contract.users.v1.SetPasswordRequest
import ru.booking.contract.users.v1.SignInRequest
import ru.booking.contract.users.v1.UpdateUserRequest
import ru.booking.contract.users.v1.UserCatalogGrpc
import ru.booking.contract.users.v1.UserCatalogGrpcKt.UserCatalogCoroutineStub
import ru.booking.contract.users.v1.UserData
import ru.booking.contract.users.v1.UserId
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

@Testcontainers
@Tag("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UserServiceIntegrationTest {
    private lateinit var context: ConfigurableApplicationContext
    private lateinit var tls: Path
    private lateinit var channel: ManagedChannel
    private lateinit var jdbc: JdbcTemplate
    private lateinit var dataSource: DataSource
    private lateinit var service: UserService
    private lateinit var stub: UserCatalogCoroutineStub

    @BeforeAll
    fun start() {
        tls = Files.createTempDirectory("user-service-test").resolve("tls")
        val script = Path.of("../docker/prepare-user-security.sh").toAbsolutePath().normalize()
        check(ProcessBuilder("sh", script.toString(), tls.toString()).inheritIO().start().waitFor() == 0)
        context =
            SpringApplicationBuilder(UserApplication::class.java)
                .properties("spring.config.name=user-application")
                .run(
                    "--spring.datasource.url=${postgres.jdbcUrl}",
                    "--spring.datasource.username=${postgres.username}",
                    "--spring.datasource.password=${postgres.password}",
                    "--app.user.grpc-port=0",
                    "--app.user.pepper-file=$tls/pepper",
                    "--app.user.tls.ca-file=$tls/ca.pem",
                    "--app.user.tls.certificate-file=$tls/server.pem",
                    "--app.user.tls.private-key-file=$tls/server-key.pem",
                    "--app.user.health-interval-millis=100",
                    "--app.user.db-budget-millis=2500",
                    "--app.user.page-size=2",
                )
        dataSource = context.getBean(DataSource::class.java)
        jdbc = JdbcTemplate(dataSource)
        service = context.getBean(UserService::class.java)
        channel = openChannel("booking")
        stub = UserCatalogCoroutineStub(channel)
    }

    @BeforeEach
    fun resetUsers() {
        jdbc.execute("TRUNCATE users, user_sessions")
    }

    @AfterAll
    fun stop() {
        if (::channel.isInitialized) channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS)
        if (::context.isInitialized) context.close()
        if (::tls.isInitialized) tls.parent.toFile().deleteRecursively()
    }

    @Test
    fun `parallel bootstrap creates one administrator and never promotes a participant`() {
        val adminKey = "test-bootstrap-key-1fefbc7d-fff2-443d-9aa7-85032bbc789c"
        service.create("Participant", "occupied@example.com", null)
        assertEquals(BootstrapResult.EMAIL_IN_USE, service.bootstrapAdmin("Admin", "occupied@example.com", adminKey))
        assertEquals(BootstrapResult.MISSING_KEY, service.bootstrapAdmin("Admin", "admin@example.com", "   "))
        Executors.newFixedThreadPool(4).use { tasks ->
            val results = tasks.invokeAll(List(4) { Callable { service.bootstrapAdmin("Admin", "admin@example.com", adminKey) } })
            assertEquals(1, results.count { it.get() == BootstrapResult.CREATED })
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users WHERE role='ADMIN'", Int::class.java))
        assertEquals(ProfileRole.ADMIN, service.findByKey(adminKey)?.role)
        val replacement = "test-bootstrap-key-3c8b76e3-ed86-4b61-9bb3-afe4fe4ca967"
        assertEquals(true, service.rotateAdminKey("admin@example.com", replacement))
        assertEquals(false, service.rotateAdminKey("admin@example.com", replacement))
        assertEquals(null, service.findByKey(adminKey))
        assertEquals(ProfileRole.ADMIN, service.findByKey(replacement)?.role)
    }

    @Test
    fun `migration preserves existing SHA keys and installs named constraints`() {
        val legacy =
            DriverManagerDataSource(
                postgres.jdbcUrl + (if ('?' in postgres.jdbcUrl) "&" else "?") + "currentSchema=legacy_users",
                postgres.username,
                postgres.password,
            )
        Flyway.configure().dataSource(legacy).schemas("legacy_users").locations("classpath:db/user").target("1").load().migrate()
        val token = "legacy-key-123456789012345678901234567890"
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))
        val legacyJdbc = JdbcTemplate(legacy)
        legacyJdbc.update("INSERT INTO users (name, email, role, api_key_hash) VALUES ('Legacy', 'legacy@example.com', 'ADMIN', ?)", hash)
        Flyway.configure().dataSource(legacy).schemas("legacy_users").locations("classpath:db/user").load().migrate()
        assertEquals(32, legacyJdbc.queryForObject("SELECT octet_length(api_key_hash) FROM users", Int::class.java))
        assertEquals(1, legacyJdbc.queryForObject("SELECT key_scheme FROM users", Int::class.java))
        jdbc.update(
            """
            INSERT INTO users (name, email, role, api_key_hash, key_scheme)
            SELECT name, email, role, api_key_hash, key_scheme FROM legacy_users.users
            """.trimIndent(),
        )
        assertEquals(ProfileRole.ADMIN, service.findByKey(token)?.role)
        assertEquals(2, jdbc.queryForObject("SELECT key_scheme FROM users WHERE email = 'legacy@example.com'", Int::class.java))
    }

    @Test
    fun `gRPC maps validation duplicates optimistic conflicts and key rotation`() {
        val creationId = UUID.randomUUID().toString()
        val input = data(" Alice ", " ALICE@example.com ").toBuilder().setIdempotencyKey(creationId).build()
        runBlocking {
            val created = stub.createUser(input)
            assertEquals(created, stub.createUser(input))
            assertEquals("alice@example.com", created.user.email)
            assertEquals(1L, created.user.version)
            val id = UserId.newBuilder().setId(created.user.id).build()
            val stored = jdbc.queryForObject("SELECT encode(api_key_hash,'hex') FROM users WHERE id = ?", String::class.java, id.id)
            assertNotEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(created.apiKey.toByteArray())), stored)
            status(Status.Code.ALREADY_EXISTS) { stub.createUser(data("Other", "alice@example.com")) }
            status(Status.Code.INVALID_ARGUMENT) { stub.updateUser(UpdateUserRequest.newBuilder().setId(id.id).build()) }
            val changed =
                UpdateUserRequest.newBuilder().setId(
                    id.id,
                ).setData(data("Alice B", "alice@example.com")).setExpectedVersion(1).build()
            assertEquals(2L, stub.updateUser(changed).version)
            status(Status.Code.FAILED_PRECONDITION) { stub.updateUser(changed) }
            status(Status.Code.FAILED_PRECONDITION) { stub.createUser(input.toBuilder().setName("Changed").build()) }
            val rotated = stub.rotateUserKey(id)
            status(Status.Code.UNAUTHENTICATED) { stub.resolveActor(key(created.apiKey)) }
            assertEquals(id.id, stub.resolveActor(key(rotated.apiKey)).id)
            stub.deactivateUser(id)
            stub.deactivateUser(id)
            status(Status.Code.UNAUTHENTICATED) { stub.resolveActor(key(rotated.apiKey)) }
            status(Status.Code.NOT_FOUND) { stub.getUser(UserId.newBuilder().setId(Long.MAX_VALUE).build()) }
        }
    }

    @Test
    fun `password sign in issues a session for the profile and changing it invalidates that session`() = runBlocking {
        val created = stub.createUser(data("Mobile user", "mobile@example.com"))
        val login = SignInRequest.newBuilder().setLogin(" MOBILE@example.com ").setPassword("Local test password").build()
        val password = SetPasswordRequest.newBuilder().setId(created.user.id)

        status(Status.Code.UNAUTHENTICATED) { stub.signIn(login) }
        status(Status.Code.INVALID_ARGUMENT) { stub.setPassword(password.setPassword("client").build()) }
        stub.setPassword(password.setPassword(login.password).build())
        val session = stub.signIn(login)
        assertEquals(created.user.id, session.actor.id)
        assertEquals(session.actor, stub.resolveActor(key(session.token)))
        status(Status.Code.UNAUTHENTICATED) { stub.signIn(login.toBuilder().setPassword("Incorrect password").build()) }

        val replacement = "New local test password"
        stub.setPassword(password.setPassword(replacement).build())
        status(Status.Code.UNAUTHENTICATED) { stub.resolveActor(key(session.token)) }
        assertEquals(session.actor, stub.resolveActor(key(created.apiKey)))
        status(Status.Code.UNAUTHENTICATED) { stub.signIn(login) }

        val newSession = stub.signIn(login.toBuilder().setPassword(replacement).build())
        jdbc.update("UPDATE user_sessions SET expires_at = now()")
        status(Status.Code.UNAUTHENTICATED) { stub.resolveActor(key(newSession.token)) }
    }

    @Test
    fun `row uniqueness errors other than email are not exposed as email conflicts`() {
        val input = data("First", "first@example.com").toBuilder().setIdempotencyKey(UUID.randomUUID().toString()).build()
        runBlocking {
            stub.createUser(input)
            jdbc.update("UPDATE users SET creation_id = NULL, creation_fingerprint = NULL")
            status(Status.Code.INTERNAL) { stub.createUser(input.toBuilder().setEmail("second@example.com").build()) }
        }
    }

    @Test
    fun `cursor pagination and mutually authenticated readiness work`() {
        repeat(5) { service.create("User $it", "user$it@example.com", null) }
        runBlocking {
            val first = stub.listUsers(ListUsersRequest.getDefaultInstance())
            val next = stub.listUsers(ListUsersRequest.newBuilder().setAfterId(first.nextAfterId).build())
            assertEquals(2, first.contentCount)
            assertEquals(2, next.contentCount)
            assertEquals(true, next.contentList.all { it.id > first.nextAfterId })
            status(Status.Code.INVALID_ARGUMENT) { stub.listUsers(ListUsersRequest.newBuilder().setPage(Int.MAX_VALUE).build()) }
        }
        val healthClient = openChannel("health")
        val anonymous = openChannel(null)
        try {
            await().atMost(Duration.ofSeconds(5)).untilAsserted { assertEquals(ServingStatus.SERVING, readiness(healthClient)) }
            runBlocking {
                status(
                    Status.Code.PERMISSION_DENIED,
                ) { UserCatalogCoroutineStub(healthClient).listUsers(ListUsersRequest.getDefaultInstance()) }
                status(Status.Code.UNAVAILABLE) { UserCatalogCoroutineStub(anonymous).listUsers(ListUsersRequest.getDefaultInstance()) }
            }
            withUsersLocked {
                await().atMost(Duration.ofSeconds(6)).untilAsserted { assertEquals(ServingStatus.NOT_SERVING, readiness(healthClient)) }
            }
            await().atMost(Duration.ofSeconds(5)).untilAsserted { assertEquals(ServingStatus.SERVING, readiness(healthClient)) }
        } finally {
            healthClient.shutdownNow()
            anonymous.shutdownNow()
        }
    }

    @Test
    fun `RPC deadline and explicit cancellation release database locks without creating a user`() {
        withUsersLocked {
            runBlocking {
                status(Status.Code.DEADLINE_EXCEEDED) {
                    stub.withDeadlineAfter(500, TimeUnit.MILLISECONDS).createUser(data("Deadline", "deadline@example.com"))
                }
                await().atMost(Duration.ofSeconds(1)).until { blockedInserts() == 0 }
                val inFlight = async(Dispatchers.Default) { stub.createUser(data("Cancelled", "cancelled@example.com")) }
                await().atMost(Duration.ofSeconds(1)).until { blockedInserts() > 0 }
                inFlight.cancelAndJoin()
                await().atMost(Duration.ofSeconds(1)).until { blockedInserts() == 0 }
            }
        }
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM users", Int::class.java))
    }

    private fun withUsersLocked(test: () -> Unit) {
        dataSource.connection.use { locker ->
            locker.autoCommit = false
            locker.createStatement().use { it.execute("LOCK TABLE users IN ACCESS EXCLUSIVE MODE") }
            try {
                test()
            } finally {
                locker.rollback()
            }
        }
    }

    private fun blockedInserts(): Int =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query LIKE '%INSERT INTO users%'",
            Int::class.java,
        ) ?: 0

    private fun openChannel(identity: String?): ManagedChannel {
        val ssl = GrpcSslContexts.forClient().trustManager(tls.resolve("ca.pem").toFile())
        if (identity != null) ssl.keyManager(tls.resolve("$identity.pem").toFile(), tls.resolve("$identity-key.pem").toFile())
        return NettyChannelBuilder.forAddress("localhost", context.getBean(UserGrpcServer::class.java).port)
            .sslContext(ssl.build()).build()
    }

    private fun readiness(channel: ManagedChannel): ServingStatus =
        HealthGrpc.newBlockingStub(channel).withDeadlineAfter(2, TimeUnit.SECONDS)
            .check(HealthCheckRequest.newBuilder().setService(UserCatalogGrpc.SERVICE_NAME).build()).status

    private fun data(
        name: String,
        email: String,
    ) = UserData.newBuilder().setName(name).setEmail(email).build()

    private fun key(value: String) = ResolveActorRequest.newBuilder().setApiKey(value).build()

    private fun status(
        code: Status.Code,
        action: suspend () -> Unit,
    ) {
        val error = assertThrows(StatusException::class.java) { runBlocking { action() } }
        assertEquals(code, error.status.code, error.message)
    }

    companion object {
        @Container
        @JvmField
        val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine")
    }
}
