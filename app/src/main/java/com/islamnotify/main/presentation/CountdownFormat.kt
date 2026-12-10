package com.islamnotify.main.presentation

/**
 * The home countdown's text, in the notification's format (Android's Chronometer, i.e.
 * DateUtils.formatElapsedTime): "H:MM:SS" from one hour up, "MM:SS" below.
 */
internal object CountdownFormat {

    /** [zeroDigit] is the locale's zero ('0', or '٠' for Arabic-Indic digits); the others follow it. */
    fun clock(hours: Int, minutes: Int, seconds: Int, zeroDigit: Char = '0'): String {
        val h = hours.coerceAtLeast(0)
        val m = minutes.coerceIn(0, 59)
        val s = seconds.coerceIn(0, 59)
        val latin = if (h > 0) {
            "$h:${twoDigits(m)}:${twoDigits(s)}"
        } else {
            "${twoDigits(m)}:${twoDigits(s)}"
        }
        return localizeDigits(latin, zeroDigit)
    }

    /** One value + unit pair for the "2h 14m 38s" / "٢س ١٤د ٣٨ث" hero countdown. */
    data class DurationPart(val digits: String, val symbol: String)

    /**
     * Breaks the remaining time into localized value+unit parts, omitting zero hours ("14m 38s"
     * below one hour, "38s" in the last minute). Keeps "0m" when hours are shown ("2h 0m 38s").
     */
    fun hmsParts(
        hours: Int,
        minutes: Int,
        seconds: Int,
        hourSymbol: String,
        minuteSymbol: String,
        secondSymbol: String,
        zeroDigit: Char = '0'
    ): List<DurationPart> {
        val h = hours.coerceAtLeast(0)
        val m = minutes.coerceIn(0, 59)
        val s = seconds.coerceIn(0, 59)
        return buildList {
            if (h > 0) add(DurationPart(localizeDigits(h.toString(), zeroDigit), hourSymbol))
            if (h > 0 || m > 0) add(DurationPart(localizeDigits(m.toString(), zeroDigit), minuteSymbol))
            add(DurationPart(localizeDigits(s.toString(), zeroDigit), secondSymbol))
        }
    }

    /** Formats [hmsParts] as a single space-separated string ("2h 14m 38s", "14m 38s", "38s"). */
    fun hms(
        hours: Int,
        minutes: Int,
        seconds: Int,
        hourSymbol: String,
        minuteSymbol: String,
        secondSymbol: String,
        zeroDigit: Char = '0'
    ): String = hmsParts(hours, minutes, seconds, hourSymbol, minuteSymbol, secondSymbol, zeroDigit)
        .joinToString(" ") { "${it.digits}${it.symbol}" }

    enum class SpokenUnit { HOUR, MINUTE, SECOND }

    /**
     * What TalkBack says instead of the digits: hours and minutes ("3 hours, 23 minutes"), minutes
     * alone in the last hour, seconds only in the last minute.
     */
    fun spokenParts(hours: Int, minutes: Int, seconds: Int): List<Pair<SpokenUnit, Int>> {
        val h = hours.coerceAtLeast(0)
        val m = minutes.coerceIn(0, 59)
        val s = seconds.coerceIn(0, 59)
        return when {
            h > 0 && m > 0 -> listOf(SpokenUnit.HOUR to h, SpokenUnit.MINUTE to m)
            h > 0 -> listOf(SpokenUnit.HOUR to h)
            m > 0 -> listOf(SpokenUnit.MINUTE to m)
            else -> listOf(SpokenUnit.SECOND to s)
        }
    }

    /**
     * Splits a "in %1$s" style template into the text before and after the clock. Spaces become
     * no-break spaces: each part is laid out on its own, and a plain trailing space would not
     * count towards its width.
     */
    fun splitTemplate(template: String): Pair<String, String> {
        val index = template.indexOf(PLACEHOLDER)
        if (index < 0) return template.withNoBreakSpaces() to ""
        val before = template.substring(0, index)
        val after = template.substring(index + PLACEHOLDER.length)
        return before.withNoBreakSpaces() to after.withNoBreakSpaces()
    }

    private const val PLACEHOLDER = "%1\$s"

    private fun String.withNoBreakSpaces() = replace(' ', '\u00A0')

    /** The ten digits of the locale whose zero is [zeroDigit]. */
    fun digits(zeroDigit: Char): List<Char> = (0..9).map { zeroDigit + it }

    private fun twoDigits(value: Int) = if (value < 10) "0$value" else "$value"

    private fun localizeDigits(latin: String, zeroDigit: Char): String {
        if (zeroDigit == '0') return latin
        return buildString(latin.length) {
            latin.forEach { c -> append(if (c in '0'..'9') zeroDigit + (c - '0') else c) }
        }
    }
}
