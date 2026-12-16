package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.ApplicationException
import com.tradedash.application.IncorrectPasswordException
import com.tradedash.application.SyncAlreadyRunningException
import com.tradedash.application.UserNotFoundException
import com.tradedash.application.UsernameTakenException
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.plugins.statuspages.StatusPagesConfig
import io.ktor.server.request.uri
import io.ktor.server.response.respondText
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import org.slf4j.LoggerFactory

/** RFC 9457 problem details, the same shape the API returned under Spring. */
@Serializable
data class Problem(
    val type: String = "about:blank",
    val title: String,
    val status: Int,
    val detail: String,
    val instance: String,
)

private val log = LoggerFactory.getLogger("com.tradedash.rest.Problems")

/** Maps exceptions to problem responses. Unknown errors become a 500 without internals in the body. */
fun StatusPagesConfig.problems() {
    exception<ApplicationException> { call, e ->
        val status = when (e) {
            is AccountNotFoundException, is UserNotFoundException -> HttpStatusCode.NotFound
            is SyncAlreadyRunningException, is UsernameTakenException -> HttpStatusCode.Conflict
            is IncorrectPasswordException -> HttpStatusCode.Forbidden
            else -> HttpStatusCode.UnprocessableEntity
        }
        call.respondProblem(status, e.message)
    }
    exception<NotFoundException> { call, e -> call.respondProblem(HttpStatusCode.NotFound, e.message) }
    // Malformed JSON, a missing field, an unknown enum value, an invalid date or UUID
    exception<BadRequestException> { call, e -> call.respondProblem(HttpStatusCode.BadRequest, e.clientMessage()) }
    exception<SerializationException> { call, e -> call.respondProblem(HttpStatusCode.BadRequest, e.clientMessage()) }
    // Domain/value-object validation (require(...)), e.g. a blank alias or an invalid currency code
    exception<IllegalArgumentException> { call, e -> call.respondProblem(HttpStatusCode.BadRequest, e.message) }
    exception<Throwable> { call, e ->
        log.error("Unhandled error on {}", call.request.uri, e)
        call.respondProblem(HttpStatusCode.InternalServerError, "Unexpected error")
    }
}

suspend fun ApplicationCall.respondProblem(status: HttpStatusCode, detail: String?) {
    val problem = Problem(title = status.description, status = status.value, detail = detail ?: status.description, instance = request.uri)
    respondText(ApiJson.encodeToString(Problem.serializer(), problem), ProblemJson, status)
}

private val ProblemJson = ContentType("application", "problem+json")

/** The most specific message in the cause chain, e.g. "Field 'password' is required" rather than a wrapper's. */
private fun Throwable.clientMessage(): String? =
    generateSequence(this) { it.cause }
        .lastOrNull { it is SerializationException || it is IllegalArgumentException || it is BadRequestException }
        ?.message
        ?.lineSequence()?.first()
        ?: message
