package com.asap3210.autowhatsapp

object PhoneUtils {
    /** Número de dígitos finales que se comparan para decidir si dos números son el mismo. */
    private const val MATCH_DIGITS = 9

    private fun digits(number: String) = number.filter { it.isDigit() }

    /** Convierte un número al formato internacional sin '+' que usa WhatsApp (p. ej. 34600111222). */
    fun toInternational(number: String, countryCode: String): String {
        val trimmed = number.trim()
        val d = digits(trimmed)
        return when {
            trimmed.startsWith("+") -> d
            d.startsWith("00") -> d.removePrefix("00")
            else -> digits(countryCode) + d.trimStart('0')
        }
    }

    fun sameNumber(a: String, b: String): Boolean {
        val da = digits(a)
        val db = digits(b)
        if (da.isEmpty() || db.isEmpty()) return false
        return da.takeLast(MATCH_DIGITS) == db.takeLast(MATCH_DIGITS)
    }
}
