package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.port.inbound.ChangePasswordCommand
import com.tradedash.application.port.inbound.CreateUserCommand
import com.tradedash.application.port.inbound.ManageUsersUseCase
import com.tradedash.application.port.inbound.UpdateUserCommand
import com.tradedash.domain.valueobject.UserId
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/users")
class UserController(private val users: ManageUsersUseCase) {

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    suspend fun create(@RequestBody r: CreateUserRequest): UserResponse =
        UserResponse.of(users.create(CreateUserCommand(r.username, r.password, r.firstName, r.lastName)))

    @GetMapping
    suspend fun list(): List<UserResponse> = users.list().map(UserResponse::of)

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: UUID): UserResponse = UserResponse.of(users.get(UserId(id)))

    /** Changes username and names. The password has its own endpoint because it needs the current one. */
    @PutMapping("/{id}")
    suspend fun update(@PathVariable id: UUID, @RequestBody r: UpdateUserRequest): UserResponse =
        UserResponse.of(users.update(UpdateUserCommand(UserId(id), r.username, r.firstName, r.lastName)))

    @PutMapping("/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    suspend fun changePassword(@PathVariable id: UUID, @RequestBody r: ChangePasswordRequest) {
        users.changePassword(ChangePasswordCommand(UserId(id), r.currentPassword, r.newPassword))
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    suspend fun delete(@PathVariable id: UUID) = users.delete(UserId(id))
}
