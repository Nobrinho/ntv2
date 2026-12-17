package com.ntv2.app.feature.media.presentation

import com.ntv2.app.feature.media.domain.MovieDetails
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailChipsTest {
    @Test
    fun `audio sozinho já mostra a linha de chips`() {
        assertTrue(hasChips(MovieDetails(title = "Vingadores", audio = "Dublado"), partCount = 1))
        assertFalse(hasChips(MovieDetails(title = "Vingadores", audio = " "), partCount = 1))
    }
}
