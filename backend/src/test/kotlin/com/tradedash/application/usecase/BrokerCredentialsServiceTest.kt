package com.tradedash.application.usecase

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.port.inbound.SaveBrokerCredentialsCommand
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.support.ACCOUNT
import com.tradedash.support.InMemoryAccounts
import com.tradedash.support.InMemoryCredentials
import com.tradedash.support.T0
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

class BrokerCredentialsServiceTest {
    private val accounts = InMemoryAccounts()
    private val store = InMemoryCredentials()
    private val service = BrokerCredentialsService(accounts, store, Clock.fixed(T0, ZoneOffset.UTC)) // today = 2025-01-06
    private val token = "123456789012345678901234"

    private suspend fun givenAccount(broker: BrokerType = BrokerType.IBKR) =
        accounts.save(BrokerAccount(ACCOUNT, broker, "Main", Currency.EUR, T0))

    private fun cmd(expiresOn: LocalDate? = LocalDate.of(2025, 1, 20), queryId: String? = " 987654 ", token: String = this.token) =
        SaveBrokerCredentialsCommand(ACCOUNT, mapOf("token" to " $token "), listOfNotNull(queryId?.let { "queryId" to it }).toMap(), expiresOn)

    private fun storedToken() = store.store.getValue(ACCOUNT).secret("token").value

    @Test fun `save stores the token and reports only a hint and the expiry`() = runTest {
        givenAccount()
        val status = service.save(cmd())

        assertEquals(mapOf("token" to "****1234"), status.secretHints)
        assertEquals(mapOf("queryId" to "987654"), status.settings)
        assertEquals(BrokerType.IBKR, status.brokerType)
        assertEquals(14, status.daysUntilExpiry)
        assertTrue(status.expiresSoon)
        assertFalse(status.expired)
        assertEquals(token, storedToken())
        assertFalse(token in status.toString())
        assertFalse(token in store.store.getValue(ACCOUNT).toString(), "the domain object never prints the token")
        assertFalse(token in cmd().toString())
    }

    @Test fun `saving again replaces the old token`() = runTest {
        givenAccount()
        service.save(cmd())
        service.save(cmd(expiresOn = LocalDate.of(2025, 12, 31), token = "NEW-TOKEN-ABCDEFGH-9999"))
        assertEquals("NEW-TOKEN-ABCDEFGH-9999", storedToken())
        assertFalse(service.status(ACCOUNT)!!.expiresSoon)
    }

    @Test fun `expired tokens are reported as expired`() = runTest {
        givenAccount()
        service.save(cmd(expiresOn = LocalDate.of(2025, 1, 6)))
        assertFalse(service.status(ACCOUNT)!!.expired, "valid through its expiry day")
        store.save(store.store.getValue(ACCOUNT).copy(expiresOn = LocalDate.of(2025, 1, 1)))
        val status = service.status(ACCOUNT)!!
        assertTrue(status.expired)
        assertEquals(-5, status.daysUntilExpiry)
    }

    @Test fun `validation`() = runTest {
        assertThrows<AccountNotFoundException> { service.save(cmd()) }
        givenAccount()
        assertThrows<IllegalArgumentException> { service.save(cmd(queryId = null)) }.also { assertTrue("queryId" in it.message!!) }
        assertThrows<IllegalArgumentException> { service.save(cmd(expiresOn = LocalDate.of(2025, 1, 5))) }
        assertThrows<IllegalArgumentException> { service.save(cmd(token = "  ")) }
        assertThrows<IllegalArgumentException> { service.save(cmd(expiresOn = null)) }.also { assertTrue("expiresOn" in it.message!!) }
        assertThrows<IllegalArgumentException> { service.save(cmd().copy(secrets = mapOf("token" to token, "pin" to "1"))) }
            .also { assertTrue("pin" in it.message!! && token !in it.message!!) }
        assertThrows<IllegalArgumentException> { service.save(cmd().copy(settings = mapOf("token" to "x", "queryId" to "1"))) }
        assertThrows<AccountNotFoundException> { service.status(AccountId.random()) }
    }

    @Test fun `Trading 212 needs an API key and secret and no expiry`() = runTest {
        givenAccount(BrokerType.TRADING_212)
        val t212 = SaveBrokerCredentialsCommand(ACCOUNT, mapOf("apiKey" to "KEY-000000000001", "apiSecret" to "SECRET-0000000002"))
        val status = service.save(t212)
        assertEquals(mapOf("apiKey" to "****0001", "apiSecret" to "****0002"), status.secretHints)
        assertNull(status.expiresOn)
        assertNull(status.daysUntilExpiry)
        assertFalse(status.expired)
        assertFalse(status.expiresSoon)
        assertThrows<IllegalArgumentException> { service.save(t212.copy(secrets = mapOf("apiKey" to "KEY-000000000001"))) }
        assertThrows<IllegalArgumentException> { service.save(cmd()) } // IBKR fields on a Trading 212 account
    }

    @Test fun `status and delete`() = runTest {
        givenAccount()
        assertNull(service.status(ACCOUNT))
        assertFalse(service.delete(ACCOUNT))
        service.save(cmd())
        assertTrue(service.delete(ACCOUNT))
        assertNull(service.status(ACCOUNT))
    }
}
