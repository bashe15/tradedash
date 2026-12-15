package com.tradedash.application.usecase

import com.tradedash.application.IncorrectPasswordException
import com.tradedash.application.UserNotFoundException
import com.tradedash.application.UsernameTakenException
import com.tradedash.application.port.inbound.ChangePasswordCommand
import com.tradedash.application.port.inbound.CreateUserCommand
import com.tradedash.application.port.inbound.ManageUsersUseCase
import com.tradedash.application.port.inbound.UpdateUserCommand
import com.tradedash.application.port.outbound.PasswordHasherPort
import com.tradedash.application.port.outbound.UserRepositoryPort
import com.tradedash.domain.model.User
import com.tradedash.domain.valueobject.UserId
import java.time.Clock

class UserService(
    private val users: UserRepositoryPort,
    private val hasher: PasswordHasherPort,
    private val clock: Clock,
) : ManageUsersUseCase {

    override suspend fun create(command: CreateUserCommand): User {
        val username = User.normalizeUsername(command.username)
        User.validatePassword(command.password)
        if (users.findByUsername(username) != null) throw UsernameTakenException(username)
        val now = clock.instant()
        return users.save(
            User(
                id = UserId.random(),
                username = username,
                passwordHash = hasher.hash(command.password),
                firstName = command.firstName.trim(),
                lastName = command.lastName.trim(),
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    override suspend fun list(): List<User> = users.findAll()

    override suspend fun get(id: UserId): User = users.findById(id) ?: throw UserNotFoundException(id)

    override suspend fun update(command: UpdateUserCommand): User {
        val user = get(command.id)
        val username = User.normalizeUsername(command.username)
        if (username != user.username && users.findByUsername(username) != null) throw UsernameTakenException(username)
        return users.save(
            user.copy(
                username = username,
                firstName = command.firstName.trim(),
                lastName = command.lastName.trim(),
                updatedAt = clock.instant(),
            ),
        )
    }

    override suspend fun changePassword(command: ChangePasswordCommand) {
        val user = get(command.id)
        if (!hasher.matches(command.currentPassword, user.passwordHash)) throw IncorrectPasswordException()
        User.validatePassword(command.newPassword)
        users.save(user.copy(passwordHash = hasher.hash(command.newPassword), updatedAt = clock.instant()))
    }

    override suspend fun delete(id: UserId) {
        if (!users.delete(id)) throw UserNotFoundException(id)
    }
}
