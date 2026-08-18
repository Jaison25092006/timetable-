package com.classbell.share

/**
 * Phone-number handling for the `wa.me` deep link, which demands digits only —
 * international format with no `+`, no spaces, no dashes (e.g. `919876543210`).
 *
 * Intentionally minimal: no libphonenumber, no network, no contacts permission.
 * The user types the number once and we store the normalised form.
 */
object PhoneNumbers {

    /** Default country code applied to bare 10-digit numbers. */
    const val DEFAULT_COUNTRY_CODE = "91"

    private const val MIN_INTERNATIONAL_DIGITS = 11
    private const val MAX_INTERNATIONAL_DIGITS = 15

    /**
     * Turns whatever the user typed into `wa.me` form, or null if it cannot be
     * made sense of.
     *
     * Handles the shapes Indian users actually type:
     *  - `98765 43210`        -> `919876543210`  (10 digits, country code added)
     *  - `098765-43210`       -> `919876543210`  (leading trunk 0 dropped)
     *  - `+91 98765 43210`    -> `919876543210`
     *  - `0091 9876543210`    -> `919876543210`  (00 international prefix)
     *  - `+1 415 555 0123`    -> `14155550123`   (already international, left alone)
     */
    fun normalize(raw: String, countryCode: String = DEFAULT_COUNTRY_CODE): String? {
        var digits = raw.filter { it.isDigit() }
        if (digits.isEmpty()) return null

        val hadPlus = raw.trimStart().startsWith("+")

        // "00" is the other way of writing "+".
        if (!hadPlus && digits.length > 2 && digits.startsWith("00")) {
            digits = digits.drop(2)
            return digits.takeIf { it.isInternational() }
        }

        // An explicit + means the user already gave us the country code.
        if (hadPlus) return digits.takeIf { it.isInternational() }

        return when {
            // Bare national number: 10 digits in India, and the common length
            // elsewhere too — prepend the country code.
            digits.length == 10 -> countryCode + digits

            // Trunk prefix: 0XXXXXXXXXX
            digits.length == 11 && digits.startsWith("0") ->
                countryCode + digits.drop(1)

            // Already carries the country code.
            digits.startsWith(countryCode) && digits.isInternational() -> digits

            digits.isInternational() -> digits

            else -> null
        }
    }

    private fun String.isInternational(): Boolean =
        length in MIN_INTERNATIONAL_DIGITS..MAX_INTERNATIONAL_DIGITS

    fun isValid(raw: String, countryCode: String = DEFAULT_COUNTRY_CODE): Boolean =
        normalize(raw, countryCode) != null

    /**
     * Human-readable form of an already-normalised number, for the contact chips:
     * `919876543210` -> `+91 98765 43210`.
     */
    fun pretty(normalized: String): String {
        if (normalized.isEmpty()) return normalized
        if (normalized.startsWith(DEFAULT_COUNTRY_CODE) && normalized.length == 12) {
            val national = normalized.drop(2)
            return "+$DEFAULT_COUNTRY_CODE ${national.take(5)} ${national.drop(5)}"
        }
        return "+$normalized"
    }
}
