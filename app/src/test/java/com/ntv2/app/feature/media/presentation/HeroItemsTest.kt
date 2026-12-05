package com.ntv2.app.feature.media.presentation

import com.ntv2.app.feature.media.presentation.state.LibraryTab
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import org.junit.Assert.assertEquals
import org.junit.Test

class HeroItemsTest {
    private fun card(id: String, backdrop: String? = "b") = MediaCardUi(
        mediaId = id, channelId = 1, channelName = "c", title = id, caption = null, fileName = null,
        durationSeconds = 0, thumbnailPath = null, fileId = 0, backdropPath = backdrop
    )

    @Test
    fun `sem recomendacao usa Novo no acervo, ate 5 e so com arte`() {
        val novo = List(7) { card("m$it") } + card("sem", backdrop = null)
        val hero = heroItems(emptyList(), novo, LibraryTab.ALL)
        assertEquals(5, hero.size)
    }

    @Test
    fun `filtro Series deixa so series no destaque`() {
        val recs = listOf(card("m1"), card("series_2"), card("m3"))
        assertEquals(listOf("series_2"), heroItems(recs, emptyList(), LibraryTab.SERIES).map { it.mediaId })
    }
}
