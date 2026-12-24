package com.example

import com.example.core.MoneyFormatter
import com.example.core.PhoneFormatter
import org.junit.Assert.*
import org.junit.Test

class VendraCoreUnitTest {

    @Test
    fun moneyFormatter_formatsMinorUnitsWithoutFloatingPoint() {
        assertEquals("$100.00", MoneyFormatter.format(10_000L, "USD"))
        assertEquals("$0.05", MoneyFormatter.format(5L, "USD"))
        assertEquals("ZiG 265.50", MoneyFormatter.format(26_550L, "ZiG"))
        assertEquals("-$12.34", MoneyFormatter.format(-1_234L, "USD"))
        assertEquals("$1.2k", MoneyFormatter.format(1_250_00L, "USD", compact = true))
    }

    @Test
    fun moneyFormatter_parsesUserDecimalsAccurately() {
        assertEquals(1250L, MoneyFormatter.parseToMinorUnits("12.5"))
        assertEquals(1250L, MoneyFormatter.parseToMinorUnits("12.50"))
        assertEquals(10_000L, MoneyFormatter.parseToMinorUnits("100"))
        assertEquals(1_000_99L, MoneyFormatter.parseToMinorUnits("1,000.99"))
        assertEquals(-525L, MoneyFormatter.parseToMinorUnits("-5.25"))
        assertNull(MoneyFormatter.parseToMinorUnits("abc"))
        assertNull(MoneyFormatter.parseToMinorUnits("12.3.4"))
        assertNull(MoneyFormatter.parseToMinorUnits(""))
    }

    @Test
    fun moneyFormatter_convertsCurrencyUsingIntegerMicrosRate() {
        val rate = MoneyFormatter.parseRateToMicros("26.5")!!
        assertEquals(26_500_000L, rate)
        assertEquals("26.5", MoneyFormatter.formatExchangeRate(rate))
        // USD 10.00 * 26.5 = ZiG 265.00
        assertEquals(26_500L, MoneyFormatter.convertMinor(1_000L, rate))
        // Zero/invalid rate returns 0 safely
        assertEquals(0L, MoneyFormatter.convertMinor(1_000L, 0L))
    }

    @Test
    fun phoneFormatter_normalizesZimbabweNumbers() {
        assertEquals("+263772123456", PhoneFormatter.normalizeZimbabwePhone("0772 123 456"))
        assertEquals("+263718645719", PhoneFormatter.normalizeZimbabwePhone("263718645719"))
        assertEquals("0772123456", PhoneFormatter.digitsOnly("+263772123456"))
        assertEquals(
            PhoneFormatter.digitsOnly("+263 772 123 456"),
            PhoneFormatter.digitsOnly("0772123456"),
        )
    }
}
