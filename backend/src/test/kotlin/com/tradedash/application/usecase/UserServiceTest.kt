package com.tradedash.application.usecase

import com.tradedash.application.IncorrectPasswordException
import com.tradedash.application.UserNotFoundException
import com.tradedash.application.UsernameTakenException
import com.tradedash.application.port.inbound.ChangePasswordCommand
import com.tradedash.application.port.inbound.CreateUserCommand
import com.tradedash.application.port.inbound.UpdateUserCommand
import com.tradedash.domain.valueobject.UserId
import com.tradedash.support.FakePasswordHasher
import com.tradedash.support.InMemoryUsers
import com.tradedash.support.T0
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.ZoneOffset

class UserServiceTest {
    private val users = InMemoryUsers()
    private val service = UserService(users, FakePasswordHasher(), Clock.fixed(T0, ZoneOffset.UTC))
    private fun create(username: String = " Jovan ", password: String = "s3cret-pass") =
        CreateUserCommand(username, password, " Jovan ", "Bojchevski")

    @Test fun `create normalizes the username and stores only the hash`() = runTest {
        val user = service.create(create())
        assertEquals("jovan", user.username)
        assertEquals("Jovan", user.firstName)
        assertEquals("hashed:s3cret-pass", user.passwordHash.value)
        assertFalse("s3cret-pass" in user.toString())
        assertFalse("s3cret-pass" in create().toString())
        assertEquals(listOf(user), service.list())
    }

    @Test fun `usernames are unique, case-insensitively`() = runTest {
        service.create(create())
        assertThrows<UsernameTakenException> { service.create(create(username = "JOVAN")) }
    }

    @Test fun `validation`() = runTest {
        assertThrows<IllegalArgumentException> { service.create(create(password = "short")) }
        assertThrows<IllegalArgumentException> { service.create(create(password = "x".repeat(73))) }
        assertThrows<IllegalArgumentException> { service.create(create(username = "a b")) }
        assertThrows<IllegalArgumentException> { service.create(create(username = "ab")) }
        assertThrows<IllegalArgumentException> { service.create(create().copy(firstName = " ")) }
        assertTrue(users.store.isEmpty())
    }

    @Test fun `update changes names and username, but not to a taken one`() = runTest {
        val jovan = service.create(create())
        service.create(create(username = "other"))
        val updated = service.update(UpdateUserCommand(jovan.id, "jovan.b", "J", "B"))
        assertEquals("jovan.b", updated.username)
        assertEquals(jovan.passwordHash, updated.passwordHash)
        assertEquals(jovan.createdAt, updated.createdAt)
        assertThrows<UsernameTakenException> { service.update(UpdateUserCommand(jovan.id, "Other", "J", "B")) }
        assertThrows<UserNotFoundException> { service.update(UpdateUserCommand(UserId.random(), "x123", "J", "B")) }
    }

    @Test fun `changing the password needs the current one`() = runTest {
        val jovan = service.create(create())
        assertThrows<IncorrectPasswordException> { service.changePassword(ChangePasswordCommand(jovan.id, "wrong-pass", "new-password-1")) }
        assertThrows<IllegalArgumentException> { service.changePassword(ChangePasswordCommand(jovan.id, "s3cret-pass", "short")) }
        service.changePassword(ChangePasswordCommand(jovan.id, "s3cret-pass", "new-password-1"))
        assertEquals("hashed:new-password-1", service.get(jovan.id).passwordHash.value)
    }

    @Test fun `delete`() = runTest {
        val jovan = service.create(create())
        service.delete(jovan.id)
        assertThrows<UserNotFoundException> { service.get(jovan.id) }
        assertThrows<UserNotFoundException> { service.delete(jovan.id) }
    }
}
