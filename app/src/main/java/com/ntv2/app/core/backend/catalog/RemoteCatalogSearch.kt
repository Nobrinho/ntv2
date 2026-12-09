package com.ntv2.app.core.backend.catalog

import com.ntv2.app.core.backend.SupabaseClient
import com.ntv2.app.core.catalog.NtvIds
import com.ntv2.app.core.telegram.media.CastMemberMeta
import com.ntv2.app.feature.media.data.index.CatalogKind
import com.ntv2.app.feature.media.data.index.CatalogSearch
import com.ntv2.app.feature.media.data.index.IndexEpisode
import com.ntv2.app.feature.media.data.index.IndexMovie
import com.ntv2.app.feature.media.data.index.IndexSeason
import com.ntv2.app.feature.media.data.index.IndexSeries
import com.ntv2.app.feature.media.data.index.catalogKey
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import com.ntv2.app.feature.media.data.index.directorText
import com.ntv2.app.feature.media.data.index.imdbRating
import com.ntv2.app.feature.media.data.index.rtScore
import java.util.concurrent.ConcurrentHashMap

/** Uma página do RPC search_catalog (séries ainda sem temporadas). */
data class RemoteCatalogPage(
    val movies: List<IndexMovie>,
    val series: List<IndexSeries>,
    val total: Int
)

/**
 * Busca no catálogo do backend (RPC search_catalog + series_episodes, ver CONTRATO.md), devolvendo os
 * mesmos modelos do índice local. O catálogo é o do canal do índice: [channelId] não vai ao servidor.
 */
class RemoteCatalogSearch(
    private val client: SupabaseClient,
    private val episodeConcurrency: Int = 4,
    private val now: () -> Long = System::currentTimeMillis
) : CatalogSearch {
    /**
     * Páginas de busca recentes (5 min, até [PAGE_CACHE_MAX] buscas): repetir a mesma busca, voltar
     * da tela de detalhes ou trocar de aba não chega ao servidor. Fica no app porque a CDN do Supabase
     * não guarda respostas de Edge Function (testado em 05/11/2026: sempre `CF-Cache-Status: DYNAMIC`).
     */
    private val pageCache = object : LinkedHashMap<String, Pair<Long, RemoteCatalogPage>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, RemoteCatalogPage>>?) =
            size > PAGE_CACHE_MAX
    }

    // Temporadas por série, com o mesmo prazo das páginas: sem prazo, episódio novo só aparecia depois
    // de reiniciar o app (a TV fica dias aberta).
    // Chave = IndexSeries.tmdbId (id do TMDB ou a chave local da série própria: não colidem).
    private val seasonsCache = ConcurrentHashMap<Long, Pair<Long, List<IndexSeason>>>()

    /** null = ainda não sabe; false = backend sem `series_episodes_many` (uma chamada por série). */
    @Volatile private var batchSupported: Boolean? = null

    /** O RPC filtra por um gênero e um ano e não tem filtro de ator; busca só por filtro fica local. */
    override fun supports(query: String, genres: Set<String>, years: Set<Int>, actor: String?): Boolean =
        query.isNotBlank() && genres.size <= 1 && years.size <= 1 && actor == null

    override suspend fun search(
        channelId: Long,
        query: String,
        genres: Set<String>,
        years: Set<Int>,
        actor: String?,
        kind: CatalogKind,
        limit: Int,
        attrs: com.ntv2.app.feature.media.data.index.AttrFilter
    ): Pair<List<IndexMovie>, List<IndexSeries>> {
        val page = searchPage(query, kind, genres.firstOrNull(), years.firstOrNull(), limit, 0)
        return page.movies to withSeasons(page.series)
    }

    suspend fun searchPage(
        query: String,
        kind: CatalogKind = CatalogKind.ALL,
        genre: String? = null,
        year: Int? = null,
        limit: Int = 30,
        offset: Int = 0
    ): RemoteCatalogPage {
        val body = JSONObject()
            .put("q", query.trim())
            .put("kind", kind.wire)
            .put("genre", genre ?: JSONObject.NULL)
            .put("year", year?.toString() ?: JSONObject.NULL)
            .put("lim", limit)
            .put("off", offset)
            .toString()
        synchronized(pageCache) {
            pageCache[body]?.let { (at, page) -> if (now() - at < PAGE_CACHE_TTL_MS) return page }
        }
        val page = parseSearchCatalog(client.rpc("search_catalog", body))
        synchronized(pageCache) { pageCache[body] = now() to page }
        return page
    }

    private fun cachedSeasons(key: Long): List<IndexSeason>? =
        seasonsCache[key]?.takeIf { now() - it.first < PAGE_CACHE_TTL_MS }?.second

    /** Temporadas de uma série do TMDB (`series_episodes`). */
    suspend fun seriesEpisodes(seriesTmdbId: Long): List<IndexSeason> {
        cachedSeasons(seriesTmdbId)?.let { return it }
        val body = JSONObject().put("series_tmdb_id", seriesTmdbId).toString()
        return parseSeriesEpisodes(client.rpc("series_episodes", body)).also { seasonsCache[seriesTmdbId] = now() to it }
    }

    /**
     * Temporadas de qualquer série: própria (sem TMDB) por `series_episodes_ntv`; do TMDB pelo
     * `series_episodes` de sempre.
     */
    suspend fun seriesEpisodes(series: IndexSeries): List<IndexSeason> {
        if (episodesRpcFor(series) == EpisodesRpc.BY_TMDB) return seriesEpisodes(series.tmdbId)
        cachedSeasons(series.tmdbId)?.let { return it }
        if (ntvRpcSupported == false) return emptyList()
        val body = JSONObject().put("series_ntv_id", series.seriesNtvId).toString()
        val seasons = try {
            parseSeriesEpisodes(client.rpc("series_episodes_ntv", body)).also { ntvRpcSupported = true }
        } catch (e: com.ntv2.app.core.backend.BackendException) {
            // Backend sem a RPC (migration 20261114000100 não aplicada): a série fica sem episódios, como antes.
            if (e.code == 404) { ntvRpcSupported = false; return emptyList() }
            throw e
        }
        seasonsCache[series.tmdbId] = now() to seasons
        return seasons
    }

    /** null = ainda não sabe; false = backend sem `series_episodes_ntv`. */
    @Volatile private var ntvRpcSupported: Boolean? = null

    /**
     * Temporadas de todas as séries da página numa chamada (`series_episodes_many`). Antes era uma
     * chamada por série: 30 séries = 31 requisições por busca, dentro do prazo de 3 s.
     */
    private suspend fun fetchSeasonsBatch(ids: List<Long>): Boolean {
        if (batchSupported == false) return false
        val body = JSONObject().put("series_tmdb_ids", JSONArray(ids)).toString()
        val json = try {
            JSONObject(client.rpc("series_episodes_many", body))
        } catch (e: com.ntv2.app.core.backend.BackendException) {
            // Backend sem a RPC (migration 20261117000100 ainda não aplicada): PostgREST responde 404.
            if (e.code == 404) { batchSupported = false; return false }
            throw e
        }
        batchSupported = true
        val at = now()
        ids.forEach { id ->
            val seasons = json.optJSONArray(id.toString())?.let { parseSeriesEpisodes(it.toString()) }.orEmpty()
            seasonsCache[id] = at to seasons
        }
        return true
    }

    private suspend fun withSeasons(series: List<IndexSeries>): List<IndexSeries> {
        if (series.isEmpty()) return series
        // Só séries do TMDB entram no lote; as próprias vão uma a uma por series_episodes_ntv (poucas).
        val missing = series.filter { episodesRpcFor(it) == EpisodesRpc.BY_TMDB }
            .map { it.tmdbId }.filter { cachedSeasons(it) == null }.distinct()
        if (missing.isEmpty() || fetchSeasonsBatch(missing.take(BATCH_MAX))) {
            return series.map { s -> s.copy(seasons = cachedSeasons(s.tmdbId) ?: seriesEpisodes(s)) }
        }
        val permits = Semaphore(episodeConcurrency)
        return coroutineScope {
            series.map { s ->
                async { permits.withPermit { s.copy(seasons = seriesEpisodes(s)) } }
            }.awaitAll()
        }
    }

    private companion object {
        const val PAGE_CACHE_TTL_MS = 5L * 60L * 1000L
        const val PAGE_CACHE_MAX = 50
        const val BATCH_MAX = 100
    }
}

/** Qual RPC traz os episódios da série. */
internal enum class EpisodesRpc { BY_TMDB, BY_NTV_ID }

/** Série do TMDB → `series_episodes`/`series_episodes_many`; própria (sem TMDB) → `series_episodes_ntv`. */
internal fun episodesRpcFor(series: IndexSeries): EpisodesRpc =
    if (series.isOwn || series.ntvId?.let(NtvIds::ownSlug) != null) EpisodesRpc.BY_NTV_ID else EpisodesRpc.BY_TMDB

/** Saída do search_catalog: `{ movies: [...], series: [...], total }`. */
internal fun parseSearchCatalog(json: String): RemoteCatalogPage {
    val root = JSONObject(json)
    val movies = root.optJSONArray("movies").objects().map(::parseCatalogMovie)
    val series = root.optJSONArray("series").objects().map(::parseCatalogSeries)
    return RemoteCatalogPage(movies, series, root.optInt("total", movies.size + series.size))
}

/** Saída do series_episodes: `[{ number, episodes: [...] }]`. */
internal fun parseSeriesEpisodes(json: String): List<IndexSeason> =
    JSONArray(json).objects().map { o ->
        val number = o.optInt("number", 0)
        IndexSeason(
            number = number,
            episodes = o.optJSONArray("episodes").objects()
                .map { parseCatalogEpisode(it, number) }
                .sortedBy { it.episodeNumber }
        )
    }.sortedBy { it.number }

private fun parseCatalogMovie(o: JSONObject) = IndexMovie(
    // Filme próprio vem com tmdb_id null: a chave sai do ntv_id (m_nbr_<slug>), sem colidir com outros.
    tmdbId = catalogKey(o),
    ntvId = o.text("ntv_id"),
    title = o.text("title") ?: "Filme",
    originalTitle = o.text("original_title"),
    year = o.text("year"),
    posterUrl = o.text("poster_url"),
    backdropUrl = o.text("backdrop_url"),
    logoUrl = o.image("logo_url"),
    overview = o.text("overview"),
    genres = o.strings("genres"),
    cast = o.optJSONArray("cast").objects().mapNotNull { c ->
        val name = c.text("name") ?: return@mapNotNull null
        CastMemberMeta(name = name, photoUrl = c.text("profile_url") ?: c.text("photo_url"))
    },
    videoMessageId = o.optLong("video_message_id", 0L),
    trailerUrl = o.text("trailer_url"),
    director = o.directorText(),
    imdbRating = o.imdbRating(),
    rtScore = o.rtScore()
)

private fun parseCatalogSeries(o: JSONObject) = IndexSeries(
    tmdbId = catalogKey(o),
    ntvId = o.text("ntv_id"),
    title = o.text("title") ?: "Série",
    originalTitle = o.text("original_title"),
    posterUrl = o.text("poster_url"),
    backdropUrl = o.text("backdrop_url"),
    logoUrl = o.image("logo_url"),
    overview = o.text("overview"),
    genres = o.strings("genres"),
    seasons = emptyList(),
    trailerUrl = o.text("trailer_url"),
    director = o.directorText(),
    imdbRating = o.imdbRating(),
    rtScore = o.rtScore(),
    seasonInfo = com.ntv2.app.feature.media.data.index.parseSeasonInfo(o.optJSONObject("seasons"))
)

private fun parseCatalogEpisode(o: JSONObject, seasonNumber: Int) = IndexEpisode(
    episodeTmdbId = o.optLong("episode_tmdb_id", 0L).takeIf { it != 0L },
    seasonNumber = o.optInt("season_number", seasonNumber),
    episodeNumber = o.optInt("episode_number", 0),
    title = o.text("title"),
    overview = o.text("overview"),
    airDate = o.text("air_date"),
    durationMin = o.optInt("duration_min", 0).takeIf { it != 0 },
    posterUrl = o.text("poster_url"),
    backdropUrl = o.text("backdrop_url"),
    logoUrl = o.image("logo_url"),
    quality = o.text("quality"),
    audio = o.text("audio"),
    videoMessageId = o.optLong("video_message_id", 0L)
)

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONObject.strings(key: String): List<String> {
    val arr = optJSONArray(key) ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i -> arr.optString(i).trim().takeIf { it.isNotEmpty() && !arr.isNull(i) } }
}

/** Texto ausente, vazio ou JSON null vira null (optString devolveria "null"). */
private fun JSONObject.text(key: String): String? =
    if (isNull(key)) null else optString(key).trim().ifBlank { null }

/** Como no índice: aceita URL completa ou caminho TMDB ("/abc.png"). */
private fun JSONObject.image(key: String): String? =
    text(key)?.let { if (it.startsWith("/")) TMDB_LOGO + it else it }

private const val TMDB_LOGO = "https://image.tmdb.org/t/p/w500"
