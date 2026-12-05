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

    @Test
    fun `destaque mantem a ordem guardada mesmo com lista nova`() {
        val fresh = listOf(card("b"), card("c"))
        val pool = listOf(card("a"), card("b"))
        assertEquals(listOf("a", "b"), stableHero(fresh, listOf("a", "b"), pool).map { it.mediaId })
        assertEquals(listOf("b", "c"), stableHero(fresh, emptyList(), pool).map { it.mediaId })
        assertEquals(listOf("b", "c"), stableHero(fresh, listOf("sumiu"), pool).map { it.mediaId })
    }

    @Test
    fun `fechar Detalhes volta para a origem certa`() {
        assertEquals(DetailsCloseTarget.SEARCH, detailsCloseTarget(true, false, true, "hero_x"))
        assertEquals(DetailsCloseTarget.MY_LIST, detailsCloseTarget(false, true, false, null))
        assertEquals(DetailsCloseTarget.HERO, detailsCloseTarget(false, false, true, null))
        assertEquals(DetailsCloseTarget.HERO, detailsCloseTarget(false, false, false, "hero_x"))
        assertEquals(DetailsCloseTarget.TRACK, detailsCloseTarget(false, false, false, "cw_x"))
        assertEquals(DetailsCloseTarget.GRID, detailsCloseTarget(false, false, false, null))
    }
}
