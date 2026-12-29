package com.lotto.domain.service

import java.security.SecureRandom

/**
 * Cryptographically strong 4-digit confirmation token generator (1000..9999)
 * replacing legacy VB Randomize/Rnd().
 */
class ConfirmationTokenService {
    private val random = SecureRandom()

    fun generate4DigitCode(): String = (1000 + random.nextInt(9000)).toString()

    fun matches(expected: String, actual: String?): Boolean =
        expected == actual?.trim()
}
