package com.khaznati.core.security

import java.text.Normalizer

/**
 * Canonicalization of recovery-question answers before hashing/derivation.
 *
 * Users re-typing answers months later introduce harmless variance (case,
 * spacing, Arabic letter forms). Normalization keeps recovery usable without
 * weakening it: answers still require the same semantic content.
 *
 * Arabic-specific unifications: أإآٱ -> ا, ى -> ي, ة -> ه, tatweel removed,
 * diacritics (tashkeel) removed.
 */
object RecoveryNormalizer {

    private val TASHKEEL = Regex("[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED]")
    private const val TATWEEL = '\u0640'

    fun normalize(answer: String): String {
        var s = Normalizer.normalize(answer, Normalizer.Form.NFC)
        s = s.replace(TASHKEEL, "")
        s = s.replace(TATWEEL.toString(), "")
        s = s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        s = s.replace('ى', 'ي').replace('ئ', 'ي')
        s = s.replace('ة', 'ه')
        s = s.lowercase(java.util.Locale.ROOT)
        s = s.trim().replace(Regex("\\s+"), " ")
        return s
    }

    /**
     * Combines both answers into a single derivation secret. A fixed separator
     * that cannot appear after normalization prevents answer-boundary shifts.
     */
    fun combinedSecret(question1Answer: String, question2Answer: String): CharArray =
        (normalize(question1Answer) + "\u0001" + normalize(question2Answer)).toCharArray()
}
