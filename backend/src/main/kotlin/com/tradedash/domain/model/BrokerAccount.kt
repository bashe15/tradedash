package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import java.time.Instant

data class BrokerAccount(
    val id: AccountId,
    val brokerType: BrokerType,
    val alias: String,
    val baseCurrency: Currency,
    val createdAt: Instant,
) {
    init {
        require(alias.isNotBlank()) { "Account alias must not be blank" }
        require(alias.length <= 128) { "Account alias must be at most 128 characters" }
    }
}
