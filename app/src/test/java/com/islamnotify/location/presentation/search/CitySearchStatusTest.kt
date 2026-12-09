package com.islamnotify.location.presentation.search

import com.islamnotify.location.data.CitySearchResult
import com.islamnotify.location.domain.model.CityCandidate
import org.junit.Assert.assertEquals
import org.junit.Test

class CitySearchStatusTest {

    @Test
    fun `each search result has its own screen state`() {
        val city = CityCandidate("Alexandria", null, "EG", "Egypt", 31.2, 29.9, "en")
        assertEquals(CitySearchStatus.Results(listOf(city)), CitySearchStatus.of(CitySearchResult.Found(listOf(city))))
        assertEquals(CitySearchStatus.NoResults, CitySearchStatus.of(CitySearchResult.NoResults))
        assertEquals(CitySearchStatus.Offline, CitySearchStatus.of(CitySearchResult.Offline))
        assertEquals(CitySearchStatus.Failed, CitySearchStatus.of(CitySearchResult.Failed))
        assertEquals(CitySearchStatus.NotSupported, CitySearchStatus.of(CitySearchResult.NotSupported))
    }
}
