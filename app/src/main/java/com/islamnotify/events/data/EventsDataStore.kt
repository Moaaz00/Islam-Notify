package com.islamnotify.events.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.islamnotify.events.di.EventsModules
import com.islamnotify.events.domain.EventFlags
import com.islamnotify.events.domain.EventsPreferenceKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class EventsDataStore @Inject constructor(
    @param:EventsModules.EventsPrefs val dataStore: DataStore<Preferences>
) {

    suspend fun setEnabled(enabled: Boolean) {
        dataStore.edit { it[EventsPreferenceKeys.IS_ALL_ENABLED] = enabled }
    }

    suspend fun saveSelection(flags: EventFlags) {
        dataStore.edit { preferences ->
            preferences[EventsPreferenceKeys.MONDAY_FASTING] = flags.mondayFasting
            preferences[EventsPreferenceKeys.THURSDAY_FASTING] = flags.thursdayFasting
            preferences[EventsPreferenceKeys.WHITE_DAYS_FASTING] = flags.whiteDaysFasting
            preferences[EventsPreferenceKeys.ARFA_FASTING] = flags.arafaFasting
            preferences[EventsPreferenceKeys.TSUA_FASTING] = flags.tasuaFasting
            preferences[EventsPreferenceKeys.ASHORA_FASTING] = flags.ashoraFasting
            preferences[EventsPreferenceKeys.SHAWWAL_FASTING] = flags.shawwalFasting
            preferences[EventsPreferenceKeys.RAMADAN_EVENT] = flags.ramadanEvent
            preferences[EventsPreferenceKeys.RAMADAN_LAST_10_DAYS_EVENT] = flags.ramdanLast10DaysEvent
            preferences[EventsPreferenceKeys.DHU_AL_HIJJA_FIRST_10_DAYS_EVENT] = flags.dhuAlHijjahFirst10DaysEvent
            preferences[EventsPreferenceKeys.FRIDAY_EVENT] = flags.fridayEvent
            preferences[EventsPreferenceKeys.EID_AL_FITR_EVENT] = flags.eidAlFitrEvent
            preferences[EventsPreferenceKeys.EID_AL_ADHA_EVENT] = flags.eidAlAdhaEvent
            preferences[EventsPreferenceKeys.MUHARRAM_EVENT] = flags.muharramEvent
            preferences[EventsPreferenceKeys.RAJAB_EVENT] = flags.rajabEvent
            preferences[EventsPreferenceKeys.DHU_AL_QIDA_EVENT] = flags.dhuAlQidaEvent
            preferences[EventsPreferenceKeys.DHU_AL_HIJJA_EVENT] = flags.dhuAlHijjahEvent
        }
    }

    fun getEventsFlags(): Flow<EventFlags> {
        return dataStore.data.map { preferences ->
                EventFlags(
                    isAllEnabled = preferences[EventsPreferenceKeys.IS_ALL_ENABLED]?: true,
                    mondayFasting = preferences[EventsPreferenceKeys.MONDAY_FASTING] ?: true,
                    thursdayFasting = preferences[EventsPreferenceKeys.THURSDAY_FASTING] ?: true,
                    whiteDaysFasting = preferences[EventsPreferenceKeys.WHITE_DAYS_FASTING] ?: true,
                    arafaFasting = preferences[EventsPreferenceKeys.ARFA_FASTING] ?: true,
                    tasuaFasting = preferences[EventsPreferenceKeys.TSUA_FASTING] ?: true,
                    ashoraFasting = preferences[EventsPreferenceKeys.ASHORA_FASTING] ?: true,
                    shawwalFasting = preferences[EventsPreferenceKeys.SHAWWAL_FASTING] ?: true,
                    ramadanEvent = preferences[EventsPreferenceKeys.RAMADAN_EVENT] ?: true,
                    ramdanLast10DaysEvent = preferences[EventsPreferenceKeys.RAMADAN_LAST_10_DAYS_EVENT] ?: true,
                    dhuAlHijjahFirst10DaysEvent = preferences[EventsPreferenceKeys.DHU_AL_HIJJA_FIRST_10_DAYS_EVENT] ?: true,
                    fridayEvent = preferences[EventsPreferenceKeys.FRIDAY_EVENT] ?: true,
                    eidAlFitrEvent = preferences[EventsPreferenceKeys.EID_AL_FITR_EVENT] ?: true,
                    eidAlAdhaEvent = preferences[EventsPreferenceKeys.EID_AL_ADHA_EVENT] ?: true,
                    muharramEvent = preferences[EventsPreferenceKeys.MUHARRAM_EVENT] ?: true,
                    rajabEvent = preferences[EventsPreferenceKeys.RAJAB_EVENT] ?: true,
                    dhuAlQidaEvent = preferences[EventsPreferenceKeys.DHU_AL_QIDA_EVENT] ?: true,
                    dhuAlHijjahEvent = preferences[EventsPreferenceKeys.DHU_AL_HIJJA_EVENT] ?: true
                )
            }
    }


//    suspend fun toggleAll(enable: Boolean) {
//        dataStore.edit { preferences ->
//            preferences
//        }
//    }


}