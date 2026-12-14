package com.islamnotify.prayer_times.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.common.data.PrayerInputs
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrayerTimeCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val reporter = object : CrashReporter {
        override fun recordNonFatal(t: Throwable, vararg keys: Pair<String, Any?>) = Unit
        override fun log(message: String) = Unit
        override fun setKey(key: String, value: Any?) = Unit
    }
    private val local = PrayerDataLocal(reporter)
    private val date = LocalDate.of(2026, 4, 24)
    private val config = PrayerConfig(method = CalculationMethod.EGYPTIAN)
    private val inputs = PrayerInputs(30.0444, 31.2357, config, ZoneId.of("Africa/Cairo"))
    private fun calculate(day: LocalDate) = PrayerDayCalculator().calculate(
        day, inputs.latitude, inputs.longitude, config, inputs.zone
    )
    private val fresh = local.resolveDays(date, emptyMap(), false, ::calculate)
    private val raw = PrayerTimeCache.encode(inputs, fresh.days)
    private val cached = PrayerTimeCache.decode(inputs, raw)

    @Test fun reopenStoreAndStartWithoutCalculating() = runBlocking {
        val file = File(folder.root, "prayer.preferences_pb")
        suspend fun openStore(block: suspend (PrayerDataStore) -> Unit) {
            val job = Job()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
                block(PrayerDataStore(store, reporter))
            } finally {
                job.cancelAndJoin()
            }
        }
        openStore { it.savePrayerTimes(raw) }
        openStore {
            val saved = PrayerTimeCache.decode(inputs, it.readPrayerTimes())
            assertEquals(fresh, local.resolveDays(date, saved, true) { error("Unexpected calculation") })
            assertEquals(date.plusDays(1), saved.getValue(date)[PrayerTypes.LAST_THIRD]!!.toLocalDate())
        }
    }

    @Test fun rolloverCalculatesOnlyMissingNeighbor() {
        val calls = mutableListOf<LocalDate>()
        val result = local.resolveDays(date.plusDays(1), cached, true) {
            calls.add(it)
            calculate(it)
        }
        assertEquals(listOf(date.plusDays(2)), calls)
        assertEquals(fresh.days.last(), result.selected)
    }

    @Test fun refreshAttemptsCalculationAndFallsBackByDay() {
        val calls = mutableListOf<LocalDate>()
        val result = local.resolveDays(date, cached, false) {
            calls.add(it)
            error("Calculation unavailable")
        }
        assertEquals(3, calls.size)
        assertEquals(fresh, result)
    }

    @Test(expected = IllegalStateException::class)
    fun unavailableDateNeverBorrowsAnotherDay() {
        local.resolveDays(date.plusDays(2), cached, true) { error("Unavailable") }
    }

    @Test(expected = CancellationException::class)
    fun cancellationNeverUsesFallback() {
        local.resolveDays(date, cached, false) { throw CancellationException() }
    }

    @Test fun rejectsChangedInputs() {
        listOf(
            inputs.copy(latitude = 31.0),
            inputs.copy(longitude = 32.0),
            inputs.copy(zone = ZoneId.of("UTC")),
            inputs.copy(config = config.copy(method = CalculationMethod.KARACHI)),
            inputs.copy(config = config.copy(fajrOffset = 5)),
            inputs.copy(config = config.copy(isDaylightSavingEnabled = true))
        ).forEach { assertTrue(PrayerTimeCache.decode(it, raw).isEmpty()) }
    }

    @Test fun ignoresCorruptAndIncompleteSnapshots() {
        assertTrue(PrayerTimeCache.decode(inputs, raw.take(20)).isEmpty())
        assertTrue(PrayerTimeCache.decode(inputs, raw.replace("FAJR", "INVALID")).isEmpty())
        assertTrue(PrayerTimeCache.decode(inputs, raw.replace(date.toString(), "2020-01-01")).isEmpty())
    }
}
