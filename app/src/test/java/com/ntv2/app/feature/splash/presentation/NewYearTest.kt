package com.ntv2.app.feature.splash.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class NewYearTest {
    private fun on(year: Int, month: Int, day: Int) = newYearGreeting(GregorianCalendar(year, month, day))

    @Test
    fun `aparece de dezembro ate 6 de janeiro`() {
        assertEquals("Feliz 2027!", on(2026, Calendar.DECEMBER, 26))
        assertEquals("Feliz 2027!", on(2026, Calendar.DECEMBER, 31))
        assertEquals("Feliz 2027!", on(2027, Calendar.JANUARY, 1))
        assertEquals("Feliz 2027!", on(2027, Calendar.JANUARY, 6))
    }

    @Test
    fun `some depois e nao volta no outro ano`() {
        assertNull(on(2027, Calendar.JANUARY, 7))
        assertNull(on(2027, Calendar.DECEMBER, 31))
        assertNull(on(2026, Calendar.JANUARY, 3))
    }
}
