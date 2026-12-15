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

    private fun cmd(expiresOn: LocalDate = LocalDate.of(2025, 1, 20), queryId: String? = " 987654 ") =
        SaveBrokerCredentialsCommand(ACCOUNT, " $token ", queryId, expiresOn)

    @Test fun `save stores the token and reports only a hint and the expiry`() = runTest {
        givenAccount()
        val status = service.save(cmd())

        assertEquals("****1234", status.tokenHint)
        assertEquals("987654", status.queryId)
        assertEquals(14, status.daysUntilExpiry)
        assertTrue(status.expiresSoon)
        assertFalse(status.expired)
        assertEquals(token, store.store.getValue(ACCOUNT).token.value)
        assertFalse(token in status.toString())
        assertFalse(token in store.store.getValue(ACCOUNT).toString(), "the domain object never prints the token")
        assertFalse(token in cmd().toString())
    }

    @Test fun `saving again replaces the old token`() = runTest {
        givenAccount()
        service.save(cmd())
        service.save(cmd(expiresOn = LocalDate.of(2025, 12, 31)).copy(token = "NEW-TOKEN-ABCDEFGH-9999"))
        assertEquals("NEW-TOKEN-ABCDEFGH-9999", store.store.getValue(ACCOUNT).token.value)
        assertFalse(service.status(ACCOUNT)!!.expiresSoon)
    }

    @Test fun `expired tokens are reported as expired`() = runTest {
        givenAccount()
        service.save(cmd(expiresOn = LocalDate.of(2025, 1, 6)))
        assertFalse(service.status(ACCOUNT)!!.expired, "valid through its expiry day")
        store.save(store.store.getValue(ACCOUNT).copy(tokenExpiresOn = LocalDate.of(2025, 1, 1)))
        val status = service.status(ACCOUNT)!!
        assertTrue(status.expired)
        assertEquals(-5, status.daysUntilExpiry)
    }

    @Test fun `validation`() = runTest {
        assertThrows<AccountNotFoundException> { service.save(cmd()) }
        givenAccount()
        assertThrows<IllegalArgumentException> { service.save(cmd(queryId = null)) }.also { assertTrue("queryId" in it.message!!) }
        assertThrows<IllegalArgumentException> { service.save(cmd(expiresOn = LocalDate.of(2025, 1, 5))) }
        assertThrows<IllegalArgumentException> { service.save(cmd().copy(token = "  ")) }
        assertThrows<AccountNotFoundException> { service.status(AccountId.random()) }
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
