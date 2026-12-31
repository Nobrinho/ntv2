package com.ntv2.app.feature.media.presentation.viewmodel

import com.ntv2.app.core.player.progress.WatchedItem
import com.ntv2.app.feature.media.domain.MediaItemSummary
import com.ntv2.app.feature.media.domain.SeasonSummary
import com.ntv2.app.feature.media.domain.SeriesSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueSeriesTest {
    private fun ep(id: Long, season: Int, number: Int) = MediaItemSummary(
        mediaId = "-100_$id", channelId = -100L, channelTitle = "c", title = "e$id", caption = null, fileName = null,
        durationSeconds = 1000, thumbnailPath = null, fileId = 0, seasonNumber = season, episodeNumber = number
    )

    private fun series(id: Long, vararg eps: MediaItemSummary) = SeriesSummary(
        tmdbId = id, title = "s$id", posterUrl = null, backdropUrl = null, genres = emptyList(),
        seasons = eps.groupBy { it.seasonNumber!! }.map { (n, e) -> SeasonSummary(n, e) }
    )

    private fun seen(id: String, percent: Int, completed: Boolean = false) = WatchedItem(
        mediaId = id, channelId = -100L, channelTitle = "c", title = id, posterPath = null, thumbnailPath = null,
        durationMs = 1_000_000L, lastPositionMs = percent * 10_000L, completed = completed, genres = null, updatedAt = 0L
    )

    private val lookup = EpisodeLookup(
        listOf(series(1, ep(1, 1, 1), ep(2, 1, 2), ep(3, 2, 1)), series(2, ep(11, 1, 1), ep(12, 1, 2)))
    )

    private fun ids(vararg history: WatchedItem) =
        continueEntries(history.toList(), lookup).map { it.episode?.episode?.mediaId ?: it.item.mediaId }

    @Test fun `um card por serie, no episodio mais recente, e filme a parte`() =
        assertEquals(
            listOf("-100_2", "-100_99", "-100_11"),
            ids(seen("-100_2", 40), seen("-100_99", 30), seen("-100_11", 20), seen("-100_1", 50))
        )

    @Test fun `passa ao proximo aos 90 por cento, atravessando a temporada`() {
        assertEquals(listOf("-100_2"), ids(seen("-100_2", 89)))
        assertEquals(listOf("-100_3"), ids(seen("-100_2", 90)))
        assertEquals(listOf("-100_3"), ids(seen("-100_2", 100, completed = true)))
        assertEquals(0f, continueEntries(listOf(seen("-100_2", 95)), lookup).single().progress, 0f)
    }

    @Test fun `serie em dia sai da trilha`() = assertTrue(ids(seen("-100_3", 100, completed = true), seen("-100_1", 40)).isEmpty())

    @Test fun `episodio so aberto nao decide a serie`() =
        assertEquals(listOf("-100_1"), ids(seen("-100_2", 0), seen("-100_1", 40)))

    @Test fun `maratona nao esconde os outros titulos`() {
        val long = EpisodeLookup(listOf(series(1, *(1L..40L).map { ep(it, 1, it.toInt()) }.toTypedArray())))
        val history = (40L downTo 1L).map { seen("-100_$it", 50) } + seen("-100_99", 30)
        assertEquals(listOf("-100_40", "-100_99"), continueEntries(history, long).map { it.item.mediaId })
    }

    @Test fun `toca pelo id em que a posicao foi salva`() {
        val tdlib2 = "-100_${2L shl 20}"
        assertEquals(tdlib2, continueEntries(listOf(seen(tdlib2, 40)), lookup).single().mediaId)
        // Próximo já começado, salvo com o id do TDLib; a linha antiga do mesmo episódio não vale.
        val next = continueEntries(listOf(seen("-100_1", 95), seen(tdlib2, 30), seen("-100_2", 10)), lookup).single()
        assertEquals(tdlib2, next.mediaId)
        assertEquals(0.3f, next.progress, 0.001f)
        assertEquals("-100_2", continueEntries(listOf(seen("-100_1", 95)), lookup).single().mediaId)
    }

    @Test fun `acha o episodio pelo id do TDLib e lista os seguintes`() {
        val ref = lookup.find("-100_${1L shl 20}")!!
        assertEquals("-100_1", ref.episode.mediaId)
        assertEquals(listOf("-100_2", "-100_3"), ref.following.map { it.mediaId })
    }
}
