package com.ntv2.app.core.backend.requests

import com.ntv2.app.core.backend.BackendConfig
import com.ntv2.app.core.backend.BackendResponse
import com.ntv2.app.core.backend.HttpTransport
import com.ntv2.app.core.backend.SupabaseClient
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestsRepositoryTest {

    private fun repo(sent: MutableList<Pair<String, String>>, respond: (String) -> BackendResponse): RequestsRepository {
        val transport = HttpTransport { req ->
            sent += req.url.substringAfter("http://local") to (req.body ?: "")
            respond(req.url)
        }
        val client = SupabaseClient(BackendConfig("http://local", "anon"), transport, maxAttempts = 1)
        client.tokenProvider = { "t1" }
        return RequestsRepository(client)
    }

    @Test
    fun `regras do pedido`() {
        val movie = MediaRequestDraft(RequestKind.Movie, "Matrix", 1999, tmdbId = 603)
        assertNull(RequestRules.problem(movie, 2026))
        assertEquals("Informe o nome.", RequestRules.problem(movie.copy(title = " M "), 2026))
        assertEquals("Informe o ano com 4 dígitos.", RequestRules.problem(movie.copy(year = null), 2026))
        assertTrue(RequestRules.problem(movie.copy(year = 2028), 2026)!!.startsWith("Ano fora"))
        assertEquals("Escolha as temporadas.", RequestRules.problem(movie.copy(kind = RequestKind.Series), 2026))
        assertTrue(RequestRules.problem(movie.copy(tmdbId = null), 2026)!!.startsWith("Sem o título do TMDB"))
        assertNull(RequestRules.problem(movie.copy(tmdbId = null, note = "no canal X"), 2026))
        assertEquals("tt0133093", RequestRules.imdbIdIn("https://www.imdb.com/title/tt0133093/?ref_=a"))
        assertNull(RequestRules.imdbIdIn("matrix"))
    }

    @Test
    fun `busca no TMDB pela funcao e le os resultados`() = runTest {
        val sent = mutableListOf<Pair<String, String>>()
        val hits = repo(sent) {
            BackendResponse(200, """{"results":[{"kind":"movie","tmdb_id":603,"title":"Matrix","original_title":"The Matrix",
                "year":1999,"poster_url":"https://image.tmdb.org/t/p/w342/p.jpg","in_catalog":true,"ntv_id":"m_603"},
                {"kind":"movie","tmdb_id":0,"title":"sem id"}]}""")
        }.search(RequestKind.Movie, " matrix ", 1999)
        assertEquals("/functions/v1/tmdb-search", sent.single().first)
        val body = JSONObject(sent.single().second)
        assertEquals("matrix", body.getString("query"))
        assertEquals(1999, body.getInt("year"))
        assertEquals(listOf(603L), hits.map { it.tmdbId })
        assertTrue(hits[0].inCatalog)
    }

    @Test
    fun `envio traduz a resposta e a regra quebrada vira mensagem`() = runTest {
        val sent = mutableListOf<Pair<String, String>>()
        val d = MediaRequestDraft(RequestKind.Series, "Dark", 2017, tmdbId = 70523, seasons = listOf(2, 1, 2))
        assertEquals(SubmitResult.Voted, repo(sent) { BackendResponse(200, """{"status":"voted","id":4}""") }.submit(d))
        val p = JSONObject(sent.single().second).getJSONObject("p")
        assertEquals("[1,2]", p.getJSONArray("seasons").toString())
        assertEquals("2017", p.getString("year"))

        assertEquals(SubmitResult.Available("m_603"),
            repo(sent) { BackendResponse(200, """{"status":"available","ntv_id":"m_603"}""") }.submit(d))
        assertEquals(SubmitResult.Invalid("Escolha as temporadas."),
            repo(sent) { BackendResponse(400, """{"code":"22023","details":null,"hint":null,"message":"Escolha as temporadas."}""") }.submit(d))
    }

    @Test
    fun `meus pedidos`() = runTest {
        val list = repo(mutableListOf()) {
            BackendResponse(200, """[{"id":1,"kind":"series","title":"Dark","year":2017,"seasons":[1,2],"status":"rejected",
                "reject_reason":"fora do acervo","votes":3,"ntv_id":null,"requested_at":"2026-12-10T10:00:00Z"}]""")
        }.myRequests()
        assertEquals(RequestKind.Series, list.single().kind)
        assertEquals(listOf(1, 2), list.single().seasons)
        assertEquals("fora do acervo", list.single().rejectReason)
        assertTrue(repo(mutableListOf()) { BackendResponse(404, "{}") }.myRequests().isEmpty())
    }
}
