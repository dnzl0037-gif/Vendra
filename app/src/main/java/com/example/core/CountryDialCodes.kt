package com.example.core

import java.util.Locale

/**
 * Worldwide country and territory calling-code entry (ITU-T E.164 / ISO 3166-1 alpha-2).
 */
data class CountryDialCode(
    val isoCode: String,
    val name: String,
    val dialCode: String,
) {
    val dialDigits: String
        get() = dialCode.filter { it.isDigit() }

    /**
     * Converts the 2-letter ISO code into its native Unicode regional indicator flag emoji.
     */
    val flagEmoji: String
        get() {
            val upper = isoCode.uppercase(Locale.ROOT)
            if (upper.length != 2 || !upper.all { it in 'A'..'Z' }) return "\uD83C\uDF10"
            val base = 0x1F1E6
            val first = base + (upper[0] - 'A')
            val second = base + (upper[1] - 'A')
            return String(Character.toChars(first)) + String(Character.toChars(second))
        }

    /**
     * Friendly display format for NANP/composite codes (e.g. "+1876" -> "+1 876").
     */
    val displayDialCode: String
        get() = if (dialCode.startsWith("+1") && dialCode.length == 5) {
            "+1 ${dialCode.substring(2)}"
        } else {
            dialCode
        }
}

/**
 * Complete global registry of country and territory telephone calling codes.
 */
object CountryDialCodes {

    private val primaryIsoByDialCode = mapOf(
        "+1" to "US",
        "+7" to "RU",
        "+44" to "GB",
        "+47" to "NO",
        "+61" to "AU",
        "+212" to "MA",
        "+262" to "RE",
        "+358" to "FI",
        "+590" to "GP",
        "+599" to "CW",
    )

    val all: List<CountryDialCode> = listOf(
        CountryDialCode("AF", "Afghanistan", "+93"),
        CountryDialCode("AX", "Åland Islands", "+358"),
        CountryDialCode("AL", "Albania", "+355"),
        CountryDialCode("DZ", "Algeria", "+213"),
        CountryDialCode("AS", "American Samoa", "+1684"),
        CountryDialCode("AD", "Andorra", "+376"),
        CountryDialCode("AO", "Angola", "+244"),
        CountryDialCode("AI", "Anguilla", "+1264"),
        CountryDialCode("AG", "Antigua and Barbuda", "+1268"),
        CountryDialCode("AR", "Argentina", "+54"),
        CountryDialCode("AM", "Armenia", "+374"),
        CountryDialCode("AW", "Aruba", "+297"),
        CountryDialCode("AU", "Australia", "+61"),
        CountryDialCode("AT", "Austria", "+43"),
        CountryDialCode("AZ", "Azerbaijan", "+994"),
        CountryDialCode("BS", "Bahamas", "+1242"),
        CountryDialCode("BH", "Bahrain", "+973"),
        CountryDialCode("BD", "Bangladesh", "+880"),
        CountryDialCode("BB", "Barbados", "+1246"),
        CountryDialCode("BY", "Belarus", "+375"),
        CountryDialCode("BE", "Belgium", "+32"),
        CountryDialCode("BZ", "Belize", "+501"),
        CountryDialCode("BJ", "Benin", "+229"),
        CountryDialCode("BM", "Bermuda", "+1441"),
        CountryDialCode("BT", "Bhutan", "+975"),
        CountryDialCode("BO", "Bolivia", "+591"),
        CountryDialCode("BQ", "Bonaire, Sint Eustatius and Saba", "+599"),
        CountryDialCode("BA", "Bosnia and Herzegovina", "+387"),
        CountryDialCode("BW", "Botswana", "+267"),
        CountryDialCode("BR", "Brazil", "+55"),
        CountryDialCode("IO", "British Indian Ocean Territory", "+246"),
        CountryDialCode("VG", "British Virgin Islands", "+1284"),
        CountryDialCode("BN", "Brunei", "+673"),
        CountryDialCode("BG", "Bulgaria", "+359"),
        CountryDialCode("BF", "Burkina Faso", "+226"),
        CountryDialCode("BI", "Burundi", "+257"),
        CountryDialCode("CV", "Cabo Verde", "+238"),
        CountryDialCode("KH", "Cambodia", "+855"),
        CountryDialCode("CM", "Cameroon", "+237"),
        CountryDialCode("CA", "Canada", "+1"),
        CountryDialCode("KY", "Cayman Islands", "+1345"),
        CountryDialCode("CF", "Central African Republic", "+236"),
        CountryDialCode("TD", "Chad", "+235"),
        CountryDialCode("CL", "Chile", "+56"),
        CountryDialCode("CN", "China", "+86"),
        CountryDialCode("CX", "Christmas Island", "+61"),
        CountryDialCode("CC", "Cocos (Keeling) Islands", "+61"),
        CountryDialCode("CO", "Colombia", "+57"),
        CountryDialCode("KM", "Comoros", "+269"),
        CountryDialCode("CG", "Congo (Republic)", "+242"),
        CountryDialCode("CD", "Congo (DRC)", "+243"),
        CountryDialCode("CK", "Cook Islands", "+682"),
        CountryDialCode("CR", "Costa Rica", "+506"),
        CountryDialCode("CI", "Côte d'Ivoire", "+225"),
        CountryDialCode("HR", "Croatia", "+385"),
        CountryDialCode("CU", "Cuba", "+53"),
        CountryDialCode("CW", "Curaçao", "+599"),
        CountryDialCode("CY", "Cyprus", "+357"),
        CountryDialCode("CZ", "Czechia", "+420"),
        CountryDialCode("DK", "Denmark", "+45"),
        CountryDialCode("DJ", "Djibouti", "+253"),
        CountryDialCode("DM", "Dominica", "+1767"),
        CountryDialCode("DO", "Dominican Republic", "+1809"),
        CountryDialCode("EC", "Ecuador", "+593"),
        CountryDialCode("EG", "Egypt", "+20"),
        CountryDialCode("SV", "El Salvador", "+503"),
        CountryDialCode("GQ", "Equatorial Guinea", "+240"),
        CountryDialCode("ER", "Eritrea", "+291"),
        CountryDialCode("EE", "Estonia", "+372"),
        CountryDialCode("SZ", "Eswatini", "+268"),
        CountryDialCode("ET", "Ethiopia", "+251"),
        CountryDialCode("FK", "Falkland Islands", "+500"),
        CountryDialCode("FO", "Faroe Islands", "+298"),
        CountryDialCode("FJ", "Fiji", "+679"),
        CountryDialCode("FI", "Finland", "+358"),
        CountryDialCode("FR", "France", "+33"),
        CountryDialCode("GF", "French Guiana", "+594"),
        CountryDialCode("PF", "French Polynesia", "+689"),
        CountryDialCode("GA", "Gabon", "+241"),
        CountryDialCode("GM", "Gambia", "+220"),
        CountryDialCode("GE", "Georgia", "+995"),
        CountryDialCode("DE", "Germany", "+49"),
        CountryDialCode("GH", "Ghana", "+233"),
        CountryDialCode("GI", "Gibraltar", "+350"),
        CountryDialCode("GR", "Greece", "+30"),
        CountryDialCode("GL", "Greenland", "+299"),
        CountryDialCode("GD", "Grenada", "+1473"),
        CountryDialCode("GP", "Guadeloupe", "+590"),
        CountryDialCode("GU", "Guam", "+1671"),
        CountryDialCode("GT", "Guatemala", "+502"),
        CountryDialCode("GG", "Guernsey", "+44"),
        CountryDialCode("GN", "Guinea", "+224"),
        CountryDialCode("GW", "Guinea-Bissau", "+245"),
        CountryDialCode("GY", "Guyana", "+592"),
        CountryDialCode("HT", "Haiti", "+509"),
        CountryDialCode("HN", "Honduras", "+504"),
        CountryDialCode("HK", "Hong Kong", "+852"),
        CountryDialCode("HU", "Hungary", "+36"),
        CountryDialCode("IS", "Iceland", "+354"),
        CountryDialCode("IN", "India", "+91"),
        CountryDialCode("ID", "Indonesia", "+62"),
        CountryDialCode("IR", "Iran", "+98"),
        CountryDialCode("IQ", "Iraq", "+964"),
        CountryDialCode("IE", "Ireland", "+353"),
        CountryDialCode("IM", "Isle of Man", "+44"),
        CountryDialCode("IL", "Israel", "+972"),
        CountryDialCode("IT", "Italy", "+39"),
        CountryDialCode("JM", "Jamaica", "+1876"),
        CountryDialCode("JP", "Japan", "+81"),
        CountryDialCode("JE", "Jersey", "+44"),
        CountryDialCode("JO", "Jordan", "+962"),
        CountryDialCode("KZ", "Kazakhstan", "+7"),
        CountryDialCode("KE", "Kenya", "+254"),
        CountryDialCode("KI", "Kiribati", "+686"),
        CountryDialCode("XK", "Kosovo", "+383"),
        CountryDialCode("KW", "Kuwait", "+965"),
        CountryDialCode("KG", "Kyrgyzstan", "+996"),
        CountryDialCode("LA", "Laos", "+856"),
        CountryDialCode("LV", "Latvia", "+371"),
        CountryDialCode("LB", "Lebanon", "+961"),
        CountryDialCode("LS", "Lesotho", "+266"),
        CountryDialCode("LR", "Liberia", "+231"),
        CountryDialCode("LY", "Libya", "+218"),
        CountryDialCode("LI", "Liechtenstein", "+423"),
        CountryDialCode("LT", "Lithuania", "+370"),
        CountryDialCode("LU", "Luxembourg", "+352"),
        CountryDialCode("MO", "Macao", "+853"),
        CountryDialCode("MG", "Madagascar", "+261"),
        CountryDialCode("MW", "Malawi", "+265"),
        CountryDialCode("MY", "Malaysia", "+60"),
        CountryDialCode("MV", "Maldives", "+960"),
        CountryDialCode("ML", "Mali", "+223"),
        CountryDialCode("MT", "Malta", "+356"),
        CountryDialCode("MH", "Marshall Islands", "+692"),
        CountryDialCode("MQ", "Martinique", "+596"),
        CountryDialCode("MR", "Mauritania", "+222"),
        CountryDialCode("MU", "Mauritius", "+230"),
        CountryDialCode("YT", "Mayotte", "+262"),
        CountryDialCode("MX", "Mexico", "+52"),
        CountryDialCode("FM", "Micronesia", "+691"),
        CountryDialCode("MD", "Moldova", "+373"),
        CountryDialCode("MC", "Monaco", "+377"),
        CountryDialCode("MN", "Mongolia", "+976"),
        CountryDialCode("ME", "Montenegro", "+382"),
        CountryDialCode("MS", "Montserrat", "+1664"),
        CountryDialCode("MA", "Morocco", "+212"),
        CountryDialCode("MZ", "Mozambique", "+258"),
        CountryDialCode("MM", "Myanmar", "+95"),
        CountryDialCode("NA", "Namibia", "+264"),
        CountryDialCode("NR", "Nauru", "+674"),
        CountryDialCode("NP", "Nepal", "+977"),
        CountryDialCode("NL", "Netherlands", "+31"),
        CountryDialCode("NC", "New Caledonia", "+687"),
        CountryDialCode("NZ", "New Zealand", "+64"),
        CountryDialCode("NI", "Nicaragua", "+505"),
        CountryDialCode("NE", "Niger", "+227"),
        CountryDialCode("NG", "Nigeria", "+234"),
        CountryDialCode("NU", "Niue", "+683"),
        CountryDialCode("NF", "Norfolk Island", "+672"),
        CountryDialCode("KP", "North Korea", "+850"),
        CountryDialCode("MK", "North Macedonia", "+389"),
        CountryDialCode("MP", "Northern Mariana Islands", "+1670"),
        CountryDialCode("NO", "Norway", "+47"),
        CountryDialCode("OM", "Oman", "+968"),
        CountryDialCode("PK", "Pakistan", "+92"),
        CountryDialCode("PW", "Palau", "+680"),
        CountryDialCode("PS", "Palestine", "+970"),
        CountryDialCode("PA", "Panama", "+507"),
        CountryDialCode("PG", "Papua New Guinea", "+675"),
        CountryDialCode("PY", "Paraguay", "+595"),
        CountryDialCode("PE", "Peru", "+51"),
        CountryDialCode("PH", "Philippines", "+63"),
        CountryDialCode("PL", "Poland", "+48"),
        CountryDialCode("PT", "Portugal", "+351"),
        CountryDialCode("PR", "Puerto Rico", "+1787"),
        CountryDialCode("QA", "Qatar", "+974"),
        CountryDialCode("RE", "Réunion", "+262"),
        CountryDialCode("RO", "Romania", "+40"),
        CountryDialCode("RU", "Russia", "+7"),
        CountryDialCode("RW", "Rwanda", "+250"),
        CountryDialCode("BL", "Saint Barthélemy", "+590"),
        CountryDialCode("SH", "Saint Helena", "+290"),
        CountryDialCode("KN", "Saint Kitts and Nevis", "+1869"),
        CountryDialCode("LC", "Saint Lucia", "+1758"),
        CountryDialCode("MF", "Saint Martin", "+590"),
        CountryDialCode("PM", "Saint Pierre and Miquelon", "+508"),
        CountryDialCode("VC", "Saint Vincent and the Grenadines", "+1784"),
        CountryDialCode("WS", "Samoa", "+685"),
        CountryDialCode("SM", "San Marino", "+378"),
        CountryDialCode("ST", "São Tomé and Príncipe", "+239"),
        CountryDialCode("SA", "Saudi Arabia", "+966"),
        CountryDialCode("SN", "Senegal", "+221"),
        CountryDialCode("RS", "Serbia", "+381"),
        CountryDialCode("SC", "Seychelles", "+248"),
        CountryDialCode("SL", "Sierra Leone", "+232"),
        CountryDialCode("SG", "Singapore", "+65"),
        CountryDialCode("SX", "Sint Maarten", "+1721"),
        CountryDialCode("SK", "Slovakia", "+421"),
        CountryDialCode("SI", "Slovenia", "+386"),
        CountryDialCode("SB", "Solomon Islands", "+677"),
        CountryDialCode("SO", "Somalia", "+252"),
        CountryDialCode("ZA", "South Africa", "+27"),
        CountryDialCode("KR", "South Korea", "+82"),
        CountryDialCode("SS", "South Sudan", "+211"),
        CountryDialCode("ES", "Spain", "+34"),
        CountryDialCode("LK", "Sri Lanka", "+94"),
        CountryDialCode("SD", "Sudan", "+249"),
        CountryDialCode("SR", "Suriname", "+597"),
        CountryDialCode("SJ", "Svalbard and Jan Mayen", "+47"),
        CountryDialCode("SE", "Sweden", "+46"),
        CountryDialCode("CH", "Switzerland", "+41"),
        CountryDialCode("SY", "Syria", "+963"),
        CountryDialCode("TW", "Taiwan", "+886"),
        CountryDialCode("TJ", "Tajikistan", "+992"),
        CountryDialCode("TZ", "Tanzania", "+255"),
        CountryDialCode("TH", "Thailand", "+66"),
        CountryDialCode("TL", "Timor-Leste", "+670"),
        CountryDialCode("TG", "Togo", "+228"),
        CountryDialCode("TK", "Tokelau", "+690"),
        CountryDialCode("TO", "Tonga", "+676"),
        CountryDialCode("TT", "Trinidad and Tobago", "+1868"),
        CountryDialCode("TN", "Tunisia", "+216"),
        CountryDialCode("TR", "Turkey", "+90"),
        CountryDialCode("TM", "Turkmenistan", "+993"),
        CountryDialCode("TC", "Turks and Caicos Islands", "+1649"),
        CountryDialCode("TV", "Tuvalu", "+688"),
        CountryDialCode("UG", "Uganda", "+256"),
        CountryDialCode("UA", "Ukraine", "+380"),
        CountryDialCode("AE", "United Arab Emirates", "+971"),
        CountryDialCode("GB", "United Kingdom", "+44"),
        CountryDialCode("US", "United States", "+1"),
        CountryDialCode("UY", "Uruguay", "+598"),
        CountryDialCode("VI", "U.S. Virgin Islands", "+1340"),
        CountryDialCode("UZ", "Uzbekistan", "+998"),
        CountryDialCode("VU", "Vanuatu", "+678"),
        CountryDialCode("VA", "Vatican City", "+379"),
        CountryDialCode("VE", "Venezuela", "+58"),
        CountryDialCode("VN", "Vietnam", "+84"),
        CountryDialCode("WF", "Wallis and Futuna", "+681"),
        CountryDialCode("EH", "Western Sahara", "+212"),
        CountryDialCode("YE", "Yemen", "+967"),
        CountryDialCode("ZM", "Zambia", "+260"),
        CountryDialCode("ZW", "Zimbabwe", "+263"),
    ).sortedBy { it.name.lowercase(Locale.ROOT) }

    private val byIso: Map<String, CountryDialCode> =
        all.associateBy { it.isoCode.uppercase(Locale.ROOT) }

    /**
     * Dial codes sorted longest-first with primary ISO country winning ties (e.g. +1 -> US, +44 -> GB).
     */
    private val prefixMatchOrder: List<CountryDialCode> =
        all.sortedWith(
            compareByDescending<CountryDialCode> { it.dialDigits.length }
                .thenBy { if (primaryIsoByDialCode[it.dialCode] == it.isoCode) 0 else 1 }
                .thenBy { it.name }
        )

    fun findByIso(iso: String?): CountryDialCode? =
        iso?.trim()?.uppercase(Locale.ROOT)?.let { byIso[it] }

    fun defaultCountry(isoOverride: String? = null): CountryDialCode {
        val deviceIso = isoOverride ?: Locale.getDefault().country
        return findByIso(deviceIso) ?: findByIso("US") ?: all.first()
    }

    /**
     * Filters countries instantaneously by name, ISO code (including "UK" -> "GB"), or dial code.
     */
    fun search(query: String): List<CountryDialCode> {
        val clean = query.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return all
        val compact = clean.replace(" ", "").replace("-", "")
        val queryDigits = clean.filter { it.isDigit() }
        val aliasIso = when (clean) {
            "uk" -> "GB"
            "usa" -> "US"
            "uae" -> "AE"
            "drc" -> "CD"
            "rsa" -> "ZA"
            "zim" -> "ZW"
            else -> null
        }

        return all.filter { entry ->
            entry.name.lowercase(Locale.ROOT).contains(clean) ||
                entry.isoCode.lowercase(Locale.ROOT).contains(clean) ||
                (aliasIso != null && entry.isoCode == aliasIso) ||
                entry.dialCode.contains(compact) ||
                entry.displayDialCode.lowercase(Locale.ROOT).contains(clean) ||
                (queryDigits.isNotEmpty() && entry.dialDigits.contains(queryDigits))
        }
    }

    /**
     * Parses a stored phone string (such as E.164 "+447700900123" or "00263772123456") into its
     * matching [CountryDialCode] and national portion without duplicating the calling code.
     */
    fun parseE164(
        raw: String,
        fallback: CountryDialCode = defaultCountry(),
    ): Pair<CountryDialCode, String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return fallback to ""

        val internationalDigits = when {
            trimmed.startsWith("+") -> trimmed.filter { it.isDigit() }
            trimmed.startsWith("00") -> trimmed.filter { it.isDigit() }.drop(2)
            else -> return fallback to trimmed
        }

        if (internationalDigits.isEmpty()) return fallback to ""

        val matched = prefixMatchOrder.firstOrNull { entry ->
            internationalDigits.startsWith(entry.dialDigits)
        } ?: return fallback to trimmed

        val national = internationalDigits.substring(matched.dialDigits.length)
        return matched to national
    }
}
