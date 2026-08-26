package com.khaznati.app

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.khaznati.app.data.model.Vault
import com.khaznati.app.data.repository.UnlockResult
import com.khaznati.app.data.repository.VaultRepository
import com.khaznati.app.feature.unlock.UnlockViewModel
import com.khaznati.core.security.ThrottlePolicy
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * State-machine tests for the unlock flow UI contract: initial load, wrong-PIN
 * feedback, throttle lockout display, and success signalling.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UnlockViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: VaultRepository
    private lateinit var viewModel: UnlockViewModel

    private val vault = Vault(
        id = 7L,
        name = "Main",
        createdAt = 0L,
        hasRecovery = true,
        hasBiometric = true,
        failCount = 0,
        lockUntilEpochMillis = 0L,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = mockk(relaxed = true)
        coEvery { repository.getVault(7L) } returns vault
        coEvery { repository.remainingLockMillis(7L) } returns 0L
        viewModel = UnlockViewModel(repository, SavedStateHandle(mapOf("vaultId" to 7L)))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state loads vault metadata`() = runTest(dispatcher) {
        viewModel.state.test {
            var state = awaitItem()
            // initial empty state then loaded vault
            if (state.vaultName.isEmpty()) state = awaitItem()
            assertEquals("Main", state.vaultName)
            assertTrue(state.hasBiometric)
            assertTrue(state.hasRecovery)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `wrong pin surfaces error`() = runTest(dispatcher) {
        coEvery { repository.unlockWithPin(7L, "0000") } returns UnlockResult.WrongSecret
        viewModel.submitPin("0000")
        viewModel.state.test {
            var state = awaitItem()
            if (state.errorRes == null) state = awaitItem()
            assertEquals(R.string.wrong_pin, state.errorRes)
            assertTrue(!state.unlocked)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `throttled unlock reports remaining time`() = runTest(dispatcher) {
        coEvery { repository.unlockWithPin(7L, "0000") } returns
            UnlockResult.TemporarilyLocked(30_000L)
        viewModel.submitPin("0000")
        viewModel.state.test {
            var state = awaitItem()
            if (state.lockedRemainingMillis == 0L) state = awaitItem()
            assertEquals(30_000L, state.lockedRemainingMillis)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `successful pin unlock flips unlocked flag`() = runTest(dispatcher) {
        coEvery { repository.unlockWithPin(7L, "48213") } returns UnlockResult.Success
        viewModel.submitPin("48213")
        viewModel.state.test {
            var state = awaitItem()
            if (!state.unlocked) state = awaitItem()
            assertTrue(state.unlocked)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `attempts left reflect stored fail count`() = runTest(dispatcher) {
        coEvery { repository.getVault(7L) } returns vault.copy(failCount = ThrottlePolicy.FREE_ATTEMPTS - 2)
        val vm = UnlockViewModel(repository, SavedStateHandle(mapOf("vaultId" to 7L)))
        vm.state.test {
            var state = awaitItem()
            if (state.attemptsLeft == ThrottlePolicy.FREE_ATTEMPTS) state = awaitItem()
            assertEquals(2, state.attemptsLeft)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
