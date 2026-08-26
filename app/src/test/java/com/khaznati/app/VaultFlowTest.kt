package com.khaznati.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.app.data.crypto.VaultKeyManager
import com.khaznati.app.data.local.db.AppDatabase
import com.khaznati.app.data.repository.NotesRepository
import com.khaznati.app.data.repository.UnlockResult
import com.khaznati.app.data.repository.VaultRepository
import com.khaznati.core.security.AesGcmCrypto
import com.khaznati.core.security.ThrottlePolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end tests of the security-critical vault flows against a real (in-memory)
 * Room database, the real crypto core, and a fake Keystore. These cover:
 * PIN unlock, wrong-PIN throttling, recovery unlock (with Arabic normalization),
 * PIN change, biometric enroll+unlock, vault isolation, cascade deletion, and
 * encrypted note storage.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultFlowTest {

    private lateinit var db: AppDatabase
    private lateinit var keyManager: VaultKeyManager
    private lateinit var biometrics: FakeBiometricKeyProvider
    private lateinit var fileStore: EncryptedFileStore
    private lateinit var vaults: VaultRepository
    private lateinit var notes: NotesRepository

    private val pin = "48213"
    private val q1 = "اسم مدرستك الأولى؟"
    private val a1 = "مدرسة الوحدة"
    private val q2 = "Name of your first pet?"
    private val a2 = "Sultan"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        keyManager = VaultKeyManager()
        biometrics = FakeBiometricKeyProvider()
        fileStore = EncryptedFileStore(context, keyManager)
        vaults = VaultRepository(db.vaultDao(), keyManager, biometrics, fileStore)
        notes = NotesRepository(db.noteDao(), keyManager)
    }

    @After
    fun tearDown() {
        db.close()
        keyManager.lock()
    }

    private suspend fun createAndUnlock(): Long {
        val id = vaults.createVault("خزنتي الرئيسية", pin, q1, a1, q2, a2)
        assertEquals(UnlockResult.Success, vaults.unlockWithPin(id, pin))
        return id
    }

    @Test
    fun `create vault then unlock with correct pin succeeds`() = runTest {
        val id = vaults.createVault("Main", pin, q1, a1, q2, a2)
        assertTrue(id > 0)
        assertFalse(keyManager.isUnlocked)
        assertEquals(UnlockResult.Success, vaults.unlockWithPin(id, pin))
        assertTrue(keyManager.isUnlocked)
        assertEquals(id, keyManager.unlockedVaultId)
    }

    @Test
    fun `wrong pin fails and increments throttle counter`() = runTest {
        val id = vaults.createVault("Main", pin, q1, a1, q2, a2)
        assertEquals(UnlockResult.WrongSecret, vaults.unlockWithPin(id, "99999"))
        val vault = vaults.getVault(id)!!
        assertEquals(1, vault.failCount)
        assertFalse(keyManager.isUnlocked)
    }

    @Test
    fun `vault locks temporarily after exceeding free attempts`() = runTest {
        val id = vaults.createVault("Main", pin, q1, a1, q2, a2)
        repeat(ThrottlePolicy.FREE_ATTEMPTS + 1) {
            val result = vaults.unlockWithPin(id, "99999")
            // last attempt must have triggered the temporary lock for subsequent tries
            assertTrue(result == UnlockResult.WrongSecret || result is UnlockResult.TemporarilyLocked)
        }
        val locked = vaults.unlockWithPin(id, pin) // even the CORRECT pin is blocked
        assertTrue(locked is UnlockResult.TemporarilyLocked)
        assertTrue((locked as UnlockResult.TemporarilyLocked).remainingMillis > 0)
    }

    @Test
    fun `recovery unlock works with normalized answer variants then forces new pin`() = runTest {
        val id = createAndUnlock()
        keyManager.lock()

        // "مدرسة الوحدة" typed with different Arabic letter forms + spacing must still work
        assertEquals(
            UnlockResult.Success,
            vaults.unlockWithRecovery(id, "  مدرسة   الوحده ", "sultan"),
        )
        assertTrue(keyManager.isUnlocked)

        // force a new PIN after recovery
        val result = vaults.setPinOnUnlockedVault(id, "73920")
        assertEquals(UnlockResult.Success, result)
        keyManager.lock()
        assertEquals(UnlockResult.WrongSecret, vaults.unlockWithPin(id, pin)) // old PIN dead
        assertEquals(UnlockResult.Success, vaults.unlockWithPin(id, "73920"))
    }

    @Test
    fun `wrong recovery answers fail`() = runTest {
        val id = createAndUnlock()
        keyManager.lock()
        assertEquals(UnlockResult.WrongSecret, vaults.unlockWithRecovery(id, "خطأ", "wrong"))
        assertFalse(keyManager.isUnlocked)
    }

    @Test
    fun `biometric enrollment and unlock round-trip`() = runTest {
        val id = createAndUnlock()

        val enrollCipher = vaults.prepareBiometricEnrollment(id)
        assertNotNull(enrollCipher)
        assertTrue(vaults.completeBiometricEnrollment(id, enrollCipher!!))
        assertTrue(vaults.hasBiometric(id))

        keyManager.lock()
        assertFalse(keyManager.isUnlocked)

        val unlockCipher = vaults.biometricUnlockCipher(id)
        assertNotNull(unlockCipher)
        assertEquals(UnlockResult.Success, vaults.completeBiometricUnlock(id, unlockCipher!!))
        assertTrue(keyManager.isUnlocked)

        // disabling removes the wrapped key
        vaults.disableBiometric(id)
        assertFalse(vaults.hasBiometric(id))
        keyManager.lock()
        assertNull(vaults.biometricUnlockCipher(id))
    }

    @Test
    fun `change pin rejects wrong old pin and rotates correctly`() = runTest {
        val id = createAndUnlock()
        assertEquals(UnlockResult.WrongSecret, vaults.changePin(id, "00000", "57392"))
        val result = vaults.changePin(id, pin, "57392")
        assertEquals(UnlockResult.Success, result)
        keyManager.lock()
        assertEquals(UnlockResult.WrongSecret, vaults.unlockWithPin(id, pin))
        assertEquals(UnlockResult.Success, vaults.unlockWithPin(id, "57392"))
    }

    @Test
    fun `notes are stored encrypted and isolated per vault`() = runTest {
        val vaultA = createAndUnlock()
        notes.save(vaultA, null, "حساب البنك", "الرقم السري 1234")

        // second vault
        val idB = vaults.createVault("Work", "83017", q1, "answer one", q2, "answer two")
        assertEquals(UnlockResult.Success, vaults.unlockWithPin(idB, "83017"))
        notes.save(idB, null, "Work note", "meeting at 5")

        // vault B must not see vault A's note
        val notesB = notes.observe(idB).first()
        assertEquals(1, notesB.size)
        assertEquals("Work note", notesB.first().title)

        // back to vault A
        keyManager.lock()
        assertEquals(UnlockResult.Success, vaults.unlockWithPin(vaultA, pin))
        val notesA = notes.observe(vaultA).first()
        assertEquals(1, notesA.size)
        assertEquals("الرقم السري 1234", notesA.first().body)

        // raw DB row must NOT contain the plaintext body
        val entity = db.noteDao().findById(vaultA, notesA.first().id)!!
        val rawString = String(entity.bodyCipher, Charsets.ISO_8859_1)
        assertFalse(rawString.contains("1234"))
        assertFalse(rawString.contains("الرقم"))
        // ciphertext must be a valid sealed blob
        assertTrue(entity.bodyCipher.size > AesGcmCrypto.SINGLE_SHOT_NONCE_BYTES)
    }

    @Test
    fun `deleting a vault cascades rows and wipes key session`() = runTest {
        val id = createAndUnlock()
        notes.save(id, null, "to be deleted", "secret")
        assertEquals(1, notes.observe(id).first().size)

        vaults.deleteVault(id)

        assertFalse(keyManager.isUnlocked)
        assertNull(vaults.getVault(id))
        assertEquals(0, db.noteDao().observeCount(id).first())
    }

    @Test
    fun `unlocking another vault wipes the previous key`() = runTest {
        val idA = createAndUnlock()
        val idB = vaults.createVault("Second", "94012", q1, "x1", q2, "x2")
        assertEquals(UnlockResult.Success, vaults.unlockWithPin(idB, "94012"))
        assertEquals(idB, keyManager.unlockedVaultId)
        // old vault is no longer accessible without re-auth
        var threw = false
        try {
            keyManager.requireKey(idA)
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
    }
}
