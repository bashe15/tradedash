package com.tradedash.domain.model

import com.tradedash.domain.valueobject.UserId
import java.time.Instant

/** A one-way password hash (e.g. BCrypt). toString() never prints it. */
@JvmInline
value class PasswordHash(val value: String) {
    init { require(value.isNotBlank()) { "Password hash must not be blank" } }
    override fun toString(): String = "PasswordHash(****)"
}

/** A person who uses TradeDash. The plain password never reaches this type, only its hash. */
data class User(
    val id: UserId,
    val username: String,
    val passwordHash: PasswordHash,
    val firstName: String,
    val lastName: String,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(USERNAME.matches(username)) {
            "Username must be 3-50 characters: lowercase letters, digits, '.', '_' or '-'"
        }
        require(firstName.isNotBlank() && firstName.length <= 100) { "First name must be 1-100 characters" }
        require(lastName.isNotBlank() && lastName.length <= 100) { "Last name must be 1-100 characters" }
    }

    companion object {
        private val USERNAME = Regex("^[a-z0-9._-]{3,50}$")

        /** Usernames are case-insensitive: "Jovan" and "jovan" are the same user. */
        fun normalizeUsername(raw: String): String = raw.trim().lowercase()

        const val MIN_PASSWORD_LENGTH = 8

        /** BCrypt only uses the first 72 bytes; longer passwords are rejected rather than silently truncated. */
        const val MAX_PASSWORD_BYTES = 72

        fun validatePassword(password: String) {
            require(password.length >= MIN_PASSWORD_LENGTH) { "Password must be at least $MIN_PASSWORD_LENGTH characters" }
            require(password.toByteArray(Charsets.UTF_8).size <= MAX_PASSWORD_BYTES) { "Password must be at most $MAX_PASSWORD_BYTES bytes" }
            require(password.isNotBlank()) { "Password must not be blank" }
        }
    }
}
