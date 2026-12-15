package com.tradedash.application.port.inbound

import com.tradedash.domain.model.User
import com.tradedash.domain.valueobject.UserId

/** Returned [User]s carry only the password hash; adapters must not expose it. */
interface ManageUsersUseCase {
    suspend fun create(command: CreateUserCommand): User
    suspend fun list(): List<User>
    /** @throws com.tradedash.application.UserNotFoundException */
    suspend fun get(id: UserId): User
    suspend fun update(command: UpdateUserCommand): User
    /** @throws com.tradedash.application.IncorrectPasswordException if [ChangePasswordCommand.currentPassword] is wrong. */
    suspend fun changePassword(command: ChangePasswordCommand)
    suspend fun delete(id: UserId)
}

data class CreateUserCommand(val username: String, val password: String, val firstName: String, val lastName: String) {
    override fun toString() = "CreateUserCommand(username=$username, password=****, firstName=$firstName, lastName=$lastName)"
}

data class UpdateUserCommand(val id: UserId, val username: String, val firstName: String, val lastName: String)

data class ChangePasswordCommand(val id: UserId, val currentPassword: String, val newPassword: String) {
    override fun toString() = "ChangePasswordCommand(id=$id, currentPassword=****, newPassword=****)"
}
