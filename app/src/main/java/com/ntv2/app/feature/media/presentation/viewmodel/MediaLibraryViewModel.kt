package com.ntv2.app.feature.media.presentation.viewmodel

import com.ntv2.app.feature.media.data.index.rankedForQuery
import com.ntv2.app.feature.media.domain.failureText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ntv2.app.feature.channels.domain.ChannelRepository
import com.ntv2.app.feature.channels.domain.ChannelSummary
import com.ntv2.app.feature.media.domain.MediaItemSummary
import com.ntv2.app.feature.media.domain.tdlibMessageId
import com.ntv2.app.core.player.progress.PlaybackProgressStore
import com.ntv2.app.core.player.progress.PlaybackProgressPolicy
import com.ntv2.app.core.player.progress.WatchedItem
import com.ntv2.app.core.player.progress.WatchedMediaMeta
import com.ntv2.app.core.library.FavoriteMedia
import com.ntv2.app.core.library.UserLibraryRepository
import com.ntv2.app.core.recommendations.RecommendationEngine
import com.ntv2.app.feature.media.domain.MediaDetailsCache
import com.ntv2.app.feature.media.domain.MediaRepository
import com.ntv2.app.feature.media.domain.MovieDetails
import com.ntv2.app.feature.media.presentation.state.ChannelChipUi
import com.ntv2.app.feature.media.presentation.state.ChannelMediaSectionUi
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import com.ntv2.app.feature.media.presentation.state.MediaLibraryEmptyState
import com.ntv2.app.feature.media.presentation.state.MediaLibraryUiState
import com.ntv2.app.feature.media.presentation.state.MediaNavigationPayload
import com.ntv2.app.feature.settings.domain.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Prazo do sync do catálogo no botão Atualizar; depois disso a grade recarrega sem ele. */
private const val CATALOG_REFRESH_TIMEOUT_MS = 8_000L

/** Teto padrão de cards mantidos por canal (o AppNavHost ajusta por aparelho; ver loadPrevious). */
internal const val MAX_RETAINED_ITEMS = 1_000
/** Teto de páginas do Telegram por carga da grade (canal só de séries não vira loop longo). */
private const val MAX_PAGES_PER_LOAD = 6

/** Espera antes de recalcular as recomendações (agrupa disparos seguidos). */
private const val RECOMMEND_DEBOUNCE_MS = 250L
private const val UP_NEXT_EAGER = 2
private const val UP_NEXT_REST_DELAY_MS = 60_000L

class MediaLibraryViewModel(
    private val mediaRepository: MediaRepository,
    private val channelRepository: ChannelRepository,
    private val settingsRepository: SettingsRepository,
    private val progressStore: PlaybackProgressStore,
    private val mediaDetailsCache: MediaDetailsCache,
    // Minha lista (favoritos). Nulo em testes que não exercitam personalização.
    private val userLibraryRepository: UserLibraryRepository? = null,
    // Passo da grade por dispositivo: TV = 5 colunas, celular = 2. A paginação carrega múltiplos
    // desse passo para as linhas fecharem completas (sem sobra de meia linha).
    private val gridStep: Int = 2,
    // Índice de busca (canal rico) para busca local instantânea; null = sem índice.
    private val searchIndexRepository: com.ntv2.app.feature.media.data.index.SearchIndexRepository? = null,
    // Busca no catálogo (backend com fallback no índice); null = só o índice local.
    private val catalogSearch: com.ntv2.app.feature.media.data.index.CatalogSearch? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    // Trabalho de CPU que cresce com o catálogo (mapear/ordenar/deduplicar): nunca na Main.
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    // Pré-download do início do vídeo na tela de Detalhes (null = desligado, ex.: testes).
    private val videoPrefetcher: com.ntv2.app.core.player.prefetch.VideoPrefetcher? = null,
    // Teto de cards mantidos por canal (menor só nos testes, para exercitar o descarte/volta).
    private val maxRetainedItems: Int = MAX_RETAINED_ITEMS,
    private val mediaReporter: com.ntv2.app.feature.media.data.report.MediaReporter? = null,
    // Fila "próximo episódio" para o autoplay no player (null em testes/sem séries).
    private val upNextQueue: com.ntv2.app.feature.media.domain.UpNextQueue? = null,
    // Filmes divididos em partes: acha e registra as partes antes de abrir o player (null = sem suporte).
    private val multiPartPreparer: com.ntv2.app.feature.media.domain.MultiPartPreparer? = null,
    // Eventos media_open/search_empty (null = sem telemetria, ex.: testes).
    private val telemetry: com.ntv2.app.core.backend.telemetry.Telemetry? = null,
    // Flag remota da prévia de trailer, lida na hora (ausente = ligada).
    private val trailerPreviewRemote: () -> Boolean = { true },
    // Perfil infantil ativo: classificação máxima (null = perfil adulto). Null = sem perfis (testes).
    private val kidsMaxRating: kotlinx.coroutines.flow.Flow<Int?>? = null
) : ViewModel() {

    /** Última configuração local da prévia de trailer (o estado final também depende da flag remota). */
    private var trailerPreviewSetting: Boolean = true

    // Gosto do usuário para recomendações (gêneros crus de favoritos/histórico) + ids a excluir.
    private var favoriteGenresRaw: List<String?> = emptyList()
    private var historyGenresRaw: List<String?> = emptyList()
    private var watchedIds: Set<String> = emptySet()
    /** Banners já achados no índice (o histórico reemite a cada gravação; não procurar de novo). */
    private val knownBackdrops = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Capa horizontal oficial (thumb) e logo do Continuar, achados no índice (o histórico não guarda). */
    private val knownThumbs = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val knownLogos = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** mediaIds em que o logo já foi procurado NO ÍNDICE JÁ CARREGADO (achado ou não): a tela de
     *  Detalhes recompõe várias vezes e a procura varre os resumos do canal. Só entra aqui quando o
     *  índice estava em memória — senão a procura não aconteceria de novo depois de ele baixar. */
    private val logoLookedUp = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    )

    private var favoriteIdsSet: Set<String> = emptySet()

    // mediaId -> fileId com pré-download em andamento (cancelado se sair sem assistir).
    private val prefetching = mutableMapOf<String, Int>()
    // Cards do índice (sem fileId) já resolvidos no TDLib: reaproveitados ao apertar Assistir.
    private val resolvedVideos = mutableMapOf<String, MediaItemSummary>()
    // Resolução da cadeia de autoplay da série aberta; trocada ao abrir outro episódio.
    private var upNextJob: Job? = null
    private var searchJob: Job? = null
    private var searchMoreJob: Job? = null
    private var detailsOpenMediaId: String? = null
    // Resolução do fileId (card do índice) em andamento; cancelada se os Detalhes fecharem antes.
    private var openVideoJob: Job? = null

    private val _uiState = MutableStateFlow(MediaLibraryUiState(isLoading = true))

    /**
     * Estado da tela. No perfil infantil, passa pelo [KidsFilter]: grade, séries, busca, trilhas e
     * Minha lista só mostram o que o perfil pode ver. O estado interno (_uiState) continua completo.
     */
    val uiState: StateFlow<MediaLibraryUiState> = kidsMaxRating?.let { ratings ->
        kotlinx.coroutines.flow.combine(_uiState, ratings.distinctUntilChanged()) { state, max ->
            if (max == null) state else filterForKids(state, max)
        }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, _uiState.value)
    } ?: _uiState.asStateFlow()

    private fun filterForKids(state: MediaLibraryUiState, max: Int): MediaLibraryUiState {
        fun ok(card: com.ntv2.app.feature.media.presentation.state.MediaCardUi): Boolean {
            val details = mediaDetailsCache.get(card.mediaId)
            return com.ntv2.app.feature.media.domain.KidsFilter.allows(details?.genres, details?.ageRating, max)
        }
        fun okSeries(s: com.ntv2.app.feature.media.domain.SeriesSummary) =
            com.ntv2.app.feature.media.domain.KidsFilter.allows(s.genres.joinToString(","), s.certification, max)
        val sections = state.sections.map { it.copy(items = it.items.filter(::ok)) }
        val items = sections.flatMap { it.items }
        val series = state.series.filter(::okSeries)
        val homeGrid = kidsHomeGrid(state.homeGrid, max) { card ->
            val (genres, rating) = homeMeta[card.mediaId] ?: return@kidsHomeGrid ok(card)
            com.ntv2.app.feature.media.domain.KidsFilter.allows(genres, rating, max)
        }
        // No canal do catálogo a grade já veio inteira; nos outros, só dá para afirmar na última página.
        val allHidden = state.items.isNotEmpty() && items.isEmpty() && series.isEmpty() && homeGrid.isEmpty() &&
            (state.catalogChannel || !state.hasMore)
        return state.copy(
            sections = sections,
            items = items,
            series = series,
            homeGrid = homeGrid,
            emptyState = if (allHidden) MediaLibraryEmptyState.NothingForKids else state.emptyState,
            // Card de série traz os próprios gêneros: o episódio pode não estar no cache de detalhes.
            continueWatching = state.continueWatching.filter { c ->
                if (c.seriesTmdbId == null) ok(c)
                else com.ntv2.app.feature.media.domain.KidsFilter.allows(c.genres.joinToString(","), c.ageRating, max)
            },
            myList = state.myList.filter(::ok),
            history = state.history.filter { ok(it.card) },
            recommendations = state.recommendations.filter(::ok),
            searchResults = state.searchResults.filter(::ok),
            searchSeries = state.searchSeries.filter(::okSeries)
        )
    }

    // Grade única filtrada para o perfil infantil: o combine roda a cada atualização da tela (até por
    // card focado) e refiltrava o catálogo inteiro no thread principal. Refaz só se a grade ou o limite mudar.
    private var kidsGridCache: Triple<List<com.ntv2.app.feature.media.presentation.state.MediaCardUi>, Int, List<com.ntv2.app.feature.media.presentation.state.MediaCardUi>>? = null

    private inline fun kidsHomeGrid(
        grid: List<com.ntv2.app.feature.media.presentation.state.MediaCardUi>,
        max: Int,
        allows: (com.ntv2.app.feature.media.presentation.state.MediaCardUi) -> Boolean
    ): List<com.ntv2.app.feature.media.presentation.state.MediaCardUi> {
        kidsGridCache?.let { (g, m, r) -> if (g === grid && m == max) return r }
        return grid.filter(allows).also { kidsGridCache = Triple(grid, max, it) }
    }

    /** Gêneros e classificação dos cards da grade única (o cache de detalhes tem teto de 1.000). */
    @Volatile private var homeMeta: Map<String, Pair<String?, String?>> = emptyMap()

    // Paginação por canal: cada canal acumula suas páginas e mantém seu cursor.
    private val channelOrder = mutableListOf<Long>()
    private val channelTitles = mutableMapOf<Long, String>()
    private val channelItems = mutableMapOf<Long, List<MediaItemSummary>>()
    private val channelCursors = mutableMapOf<Long, Long>() // nextFromMessageId; 0 => fim
    private val loadingMore = mutableSetOf<Long>()
    private var currentChannelsCount: Int = 0
    private var loadJob: Job? = null
    private var searchDebounceJob: Job? = null
    // Paginação infinita da busca: itens acumulados + cursor + guarda de concorrência.
    private val searchItems = mutableListOf<MediaItemSummary>()
    private var searchCursor = 0L

    /** Identidade de uma busca pelo índice: se igual à já publicada/guardada, não refaz. */
    private data class SearchKey(
        val channelId: Long,
        val query: String,
        val filters: com.ntv2.app.feature.media.presentation.state.SearchFilters,
        val indexGeneratedAt: Long,
        val indexDownloadedAt: Long
    )

    private class SearchSnapshot(
        val results: List<MediaCardUi>,
        val series: List<com.ntv2.app.feature.media.domain.SeriesSummary>,
        val episodeProgress: Map<String, Float>,
        val actorCount: Int
    )

    /** Últimas buscas pelo índice (LRU): voltar a um filtro já feito restaura sem varrer o índice. */
    private val searchCache = object : LinkedHashMap<SearchKey, SearchSnapshot>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SearchKey, SearchSnapshot>?) =
            size > SEARCH_CACHE_SIZE
    }

    /** Chave dos resultados que estão hoje no estado (null = nenhum resultado do índice publicado). */
    private var publishedSearchKey: SearchKey? = null

    private fun searchKeyFor(
        query: String,
        filters: com.ntv2.app.feature.media.presentation.state.SearchFilters
    ): SearchKey? {
        val channelId = _uiState.value.activeChannelId ?: return null
        val status = searchIndexRepository?.status?.value
        return SearchKey(
            channelId, query, filters,
            status?.generatedAtMillis ?: 0L, status?.downloadedAtMillis ?: 0L
        )
    }
    private var searchLoadingMore = false
    // Página enxuta, sempre múltipla do passo da grade (TV=5 → 30; celular=2 → 24).
    private val pageSize = if (gridStep >= 5) 30 else 24
    // Primeira leva da busca menor => primeiro resultado pinta mais rápido; o resto vem no scroll.
    private val searchPageSize = if (gridStep >= 5) 10 else 8
    // Teto de páginas que a busca avança sozinha quando o filtro de título esvazia as primeiras.
    private val MAX_SEARCH_AUTO_PAGES = 5
    private val SEARCH_CACHE_SIZE = 5
    // Teto de segurança de itens mantidos por canal. A grade é lazy (só compõe os cards visíveis)
    // e cada item são poucos KB de texto: na prática não descarta nada. Se passar disso, o topo é
    // descartado e volta pela página "para cima" (loadPrevious) ao subir perto do início.
    // Canais cujo topo foi descartado (há mensagens mais novas a buscar ao subir).
    private val headTrimmed = mutableSetOf<Long>()
    private val loadingPrevious = mutableSetOf<Long>()
    // "Carregar mais"/página de cima em andamento: cancelados ao trocar de canal, para um pedido
    // atrasado do canal anterior não mexer no estado (nem no foco) do canal novo.
    private val pagingJobs = mutableSetOf<Job>()

    init {
        observeSelectionAndFilter()
        observeProgressChanges()
        observeContinueWatching()
        observeFavorites()
        // Pré-carrega o índice de busca em background para a 1ª busca já vir instantânea.
        searchIndexRepository?.let { repo -> viewModelScope.launch { runCatching { repo.covers(0L) } } }
        observeIndexUpdates()
        observeCatalogChanges()
        observeEmptySearches()
    }


    /**
     * Telemetria `search_empty`: uma vez por termo, quando uma busca termina sem nenhum filme nem série.
     * Só observa o estado (não mexe no fluxo da busca); exige ter visto o carregamento do mesmo termo.
     */
    private fun observeEmptySearches() {
        val sink = telemetry ?: return
        viewModelScope.launch {
            var loadingQuery: String? = null
            var lastLogged: String? = null
            _uiState
                .map { s -> Triple(s.searchQuery.trim(), s.isSearchLoading, s.searchResults.isEmpty() && s.searchSeries.isEmpty()) }
                .distinctUntilChanged()
                .collect { (q, loading, empty) ->
                    when {
                        q.isEmpty() -> { loadingQuery = null; lastLogged = null }
                        loading -> loadingQuery = q
                        empty && loadingQuery == q && lastLogged != q -> {
                            lastLogged = q
                            sink.log(com.ntv2.app.core.backend.telemetry.TelemetryEvents.SEARCH_EMPTY, mapOf("q" to q))
                        }
                    }
                }
        }
    }
    /** O canal ativo abriu sem índice (ex.: primeiro login, antes do vínculo com o Telegram). */
    private var openedWithoutIndex = false

    /** Índice baixado de novo (ex.: botão em Configurações): recarrega as séries do canal ativo. */
    private fun observeIndexUpdates() {
        val repo = searchIndexRepository ?: return
        viewModelScope.launch {
            var lastDownloadedAt = repo.status.value.downloadedAtMillis
            repo.status.collect { status ->
                val downloadedAt = status.downloadedAtMillis
                if (downloadedAt == lastDownloadedAt) return@collect
                val firstLoad = lastDownloadedAt == 0L
                lastDownloadedAt = downloadedAt
                // A 1ª carga já é tratada ao abrir o canal, a não ser que ele tenha aberto sem índice.
                if (firstLoad && !openedWithoutIndex) return@collect
                val activeId = _uiState.value.activeChannelId ?: return@collect
                loadSeriesForChannel(activeId, channelTitles[activeId] ?: return@collect)
            }
        }
    }

    private suspend fun syncCatalogForRefresh() {
        val repo = searchIndexRepository ?: return
        try {
            withTimeoutOrNull(CATALOG_REFRESH_TIMEOUT_MS) { withContext(ioDispatcher) { repo.refresh(byUser = true) } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Sem catálogo novo: a grade recarrega com o que já tem.
        }
    }

    /**
     * O sync de fundo mudou o catálogo (ex.: 20 s depois de abrir o app): cards montados antes dele
     * podem ter ficado sem capa. Recarrega o canal sem esqueleto, só se houver card sem capa.
     */
    private fun observeCatalogChanges() {
        val repo = searchIndexRepository ?: return
        viewModelScope.launch {
            repo.catalogChanged.collect {
                val state = _uiState.value
                if (state.isLoading || state.isRefreshing || state.searchQuery.isNotBlank()) return@collect
                val missingCover = state.items.any { it.posterPath == null }
                val activeId = state.activeChannelId ?: return@collect
                if (!missingCover) return@collect
                val title = channelTitles[activeId] ?: state.activeChannelName
                loadActiveChannel(ChannelSummary(id = activeId, title = title, avatarPath = null), keepTab = true, refreshing = true)
            }
        }
    }

    fun onAction(action: MediaLibraryAction) {
        when (action) {
            MediaLibraryAction.Load -> loadFirstPages(refreshing = true)
            // Atualizar também pede o catálogo ao backend: sem ele os posts novos ficam sem capa.
            MediaLibraryAction.Refresh -> loadFirstPages(refreshing = true, syncCatalog = true)

            is MediaLibraryAction.SearchChanged -> {
                searchDebounceJob?.cancel()
                val query = action.query
                val hasAttribute = _uiState.value.searchFilters.hasAttribute
                _uiState.update {
                    if (query.trim().isEmpty() && !hasAttribute) {
                        publishedSearchKey = null
                        it.copy(
                            searchQuery = query,
                            searchResults = emptyList(),
                            searchSeries = emptyList(),
                            isSearchPending = false,
                            isSearchLoading = false,
                            isSearchLoadingMore = false,
                            searchHasMore = false
                        )
                    } else {
                        it.copy(
                            searchQuery = query,
                            isSearchPending = true,
                            isSearchLoading = false
                        )
                    }
                }
                if (query.trim().isNotEmpty() || hasAttribute) {
                    scheduleSearch(query)
                }
            }

            MediaLibraryAction.SubmitSearch -> {
                // Enter/ação de busca: dispara já, sem esperar o debounce.
                searchDebounceJob?.cancel()
                val q = _uiState.value.searchQuery.trim()
                if (q.isNotEmpty() || _uiState.value.searchFilters.hasAttribute) searchCurrentChannel(q)
            }

            is MediaLibraryAction.SetSearchFilters -> applySearchFilters(action.filters, keepQuery = true)

            is MediaLibraryAction.SearchByFilter -> {
                // Chip dos Detalhes: lista só por esse gênero/ano (sem texto, tipo = todos).
                val f = action.filter
                val filters = when (f.kind) {
                    com.ntv2.app.feature.media.presentation.state.SearchFilterKind.GENRE ->
                        com.ntv2.app.feature.media.presentation.state.SearchFilters(genres = setOf(f.value.trim()))
                    com.ntv2.app.feature.media.presentation.state.SearchFilterKind.YEAR ->
                        com.ntv2.app.feature.media.presentation.state.SearchFilters(years = setOfNotNull(f.value.trim().toIntOrNull()))
                    com.ntv2.app.feature.media.presentation.state.SearchFilterKind.ACTOR ->
                        com.ntv2.app.feature.media.presentation.state.SearchFilters(actor = f.value.trim())
                    com.ntv2.app.feature.media.presentation.state.SearchFilterKind.DIRECTOR ->
                        com.ntv2.app.feature.media.presentation.state.SearchFilters(director = f.value.trim())
                }
                applySearchFilters(filters, keepQuery = false)
            }

            MediaLibraryAction.LoadMoreSearch -> loadMoreSearch()

            MediaLibraryAction.ClearOpenVideoState ->
                _uiState.update { it.copy(isOpeningVideo = false, openVideoFailed = false) }

            is MediaLibraryAction.LoadMoreChannel -> loadMore(action.channelId)

            MediaLibraryAction.LoadMore -> _uiState.value.activeChannelId?.let { loadMore(it) }
            MediaLibraryAction.LoadPrevious -> _uiState.value.activeChannelId?.let { loadPrevious(it) }

            is MediaLibraryAction.SelectActiveChannel -> {
                viewModelScope.launch { settingsRepository.updateActiveChannelId(action.channelId) }
            }

            is MediaLibraryAction.SetMinDuration -> {
                viewModelScope.launch { settingsRepository.updateMinDurationMinutes(action.minutes) }
            }

            is MediaLibraryAction.VideoFocused -> {
                _uiState.update { it.copy(lastFocusedMediaId = action.mediaId) }
            }
            is MediaLibraryAction.SelectTab -> {
                _uiState.update { it.copy(libraryTab = action.tab) }
            }
            is MediaLibraryAction.OpenSeries -> {
                refreshTrailerPreviewEnabled()
                val ids = action.series.seasons.flatMap { s -> s.episodes.map { it.mediaId } }
                viewModelScope.launch {
                    val wanted = ids.toHashSet()
                    val (watched, lastId) = withContext(ioDispatcher) {
                        progressStore.watchedFractions(ids) to
                            // Episódio aberto por último (histórico): é dele que o botão principal parte.
                            runCatching { progressStore.history() }.getOrDefault(emptyList())
                                .filter { it.mediaId in wanted }
                                .maxByOrNull { it.updatedAt }?.mediaId
                    }
                    val progress = ids.associateWith { watched[it] ?: 0f }
                    _uiState.update {
                        it.copy(
                            episodeProgress = it.episodeProgress + progress,
                            seriesLastWatched = if (lastId == null) it.seriesLastWatched
                            else it.seriesLastWatched + (action.series.tmdbId to lastId)
                        )
                    }
                }
            }

            is MediaLibraryAction.OpenVideo -> {
                // O player assume o arquivo: o pré-download não é mais cancelado.
                prefetching.remove(action.media.mediaId)
                // Episódio vai com os seguintes, senão o próximo automático não funciona.
                val ref = episodeOf(action.media.mediaId)
                // Mantém o id pedido: é nele que a posição está salva (Bot API ou TDLib).
                if (ref != null) onAction(MediaLibraryAction.OpenEpisode(ref.episode.copy(mediaId = action.media.mediaId), ref.following))
                else openVideo(action.media)
            }
            is MediaLibraryAction.OpenEpisode -> {
                val saved = _uiState.value.episodeProgress[action.summary.mediaId] ?: 0f
                val card = action.summary.toCard(0L)
                if (action.restart) viewModelScope.launch {
                    // Limpa ANTES de navegar: o player lê a posição salva ao preparar.
                    withContext(ioDispatcher) { runCatching { progressStore.clear(card.mediaId) } }
                    openVideo(card)
                } else openVideo(card.copy(progress = saved))
                registerUpNext(action.summary.mediaId, action.following)
            }
            is MediaLibraryAction.RestartVideo -> {
                prefetching.remove(action.media.mediaId)
                viewModelScope.launch {
                    // Limpa ANTES de navegar: o player lê a posição salva ao preparar.
                    withContext(ioDispatcher) { runCatching { progressStore.clear(action.media.mediaId) } }
                    openVideo(action.media.copy(progress = 0f))
                }
            }
            is MediaLibraryAction.DetailsOpened -> {
                refreshTrailerPreviewEnabled()
                startPrefetch(action.media)
            }
            is MediaLibraryAction.DetailsClosed -> {
                if (detailsOpenMediaId == action.mediaId) detailsOpenMediaId = null
                // Saiu dos Detalhes com o Assistir carregando: aborta, senão o player abria sobre a grade.
                openVideoJob?.cancel()
                openVideoJob = null
                _uiState.update { it.copy(isOpeningVideo = false, openVideoFailed = false, pendingNavigation = null) }
                prefetching.remove(action.mediaId)?.let { videoPrefetcher?.cancel(it) }
            }

            is MediaLibraryAction.ReportMedia -> {
                val media = action.media
                val details = mediaDetailsCache.get(media.mediaId)
                sendReport(
                    com.ntv2.app.feature.media.data.report.MediaReport(
                        reason = action.reason.code,
                        reasonLabel = action.reason.label,
                        title = details?.title ?: media.title,
                        year = details?.year,
                        channelName = media.channelName,
                        mediaId = media.mediaId,
                        note = action.note
                    ),
                    action.onResult
                )
            }

            is MediaLibraryAction.ReportEpisode -> sendReport(
                com.ntv2.app.feature.media.data.report.MediaReport(
                    reason = action.reason.code,
                    reasonLabel = action.reason.label,
                    title = action.title,
                    year = action.episode.year,
                    channelName = action.episode.channelTitle,
                    mediaId = action.episode.mediaId,
                    note = action.note
                ),
                action.onResult
            )

            is MediaLibraryAction.ToggleFavorite -> toggleFavorite(action.media)
            is MediaLibraryAction.ToggleSeriesFavorite -> toggleFavorite(action.series.toRecommendationCard())

            is MediaLibraryAction.RemoveFromHistory -> viewModelScope.launch {
                withContext(ioDispatcher) { runCatching { progressStore.removeFromHistory(action.mediaId) } }
            }

            MediaLibraryAction.ClearHistory -> viewModelScope.launch {
                withContext(ioDispatcher) { runCatching { progressStore.clearHistory() } }
            }

            is MediaLibraryAction.RefreshDetailsProgress -> {
                viewModelScope.launch {
                    val progress = resumeFraction(action.mediaId)
                    _uiState.update { it.copy(progressOverrides = it.progressOverrides + (action.mediaId to progress)) }
                }
            }
            is MediaLibraryAction.SelectSeason -> {
                _uiState.update { it.copy(seriesSeason = it.seriesSeason + (action.seriesTmdbId to action.season)) }
            }

            MediaLibraryAction.ConsumeNavigation -> {
                _uiState.update { it.copy(pendingNavigation = null) }
            }

            MediaLibraryAction.ConsumeReturnToDetails -> {
                _uiState.update { it.copy(returnToDetailsMediaId = null, returnToDetailsMedia = null) }
            }

            MediaLibraryAction.ScreenResumed -> {
                if (_uiState.value.lastFocusedMediaId != null) {
                    _uiState.update { it.copy(focusRestoreNonce = it.focusRestoreNonce + 1) }
                }
                // Se o canal ativo ficou vazio (ex.: carregou antes do histórico do login), recarrega.
                val s = _uiState.value
                if (!s.isLoading && s.items.isEmpty() && s.searchQuery.isBlank() && s.activeChannelId != null) {
                    loadFirstPages()
                } else {
                    // Atualiza o indicador de progresso após voltar da reprodução.
                    projectSections()
                }
                refreshVisibleSearchProgress()
            }

            MediaLibraryAction.ClearError -> {
                _uiState.update { it.copy(errorMessage = null) }
            }
        }
    }

    private var loadedChannelId: Long? = null

    private fun observeSelectionAndFilter() {
        // Novo modelo: UM canal ativo por vez. Canais habilitados vêm da seleção (Configurações);
        // o canal ativo é uma preferência (botão Canais). Carrega só o canal ativo.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                channelRepository.observeSelectedChannels(),
                settingsRepository.activeChannelId
            ) { enabled, activePref -> enabled to activePref }
                .collect { (enabled, activePref) ->
                    currentChannelsCount = enabled.size
                    val chips = enabled.map { ChannelChipUi(it.id, it.title, it.avatarPath) }
                    val active = enabled.firstOrNull { it.id == activePref } ?: enabled.firstOrNull()
                    _uiState.update {
                        it.copy(
                            enabledChannels = chips,
                            activeChannelId = active?.id,
                            activeChannelName = active?.title ?: ""
                        )
                    }
                    if (enabled.isEmpty()) {
                        clearChannelData()
                        loadedChannelId = null
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                isSearchPending = false,
                                isSearchLoading = false,
                                sections = emptyList(),
                                items = emptyList(),
                                searchResults = emptyList(),
                                hasMore = false,
                                emptyState = MediaLibraryEmptyState.NoChannelsSelected,
                                errorMessage = null
                            )
                        }
                    } else if (active != null && active.id != loadedChannelId) {
                        loadedChannelId = active.id
                        loadActiveChannel(active)
                    }
                }
        }
        viewModelScope.launch {
            var changed = false // o 1º valor é só a leitura do ajuste salvo
            // O DataStore reemite a cada gravação de qualquer ajuste: só interessa quando o tempo muda.
            settingsRepository.minDurationMinutes.distinctUntilChanged().collect { minDuration ->
                _uiState.update { it.copy(minDurationMinutes = minDuration) }
                projectSections().join()
                // Filtro mais alto pode deixar a grade quase vazia: completa com as próximas páginas do canal.
                val state = _uiState.value
                if (changed && !state.catalogChannel && state.items.size < pageSize) state.activeChannelId?.let { loadMore(it) }
                changed = true
            }
        }
        viewModelScope.launch {
            settingsRepository.animationsEnabled.collect { on ->
                _uiState.update { it.copy(animationsEnabled = on) }
            }
        }
        viewModelScope.launch {
            settingsRepository.cardLoadingStyle.collect { name ->
                val style = com.ntv2.app.core.ui.CardLoadingStyle.fromName(name)
                _uiState.update { it.copy(cardLoadingStyle = style) }
            }
        }
        viewModelScope.launch {
            settingsRepository.showCovers.collect { show ->
                _uiState.update { it.copy(showCovers = show) }
            }
        }
        viewModelScope.launch {
            settingsRepository.castPhotos.collect { on ->
                _uiState.update { it.copy(castPhotos = on) }
            }
        }
        viewModelScope.launch {
            settingsRepository.trailerPreview.collect { on ->
                trailerPreviewSetting = on
                refreshTrailerPreviewEnabled()
            }
        }
    }

    /** Carrega a 1ª página do canal ativo (grade plana). */
    private fun loadActiveChannel(
        channel: ChannelSummary,
        keepTab: Boolean = false,
        refreshing: Boolean = false,
        syncCatalog: Boolean = false
    ) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
          try {
            // Mesmo caminho do "baixar índice" das Configurações (catálogo do backend + cópia local),
            // com prazo: backend lento não segura a grade, que recarrega do mesmo jeito.
            if (syncCatalog) syncCatalogForRefresh()
            clearChannelData()
            channelOrder += channel.id
            channelTitles[channel.id] = channel.title
            _uiState.update {
                it.copy(
                    // Atualizar (puxar a tela): a grade atual fica até a nova chegar, sem esqueleto.
                    isLoading = !refreshing,
                    isLoadingMore = false,
                    isSearchPending = false,
                    isSearchLoading = false,
                    errorMessage = null,
                    emptyState = null,
                    // Troca de canal reinicia a aba e limpa as séries do canal anterior.
                    libraryTab = if (keepTab) it.libraryTab
                    else com.ntv2.app.feature.media.presentation.state.LibraryTab.MOVIES,
                    series = if (keepTab) it.series else emptyList(),
                    homeGrid = if (keepTab) it.homeGrid else emptyList(),
                    catalogChannel = keepTab && it.catalogChannel
                )
            }
            val query = ""
            // Logo após o login o histórico do canal ainda pode não ter carregado no TDLib e a 1ª
            // busca volta vazia — tenta de novo algumas vezes com um pequeno intervalo.
            var page: com.ntv2.app.feature.media.domain.MediaPage? = null
            var attempt = 0
            while (attempt < 4) {
                val result = runCatching {
                    withContext(ioDispatcher) { fetchVisibleFill(channel.id, channel.title, fromMessageId = 0L) }
                }.getOrElse { error ->
                    // Cancelada (outra carga começou): não vira erro nem desliga o carregamento dela.
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (attempt == 3) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                isSearchPending = false,
                                isSearchLoading = false,
                                errorMessage = error.message ?: "Falha ao carregar biblioteca"
                            )
                        }
                        return@launch
                    }
                    null
                }
                if (result != null) {
                    page = result
                    if (result.items.isNotEmpty() || query.isNotBlank()) break
                }
                attempt++
                if (attempt < 4) delay(1_200L)
            }
            channelItems[channel.id] = dedupByKey(page?.items.orEmpty())
            channelCursors[channel.id] = page?.nextCursor ?: 0L
            headTrimmed -= channel.id
            // Transição atômica: desliga o skeleton JUNTO com os itens/emptyState já calculados,
            // evitando um frame intermediário com "nenhum vídeo" antes das mídias aparecerem.
            val sections = computeSections()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSearchPending = false,
                    isSearchLoading = false,
                    sections = sections,
                    items = sections.flatMap { s -> s.items },
                    hasMore = sections.firstOrNull()?.hasMore ?: false,
                    hasPrevious = sections.firstOrNull()?.hasPrevious ?: false,
                    emptyState = emptyStateFor(sections)
                )
            }
            recomputeRecommendations()
            loadSeriesForChannel(channel.id, channel.title)
          } finally {
            // Sempre some o indicador do "puxar para atualizar" (sucesso, erro ou cancelamento).
            if (refreshing) _uiState.update { it.copy(isRefreshing = false) }
          }
        }
    }

    /** Carrega as séries do canal a partir do índice v2 (se cobrir o canal). Silencioso: sem índice
     *  ou sem séries, [MediaLibraryUiState.series] fica vazio e a aba Séries não aparece. */
    private fun loadSeriesForChannel(channelId: Long, channelTitle: String) {
        val idx = searchIndexRepository ?: return
        viewModelScope.launch {
            if (!runCatching { idx.covers(channelId) }.getOrDefault(false)) {
                openedWithoutIndex = true
                if (_uiState.value.activeChannelId == channelId) {
                    _uiState.update { it.copy(catalogChannel = false, searchFilterOptions = com.ntv2.app.feature.media.presentation.state.SearchFilterOptions()) }
                }
                return@launch
            }
            val indexSeries = runCatching { idx.allSeries(channelId) }.getOrDefault(emptyList())
            val indexMovies = runCatching { idx.allMovies(channelId) }.getOrDefault(emptyList())
            val series = withContext(computeDispatcher) { indexSeries.map { it.toSeriesSummary(channelId, channelTitle) } }
            val homeGrid = withContext(computeDispatcher) {
                buildHomeGrid(channelId, channelTitle, indexMovies, indexSeries, series)
            }
            val (genres, years) = runCatching { idx.filterOptions(channelId) }.getOrDefault(emptyList<String>() to emptyList())
            val (hasImdb, hasRt) = runCatching { idx.ratingsAvailable(channelId) }.getOrDefault(false to false)
            if (_uiState.value.activeChannelId != channelId) return@launch
            _uiState.update {
                it.copy(
                    catalogChannel = true,
                    // Primeira carga do canal coberto: abre na grade única (Tudo).
                    libraryTab = if (!it.catalogChannel && it.libraryTab == com.ntv2.app.feature.media.presentation.state.LibraryTab.MOVIES) com.ntv2.app.feature.media.presentation.state.LibraryTab.ALL else it.libraryTab,
                    series = series,
                    homeGrid = homeGrid,
                    searchFilterOptions = com.ntv2.app.feature.media.presentation.state.SearchFilterOptions(genres, years, hasImdb, hasRt)
                )
            }
        }
    }

    /** Grade única: filmes e séries intercalados pelo post mais recente (id da mensagem), sem tocar no
     *  cache de detalhes (o catálogo inteiro passaria do teto; os Detalhes completam pelo índice). */
    private fun buildHomeGrid(
        channelId: Long,
        channelTitle: String,
        movies: List<com.ntv2.app.feature.media.data.index.IndexMovie>,
        indexSeries: List<com.ntv2.app.feature.media.data.index.IndexSeries>,
        series: List<com.ntv2.app.feature.media.domain.SeriesSummary>
    ): List<MediaCardUi> {
        val meta = HashMap<String, Pair<String?, String?>>(movies.size + series.size)
        val entries = ArrayList<Pair<Long, MediaCardUi>>(movies.size + series.size)
        movies.forEach { m ->
            val s = m.toSummary(channelId, channelTitle)
            meta[s.mediaId] = s.genres to s.ageRating
            entries += m.videoMessageId to s.toCardUi(0f, null).copy(genres = m.genres)
        }
        indexSeries.zip(series).forEach { (raw, s) ->
            val card = s.toRecommendationCard().copy(
                thumbPath = s.thumbUrl, logoPath = s.logoUrl, genres = s.genres,
                backdropPath = s.backdropUrl, year = s.year, ageRating = s.certification
            )
            meta[card.mediaId] = s.genres.joinToString(",") to s.certification
            entries += com.ntv2.app.feature.media.data.index.latestPostId(raw) to card
        }
        entries.sortByDescending { it.first }
        homeMeta = meta
        return entries.map { it.second }
    }

    /** Recalcula configuração local && flag remota (também ao abrir os detalhes). */
    private fun refreshTrailerPreviewEnabled() {
        val enabled = trailerPreviewSetting && trailerPreviewRemote()
        _uiState.update { it.copy(trailerPreviewEnabled = enabled) }
    }

    private fun startPrefetch(media: MediaCardUi) {
        val prefetcher = videoPrefetcher ?: return
        detailsOpenMediaId = media.mediaId
        if (media.fileId != 0) {
            prefetcher.prefetch(media.fileId)
            prefetching[media.mediaId] = media.fileId
            return
        }
        // Card do índice: resolve o fileId já agora (também acelera o Assistir) e pré-baixa.
        val messageId = media.mediaId.substringAfterLast('_').toLongOrNull() ?: return
        viewModelScope.launch {
            val resolved = resolvedVideos[media.mediaId] ?: withContext(ioDispatcher) {
                runCatching { mediaRepository.getVideoByMessage(media.channelId, media.channelName, messageId) }.getOrNull()
            } ?: return@launch
            if (resolved.fileId == 0) return@launch
            resolvedVideos[media.mediaId] = resolved
            // Só pré-baixa se os Detalhes desse vídeo ainda estão abertos e o player não assumiu.
            if (detailsOpenMediaId == media.mediaId && !uiState.value.isOpeningVideo &&
                uiState.value.pendingNavigation == null
            ) {
                prefetcher.prefetch(resolved.fileId)
                prefetching[media.mediaId] = resolved.fileId
            }
        }
    }

    private fun sendReport(
        report: com.ntv2.app.feature.media.data.report.MediaReport,
        onResult: (com.ntv2.app.feature.media.data.report.ReportOutcome) -> Unit
    ) {
        viewModelScope.launch {
            val outcome = withContext(ioDispatcher) {
                mediaReporter?.send(report) ?: com.ntv2.app.feature.media.data.report.ReportOutcome.Failed
            }
            android.util.Log.i("NtvReport", "reporte ${report.reason} mídia=${report.mediaId} resultado=$outcome")
            onResult(outcome)
        }
    }

    private fun openVideo(media: MediaCardUi) {
        telemetry?.log(com.ntv2.app.core.backend.telemetry.TelemetryEvents.MEDIA_OPEN, mapOf("media_id" to media.mediaId))
        recordOpened(media)
        // Filme dividido em partes: acha e registra as partes antes de abrir o player.
        if (media.fileId != 0 && media.partCount >= 2) {
            openMultiPartVideo(media)
            return
        }
        // Card normal (já tem fileId do TDLib): navega direto.
        if (media.fileId != 0) {
            _uiState.update {
                it.copy(
                    pendingNavigation = MediaNavigationPayload(
                        mediaId = media.mediaId,
                        fileId = media.fileId,
                        title = media.title,
                        channelName = media.channelName,
                        durationSeconds = media.durationSeconds,
                        fileName = media.fileName,
                        thumbnailPath = media.thumbnailPath
                    ),
                    lastFocusedMediaId = media.mediaId,
                    returnToDetailsMediaId = media.mediaId,
                    returnToDetailsMedia = media
                )
            }
            return
        }
        // Card do índice (sem fileId): resolve a mensagem no TDLib para obter o fileId e reproduzir.
        val messageId = media.mediaId.substringAfterLast('_').toLongOrNull() ?: return
        _uiState.update {
            it.copy(
                isOpeningVideo = true,
                openVideoFailed = false,
                lastFocusedMediaId = media.mediaId,
                returnToDetailsMediaId = media.mediaId,
                returnToDetailsMedia = media
            )
        }
        openVideoJob?.cancel()
        openVideoJob = viewModelScope.launch {
            val resolved = resolvedVideos[media.mediaId] ?: withContext(ioDispatcher) {
                runCatching { mediaRepository.getVideoByMessage(media.channelId, media.channelName, messageId) }.getOrNull()
            }
            if (resolved == null || resolved.fileId == 0) {
                _uiState.update { it.copy(isOpeningVideo = false, openVideoFailed = true, openVideoFailureText = null) }
                return@launch
            }
            // O índice aponta para uma parte de filme dividido: acha as outras antes de tocar.
            if (!withContext(ioDispatcher) { partsReady(media.channelId, messageId, resolved.partCount) }) {
                _uiState.update { it.copy(isOpeningVideo = false, openVideoFailed = true, openVideoFailureText = lastPartsFailure) }
                return@launch
            }
            _uiState.update {
                it.copy(
                    isOpeningVideo = false,
                    openVideoFailed = false,
                    pendingNavigation = MediaNavigationPayload(
                        mediaId = media.mediaId,
                        fileId = resolved.fileId,
                        title = media.title,
                        channelName = media.channelName,
                        durationSeconds = resolved.durationSeconds,
                        fileName = resolved.fileName,
                        thumbnailPath = media.posterPath ?: media.thumbnailPath
                    )
                )
            }
        }
    }

    /**
     * Filme dividido em partes: localiza e registra todas as partes para o player abri-las como um
     * arquivo só. true = pode tocar (arquivo único, ou partes completas); false = faltam partes ou
     * não foi possível localizá-las. Sem [multiPartPreparer] (testes) não bloqueia nada.
     */
    private suspend fun partsReady(channelId: Long, messageId: Long, partCount: Int): Boolean {
        lastPartsFailure = null
        if (partCount < 2) return true
        val preparer = multiPartPreparer ?: return true
        val result = preparer.prepare(channelId, messageId)
        lastPartsFailure = result.failureText()
        return result is com.ntv2.app.feature.media.domain.MultiPartPrepareResult.Ready
    }

    /** Motivo da última falha de [partsReady] (um abrir de cada vez; null = pronto ou arquivo único). */
    @Volatile
    private var lastPartsFailure: String? = null

    /** Abre um card de filme dividido (já com fileId da parte 1): prepara as partes e navega. */
    private fun openMultiPartVideo(media: MediaCardUi) {
        val messageId = media.mediaId.substringAfterLast('_').toLongOrNull()
        _uiState.update {
            it.copy(
                isOpeningVideo = true,
                openVideoFailed = false,
                lastFocusedMediaId = media.mediaId,
                returnToDetailsMediaId = media.mediaId,
                returnToDetailsMedia = media
            )
        }
        openVideoJob?.cancel()
        openVideoJob = viewModelScope.launch {
            val ready = messageId != null &&
                withContext(ioDispatcher) { partsReady(media.channelId, messageId, media.partCount) }
            if (!ready) {
                _uiState.update { it.copy(isOpeningVideo = false, openVideoFailed = true, openVideoFailureText = lastPartsFailure) }
                return@launch
            }
            _uiState.update {
                it.copy(
                    isOpeningVideo = false,
                    openVideoFailed = false,
                    pendingNavigation = MediaNavigationPayload(
                        mediaId = media.mediaId,
                        fileId = media.fileId,
                        title = media.title,
                        channelName = media.channelName,
                        durationSeconds = media.durationSeconds,
                        fileName = media.fileName,
                        thumbnailPath = media.thumbnailPath
                    )
                )
            }
        }
    }

    /**
     * Registra na fila de autoplay a série a partir do episódio atual: cada episódio aponta para o
     * seguinte (resolvidos no TDLib em ordem), para o autoplay seguir além do 1º episódio. Para no
     * primeiro que não resolver; o último fica sem próximo.
     */
    private fun registerUpNext(currentMediaId: String, following: List<MediaItemSummary>) {
        val queue = upNextQueue ?: return
        upNextJob?.cancel()
        if (following.isEmpty()) {
            queue.clear(currentMediaId)
            return
        }
        upNextJob = viewModelScope.launch {
            // Os 2 próximos já; o resto da série depois de 1 min, com o player já tocando (eram ~80
            // chamadas ao TDLib em sequência na abertura de um episódio de série longa).
            queue.registerChain(
                currentMediaId, following,
                eager = UP_NEXT_EAGER,
                beforeRest = { kotlinx.coroutines.delay(UP_NEXT_REST_DELAY_MS) }
            ) { resolveUpNext(it) }
        }
    }

    /** Resolve o vídeo de um episódio para a fila de autoplay; null se não der para tocar agora. */
    private suspend fun resolveUpNext(next: MediaItemSummary): com.ntv2.app.feature.media.domain.UpNextEpisode? {
        val messageId = next.mediaId.substringAfterLast('_').toLongOrNull() ?: return null
        val resolved = resolvedVideos[next.mediaId] ?: withContext(ioDispatcher) {
            runCatching { mediaRepository.getVideoByMessage(next.channelId, next.channelTitle, messageId) }.getOrNull()
        } ?: return null
        if (resolved.fileId == 0) return null
        // Episódio dividido em partes: sem as partes registradas o autoplay tocaria só a 1ª.
        if (!withContext(ioDispatcher) { partsReady(next.channelId, messageId, resolved.partCount) }) return null
        resolvedVideos[next.mediaId] = resolved
        return com.ntv2.app.feature.media.domain.UpNextEpisode(
            mediaId = next.mediaId,
            fileId = resolved.fileId,
            title = next.title,
            channelName = next.channelTitle,
            durationSeconds = resolved.durationSeconds,
            fileName = resolved.fileName,
            thumbnailPath = next.posterPath ?: next.backdropPath,
            logoPath = next.logoPath
        )
    }

    /**
     * O índice guarda o message_id do Bot API (pequeno); a grade do canal usa o id do TDLib (deslocado 20
     * bits). O mediaId é a chave de favoritos/progresso: os dois caminhos precisam gerar o MESMO id, senão o
     * filme favoritado na grade aparece sem o favorito quando aberto por busca/elenco.
     */
    private fun scheduleSearch(query: String) {
        searchDebounceJob?.cancel()
        searchDebounceJob = viewModelScope.launch {
            delay(300L)
            searchCurrentChannel(query.trim())
        }
    }

    /** Publica resultados vindos do índice (busca por texto ou por filtro): filmes mais novos primeiro. */
    private suspend fun publishIndexSearch(
        query: String,
        filters: com.ntv2.app.feature.media.presentation.state.SearchFilters,
        activeId: Long,
        title: String,
        movies: List<com.ntv2.app.feature.media.data.index.IndexMovie>,
        seriesHits: List<com.ntv2.app.feature.media.data.index.IndexSeries>
    ) {
        // Busca só por filtro devolve o catálogo inteiro: montar/ordenar fora da Main (ANR no Fire TV).
        val (summaries, series, episodeIds) = withContext(computeDispatcher) {
            // Com texto: relevância do título (ver SearchRanking). Só filtros: mais novo primeiro.
            val deduped = dedupByKey(movies.map { it.toSummary(activeId, title) })
            val sums = if (query.isBlank()) deduped.newestFirst()
                else deduped.rankedForQuery(query, { it.title }, { it.originalTitle }, { it.year })
            val ser = seriesHits.map { it.toSeriesSummary(activeId, title) }
                .rankedForQuery(query, { it.title }, { null }, { it.year })
            Triple(sums, ser, ser.flatMap { s -> s.seasons.flatMap { it.episodes.map { e -> e.mediaId } } })
        }
        val saved = withContext(ioDispatcher) {
            progressStore.savedPositions(summaries.map { it.mediaId })
        }
        val watched = withContext(ioDispatcher) { progressStore.watchedFractions(episodeIds) }
        val (epProgress, cards) = withContext(computeDispatcher) {
            episodeIds.associateWith { id -> watched[id] ?: 0f } to
                summaries.map { it.toCard(saved[it.mediaId] ?: 0L) }
        }
        var stored = false
        _uiState.update { current ->
            if (current.searchQuery.trim() != query || current.searchFilters != filters) current
            else {
                stored = true
                current.copy(
                    isSearchLoading = false,
                    isSearchLoadingMore = false,
                    searchHasMore = false,
                    searchResults = cards,
                    searchSeries = series,
                    episodeProgress = epProgress
                )
            }
        }
        if (stored) {
            searchKeyFor(query, filters)?.takeIf { it.channelId == activeId }?.let { key ->
                searchCache[key] = SearchSnapshot(cards, series, epProgress, _uiState.value.searchActorCount)
                publishedSearchKey = key
            }
        }
    }

    /** Voltou do player: atualiza o progresso dos resultados de busca em tela e do cache, sem refazer a busca. */
    private fun refreshVisibleSearchProgress() {
        val s = _uiState.value
        if (s.searchResults.isEmpty() && s.searchSeries.isEmpty()) return
        val shown = publishedSearchKey
        viewModelScope.launch {
            val fresh = refreshSearchProgress(s.searchResults, s.searchSeries)
            _uiState.update { current ->
                // Mesma lista (referência) que foi atualizada: evita comparar milhares de ids na Main.
                if (current.searchResults !== s.searchResults) current
                else current.copy(searchResults = fresh.first, episodeProgress = fresh.second)
            }
            if (shown != null) {
                searchCache[shown]?.let { snap ->
                    searchCache[shown] = SearchSnapshot(fresh.first, snap.series, fresh.second, snap.actorCount)
                }
            }
        }
    }

    /**
     * Progresso atualizado (posição salva) dos cards/episódios de uma busca já pronta: o cache e os
     * resultados em tela não precisam ser refeitos só porque o usuário assistiu algo.
     */
    private suspend fun refreshSearchProgress(
        cards: List<MediaCardUi>,
        series: List<com.ntv2.app.feature.media.domain.SeriesSummary>
    ): Pair<List<MediaCardUi>, Map<String, Float>> {
        val episodeIds = series.flatMap { s -> s.seasons.flatMap { it.episodes.map { e -> e.mediaId } } }
        if (cards.isEmpty() && episodeIds.isEmpty()) return cards to emptyMap()
        val saved = withContext(ioDispatcher) { progressStore.savedPositions(cards.map { it.mediaId }) }
        val watched = withContext(ioDispatcher) { progressStore.watchedFractions(episodeIds) }
        return withContext(computeDispatcher) {
            val fresh = cards.map { card ->
                val total = card.durationSeconds * 1_000L
                val pos = saved[card.mediaId] ?: 0L
                card.copy(progress = if (total > 0L && pos > 0L) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f)
            }
            fresh to episodeIds.associateWith { id -> watched[id] ?: 0f }
        }
    }

    /** Aplica filtros da busca (botão de filtro ou chip dos Detalhes) e refaz a busca, só no canal ativo. */
    private fun applySearchFilters(
        filters: com.ntv2.app.feature.media.presentation.state.SearchFilters,
        keepQuery: Boolean
    ) {
        searchDebounceJob?.cancel()
        val query = if (keepQuery) _uiState.value.searchQuery else ""
        _uiState.update {
            it.copy(
                searchFilters = filters,
                searchQuery = query,
                isSearchPending = false,
                isSearchLoading = false,
                isSearchLoadingMore = false,
                searchHasMore = false
            )
        }
        if (query.isBlank() && !filters.hasAttribute) {
            publishedSearchKey = null
            _uiState.update { it.copy(searchResults = emptyList(), searchSeries = emptyList()) }
        } else {
            searchCurrentChannel(query.trim())
        }
    }

    private fun searchCurrentChannel(query: String) {
        val filters = _uiState.value.searchFilters
        if (query.isBlank() && !filters.hasAttribute) return
        val activeId = _uiState.value.activeChannelId ?: return
        val title = channelTitles[activeId] ?: _uiState.value.activeChannelName
        // Mesma busca já publicada: nada a fazer (só garante que não ficou "pendente").
        val key = searchKeyFor(query, filters)
        if (key != null && key == publishedSearchKey && !_uiState.value.isSearchLoading) {
            if (_uiState.value.isSearchPending) _uiState.update { it.copy(isSearchPending = false) }
            return
        }
        // Já feita há pouco: restaura do cache (atualizando só o progresso) em vez de varrer o índice.
        val cached = key?.let { searchCache[it] }
        if (key != null && cached != null) {
            publishedSearchKey = key
            viewModelScope.launch {
                val fresh = refreshSearchProgress(cached.results, cached.series)
                _uiState.update { current ->
                    if (current.searchQuery.trim() != query || current.searchFilters != filters) current
                    else current.copy(
                        isSearchPending = false,
                        isSearchLoading = false,
                        isSearchLoadingMore = false,
                        searchHasMore = false,
                        searchResults = fresh.first,
                        searchSeries = cached.series,
                        episodeProgress = fresh.second,
                        searchActorCount = cached.actorCount
                    )
                }
            }
            return
        }
        publishedSearchKey = null
        // Busca nova cancela a anterior (e o "carregar mais" dela): antes as duas seguiam até a próxima
        // checagem do termo, gastando TDLib/backend e podendo misturar o cursor com o mesmo termo.
        searchJob?.cancel()
        searchMoreJob?.cancel()
        searchJob = viewModelScope.launch {
            searchItems.clear()
            searchCursor = 0L
            searchLoadingMore = false
            _uiState.update {
                it.copy(
                    isSearchPending = false,
                    isSearchLoading = true,
                    isSearchFailed = false,
                    isSearchLoadingMore = false,
                    searchHasMore = false,
                    searchResults = emptyList(),
                    searchSeries = emptyList()
                )
            }
            // Índice local (canal rico): busca instantânea por título, sem TDLib.
            val idx = searchIndexRepository
            if (idx != null && runCatching { idx.covers(activeId) }.getOrDefault(false)) {
                val kind = when (filters.type) {
                    com.ntv2.app.feature.media.presentation.state.SearchTypeFilter.ALL -> com.ntv2.app.feature.media.data.index.CatalogKind.ALL
                    com.ntv2.app.feature.media.presentation.state.SearchTypeFilter.MOVIES -> com.ntv2.app.feature.media.data.index.CatalogKind.MOVIE
                    com.ntv2.app.feature.media.presentation.state.SearchTypeFilter.SERIES -> com.ntv2.app.feature.media.data.index.CatalogKind.SERIES
                }
                val catalog = catalogSearch ?: com.ntv2.app.feature.media.data.index.LocalCatalogSearch(idx)
                var failed = false
                val (allMovies, allSeries) = runCatching {
                    catalog.search(activeId, query, filters.genres, filters.years, filters.actor, kind, attrs = filters.attrs)
                }.getOrElse {
                    failed = true
                    emptyList<com.ntv2.app.feature.media.data.index.IndexMovie>() to
                        emptyList<com.ntv2.app.feature.media.data.index.IndexSeries>()
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val movies = if (filters.type == com.ntv2.app.feature.media.presentation.state.SearchTypeFilter.SERIES) emptyList() else allMovies
                val seriesHits = if (filters.type == com.ntv2.app.feature.media.presentation.state.SearchTypeFilter.MOVIES) emptyList() else allSeries
                val actorCount = filters.actor?.let { runCatching { idx.countByActor(activeId, it) }.getOrDefault(0) } ?: 0
                if (_uiState.value.searchQuery.trim() != query || _uiState.value.searchFilters != filters) return@launch
                _uiState.update { it.copy(searchActorCount = actorCount) }
                publishIndexSearch(query, filters, activeId, title, movies, seriesHits)
                if (failed) _uiState.update { it.copy(isSearchFailed = true) }
                return@launch
            }
            // Sem índice só há busca por texto (filtros dependem do índice).
            if (query.isBlank()) {
                _uiState.update { it.copy(isSearchLoading = false) }
                return@launch
            }
            try {
                // Palavras comuns (ex.: "segredo") retornam muitas mensagens que só casam na SINOPSE;
                // o filtro de título as descarta e a página fica vazia. Avança páginas até achar ao
                // menos um título relevante (ou acabar / atingir o teto), para não devolver vazio.
                var pages = 0
                do {
                    val page = withContext(ioDispatcher) {
                        fetchPage(activeId, title, query, fromMessageId = searchCursor, limit = searchPageSize)
                    }
                    if (_uiState.value.searchQuery.trim() != query) return@launch
                    searchItems += page.items
                    searchCursor = page.nextCursor
                    pages++
                } while (dedupByKey(searchItems).isEmpty() && searchCursor != 0L && pages < MAX_SEARCH_AUTO_PAGES)
                publishSearchResults(query, searchCursor != 0L)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update { current ->
                    if (current.searchQuery.trim() != query) current
                    else current.copy(isSearchLoading = false, isSearchFailed = true, searchResults = emptyList())
                }
            }
        }
    }

    private fun loadMoreSearch() {
        val query = _uiState.value.searchQuery.trim()
        val state = _uiState.value
        if (query.isEmpty() || searchLoadingMore || !state.searchHasMore ||
            state.isSearchLoading || searchCursor == 0L
        ) return
        val activeId = state.activeChannelId ?: return
        val title = channelTitles[activeId] ?: state.activeChannelName
        searchLoadingMore = true
        _uiState.update { it.copy(isSearchLoadingMore = true) }
        searchMoreJob = viewModelScope.launch {
            runCatching {
                withContext(ioDispatcher) { fetchPage(activeId, title, query, fromMessageId = searchCursor, limit = searchPageSize) }
            }.onSuccess { page ->
                // Cancelado por uma busca nova: não mistura esta página nos itens dela.
                if (!isActive || _uiState.value.searchQuery.trim() != query) { searchLoadingMore = false; return@launch }
                searchItems += page.items
                searchCursor = page.nextCursor
                searchLoadingMore = false
                publishSearchResults(query, page.nextCursor != 0L)
            }.onFailure {
                searchLoadingMore = false
                _uiState.update { it.copy(isSearchLoadingMore = false) }
            }
        }
    }

    /** Mais recente primeiro (ano de lançamento); sem ano vai para o fim. Estável: empate mantém a ordem. */
    private fun List<MediaItemSummary>.newestFirst(): List<MediaItemSummary> =
        sortedByDescending { it.year ?: Int.MIN_VALUE }

    /** Deduplica os itens acumulados da busca, resolve progresso e publica em searchResults. */
    private suspend fun publishSearchResults(query: String, hasMore: Boolean) {
        val items = dedupByKey(searchItems).newestFirst()
        val savedPositions = withContext(ioDispatcher) {
            progressStore.savedPositions(items.map { it.mediaId })
        }
        _uiState.update { current ->
            if (current.searchQuery.trim() != query) current
            else current.copy(
                isSearchLoading = false,
                isSearchLoadingMore = false,
                searchHasMore = hasMore,
                searchResults = items.map { it.toCard(savedPositions[it.mediaId] ?: 0L) }
            )
        }
    }

    /** Recarrega a 1ª página do canal ativo (Atualizar / busca). */
    private fun loadFirstPages(refreshing: Boolean = false, syncCatalog: Boolean = false) {
        val activeId = _uiState.value.activeChannelId ?: run {
            _uiState.update { it.copy(isRefreshing = false) }
            return
        }
        val title = channelTitles[activeId] ?: _uiState.value.activeChannelName
        if (refreshing) _uiState.update { it.copy(isRefreshing = true) }
        loadActiveChannel(
            ChannelSummary(id = activeId, title = title, avatarPath = null),
            keepTab = true, refreshing = refreshing, syncCatalog = syncCatalog
        )
    }

    /** Carrega a próxima página de um canal específico e a acrescenta. */
    private fun loadMore(channelId: Long) {
        val cursor = channelCursors[channelId] ?: 0L
        if (cursor == 0L || channelId in loadingMore) return
        val title = channelTitles[channelId] ?: return
        loadingMore += channelId
        _uiState.update { it.copy(isLoadingMore = true) }
        trackPaging(viewModelScope.launch {
          try {
            runCatching {
                withContext(ioDispatcher) {
                    fetchVisibleFill(channelId, title, fromMessageId = cursor)
                }
            }.onSuccess { page ->
                val existing = channelItems[channelId].orEmpty()
                val merged = withContext(computeDispatcher) {
                    val seen = existing.mapTo(HashSet()) { it.mediaId }
                    dedupByKey(existing + page.items.filter { seen.add(it.mediaId) })
                }
                // Teto de memória: grade é não-lazy, então limitamos os itens mantidos, descartando
                // os mais antigos (do topo) e preservando os recém-carregados (do fim).
                if (merged.size > maxRetainedItems) {
                    channelItems[channelId] = merged.takeLast(maxRetainedItems)
                    headTrimmed += channelId
                } else {
                    channelItems[channelId] = merged
                }
                channelCursors[channelId] = page.nextCursor
                // Atualização atômica com o nonce: a UI reage mesmo se o tamanho não mudar (teto).
                val sections = computeSections()
                _uiState.update {
                    it.copy(
                        sections = sections,
                        items = sections.flatMap { s -> s.items },
                        hasMore = sections.firstOrNull()?.hasMore ?: false,
                        hasPrevious = sections.firstOrNull()?.hasPrevious ?: false,
                        emptyState = emptyStateFor(sections),
                        isLoadingMore = false,
                        loadMoreNonce = it.loadMoreNonce + 1
                    )
                }
                recomputeRecommendations()
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                _uiState.update {
                    it.copy(
                        errorMessage = error.message ?: "Falha ao carregar mais",
                        isLoadingMore = false,
                        loadMoreNonce = it.loadMoreNonce + 1
                    )
                }
            }
          } finally {
            // Cancelada (atualizar/trocar de canal) também libera: antes o botão ficava em
            // "Carregando…" desabilitado e a carga pelo foco travava.
            loadingMore -= channelId
            if (loadingMore.isEmpty()) _uiState.update { it.copy(isLoadingMore = false) }
          }
        })
    }

    /**
     * Página "para cima": quando o topo foi descartado pelo teto, busca os vídeos mais novos que o
     * primeiro card mantido e os coloca de volta no início. Se passar do teto, descarta o FIM e o
     * cursor de "carregar mais" passa a apontar para o último card mantido.
     */
    private fun loadPrevious(channelId: Long) {
        if (channelId !in headTrimmed || channelId in loadingPrevious) return
        val title = channelTitles[channelId] ?: return
        val anchor = channelItems[channelId]?.firstOrNull()?.messageIdOrNull() ?: return
        loadingPrevious += channelId
        trackPaging(viewModelScope.launch {
          try {
            runCatching {
                withContext(ioDispatcher) {
                    // Grade do índice: a página de cima também vem dele (o histórico do Telegram
                    // traria episódios ou nada).
                    indexNewerPage(channelId, title, anchor)
                        ?: mediaRepository.fetchNewerChannelVideos(channelId, title, anchor, pageSize)
                }
            }.onSuccess { page ->
                val existing = channelItems[channelId].orEmpty()
                val (newer, merged) = withContext(computeDispatcher) {
                    val seen = existing.mapTo(HashSet()) { it.mediaId }
                    val n = page.items.filter { seen.add(it.mediaId) }
                    n to dedupByKey(n + existing)
                }
                // Nada mais novo: chegou ao início real do canal.
                if (newer.isEmpty()) headTrimmed -= channelId
                if (merged.size > maxRetainedItems) {
                    val kept = merged.take(maxRetainedItems)
                    channelItems[channelId] = kept
                    kept.lastOrNull()?.messageIdOrNull()?.let { channelCursors[channelId] = it }
                } else {
                    channelItems[channelId] = merged
                }
                projectSections()
            }
          } finally {
            loadingPrevious -= channelId
          }
        })
    }

    private fun trackPaging(job: Job) {
        pagingJobs += job
        job.invokeOnCompletion { pagingJobs -= job }
    }

    /** mediaId é "chatId_messageId". */
    private fun MediaItemSummary.messageIdOrNull(): Long? = mediaId.substringAfterLast('_').toLongOrNull()

    /**
     * Página da grade que rende filmes de verdade. Uma página do Telegram traz até [pageSize]
     * vídeos, mas episódios de série e partes 2+ de filme dividido não entram na grade de Filmes:
     * num canal com muitas séries (NBRlib) uma página rendia 1 ou 2 cards e o "Carregar mais"
     * parecia não fazer nada. Continua buscando até juntar [pageSize] cards visíveis, o fim do
     * canal ou [MAX_PAGES_PER_LOAD] páginas.
     */
    private suspend fun fetchVisibleFill(
        channelId: Long,
        channelTitle: String,
        fromMessageId: Long
    ): com.ntv2.app.feature.media.domain.MediaPage {
        // Canal com índice (NBRlib): a grade vem do índice, que já lista só os filmes. O histórico do
        // Telegram tem blocos de centenas de episódios seguidos (dezenas de páginas sem um filme).
        indexGridPage(channelId, channelTitle, fromMessageId)?.let { return it }
        val minSeconds = _uiState.value.minDurationMinutes * 60
        val items = ArrayList<com.ntv2.app.feature.media.domain.MediaItemSummary>()
        var cursor = fromMessageId
        var pages = 0
        var visible = 0
        while (true) {
            val page = fetchPage(channelId, channelTitle, query = "", fromMessageId = cursor)
            pages++
            items += page.items
            val pageVisible = page.items.count {
                (it.durationSeconds <= 0 || it.durationSeconds >= minSeconds) &&
                    it.mediaType != com.ntv2.app.feature.media.domain.MediaType.EPISODE
            }
            visible += pageVisible
            gridLog(
                "canal=$channelId página ${pages}: ${page.items.size} vídeos, $pageVisible na grade (total $visible)"
            )
            cursor = page.nextCursor
            if (cursor == 0L || visible >= pageSize || pages >= MAX_PAGES_PER_LOAD) break
        }
        return com.ntv2.app.feature.media.domain.MediaPage(items = items, nextCursor = cursor)
    }

    /**
     * Página da grade montada do índice: [pageSize] filmes a partir de [fromMessageId] (id do TDLib;
     * 0 = do mais novo), do post mais novo ao mais antigo. Na 1ª página entram antes os filmes
     * recém-postados que o índice ainda não tem (1ª página do Telegram). Null = canal sem índice.
     */
    private suspend fun indexGridPage(
        channelId: Long,
        channelTitle: String,
        fromMessageId: Long
    ): com.ntv2.app.feature.media.domain.MediaPage? {
        val idx = searchIndexRepository ?: return null
        if (!runCatching { idx.covers(channelId) }.getOrDefault(false)) return null
        val movies = runCatching { idx.allMovies(channelId) }.getOrDefault(emptyList())
        if (movies.isEmpty()) return null
        val start = if (fromMessageId == 0L) 0
            else movies.indexOfFirst { tdlibMessageId(it.videoMessageId) <= fromMessageId }.takeIf { it >= 0 } ?: movies.size
        val slice = movies.subList(start, minOf(start + pageSize, movies.size))
        val nextCursor = movies.getOrNull(start + pageSize)?.let { tdlibMessageId(it.videoMessageId) } ?: 0L
        val fromIndex = slice.map { it.toSummary(channelId, channelTitle) }
        val fresh = if (fromMessageId != 0L) emptyList() else {
            val known = movies.mapTo(HashSet()) { "${channelId}_${tdlibMessageId(it.videoMessageId)}" }
            runCatching { fetchPage(channelId, channelTitle, query = "", fromMessageId = 0L).items }
                .getOrDefault(emptyList())
                .filter { it.mediaId !in known && it.mediaType != com.ntv2.app.feature.media.domain.MediaType.EPISODE }
        }
        gridLog(
            "canal=$channelId índice: ${fromIndex.size} filmes (de ${start + 1}/${movies.size}) + ${fresh.size} novos do Telegram"
        )
        return com.ntv2.app.feature.media.domain.MediaPage(items = fresh + fromIndex, nextCursor = nextCursor)
    }

    /** Diagnóstico da grade no Logcat (tag NtvGrid); nos testes JVM o Log do Android não existe. */
    private fun gridLog(message: String) {
        runCatching { android.util.Log.i("NtvGrid", message) }
    }

    /** Página "de cima" do índice: os [pageSize] filmes logo antes (mais novos) de [anchor]. */
    private suspend fun indexNewerPage(
        channelId: Long,
        channelTitle: String,
        anchor: Long
    ): com.ntv2.app.feature.media.domain.MediaPage? {
        val idx = searchIndexRepository ?: return null
        if (!runCatching { idx.covers(channelId) }.getOrDefault(false)) return null
        val movies = runCatching { idx.allMovies(channelId) }.getOrDefault(emptyList())
        val at = movies.indexOfFirst { tdlibMessageId(it.videoMessageId) <= anchor }
        if (at <= 0) return com.ntv2.app.feature.media.domain.MediaPage(emptyList(), 0L)
        val slice = movies.subList(maxOf(0, at - pageSize), at)
        return com.ntv2.app.feature.media.domain.MediaPage(slice.map { it.toSummary(channelId, channelTitle) }, 0L)
    }

    private suspend fun fetchPage(
        channelId: Long,
        channelTitle: String,
        query: String,
        fromMessageId: Long,
        limit: Int = pageSize
    ) =
        if (query.isBlank()) {
            mediaRepository.fetchChannelVideos(channelId, channelTitle, fromMessageId, limit)
        } else {
            mediaRepository.searchChannelVideos(channelId, channelTitle, query, fromMessageId, limit)
        }

    /**
     * Fração para o botão "Continuar": > 0 só se há posição salva (é dela que o player retoma), em
     * 0.01..0.99; a duração vem do que o player gravou, então vale para card sem duração conhecida.
     */
    private suspend fun resumeFraction(mediaId: String): Float = withContext(ioDispatcher) {
        runCatching {
            val saved = progressStore.savedPositions(listOf(mediaId))[mediaId] ?: 0L
            // Duração do histórico: a fração assistida não serve aqui, ela não baixa ao rever um título.
            val duration = if (saved <= 0L) 0L
                else progressStore.history().firstOrNull { it.mediaId == mediaId }?.durationMs ?: 0L
            if (saved <= 0L) 0f
            else if (duration > 0L) (saved.toFloat() / duration).coerceIn(0.01f, 0.99f)
            else (progressStore.watchedFractions(listOf(mediaId))[mediaId] ?: 0.01f).coerceIn(0.01f, 0.99f)
        }.getOrDefault(0f)
    }

    /** Progresso gravado/limpo (ex.: ao sair do player): atualiza cards e Detalhes abertos. */
    private fun observeProgressChanges() {
        viewModelScope.launch {
            progressStore.changes.collect { mediaId ->
                val s = _uiState.value
                // Pela duração gravada (não a do card: fora da grade, ex. trilha Continuar, ela vinha 0 e
                // escondia o "Continuar" mesmo com o player retomando do ponto salvo).
                val progress = resumeFraction(mediaId)
                // Episódio de uma série já aberta: atualiza o "assistido"/"Faltam" ao voltar do player.
                val episodeFraction = if (mediaId in s.episodeProgress) {
                    withContext(ioDispatcher) {
                        runCatching { progressStore.watchedFractions(listOf(mediaId))[mediaId] }.getOrNull()
                    } ?: 0f
                } else null
                // Só o card que mudou: reprojetar a grade inteira (até 1000 cards + leitura de todo o
                // progresso) a cada gravação pesava na Main do Fire TV.
                _uiState.update { st ->
                    fun List<MediaCardUi>.patched() =
                        if (none { it.mediaId == mediaId }) this
                        else map { if (it.mediaId == mediaId) it.copy(progress = progress) else it }
                    st.copy(
                        progressOverrides = st.progressOverrides + (mediaId to progress),
                        episodeProgress = if (episodeFraction == null) st.episodeProgress
                        else st.episodeProgress + (mediaId to episodeFraction),
                        items = st.items.patched(),
                        sections = st.sections.map { sec ->
                            val p = sec.items.patched()
                            if (p === sec.items) sec else sec.copy(items = p)
                        }
                    )
                }
            }
        }
    }

    /** Observa o histórico: projeta a trilha "Continuar assistindo" e a lista completa do Histórico. */
    private fun observeContinueWatching() {
        viewModelScope.launch {
            // O índice pode carregar depois do histórico: as séries novas reagrupam a trilha.
            val seriesChanges = _uiState.map { it.series }.distinctUntilChanged { a, b -> a === b }
            kotlinx.coroutines.flow.combine(progressStore.observeHistory(), seriesChanges) { items, series -> items to series }.collect { (items, series) ->
                // O Room reemite o histórico a cada gravação de progresso (durante a reprodução): montar
                // os cards fora da Main e só recalcular recomendações quando o conjunto realmente mudar.
                val (cont, history) = withContext(computeDispatcher) {
                    continueEntries(items, episodeLookup(series)).map { it.toCard() } to
                        items.map {
                            com.ntv2.app.feature.media.presentation.state.HistoryEntryUi(
                                card = it.toContinueCard(),
                                completed = it.completed,
                                updatedAt = it.updatedAt
                            )
                        }
                }
                _uiState.update { it.copy(continueWatching = cont, history = history) }
                enrichContinueBackdrops(cont)
                val ids = items.mapTo(HashSet()) { it.mediaId }
                val genres = items.map { it.genres }
                if (ids != watchedIds || genres != historyGenresRaw) {
                    watchedIds = ids
                    historyGenresRaw = genres
                    recomputeRecommendations()
                }
            }
        }
    }

    /** Recalcula "Recomendados para você": gosto (fav+histórico) × catálogo do canal, sem repetir. */
    private var recommendJob: kotlinx.coroutines.Job? = null

    private fun recomputeRecommendations() {
        val taste = RecommendationEngine.buildTaste(favoriteGenresRaw, historyGenresRaw)
        // Canal de terceiros não mostra a trilha: não pontua o catálogo dele à toa.
        if (taste.isEmpty() || !_uiState.value.ownChannel) {
            recommendJob?.cancel()
            if (_uiState.value.recommendations.isNotEmpty()) _uiState.update { it.copy(recommendations = emptyList()) }
            return
        }
        // Só referências na Main (listas imutáveis); achatar/filtrar o catálogo vai para Default.
        val pages = channelOrder.map { channelItems[it].orEmpty() }
        val series = _uiState.value.series
        val favs = favoriteIdsSet
        val watched = watchedIds
        val day = java.time.LocalDate.now().toEpochDay() // varia por dia, estável durante o dia
        recommendJob?.cancel()
        recommendJob = viewModelScope.launch {
            // Várias fontes disparam em sequência (histórico, favoritos, página): espera assentar.
            delay(RECOMMEND_DEBOUNCE_MS)
            // Filmes (episódios NÃO entram soltos) + séries (uma por card, pôster único, como na grade).
            val movies = withContext(computeDispatcher) {
                pages.flatten().filter { it.mediaType != com.ntv2.app.feature.media.domain.MediaType.EPISODE }
            }
            if (movies.isEmpty() && series.isEmpty()) {
                if (_uiState.value.recommendations.isNotEmpty()) _uiState.update { it.copy(recommendations = emptyList()) }
                return@launch
            }
            // Pontuar todo o catálogo é trabalho pesado (parse de gêneros + ordenação): fora da Main.
            val ids = withContext(computeDispatcher) {
                val exclude = favs + watched
                val movieCandidates = movies.map { RecommendationEngine.Candidate(it.mediaId, RecommendationEngine.parseGenres(it.genres)) }
                val seriesCandidates = series.map {
                    RecommendationEngine.Candidate("series_${it.tmdbId}", it.genres.map { g -> g.trim().lowercase() }.toSet())
                }
                RecommendationEngine.recommend(taste, movieCandidates + seriesCandidates, exclude = exclude, limit = 20, seed = day)
            }
            val wanted = ids.toHashSet()
            val movieById = movies.filter { it.mediaId in wanted }.associateBy { it.mediaId }
            val seriesById = series.filter { "series_${it.tmdbId}" in wanted }.associateBy { "series_${it.tmdbId}" }
            val cards = ids.mapNotNull { id ->
                seriesById[id]?.toRecommendationCard() ?: movieById[id]?.toCard(0L)
            }
            _uiState.update { it.copy(recommendations = cards) }
        }
    }

    /** Série como card de recomendação: pôster único (2:3), não reproduzível. O clique é roteado
     *  para o overlay da série pela tela (mediaId com prefixo "series_"). */
    private fun com.ntv2.app.feature.media.domain.SeriesSummary.toRecommendationCard(): MediaCardUi =
        MediaCardUi(
            mediaId = "series_$tmdbId",
            channelId = _uiState.value.activeChannelId ?: 0L,
            channelName = _uiState.value.activeChannelName,
            title = title,
            caption = null,
            fileName = null,
            durationSeconds = 0,
            thumbnailPath = null,
            posterPath = posterUrl,
            coverAspectRatio = 0f,
            fileId = 0,
            backdropPath = backdropUrl,
            logoPath = logoUrl,
            genres = genres,
            year = year,
            ageRating = certification
        )

    /** Observa a Minha lista: ids (para o coração) e a trilha de cards. */
    private fun observeFavorites() {
        val repo = userLibraryRepository ?: return
        viewModelScope.launch {
            repo.observeFavoriteIds().collect { ids ->
                favoriteIdsSet = ids
                _uiState.update { it.copy(favoriteIds = ids) }
                recomputeRecommendations()
            }
        }
        viewModelScope.launch {
            repo.observeFavorites().collect { favs ->
                favoriteGenresRaw = favs.map { it.genres }
                _uiState.update { it.copy(myList = favs.map { f -> f.toCard() }) }
                recomputeRecommendations()
            }
        }
    }

    private fun FavoriteMedia.toCard(): MediaCardUi = MediaCardUi(
        mediaId = mediaId,
        channelId = channelId,
        channelName = channelTitle,
        title = title,
        caption = null,
        fileName = null,
        durationSeconds = durationSeconds,
        thumbnailPath = thumbnailPath,
        posterPath = posterPath,
        fileId = 0,
        progress = 0f
    )

    private fun toggleFavorite(media: MediaCardUi) {
        val repo = userLibraryRepository ?: return
        val details = mediaDetailsCache.get(media.mediaId)
        viewModelScope.launch {
            withContext(ioDispatcher) {
                runCatching {
                    repo.toggle(
                        FavoriteMedia(
                            mediaId = media.mediaId,
                            channelId = media.channelId,
                            channelTitle = media.channelName,
                            title = media.title,
                            posterPath = media.posterPath,
                            thumbnailPath = media.thumbnailPath,
                            durationSeconds = media.durationSeconds,
                            tmdbId = null,
                            genres = details?.genres,
                            addedAt = 0L
                        )
                    )
                }
            }
        }
    }

    /** Índice de episódios das séries atuais; refeito só quando a lista de séries muda. */
    @Volatile private var episodeLookupCache: Pair<List<com.ntv2.app.feature.media.domain.SeriesSummary>, EpisodeLookup>? = null

    private fun episodeLookup(series: List<com.ntv2.app.feature.media.domain.SeriesSummary>): EpisodeLookup {
        episodeLookupCache?.let { (s, lookup) -> if (s === series) return lookup }
        return EpisodeLookup(series).also { episodeLookupCache = series to it }
    }

    private fun episodeOf(mediaId: String): EpisodeRef? = episodeLookup(_uiState.value.series).find(mediaId)

    /** Série (tmdbId) do episódio, se ele estiver no índice do canal ativo; null para filme. */
    fun seriesIdOf(mediaId: String): Long? = episodeOf(mediaId)?.series?.tmdbId

    private fun ContinueEntry.toCard(): MediaCardUi {
        val ref = episode ?: return item.toContinueCard()
        val ep = ref.episode
        val series = ref.series
        val isWatchedEpisode = mediaId == item.mediaId
        return MediaCardUi(
            mediaId = mediaId,
            channelId = ep.channelId,
            channelName = ep.channelTitle,
            title = series.title,
            caption = null,
            fileName = null,
            durationSeconds = if (isWatchedEpisode && item.durationMs > 0L) (item.durationMs / 1_000L).toInt() else ep.durationSeconds,
            thumbnailPath = null,
            posterPath = series.posterUrl,
            fileId = 0,
            progress = progress,
            backdropPath = series.backdropUrl?.let { com.ntv2.app.core.ui.tmdbAtWidth(it, "w500") },
            thumbPath = series.thumbUrl,
            logoPath = series.logoUrl?.let { com.ntv2.app.core.ui.tmdbAtWidth(it, "w300") },
            genres = series.genres,
            ageRating = series.certification,
            seriesTmdbId = series.tmdbId,
            episodeLabel = if (ep.seasonNumber != null && ep.episodeNumber != null) "T${ep.seasonNumber} · E${ep.episodeNumber}" else null
        )
    }

    private fun WatchedItem.toContinueCard(): MediaCardUi {
        val durationSeconds = (durationMs / 1_000L).toInt()
        val progress = if (durationMs > 0L) (lastPositionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        return MediaCardUi(
            mediaId = mediaId,
            channelId = channelId,
            channelName = channelTitle,
            title = title,
            caption = null,
            fileName = null,
            durationSeconds = durationSeconds,
            thumbnailPath = thumbnailPath,
            posterPath = posterPath,
            fileId = 0,
            progress = progress,
            backdropPath = knownBackdrops[mediaId]
                ?: mediaDetailsCache.get(mediaId)?.backdropPath?.let { com.ntv2.app.core.ui.tmdbAtWidth(it, "w500") },
            thumbPath = knownThumbs[mediaId],
            logoPath = knownLogos[mediaId] ?: mediaDetailsCache.get(mediaId)?.logoPath
        )
    }

    /** O histórico não guarda o banner: busca no índice local os que não estão no cache de detalhes. */
    private fun enrichContinueBackdrops(cards: List<MediaCardUi>) {
        val idx = searchIndexRepository ?: return
        // Capa do Continuar: thumb oficial (já com o título) > backdrop + logo > frame > pôster.
        val missing = cards.filter { it.seriesTmdbId == null && it.thumbPath == null && (it.backdropPath == null || it.logoPath == null) }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            var changed = false
            for (c in missing) {
                val messageId = c.mediaId.substringAfterLast('_').toLongOrNull() ?: continue
                val m = runCatching { idx.movieByMessage(c.channelId, messageId) }.getOrNull() ?: continue
                m.backdropUrl?.let { knownBackdrops[c.mediaId] = com.ntv2.app.core.ui.tmdbAtWidth(it, "w500") }
                m.thumbUrl?.let { knownThumbs[c.mediaId] = it }
                m.logoUrl?.let { knownLogos[c.mediaId] = com.ntv2.app.core.ui.tmdbAtWidth(it, "w300") }
                changed = true
            }
            if (!changed) return@launch
            _uiState.update { s ->
                s.copy(continueWatching = s.continueWatching.map { c ->
                    c.copy(
                        backdropPath = c.backdropPath ?: knownBackdrops[c.mediaId],
                        thumbPath = c.thumbPath ?: knownThumbs[c.mediaId],
                        logoPath = c.logoPath ?: knownLogos[c.mediaId]
                    )
                })
            }
        }
    }

    /** Grava o título no histórico ao abrir (metadados denormalizados p/ Continuar/Histórico). */
    private fun recordOpened(media: MediaCardUi) {
        val genres = mediaDetailsCache.get(media.mediaId)?.genres
        viewModelScope.launch {
            withContext(ioDispatcher) {
                runCatching {
                    progressStore.recordOpened(
                        WatchedMediaMeta(
                            mediaId = media.mediaId,
                            channelId = media.channelId,
                            channelTitle = media.channelName,
                            title = media.title,
                            posterPath = media.posterPath,
                            thumbnailPath = media.thumbnailPath,
                            durationSeconds = media.durationSeconds,
                            genres = genres
                        )
                    )
                }
            }
        }
    }

    private fun projectSections(): Job {
        return viewModelScope.launch {
            val sections = computeSections()
            _uiState.update {
                it.copy(
                    sections = sections,
                    items = sections.flatMap { s -> s.items },
                    hasMore = sections.firstOrNull()?.hasMore ?: false,
                    hasPrevious = sections.firstOrNull()?.hasPrevious ?: false,
                    emptyState = emptyStateFor(sections)
                )
            }
        }
    }

    /** Monta as seções (canal ativo) aplicando o filtro de duração e o progresso salvo. */
    private suspend fun computeSections(): List<ChannelMediaSectionUi> {
        val minSeconds = _uiState.value.minDurationMinutes * 60
        // Cópia na Main: os mapas são mutados aqui (paginação/troca de canal); ler direto deles em
        // outra thread era condição de corrida.
        val order = channelOrder.toList()
        val itemsById = order.associateWith { channelItems[it] }
        val titles = order.associateWith { channelTitles[it] ?: "" }
        val more = order.associateWith { (channelCursors[it] ?: 0L) != 0L }
        val trimmed = headTrimmed.toSet()
        val visibleIds = itemsById.values.flatMap { list -> list.orEmpty().map { it.mediaId } }
        val savedPositions = withContext(ioDispatcher) { progressStore.savedPositions(visibleIds) }
        return withContext(computeDispatcher) {
            order.mapNotNull { id ->
                val items = itemsById[id] ?: return@mapNotNull null
                // Episódios de série não entram na grade de Filmes: vivem na aba Séries.
                // Duração 0 = desconhecida (MKV enviado como documento): não esconde.
                val filtered = items.filter {
                    (it.durationSeconds <= 0 || it.durationSeconds >= minSeconds) &&
                        it.mediaType != com.ntv2.app.feature.media.domain.MediaType.EPISODE
                }
                if (filtered.isEmpty()) return@mapNotNull null
                ChannelMediaSectionUi(
                    channelId = id,
                    channelName = titles[id] ?: "",
                    items = filtered.map { it.toCard(savedPositions[it.mediaId] ?: 0L) },
                    hasMore = more[id] ?: false,
                    hasPrevious = id in trimmed
                )
            }
        }
    }

    /** Contagens para explicar na tela por que o canal ativo não mostra filmes. */
    fun diagnoseEmpty(): com.ntv2.app.feature.media.presentation.state.EmptyDiagnostics {
        val state = _uiState.value
        val id = state.activeChannelId
        val items = id?.let { channelItems[it] }.orEmpty()
        val minSeconds = state.minDurationMinutes * 60
        val episodes = items.count { it.mediaType == com.ntv2.app.feature.media.domain.MediaType.EPISODE }
        val movies = items.filter { it.mediaType != com.ntv2.app.feature.media.domain.MediaType.EPISODE }
        val hidden = movies.count { it.durationSeconds in 1 until minSeconds }
        return com.ntv2.app.feature.media.presentation.state.EmptyDiagnostics(
            channelName = state.activeChannelName,
            loaded = items.size,
            hiddenByDuration = hidden,
            episodes = episodes,
            minDurationMinutes = state.minDurationMinutes,
            hasMore = id != null && (channelCursors[id] ?: 0L) != 0L,
            seriesCount = state.series.size
        )
    }

    private fun emptyStateFor(sections: List<ChannelMediaSectionUi>): MediaLibraryEmptyState? = when {
        currentChannelsCount == 0 -> MediaLibraryEmptyState.NoChannelsSelected
        sections.isEmpty() -> MediaLibraryEmptyState.NoVideosFound
        else -> null
    }

    /** mediaId do card do filme [tmdbId] no canal ativo (mesma conversão da grade única); null = fora do índice. */
    suspend fun movieMediaId(tmdbId: Long): String? {
        val idx = searchIndexRepository ?: return null
        val channelId = _uiState.value.activeChannelId ?: return null
        val movie = runCatching { idx.allMovies(channelId) }.getOrNull()?.firstOrNull { it.tmdbId == tmdbId } ?: return null
        return movie.toSummary(channelId, "").mediaId
    }

    /** Itens da Minha lista/Histórico podem não estar na grade carregada (cache de detalhes vazio):
     *  busca os metadados no índice local antes de abrir os Detalhes. */
    suspend fun ensureDetails(media: MediaCardUi) {
        // Entrada só com o básico (título/duração, vinda do histórico do "Continuar assistindo") não
        // conta: completa pelo índice, senão os Detalhes abriam sem sinopse, ano e elenco.
        val cached = mediaDetailsCache.get(media.mediaId)
        if (cached != null && !cached.synopsis.isNullOrBlank()) return
        val idx = searchIndexRepository
        val messageId = media.mediaId.substringAfterLast('_').toLongOrNull() ?: return
        val movie = idx?.let { runCatching { it.movieByMessage(media.channelId, messageId) }.getOrNull() }
        if (movie != null) {
            movie.toSummary(media.channelId, media.channelName)
                .copy(durationSeconds = media.durationSeconds)
                .toCard(0L)
            return
        }
        // Fora do índice (outro canal, ex. o backup NBR Play): o mesmo filme pelo título no catálogo;
        // senão, a própria mensagem do Telegram (a legenda pode trazer os metadados).
        // O título do card (do histórico) é o confiável: legenda antiga vem como "Título: X".
        val byTitle = idx?.let { runCatching { it.movieByTitle(media.title) }.getOrNull() }
        if (byTitle != null) {
            // Mesmo mediaId do card: o resumo do catálogo aponta para a mensagem do outro canal.
            byTitle.toSummary(media.channelId, media.channelName)
                .copy(mediaId = media.mediaId, durationSeconds = media.durationSeconds)
                .toCard(0L)
            return
        }
        val fromMessage = runCatching {
            mediaRepository.getVideoByMessage(media.channelId, media.channelName, messageId)
        }.getOrNull()
        // Só vale se a legenda trouxer algo além do básico (sem sinopse, mantém o que o card já tem).
        if (fromMessage != null && !fromMessage.synopsis.isNullOrBlank()) fromMessage.toCard(0L)
    }

    /** Detalhes ricos para a tela de Detalhes (lidos do cache por mediaId). */
    fun detailsFor(mediaId: String): MovieDetails? {
        val details = mediaDetailsCache.get(mediaId) ?: return null
        return if (details.logoPath != null && details.trailerUrl != null) details else details.withIndexLogo(mediaId)
    }

    /**
     * Item vindo do TDLib (grade, busca por mensagem, recomendados) não tem logo: as legendas do
     * canal não trazem o campo. Resolve pelo índice AQUI, e não na projeção do card, por duas
     * razões: a primeira página é projetada antes do índice terminar de baixar (ficaria sem logo
     * para sempre, porque a grade não é reprojetada), e assim a consulta acontece uma vez por tela
     * aberta em vez de uma por card.
     */
    private fun MovieDetails.withIndexLogo(mediaId: String): MovieDetails {
        val idx = searchIndexRepository ?: return this
        if (mediaId in logoLookedUp) return this
        val channelId = mediaId.substringBeforeLast('_').toLongOrNull() ?: return this
        if (!idx.loadedFor(channelId)) return this
        logoLookedUp += mediaId
        val summary = channelItems[channelId].orEmpty().firstOrNull { it.mediaId == mediaId }
        val messageId = mediaId.substringAfterLast('_').toLongOrNull()
        val logo = if (logoPath != null) null else runCatching {
            idx.logoFor(
                channelId = channelId,
                messageId = messageId,
                tmdbId = summary?.seriesTmdbId ?: summary?.tmdbId?.toLongOrNull()
            )
        }.getOrNull()
        // Trailer também vem do índice quando a legenda/catálogo não trouxe (filmes; episódios já
        // recebem o da série no resumo).
        val trailer = if (trailerUrl != null || summary?.mediaType == com.ntv2.app.feature.media.domain.MediaType.EPISODE) null
            else runCatching { idx.movieTrailerFor(channelId, messageId) }.getOrNull()
        if (logo == null && trailer == null) return this
        return copy(logoPath = logo ?: logoPath, trailerUrl = trailer ?: trailerUrl)
            .also { mediaDetailsCache.put(mediaId, it) }
    }

    /** "Porque você viu X": recomendações pelos gêneros DESTE título, dentro do catálogo do canal. */
    suspend fun recommendationsFor(mediaId: String, limit: Int = 12): List<MediaCardUi> {
        val seedGenres = RecommendationEngine.parseGenres(mediaDetailsCache.get(mediaId)?.genres)
        if (seedGenres.isEmpty()) return emptyList()
        val taste = seedGenres.associateWith { 1 }
        // Não passa pelo uiState: o filtro do perfil infantil precisa ser aplicado aqui.
        val kidsMax = kidsMaxRating?.first()
        // Copia na thread de quem chama (os mapas são da Main); a pontuação roda em Default.
        val summaries = channelOrder.flatMap { channelItems[it].orEmpty() }
            .filter { it.mediaType != com.ntv2.app.feature.media.domain.MediaType.EPISODE }
            .filter { kidsMax == null || com.ntv2.app.feature.media.domain.KidsFilter.allows(it.genres, it.ageRating, kidsMax) }
        if (summaries.isEmpty()) return emptyList()
        val ids = withContext(computeDispatcher) {
            val candidates = summaries.map { RecommendationEngine.Candidate(it.mediaId, RecommendationEngine.parseGenres(it.genres)) }
            RecommendationEngine.recommend(taste, candidates, exclude = setOf(mediaId), limit = limit)
        }
        val byId = summaries.associateBy { it.mediaId }
        return ids.mapNotNull { byId[it]?.toCard(0L) }
    }

    /** Remove itens repetidos pela chave estável ([MediaItemSummary.dedupKey]): filmes por
     *  `movie:{tmdb}`, episódios por `tv:{serie}:s{t}:e{e}`. Assim episódios da mesma série (que
     *  compartilham o TMDB da série) NÃO colapsam. Itens sem chave (ex.: Polemic) passam intactos. */
    private fun dedupByKey(items: List<MediaItemSummary>): List<MediaItemSummary> {
        val seen = HashSet<String>()
        return items.filter { val k = it.dedupKey; k == null || seen.add(k) }
    }

    private fun clearChannelData() {
        channelOrder.clear()
        channelTitles.clear()
        channelItems.clear()
        channelCursors.clear()
        loadingMore.clear()
        headTrimmed.clear()
        loadingPrevious.clear()
        pagingJobs.toList().forEach { it.cancel() }
        pagingJobs.clear()
    }

    private fun MediaItemSummary.toCard(savedPositionMs: Long): MediaCardUi {
        val totalMs = durationSeconds * 1_000L
        val progress = if (totalMs > 0L && savedPositionMs > 0L) {
            (savedPositionMs.toFloat() / totalMs).coerceIn(0f, 1f)
        } else {
            0f
        }
        // Popula o cache de detalhes para a tela de reprodução ler por mediaId. Logo e trailer achados
        // depois (pelo índice, ao abrir os Detalhes) são mantidos: regravar sem eles fazia o logo e o
        // botão Trailer sumirem na segunda abertura, e o índice não era consultado de novo.
        val previous = mediaDetailsCache.get(mediaId)
        mediaDetailsCache.put(
            mediaId,
            MovieDetails(
                title = title,
                posterPath = posterPath,
                synopsis = synopsis,
                year = year,
                director = director,
                audio = audio,
                genres = genres,
                originalTitle = originalTitle,
                backdropPath = backdropPath,
                logoPath = logoPath ?: previous?.logoPath,
                durationSeconds = durationSeconds,
                rating = rating,
                imdbRating = imdbRating,
                rtScore = rtScore,
                ageRating = ageRating,
                country = country,
                quality = quality,
                studio = studio,
                cast = cast,
                trailerUrl = trailerUrl ?: previous?.trailerUrl,
                category = category,
                collection = collection
            )
        )
        return toCardUi(progress, previous?.logoPath)
    }

    private fun MediaItemSummary.toCardUi(progress: Float, logoFallback: String?): MediaCardUi =
        MediaCardUi(
            mediaId = mediaId,
            channelId = channelId,
            channelName = channelTitle,
            title = title,
            caption = caption,
            fileName = fileName,
            durationSeconds = durationSeconds,
            thumbnailPath = thumbnailPath,
            posterPath = posterPath,
            coverAspectRatio = coverAspectRatio,
            fileId = fileId,
            // Filme em partes vem como documento (sem dimensões): a altura sai do texto de qualidade da legenda.
            videoHeight = height.takeIf { it > 0 } ?: com.ntv2.app.feature.media.domain.QualityText.heightOf(quality),
            progress = progress,
            partCount = partCount,
            thumbPath = thumbPath,
            logoPath = logoPath ?: logoFallback,
            backdropPath = backdropPath,
            year = year,
            ageRating = ageRating,
            genres = genres?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        )
}
