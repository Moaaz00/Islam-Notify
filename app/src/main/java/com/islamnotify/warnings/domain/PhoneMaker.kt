package com.islamnotify.warnings.domain

/**
 * Which battery-saving steps fit this phone (the Fix sheet). Makers that share one system are one
 * family: Redmi and POCO run Xiaomi's, realme and OnePlus run OPPO's ColorOS, Honor runs Huawei's.
 */
enum class PhoneFamily { SAMSUNG, XIAOMI, OPPO, VIVO, HUAWEI, OTHER }

/** [displayName] is the brand as its maker writes it; null for [PhoneFamily.OTHER]. */
data class PhoneMaker(val family: PhoneFamily, val displayName: String?) {

    companion object {
        private val BRANDS = mapOf(
            "samsung" to (PhoneFamily.SAMSUNG to "Samsung"),
            "xiaomi" to (PhoneFamily.XIAOMI to "Xiaomi"),
            "redmi" to (PhoneFamily.XIAOMI to "Redmi"),
            "poco" to (PhoneFamily.XIAOMI to "POCO"),
            "oppo" to (PhoneFamily.OPPO to "OPPO"),
            "realme" to (PhoneFamily.OPPO to "realme"),
            "oneplus" to (PhoneFamily.OPPO to "OnePlus"),
            "vivo" to (PhoneFamily.VIVO to "vivo"),
            "iqoo" to (PhoneFamily.VIVO to "iQOO"),
            "huawei" to (PhoneFamily.HUAWEI to "Huawei"),
            "honor" to (PhoneFamily.HUAWEI to "HONOR")
        )

        /**
         * From Build.BRAND (the name on the phone, e.g. "Redmi") and Build.MANUFACTURER (the
         * company, e.g. "Xiaomi"); the brand wins when both are known.
         */
        fun of(brand: String?, manufacturer: String?): PhoneMaker {
            val match = listOfNotNull(brand, manufacturer)
                .firstNotNullOfOrNull { BRANDS[it.trim().lowercase()] }
                ?: return PhoneMaker(PhoneFamily.OTHER, null)
            return PhoneMaker(match.first, match.second)
        }
    }
}
