package com.ntv2.app.core.backend.requests

import com.ntv2.app.core.backend.BackendException
import com.ntv2.app.core.backend.SupabaseClient
import org.json.JSONArray
import org.json.JSONObject

enum class RequestKind(val wire: String, val label: String) { Movie("movie", "Filme"), Series("series", "Série") }

/** Um título achado no TMDB (pela Edge Function `tmdb-search`). */
data class TmdbHit(
    val kind: RequestKind,
    val tmdbId: Long,
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val posterUrl: String?,
    val overview: String?,
    /** Já está no NTV: o app oferece assistir em vez de pedir. */
    val inCatalog: Boolean,
    val ntvId: String?
)

data class TmdbSeason(val number: Int, val name: String?, val episodes: Int?, val inCatalog: Boolean)

/** O que vai para `submit_request`. Sem [tmdbId] é pedido manual (a observação é obrigatória). */
data class MediaRequestDraft(
    val kind: RequestKind,
    val title: String,
    val year: Int?,
    val tmdbId: Long? = null,
    val imdbId: String? = null,
    val originalTitle: String? = null,
    val posterUrl: String? = null,
    val seasons: List<Int> = emptyList(),
    val note: String = ""
)

sealed interface SubmitResult {
    data object Created : SubmitResult
    data object Voted : SubmitResult
    data object Duplicate : SubmitResult
    data class Available(val ntvId: String?) : SubmitResult
    data object RateLimited : SubmitResult
    /** Regra quebrada: [message] vem do servidor, pronta para mostrar. */
    data class Invalid(val message: String) : SubmitResult
}

data class MyRequest(
    val id: Long,
    val kind: RequestKind,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val seasons: List<Int>,
    /** open | done | rejected */
    val status: String,
    val rejectReason: String?,
    val votes: Int,
    val ntvId: String?,
    val requestedAtIso: String?
)

/** Regras do pedido que o app confere antes de enviar (o servidor confere de novo). */
object RequestRules {
    const val MAX_NOTE = 300
    const val MIN_MANUAL_NOTE = 5

    /** Mensagem do primeiro problema, ou null se dá para enviar. [currentYear] = ano de hoje. */
    fun problem(d: MediaRequestDraft, currentYear: Int): String? = when {
        d.title.trim().length < 2 -> "Informe o nome."
        d.year == null -> "Informe o ano com 4 dígitos."
        d.year < 1900 || d.year > currentYear + 1 -> "Ano fora do intervalo (1900 a ${currentYear + 1})."
        d.kind == RequestKind.Series && d.seasons.isEmpty() -> "Escolha as temporadas."
        d.note.length > MAX_NOTE -> "Observação com no máximo $MAX_NOTE caracteres."
        d.tmdbId == null && d.note.trim().length < MIN_MANUAL_NOTE -> "Sem o título do TMDB, diga na observação onde encontrar."
        else -> null
    }

    /** Código do IMDb colado (tt1234567 ou o link inteiro); null se não houver. */
    fun imdbIdIn(text: String): String? = Regex("""\btt\d{5,10}\b""").find(text)?.value
}

/**
 * Pedidos de mídia: busca no TMDB pela Edge Function `tmdb-search` (a chave do TMDB fica no servidor),
 * envio por `submit_request` e "Meus pedidos" por `my_requests`. Contrato em ntv2-backend/CONTRATO.md.
 */
class RequestsRepository(private val client: SupabaseClient) {

    suspend fun search(kind: RequestKind, query: String, year: Int? = null): List<TmdbHit> {
        val body = JSONObject().put("action", "search").put("kind", kind.wire).put("query", query.trim())
        if (year != null) body.put("year", year)
        return parseHits(client.function("tmdb-search", body.toString()))
    }

    suspend fun searchImdb(imdbId: String): List<TmdbHit> =
        parseHits(client.function("tmdb-search", JSONObject().put("action", "imdb").put("imdb_id", imdbId).toString()))

    suspend fun seasons(tmdbId: Long): List<TmdbSeason> {
        val o = JSONObject(client.function("tmdb-search", JSONObject().put("action", "seasons").put("tmdb_id", tmdbId).toString()))
        val arr = o.optJSONArray("seasons") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            TmdbSeason(s.optInt("number"), s.str("name"), s.intOrNull("episodes"), s.optBoolean("in_catalog"))
        }.filter { it.number > 0 }
    }

    suspend fun submit(d: MediaRequestDraft): SubmitResult {
        val p = JSONObject()
            .put("kind", d.kind.wire)
            .put("title", d.title.trim())
            .put("year", d.year?.toString() ?: "")
            .put("seasons", JSONArray(d.seasons.distinct().sorted()))
        d.tmdbId?.let { p.put("tmdb_id", it) }
        d.imdbId?.let { p.put("imdb_id", it) }
        d.originalTitle?.let { p.put("original_title", it) }
        d.posterUrl?.let { p.put("poster_url", it) }
        d.note.trim().takeIf { it.isNotEmpty() }?.let { p.put("note", it) }
        val raw = try {
            client.rpc("submit_request", JSONObject().put("p", p).toString())
        } catch (e: BackendException) {
            // 22023 do Postgres chega como 400 com a mensagem da regra.
            if (e.code == 400) return SubmitResult.Invalid(e.serverMessage() ?: "Confira os dados do pedido.")
            if (e.code == 429) return SubmitResult.RateLimited
            throw e
        }
        val o = JSONObject(raw)
        return when (o.optString("status")) {
            "created" -> SubmitResult.Created
            "voted" -> SubmitResult.Voted
            "duplicate" -> SubmitResult.Duplicate
            "available" -> SubmitResult.Available(o.str("ntv_id"))
            "rate_limited" -> SubmitResult.RateLimited
            else -> SubmitResult.Invalid("Resposta inesperada do servidor.")
        }
    }

    /** Pedidos da conta, mais recentes primeiro. Backend sem a função (404): lista vazia. */
    suspend fun myRequests(): List<MyRequest> {
        val raw = try {
            client.rpc("my_requests", "{}")
        } catch (e: BackendException) {
            if (e.code == 404) return emptyList() else throw e
        }
        val arr = JSONArray(raw)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val seasons = o.optJSONArray("seasons")
            MyRequest(
                id = o.optLong("id"),
                kind = if (o.optString("kind") == "series") RequestKind.Series else RequestKind.Movie,
                title = o.str("title") ?: return@mapNotNull null,
                year = o.intOrNull("year"),
                posterUrl = o.str("poster_url"),
                seasons = (0 until (seasons?.length() ?: 0)).map { seasons!!.optInt(it) },
                status = o.str("status") ?: "open",
                rejectReason = o.str("reject_reason"),
                votes = o.optInt("votes", 1),
                ntvId = o.str("ntv_id"),
                requestedAtIso = o.str("requested_at")
            )
        }
    }
}

internal fun parseHits(json: String): List<TmdbHit> {
    val arr = JSONObject(json).optJSONArray("results") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        TmdbHit(
            kind = if (o.optString("kind") == "series") RequestKind.Series else RequestKind.Movie,
            tmdbId = o.optLong("tmdb_id").takeIf { it > 0 } ?: return@mapNotNull null,
            title = o.str("title") ?: return@mapNotNull null,
            originalTitle = o.str("original_title"),
            year = o.intOrNull("year"),
            posterUrl = o.str("poster_url"),
            overview = o.str("overview"),
            inCatalog = o.optBoolean("in_catalog"),
            ntvId = o.str("ntv_id")
        )
    }
}

private fun JSONObject.str(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

private fun JSONObject.intOrNull(key: String): Int? = if (!has(key) || isNull(key)) null else optInt(key)

/**
 * Mensagem do PostgREST (`"message":"..."`) dentro da exceção ("HTTP 400: {corpo cortado em 200}").
 * Por regex: o corpo pode vir cortado e não ser JSON válido.
 */
internal fun BackendException.serverMessage(): String? =
    Regex(""""message"\s*:\s*"([^"]*)"""").find(message.orEmpty())?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
