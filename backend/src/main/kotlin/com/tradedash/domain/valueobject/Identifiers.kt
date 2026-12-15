package com.tradedash.domain.valueobject

import java.util.UUID

@JvmInline
value class AccountId(val value: UUID) {
    override fun toString(): String = value.toString()
    companion object { fun random(): AccountId = AccountId(UUID.randomUUID()) }
}

@JvmInline
value class SyncRunId(val value: UUID) {
    override fun toString(): String = value.toString()
    companion object { fun random(): SyncRunId = SyncRunId(UUID.randomUUID()) }
}

@JvmInline
value class UserId(val value: UUID) {
    override fun toString(): String = value.toString()
    companion object { fun random(): UserId = UserId(UUID.randomUUID()) }
}
