package com.tradedash.infrastructure.adapter.inbound.rest

import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.receiveText
import io.ktor.server.routing.RoutingCall
import java.util.UUID

fun RoutingCall.uuidParam(name: String): UUID {
    val value = parameters[name] ?: throw BadRequestException("Missing path parameter '$name'")
    return try {
        UUID.fromString(value)
    } catch (e: IllegalArgumentException) {
        throw BadRequestException("'$value' is not a valid UUID")
    }
}

fun RoutingCall.intQuery(name: String, default: Int): Int {
    val value = request.queryParameters[name] ?: return default
    return value.toIntOrNull() ?: throw BadRequestException("Query parameter '$name' must be a number")
}

/** For endpoints whose body may be left out: an empty body gives null. */
suspend inline fun <reified T> RoutingCall.receiveOptional(): T? {
    val text = receiveText()
    return if (text.isBlank()) null else ApiJson.decodeFromString<T>(text)
}
