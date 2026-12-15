package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.ApplicationException
import com.tradedash.application.BrokerNotConfiguredException
import com.tradedash.application.IncorrectPasswordException
import com.tradedash.application.SyncAlreadyRunningException
import com.tradedash.application.UserNotFoundException
import com.tradedash.application.UsernameTakenException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Maps application errors to RFC 9457 problem responses. Unknown errors fall through to Spring's 500. */
@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(ApplicationException::class)
    fun application(e: ApplicationException): ProblemDetail = problem(
        when (e) {
            is AccountNotFoundException, is UserNotFoundException -> HttpStatus.NOT_FOUND
            is SyncAlreadyRunningException, is UsernameTakenException -> HttpStatus.CONFLICT
            is IncorrectPasswordException -> HttpStatus.FORBIDDEN
            is BrokerNotConfiguredException -> HttpStatus.UNPROCESSABLE_ENTITY
            else -> HttpStatus.UNPROCESSABLE_ENTITY
        },
        e.message,
    )

    /** Domain/value-object validation (require(...)), e.g. a blank alias or an invalid currency code. */
    @ExceptionHandler(IllegalArgumentException::class)
    fun invalid(e: IllegalArgumentException): ProblemDetail = problem(HttpStatus.BAD_REQUEST, e.message)

    private fun problem(status: HttpStatus, detail: String?) = ProblemDetail.forStatusAndDetail(status, detail ?: status.reasonPhrase)
}
