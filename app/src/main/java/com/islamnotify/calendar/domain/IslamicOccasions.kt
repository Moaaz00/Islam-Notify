package com.islamnotify.calendar.domain

import com.islamnotify.calendar.domain.model.HijriDate
import com.islamnotify.calendar.domain.model.IslamicOccasion

/**
 * The occasions of a Hijri day. Same occasions and exceptions as `EventsWorker`, but placed on the
 * day itself rather than on the evening-before notification day:
 * - White Days (13-15) are skipped in Ramadan and Dhu al-Hijjah, where the worker skips them too.
 * - Monday/Thursday fasting and Friday are not marked: they would put a dot on every week.
 */
object IslamicOccasions {

    /**
     * The day marked as the start of the last ten days of Ramadan: the classical start, the 21st
     * night, which begins at sunset of the 20th. EventsWorker's notification fires at sunset of the
     * 19th, one night earlier, on purpose: it is a heads-up reminder, not the start itself.
     */
    const val RAMADAN_LAST_TEN_START_DAY = 21

    fun on(hijri: HijriDate): List<IslamicOccasion> = buildList {
        val d = hijri.day
        when (hijri.month) {
            1 -> when (d) {
                1 -> add(IslamicOccasion.MUHARRAM_MONTH)
                9 -> add(IslamicOccasion.TASUA)
                10 -> add(IslamicOccasion.ASHURA)
            }
            7 -> if (d == 1) add(IslamicOccasion.RAJAB_MONTH)
            9 -> when (d) {
                1 -> add(IslamicOccasion.RAMADAN_MONTH)
                RAMADAN_LAST_TEN_START_DAY -> add(IslamicOccasion.RAMADAN_LAST_TEN)
            }
            10 -> when (d) {
                1 -> add(IslamicOccasion.EID_AL_FITR)
                // The six days may be fasted any time in Shawwal after Eid; mark where they can begin.
                2 -> add(IslamicOccasion.SHAWWAL_FASTING)
            }
            11 -> if (d == 1) add(IslamicOccasion.DHU_AL_QADAH_MONTH)
            12 -> when (d) {
                1 -> {
                    add(IslamicOccasion.DHU_AL_HIJJAH_MONTH)
                    add(IslamicOccasion.DHU_AL_HIJJAH_FIRST_TEN)
                }
                9 -> add(IslamicOccasion.ARAFAH)
                10 -> add(IslamicOccasion.EID_AL_ADHA)
            }
        }
        if (d in 13..15 && hijri.month != 9 && hijri.month != 12) add(IslamicOccasion.WHITE_DAYS)
    }
}
