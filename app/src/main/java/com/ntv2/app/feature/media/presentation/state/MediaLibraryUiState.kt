package com.ntv2.app.feature.media.presentation.state

data class MediaCardUi(
    val mediaId: String,
    val channelId: Long,
    val channelName: String,
    val title: String,
    val caption: String?,
    val fileName: String?,
    val durationSeconds: Int,
    val thumbnailPath: String?,
    /** Pôster do post (retrato). Capa preferida sobre [thumbnailPath] (frame do vídeo). */
    val posterPath: String? = null,
    /** Proporção real (largura/altura) da capa; 0 = desconhecida (usa fallback no layout). */
    val coverAspectRatio: Float = 0f,
    val fileId: Int,
    /** Altura do vídeo (px) para exibir a resolução (4K/1080p/...); 0 se desconhecida. */
    val videoHeight: Int = 0,
    /** Fração assistida (0f..1f) para o indicador de progresso; 0 se não houver. */
    val progress: Float = 0f,
    /** Filme dividido em partes no Telegram: total (>= 2). 1 = arquivo único. */
    val partCount: Int = 1,
    /** Banner (horizontal) do filme, quando conhecido; preferido nos cards 16:9 de "Continuar assistindo". */
    val backdropPath: String? = null,
    /** Capa horizontal oficial (fanart.tv); nos cards 16:9 vem antes do [backdropPath]. */
    val thumbPath: String? = null,
    /** Logo do título (PNG transparente), desenhado sobre o [backdropPath] quando não há [thumbPath]. */
    val logoPath: String? = null,
    /** Gêneros (só nos cards da grade única), para as trilhas por gênero da home. */
    val genres: List<String> = emptyList(),
    /** Ano e classificação ("Livre", "14"), para a linha de dados do destaque da home. */
    val year: Int? = null,
    val ageRating: String? = null,
    /** Card de "Continuar assistindo" de uma série: [mediaId] é o episódio a tocar, [title] o da série. */
    val seriesTmdbId: Long? = null,
    /** "T1 · E3" do episódio a tocar (só com [seriesTmdbId]). */
    val episodeLabel: String? = null
) {
    /** Identidade do card na trilha: a da série não muda quando o episódio avança. */
    val continueKey: String get() = seriesTmdbId?.let { "series_$it" } ?: mediaId
}

/** Uma linha do Histórico: card + se foi concluído + quando foi atualizado (para agrupar por dia). */
data class HistoryEntryUi(
    val card: MediaCardUi,
    val completed: Boolean,
    val updatedAt: Long
)

data class ChannelMediaSectionUi(
    val channelId: Long,
    val channelName: String,
    val items: List<MediaCardUi>,
    val hasMore: Boolean = false,
    /** O topo foi descartado (teto de itens): há páginas mais novas a buscar ao subir. */
    val hasPrevious: Boolean = false
)

/** Aba de tipo de conteúdo da biblioteca (canal ativo). */
/** ALL = grade única do índice (filmes + séries); só em canal coberto pelo índice. */
enum class LibraryTab { ALL, MOVIES, SERIES }

/** Por que a biblioteca do canal ativo está vazia (contagens do que foi carregado e do que foi filtrado). */
data class EmptyDiagnostics(
    val channelName: String,
    /** Mídias que o canal devolveu (antes de qualquer filtro). */
    val loaded: Int,
    /** Escondidas pelo filtro de duração mínima. */
    val hiddenByDuration: Int,
    /** Episódios de série (ficam na aba Séries, não na grade de Filmes). */
    val episodes: Int,
    val minDurationMinutes: Int,
    /** Ainda há páginas a carregar no canal. */
    val hasMore: Boolean,
    val seriesCount: Int
)

sealed interface MediaLibraryEmptyState {
    data object NoChannelsSelected : MediaLibraryEmptyState
    data object NoVideosFound : MediaLibraryEmptyState
    data object NoSearchResults : MediaLibraryEmptyState
    /** O canal tem mídia, mas nada dentro da classificação do perfil infantil ativo. */
    data object NothingForKids : MediaLibraryEmptyState
}

data class MediaNavigationPayload(
    val mediaId: String,
    val fileId: Int,
    val title: String,
    val channelName: String,
    val durationSeconds: Int,
    val fileName: String?,
    val thumbnailPath: String?
)

/** Canal disponível para escolher como ativo (picker do botão Canais). */
data class ChannelChipUi(
    val id: Long,
    val title: String,
    val avatarPath: String? = null
)

enum class SearchFilterKind { GENRE, YEAR, ACTOR, DIRECTOR }

enum class SearchTypeFilter(val label: String) { ALL("Todos"), MOVIES("Filmes"), SERIES("Séries") }

/** Filtros combináveis da busca. Gêneros: a mídia precisa ter TODOS os marcados; anos: qualquer um deles. [type] sozinho não lista nada: precisa de texto, gênero ou ano. */
data class SearchFilters(
    val type: SearchTypeFilter = SearchTypeFilter.ALL,
    val genres: Set<String> = emptySet(),
    val years: Set<Int> = emptySet(),
    /** Ator (nome do elenco do índice); séries não têm elenco no índice, então só filmes casam. */
    val actor: String? = null,
    /** Diretor (dos Detalhes). */
    val director: String? = null,
    /** Nota mínima do IMDb (0-10) e do Rotten Tomatoes (0-100). */
    val minImdb: Double? = null,
    val minRt: Int? = null
) {
    /** Gênero ou ano ativos: listam mídias mesmo sem texto digitado. */
    val hasAttribute: Boolean get() = genres.isNotEmpty() || years.isNotEmpty() || actor != null ||
        director != null || minImdb != null || minRt != null
    val isActive: Boolean get() = hasAttribute || type != SearchTypeFilter.ALL
    val label: String get() = (listOfNotNull(actor, director?.let { "Direção: $it" }) + genres + years.map { it.toString() } +
        listOfNotNull(minImdbLabel, minRtLabel)).joinToString(" • ")
    val minImdbLabel: String? get() = minImdb?.let { "IMDb ${"%.0f".format(it)}+" }
    val minRtLabel: String? get() = minRt?.let { "RT $it%+" }
    val attrs: com.ntv2.app.feature.media.data.index.AttrFilter
        get() = com.ntv2.app.feature.media.data.index.AttrFilter(director, minImdb, minRt)
}

data class SearchFilterOptions(
    val genres: List<String> = emptyList(),
    val years: List<Int> = emptyList(),
    /** O índice traz notas do IMDb / Rotten Tomatoes (senão o filtro de nota não aparece). */
    val hasImdb: Boolean = false,
    val hasRt: Boolean = false
) {
    val isAvailable: Boolean get() = genres.isNotEmpty() || years.isNotEmpty()
}

/** Busca por filtro (chip dos Detalhes): lista as mídias do canal com esse gênero/ano. */
data class SearchFilter(val kind: SearchFilterKind, val value: String)

data class MediaLibraryUiState(
    /** Filtros da busca (botão de filtro / chips dos Detalhes); combinam com o texto digitado. */
    val searchFilters: SearchFilters = SearchFilters(),
    /** Gêneros e anos disponíveis no índice do canal ativo (vazio = sem índice → sem filtro). */
    val searchFilterOptions: SearchFilterOptions = SearchFilterOptions(),
    /** Quantos filmes do canal têm o ator filtrado (chip "Ator • N filmes"). */
    val searchActorCount: Int = 0,
    val searchQuery: String = "",
    val minDurationMinutes: Int = 15,
    val sections: List<ChannelMediaSectionUi> = emptyList(),
    /** Grade plana do canal ativo (novo layout). */
    val items: List<MediaCardUi> = emptyList(),
    /** Aba de conteúdo ativa (Filmes/Séries). */
    val libraryTab: LibraryTab = LibraryTab.MOVIES,
    /** Séries do canal ativo (índice v2); vazio = sem séries → esconde a aba Séries. */
    val series: List<com.ntv2.app.feature.media.domain.SeriesSummary> = emptyList(),
    /** Grade única (aba Tudo): filmes e séries do índice, do post mais novo ao mais antigo. */
    val homeGrid: List<MediaCardUi> = emptyList(),
    /** Trilha "Continuar assistindo" (histórico não concluído, mais recente primeiro). */
    val continueWatching: List<MediaCardUi> = emptyList(),
    /** Trilha "Minha lista" (favoritos, mais recente primeiro). */
    val myList: List<MediaCardUi> = emptyList(),
    /** Ids favoritados — para marcar o coração nos cards/detalhes. */
    val favoriteIds: Set<String> = emptySet(),
    /** Histórico completo (assistidos + em andamento), mais recente primeiro. */
    val history: List<HistoryEntryUi> = emptyList(),
    /** Trilha "Recomendados para você" (por gênero, do histórico + favoritos). */
    val recommendations: List<MediaCardUi> = emptyList(),
    /** Resultados próprios da busca; não substituem a grade principal. */
    val searchResults: List<MediaCardUi> = emptyList(),
    /** Séries encontradas na busca (índice v2); abrem o overlay de temporadas/episódios. */
    val searchSeries: List<com.ntv2.app.feature.media.domain.SeriesSummary> = emptyList(),
    /** Progresso (0..1) por mediaId de episódio das séries da busca, para os indicadores das linhas. */
    val episodeProgress: Map<String, Float> = emptyMap(),
    val hasMore: Boolean = false,
    val hasPrevious: Boolean = false,
    /** Incrementa a cada conclusão de "carregar mais" (sucesso ou falha) — sinal p/ a UI reagir
     *  mesmo quando o tamanho da lista não muda (teto de itens atingido). */
    val loadMoreNonce: Int = 0,
    val activeChannelId: Long? = null,
    val activeChannelName: String = "",
    val enabledChannels: List<ChannelChipUi> = emptyList(),
    /** Exibir capas (pôsteres/thumbs) — toggle das Configurações. */
    val showCovers: Boolean = true,
    /** Animação do card enquanto a capa carrega (escolhida nas Configurações). */
    val cardLoadingStyle: com.ntv2.app.core.ui.CardLoadingStyle = com.ntv2.app.core.ui.CardLoadingStyle.DEFAULT,
    /** Animações ligadas nas Configurações (também vale para a animação do card). */
    val animationsEnabled: Boolean = true,
    /** Exibir fotos do elenco na tela de detalhes — toggle das Configurações. */
    val castPhotos: Boolean = true,
    /** Prévia de trailer nos detalhes: configuração local E flag remota (reavaliada ao abrir os detalhes). */
    val trailerPreviewEnabled: Boolean = true,
    val isLoading: Boolean = false,
    /** "Puxar para atualizar" em andamento (a grade continua na tela até chegar a nova). */
    val isRefreshing: Boolean = false,
    /** Próxima página da grade sendo buscada (botão "Carregar mais" em carregamento). */
    val isLoadingMore: Boolean = false,
    /** Resolvendo o vídeo (card do índice) antes de abrir o player — feedback no botão Assistir. */
    val isOpeningVideo: Boolean = false,
    /** Falha ao resolver/abrir o vídeo — feedback de erro no botão Assistir. */
    val openVideoFailed: Boolean = false,
    /** Por que falhou (ex.: faltam partes do filme); null = mensagem genérica no botão. */
    val openVideoFailureText: String? = null,
    val isSearchPending: Boolean = false,
    val isSearchLoading: Boolean = false,
    /** A última busca falhou (rede, Telegram ou backend): a tela avisa em vez de mostrar "nada para". */
    val isSearchFailed: Boolean = false,
    /** Há mais páginas de busca para carregar (paginação infinita). */
    val searchHasMore: Boolean = false,
    /** Carregando a próxima página de resultados da busca. */
    val isSearchLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val emptyState: MediaLibraryEmptyState? = null,
    val lastFocusedMediaId: String? = null,
    val returnToDetailsMediaId: String? = null,
    // Card completo dos Detalhes que abriram o player (resultados da busca não estão em items).
    val returnToDetailsMedia: MediaCardUi? = null,
    /** Progresso atualizado (0..1) por mediaId, gravado depois que o card foi montado (ex.: ao sair
     *  do player). Os Detalhes usam isto para mostrar Continuar/Recomeçar sem reabrir. */
    val progressOverrides: Map<String, Float> = emptyMap(),
    /** Temporada escolhida por série (tmdbId) nos detalhes; ausente = a do próximo episódio. */
    /** Canal ativo coberto pelo catálogo (pôsteres TMDB 2:3): a grade usa cards de altura igual. */
    val catalogChannel: Boolean = false,
    val seriesSeason: Map<Long, Int> = emptyMap(),
    /** Episódio (mediaId) aberto por último em cada série (tmdbId), pelo histórico. */
    val seriesLastWatched: Map<Long, String> = emptyMap(),
    val focusRestoreNonce: Long = 0,
    val pendingNavigation: MediaNavigationPayload? = null
) {
    /**
     * Canal do catálogo próprio (NBRlib ou o backup NBR Play): só nele aparecem "Continuar assistindo" e
     * "Recomendados para você". Canal de terceiros mostra só a grade.
     */
    val ownChannel: Boolean get() = catalogChannel || activeChannelId in OWN_CHANNELS
}

/** NBRlib e NBR Play: pelo id, porque o NBRlib sem índice e o backup não são [MediaLibraryUiState.catalogChannel]. */
private val OWN_CHANNELS = setOf(-1003819811669L, -1004483833987L)

/** Vídeo do NBRlib ou do NBR Play, pelo canal do [MediaCardUi.mediaId] ("canal_mensagem"). */
val MediaCardUi.fromOwnChannel: Boolean get() = mediaId.substringBeforeLast('_').toLongOrNull() in OWN_CHANNELS
