package com.lotto.data.excel

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Security & normalization helpers for Excel (.xlsm/.xlsx) import/export.
 */
object ExcelSafety {
    private val DANGEROUS_PREFIXES = charArrayOf('=', '+', '-', '@', '\t', '\r')

    /**
     * Prevents spreadsheet formula injection by prefixing risky leading characters with a single quote.
     */
    fun sanitizeCellText(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return if (raw[0] in DANGEROUS_PREFIXES) "'$raw" else raw
    }

    fun escapeXml(raw: String): String = buildString(raw.length + 8) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    fun normalizeImportedNumber(raw: String?, digits: Int): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val asDigits = if (trimmed.all { it in '0'..'9' }) {
            trimmed
        } else {
            val bd = trimmed.toBigDecimalOrNull() ?: return null
            bd.setScale(0, RoundingMode.HALF_UP).toPlainString()
        }
        if (asDigits.isEmpty() || asDigits.length > digits || !asDigits.all { it in '0'..'9' }) return null
        return asDigits.padStart(digits, '0')
    }

    fun readDecimal(raw: String?): BigDecimal {
        if (raw.isNullOrBlank()) return BigDecimal.ZERO
        return raw.trim().replace(",", "").toBigDecimalOrNull() ?: BigDecimal.ZERO
    }
}
