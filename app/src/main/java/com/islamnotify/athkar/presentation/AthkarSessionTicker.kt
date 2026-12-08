package com.islamnotify.athkar.presentation

import com.islamnotify.athkar.domain.AthkarSession
import com.islamnotify.athkar.domain.AthkarSessionSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import java.time.ZonedDateTime

/**
 * The current athkar session, re-checked every minute while collected, so a screen left open
 * across Fajr (new athkar day) or a prayer time (after-prayer list) moves on by itself.
 */
internal fun sessionTicker(source: AthkarSessionSource): Flow<AthkarSession> = flow {
    while (currentCoroutineContext().isActive) {
        emit(source.current(ZonedDateTime.now()))
        delay(60_000)
    }
}.distinctUntilChanged()
