package com.tradedash.infrastructure.adapter.inbound.rest.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(val status: String, val database: String)

/** Liveness and readiness in one: UP when the database answers. Used by the Docker HEALTHCHECK. */
fun Route.healthRoutes(databaseUp: suspend () -> Boolean) {
    get("/health") {
        val up = try {
            databaseUp()
        } catch (e: Exception) {
            false
        }
        val status = if (up) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable
        call.respond(status, HealthResponse(if (up) "UP" else "DOWN", if (up) "UP" else "DOWN"))
    }
}
