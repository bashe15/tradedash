@file:UseSerializers(UuidSerializer::class, InstantSerializer::class, LocalDateSerializer::class)

package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.domain.model.User
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.util.UUID

@Serializable
data class CreateUserRequest(val username: String, val password: String, val firstName: String, val lastName: String) {
    override fun toString() = "CreateUserRequest(username=$username, password=****, firstName=$firstName, lastName=$lastName)"
}

@Serializable
data class UpdateUserRequest(val username: String, val firstName: String, val lastName: String)

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String) {
    override fun toString() = "ChangePasswordRequest(****)"
}

/** No password or hash: the API never returns either. */
@Serializable
data class UserResponse(
    val id: UUID,
    val username: String,
    val firstName: String,
    val lastName: String,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    companion object {
        fun of(u: User) = UserResponse(u.id.value, u.username, u.firstName, u.lastName, u.createdAt, u.updatedAt)
    }
}
