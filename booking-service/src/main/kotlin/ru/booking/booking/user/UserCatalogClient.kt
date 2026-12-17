package ru.booking.booking.user

import io.grpc.Metadata
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder
import io.grpc.stub.MetadataUtils
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.Context
import jakarta.annotation.PreDestroy
import kotlinx.coroutines.delay
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import ru.booking.contract.users.v1.Actor
import ru.booking.contract.users.v1.CreatedUser
import ru.booking.contract.users.v1.ListUsersRequest
import ru.booking.contract.users.v1.ListUsersResponse
import ru.booking.contract.users.v1.ResolveActorRequest
import ru.booking.contract.users.v1.SetPasswordRequest
import ru.booking.contract.users.v1.SignInRequest
import ru.booking.contract.users.v1.SignedIn
import ru.booking.contract.users.v1.UpdateUserRequest
import ru.booking.contract.users.v1.UserCatalogGrpcKt.UserCatalogCoroutineStub
import ru.booking.contract.users.v1.UserData
import ru.booking.contract.users.v1.UserId
import ru.booking.contract.users.v1.UserProfile
import ru.booking.shared.ConflictException
import ru.booking.shared.NotFoundException
import ru.booking.shared.ValidationException
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

class UserServiceException(val code: Status.Code, cause: Throwable) : RuntimeException(cause)

@Component
class UserCatalogClient(
    @Value("\${app.users.host}") host: String,
    @Value("\${app.users.port}") port: Int,
    @Value("\${app.users.timeout-ms}") private val timeoutMillis: Long,
    @Value("\${app.grpc-client.retry-delay-ms}") private val retryDelayMillis: Long,
    @Value("\${app.grpc-client.shutdown-timeout-seconds}") private val shutdownTimeoutSeconds: Long,
    @Value("\${app.users.tls.ca-file}") caFile: String,
    @Value("\${app.users.tls.certificate-file}") certificateFile: String,
    @Value("\${app.users.tls.private-key-file}") privateKeyFile: String,
) {
    private val channel =
        NettyChannelBuilder.forAddress(host, port).sslContext(
            GrpcSslContexts.forClient().trustManager(File(caFile)).keyManager(File(certificateFile), File(privateKeyFile)).build(),
        ).build()
    private val stub = UserCatalogCoroutineStub(channel)

    suspend fun authenticate(apiKey: String): Actor =
        call(retry = true) { resolveActor(ResolveActorRequest.newBuilder().setApiKey(apiKey).build()) }

    suspend fun login(login: String, password: String): SignedIn =
        call(retry = false) { signIn(SignInRequest.newBuilder().setLogin(login).setPassword(password).build()) }

    suspend fun changePassword(id: Long, password: String) {
        call(retry = false) { setPassword(SetPasswordRequest.newBuilder().setId(id).setPassword(password).build()) }
    }

    suspend fun findById(id: Long): UserProfile = call(retry = true) { getUser(userId(id)) }

    suspend fun list(
        page: Int,
        afterId: Long?,
    ): ListUsersResponse =
        call(retry = true) {
            listUsers(ListUsersRequest.newBuilder().setPage(page).apply { afterId?.let(::setAfterId) }.build())
        }

    suspend fun create(data: UserData): CreatedUser = call(retry = data.hasIdempotencyKey()) { createUser(data) }

    suspend fun rotate(id: Long): CreatedUser = call(retry = false) { rotateUserKey(userId(id)) }

    suspend fun update(
        id: Long,
        data: UserData,
        version: Long,
    ): UserProfile =
        call(retry = false) {
            updateUser(UpdateUserRequest.newBuilder().setId(id).setData(data).setExpectedVersion(version).build())
        }

    suspend fun deactivate(id: Long) {
        call(retry = true) { deactivateUser(userId(id)) }
    }

    private suspend fun <T> call(
        retry: Boolean,
        operation: suspend UserCatalogCoroutineStub.() -> T,
    ): T {
        val metadata = Metadata().apply { put(requestIdHeader, UUID.randomUUID().toString()) }
        W3CTraceContextPropagator.getInstance().inject(Context.current(), metadata) { carrier, name, value ->
            carrier?.put(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER), value)
        }
        val requestStub = stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata))
        try {
            return requestStub.withDeadlineAfter(timeoutMillis, TimeUnit.MILLISECONDS).operation()
        } catch (error: StatusException) {
            if (!retry || error.status.code !in retryableStatuses) throw translate(error)
        }
        delay(retryDelayMillis)
        try {
            return requestStub.withDeadlineAfter(timeoutMillis, TimeUnit.MILLISECONDS).operation()
        } catch (error: StatusException) {
            throw translate(error)
        }
    }

    private fun translate(error: StatusException): RuntimeException =
        when (error.status.code) {
            Status.Code.UNAUTHENTICATED -> UnauthenticatedException()
            Status.Code.NOT_FOUND -> NotFoundException(error.status.description ?: "User not found")
            Status.Code.INVALID_ARGUMENT -> ValidationException(error.status.description ?: "Invalid user data")
            Status.Code.ALREADY_EXISTS, Status.Code.FAILED_PRECONDITION ->
                ConflictException(error.status.description ?: "User operation conflicts with the current profile")
            else -> UserServiceException(error.status.code, error)
        }

    @PreDestroy
    fun close() {
        channel.shutdown()
        try {
            if (!channel.awaitTermination(shutdownTimeoutSeconds, TimeUnit.SECONDS)) channel.shutdownNow()
        } catch (_: InterruptedException) {
            channel.shutdownNow()
            Thread.currentThread().interrupt()
        }
    }

    private fun userId(id: Long): UserId = UserId.newBuilder().setId(id).build()

    private companion object {
        val requestIdHeader = Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER)
        val retryableStatuses = setOf(Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED)
    }
}
