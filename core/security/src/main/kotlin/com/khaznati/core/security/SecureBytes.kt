package com.khaznati.core.security

import java.security.MessageDigest

/** Helpers to reduce the lifetime of sensitive byte material in memory. */
object SecureBytes {

    /** Overwrites [bytes] with zeros. Best-effort: the JVM may still hold copies. */
    fun wipe(bytes: ByteArray?) {
        bytes?.fill(0)
    }

    fun wipe(chars: CharArray?) {
        chars?.fill('\u0000')
    }

    /** Constant-time comparison to avoid timing side channels on verifiers. */
    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)
}
