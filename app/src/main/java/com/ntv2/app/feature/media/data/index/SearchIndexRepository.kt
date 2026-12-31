package com.ntv2.app.feature.media.data.index

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.ntv2.app.core.telegram.media.CastMemberMeta
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.Normalizer

/**
 * Chave `Long` de filme/série vinda do backend ou do índice: `tmdb_id` (> 0) ou, para conteúdo próprio
 * sem TMDB, a chave do `ntv_id`/`id_proprio` ([com.ntv2.app.core.catalog.NtvIds.ownKey]). 0 = sem id.
 */
internal fun catalogKey(o: JSONObject): Long {
    o.optLong("tmdb_id", 0L).takeIf { it > 0L }?.let { return it }
    val ntv = if (o.isNull("ntv_id")) null else o.optString("ntv_id").trim().ifBlank { null }
    ntv?.let(com.ntv2.app.core.catalog.NtvIds::keyOf)?.let { return it }
    val slug = if (o.isNull("id_proprio")) null else o.optString("id_proprio").trim().ifBlank { null }
    return slug?.let(com.ntv2.app.core.catalog.NtvIds::ownKey) ?: 0L
}

/** Um filme do índice hospedado (schema v1). */
data class IndexMovie(
    val tmdbId: Long,
    val title: String,
    val originalTitle: String?,
    val year: String?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val logoUrl: String?,
    val overview: String?,
    val genres: List<String>,
    val cast: List<CastMemberMeta>,
    val videoMessageId: Long,
    /** Link do trailer (YouTube) do filme. */
    val trailerUrl: String? = null,
    /** Diretor(es) do filme ("A, B"), se o índice trouxer. */
    val director: String? = null,
    /** Nota do IMDb (0-10) e Tomatômetro do Rotten Tomatoes (0-100), vindas do OMDb no backend. */
    val imdbRating: Double? = null,
    val rtScore: Int? = null,
    /** `ntv_id` do catálogo (`m_603`, `m_nbr_<slug>`); null no índice antigo. */
    val ntvId: String? = null,
    /** Capa horizontal oficial (fanart.tv), para os cards 16:9; null = backdrop + logo. */
    val thumbUrl: String? = null,
    /** Duração em minutos (`extra.runtime_min`), para o filtro de duração mínima sem o Telegram. */
    val runtimeMin: Int? = null,
    /** Classificação no padrão do app ("Livre", "12"...), `extra.certification`, para o perfil Kids. */
    val certification: String? = null
) {
    /** Filme próprio (NBR Studio): [tmdbId] é a chave local, não um id do TMDB. */
    val isOwn: Boolean get() = com.ntv2.app.core.catalog.NtvIds.isOwnKey(tmdbId)
    /** Diretores normalizados (filtro por diretor). */
    val directorKeys: Set<String> by lazy { directorKeysOf(director) }
    val searchKey: String = normalizeForIndex(listOfNotNull(title, originalTitle).joinToString(" "))
    val searchWords: Set<String> by lazy { wordsOf(searchKey) }
    /** Gêneros já normalizados (o filtro não renormaliza a cada busca). */
    val genreKeys: Set<String> by lazy { genres.mapTo(HashSet()) { normalizeForIndex(it).trim() } }
}

/** Um episódio do índice (schema v2). Unidade reproduzível: resolve o vídeo por [videoMessageId]. */
data class IndexEpisode(
    val episodeTmdbId: Long?,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String?,
    val overview: String?,
    val airDate: String?,
    val durationMin: Int?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val logoUrl: String?,
    val quality: String?,
    val audio: String?,
    val videoMessageId: Long,
    /** Abertura/resumo para o botão "Pular" do player (`skip` do NBR Studio). */
    val skip: List<com.ntv2.app.feature.media.domain.SkipSegment> = emptyList()
) {
    /** Código canônico "S01E02" (dois dígitos). */
    val code: String = "S%02dE%02d".format(seasonNumber, episodeNumber)

    companion object {
        /**
         * Episódio de qualquer fonte (index.json, catálogo local, `series_episodes`). Único parser: com três,
         * um esquecia o `skip` e apagava os tempos registrados pelos outros (SkipTimes é por mediaId).
         */
        fun fromJson(o: JSONObject, seasonNumber: Int = 0): IndexEpisode {
            val mids = o.optJSONArray("message_ids")
            val videoMsg = o.optLong("video_message_id", 0L).takeIf { it != 0L }
                ?: (mids?.let { if (it.length() > 0) it.optLong(it.length() - 1) else 0L } ?: 0L)
            return IndexEpisode(
                episodeTmdbId = o.optLong("episode_tmdb_id", 0L).takeIf { it != 0L },
                seasonNumber = o.optInt("season_number", seasonNumber),
                episodeNumber = o.optInt("episode_number", o.optInt("number", 0)),
                title = o.cleanString("title"),
                overview = o.cleanString("overview"),
                airDate = o.cleanString("air_date"),
                durationMin = (o.optInt("duration_min", 0).takeIf { it != 0 } ?: o.optInt("runtime", o.optInt("duration", 0))).takeIf { it != 0 },
                posterUrl = o.cleanString("poster_url"),
                backdropUrl = o.cleanString("backdrop_url"),
                logoUrl = o.tmdbImage("logo_url", TMDB_LOGO),
                quality = o.cleanString("quality"),
                audio = o.cleanString("audio"),
                videoMessageId = videoMsg,
                skip = com.ntv2.app.feature.media.domain.parseSkipSegments(
                    o.optJSONObject("skip") ?: o.optJSONObject("extra")?.optJSONObject("skip")
                )
            )
        }
    }
}

/** Uma temporada: número + episódios em ordem. */
data class IndexSeason(val number: Int, val episodes: List<IndexEpisode>)

/** Título e capa próprios de uma temporada (`catalog_series.seasons`); null = os da série. */
data class SeasonInfo(val title: String?, val posterUrl: String?)

/** `{"2": {"title", "poster_url"}}` → por número da temporada. Ausente ou fora do formato = vazio. */
internal fun parseSeasonInfo(o: JSONObject?): Map<Int, SeasonInfo> {
    if (o == null) return emptyMap()
    val out = HashMap<Int, SeasonInfo>()
    for (key in o.keys()) {
        val n = key.toIntOrNull() ?: continue
        val s = o.optJSONObject(key) ?: continue
        val info = SeasonInfo(s.cleanString("title"), s.cleanString("poster_url"))
        if (info.title != null || info.posterUrl != null) out[n] = info
    }
    return out
}

/** Uma série do índice (schema v2), agrupando temporadas/episódios. */
data class IndexSeries(
    val tmdbId: Long,
    val title: String,
    val originalTitle: String?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val logoUrl: String?,
    val overview: String?,
    val genres: List<String>,
    val seasons: List<IndexSeason>,
    /** Link do trailer (YouTube) da série; os episódios usam este. */
    val trailerUrl: String? = null,
    /** Criador(es)/diretor(es) da série, se o índice trouxer. */
    val director: String? = null,
    val imdbRating: Double? = null,
    val rtScore: Int? = null,
    /** `ntv_id` do catálogo (`s_1399`, `s_nbr_<slug>`); null no índice antigo (= `s_<tmdbId>`). */
    val ntvId: String? = null,
    /** Capa horizontal oficial (fanart.tv `tvthumb`); null = backdrop + logo. */
    val thumbUrl: String? = null,
    /** Classificação da série no padrão do app (`extra.certification`). */
    val certification: String? = null,
    /** Título e capa por temporada (`seasons` do catálogo); temporada ausente = os da série. */
    val seasonInfo: Map<Int, SeasonInfo> = emptyMap()
) {
    /** Série própria (NBR Studio, sem TMDB): [tmdbId] é a chave local de [NtvIds.ownKey]. */
    val isOwn: Boolean get() = com.ntv2.app.core.catalog.NtvIds.isOwnKey(tmdbId)
    /** `ntv_id` para o backend (`series_episodes_ntv`). */
    val seriesNtvId: String get() = ntvId ?: com.ntv2.app.core.catalog.NtvIds.series(tmdbId)
    val directorKeys: Set<String> by lazy { directorKeysOf(director) }
    /** Ano da série = ano do 1º episódio (menor temporada/episódio) que traz data de exibição. */
    val year: Int? = seasons.asSequence().flatMap { it.episodes.asSequence() }
        .firstNotNullOfOrNull { e -> e.airDate?.take(4)?.toIntOrNull() }

    /** Chave de busca: título da série + títulos dos episódios + códigos SxxExx. */
    val searchKey: String = normalizeForIndex(
        buildString {
            append(title)
            originalTitle?.let { append(' ').append(it) }
            seasons.forEach { s ->
                s.episodes.forEach { e ->
                    append(' ').append(e.code)
                    e.title?.let { append(' ').append(it) }
                }
            }
        }
    )
    val searchWords: Set<String> by lazy { wordsOf(searchKey) }
    val genreKeys: Set<String> by lazy { genres.mapTo(HashSet()) { normalizeForIndex(it).trim() } }
}

/** Conteúdo do índice carregado (canal, filmes, séries, data de geração em ms). */
class IndexSnapshot(
    val channelId: Long,
    val movies: List<IndexMovie>,
    val series: List<IndexSeries>,
    val generatedAtMillis: Long?
)

private data class LoadedIndex(
    val channelId: Long,
    val movies: List<IndexMovie>,
    val series: List<IndexSeries> = emptyList(),
    /** Quando o bot gerou o índice ("generated_at"), em ms; null se o JSON não trouxer. */
    val generatedAtMillis: Long? = null,
    /** false = montado do catálogo local (não serve para a primeira carga do próprio catálogo). */
    val fromNetwork: Boolean = true
) {
    /** Nomes do elenco normalizados de cada filme (paralelo a [movies]); montado 1x, sob demanda. */
    val movieActorKeys: List<Set<String>> by lazy {
        movies.map { m -> m.cast.map { normalizeForIndex(it.name).trim() }.toSet() }
    }

    /** Filme pelo message_id do vídeo (Bot API), montado 1x: evita varrer o catálogo a cada consulta. */
    val movieByVideoMessage: Map<Long, IndexMovie> by lazy { movies.associateBy { it.videoMessageId } }

    /** Logo por tmdb_id (filmes e séries), montado 1x: a grade vem do TDLib e resolve o logo por aqui. */
    val logoByTmdb: Map<Long, String> by lazy {
        buildMap {
            movies.forEach { m -> m.logoUrl?.let { put(m.tmdbId, it) } }
            series.forEach { sr -> sr.logoUrl?.let { put(sr.tmdbId, it) } }
        }
    }
}

/** Situação do índice para a tela de Configurações. */
data class SearchIndexStatus(
    /** Quando o bot gerou o índice que está em uso (ms); null se desconhecido. */
    val generatedAtMillis: Long? = null,
    /** Quando este aparelho baixou o índice em uso (ms); 0 = ainda não baixou. */
    val downloadedAtMillis: Long = 0L,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val refreshing: Boolean = false,
    /** Última atualização manual falhou (mantém o índice anterior). */
    val failed: Boolean = false,
    /** Quantas vezes a pessoa pediu para atualizar nesta execução (Atualizar ou Configurações) e a tentativa terminou. */
    val userRefreshes: Int = 0
)

/**
 * Baixa (1x por sessão) o índice de filmes publicado pelo bot (bucket privado `catalog`) e permite busca
 * local instantânea por título, sem round-trip no TDLib. Cobre apenas o canal do índice.
 */
class SearchIndexRepository(
    /**
     * Índice no bucket `catalog` do backend: pedido já com o token da sessão, ou null sem sessão.
     * Só membro do canal recebe; sem sessão ou recusado, não há índice (busca fica vazia).
     */
    private val privateIndex: suspend () -> Request? = { null },
    /** Cliente único do app (AppContainer.httpClient): CAs embutidas, IPv4 e pool compartilhado. */
    private val client: OkHttpClient,
    // Revalida após esse tempo; enquanto isso usa o cache em memória.
    private val ttlMillis: Long = 6 * 60 * 60 * 1000L,
    /**
     * Catálogo local (flag `remote_catalog`): quando devolve algo, a busca usa essa cópia e não baixa o
     * `index.json`. Null (flag desligada ou catálogo ainda vazio) = baixa o arquivo, como antes.
     */
    private val localIndex: suspend () -> IndexSnapshot? = { null },
    /** Botão "atualizar" com o catálogo local: pede a diferença ao backend antes de reler a cópia. */
    private val refreshLocal: suspend () -> Unit = {},
    /** Rede/disco (download do índice). Injetável para os testes não dependerem de threads reais. */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Contas sobre o índice (busca, filtros, listagens). */
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val mutex = Mutex()
    @Volatile private var cached: LoadedIndex? = null
    @Volatile private var loadedAt = 0L
    // A cópia em memória veio do index.json (true) ou do catálogo local (false)?
    @Volatile private var cachedFromNetwork = false
    // Falha recente sem cópia em memória: evita refazer o download (e segurar o mutex) a cada busca.
    @Volatile private var lastFailureAt = 0L

    private val _status = MutableStateFlow(SearchIndexStatus())
    /** Data do índice em uso e se há download manual em andamento. */
    val status: StateFlow<SearchIndexStatus> = _status.asStateFlow()

    private suspend fun ensureLoaded(): LoadedIndex? {
        val now = System.currentTimeMillis()
        cached?.let { if (now - loadedAt < ttlMillis) return it }
        // Falha recente: não tenta a rede de novo (segurando o mutex) a cada busca; serve a cópia antiga
        // se houver. Antes isso só valia sem cópia, e sem rede cada tecla esperava o timeout.
        if (now - lastFailureAt < FAILURE_BACKOFF_MS) return cached
        return mutex.withLock {
            val fresh = cached
            if (fresh != null && System.currentTimeMillis() - loadedAt < ttlMillis) return fresh
            if (System.currentTimeMillis() - lastFailureAt < FAILURE_BACKOFF_MS) return fresh
            val loaded = loadLocal() ?: runCatching { fetch() }.getOrNull()
            if (loaded != null) store(loaded) else lastFailureAt = System.currentTimeMillis()
            loaded ?: cached // se falhar o fetch, mantém o que tiver
        }
    }

    private suspend fun loadLocal(): LoadedIndex? =
        runCatching { localIndex() }.getOrNull()
            ?.takeIf { it.movies.isNotEmpty() || it.series.isNotEmpty() }
            ?.let { LoadedIndex(it.channelId, it.movies, it.series, it.generatedAtMillis, fromNetwork = false) }

    /**
     * O catálogo local mudou (o sync aplicou diferença): a próxima consulta relê a cópia. Até lá a
     * busca continua respondendo com a cópia atual.
     */
    fun invalidate() {
        loadedAt = 0L
        _catalogChanged.tryEmit(Unit)
    }

    private val _catalogChanged = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    /** O sync de fundo trouxe mudanças: a grade pode refazer cards que ficaram sem capa. */
    val catalogChanged: kotlinx.coroutines.flow.SharedFlow<Unit> = _catalogChanged

    /**
     * Baixa o índice agora, ignorando o cache de [ttlMillis] (botão em Configurações). Se falhar,
     * mantém o índice anterior. Retorna true se baixou. [byUser] = pedido da pessoa, não do app.
     */
    suspend fun refresh(byUser: Boolean = false): Boolean {
        _status.update { it.copy(refreshing = true, failed = false) }
        var ok = false
        try {
            // O refreshLocal também lê o índice: sem zerar, caía no intervalo da falha anterior.
            lastFailureAt = 0L
            runCatching { refreshLocal() }
            mutex.withLock {
                val loaded = loadLocal() ?: runCatching { fetch(forceNetwork = true) }.getOrNull()
                if (loaded != null) {
                    store(loaded)
                    lastFailureAt = 0L
                    ok = true
                }
            }
        } finally {
            _status.update {
                it.copy(refreshing = false, failed = !ok, userRefreshes = it.userRefreshes + if (byUser) 1 else 0)
            }
        }
        return ok
    }

    /**
     * Primeiro login: a Biblioteca abre antes do vínculo com o Telegram e o índice é recusado. Chamado
     * depois do vínculo, baixa se ainda faltar, tentando de novo após cada espera de [retryDelaysMs].
     */
    suspend fun loadIfMissing(retryDelaysMs: List<Long> = listOf(15_000L, 60_000L)): Boolean {
        if (cached != null || refresh()) return true
        for (wait in retryDelaysMs) {
            kotlinx.coroutines.delay(wait)
            if (cached != null || refresh()) return true
        }
        return false
    }

    private fun store(loaded: LoadedIndex) {
        cached = loaded
        cachedFromNetwork = loaded.fromNetwork
        loadedAt = System.currentTimeMillis()
        _status.update {
            it.copy(
                generatedAtMillis = loaded.generatedAtMillis,
                downloadedAtMillis = loadedAt,
                movieCount = loaded.movies.size,
                seriesCount = loaded.series.size
            )
        }
    }

    private suspend fun fetch(forceNetwork: Boolean = false): LoadedIndex? = withContext(ioDispatcher) {
        try {
            val req = privateIndex() ?: return@withContext null
            download(if (forceNetwork) req.newBuilder().cacheControl(CacheControl.FORCE_NETWORK).build() else req)
        } catch (e: Exception) {
            // Quem chama trata como "sem índice": sem este log não dava para saber o motivo num aparelho.
            com.ntv2.app.core.backend.backendWarn("NtvCatalog", "falha ao baixar o índice: $e")
            throw e
        }
    }

    private fun download(req: Request): LoadedIndex? = client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) {
            com.ntv2.app.core.backend.backendWarn("NtvCatalog", "índice recusado: HTTP ${resp.code}")
            return null
        }
        val body = resp.body ?: return null
        // Lê em streaming: nunca existe a String inteira do arquivo (pico de memória ~3x o tamanho).
        android.util.JsonReader(body.charStream()).use { parse(it) }
    }

    /** Percorre o JSON raiz item a item: só um filme/série fica como JSONObject por vez. */
    private fun parse(reader: android.util.JsonReader): LoadedIndex {
        var channelId = 0L
        var generatedAt: Long? = null
        val movies = ArrayList<IndexMovie>()
        val series = ArrayList<IndexSeries>()
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "channel" -> channelId = readValue(reader).toString().toLongOrNull() ?: 0L
                "generated_at" -> generatedAt = parseGeneratedAt(readValue(reader).toString())
                "movies" -> forEachObject(reader) { parseMovie(it)?.let(movies::add) }
                "series" -> forEachObject(reader) { series += parseOneSeries(it) }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return LoadedIndex(channelId, movies, series, generatedAt)
    }

    private inline fun forEachObject(reader: android.util.JsonReader, block: (JSONObject) -> Unit) {
        if (reader.peek() != android.util.JsonToken.BEGIN_ARRAY) { reader.skipValue(); return }
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() == android.util.JsonToken.BEGIN_OBJECT) block(readValue(reader) as JSONObject)
            else reader.skipValue()
        }
        reader.endArray()
    }

    /** Lê o valor atual do [reader] como JSONObject/JSONArray/String/número/boolean/JSONObject.NULL. */
    private fun readValue(reader: android.util.JsonReader): Any = when (reader.peek()) {
        android.util.JsonToken.BEGIN_OBJECT -> JSONObject().also { o ->
            reader.beginObject()
            while (reader.hasNext()) o.put(reader.nextName(), readValue(reader))
            reader.endObject()
        }
        android.util.JsonToken.BEGIN_ARRAY -> org.json.JSONArray().also { arr ->
            reader.beginArray()
            while (reader.hasNext()) arr.put(readValue(reader))
            reader.endArray()
        }
        android.util.JsonToken.STRING -> reader.nextString()
        android.util.JsonToken.NUMBER -> reader.nextString().let { it.toLongOrNull() ?: it.toDoubleOrNull() ?: it }
        android.util.JsonToken.BOOLEAN -> reader.nextBoolean()
        else -> { reader.skipValue(); JSONObject.NULL }
    }

    internal fun parseMovie(o: JSONObject): IndexMovie? {
        val mids = o.optJSONArray("message_ids")
        val videoMsg = o.optLong("video_message_id", 0L).takeIf { it != 0L }
            ?: (mids?.let { if (it.length() > 0) it.optLong(it.length() - 1) else 0L } ?: 0L)
        val genresArr = o.optJSONArray("genres")
        val genres = if (genresArr != null) (0 until genresArr.length()).map { genresArr.optString(it) } else emptyList()
        val castArr = o.optJSONArray("cast")
        val cast = if (castArr != null) (0 until castArr.length()).mapNotNull { ci ->
            val co = castArr.optJSONObject(ci) ?: return@mapNotNull null
            val nome = co.optString("name").ifBlank { null } ?: return@mapNotNull null
            CastMemberMeta(name = nome, photoUrl = co.optString("photo_url").ifBlank { null })
        } else emptyList()
        return IndexMovie(
            tmdbId = catalogKey(o),
            ntvId = o.cleanString("ntv_id"),
            title = o.optString("title").ifBlank { "Filme" },
            originalTitle = o.optString("original_title").ifBlank { null },
            year = o.optString("year").ifBlank { null },
            posterUrl = o.optString("poster_url").ifBlank { null },
            backdropUrl = o.optString("backdrop_url").ifBlank { null },
            logoUrl = o.tmdbImage("logo_url", TMDB_LOGO),
            overview = o.optString("overview").ifBlank { null },
            genres = genres,
            cast = cast,
            videoMessageId = videoMsg,
            trailerUrl = o.cleanString("trailer_url"),
            director = o.directorText(),
            imdbRating = o.imdbRating(),
            rtScore = o.rtScore(),
            thumbUrl = o.cleanString("thumb_url"),
            runtimeMin = o.runtimeMin(),
            certification = o.certification()
        )
    }

    internal fun parseOneSeries(o: JSONObject): IndexSeries {
        val genresArr = o.optJSONArray("genres")
        val genres = if (genresArr != null) (0 until genresArr.length()).map { genresArr.optString(it) } else emptyList()
        return IndexSeries(
            tmdbId = catalogKey(o),
            ntvId = o.cleanString("ntv_id"),
            title = o.optString("title").ifBlank { "Série" },
            originalTitle = o.optString("original_title").ifBlank { null },
            posterUrl = o.optString("poster_url").ifBlank { null },
            backdropUrl = o.optString("backdrop_url").ifBlank { null },
            logoUrl = o.tmdbImage("logo_url", TMDB_LOGO),
            overview = o.cleanString("overview"),
            genres = genres,
            seasons = parseSeasons(o.optJSONArray("seasons")),
            trailerUrl = o.cleanString("trailer_url"),
            director = o.directorText(),
            imdbRating = o.imdbRating(),
            rtScore = o.rtScore(),
            thumbUrl = o.cleanString("thumb_url"),
            certification = o.certification()
        )
    }

    private fun parseSeasons(arr: org.json.JSONArray?): List<IndexSeason> {
        if (arr == null) return emptyList()
        val out = ArrayList<IndexSeason>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val number = o.optInt("number", o.optInt("season_number", 0))
            out += IndexSeason(
                number = number,
                episodes = parseEpisodes(o.optJSONArray("episodes"), number)
            )
        }
        return out.sortedBy { it.number }
    }

    private fun parseEpisodes(arr: org.json.JSONArray?, seasonNumber: Int): List<IndexEpisode> {
        if (arr == null) return emptyList()
        val out = ArrayList<IndexEpisode>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += IndexEpisode.fromJson(o, seasonNumber)
        }
        return out.sortedBy { it.episodeNumber }
    }

    /**
     * O `index.json` inteiro, para a primeira carga (ou o reset) do catálogo local. Usa a cópia em
     * memória da busca quando ela veio do arquivo; se veio do próprio catálogo, baixa o arquivo.
     * Null se não houver índice.
     */
    suspend fun snapshot(): IndexSnapshot? {
        val inMemory = ensureLoaded()
        // A primeira carga (ou o reset) do catálogo precisa do arquivo, não da própria cópia local.
        val idx = inMemory?.takeIf { it.fromNetwork } ?: mutex.withLock {
            cached?.takeIf { cachedFromNetwork } ?: runCatching { fetch() }.getOrNull()
        } ?: return null
        return IndexSnapshot(idx.channelId, idx.movies, idx.series, idx.generatedAtMillis)
    }

    /** True se o índice cobre esse canal (carrega se preciso). */
    suspend fun covers(channelId: Long): Boolean {
        val idx = ensureLoaded() ?: return false
        return idx.channelId == channelId && (idx.movies.isNotEmpty() || idx.series.isNotEmpty())
    }

    /** Filmes do canal, do post mais novo ao mais antigo (grade da biblioteca). Vazio se não cobrir o canal. */
    suspend fun allMovies(channelId: Long): List<IndexMovie> = withContext(computeDispatcher) {
        val idx = ensureLoaded() ?: return@withContext emptyList()
        if (idx.channelId != channelId) emptyList()
        else idx.movies.filter { it.videoMessageId > 0L }.sortedByDescending { it.videoMessageId }
    }

    /**
     * Séries do canal para a grade da biblioteca: a que recebeu o episódio postado mais recentemente primeiro
     * (mesmo critério de [allMovies]); sem episódio postado vão ao fim, na ordem do índice (alfabética).
     */
    suspend fun allSeries(channelId: Long): List<IndexSeries> = withContext(computeDispatcher) {
        val idx = ensureLoaded() ?: return@withContext emptyList()
        if (idx.channelId != channelId) emptyList()
        else idx.series.sortedByDescending { latestPostId(it) }
    }

    /** Busca local por séries: casa título da série, título de episódio ou código SxxExx. */
    suspend fun searchSeries(channelId: Long, query: String, limit: Int = 60): List<IndexSeries> = withContext(computeDispatcher) {
        val idx = ensureLoaded() ?: return@withContext emptyList()
        if (idx.channelId != channelId) return@withContext emptyList()
        val tokens = normalizeForIndex(query).split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return@withContext emptyList()
        // Ordena por relevância ANTES de cortar: o índice vem em ordem alfabética.
        fun hits(fuzzy: Boolean) = idx.series
            .filter { s -> matchesTokens(s.searchKey, s.searchWords, tokens, fuzzy) }
            .rankedForQuery(query, { it.title }, { null }, { it.year })
            .take(limit)
        hits(false).ifEmpty { hits(true) }
    }

    /**
     * Busca no índice combinando texto (opcional), gêneros (todos os marcados) e anos (qualquer um; série: ano do 1º episódio). Com texto
     * limita a 60 resultados (como a busca simples); só com filtro devolve todos.
     */
    suspend fun searchFiltered(
        channelId: Long,
        query: String,
        genres: Set<String>,
        years: Set<Int>,
        actor: String? = null,
        limit: Int = 60,
        attrs: AttrFilter = AttrFilter()
    ): Pair<List<IndexMovie>, List<IndexSeries>> = withContext(computeDispatcher) {
        val idx = ensureLoaded()?.takeIf { it.channelId == channelId } ?: return@withContext emptyList<IndexMovie>() to emptyList()
        val tokens = normalizeForIndex(query).split(' ').filter { it.isNotBlank() }
        val wanted = genres.map { normalizeForIndex(it).trim() }
        fun genreOk(keys: Set<String>): Boolean = wanted.isEmpty() || wanted.all { it in keys }
        val actorKey = actor?.let { normalizeForIndex(it).trim() }
        val actorKeys = if (actorKey != null) idx.movieActorKeys else emptyList()
        fun run(fuzzy: Boolean): Pair<List<IndexMovie>, List<IndexSeries>> {
            val movies = idx.movies.asSequence().withIndex()
                .filter { (i, _) -> actorKey == null || actorKey in actorKeys[i] }
                .map { it.value }
                .filter { m ->
                    matchesTokens(m.searchKey, m.searchWords, tokens, fuzzy) && genreOk(m.genreKeys) &&
                        (years.isEmpty() || m.year?.take(4)?.toIntOrNull() in years) &&
                        attrs.matches(m.directorKeys, m.imdbRating, m.rtScore)
                }.toList()
                .let { l -> if (tokens.isEmpty()) l else l.rankedForQuery(query, { it.title }, { it.originalTitle }, { it.year?.take(4)?.toIntOrNull() }).take(limit) }
            // Séries não trazem elenco no índice: com filtro de ator não entram.
            val series = (if (actorKey != null) emptySequence() else idx.series.asSequence())
                .filter { sr ->
                    matchesTokens(sr.searchKey, sr.searchWords, tokens, fuzzy) && genreOk(sr.genreKeys) &&
                        (years.isEmpty() || sr.year in years) &&
                        attrs.matches(sr.directorKeys, sr.imdbRating, sr.rtScore)
                }
                .toList()
                .let { l -> if (tokens.isEmpty()) l else l.rankedForQuery(query, { it.title }, { null }, { it.year }).take(limit) }
            return movies to series
        }
        val exact = run(fuzzy = false)
        // Nada casou exato: tenta de novo tolerando erro de digitação (ex.: "eletric" → "electric").
        if (tokens.isEmpty() || exact.first.isNotEmpty() || exact.second.isNotEmpty()) exact else run(fuzzy = true)
    }

    /** O índice do canal traz nota do IMDb / do Rotten Tomatoes em algum item? */
    suspend fun ratingsAvailable(channelId: Long): Pair<Boolean, Boolean> = withContext(computeDispatcher) {
        val idx = ensureLoaded()?.takeIf { it.channelId == channelId } ?: return@withContext false to false
        (idx.movies.any { it.imdbRating != null } || idx.series.any { it.imdbRating != null }) to
            (idx.movies.any { it.rtScore != null } || idx.series.any { it.rtScore != null })
    }

    /** Quantos filmes do canal têm [actor] no elenco. */
    suspend fun countByActor(channelId: Long, actor: String): Int = withContext(computeDispatcher) {
        val idx = ensureLoaded()?.takeIf { it.channelId == channelId } ?: return@withContext 0
        val key = normalizeForIndex(actor).trim()
        idx.movieActorKeys.count { key in it }
    }

    /** Gêneros (A-Z) e anos (mais recente primeiro) existentes no índice do canal, para o filtro. */
    suspend fun filterOptions(channelId: Long): Pair<List<String>, List<Int>> = withContext(computeDispatcher) {
        val idx = ensureLoaded()?.takeIf { it.channelId == channelId } ?: return@withContext emptyList<String>() to emptyList()
        val genres = LinkedHashMap<String, String>()
        (idx.movies.flatMap { it.genres } + idx.series.flatMap { it.genres }).forEach { g ->
            val label = g.trim()
            if (label.isNotEmpty()) genres.putIfAbsent(normalizeForIndex(label).trim(), label)
        }
        val years = (idx.movies.mapNotNull { it.year?.take(4)?.toIntOrNull() } + idx.series.mapNotNull { it.year })
            .toSortedSet(compareByDescending { it })
        genres.values.sortedBy { normalizeForIndex(it) } to years.toList()
    }

    /** Filme do índice pelo id da mensagem do vídeo (metadados dos Detalhes de itens fora da grade). */
    /**
     * Filme do catálogo com o mesmo título (normalizado), em qualquer canal: para completar os Detalhes
     * de um item de outro canal (ex.: o backup), que posta os mesmos títulos com outra numeração.
     */
    suspend fun movieByTitle(title: String): IndexMovie? = withContext(computeDispatcher) {
        val idx = ensureLoaded() ?: return@withContext null
        val key = normalizeForIndex(title).trim()
        if (key.isEmpty()) return@withContext null
        idx.movies.firstOrNull { normalizeForIndex(it.title).trim() == key }
            ?: idx.movies.firstOrNull { it.originalTitle != null && normalizeForIndex(it.originalTitle).trim() == key }
    }

    suspend fun movieByMessage(channelId: Long, messageId: Long): IndexMovie? {
        val idx = ensureLoaded() ?: return null
        if (idx.channelId != channelId) return null
        // Aceita o id do Bot API (como no índice) ou o do TDLib (deslocado 20 bits, usado nos mediaId).
        val byId = idx.movieByVideoMessage
        return byId[messageId] ?: if (messageId > 0xFFFFF && (messageId and 0xFFFFF) == 0L) byId[messageId shr 20] else null
    }

    /**
     * Logo do título para um item que NÃO veio do índice (a grade e a busca do TDLib vêm das legendas
     * do canal, que não trazem o logo). Tenta pelo message_id do vídeo e, se não achar, pelo tmdb_id
     * — que também cobre episódio, cujo logo é o da série.
     *
     * Não baixa o índice: usa só o que já está em memória (o índice é pré-carregado no início da
     * sessão). Sem índice em memória devolve null e a tela mostra o título em texto.
     */
    /** O índice do canal já está em memória? (sem baixar nada) */
    fun loadedFor(channelId: Long): Boolean = cached?.channelId == channelId

    fun logoFor(channelId: Long, messageId: Long?, tmdbId: Long?): String? {
        val idx = cached?.takeIf { it.channelId == channelId } ?: return null
        if (messageId != null) {
            val byId = idx.movieByVideoMessage
            val filme = byId[messageId]
                ?: if (messageId > 0xFFFFF && (messageId and 0xFFFFF) == 0L) byId[messageId shr 20] else null
            filme?.logoUrl?.let { return it }
        }
        return tmdbId?.let { idx.logoByTmdb[it] }
    }

    /** Trailer do filme pelo message_id do vídeo (mesma resolução de [logoFor]). Item do TDLib
     *  com legenda v3 não traz trailer: sem o catálogo remoto, só o índice tem o link. */
    fun movieTrailerFor(channelId: Long, messageId: Long?): String? {
        val idx = cached?.takeIf { it.channelId == channelId } ?: return null
        if (messageId == null) return null
        val byId = idx.movieByVideoMessage
        val filme = byId[messageId]
            ?: if (messageId > 0xFFFFF && (messageId and 0xFFFFF) == 0L) byId[messageId shr 20] else null
        return filme?.trailerUrl
    }

    /** Busca local por título/título original (sem acento/caixa). Vazio se não cobrir o canal. */
    suspend fun search(channelId: Long, query: String, limit: Int = 60): List<IndexMovie> = withContext(computeDispatcher) {
        val idx = ensureLoaded() ?: return@withContext emptyList()
        if (idx.channelId != channelId) return@withContext emptyList()
        val tokens = normalizeForIndex(query).split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return@withContext emptyList()
        fun hits(fuzzy: Boolean) = idx.movies
            .filter { m -> matchesTokens(m.searchKey, m.searchWords, tokens, fuzzy) }
            .rankedForQuery(query, { it.title }, { it.originalTitle }, { it.year?.take(4)?.toIntOrNull() })
            .take(limit)
        hits(false).ifEmpty { hits(true) }
    }
}

private const val FAILURE_BACKOFF_MS = 60_000L

/** "generated_at" do índice (ISO-8601 com fuso, ex.: 2026-09-29T05:00:21+00:00) em ms; null se inválido. */
/** Maior id de mensagem entre os episódios postados da série (0 se nenhum): "postagem mais recente". */
internal fun latestPostId(series: IndexSeries): Long =
    series.seasons.maxOfOrNull { s -> s.episodes.maxOfOrNull { it.videoMessageId } ?: 0L } ?: 0L

internal fun parseGeneratedAt(raw: String?): Long? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: return null
    return runCatching { java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli() }
        .recoverCatching { java.time.Instant.parse(value).toEpochMilli() }
        .getOrNull()
}

/** Base das imagens de logo quando o índice manda só o caminho TMDB ("/abc.png"). */
private const val TMDB_LOGO = "https://image.tmdb.org/t/p/w500"

/**
 * Imagem do índice: aceita URL completa ou caminho TMDB ("/abc.png"), prefixando [base] nesse caso.
 * Repetir o host em 3 mil itens custa ~30 bytes por campo no arquivo que todo aparelho baixa.
 */
internal fun JSONObject.tmdbImage(key: String, base: String): String? {
    val v = cleanString(key) ?: return null
    return if (v.startsWith("/")) base + v else v
}

/** optString tratando vazio e o literal "null"/"None" (comum em índices) como ausente. */
private fun JSONObject.cleanString(key: String): String? =
    optString(key).trim().ifBlank { null }?.takeUnless { it.equals("null", true) || it.equals("None", true) }

/** Palavras (só letras/dígitos) de uma chave de busca já normalizada. */
internal fun wordsOf(key: String): Set<String> =
    key.split(NON_WORD).filterTo(HashSet()) { it.isNotEmpty() }

/**
 * Todas as palavras da busca precisam casar. Exato: trecho da chave. [fuzzy]: se não for trecho,
 * aceita uma palavra do título com poucas letras trocadas/faltando/sobrando/invertidas.
 */
internal fun matchesTokens(key: String, words: Set<String>, tokens: List<String>, fuzzy: Boolean): Boolean =
    tokens.all { t ->
        key.contains(t) || (fuzzy && words.any { w -> isTypoOf(t, w) })
    }

/** Palavras curtas (<5) exigem acerto exato; 5–8 letras toleram 1 erro; 9+ toleram 2. */
internal fun isTypoOf(token: String, word: String): Boolean {
    val max = when {
        token.length < 5 -> return false
        token.length < 9 -> 1
        else -> 2
    }
    if (kotlin.math.abs(token.length - word.length) > max) return false
    return editDistanceAtMost(token, word, max)
}

/** Distância de edição (inserção/remoção/troca/transposição de vizinhas) limitada a [max]. */
private fun editDistanceAtMost(a: String, b: String, max: Int): Boolean {
    var prev2 = IntArray(b.length + 1)
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val cur = IntArray(b.length + 1)
        cur[0] = i
        var rowMin = cur[0]
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
            cur[j] = v
            if (v < rowMin) rowMin = v
        }
        if (rowMin > max) return false
        prev2 = prev
        prev = cur
    }
    return prev[b.length] <= max
}

// Compilados uma vez: criar o Regex a cada chamada travava a thread principal no Fire TV (ANR em
// filterOptions, que normaliza milhares de gêneros).
private val COMBINING_MARKS = Regex("\\p{Mn}+")
internal val NON_WORD = Regex("[^a-z0-9]+")

internal fun normalizeForIndex(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .lowercase()


/** Diretores separados por vírgula/"&"/" e ", normalizados. */
internal fun directorKeysOf(director: String?): Set<String> =
    director?.split(',', '&', ';')?.flatMap { it.split(" e ") }
        ?.map { normalizeForIndex(it).trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

/** Diretor: string, lista de strings/objetos {name}, ou dentro de "extra". */
internal fun JSONObject.directorText(): String? {
    val src = if (has("director") || has("diretor") || has("directors")) this else optJSONObject("extra") ?: return null
    src.optJSONArray("directors")?.let { arr ->
        val names = (0 until arr.length()).mapNotNull { i ->
            (arr.optJSONObject(i)?.optString("name") ?: arr.optString(i)).trim().ifBlank { null }
        }
        if (names.isNotEmpty()) return names.joinToString(", ")
    }
    return listOf("director", "diretor").firstNotNullOfOrNull { k ->
        src.optString(k, "").trim().takeIf { it.isNotEmpty() && it != "null" }
    }
}

private fun JSONObject.extraOrSelf(key: String): Any? =
    opt(key)?.takeIf { it != JSONObject.NULL } ?: optJSONObject("extra")?.opt(key)?.takeIf { it != JSONObject.NULL }

/** Nota IMDb 0-10 ("7.8" ou 7.8). */
internal fun JSONObject.imdbRating(): Double? =
    extraOrSelf("imdb_rating")?.toString()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in 0.0..10.0 && it > 0.0 }

/** Duração em minutos (`extra.runtime_min`, ou no topo). */
internal fun JSONObject.runtimeMin(): Int? =
    extraOrSelf("runtime_min")?.toString()?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }

/** Classificação no padrão do app (`extra.certification`, ou no topo). */
internal fun JSONObject.certification(): String? =
    extraOrSelf("certification")?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" && it != "None" }

/** Tomatômetro 0-100 ("87%" ou 87). */
internal fun JSONObject.rtScore(): Int? =
    extraOrSelf("rt_score")?.toString()?.trim()?.removeSuffix("%")?.toDoubleOrNull()?.toInt()?.takeIf { it in 0..100 }
