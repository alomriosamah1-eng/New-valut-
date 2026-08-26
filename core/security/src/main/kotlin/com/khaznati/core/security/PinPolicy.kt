package com.khaznati.core.security

/**
 * Validation policy for vault PINs. Deliberately conservative: a numeric PIN
 * between [MIN_LENGTH] and [MAX_LENGTH] digits, rejecting trivially weak
 * patterns (all-same digits, straight sequences) because the PIN space is the
 * primary offline attack surface.
 */
object PinPolicy {

    const val MIN_LENGTH: Int = 4
    const val MAX_LENGTH: Int = 12

    enum class Verdict {
        OK,
        TOO_SHORT,
        TOO_LONG,
        NOT_DIGITS,
        ALL_SAME_DIGITS,
        SEQUENTIAL,
    }

    fun validate(pin: String): Verdict {
        if (pin.length < MIN_LENGTH) return Verdict.TOO_SHORT
        if (pin.length > MAX_LENGTH) return Verdict.TOO_LONG
        if (pin.any { !it.isDigit() }) return Verdict.NOT_DIGITS
        if (pin.toSet().size == 1) return Verdict.ALL_SAME_DIGITS
        if (isSequential(pin)) return Verdict.SEQUENTIAL
        return Verdict.OK
    }

    private fun isSequential(pin: String): Boolean {
        if (pin.length < 4) return false
        val asc = pin.windowed(2).all { it[1] - it[0] == 1 }
        val desc = pin.windowed(2).all { it[1] - it[0] == -1 }
        return asc || desc
    }
}
