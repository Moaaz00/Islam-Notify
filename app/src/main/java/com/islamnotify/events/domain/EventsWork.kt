package com.islamnotify.events.domain

import kotlinx.coroutines.flow.Flow

interface EventsWork {
    fun startWork()
    suspend fun setEnabled(enabled: Boolean)
    suspend fun saveSelection(flags: EventFlags)
    suspend fun getEventFlags(): Flow<EventFlags>
}