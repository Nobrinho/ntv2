package com.ntv2.app.feature.media.presentation

import com.ntv2.app.feature.media.presentation.state.LibraryTab
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowsTest {
    private fun card(id: String, vararg genres: String) = MediaCardUi(
        mediaId = id, channelId = 1, channelName = "c", title = id, caption = null, fileName = null,
        durationSeconds = 0, thumbnailPath = null, fileId = 0, genres = genres.toList()
    )

    @Test
    fun `serie em ingles do TMDB entra na trilha equivalente`() {
        val cards = List(7) { card("m$it", "Ação") } + card("series_1", "Action & Adventure")
        val rows = HomeRows.build(cards, LibraryTab.ALL)
        val acao = rows.first { it.title == "Ação" }
        assertEquals(8, acao.items.size)
        assertTrue(acao.items.any { it.mediaId == "series_1" })
    }

    @Test
    fun `trilha com menos de 8 some e Suspense le Thriller`() {
        val cards = List(8) { card("t$it", "Thriller") } + List(3) { card("r$it", "Romance") }
        val titles = HomeRows.build(cards, LibraryTab.ALL).map { it.title }
        assertEquals(listOf("Novo no acervo", "Suspense"), titles)
    }

    @Test
    fun `no maximo 6 trilhas de genero e filtro Filmes tira series`() {
        val all = listOf("Ação", "Comédia", "Terror", "Ficção científica", "Drama", "Animação", "Thriller")
        val cards = List(10) { i -> card("m$i", *all.toTypedArray()) } + List(10) { card("series_$it", "Drama") }
        val rows = HomeRows.build(cards, LibraryTab.MOVIES)
        assertEquals(7, rows.size) // Novo + 6 gêneros
        assertTrue(rows.all { r -> r.items.none { it.isSeries } })
    }
}
