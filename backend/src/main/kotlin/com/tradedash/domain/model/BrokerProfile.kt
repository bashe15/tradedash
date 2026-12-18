package com.tradedash.domain.model

import com.tradedash.domain.valueobject.BrokerType
import java.time.LocalDate

/**
 * One field a broker needs to sign in. [secret] fields are encrypted at rest and never returned (only a masked hint);
 * the others are plain settings, returned as stored.
 */
data class CredentialField(
    val key: String,
    val label: String,
    val secret: Boolean,
    val required: Boolean = true,
    val maxLength: Int = if (secret) SecretToken.MAX_LENGTH else 128,
    val help: String? = null,
)

/**
 * What TradeDash knows about a broker without talking to it: its name, the credential fields it needs and whether
 * those credentials expire. Adding a broker means adding a [BrokerType] value and its profile in [BrokerProfiles];
 * the REST API, the database and the web UI take the fields from here.
 */
data class BrokerProfile(
    val broker: BrokerType,
    val displayName: String,
    val fields: List<CredentialField>,
    /** True when the broker's credentials have a known last day (IBKR Flex tokens); then an expiry date is required. */
    val expiryRequired: Boolean,
    val expiryHelp: String? = null,
) {
    init {
        require(fields.map { it.key }.toSet().size == fields.size) { "Duplicate credential field in $broker profile" }
        require(fields.any { it.secret }) { "$broker profile needs at least one secret field" }
    }

    fun field(key: String): CredentialField? = fields.firstOrNull { it.key == key }

    /**
     * Checks credentials typed by a user against this profile.
     * @throws IllegalArgumentException with a message that is safe to show (it never contains a secret value)
     */
    fun validate(secrets: Map<String, String>, settings: Map<String, String>, expiresOn: LocalDate?) {
        for ((key, _) in secrets) {
            val field = field(key)
            require(field != null) { "Unknown credential '$key' for $displayName; expected one of ${keys()}" }
            require(field.secret) { "'$key' is a setting for $displayName, send it in 'settings', not 'secrets'" }
        }
        for ((key, value) in settings) {
            val field = field(key)
            require(field != null) { "Unknown setting '$key' for $displayName; expected one of ${keys()}" }
            require(!field.secret) { "'$key' is a secret for $displayName, send it in 'secrets', not 'settings'" }
            require(value.length <= field.maxLength) { "'$key' must be at most ${field.maxLength} characters" }
        }
        for (field in fields) {
            val value = if (field.secret) secrets[field.key] else settings[field.key]
            if (field.required) require(value != null) { "'${field.key}' (${field.label}) is required for $displayName" }
            if (field.secret && value != null) require(value.length <= field.maxLength) { "'${field.key}' must be at most ${field.maxLength} characters" }
        }
        if (expiryRequired) require(expiresOn != null) { "'expiresOn' is required for $displayName credentials" }
    }

    private fun keys() = fields.joinToString { it.key }
}

/** Credential field keys of Interactive Brokers (Flex Web Service). */
object IbkrFields {
    const val TOKEN = "token"
    const val QUERY_ID = "queryId"
}

/** Credential field keys of Trading 212 (public API, key + secret). */
object Trading212Fields {
    const val API_KEY = "apiKey"
    const val API_SECRET = "apiSecret"
}

object BrokerProfiles {
    /** Exhaustive: a new [BrokerType] doesn't compile until it has a profile. */
    fun of(broker: BrokerType): BrokerProfile = when (broker) {
        BrokerType.IBKR -> BrokerProfile(
            broker = broker,
            displayName = "Interactive Brokers",
            fields = listOf(
                CredentialField(
                    IbkrFields.TOKEN, "Flex Web Service token", secret = true,
                    help = "Client Portal > Settings > Reporting > Flex Web Service",
                ),
                CredentialField(
                    IbkrFields.QUERY_ID, "Activity Flex Query ID", secret = false, maxLength = 64,
                    help = "The query must be set to XML and cover exactly one IBKR account",
                ),
            ),
            expiryRequired = true,
            expiryHelp = "Last day the token works, as shown by IBKR when it was generated",
        )
        BrokerType.TRADING_212 -> BrokerProfile(
            broker = broker,
            displayName = "Trading 212",
            fields = listOf(
                CredentialField(Trading212Fields.API_KEY, "API key", secret = true, help = "Trading 212 app > Settings > API"),
                CredentialField(Trading212Fields.API_SECRET, "API secret", secret = true, help = "Shown once, when the key is generated"),
            ),
            expiryRequired = false,
        )
    }

    val all: List<BrokerProfile> get() = BrokerType.entries.map(::of)
}
