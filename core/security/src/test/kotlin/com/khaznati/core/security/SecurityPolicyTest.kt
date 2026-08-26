package com.khaznati.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyDerivationTest {

    @Test
    fun `derivation is deterministic for same inputs`() {
        val salt = KeyDerivation.generateSalt()
        val a = KeyDerivation.deriveKey("1234".toCharArray(), salt, KeyDerivation.PIN_ITERATIONS)
        val b = KeyDerivation.deriveKey("1234".toCharArray(), salt, KeyDerivation.PIN_ITERATIONS)
        assertArrayEquals(a, b)
        assertEquals(32, a.size)
    }

    @Test
    fun `different salt yields different key`() {
        val a = KeyDerivation.deriveKey("1234".toCharArray(), KeyDerivation.generateSalt(), 100_000)
        val b = KeyDerivation.deriveKey("1234".toCharArray(), KeyDerivation.generateSalt(), 100_000)
        assertNotEquals(a.toList(), b.toList())
    }

    @Test
    fun `different pin yields different key`() {
        val salt = KeyDerivation.generateSalt()
        val a = KeyDerivation.deriveKey("1234".toCharArray(), salt, 100_000)
        val b = KeyDerivation.deriveKey("4321".toCharArray(), salt, 100_000)
        assertNotEquals(a.toList(), b.toList())
    }

    @Test
    fun `rejects low iteration counts`() {
        assertThrows(IllegalArgumentException::class.java) {
            KeyDerivation.deriveKey("1234".toCharArray(), KeyDerivation.generateSalt(), 1000)
        }
    }
}

class PinPolicyTest {

    @Test
    fun `accepts valid pins`() {
        assertEquals(PinPolicy.Verdict.OK, PinPolicy.validate("4821"))
        assertEquals(PinPolicy.Verdict.OK, PinPolicy.validate("9081726"))
    }

    @Test
    fun `rejects short and long pins`() {
        assertEquals(PinPolicy.Verdict.TOO_SHORT, PinPolicy.validate("123"))
        assertEquals(PinPolicy.Verdict.TOO_LONG, PinPolicy.validate("1".repeat(13)))
    }

    @Test
    fun `rejects non digits`() {
        assertEquals(PinPolicy.Verdict.NOT_DIGITS, PinPolicy.validate("12a4"))
    }

    @Test
    fun `rejects trivial patterns`() {
        assertEquals(PinPolicy.Verdict.ALL_SAME_DIGITS, PinPolicy.validate("0000"))
        assertEquals(PinPolicy.Verdict.SEQUENTIAL, PinPolicy.validate("1234"))
        assertEquals(PinPolicy.Verdict.SEQUENTIAL, PinPolicy.validate("9876"))
        assertEquals(PinPolicy.Verdict.OK, PinPolicy.validate("1235"))
    }
}

class ThrottlePolicyTest {

    @Test
    fun `no lock for first attempts`() {
        for (i in 1..ThrottlePolicy.FREE_ATTEMPTS) {
            assertEquals(0L, ThrottlePolicy.lockDurationAfterFailure(i))
        }
    }

    @Test
    fun `lock doubles after free attempts`() {
        assertEquals(30_000L, ThrottlePolicy.lockDurationAfterFailure(ThrottlePolicy.FREE_ATTEMPTS + 1))
        assertEquals(60_000L, ThrottlePolicy.lockDurationAfterFailure(ThrottlePolicy.FREE_ATTEMPTS + 2))
        assertEquals(120_000L, ThrottlePolicy.lockDurationAfterFailure(ThrottlePolicy.FREE_ATTEMPTS + 3))
    }

    @Test
    fun `lock is capped at 24 hours`() {
        assertEquals(
            ThrottlePolicy.MAX_LOCK_MILLIS,
            ThrottlePolicy.lockDurationAfterFailure(1000),
        )
    }

    @Test
    fun `remaining lock time`() {
        assertTrue(ThrottlePolicy.isLocked(lockUntilEpochMillis = 500, nowEpochMillis = 100))
        assertFalse(ThrottlePolicy.isLocked(lockUntilEpochMillis = 100, nowEpochMillis = 500))
        assertEquals(400L, ThrottlePolicy.remainingLockMillis(500, 100))
        assertEquals(0L, ThrottlePolicy.remainingLockMillis(100, 500))
    }
}

class RecoveryNormalizerTest {

    @Test
    fun `arabic letter forms are unified`() {
        assertEquals(
            RecoveryNormalizer.normalize("أحمد علي"),
            RecoveryNormalizer.normalize("احمد على"),
        )
        assertEquals(
            RecoveryNormalizer.normalize("مكة"),
            RecoveryNormalizer.normalize("مكه"),
        )
    }

    @Test
    fun `diacritics and tatweel are removed`() {
        assertEquals(
            RecoveryNormalizer.normalize("مُحَمَّد"),
            RecoveryNormalizer.normalize("محمد"),
        )
        assertEquals(
            RecoveryNormalizer.normalize("عـــلي"),
            RecoveryNormalizer.normalize("علي"),
        )
    }

    @Test
    fun `case and whitespace are canonicalized`() {
        assertEquals(
            RecoveryNormalizer.normalize("  My   First   School "),
            RecoveryNormalizer.normalize("my first school"),
        )
    }

    @Test
    fun `different answers normalize differently`() {
        assertNotEquals(
            RecoveryNormalizer.normalize("صنعاء"),
            RecoveryNormalizer.normalize("عدن"),
        )
    }

    @Test
    fun `combined secret keeps answer boundary`() {
        val a = RecoveryNormalizer.combinedSecret("ab", "cd")
        val b = RecoveryNormalizer.combinedSecret("a", "bcd")
        assertFalse(a.contentEquals(b))
    }
}

class ChecksumsTest {

    @Test
    fun `known sha256 vector`() {
        // SHA-256("abc") — FIPS 180-2 test vector
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Checksums.sha256Hex("abc".toByteArray()),
        )
    }

    @Test
    fun `stream and bytes variants agree`() {
        val data = "خزنتي".toByteArray()
        assertEquals(
            Checksums.sha256Hex(data),
            Checksums.sha256Hex(data.inputStream()),
        )
    }
}

class SecureBytesTest {

    @Test
    fun `wipe zeroes arrays`() {
        val bytes = byteArrayOf(1, 2, 3)
        SecureBytes.wipe(bytes)
        assertArrayEquals(byteArrayOf(0, 0, 0), bytes)
    }

    @Test
    fun `constant time equals behaves like content equals`() {
        assertTrue(SecureBytes.constantTimeEquals(byteArrayOf(1, 2), byteArrayOf(1, 2)))
        assertFalse(SecureBytes.constantTimeEquals(byteArrayOf(1, 2), byteArrayOf(1, 3)))
    }
}
