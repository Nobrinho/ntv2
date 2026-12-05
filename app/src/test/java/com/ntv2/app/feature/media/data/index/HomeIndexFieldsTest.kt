package com.ntv2.app.feature.media.data.index

import com.ntv2.app.feature.media.presentation.viewmodel.toSeriesSummary
import com.ntv2.app.feature.media.presentation.viewmodel.toSummary
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Capa horizontal, duração e classificação: do index.json ao catálogo local e ao card (home única). */
class HomeIndexFieldsTest {
    private val repo = SearchIndexRepository(indexUrl = "http://invalido.localhost/index.json", client = okhttp3.OkHttpClient())
    private val thumb = "https://assets.fanart.tv/fanart/movies/603/moviethumb/matrix.jpg"

    @Test
    fun `filme le thumb, duracao e classificacao do extra e sobrevive ao catalogo local`() {
        val m = repo.parseMovie(JSONObject(
            """{"tmdb_id":603,"title":"Matrix","video_message_id":5,"thumb_url":"$thumb","extra":{"runtime_min":136,"certification":"16"}}"""
        ))!!
        assertEquals(thumb, m.thumbUrl)
        assertEquals(136, m.runtimeMin)
        assertEquals("16", m.certification)

        // Índice → linha do catálogo local → snapshot: os três campos continuam lá.
        val row = IndexCatalogSeed.from(IndexSnapshot(-100L, listOf(m), emptyList(), 1L)).rows.single()
        val back = CatalogIndexSnapshot.Builder().apply { add(row) }.build(1L)!!.movies.single()
        assertEquals(thumb, back.thumbUrl)
        assertEquals(136, back.runtimeMin)
        assertEquals("16", back.certification)

        val s = back.toSummary(-100L, "NBRlib")
        assertEquals(136 * 60, s.durationSeconds)
        assertEquals("16", s.ageRating)
        assertEquals(thumb, s.thumbPath)
    }

    @Test
    fun `sem os campos tudo fica nulo e a duracao zero como antes`() {
        val m = repo.parseMovie(JSONObject("""{"tmdb_id":1,"title":"A","video_message_id":5}"""))!!
        assertNull(m.thumbUrl)
        assertNull(m.runtimeMin)
        assertNull(m.certification)
        assertEquals(0, m.toSummary(-100L, "c").durationSeconds)
    }

    @Test
    fun `serie le thumb e classificacao`() {
        val s = repo.parseOneSeries(JSONObject(
            """{"tmdb_id":1399,"title":"GoT","thumb_url":"$thumb","extra":{"certification":"18"}}"""
        ))
        val summary = s.toSeriesSummary(-100L, "c")
        assertEquals(thumb, summary.thumbUrl)
        assertEquals("18", summary.certification)
    }
}
