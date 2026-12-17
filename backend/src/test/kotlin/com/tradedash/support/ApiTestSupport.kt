package com.tradedash.support

import com.tradedash.infrastructure.adapter.outbound.persistence.PostgresTestBase
import com.tradedash.infrastructure.config.configureApplication
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.server.application.Application
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import org.koin.core.module.Module
import org.koin.ktor.ext.getKoin
import kotlin.test.assertEquals

/**
 * Runs the real application (all plugins, routes, Koin wiring, test database) in Ktor's test engine.
 * [brokers] replaces the broker adapter modules; [onStart] gets the application, e.g. to pull a bean out of Koin.
 */
fun apiTest(
    brokers: List<Module>,
    onStart: Application.() -> Unit = {},
    block: suspend ApiClient.() -> Unit,
) = testApplication {
    environment { config = MapApplicationConfig() } // settings come from testConfig(), not application.yaml
    application {
        configureApplication(PostgresTestBase.testConfig(), brokers)
        onStart()
    }
    startApplication()
    ApiClient(client).block()
}

/** Gets a bean from the application's Koin container. */
inline fun <reified T : Any> Application.bean(): T = getKoin().get()

class ApiClient(private val client: HttpClient) {
    suspend fun get(path: String) = Response.of(client.get(path))
    suspend fun delete(path: String) = Response.of(client.delete(path))
    suspend fun post(path: String, json: String? = null) = Response.of(client.post(path) { body(json) })
    suspend fun put(path: String, json: String) = Response.of(client.put(path) { body(json) })

    private fun io.ktor.client.request.HttpRequestBuilder.body(json: String?) {
        if (json != null) {
            contentType(ContentType.Application.Json)
            setBody(json)
        }
    }
}

class Response(val status: Int, val body: String, val contentType: String?) {
    val json: JsonElement by lazy { Json.parseToJsonElement(body) }

    /** A value by a simple path such as `runs[0].accountId` or `[1].username`; null when absent. */
    fun at(path: String): JsonElement? =
        Regex("""[^.\[\]]+|\[\d+]""").findAll(path).fold<MatchResult, JsonElement?>(json) { node, m ->
            val key = m.value
            when {
                node == null -> null
                key.startsWith("[") -> (node as? JsonArray)?.getOrNull(key.trim('[', ']').toInt())
                else -> (node as? JsonObject)?.get(key)
            }
        }

    fun str(path: String): String? = (at(path) as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
    fun int(path: String): Int = (at(path) as JsonPrimitive).int
    fun bool(path: String): Boolean = (at(path) as JsonPrimitive).boolean
    fun size(path: String = ""): Int = ((if (path.isEmpty()) json else at(path)) as JsonArray).size

    fun expect(status: Int): Response = apply { assertEquals(status, this.status, "HTTP status; body: $body") }

    companion object {
        suspend fun of(r: HttpResponse) = Response(r.status.value, r.bodyAsText(), r.headers["Content-Type"])
    }
}
