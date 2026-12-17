package ru.booking.booking.user

import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.booking.contract.users.v1.Actor
import ru.booking.contract.users.v1.UserData
import ru.booking.contract.users.v1.UserProfile
import ru.booking.contract.users.v1.UserRole
import ru.booking.shared.ValidationException
import java.net.URI

data class UserBody(val name: String, val email: String) {
    fun toData(idempotencyKey: String? = null): UserData =
        UserData.newBuilder().setName(name).setEmail(email)
            .apply { idempotencyKey?.let(::setIdempotencyKey) }.build()
}

data class UserUpdateBody(val name: String, val email: String, val version: Long)

data class UserResponse(val id: Long, val name: String, val email: String, val role: UserRole, val active: Boolean, val version: Long)

data class CurrentUserResponse(val id: Long, val name: String, val role: UserRole)

class PasswordBody(val password: String)

class SignInBody(val login: String, val password: String)

class SignInResponse(val actor: CurrentUserResponse, val token: String)

class CreatedUserResponse(val user: UserResponse, val apiKey: String)

data class UserPage(val content: List<UserResponse>, val page: Int, val size: Int, val hasNext: Boolean, val nextAfterId: Long?)

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Вход")
class SignInController(private val users: UserCatalogClient) {
    @PostMapping("/login")
    suspend fun login(@RequestBody request: SignInBody): ResponseEntity<SignInResponse> {
        val result =
            try {
                users.login(request.login, request.password)
            } catch (_: UnauthenticatedException) {
                throw UnauthenticatedException("Invalid login or password")
            }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(SignInResponse(result.actor.toResponse(), result.token))
    }
}

@RestController
@RequestMapping("/api/users")
@Tag(name = "Пользователи")
@SecurityRequirement(name = USER_API_KEY_SCHEME)
class UserController(private val users: UserCatalogClient, private val access: BookingAccess) {
    @PostMapping
    @ApiResponse(responseCode = "201", description = "Профиль создан, ключ выдан", useReturnTypeSchema = true)
    suspend fun create(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @RequestHeader(name = "Idempotency-Key", required = false) idempotencyKey: String?,
        @RequestBody request: UserBody,
    ): ResponseEntity<CreatedUserResponse> {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        val created = users.create(request.toData(idempotencyKey))
        return ResponseEntity.created(URI.create("/api/users/${created.user.id}"))
            .cacheControl(CacheControl.noStore())
            .body(CreatedUserResponse(created.user.toResponse(), created.apiKey))
    }

    @GetMapping("/me")
    suspend fun currentUser(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
    ): ResponseEntity<CurrentUserResponse> {
        val actor = access.authenticate(authorization)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(actor.toResponse())
    }

    @PutMapping("/{id}/password")
    suspend fun setPassword(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
        @RequestBody request: PasswordBody,
    ): ResponseEntity<Void> {
        val actor = access.authenticate(authorization)
        if (id <= 0) throw ValidationException("User ID must be positive")
        actor.requireOwnerOrAdmin(id)
        users.changePassword(id, request.password)
        return ResponseEntity.noContent().build()
    }

    @GetMapping("/{id}")
    suspend fun findById(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
    ): UserResponse {
        val actor = access.authenticate(authorization)
        if (id <= 0) throw ValidationException("User ID must be positive")
        actor.requireOwnerOrAdmin(id)
        return users.findById(id).toResponse()
    }

    @GetMapping
    suspend fun list(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(required = false) afterId: Long?,
    ): UserPage {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        val usersPage = users.list(page, afterId)
        return UserPage(
            usersPage.contentList.map { it.toResponse() },
            usersPage.page,
            usersPage.size,
            usersPage.hasNext,
            usersPage.nextAfterId.takeIf { usersPage.hasNextAfterId() },
        )
    }

    @PutMapping("/{id}")
    suspend fun update(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
        @RequestBody request: UserUpdateBody,
    ): UserResponse {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        return users.update(id, UserBody(request.name, request.email).toData(), request.version).toResponse()
    }

    @DeleteMapping("/{id}")
    @ApiResponse(responseCode = "204", description = "Профиль деактивирован", content = [Content()])
    suspend fun deactivate(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
    ): ResponseEntity<Void> {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        users.deactivate(id)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/{id}/api-key/rotate")
    suspend fun rotate(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
    ): ResponseEntity<CreatedUserResponse> {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        val rotated = users.rotate(id)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CreatedUserResponse(rotated.user.toResponse(), rotated.apiKey))
    }

    private fun UserProfile.toResponse() = UserResponse(id, name, email, role, active, version)
}

private fun Actor.toResponse() = CurrentUserResponse(id, name, role)
