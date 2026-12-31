package com.ntv2.app.feature.media.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeInfoTest {
    private fun ep(id: Long, number: Int) = MediaItemSummary(
        mediaId = "-7_$id", channelId = -7L, channelTitle = "c", title = "e$id", caption = null, fileName = null,
        durationSeconds = 1000, thumbnailPath = null, fileId = 0, seasonNumber = 1, episodeNumber = number
    )

    private fun register(vararg episodes: MediaItemSummary) = EpisodeInfos.register(
        SeriesSummary(1, "Série", null, null, emptyList(), listOf(SeasonSummary(1, episodes.toList())))
    )

    @Test fun `total e o maior entre a quantidade e o numero do episodio`() {
        register(ep(1, 1), ep(2, 2), ep(3, 8))
        assertEquals("Ep. 1/8 · Piloto", EpisodeInfos["-7_1"]!!.titleLine("Piloto"))
        assertEquals("T1 E8 de 8", EpisodeInfos["-7_3"]!!.shortLine)
        // Especial (0) e versão repetida do mesmo episódio.
        register(ep(1, 0), ep(2, 1), ep(3, 1), ep(4, 2))
        assertEquals(3, EpisodeInfos["-7_2"]!!.total)
    }

    @Test fun `acha pelo id do TDLib e nao inventa para filme`() {
        register(ep(5, 1))
        assertEquals("Série · Temporada 1", EpisodeInfos["-7_${5L shl 20}"]!!.seriesLine)
        assertNull(EpisodeInfos["-7_999"])
    }

    @Test fun `sem nome proprio mostra so o numero`() {
        register(ep(6, 1))
        assertEquals("Ep. 1/1", EpisodeInfos["-7_6"]!!.titleLine("S01E01 — Série"))
        assertEquals("Ep. 1/1", EpisodeInfos["-7_6"]!!.titleLine("Episódio 1"))
        assertEquals("Ep. 1/1 · Episódio 1: O Início", EpisodeInfos["-7_6"]!!.titleLine("Episódio 1: O Início"))
    }
}
