package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.infrastructure.adapter.outbound.persistence.PostgresTestBase
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.test.web.reactive.server.expectBody
import java.util.UUID

@AutoConfigureWebTestClient(timeout = "30s")
class UserApiIntegrationTest : PostgresTestBase() {

    @Autowired lateinit var web: WebTestClient

    private fun create(username: String = "Jovan", password: String = PASSWORD) =
        web.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
            .bodyValue(mapOf("username" to username, "password" to password, "firstName" to "Jovan", "lastName" to "Bojchevski"))
            .exchange()

    private fun createId(username: String = "Jovan"): String =
        create(username).expectStatus().isCreated.expectBody<Map<String, Any>>().returnResult().responseBody!!["id"] as String

    private fun storedHash(id: String): String = runBlocking {
        db.sql("SELECT password_hash FROM users WHERE id = :id").bind("id", UUID.fromString(id))
            .map { row -> row.get("password_hash", String::class.java)!! }.one().awaitSingle()
    }

    @Test fun `full CRUD, and the password never leaves the server`() {
        val body = create().expectStatus().isCreated.expectBody(String::class.java).returnResult().responseBody!!
        assertTrue(PASSWORD !in body && "password" !in body.lowercase(), body)
        val id = createId("second.user")

        val hash = storedHash(id)
        assertTrue(hash.startsWith("\$2a\$12\$"), "BCrypt, cost 12")
        assertTrue(PASSWORD !in hash)

        web.get().uri("/api/users").exchange().expectStatus().isOk
            .expectBody().jsonPath("$.length()").isEqualTo(2)
            .jsonPath("$[0].username").isEqualTo("jovan")
            .jsonPath("$[0].passwordHash").doesNotExist()

        web.put().uri("/api/users/{id}", id).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(mapOf("username" to "renamed", "firstName" to "Ana", "lastName" to "Petrova"))
            .exchange().expectStatus().isOk
            .expectBody().jsonPath("$.username").isEqualTo("renamed").jsonPath("$.firstName").isEqualTo("Ana")
        web.get().uri("/api/users/{id}", id).exchange().expectStatus().isOk
            .expectBody().jsonPath("$.lastName").isEqualTo("Petrova")
        assertEquals(hash, storedHash(id), "updating names keeps the password")

        web.put().uri("/api/users/{id}/password", id).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(mapOf("currentPassword" to "wrong-password", "newPassword" to "another-pass-1"))
            .exchange().expectStatus().isForbidden
        web.put().uri("/api/users/{id}/password", id).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(mapOf("currentPassword" to PASSWORD, "newPassword" to "another-pass-1"))
            .exchange().expectStatus().isNoContent
        assertTrue(storedHash(id) != hash)

        web.delete().uri("/api/users/{id}", id).exchange().expectStatus().isNoContent
        web.get().uri("/api/users/{id}", id).exchange().expectStatus().isNotFound
        web.delete().uri("/api/users/{id}", id).exchange().expectStatus().isNotFound
    }

    @Test fun `duplicates are 409 and bad input is 400`() {
        createId("jovan")
        create("JOVAN").expectStatus().isEqualTo(409)
        create("x", PASSWORD).expectStatus().isBadRequest
        create("valid.name", "short").expectStatus().isBadRequest
            .expectBody().jsonPath("$.detail").value<String> { assertTrue("at least 8" in it) }
        web.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
            .bodyValue(mapOf("username" to "nopass")).exchange().expectStatus().isBadRequest
    }

    companion object {
        const val PASSWORD = "correct-horse-battery"
    }
}
