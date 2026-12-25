package com.example

import com.example.core.CountryDialCodes
import com.example.core.PhoneFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountryPhoneCodesTest {

    @Test
    fun countryList_coversAllGlobalCountriesWithValidData() {
        val all = CountryDialCodes.all
        assertTrue("Expected at least 230 countries & territories, got ${all.size}", all.size >= 230)

        val isoCodes = all.map { it.isoCode }.toSet()
        assertEquals("Duplicate ISO codes found", all.size, isoCodes.size)

        all.forEach { entry ->
            assertEquals("ISO code must be 2 letters: ${entry.name}", 2, entry.isoCode.length)
            assertTrue("Name must not be blank for ${entry.isoCode}", entry.name.isNotBlank())
            assertTrue("Dial code must start with + for ${entry.name}", entry.dialCode.startsWith("+"))
            assertTrue("Dial code must contain digits for ${entry.name}", entry.dialDigits.isNotEmpty())
        }
    }

    @Test
    fun countryList_includesMajorCountriesAcrossAllContinents() {
        val expected = mapOf(
            "US" to "+1",
            "CA" to "+1",
            "GB" to "+44",
            "DE" to "+49",
            "FR" to "+33",
            "IT" to "+39",
            "ZW" to "+263",
            "ZA" to "+27",
            "NG" to "+234",
            "KE" to "+254",
            "EG" to "+20",
            "IN" to "+91",
            "CN" to "+86",
            "JP" to "+81",
            "SG" to "+65",
            "AE" to "+971",
            "BR" to "+55",
            "MX" to "+52",
            "AU" to "+61",
            "NZ" to "+64",
            "JM" to "+1876",
        )
        expected.forEach { (iso, dialCode) ->
            val found = CountryDialCodes.findByIso(iso)
            assertNotNull("Missing country $iso", found)
            assertEquals("Wrong dial code for $iso", dialCode, found!!.dialCode)
        }
    }

    @Test
    fun flagEmoji_generatesRegionalIndicators() {
        assertEquals("\uD83C\uDDFF\uD83C\uDDFC", CountryDialCodes.findByIso("ZW")!!.flagEmoji)
        assertEquals("\uD83C\uDDFA\uD83C\uDDF8", CountryDialCodes.findByIso("US")!!.flagEmoji)
        assertEquals("\uD83C\uDDEC\uD83C\uDDE7", CountryDialCodes.findByIso("GB")!!.flagEmoji)
    }

    @Test
    fun search_matchesByNameIsoAliasAndDialCode() {
        assertTrue(CountryDialCodes.search("Zimbabwe").any { it.isoCode == "ZW" })
        assertTrue(CountryDialCodes.search("uk").any { it.isoCode == "GB" })
        assertTrue(CountryDialCodes.search("usa").any { it.isoCode == "US" })
        assertTrue(CountryDialCodes.search("+234").any { it.isoCode == "NG" })
        assertTrue(CountryDialCodes.search("263").any { it.isoCode == "ZW" })
        assertTrue(CountryDialCodes.search("+1 876").any { it.isoCode == "JM" })
        assertTrue(CountryDialCodes.search("zzzznonexistent").isEmpty())
    }

    @Test
    fun normalizeGlobalPhone_handlesLocalInternationalAndLeadingZeroFormats() {
        val zw = CountryDialCodes.findByIso("ZW")!!
        val gb = CountryDialCodes.findByIso("GB")!!
        val us = CountryDialCodes.findByIso("US")!!
        val it = CountryDialCodes.findByIso("IT")!!
        val ng = CountryDialCodes.findByIso("NG")!!

        assertEquals("+263772123456", PhoneFormatter.normalizeGlobalPhone("0772 123 456", zw))
        assertEquals("+263772123456", PhoneFormatter.normalizeGlobalPhone("772123456", zw))
        assertEquals("+263772123456", PhoneFormatter.normalizeGlobalPhone("263772123456", zw))
        assertEquals("+447700900123", PhoneFormatter.normalizeGlobalPhone("07700 900123", gb))
        assertEquals("+14155550199", PhoneFormatter.normalizeGlobalPhone("(415) 555-0199", us))
        assertEquals("+2348031234567", PhoneFormatter.normalizeGlobalPhone("0803 123 4567", ng))
        // Explicit international override
        assertEquals("+919876543210", PhoneFormatter.normalizeGlobalPhone("+91 98765 43210", us))
        assertEquals("+447700900123", PhoneFormatter.normalizeGlobalPhone("0044 7700 900123", zw))
        // Italy preserves leading 0 on landlines
        assertEquals("+390212345678", PhoneFormatter.normalizeGlobalPhone("02 1234 5678", it))
        // Empty safely stays empty
        assertEquals("", PhoneFormatter.normalizeGlobalPhone("   ", us))
    }

    @Test
    fun parseE164_usesLongestPrefixAndPrimaryCountryOnTies() {
        val fallback = CountryDialCodes.findByIso("ZW")!!

        val (jm, jmRest) = CountryDialCodes.parseE164("+18765551234", fallback)
        assertEquals("JM", jm.isoCode)
        assertEquals("5551234", jmRest)

        val (us, usRest) = CountryDialCodes.parseE164("+14155550199", fallback)
        assertEquals("US", us.isoCode)
        assertEquals("4155550199", usRest)

        val (gb, gbRest) = CountryDialCodes.parseE164("+447700900123", fallback)
        assertEquals("GB", gb.isoCode)
        assertEquals("7700900123", gbRest)

        val (zw, zwRest) = CountryDialCodes.parseE164("00263772123456", CountryDialCodes.findByIso("US")!!)
        assertEquals("ZW", zw.isoCode)
        assertEquals("772123456", zwRest)

        val (localCountry, localRest) = CountryDialCodes.parseE164("0772 123 456", fallback)
        assertEquals("ZW", localCountry.isoCode)
        assertEquals("0772 123 456", localRest)
    }

    @Test
    fun comparableDigits_matchesInternationalPrefixes() {
        assertEquals(
            PhoneFormatter.comparableDigits("+263 772 123 456"),
            PhoneFormatter.comparableDigits("00263-772-123-456"),
        )
    }
}
