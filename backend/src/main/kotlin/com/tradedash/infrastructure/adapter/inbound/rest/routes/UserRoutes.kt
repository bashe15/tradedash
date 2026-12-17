package com.tradedash.infrastructure.adapter.inbound.rest.routes

import com.tradedash.application.port.inbound.ChangePasswordCommand
import com.tradedash.application.port.inbound.CreateUserCommand
import com.tradedash.application.port.inbound.ManageUsersUseCase
import com.tradedash.application.port.inbound.UpdateUserCommand
import com.tradedash.domain.valueobject.UserId
import com.tradedash.infrastructure.adapter.inbound.rest.ChangePasswordRequest
import com.tradedash.infrastructure.adapter.inbound.rest.CreateUserRequest
import com.tradedash.infrastructure.adapter.inbound.rest.UpdateUserRequest
import com.tradedash.infrastructure.adapter.inbound.rest.UserResponse
import com.tradedash.infrastructure.adapter.inbound.rest.uuidParam
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.userRoutes(users: ManageUsersUseCase) {
    route("/api/users") {
        post {
            val r = call.receive<CreateUserRequest>()
            call.respond(HttpStatusCode.Created, UserResponse.of(users.create(CreateUserCommand(r.username, r.password, r.firstName, r.lastName))))
        }
        get {
            call.respond(users.list().map(UserResponse.Companion::of))
        }
        get("/{id}") {
            call.respond(UserResponse.of(users.get(UserId(call.uuidParam("id")))))
        }
        /** Changes username and names. The password has its own endpoint because it needs the current one. */
        put("/{id}") {
            val id = UserId(call.uuidParam("id"))
            val r = call.receive<UpdateUserRequest>()
            call.respond(UserResponse.of(users.update(UpdateUserCommand(id, r.username, r.firstName, r.lastName))))
        }
        put("/{id}/password") {
            val id = UserId(call.uuidParam("id"))
            val r = call.receive<ChangePasswordRequest>()
            users.changePassword(ChangePasswordCommand(id, r.currentPassword, r.newPassword))
            call.respond(HttpStatusCode.NoContent)
        }
        delete("/{id}") {
            users.delete(UserId(call.uuidParam("id")))
            call.respond(HttpStatusCode.NoContent)
        }
    }
}
