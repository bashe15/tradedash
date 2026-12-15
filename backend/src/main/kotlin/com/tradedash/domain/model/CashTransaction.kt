package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Money
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.domain.valueobject.isPositive
import java.math.BigDecimal
import java.time.Instant

enum class CashTransactionType(val affectsPnl: Boolean, val isContribution: Boolean) {
    DEPOSIT(affectsPnl = false, isContribution = true),
    WITHDRAWAL(affectsPnl = false, isContribution = true),
    DIVIDEND(affectsPnl = true, isContribution = false),
    WITHHOLDING_TAX(affectsPnl = true, isContribution = false),
    INTEREST(affectsPnl = true, isContribution = false),
    FEE(affectsPnl = true, isContribution = false),
    OTHER(affectsPnl = false, isContribution = false),
}

/**
 * Non-trade cash movement. [amount] is signed from the account's perspective:
 * deposits/dividends/interest are positive, withdrawals/taxes/fees negative.
 */
data class CashTransaction(
    val accountId: AccountId,
    val broker: BrokerType,
    val externalId: String,
    val type: CashTransactionType,
    val ticker: Ticker?,
    val amount: Money,
    val fxRateToBase: BigDecimal,
    val baseCurrency: Currency,
    val settledAt: Instant,
) {
    init {
        require(externalId.isNotBlank()) { "CashTransaction externalId must not be blank" }
        require(fxRateToBase.isPositive()) { "CashTransaction $externalId: fxRateToBase must be positive" }
        require(amount.currency != baseCurrency || fxRateToBase.compareTo(BigDecimal.ONE) == 0) {
            "CashTransaction $externalId: fxRateToBase must be 1 when currency equals base currency"
        }
    }

    val amountBase: Money get() = amount.convert(fxRateToBase, baseCurrency)
}
