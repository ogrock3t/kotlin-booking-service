package ru.booking.booking.user

import org.springframework.stereotype.Component
import ru.booking.contract.users.v1.Actor
import ru.booking.contract.users.v1.UserRole

const val USER_API_KEY_SCHEME = "bookingApiKey"

class UnauthenticatedException(message: String = "A valid bearer token is required") : RuntimeException(message)

class ForbiddenException : RuntimeException("You do not have permission to perform this operation")

@Component
class BookingAccess(private val users: UserCatalogClient) {
    suspend fun authenticate(authorization: String?): Actor {
        if (authorization == null || !authorization.startsWith("Bearer ", ignoreCase = true)) {
            throw UnauthenticatedException()
        }
        val apiKey = authorization.substringAfter(' ')
        if (apiKey.isBlank()) throw UnauthenticatedException()
        val actor = users.authenticate(apiKey)
        if (actor.role != UserRole.ADMIN && actor.role != UserRole.PARTICIPANT) throw ForbiddenException()
        return actor
    }
}

fun Actor.requireRole(required: UserRole) {
    if (role != required) throw ForbiddenException()
}

fun Actor.requireOwnerOrAdmin(ownerId: Long?) {
    if (role != UserRole.ADMIN && (role != UserRole.PARTICIPANT || id != ownerId)) throw ForbiddenException()
}
