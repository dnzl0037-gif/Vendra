package com.example.core

import java.text.DecimalFormat
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/**
 * Formats integer minor units (e.g. 1250 -> "USD 12.50") without binary floating point math.
 */
object MoneyFormatter {
    private val supportedCurrencies = listOf("USD", "ZiG", "ZAR", "GBP", "EUR", "BWP")

    fun currencies(): List<String> = supportedCurrencies

    fun symbolFor(currency: String): String = when (currency.uppercase(Locale.ROOT)) {
        "USD" -> "$"
        "ZIG" -> "ZiG "
        "ZAR" -> "R"
        "GBP" -> "£"
        "EUR" -> "€"
        "BWP" -> "P"
        else -> "$currency "
    }

    fun format(minorUnits: Long, currency: String, compact: Boolean = false): String {
        val negative = minorUnits < 0
        val absMinor = if (negative) -minorUnits else minorUnits
        val major = absMinor / 100
        val cents = absMinor % 100
        val sign = if (negative) "-" else ""
        val prefix = symbolFor(currency)
        if (compact && major >= 1000) {
            val k = major / 1000
            val tenths = (major % 1000) / 100
            return "$sign$prefix$k.${tenths}k"
        }
        val grouped = NumberFormat.getIntegerInstance(Locale.US).format(major)
        val centsStr = cents.toString().padStart(2, '0')
        return "$sign$prefix$grouped.$centsStr"
    }

    fun formatPlainDecimal(minorUnits: Long): String {
        val negative = minorUnits < 0
        val absMinor = if (negative) -minorUnits else minorUnits
        val major = absMinor / 100
        val cents = absMinor % 100
        return "${if (negative) "-" else ""}$major.${cents.toString().padStart(2, '0')}"
    }

    /**
     * Parses user-entered decimal text like "12.5", "100", or "12,50" into exact integer minor units.
     * Never uses Double/Float to avoid precision loss.
     */
    fun parseToMinorUnits(input: String): Long? {
        val cleaned = input.trim().replace(",", "").replace(" ", "")
        if (cleaned.isEmpty()) return null
        val negative = cleaned.startsWith("-")
        val body = if (negative) cleaned.substring(1) else cleaned
        if (body.isEmpty()) return null
        val parts = body.split(".")
        if (parts.size > 2) return null
        val majorPart = parts[0].ifEmpty { "0" }
        val minorRaw = if (parts.size == 2) parts[1] else ""
        if (!majorPart.all { it.isDigit() } || !minorRaw.all { it.isDigit() }) return null
        val major = majorPart.toLongOrNull() ?: return null
        val centsStr = when {
            minorRaw.isEmpty() -> "00"
            minorRaw.length == 1 -> "${minorRaw}0"
            minorRaw.length == 2 -> minorRaw
            else -> minorRaw.substring(0, 2)
        }
        val cents = centsStr.toLongOrNull() ?: return null
        val total = major * 100L + cents
        return if (negative) -total else total
    }

    /**
     * Converts minor units from base currency to secondary currency using integer micros rate
     * (e.g. 1 USD = 26.5 ZiG -> rateMicros = 26_500_000L).
     */
    fun convertMinor(minorUnits: Long, rateMicros: Long): Long {
        if (rateMicros <= 0L) return 0L
        return (minorUnits.toBigInteger() * rateMicros.toBigInteger() / 1_000_000L.toBigInteger()).toLong()
    }

    fun formatExchangeRate(rateMicros: Long): String {
        val whole = rateMicros / 1_000_000L
        val frac = (rateMicros % 1_000_000L).toString().padStart(6, '0').trimEnd('0')
        return if (frac.isEmpty()) whole.toString() else "$whole.$frac"
    }

    fun parseRateToMicros(input: String): Long? {
        val cleaned = input.trim().replace(",", "")
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split(".")
        if (parts.size > 2) return null
        val majorStr = parts[0].ifEmpty { "0" }
        val fracRaw = if (parts.size == 2) parts[1] else ""
        if (!majorStr.all { it.isDigit() } || !fracRaw.all { it.isDigit() }) return null
        val major = majorStr.toLongOrNull() ?: return null
        val fracPadded = fracRaw.take(6).padEnd(6, '0')
        val frac = fracPadded.toLongOrNull() ?: return null
        val result = major * 1_000_000L + frac
        return if (result > 0L) result else null
    }

    fun formatPercentBasisPoints(bps: Int): String {
        val whole = bps / 100
        val frac = bps % 100
        return if (frac == 0) "$whole%" else "${DecimalFormat("0.##").format(bps / 100.0)}%"
    }
}

object DateFormatter {
    fun formatDateTime(utcMillis: Long): String =
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(utcMillis))

    fun formatShortDate(utcMillis: Long): String =
        SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(utcMillis))

    fun formatDayMonth(utcMillis: Long): String =
        SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(utcMillis))

    fun formatTime(utcMillis: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(utcMillis))

    fun formatRelativeDay(utcMillis: Long): String {
        val todayStart = startOfDayUtc(System.currentTimeMillis())
        val yesterdayStart = todayStart - 86_400_000L
        return when {
            utcMillis >= todayStart -> "Today, ${formatTime(utcMillis)}"
            utcMillis >= yesterdayStart -> "Yesterday, ${formatTime(utcMillis)}"
            else -> formatDateTime(utcMillis)
        }
    }

    fun startOfDayUtc(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun daysAgoStart(days: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_YEAR, -days)
        return cal.timeInMillis
    }
}

object PhoneFormatter {
    fun normalizeGlobalPhone(raw: String, country: CountryDialCode): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return ""

        // Preserve explicit international numbers entered with "+" or "00"
        if (trimmed.startsWith("+")) return "+$digits"
        if (trimmed.startsWith("00") && digits.length > 4) {
            val body = digits.substring(2)
            return if (body.isEmpty()) "" else "+$body"
        }

        // Avoid doubling the country dial code if user typed it without "+"
        val dialDigits = country.dialDigits
        if (digits.startsWith(dialDigits) && digits.length >= dialDigits.length + 6) {
            return "+$digits"
        }

        // Strip a single national trunk leading zero for most countries (Italy keeps leading 0 on landlines)
        val national = if (digits.startsWith("0") && country.isoCode != "IT") {
            digits.substring(1)
        } else {
            digits
        }
        return if (national.isEmpty()) "" else "${country.dialCode}$national"
    }

    /**
     * Canonical digit sequence for duplicate checks across formatted/international phone numbers.
     */
    fun comparableDigits(raw: String): String {
        val trimmed = raw.trim()
        val digits = trimmed.filter { it.isDigit() }
        return if (trimmed.startsWith("00") && digits.length > 4) digits.substring(2) else digits
    }

    fun normalizeZimbabwePhone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.startsWith("263") && digits.length >= 12 -> "+$digits"
            digits.startsWith("0") && digits.length == 10 -> "+263${digits.substring(1)}"
            else -> raw.trim()
        }
    }

    fun digitsOnly(raw: String): String = raw.filter { it.isDigit() }.let { d ->
        if (d.startsWith("263")) "0${d.substring(3)}" else d
    }
}
