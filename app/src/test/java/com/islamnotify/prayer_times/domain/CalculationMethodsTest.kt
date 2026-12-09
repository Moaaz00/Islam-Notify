package com.islamnotify.prayer_times.domain

import com.batoulapps.adhan2.CalculationMethod
import org.junit.Assert.assertEquals
import org.junit.Test

class CalculationMethodsTest {

    private fun assertMethod(expected: CalculationMethod, vararg countries: String?) {
        countries.forEach { assertEquals("country $it", expected, CalculationMethods.forCountry(it)) }
    }

    @Test
    fun `countries with their own method`() {
        assertMethod(CalculationMethod.UMM_AL_QURA, "SA")
        assertMethod(CalculationMethod.NORTH_AMERICA, "US", "CA")
        assertMethod(CalculationMethod.MOON_SIGHTING_COMMITTEE, "GB")
        assertMethod(CalculationMethod.EGYPTIAN, "EG", "SD")
        assertMethod(CalculationMethod.KARACHI, "PK", "IN", "BD", "AF")
        assertMethod(CalculationMethod.TURKEY, "TR")
        assertMethod(CalculationMethod.SINGAPORE, "SG")
        assertMethod(CalculationMethod.DUBAI, "AE")
        assertMethod(CalculationMethod.KUWAIT, "KW")
        assertMethod(CalculationMethod.QATAR, "QA")
    }

    @Test
    fun `listed Muslim World League countries`() {
        assertMethod(CalculationMethod.MUSLIM_WORLD_LEAGUE, "FR", "DE", "ID", "MY")
    }

    @Test
    fun `unknown or missing country uses Muslim World League`() {
        assertMethod(CalculationMethod.MUSLIM_WORLD_LEAGUE, null, "", "JP", "ZZ")
    }

    @Test
    fun `codes match in upper case only, as before`() {
        assertMethod(CalculationMethod.MUSLIM_WORLD_LEAGUE, "eg", "sa", "Us")
    }
}
