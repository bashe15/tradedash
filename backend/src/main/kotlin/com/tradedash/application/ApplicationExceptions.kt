package com.tradedash.application

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.UserId

sealed class ApplicationException(message: String) : RuntimeException(message)

class AccountNotFoundException(val accountId: AccountId) : ApplicationException("Broker account $accountId not found")

class BrokerNotConfiguredException(val broker: BrokerType) : ApplicationException("No report adapter configured for broker $broker")

class CredentialsMissingException(val accountId: AccountId) :
    ApplicationException("No broker credentials stored for account $accountId; save them with PUT /api/accounts/$accountId/credentials")

class CredentialsExpiredException(val accountId: AccountId, val expiredOn: java.time.LocalDate) :
    ApplicationException("The broker credentials for account $accountId expired on $expiredOn; generate new ones and save them")

/** The stored token can't be decrypted, e.g. because CREDENTIALS_ENCRYPTION_KEY changed. */
class CredentialsUnreadableException(val accountId: AccountId) :
    ApplicationException("The stored broker token for account $accountId can't be decrypted (was the encryption key changed?); save the credentials again")

class SyncAlreadyRunningException(val accountId: AccountId) : ApplicationException("A sync is already running for account $accountId")

class UserNotFoundException(val userId: UserId) : ApplicationException("User $userId not found")

class UsernameTakenException(val username: String) : ApplicationException("Username '$username' is already taken")

class IncorrectPasswordException : ApplicationException("The current password is incorrect")

class NoBrokerAccountsException : ApplicationException("No broker accounts registered")

class MixedBaseCurrencyException(val currencies: Set<Currency>) :
    ApplicationException("Selected accounts use different base currencies: ${currencies.joinToString()}")

class FxRateUnavailableException(from: Currency, to: Currency, date: java.time.LocalDate, cause: Throwable? = null) :
    ApplicationException("No FX rate available for $from->$to on $date") {
    init { cause?.let(::initCause) }
}
