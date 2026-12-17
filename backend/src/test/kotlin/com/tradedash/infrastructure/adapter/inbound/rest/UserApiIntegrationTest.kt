package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.infrastructure.adapter.outbound.persistence.PostgresTestBase
import com.tradedash.infrastructure.adapter.outbound.persistence.UsersTable
import com.tradedash.support.ApiClient
import com.tradedash.support.apiTest
import kotlinx.coroutines.flow.single
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class UserApiIntegrationTest : PostgresTestBase() {

    private fun api(block: suspend ApiClient.() -> Unit) = apiTest(brokers = emptyList(), block = block)

    private suspend fun ApiClient.create(username: String = "Jovan", password: String = PASSWORD) =
        post("/api/users", """{"username":"$username","password":"$password","firstName":"Jovan","lastName":"Bojchevski"}""")

    private suspend fun ApiClient.createId(username: String = "Jovan"): String = create(username).expect(201).str("id")!!

    private fun storedHash(id: String): String = sql {
        UsersTable.selectAll().where { UsersTable.id eq UUID.fromString(id) }.single()[UsersTable.passwordHash]
    }

    @Test fun `full CRUD, and the password never leaves the server`() = api {
        val body = create().expect(201).body
        assertTrue(PASSWORD !in body && "password" !in body.lowercase(), body)
        val id = createId("second.user")

        val hash = storedHash(id)
        assertTrue(hash.startsWith("\$2a\$12\$"), "BCrypt, cost 12")
        assertTrue(PASSWORD !in hash)

        val list = get("/api/users").expect(200)
        assertEquals(2, list.size())
        assertEquals("jovan", list.str("[0].username"))
        assertEquals(null, list.at("[0].passwordHash"))

        val updated = put("/api/users/$id", """{"username":"renamed","firstName":"Ana","lastName":"Petrova"}""").expect(200)
        assertEquals("renamed", updated.str("username"))
        assertEquals("Ana", updated.str("firstName"))
        assertEquals("Petrova", get("/api/users/$id").expect(200).str("lastName"))
        assertEquals(hash, storedHash(id), "updating names keeps the password")

        put("/api/users/$id/password", """{"currentPassword":"wrong-password","newPassword":"another-pass-1"}""").expect(403)
        put("/api/users/$id/password", """{"currentPassword":"$PASSWORD","newPassword":"another-pass-1"}""").expect(204)
        assertTrue(storedHash(id) != hash)

        delete("/api/users/$id").expect(204)
        get("/api/users/$id").expect(404)
        delete("/api/users/$id").expect(404)
    }

    @Test fun `duplicates are 409 and bad input is 400`() = api {
        createId("jovan")
        create("JOVAN").expect(409)
        create("x", PASSWORD).expect(400)
        assertTrue("at least 8" in create("valid.name", "short").expect(400).str("detail")!!)
        post("/api/users", """{"username":"nopass"}""").expect(400)
    }

    companion object {
        const val PASSWORD = "correct-horse-battery"
    }
}
