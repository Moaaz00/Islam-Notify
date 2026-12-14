package com.islamnotify.events.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes

internal data class EventsData(
    val titleResId: Int,
    val subtitleResId: Int,
    val requestCode: Int,
    val isToday: Boolean,
    val trigger: PrayerTypes,
    val isEnabled: Boolean
)
