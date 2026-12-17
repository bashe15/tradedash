package com.tradedash.infrastructure.adapter.inbound.rest

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** JSON settings for the REST API: unknown fields are ignored, nulls are written out. */
val ApiJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** java.* types as ISO strings, the same format the API used before (e.g. "2026-12-15T22:20:39.028Z", "2026-12-15"). */
private abstract class StringSerializer<T : Any>(name: String, private val parse: (String) -> T) : KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): T {
        val text = decoder.decodeString()
        return try {
            parse(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("'$text' is not a valid ${descriptor.serialName}")
        }
    }
}

object UuidSerializer : KSerializer<UUID> by object : StringSerializer<UUID>("UUID", UUID::fromString) {}
object InstantSerializer : KSerializer<Instant> by object : StringSerializer<Instant>("Instant", Instant::parse) {}
object LocalDateSerializer : KSerializer<LocalDate> by object : StringSerializer<LocalDate>("LocalDate", LocalDate::parse) {}
