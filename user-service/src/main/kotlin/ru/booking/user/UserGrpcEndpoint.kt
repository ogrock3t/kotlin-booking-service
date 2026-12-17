package ru.booking.user

import com.google.protobuf.Empty
import io.grpc.Context
import io.grpc.Contexts
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.StatusRuntimeException
import jakarta.annotation.PreDestroy
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.postgresql.util.PSQLException
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.QueryTimeoutException
import org.springframework.dao.TransientDataAccessException
import org.springframework.stereotype.Component
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.transaction.TransactionTimedOutException
import ru.booking.contract.users.v1.Actor
import ru.booking.contract.users.v1.CreatedUser
import ru.booking.contract.users.v1.ListUsersRequest
import ru.booking.contract.users.v1.ListUsersResponse
import ru.booking.contract.users.v1.ResolveActorRequest
import ru.booking.contract.users.v1.SetPasswordRequest
import ru.booking.contract.users.v1.SignInRequest
import ru.booking.contract.users.v1.SignedIn
import ru.booking.contract.users.v1.UpdateUserRequest
import ru.booking.contract.users.v1.UserCatalogGrpcKt.UserCatalogCoroutineImplBase
import ru.booking.contract.users.v1.UserData
import ru.booking.contract.users.v1.UserId
import ru.booking.contract.users.v1.UserProfile
import ru.booking.contract.users.v1.UserRole
import ru.booking.shared.ConflictException
import ru.booking.shared.NotFoundException
import ru.booking.shared.ValidationException
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import kotlin.coroutines.cancellation.CancellationException

@Component
class UserGrpcEndpoint(private val users: UserService, settings: UserSettings) : UserCatalogCoroutineImplBase() {
    private val log = LoggerFactory.getLogger(javaClass)
    private val bulkhead = Semaphore(settings.dbThreads)
    private val dispatcher = Executors.newFixedThreadPool(settings.dbThreads).asCoroutineDispatcher()

    override suspend fun resolveActor(request: ResolveActorRequest): Actor =
        execute("ResolveActor") {
            val user = users.findByKey(request.apiKey) ?: throw Status.UNAUTHENTICATED.asException()
            user.toActor()
        }

    override suspend fun signIn(request: SignInRequest): SignedIn =
        execute("SignIn") {
            val session = users.signIn(request.login, request.password) ?: throw Status.UNAUTHENTICATED.asException()
            SignedIn.newBuilder().setActor(session.user.toActor()).setToken(session.token).build()
        }

    override suspend fun setPassword(request: SetPasswordRequest): Empty =
        execute("SetPassword") {
            users.setPassword(request.id, request.password)
            Empty.getDefaultInstance()
        }

    override suspend fun getUser(request: UserId): UserProfile = execute("GetUser") { users.find(request.id).toProto() }

    override suspend fun listUsers(request: ListUsersRequest): ListUsersResponse =
        execute("ListUsers") {
            val page = users.list(request.page, request.afterId.takeIf { request.hasAfterId() })
            ListUsersResponse.newBuilder()
                .addAllContent(page.content.map(User::toProto))
                .setPage(page.page).setSize(page.size).setHasNext(page.hasNext)
                .apply { if (page.hasNext) setNextAfterId(page.content.last().id) }
                .build()
        }

    override suspend fun createUser(request: UserData): CreatedUser =
        execute("CreateUser") {
            users.create(request.name, request.email, request.idempotencyKey.takeIf { request.hasIdempotencyKey() }).toProto()
        }

    override suspend fun updateUser(request: UpdateUserRequest): UserProfile =
        execute("UpdateUser") {
            if (!request.hasData()) throw ValidationException("User data is required")
            if (!request.hasExpectedVersion()) throw ValidationException("Profile version is required")
            users.update(request.id, request.data.name, request.data.email, request.expectedVersion).toProto()
        }

    override suspend fun deactivateUser(request: UserId): Empty =
        execute("DeactivateUser") {
            users.deactivate(request.id)
            Empty.getDefaultInstance()
        }

    override suspend fun rotateUserKey(request: UserId): CreatedUser = execute("RotateUserKey") { users.rotate(request.id).toProto() }

    private suspend fun <T> execute(
        method: String,
        block: () -> T,
    ): T {
        val context = Context.current()
        if (!bulkhead.tryAcquire()) throw Status.RESOURCE_EXHAUSTED.withDescription("User database is busy").asException()
        try {
            return withContext(dispatcher) {
                val previous = context.attach()
                try {
                    block()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: StatusException) {
                    throw error
                } catch (error: StatusRuntimeException) {
                    throw error
                } catch (error: Exception) {
                    Contexts.statusFromCancelled(context)?.let { throw it.asException() }
                    throw translate(method, error).asException()
                } finally {
                    context.detach(previous)
                }
            }
        } finally {
            bulkhead.release()
        }
    }

    private fun translate(
        method: String,
        error: Exception,
    ): Status {
        val sqlState = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<PSQLException>().firstOrNull()?.sqlState
        return when {
            error is DuplicateEmailException -> Status.ALREADY_EXISTS.withDescription(error.message)
            error is NotFoundException -> Status.NOT_FOUND.withDescription(error.message)
            error is ValidationException -> Status.INVALID_ARGUMENT.withDescription(error.message)
            error is ConflictException -> Status.FAILED_PRECONDITION.withDescription(error.message)
            error is QueryTimeoutException || error is TransactionTimedOutException || sqlState == "57014" || sqlState == "25P04" ->
                Status.DEADLINE_EXCEEDED
            error is TransientDataAccessException || error is CannotCreateTransactionException ||
                error is DataAccessResourceFailureException ->
                Status.UNAVAILABLE
            else -> {
                MDC.putCloseable("request_id", UserGrpcInterceptor.requestIdKey.get()).use {
                    log.atError().addKeyValue("rpc", method).addKeyValue("error_type", error.javaClass.simpleName)
                        .addKeyValue("trace_id", UserGrpcInterceptor.traceIdKey.get())
                        .addKeyValue("sql_state", sqlState).log("User operation failed")
                }
                Status.INTERNAL
            }
        }
    }

    @PreDestroy
    fun close() = dispatcher.close()
}

private fun ProfileRole.toProto(): UserRole =
    when (this) {
        ProfileRole.ADMIN -> UserRole.ADMIN
        ProfileRole.PARTICIPANT -> UserRole.PARTICIPANT
        ProfileRole.UNKNOWN -> UserRole.USER_ROLE_UNSPECIFIED
    }

private fun User.toProto(): UserProfile =
    UserProfile.newBuilder().setId(id).setName(name).setEmail(email).setRole(role.toProto()).setActive(active).setVersion(version).build()

private fun User.toActor(): Actor = Actor.newBuilder().setId(id).setName(name).setRole(role.toProto()).build()

private fun UserEnrollment.toProto(): CreatedUser = CreatedUser.newBuilder().setUser(user.toProto()).setApiKey(apiKey).build()
