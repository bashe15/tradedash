package com.tradedash.support

import com.tradedash.application.port.TradeFilter
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.application.port.outbound.CashTransactionRepositoryPort
import com.tradedash.application.port.outbound.ClosedTradeRepositoryPort
import com.tradedash.application.port.outbound.ExecutionRepositoryPort
import com.tradedash.application.port.outbound.FxRatePort
import com.tradedash.application.port.outbound.SyncRunRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.model.CashTransaction
import com.tradedash.domain.model.ClosedTrade
import com.tradedash.domain.model.Execution
import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.SyncRunId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import java.math.BigDecimal
import java.time.LocalDate

class InMemoryAccounts : BrokerAccountRepositoryPort {
    val store = linkedMapOf<AccountId, BrokerAccount>()
    override suspend fun save(account: BrokerAccount) = account.also { store[it.id] = it }
    override suspend fun findById(id: AccountId) = store[id]
    override fun findAll(): Flow<BrokerAccount> = store.values.toList().asFlow()
}

class InMemoryExecutions : ExecutionRepositoryPort {
    val store = linkedMapOf<Pair<BrokerType, String>, Execution>()
    override suspend fun insertIfAbsent(executions: List<Execution>): Int =
        executions.count { store.putIfAbsent(it.broker to it.externalId, it) == null }
    override fun findByAccount(accountId: AccountId) = store.values.filter { it.accountId == accountId }.asFlow()
}

class InMemoryCashTransactions : CashTransactionRepositoryPort {
    val store = linkedMapOf<Pair<BrokerType, String>, CashTransaction>()
    override suspend fun insertIfAbsent(transactions: List<CashTransaction>): Int =
        transactions.count { store.putIfAbsent(it.broker to it.externalId, it) == null }
    override fun find(accountIds: Set<AccountId>, range: DateRange?) =
        store.values.filter { it.accountId in accountIds && (range == null || it.settledAt in range) }.asFlow()
}

class InMemoryClosedTrades : ClosedTradeRepositoryPort {
    val store = mutableMapOf<AccountId, List<ClosedTrade>>()
    override suspend fun replaceForAccount(accountId: AccountId, trades: List<ClosedTrade>) { store[accountId] = trades }
    override fun find(filter: TradeFilter): Flow<ClosedTrade> {
        val ids = requireNotNull(filter.accountIds) { "accountIds must be resolved before reaching the repository" }
        return store.filterKeys { it in ids }.values.flatten()
            .filter { filter.ticker == null || it.ticker == filter.ticker }
            .filter { filter.range == null || it.exitTime in filter.range!! }
            .sortedBy { it.exitTime }
            .drop(filter.offset)
            .let { if (filter.limit != null) it.take(filter.limit!!) else it }
            .asFlow()
    }
}

class InMemorySyncRuns : SyncRunRepositoryPort {
    val store = linkedMapOf<SyncRunId, SyncRun>()
    override suspend fun save(run: SyncRun) = run.also { store[it.id] = it }
    override fun findRecent(accountId: AccountId, limit: Int) =
        store.values.filter { it.accountId == accountId }.sortedByDescending { it.startedAt }.take(limit).asFlow()
}

class FakeFxRates(private val rates: Map<Pair<Currency, Currency>, BigDecimal> = emptyMap()) : FxRatePort {
    var calls = 0
    override suspend fun rate(from: Currency, to: Currency, date: LocalDate): BigDecimal {
        calls++
        return rates[from to to] ?: error("no rate $from->$to")
    }
}

class FakeBrokerReports(override val broker: BrokerType, var report: suspend () -> BrokerReport) : BrokerReportPort {
    val usedTokens = mutableListOf<String>()
    override suspend fun fetchReport(account: BrokerAccount, credentials: BrokerCredentials, range: DateRange?): BrokerReport {
        usedTokens += credentials.secrets.values.first().value
        return report()
    }
}

class InMemoryCredentials : BrokerCredentialsRepositoryPort {
    val store = linkedMapOf<AccountId, BrokerCredentials>()
    override suspend fun save(credentials: BrokerCredentials) = credentials.also { store[it.accountId] = it }
    override suspend fun findByAccount(accountId: AccountId) = store[accountId]
    override suspend fun delete(accountId: AccountId) = store.remove(accountId) != null
}

/** Valid IBKR-style credentials for [accountId]. */
fun credentials(accountId: AccountId, expiresOn: LocalDate = LocalDate.of(2099, 1, 1), token: String = "TEST-FLEX-TOKEN-0001") =
    BrokerCredentials(accountId, mapOf("token" to SecretToken(token)), mapOf("queryId" to "123456"), expiresOn, java.time.Instant.EPOCH)

class InMemoryUsers : com.tradedash.application.port.outbound.UserRepositoryPort {
    val store = linkedMapOf<com.tradedash.domain.valueobject.UserId, com.tradedash.domain.model.User>()
    override suspend fun save(user: com.tradedash.domain.model.User) = user.also {
        if (store.values.any { u -> u.username == it.username && u.id != it.id }) {
            throw com.tradedash.application.UsernameTakenException(it.username)
        }
        store[it.id] = it
    }
    override suspend fun findById(id: com.tradedash.domain.valueobject.UserId) = store[id]
    override suspend fun findByUsername(username: String) = store.values.firstOrNull { it.username == username }
    override suspend fun findAll() = store.values.sortedBy { it.username }
    override suspend fun delete(id: com.tradedash.domain.valueobject.UserId) = store.remove(id) != null
}

/** Reversible "hash" so tests stay fast; the real BCrypt adapter has its own test. */
class FakePasswordHasher : com.tradedash.application.port.outbound.PasswordHasherPort {
    override suspend fun hash(password: String) = com.tradedash.domain.model.PasswordHash("hashed:$password")
    override suspend fun matches(password: String, hash: com.tradedash.domain.model.PasswordHash) = hash.value == "hashed:$password"
}

class InMemoryPositionMarks : com.tradedash.application.port.outbound.PositionMarkRepositoryPort {
    val store = linkedMapOf<AccountId, List<com.tradedash.domain.model.PositionMark>>()
    override suspend fun replaceForAccount(accountId: AccountId, marks: List<com.tradedash.domain.model.PositionMark>) {
        store[accountId] = marks
    }
    override suspend fun findByAccounts(accountIds: Collection<AccountId>) = accountIds.flatMap { store[it].orEmpty() }
}
