package com.ntv2.app.feature.media.domain

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipSegmentsTest {
    @Test
    fun `le abertura e resumo do Studio e ignora o resto`() {
        val skip = JSONObject(
            """{"intro": {"start": 62.5, "end": 120}, "recap": {"start": 0, "end": 30},
               "outro": {"start": 3000, "end": 3100}, "post_credits": null, "sem": [], "fonte": "introdb"}"""
        )
        val segments = parseSkipSegments(skip)
        assertEquals(
            listOf(
                SkipSegment(SkipSegment.Kind.RECAP, 0, 30_000),
                SkipSegment(SkipSegment.Kind.INTRO, 62_500, 120_000)
            ),
            segments
        )
        assertEquals(SkipSegment.Kind.RECAP, segments.activeAt(10_000)?.kind)
        assertEquals(SkipSegment.Kind.INTRO, segments.activeAt(62_500)?.kind)
        assertNull(segments.activeAt(45_000))
        assertNull(segments.activeAt(119_500)) // no último segundo já não mostra
    }

    @Test
    fun `sem dados, nulo ou trecho curto demais nao vira botao`() {
        assertTrue(parseSkipSegments(null).isEmpty())
        assertTrue(parseSkipSegments(JSONObject("""{"intro": null, "recap": null}""")).isEmpty())
        assertTrue(parseSkipSegments(JSONObject("""{"intro": {"start": 10, "end": 12}}""")).isEmpty())
        assertTrue(parseSkipSegments(JSONObject("""{"intro": {"start": 10}}""")).isEmpty())
    }

    @Test
    fun `registro por mediaId substitui e limpa`() {
        val one = listOf(SkipSegment(SkipSegment.Kind.INTRO, 0, 60_000))
        SkipTimes.put("c_1", one)
        assertEquals(one, SkipTimes["c_1"])
        assertEquals(one, SkipTimes["c_${1L shl 20}"])   // o mesmo vídeo com o id do TDLib
        SkipTimes.put("c_1", emptyList())
        assertTrue(SkipTimes["c_1"].isEmpty())
    }
}
