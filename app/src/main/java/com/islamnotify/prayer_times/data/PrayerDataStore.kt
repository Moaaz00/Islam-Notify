package com.islamnotify.prayer_times.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.di.PrayerDataModules
import com.islamnotify.prayer_times.domain.CalculationMethods
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class PrayerDataStore @Inject constructor(
    @param:PrayerDataModules.PrayerPrefs val dataStore: DataStore<Preferences>,
    private val crashReporter: CrashReporter
) {

    internal suspend fun readPrayerTimes(): String? = dataStore.data.first()[Keys.DATED_TIMES]

    internal suspend fun savePrayerTimes(value: String) {
        dataStore.edit { it[Keys.DATED_TIMES] = value }
    }

    private object Keys {
        // Bump when calculation semantics or the snapshot format change.
        val DATED_TIMES = stringPreferencesKey("dated_prayer_times_v1")
        val FAJR_OFFSET = intPreferencesKey("fajr_offset_in_minutes")
        val IQAMA_FAJR_OFFSET = intPreferencesKey("iqama_fajr_offset_in_minutes")
        val SUNRISE_OFFSET = intPreferencesKey("sunrise_offset_in_minutes")
        val DUHA_SUNRISE_OFFSET = intPreferencesKey("duha_sunrise_offset_in_minutes")
        val ZUHR_OFFSET = intPreferencesKey("zuhr_offset_in_minutes")
        val IQAMA_ZUHR_OFFSET = intPreferencesKey("iqama_zuhr_offset_in_minutes")
        val ASR_OFFSET = intPreferencesKey("asr_offset_in_minutes")
        val IQAMA_ASR_OFFSET = intPreferencesKey("iqama_asr_offset_in_minutes")
        val SUNSET_OFFSET = intPreferencesKey("sunset_offset_in_minutes")
        val IQAMA_SUNSET_OFFSET = intPreferencesKey("iqama_sunset_offset_in_minutes")
        val ISHA_OFFSET = intPreferencesKey("isha_offset_in_minutes")
        val IQAMA_ISHA_OFFSET = intPreferencesKey("iqama_isha_offset_in_minutes")
        val MIDNIGHT_OFFSET = intPreferencesKey("midnight_offset_in_minutes")
        val LAST_THIRD_OFFSET = intPreferencesKey("last_third_offset_in_minutes")
        val IS_DAYLIGHT_SAVING_ENABLED = booleanPreferencesKey("is_daylight_saving_enabled")
//        val CALCULATION_METHOD_NAME = stringPreferencesKey("calculation_method_name")

        val SHOW_NEXT_LAST_THIRD = booleanPreferencesKey("show_next_last_third")
        val SHOW_NEXT_MIDNIGHT = booleanPreferencesKey("show_next_midnight")
        val SHOW_NEXT_DUHA = booleanPreferencesKey("show_next_duha")
        val SHOW_NEXT_SUNRISE = booleanPreferencesKey("show_next_sunrise")
        val SHOW_NEXT_IQAMA = booleanPreferencesKey("show_next_iqama")
        val AUTO_CALCULATION_METHOD = stringPreferencesKey("auto_calculation_method")
        val MANUAL_CALCULATION_METHOD = stringPreferencesKey("manual_calculation_method")
        val IS_AUTO_CALCULATION_METHOD_ENABLED =
            booleanPreferencesKey("is_auto_calculation_method_enabled")
    }


//    suspend fun enableAutomaticCalculationMethod(){
//        dataStore.edit { prefs ->
//            if (prefs.contains(Keys.CALCULATION_METHOD_NAME)){
//                prefs.remove(Keys.CALCULATION_METHOD_NAME)
//            }
//        }
//    }
//
//    fun isAutoCalculationMethodEnabled(): Flow<Boolean>{
//        return dataStore.data.map { prefs ->
//            !prefs.contains(Keys.CALCULATION_METHOD_NAME)
//        }
//    }

    suspend fun savePrayerConfig(config: PrayerConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.FAJR_OFFSET] = config.fajrOffset
            prefs[Keys.IQAMA_FAJR_OFFSET] = config.iqamaFajrOffset
            prefs[Keys.SUNRISE_OFFSET] = config.sunriseOffset
            prefs[Keys.DUHA_SUNRISE_OFFSET] = config.duhaSunriseOffset
            prefs[Keys.ZUHR_OFFSET] = config.zuhrOffset
            prefs[Keys.IQAMA_ZUHR_OFFSET] = config.iqamaZuhrOffset
            prefs[Keys.ASR_OFFSET] = config.asrOffset
            prefs[Keys.IQAMA_ASR_OFFSET] = config.iqamaAsrOffset
            prefs[Keys.SUNSET_OFFSET] = config.sunsetOffset
            prefs[Keys.IQAMA_SUNSET_OFFSET] = config.iqamaSunsetOffset
            prefs[Keys.ISHA_OFFSET] = config.ishaOffset
            prefs[Keys.IQAMA_ISHA_OFFSET] = config.iqamaIshaOffset
            prefs[Keys.MIDNIGHT_OFFSET] = config.midnightOffset
            prefs[Keys.LAST_THIRD_OFFSET] = config.lastThirdOffset
            prefs[Keys.IS_DAYLIGHT_SAVING_ENABLED] = config.isDaylightSavingEnabled
            prefs[Keys.SHOW_NEXT_LAST_THIRD] = config.showNextLastThird
            prefs[Keys.SHOW_NEXT_MIDNIGHT] = config.showNextMidnight
            prefs[Keys.SHOW_NEXT_DUHA] = config.showNextDuha
            prefs[Keys.SHOW_NEXT_SUNRISE] = config.showNextSunrise
            prefs[Keys.SHOW_NEXT_IQAMA] = config.showNextIqama
            prefs[Keys.IS_AUTO_CALCULATION_METHOD_ENABLED] = config.isAutoCalculationMethodEnabled
            prefs[Keys.MANUAL_CALCULATION_METHOD] = config.manualCalculationMethod.name
//            config.method?.let { method ->
//                prefs[Keys.CALCULATION_METHOD_NAME] = method.name
//            }
        }
    }

//    fun getAutoCalculationMethod(): Flow<CalculationMethod?>{
//        return dataStore.data.map { prefs ->
//            val method = prefs[Keys.AUTO_CALCULATION_METHOD]
//            if (method != null) {
//                CalculationMethod.valueOf(method)
//            }
//            else{
//                null
//            }
//        }
//    }

    suspend fun saveAutoCalculationMethod(countryCode: String?) {
        dataStore.edit { prefs ->
            prefs[Keys.AUTO_CALCULATION_METHOD] = CalculationMethods.forCountry(countryCode).name
        }
    }

    fun getPrayerConfig(countryCode: String?): Flow<PrayerConfig> {
        return dataStore.data.map { prefs ->
            val defaults = PrayerConfig()
            val fajrOffset = prefs[Keys.FAJR_OFFSET]
            val iqamaFajrOffset = prefs[Keys.IQAMA_FAJR_OFFSET]
            val sunriseOffset = prefs[Keys.SUNRISE_OFFSET]
            val duhaSunriseOffset = prefs[Keys.DUHA_SUNRISE_OFFSET]
            val zuhrOffset = prefs[Keys.ZUHR_OFFSET]
            val iqamaZuhrOffset = prefs[Keys.IQAMA_ZUHR_OFFSET]
            val asrOffset = prefs[Keys.ASR_OFFSET]
            val iqamaAsrOffset = prefs[Keys.IQAMA_ASR_OFFSET]
            val sunsetOffset = prefs[Keys.SUNSET_OFFSET]
            val iqamaSunsetOffset = prefs[Keys.IQAMA_SUNSET_OFFSET]
            val ishaOffset = prefs[Keys.ISHA_OFFSET]
            val iqamaIshaOffset = prefs[Keys.IQAMA_ISHA_OFFSET]
            val midnightOffset = prefs[Keys.MIDNIGHT_OFFSET]
            val lastThirdOffset = prefs[Keys.LAST_THIRD_OFFSET]
            val isDaylightSavingEnabled = prefs[Keys.IS_DAYLIGHT_SAVING_ENABLED]
//            val calculationMethodName = prefs[Keys.CALCULATION_METHOD_NAME]
            val showNextLastThird = prefs[Keys.SHOW_NEXT_LAST_THIRD]
            val showNextMidnight = prefs[Keys.SHOW_NEXT_MIDNIGHT]
            val showNextDuha = prefs[Keys.SHOW_NEXT_DUHA]
            val showNextSunrise = prefs[Keys.SHOW_NEXT_SUNRISE]
            val showNextIqama = prefs[Keys.SHOW_NEXT_IQAMA]
            val isAutoCalculationMethodEnabled = prefs[Keys.IS_AUTO_CALCULATION_METHOD_ENABLED] ?: defaults.isAutoCalculationMethodEnabled
            val autoCalculationMethod = prefs[Keys.AUTO_CALCULATION_METHOD]
            val manualCalculationMethodName = prefs[Keys.MANUAL_CALCULATION_METHOD]

//                val method: CalculationMethod = if (autoCalculationMethod == true) getMethodFromCountryCode(countryCode) else when (calculationMethodName) {
//                    CalculationMethod.EGYPTIAN.name -> CalculationMethod.EGYPTIAN
//                    CalculationMethod.NORTH_AMERICA.name -> CalculationMethod.NORTH_AMERICA
//                    CalculationMethod.MUSLIM_WORLD_LEAGUE.name -> CalculationMethod.MUSLIM_WORLD_LEAGUE
//                    CalculationMethod.MOON_SIGHTING_COMMITTEE.name -> CalculationMethod.MOON_SIGHTING_COMMITTEE
//                    CalculationMethod.SINGAPORE.name -> CalculationMethod.SINGAPORE
//                    CalculationMethod.DUBAI.name -> CalculationMethod.DUBAI
//                    CalculationMethod.KARACHI.name -> CalculationMethod.KARACHI
//                    CalculationMethod.KUWAIT.name -> CalculationMethod.KUWAIT
//                    CalculationMethod.QATAR.name -> CalculationMethod.QATAR
//                    CalculationMethod.TURKEY.name -> CalculationMethod.TURKEY
//                    CalculationMethod.UMM_AL_QURA.name -> CalculationMethod.UMM_AL_QURA
//                    else -> getMethodFromCountryCode(countryCode)
//                }

            val manualMethod: CalculationMethod = CalculationMethod.entries.find { it.name == manualCalculationMethodName }?: defaults.manualCalculationMethod

            val method: CalculationMethod = when {
                isAutoCalculationMethodEnabled -> {
                    CalculationMethods.forCountry(countryCode)
                }
                else -> manualMethod
            }

            PrayerConfig(
                fajrOffset = fajrOffset ?: defaults.fajrOffset,
                iqamaFajrOffset = iqamaFajrOffset ?: defaults.iqamaFajrOffset,
                sunriseOffset = sunriseOffset ?: defaults.sunriseOffset,
                duhaSunriseOffset = duhaSunriseOffset ?: defaults.duhaSunriseOffset,
                zuhrOffset = zuhrOffset ?: defaults.zuhrOffset,
                iqamaZuhrOffset = iqamaZuhrOffset ?: defaults.iqamaZuhrOffset,
                asrOffset = asrOffset ?: defaults.asrOffset,
                iqamaAsrOffset = iqamaAsrOffset ?: defaults.iqamaAsrOffset,
                sunsetOffset = sunsetOffset ?: defaults.sunsetOffset,
                iqamaSunsetOffset = iqamaSunsetOffset ?: defaults.iqamaSunsetOffset,
                ishaOffset = ishaOffset ?: defaults.ishaOffset,
                iqamaIshaOffset = iqamaIshaOffset ?: defaults.iqamaIshaOffset,
                midnightOffset = midnightOffset ?: defaults.midnightOffset,
                lastThirdOffset = lastThirdOffset ?: defaults.lastThirdOffset,
                isDaylightSavingEnabled = isDaylightSavingEnabled ?: defaults.isDaylightSavingEnabled,
                showNextLastThird = showNextLastThird ?: defaults.showNextLastThird,
                showNextMidnight = showNextMidnight ?: defaults.showNextMidnight,
                showNextDuha = showNextDuha ?: defaults.showNextDuha,
                showNextSunrise = showNextSunrise ?: defaults.showNextSunrise,
                showNextIqama = showNextIqama ?: defaults.showNextIqama,
                autoCalculationMethod = try {
                    if (autoCalculationMethod != null) CalculationMethod.valueOf(
                        autoCalculationMethod
                    ) else null
                } catch (e: Exception) {
                    // Persisted calculation method no longer maps to a known enum — silently defaulted to null.
                    crashReporter.recordNonFatal(e, "autoCalculationMethod" to autoCalculationMethod)
                    null
                },
                manualCalculationMethod = manualMethod,
                isAutoCalculationMethodEnabled = isAutoCalculationMethodEnabled
                    ?: defaults.isAutoCalculationMethodEnabled,
                method = method
            )
        }.distinctUntilChanged()
    }

}
