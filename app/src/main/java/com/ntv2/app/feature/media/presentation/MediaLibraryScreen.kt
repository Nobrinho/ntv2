package com.ntv2.app.feature.media.presentation

import com.ntv2.app.core.ui.brandMeshBackdrop
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.ntv2.app.core.ui.LocalFocusRestoreSignal
import com.ntv2.app.core.ui.tour.TourTip
import com.ntv2.app.core.ui.tour.TourTipHere
import com.ntv2.app.core.ui.tour.TourTarget
import com.ntv2.app.core.ui.tour.tourTarget
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import com.ntv2.app.core.ui.BrandButton
import com.ntv2.app.core.ui.BrandButtonLabel
import com.ntv2.app.core.ui.BrandButtonStyle
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.MainBottomNav
import com.ntv2.app.core.ui.MainTab
import com.ntv2.app.core.ui.NavRail
import com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import com.ntv2.app.feature.media.presentation.state.fromOwnChannel
import com.ntv2.app.feature.media.presentation.state.MediaLibraryEmptyState
import com.ntv2.app.feature.media.presentation.viewmodel.MediaLibraryAction
import com.ntv2.app.feature.media.presentation.viewmodel.MediaLibraryViewModel

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MediaLibraryScreen(
    viewModel: MediaLibraryViewModel,
    openSearchRequest: Int = 0,
    onSearchRequestConsumed: () -> Unit = {},
    refreshRequest: Int = 0,
    onRefreshRequestConsumed: () -> Unit = {},
    /** `ntv_id` de título a abrir (aviso da conta); a tela consome e zera. */
    openTitleRequest: kotlinx.coroutines.flow.MutableStateFlow<String?>? = null,
    lowRamPlaybackWarnings: Boolean,
    onOpenSettings: () -> Unit,
    onOpenPlaybackPlaceholder: (
        mediaId: String,
        fileId: Int,
        title: String,
        channelName: String,
        durationSeconds: Int,
        fileName: String?,
        thumbnailPath: String?
    ) -> Unit
) {
    // Estado completo: lido só dentro do bloco da busca. O resto da tela lê uma fatia sem os campos
    // que mudam a cada tecla da busca; antes cada tecla reexecutava o corpo inteiro desta tela
    // (dezenas de efeitos e lambdas), mesmo com a biblioteca coberta pelo overlay.
    val fullState = viewModel.uiState.collectAsStateWithLifecycle()
    val state by remember(fullState) {
        androidx.compose.runtime.derivedStateOf { fullState.value.withoutSearchTyping() }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val initialActionsFocus = remember { FocusRequester() }
    // Botão principal do painel de vazio/erro: alvo do → no rail (sem grade, não há outro destino).
    val statusFocus = remember { FocusRequester() }
    // Mapa comum (não observável): com mutableStateMapOf cada card novo que entrava na rolagem
    // gravava no mapa e invalidava o escopo de TODOS os cards visíveis que o tinham lido.
    val cardFocusRequesters = remember { HashMap<String, FocusRequester>() }
    // Teclado de busca próprio (D-pad) e picker de canal ativo — overlays na tela.
    var searching by remember { mutableStateOf(false) }
    var channelPicker by remember { mutableStateOf(false) }
    var durationPicker by remember { mutableStateOf(false) }
    // Minha lista + Histórico (TV, pelo rail) e "Meu" (celular, aba com segmented): overlays sobre a
    // biblioteca. Saveable: ao abrir os Detalhes pela Minha lista (e ir ao player), fechar os
    // Detalhes volta para a Minha lista, na aba e no card de onde se saiu.
    var showHistory by remember { mutableStateOf(false) }
    var shelfTab by rememberSaveable { mutableStateOf(ShelfTab.MyList) }
    var myListReturnMediaId by rememberSaveable { mutableStateOf<String?>(null) }
    var showMyStuff by remember { mutableStateOf(false) }
    // Card selecionado para a tela de Detalhes (overlay estilo Netflix/Prime).
    var detailsMedia by remember { mutableStateOf<MediaCardUi?>(null) }
    // Conta os ON_RESUME (ex.: voltou do player) para reler o progresso dos Detalhes abertos.
    var resumeCount by remember { mutableIntStateOf(0) }
    // Série aberta na busca (overlay de temporadas/episódios).
    // Série aberta: guardamos só o tmdbId (rememberSaveable sobrevive à ida ao player) e derivamos a
    // SeriesSummary de state.series/searchSeries (o ViewModel persiste no backstack). Assim, ao
    // voltar do player, a tela de detalhes da SÉRIE reabre (em vez de detalhes de filme).
    var openSeriesTmdbId by rememberSaveable { mutableStateOf(-1L) }
    val seriesDetails = remember(openSeriesTmdbId, state.series, state.searchSeries) {
        if (openSeriesTmdbId < 0L) null
        else (state.series + state.searchSeries).firstOrNull { it.tmdbId == openSeriesTmdbId }
    }
    // Origem do overlay de série: true = veio da busca (ao fechar, reabre a busca); false = grade.
    // Saveable: sobrevive à ida ao player, senão a série aberta pela busca fechava na grade.
    var seriesFromSearch by rememberSaveable { mutableStateOf(false) }
    // Último card de série focado (para devolver o foco ao voltar do overlay na TV).
    var lastFocusedSeriesId by remember { mutableStateOf<String?>(null) }
    // TV: resultado da busca que abriu os Detalhes. Ao fechar os Detalhes, a busca reabre com a
    // mesma consulta e o foco volta nesse resultado (redigitar pelo D-pad é caro).
    // Saveable: sobrevive à ida ao player (a Biblioteca sai da composição durante a reprodução).
    // Rolagem da busca do celular: fica aqui porque a busca sai da tela enquanto os detalhes estão abertos.
    var touchSearchGrid by remember { mutableStateOf(androidx.compose.foundation.lazy.grid.LazyGridState()) }
    var searchReturnMediaId by rememberSaveable { mutableStateOf<String?>(null) }
    // Controle de foco do "Carregar mais": ao clicar, o card sai da árvore quando os itens chegam
    // e o foco se perde (direcional depois "pula" pro último). Movemos o foco de forma explícita.
    val loadMoreFocus = remember { FocusRequester() }
    var loadMoreRequested by remember { mutableStateOf(false) }
    // Fronteira antes do load: guardamos o último item conhecido para achar o 1º novo por
    // identidade (robusto ao corte do topo pelo teto de itens).
    var lastIdBeforeLoad by remember { mutableStateOf<String?>(null) }
    val gridState = rememberLibraryGridState()
    // Canal cuja 1ª página já foi posicionada no topo. A grade guarda a rolagem entre canais; sem
    // isso, trocar de canal abria o novo na altura em que o anterior estava (e já disparava o
    // "carregar mais" do novo canal, parecendo continuar a página anterior).
    var topAlignedChannel by remember { mutableStateOf<Long?>(null) }
    val adaptive = rememberAdaptiveLayoutInfo()
    val scope = rememberCoroutineScope()
    // Último card focado. NÃO é estado observável: guardar no ViewModel a cada movimento do D-pad
    // recompunha a tela inteira (travava em TVs fracas). Só vai ao ViewModel ao abrir um card.
    val lastFocusedCard = remember { arrayOfNulls<String>(1) }
    val firstEntry = remember { booleanArrayOf(true) }
    // Foco estava no rail (e não num card)? Usado ao cancelar o "Fechar o aplicativo?".
    val focusInRail = remember { booleanArrayOf(false) }
    val headerChannelFocus = remember { FocusRequester() }
    val headerDurationFocus = remember { FocusRequester() }
    val railSettingsFocus = remember { FocusRequester() }
    // Saiu pelo botão "Config" do rail: ao voltar, o foco retorna a ele (e não ao último card).
    var returnToSettingsButton by rememberSaveable { mutableStateOf(false) }
    // "Escolher canal" aberto pelo chip do topo: ao fechar com Voltar, o foco volta ao chip.
    var pickerFromHeader by remember { mutableStateOf(false) }
    val restoreSignal = LocalFocusRestoreSignal.current
    // Destaque da home (TV): foco inicial nele uma vez, e o Voltar abaixo dele rola ao topo e o foca.
    val heroFocus = remember { FocusRequester() }
    var heroFocused by remember { mutableStateOf(false) }
    var heroAutoFocused by rememberSaveable { mutableStateOf(false) }
    // Assistir pelo destaque: o player volta pelos Detalhes, e a Biblioteca sai da composição nesse meio
    // tempo (o detailsReturnTrack se perde). Ao fechar os Detalhes, o foco volta ao destaque.
    var heroReturn by rememberSaveable { mutableStateOf(false) }
    // "Continuar assistindo" toca direto: card (continueKey) aberto, para o player voltar a ele, sem Detalhes.
    var continueOpening by rememberSaveable { mutableStateOf<String?>(null) }
    var continueFailed by remember { mutableStateOf<String?>(null) }
    // Preenchido só quando esta tela voltou do player; até o foco voltar ao card, a grade não o disputa.
    var continueReturn by remember { mutableStateOf(continueOpening) }
    var heroShown by remember { mutableStateOf(false) }
    // Alguma tecla já foi apertada nesta tela: o foco automático no destaque não disputa com o usuário.
    val userKeyPressed = remember { booleanArrayOf(false) }

    // Canal com índice: uma grade só (a do índice) nas 3 abas, filtrada por filme/série, sem paginação.
    // A duração mínima vale como na grade paginada (card sem duração conhecida fica). Canal sem índice
    // segue com a lista paginada do Telegram. O foco usa sempre a grade exibida.
    // Trilha da Biblioteca: só o que é do catálogo próprio (o Histórico e a aba Meu mostram tudo).
    val continueRow = remember(state.continueWatching, state.ownChannel) {
        if (state.ownChannel) state.continueWatching.filter { it.fromOwnChannel } else emptyList()
    }
    val unified = state.catalogChannel && state.homeGrid.isNotEmpty()
    val homeItems = remember(state.homeGrid, state.minDurationMinutes) {
        val min = state.minDurationMinutes * 60
        state.homeGrid.filter { it.durationSeconds <= 0 || it.durationSeconds >= min }
    }
    val tabItems = remember(homeItems, state.libraryTab) {
        when (state.libraryTab) {
            com.ntv2.app.feature.media.presentation.state.LibraryTab.ALL -> homeItems
            com.ntv2.app.feature.media.presentation.state.LibraryTab.MOVIES -> homeItems.filterNot { it.isSeries }
            com.ntv2.app.feature.media.presentation.state.LibraryTab.SERIES -> homeItems.filter { it.isSeries }
        }
    }
    val gridItems = if (unified) tabItems else state.items

    // Poda o mapa de FocusRequester quando a lista encolhe/troca (canal novo, teto de cards): sem
    // isto ele só crescia durante a sessão. Cards ainda na lista mantêm o mesmo requester.
    LaunchedEffect(gridItems, state.series) {
        if (cardFocusRequesters.size > gridItems.size + state.series.size + 64) {
            val alive = HashSet<String>(gridItems.size + state.series.size)
            gridItems.mapTo(alive) { it.mediaId }
            state.series.mapTo(alive) { "series_${it.tmdbId}" }
            cardFocusRequesters.keys.retainAll(alive)
        }
    }

    // Devolve o foco a um card (rola até ele se preciso); sem cards, vai para a barra de ações.
    fun focusCard(mediaId: String?) {
        scope.launch {
            val items = gridItems
            val id = mediaId?.takeIf { wanted -> items.any { it.mediaId == wanted } }
                ?: items.firstOrNull()?.mediaId
            val index = items.indexOfFirst { it.mediaId == id }
            val visible = gridState.visibleItems
            if (id != null && index >= 0 && visible.none { it.key == id }) {
                // Índice na grade = índice no catálogo + itens antes dos cards (cabeçalho com as trilhas).
                val shift = visible.firstNotNullOfOrNull { v ->
                    items.indexOfFirst { it.mediaId == v.key }.takeIf { it >= 0 }?.let { v.index - it }
                } ?: 0
                gridState.scrollToItem(index + shift)
            }
            // Espera o overlay (que prende o foco) sair da árvore antes de pedir o foco.
            withFrameNanos { }
            withFrameNanos { }
            val ok = id?.let { cardFocusRequesters[it] }
                ?.let { r -> runCatching { r.requestFocus() }.isSuccess } ?: false
            if (!ok) runCatching { initialActionsFocus.requestFocus() }
        }
    }

    // Card das trilhas do topo ("Continuar assistindo"/"Recomendados") que abriu os Detalhes.
    var detailsReturnTrack by remember { mutableStateOf<String?>(null) }
    // Mesma ideia para a série aberta por uma trilha: ao fechar, o foco volta ao card da trilha.
    var seriesReturnTrack by remember { mutableStateOf<String?>(null) }
    val trackFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    // Devolve o foco ao card da trilha: as trilhas são o cabeçalho da grade (item 0), então rola ao
    // topo se ele saiu da tela. Se o card sumiu da trilha (ex.: terminou o filme), cai na grade.
    // Keys dos blocos do topo, na ordem (atualizadas a cada composição da grade).
    var currentHeaderKeys = remember { emptyList<String>() }
    // Índice do bloco da trilha ("cw_"/"rec_"...) na grade; 0 se não achar.
    fun headerBlockIndex(trackKey: String): Int {
        val wanted = GRID_BLOCK_PREFIX + trackKey.substringBefore('_')
        return currentHeaderKeys.indexOf(wanted).coerceAtLeast(0)
    }

    // [holdFrames] > 0: segura o foco no destaque por esses quadros (a grade ainda se reorganiza e o
    // devolve ao rail), parando se o usuário apertar uma tecla ou já tiver ido para um card.
    fun focusHero(holdFrames: Int = 0) {
        scope.launch {
            runCatching { gridState.scrollToItem(0) }
            repeat(maxOf(6, holdFrames)) { i ->
                withFrameNanos { }
                if (holdFrames > 0 && (userKeyPressed[0] || (!focusInRail[0] && lastFocusedCard[0] != null))) return@launch
                if (heroFocused) { if (i >= holdFrames) return@launch } else runCatching { heroFocus.requestFocus() }
            }
        }
    }

    // [holdFrames] > 0: insiste no foco por esses quadros (a tela do player, ainda saindo, o tomava de volta).
    fun focusTrackCard(trackKey: String, mediaId: String, holdFrames: Int = 0, onDone: () -> Unit = {}) {
        scope.launch {
            // Trilha fora da tela: rola até o bloco dela (o requester do card só existe composto).
            val block = headerBlockIndex(trackKey)
            if (gridState.visibleItems.none { it.index == block }) {
                runCatching { gridState.scrollToItem(block) }
            }
            var ok = false
            repeat(maxOf(12, holdFrames)) { i ->
                if ((ok && i >= holdFrames) || userKeyPressed[0] && holdFrames > 0) return@repeat
                withFrameNanos { }
                ok = trackFocusRequesters[trackKey]?.let { r -> runCatching { r.requestFocus() }.isSuccess } ?: false
            }
            if (!ok) focusCard(mediaId)
            onDone()
        }
    }

    // Voltou do player aberto pelo "Continuar assistindo": foco no mesmo card.
    LaunchedEffect(Unit) {
        val key = continueReturn ?: return@LaunchedEffect
        continueOpening = null
        // O id do vídeo levaria o foco ao mesmo filme na grade, lá embaixo.
        viewModel.onAction(MediaLibraryAction.VideoFocused("cw_$key"))
        viewModel.onAction(MediaLibraryAction.ConsumeReturnToDetails)
        focusTrackCard("cw_$key", key, holdFrames = 60) { continueReturn = null }
    }
    // Desistiu enquanto o vídeo era localizado: não deixa o player abrir depois.
    fun cancelContinueOpening() {
        continueOpening = null
        viewModel.onAction(MediaLibraryAction.ConsumeReturnToDetails)
        viewModel.onAction(MediaLibraryAction.DetailsClosed(state.lastFocusedMediaId.orEmpty()))
    }

    // Detalhes na tela (abriu, trocou de título ou voltou do player): relê o progresso salvo, para o
    // "Continuar" bater com o ponto de onde o player retoma — venha a série/filme de onde vier (grade,
    // busca, recomendação, trilha Continuar).
    LaunchedEffect(openSeriesTmdbId, seriesDetails != null, resumeCount) {
        seriesDetails?.let { viewModel.onAction(MediaLibraryAction.OpenSeries(it)) }
    }
    LaunchedEffect(detailsMedia?.mediaId, resumeCount) {
        detailsMedia?.let { viewModel.onAction(MediaLibraryAction.RefreshDetailsProgress(it.mediaId)) }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeCount++
                viewModel.onAction(MediaLibraryAction.ScreenResumed)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Foca a barra de busca ao entrar e ao fechar o teclado (não abre teclado sozinho).
    // Ao voltar de outra tela com um card já aberto antes, quem restaura o foco é o
    // focusRestoreNonce (no card); aqui não disputa com ele.
    LaunchedEffect(searching) {
        if (searching) return@LaunchedEffect
        val restoring = firstEntry[0] && (state.lastFocusedMediaId != null || returnToSettingsButton)
        firstEntry[0] = false
        if (!restoring) runCatching { initialActionsFocus.requestFocus() }
    }
    // Voltou das Configurações abertas pelo rail: foco no botão Config.
    LaunchedEffect(Unit) {
        if (returnToSettingsButton) {
            withFrameNanos { }
            withFrameNanos { }
            returnToSettingsButton = false
            if (runCatching { railSettingsFocus.requestFocus() }.isFailure) {
                runCatching { initialActionsFocus.requestFocus() }
            }
        }
    }
    // Troca de aba (Filmes/Séries): move o foco para a nova grade (senão fica preso no chip na TV).
    // Pula a 1ª composição para não disputar com o foco de entrada (busca/rail).
    val tabInitialized = remember { mutableStateOf(false) }
    LaunchedEffect(state.libraryTab) {
        if (!tabInitialized.value) { tabInitialized.value = true; return@LaunchedEffect }
        if (searching || detailsMedia != null || seriesDetails != null) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (heroShown) focusHero() else focusCard(lastFocusedCard[0])
    }

    // Cancelou o "Fechar o aplicativo?": volta ao card (ou ao rail) onde o foco estava.
    // Entrada na tela (TV): o foco começa no destaque, uma vez por sessão da tela.
    LaunchedEffect(heroShown) {
        if (!heroShown || heroAutoFocused || userKeyPressed[0] || continueReturn != null) return@LaunchedEffect
        heroAutoFocused = true
        // O destaque entra quando o índice carrega, depois do foco de entrada (rail).
        focusHero(holdFrames = 60)
    }
    // Abrir o vídeo pelo destaque falhou (sem player, sem Detalhes): esquece a volta ao destaque.
    LaunchedEffect(state.openVideoFailed) {
        if (state.openVideoFailed) heroReturn = false
        // Falhou pelo "Continuar assistindo": o aviso aparece no próprio card.
        continueFailed = if (state.openVideoFailed) continueOpening else null
        if (state.openVideoFailed) continueOpening = null
    }

    LaunchedEffect(restoreSignal) {
        if (restoreSignal == 0 || searching || detailsMedia != null || channelPicker || durationPicker) return@LaunchedEffect
        if (focusInRail[0]) {
            withFrameNanos { }
            runCatching { initialActionsFocus.requestFocus() }
        } else {
            focusCard(lastFocusedCard[0])
        }
    }

    LaunchedEffect(openSearchRequest) {
        if (openSearchRequest > 0) {
            searching = true
            onSearchRequestConsumed()
        }
    }
    LaunchedEffect(refreshRequest) {
        if (refreshRequest > 0) {
            viewModel.onAction(MediaLibraryAction.Refresh)
            onRefreshRequestConsumed()
        }
    }

    // Pré-carrega no disco as capas remotas da página recém-carregada (as linhas de baixo ficam
    // prontas antes de rolar). Só dispara quando o conjunto de capas muda.
    val coverContext = LocalContext.current
    val coverUrls = remember(state.items, state.showCovers) {
        // Mesma URL (w342) que o card vai pedir: senão o cache de disco não casa e baixa duas vezes.
        if (state.showCovers) state.items.mapNotNull { (it.posterPath ?: it.thumbnailPath)?.let { com.ntv2.app.core.ui.gridCoverUrl(it) } } else emptyList()
    }
    LaunchedEffect(coverUrls) {
        if (coverUrls.isNotEmpty()) com.ntv2.app.core.ui.prefetchCovers(coverContext, coverUrls)
    }

    // Com os Detalhes abertos, a arte de fundo e o elenco é que importam: solta a fila do prefetch
    // para eles não entrarem atrás dela.
    LaunchedEffect(detailsMedia?.mediaId) {
        if (detailsMedia != null) com.ntv2.app.core.ui.cancelCoverPrefetch()
    }

    // Paginação por ROLAGEM (vale para dedo e controle; na TV o foco também dispara). Sem isto, no
    // celular a próxima página só vinha pelo card "Carregar mais" e a página de cima nunca vinha.
    LaunchedEffect(gridState, state.items.size, state.hasMore, state.hasPrevious, unified) {
        // Aba Tudo mostra o índice inteiro: as posições não são da grade paginada (pediria páginas à toa).
        if (unified) return@LaunchedEffect
        snapshotFlow {
            val visible = gridState.visibleItems
            (visible.firstOrNull()?.index ?: 0) to (visible.lastOrNull()?.index ?: 0)
        }
            .distinctUntilChanged()
            .collect { (firstVisible, lastVisible) ->
                val total = state.items.size
                if (total == 0) return@collect
                if (state.hasMore && lastVisible >= total - AUTO_LOAD_THRESHOLD) {
                    viewModel.onAction(MediaLibraryAction.LoadMore)
                }
                if (state.hasPrevious && firstVisible < AUTO_LOAD_THRESHOLD) {
                    viewModel.onAction(MediaLibraryAction.LoadPrevious)
                }
            }
    }

    LaunchedEffect(state.activeChannelId, state.isLoading) {
        val channelId = state.activeChannelId ?: return@LaunchedEffect
        if (state.isLoading || channelId == topAlignedChannel) return@LaunchedEffect
        val switched = topAlignedChannel != null
        topAlignedChannel = channelId
        if (!switched) return@LaunchedEffect // 1ª carga da tela: mantém o foco inicial padrão.
        runCatching { gridState.scrollToItem(0) }
        withFrameNanos { }
        gridItems.firstOrNull()?.mediaId?.let { first ->
            cardFocusRequesters[first]?.let { runCatching { it.requestFocus() } }
        }
    }

    LaunchedEffect(state.pendingNavigation) {
        val payload = state.pendingNavigation ?: return@LaunchedEffect
        onOpenPlaybackPlaceholder(
            payload.mediaId,
            payload.fileId,
            payload.title,
            payload.channelName,
            payload.durationSeconds,
            payload.fileName,
            payload.thumbnailPath
        )
        viewModel.onAction(MediaLibraryAction.ConsumeNavigation)
    }

    LaunchedEffect(state.focusRestoreNonce, state.lastFocusedMediaId) {
        // Voltando do player os Detalhes reabrem (e focam o Assistir): não disputa o foco.
        // Overlay aberto (Minha lista, histórico, canais, busca, série): o foco não vai para a grade
        // escondida, onde o D-pad passava a agir num card invisível.
        if (returnToSettingsButton || continueReturn != null || detailsMedia != null || state.returnToDetailsMediaId != null ||
            showHistory || showMyStuff || channelPicker || durationPicker || searching || openSeriesTmdbId >= 0L
        ) {
            return@LaunchedEffect
        }
        val mediaId = state.lastFocusedMediaId ?: return@LaunchedEffect
        val index = gridItems.indexOfFirst { it.mediaId == mediaId }
        if (index < 0) return@LaunchedEffect // card de outro canal: o requester está desanexado
        gridState.scrollToItem(index)
        withFrameNanos { }
        withFrameNanos { }
        runCatching { cardFocusRequesters[mediaId]?.requestFocus() }
    }

    // Saiu do player: reabre os Detalhes de onde ele foi aberto (o player só é acessível por eles).
    // Com os Detalhes ainda na tela (acabou de apertar Assistir) não faz nada; o pedido só é
    // consumido quando os Detalhes são fechados — assim ele sobrevive à ida ao player, quando a
    // Biblioteca sai da composição e o estado local (detailsMedia) é perdido.
    LaunchedEffect(state.returnToDetailsMediaId) {
        val mediaId = state.returnToDetailsMediaId ?: return@LaunchedEffect
        if (detailsMedia != null) return@LaunchedEffect
        // Tocado direto pelo "Continuar assistindo": o player volta ao card, não aos Detalhes.
        if (continueOpening != null || continueReturn != null) {
            viewModel.onAction(MediaLibraryAction.ConsumeReturnToDetails)
            return@LaunchedEffect
        }
        // Episódio: a série continua aberta por baixo — não abrir detalhes de filme por cima.
        if (seriesDetails != null) {
            viewModel.onAction(MediaLibraryAction.ConsumeReturnToDetails)
            return@LaunchedEffect
        }
        val media = state.returnToDetailsMedia?.takeIf { it.mediaId == mediaId }
            ?: gridItems.firstOrNull { it.mediaId == mediaId }
            ?: return@LaunchedEffect
        // Episódio tocado fora da tela da série (histórico, Meu): volta para a série dele.
        val seriesId = viewModel.seriesIdOf(mediaId)
        if (seriesId != null) {
            seriesFromSearch = false
            openSeriesTmdbId = seriesId
        } else detailsMedia = media
    }

    // Após "Carregar mais": leva a fronteira (1º item novo, achado por identidade) à vista e foca.
    // No grid lazy o item novo pode ainda não estar composto — por isso o scrollToItem antes do
    // requestFocus (ele também reancora a viewport na fronteira, mostrando o conteúdo novo).
    LaunchedEffect(state.loadMoreNonce) {
        if (!loadMoreRequested) return@LaunchedEffect
        val lastOldIndex = state.items.indexOfFirst { it.mediaId == lastIdBeforeLoad }
        val firstNew = if (lastOldIndex >= 0) state.items.getOrNull(lastOldIndex + 1) else null
        when {
            firstNew != null -> {
                gridState.scrollToItem(lastOldIndex + 1)
                withFrameNanos { }
                withFrameNanos { }
                runCatching { cardFocusRequesters[firstNew.mediaId]?.requestFocus() }
                loadMoreRequested = false
            }
            // Sem itens novos e sem mais páginas: foca o último item existente.
            !state.hasMore -> {
                runCatching { state.items.lastOrNull()?.mediaId?.let { cardFocusRequesters[it]?.requestFocus() } }
                loadMoreRequested = false
            }
            // Sem novos mas ainda há botão: mantém o foco no próprio "Carregar mais".
            else -> {
                runCatching { loadMoreFocus.requestFocus() }
                loadMoreRequested = false
            }
        }
    }

    com.ntv2.app.core.ui.FocusGlideScope(Modifier.fillMaxSize()) {
    // Overlay opaco por cima (Detalhes, série, busca, histórico): a biblioteca continua composta (estado,
    // foco de volta), mas não é desenhada — no Fire TV a GPU desenhava as duas telas inteiras a cada quadro.
    val libraryCovered = detailsMedia != null || searching || seriesDetails != null || showHistory || showMyStuff
    LaunchedEffect(libraryCovered) {
        if (libraryCovered && continueOpening != null && state.isOpeningVideo) cancelContinueOpening()
    }
    // TV: Voltar com o foco abaixo do destaque rola ao topo e foca o destaque; já nele, segue o Voltar
    // de sempre ("Fechar o aplicativo?").
    androidx.activity.compose.BackHandler(enabled = heroShown && !heroFocused && !libraryCovered && !channelPicker) {
        scope.launch {
            runCatching { gridState.scrollToItem(0) }
            withFrameNanos { }
            runCatching { heroFocus.requestFocus() }
        }
    }
    // Depois do Voltar do destaque: com os dois ativos vence o último, e cancelar a abertura vem antes.
    androidx.activity.compose.BackHandler(enabled = continueOpening != null && state.isOpeningVideo) { cancelContinueOpening() }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Regras de tela separadas: useTvLayout = medidas/visual; navRail = menu lateral e D-pad (só TV);
        // overscan = margem de 5% (só TV). Tablet deitado: visual de TV, barra inferior e toque.
        val useTvLayout = adaptive.useTvLayout && maxWidth >= 640.dp
        val navRail = useTvLayout && adaptive.useNavRail
        val overscan = useTvLayout && adaptive.useOverscanSafeArea
        // Fundo mesh da marca numa camada própria atrás de tudo: o movimento lento das luzes (só celular;
        // parado na TV pelo custo no Fire TV) redesenha só esta camada, não a grade. Coberta por um overlay,
        // sai da composição e a animação para.
        if (!libraryCovered) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer()
                    .brandMeshBackdrop(animate = com.ntv2.app.core.ui.motionEnabled() && !useTvLayout)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) userKeyPressed[0] = true; false }
                .drawWithContent { if (!libraryCovered) drawContent() }
        ) {
            // Rail lateral de navegação (logo + ações), estilo TV.
            if (navRail) {
                val showingStatus = !state.isLoading && (state.errorMessage != null || state.emptyState != null)
                Box(
                    modifier = Modifier
                        .onFocusChanged { if (it.hasFocus) focusInRail[0] = true }
                        .onPreviewKeyEvent { e ->
                            if (showingStatus && e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) {
                                runCatching { statusFocus.requestFocus() }.isSuccess
                            } else false
                        }
                ) {
                    NavRail(
                        firstItemFocus = initialActionsFocus,
                        settingsFocus = railSettingsFocus,
                        searchActive = false,
                        homeActive = true,
                        showClearFilter = false,
                        // Já na grade: volta ao topo e foca o 1º card.
                        onHome = {
                            scope.launch {
                                runCatching { gridState.scrollToItem(0) }
                                withFrameNanos { }
                                gridItems.firstOrNull()?.mediaId?.let { first ->
                                    runCatching { cardFocusRequesters[first]?.requestFocus() }
                                }
                            }
                        },
                        onSearch = { searching = true },
                        onClearFilter = { viewModel.onAction(MediaLibraryAction.SearchChanged("")) },
                        onRefresh = { viewModel.onAction(MediaLibraryAction.Refresh) },
                        onSettings = { returnToSettingsButton = true; onOpenSettings() },
                        onMyList = { showHistory = true }
                    )
                }
            }

            // Conteúdo do canal ativo (grade plana de aspecto misto).
            // Celular: grid de 8pt (skill ui-ux-design-systems), margem de 16 dp e 16 dp entre blocos;
            // TV (protótipo): 28 px → 14 dp. No celular a grade desce até o fundo e rola por trás da tab bar.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (overscan) Modifier else Modifier.statusBarsPadding())
                    .then(
                        when {
                            overscan -> Modifier.padding(horizontal = adaptive.tvSafeHorizontal, vertical = adaptive.tvSafeVertical)
                            useTvLayout -> Modifier.padding(start = TABLET_SCREEN_MARGIN, end = TABLET_SCREEN_MARGIN, top = 8.dp)
                            else -> Modifier.padding(start = PHONE_SCREEN_MARGIN, end = PHONE_SCREEN_MARGIN, top = 8.dp)
                        }
                    ),
                verticalArrangement = Arrangement.spacedBy(if (useTvLayout) 14.dp else PHONE_GRID_GAP)
            ) {
                // Topo: filtros (Tudo/Filmes/Séries, só com séries no índice) à esquerda; canal e perfil à direita.
                LibraryHeader(
                    channelName = state.activeChannelName,
                    channelFocus = headerChannelFocus,
                    onChannelClick = { pickerFromHeader = true; channelPicker = true },
                    modifier = Modifier.padding(start = if (useTvLayout) 10.dp else 0.dp),
                    compact = !useTvLayout,
                    minDurationMinutes = state.minDurationMinutes.takeUnless { state.ownChannel },
                    durationFocus = headerDurationFocus,
                    onDurationClick = { durationPicker = true },
                    filters = {
                        if (state.series.isNotEmpty()) LibraryTabSelector(
                            selected = state.libraryTab,
                            showAll = state.catalogChannel && state.homeGrid.isNotEmpty(),
                            fill = !useTvLayout,
                            onSelect = { viewModel.onAction(MediaLibraryAction.SelectTab(it)) }
                        )
                    }
                )

                val openDetails: (MediaCardUi) -> Unit = { media ->
                    viewModel.onAction(MediaLibraryAction.VideoFocused(media.mediaId))
                    viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                    viewModel.onAction(MediaLibraryAction.DetailsOpened(media))
                    // Cards das trilhas podem não estar carregados na grade (cache de detalhes vazio
                    // ou só com o básico do histórico): completa pelo índice antes de abrir.
                    scope.launch {
                        // Até 3 s: fora do índice, a mensagem vem do Telegram.
                        kotlinx.coroutines.withTimeoutOrNull(3000) { viewModel.ensureDetails(media) }
                        detailsMedia = media
                    }
                }
                // Abrir pelas trilhas do topo: ao fechar os Detalhes o foco volta ao card da trilha
                // (antes ia ao mesmo filme na grade, às vezes muitas linhas abaixo).
                val detailsFromContinue: (MediaCardUi) -> Unit = { media ->
                    val trackKey = "cw_${media.continueKey}"
                    if (media.seriesTmdbId != null) {
                        seriesFromSearch = false
                        lastFocusedSeriesId = media.continueKey
                        seriesReturnTrack = trackKey
                        openSeriesTmdbId = media.seriesTmdbId
                    } else {
                        detailsReturnTrack = trackKey
                        openDetails(media)
                    }
                }
                val playFromContinue: (MediaCardUi) -> Unit = { media ->
                    viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                    continueFailed = null
                    continueOpening = media.continueKey
                    viewModel.onAction(MediaLibraryAction.OpenVideo(media))
                }
                // Recomendação: card de série (mediaId "series_<tmdb>") abre o overlay da série;
                // os demais abrem os detalhes de filme normalmente.
                // [track] = trilha de origem ("rec", "new", "g-acao"...), ou null para a grade.
                fun openFromTrack(track: String?, media: MediaCardUi) {
                    val tmdb = media.mediaId.removePrefix("series_").toLongOrNull()
                        ?.takeIf { media.mediaId.startsWith("series_") }
                    val series = tmdb?.let { id -> state.series.firstOrNull { it.tmdbId == id } }
                    if (series != null) {
                        seriesFromSearch = false
                        lastFocusedSeriesId = "series_${series.tmdbId}"
                        seriesReturnTrack = track?.let { "${it}_${media.mediaId}" }
                        openSeriesTmdbId = series.tmdbId
                    } else {
                        detailsReturnTrack = track?.let { "${it}_${media.mediaId}" }
                        openDetails(media)
                    }
                }
                val openRecommendation: (MediaCardUi) -> Unit = { media -> openFromTrack("rec", media) }
                // Aviso da conta tocado (m_<tmdb>/s_<tmdb>): abre o título como pela grade. O pedido é
                // consumido já; título fora do canal ativo/catálogo (ou barrado pelo perfil infantil) = nada.
                val pendingTitle = openTitleRequest?.collectAsStateWithLifecycle()?.value
                LaunchedEffect(pendingTitle) {
                    val ntvId = pendingTitle ?: return@LaunchedEffect
                    openTitleRequest?.value = null
                    val id = ntvId.drop(2).toLongOrNull() ?: return@LaunchedEffect
                    val mediaId = if (ntvId.startsWith("s_")) "series_$id".takeIf { state.series.any { it.tmdbId == id } }
                        else viewModel.movieMediaId(id)
                    val card = mediaId?.let { m -> state.homeGrid.firstOrNull { it.mediaId == m } } ?: return@LaunchedEffect
                    searching = false; channelPicker = false; durationPicker = false; showHistory = false; showMyStuff = false
                    detailsMedia = null; openSeriesTmdbId = -1L
                    openFromTrack(null, card)
                }
                // Play das fileiras (celular): filme toca direto, como o "Continuar" da aba Meu; série
                // recomendada abre a tela da série (não há um único arquivo para tocar).
                val playFromTrack: (MediaCardUi) -> Unit = { media ->
                    if (media.mediaId.startsWith("series_")) openRecommendation(media) else {
                        viewModel.onAction(MediaLibraryAction.VideoFocused(media.mediaId))
                        viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                        viewModel.onAction(MediaLibraryAction.OpenVideo(media))
                    }
                }
                // As trilhas de personalização entram como CABEÇALHO da grade (rolam junto com os
                // cards), para o D-pad descer da trilha para a grade e a grade nunca ser empurrada
                // para fora da tela.
                // A Minha lista fica no rail (TV) / aba "Meu" (celular), não na grade.
                val homeRows = remember(homeItems, state.libraryTab, state.catalogChannel) {
                    if (state.catalogChannel) HomeRows.build(homeItems, state.libraryTab) else emptyList()
                }
                val freshHero = remember(state.recommendations, homeRows, state.libraryTab, state.catalogChannel) {
                    if (!state.catalogChannel) emptyList()
                    else heroItems(state.recommendations, homeRows.firstOrNull { it.key == "new" }?.items.orEmpty(), state.libraryTab)
                }
                // A lista do destaque fica fixa enquanto a aba/canal não mudam: sem isto ela se refazia a
                // cada filme assistido (Continuar/recomendações mudam) e o 1º título trocava ao voltar.
                var heroIds by rememberSaveable(state.libraryTab, state.catalogChannel) { mutableStateOf(emptyList<String>()) }
                val hero = remember(freshHero, heroIds, homeItems, state.recommendations, state.continueWatching) {
                    // Procura os títulos guardados em tudo o que a tela conhece (a recomendação de antes
                    // pode ter saído da lista nova).
                    stableHero(freshHero, heroIds, homeItems + state.recommendations + state.continueWatching + state.items)
                }
                SideEffect { if (heroIds.isEmpty() && hero.isNotEmpty()) heroIds = hero.map { it.mediaId } }
                val heroOnTv = navRail && hero.isNotEmpty()
                SideEffect { heroShown = heroOnTv }
                // Canal de terceiros: só "Todos os títulos" e a grade; as trilhas são do catálogo próprio.
                // Um bloco por trilha (item próprio da grade), em vez de um cabeçalho único.
                val headerBlocks: List<GridBlock> = buildList {
                            if (hero.isNotEmpty()) add(GridBlock("${GRID_BLOCK_PREFIX}hero", "hero") {
                                val heroPlay: (MediaCardUi) -> Unit = { m -> if (m.isSeries) openFromTrack("hero", m) else { heroReturn = true; playFromTrack(m) } }
                                if (useTvLayout) HomeHeroTv(
                                    items = hero,
                                    touch = !navRail,
                                    showCovers = state.showCovers,
                                    animationsEnabled = state.animationsEnabled,
                                    focusRequester = heroFocus,
                                    onFocused = { heroFocused = it },
                                    onPlay = heroPlay,
                                    onDetails = { m -> openFromTrack("hero", m) }
                                ) else HomeHeroPhone(
                                    items = hero,
                                    showCovers = state.showCovers,
                                    animationsEnabled = state.animationsEnabled,
                                    onPlay = heroPlay,
                                    onDetails = { m -> openFromTrack("hero", m) }
                                )
                            })
                            if (continueRow.isNotEmpty()) add(GridBlock("${GRID_BLOCK_PREFIX}cw", "row16x9") {
                                ContinueWatchingRow(
                                    items = continueRow,
                                    showCovers = state.showCovers,
                                    useTvLayout = useTvLayout,
                                    onCardClick = playFromContinue,
                                    onCardLongClick = detailsFromContinue,
                                    focusRequesterFor = { id -> trackFocusRequesters.getOrPut("cw_$id") { FocusRequester() } },
                                    scrollToKey = continueReturn ?: continueOpening ?: continueFailed,
                                    openingKey = continueOpening.takeIf { state.isOpeningVideo },
                                    failedKey = continueFailed,
                                    failedText = state.openVideoFailureText
                                )
                            })
                            // "Recomendados" sai quando há destaque (as recomendações viram o destaque); no
                            // canal de backup (sem índice, sem destaque) ele continua.
                            if (state.ownChannel && hero.isEmpty() && state.recommendations.isNotEmpty()) add(GridBlock("${GRID_BLOCK_PREFIX}rec", "rowPoster") {
                                PosterTrackRow(
                                    label = "Recomendados para você",
                                    items = state.recommendations,
                                    showCovers = state.showCovers,
                                    useTvLayout = useTvLayout,
                                    onCardClick = openRecommendation,
                                    libraryStyle = true,
                                    focusRequesterFor = { id -> trackFocusRequesters.getOrPut("rec_$id") { FocusRequester() } },
                                    onPlay = playFromTrack
                                )
                            })
                            // Trilhas da home (Novo no acervo + até 6 gêneros), filmes e séries juntos.
                            homeRows.forEach { row ->
                                add(GridBlock("$GRID_BLOCK_PREFIX${row.key}", "rowPoster") {
                                    PosterTrackRow(
                                        label = row.title,
                                        items = row.items,
                                        showCovers = state.showCovers,
                                        useTvLayout = useTvLayout,
                                        onCardClick = { m -> openFromTrack(row.key, m) },
                                        libraryStyle = true,
                                        focusRequesterFor = { id -> trackFocusRequesters.getOrPut("${row.key}_$id") { FocusRequester() } },
                                        onPlay = { m -> if (m.isSeries) openFromTrack(row.key, m) else playFromTrack(m) }
                                    )
                                })
                            }
                            if (gridItems.isNotEmpty()) add(GridBlock("${GRID_BLOCK_PREFIX}title", "title") {
                                LibrarySectionTitle("Todos os títulos", useTvLayout)
                            })
                }
                currentHeaderKeys = headerBlocks.map { it.key }

                // Grade: na TV mantém a folga para o foco crescer; no celular segue o grid de 8pt
                // (16 entre colunas e linhas) e reserva embaixo o espaço da tab bar, rolando por trás dela.
                val navReserve = if (navRail) 0.dp else com.ntv2.app.core.ui.mainBottomNavReserve()
                // TV: folga maior embaixo para o "Carregar mais" (44 dp + anel de foco) não ser cortado.
                // Tablet deitado: medidas de TV, mas a grade rola por trás da barra inferior (navReserve).
                val gridPadding = if (useTvLayout) PaddingValues(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 32.dp + navReserve)
                    else PaddingValues(top = 0.dp, bottom = navReserve + 12.dp)
                val gridHGap = if (useTvLayout) GRID_GAP else 10.dp // celular: vão menor = capas um pouco maiores
                val gridVGap = if (useTvLayout) GRID_GAP else PHONE_GRID_GAP
                val gridContent: @Composable () -> Unit = {
                when {
                    state.isLoading && !unified -> MediaGridSkeleton(
                        showCovers = state.showCovers,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Só com a grade vazia: falha no "carregar mais" não troca a grade já carregada pelo painel.
                    state.errorMessage != null && state.items.isEmpty() && !unified -> LibraryStatusPanel(
                        title = "Não foi possível carregar a biblioteca",
                        lines = listOf(state.errorMessage.orEmpty()),
                        primaryLabel = "Tentar novamente",
                        onPrimary = { viewModel.onAction(MediaLibraryAction.Refresh) },
                        secondaryLabel = "Fechar",
                        onSecondary = { viewModel.onAction(MediaLibraryAction.ClearError) },
                        primaryFocus = statusFocus,
                        onLeft = if (navRail) ({ runCatching { initialActionsFocus.requestFocus() } }) else null
                    )

                    state.emptyState == MediaLibraryEmptyState.NoChannelsSelected -> NoChannelPanel(
                        onChooseChannel = onOpenSettings,
                        onRetry = { viewModel.onAction(MediaLibraryAction.Refresh) },
                        primaryFocus = statusFocus,
                        onLeft = if (navRail) ({ runCatching { initialActionsFocus.requestFocus() } }) else null,
                        modifier = Modifier.padding(bottom = navReserve)
                    )

                    state.emptyState != null && !unified -> {
                        val title = when (state.emptyState) {
                            MediaLibraryEmptyState.NoChannelsSelected -> "Nenhum canal selecionado"
                            MediaLibraryEmptyState.NoVideosFound -> "Nenhum filme para mostrar"
                            MediaLibraryEmptyState.NoSearchResults -> "Nenhum resultado para a busca"
                            MediaLibraryEmptyState.NothingForKids -> "Nada liberado para este perfil"
                            null -> ""
                        }
                        val d = remember(
                            state.emptyState, state.activeChannelId, state.minDurationMinutes, state.series.size, state.loadMoreNonce
                        ) { viewModel.diagnoseEmpty() }
                        // Só curtos/episódios até aqui e o canal continua: segue de onde parou (o "Tentar novamente" recomeça).
                        val canSearchMore = state.emptyState == MediaLibraryEmptyState.NoVideosFound && d.loaded > 0 && d.hasMore
                        val lines = when (state.emptyState) {
                            MediaLibraryEmptyState.NoChannelsSelected -> listOf("Escolha ao menos um canal em Configurações.")
                            MediaLibraryEmptyState.NoVideosFound -> {
                                buildList {
                                    if (d.loaded == 0) {
                                        add("O canal \"${d.channelName}\" não devolveu nenhuma mídia (histórico vazio, sem acesso ou ainda sincronizando).")
                                        if (d.hasMore) add("Ainda há páginas a carregar neste canal.")
                                    } else {
                                        add("O canal \"${d.channelName}\" devolveu ${d.loaded} ${if (d.loaded == 1) "item" else "itens"}, mas nenhum aparece em Filmes:")
                                        if (d.hiddenByDuration > 0) {
                                            add("• ${d.hiddenByDuration} escondido(s) pelo filtro de duração mínima (${d.minDurationMinutes} min) — ajuste ${if (state.ownChannel) "em Configurações" else "no filtro de tempo, ao lado do canal"}.")
                                        }
                                        if (d.episodes > 0) {
                                            // Sem o índice não há aba Séries: mandar para lá deixava a pessoa sem saída.
                                            if (d.seriesCount > 0) add("• ${d.episodes} episódio(s) de série — veja a aba Séries (${d.seriesCount}).")
                                            else add("• ${d.episodes} episódio(s) de série, que só aparecem com o catálogo carregado. Confira a internet e a data e hora do aparelho.")
                                        }
                                        val explained = d.hiddenByDuration + d.episodes
                                        if (explained < d.loaded) add("• ${d.loaded - explained} item(ns) sem motivo identificado.")
                                    }
                                }
                            }
                            MediaLibraryEmptyState.NothingForKids -> listOf(
                                "Este canal não tem títulos dentro da classificação do perfil infantil. Troque de perfil ou de canal."
                            )
                            else -> emptyList()
                        }
                        LibraryStatusPanel(
                            title = title,
                            lines = lines,
                            primaryLabel = if (!canSearchMore) "Tentar novamente" else if (state.isLoadingMore) "Buscando…" else "Buscar mais",
                            onPrimary = {
                                viewModel.onAction(if (canSearchMore) MediaLibraryAction.LoadMore else MediaLibraryAction.Refresh)
                            },
                            primaryFocus = statusFocus,
                            onLeft = if (navRail) ({ runCatching { initialActionsFocus.requestFocus() } }) else null
                        )
                    }

                    else -> {
                        LazyMediaGrid(
                            items = gridItems,
                            showCovers = state.showCovers,
                            cardLoadingStyle = state.cardLoadingStyle,
                            animationsEnabled = state.animationsEnabled,
                            lowRamPlaybackWarnings = lowRamPlaybackWarnings,
                            hasMore = state.hasMore && !unified,
                            loadingMore = state.isLoadingMore && !unified,
                            gridState = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = gridPadding,
                            horizontalGap = gridHGap,
                            verticalGap = gridVGap,
                            titleBelow = !useTvLayout,
                            uniform = state.catalogChannel,
                            focusRequesterFor = { id ->
                                cardFocusRequesters.getOrPut(id) { FocusRequester() }
                            },
                            onCardFocused = { id ->
                                lastFocusedCard[0] = id
                                focusInRail[0] = false
                                // Paginação pelo foco (como na busca): perto do fim já pede a próxima página.
                                val items = state.items
                                val focusedIndex = if (unified) -1 else items.indexOfFirst { it.mediaId == id }
                                // Só o título acima da grade: a 1ª linha (até 6 colunas) rola ao topo, senão ele ficava cortado.
                                if (navRail && !state.ownChannel && !state.hasPrevious && focusedIndex in 0 until 6) scope.launch {
                                    withFrameNanos { }
                                    gridState.scrollToItem(0)
                                }
                                if (state.hasMore && !state.isLoadingMore &&
                                    focusedIndex >= items.size - AUTO_LOAD_THRESHOLD
                                ) {
                                    viewModel.onAction(MediaLibraryAction.LoadMore)
                                }
                                // Subindo perto do início com o topo descartado (teto de cards): busca a
                                // página de cima. A grade mantém a posição pelo key do card focado.
                                if (!unified && state.hasPrevious && focusedIndex in 0 until AUTO_LOAD_THRESHOLD) {
                                    viewModel.onAction(MediaLibraryAction.LoadPrevious)
                                }
                            },
                            onCardClick = { media ->
                                if (unified) {
                                    // Série abre o overlay; filme completa os detalhes pelo índice.
                                    if (media.isSeries) openFromTrack(null, media)
                                    else { openDetails(media); detailsReturnTrack = null }
                                } else {
                                viewModel.onAction(MediaLibraryAction.VideoFocused(media.mediaId))
                                viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                                viewModel.onAction(MediaLibraryAction.DetailsOpened(media))
                                detailsReturnTrack = null
                                detailsMedia = media
                                }
                            },
                            loadMoreFocus = loadMoreFocus,
                            onLoadMore = {
                                lastIdBeforeLoad = state.items.lastOrNull()?.mediaId
                                loadMoreRequested = true
                                viewModel.onAction(MediaLibraryAction.LoadMore)
                            },
                            headerBlocks = headerBlocks
                        )
                    }
                }
                }
                // Atualizando (puxar no celular / "Atualizar" no rail da TV): thinking bar neon no topo da grade.
                val motionOn = com.ntv2.app.core.ui.motionEnabled()
                // Ao terminar: "Atualizado" discreto no lugar da barra por 1,5 s.
                var justRefreshed by remember { mutableStateOf(false) }
                var wasRefreshing by remember { mutableStateOf(false) }
                LaunchedEffect(state.isRefreshing) {
                    if (state.isRefreshing) { wasRefreshing = true; justRefreshed = false }
                    else if (wasRefreshing) { wasRefreshing = false; justRefreshed = true; kotlinx.coroutines.delay(1500); justRefreshed = false }
                }
                // Enquanto a barra/mensagem aparece, a grade desce um pouco: a barra não cola no destaque.
                val refreshGap by androidx.compose.animation.core.animateDpAsState(
                    if (state.isRefreshing || justRefreshed) 12.dp else 0.dp, label = "refreshGap"
                )
                val refreshBar: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.isRefreshing,
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(com.ntv2.app.core.ui.Motion.In)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(com.ntv2.app.core.ui.Motion.Out)),
                        modifier = Modifier.align(Alignment.TopCenter).offset(y = (-12).dp).zIndex(1f)
                    ) { com.ntv2.app.core.ui.ThinkingBar(animate = motionOn) }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = justRefreshed,
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(com.ntv2.app.core.ui.Motion.In)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(com.ntv2.app.core.ui.Motion.Out)),
                        modifier = Modifier.align(Alignment.TopCenter).offset(y = (-8).dp).zIndex(1f)
                    ) {
                        Text(
                            "Atualizado",
                            color = com.ntv2.app.core.ui.BrandColors.TextMuted,
                            style = com.ntv2.app.core.ui.NbrType.Caption.copy(fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp))
                        )
                    }
                }
                if (navRail) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) { Box(Modifier.padding(top = refreshGap)) { scrollOnlyIfHidden { gridContent() } }; refreshBar() }
                } else {
                    // Celular: atualizar a listagem puxando a tela para baixo. Enquanto atualiza, a thinking
                    // bar substitui o spinner; ao puxar, a seta padrão continua indicando o gesto.
                    val pullState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
                    // Ao terminar, o indicador do Material volta subindo e piscava um círculo cinza: fica
                    // escondido desde o início da atualização até ter recolhido por completo.
                    var hideIndicator by remember { mutableStateOf(false) }
                    LaunchedEffect(state.isRefreshing) {
                        if (state.isRefreshing) hideIndicator = true
                        else if (hideIndicator) {
                            androidx.compose.runtime.snapshotFlow { pullState.distanceFraction }.first { it <= 0.01f }
                            hideIndicator = false
                        }
                    }
                    PullToRefreshBox(
                        isRefreshing = state.isRefreshing,
                        onRefresh = { viewModel.onAction(MediaLibraryAction.Refresh) },
                        modifier = Modifier.weight(1f).fillMaxWidth().tourTarget(TourTarget.Refresh),
                        state = pullState,
                        indicator = {
                            if (!state.isRefreshing && !hideIndicator) {
                                androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                                    state = pullState,
                                    isRefreshing = false,
                                    modifier = Modifier.align(Alignment.TopCenter)
                                )
                            }
                        }
                    ) { Box(Modifier.padding(top = refreshGap)) { scrollOnlyIfHidden { gridContent() } }; refreshBar() }
                }
            }
        }

        if (showMyStuff) {
            MyStuffOverlay(
                continueWatching = state.continueWatching,
                myList = state.myList,
                history = state.history,
                showCovers = state.showCovers,
                onCardClick = { media ->
                    showMyStuff = false
                    viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                    if (media.seriesTmdbId != null) {
                        seriesFromSearch = false
                        openSeriesTmdbId = media.seriesTmdbId
                    } else scope.launch {
                        viewModel.onAction(MediaLibraryAction.DetailsOpened(media))
                        viewModel.ensureDetails(media)
                        detailsMedia = media
                    }
                },
                onContinue = { media ->
                    showMyStuff = false
                    viewModel.onAction(MediaLibraryAction.VideoFocused(media.mediaId))
                    viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                    viewModel.onAction(MediaLibraryAction.OpenVideo(media))
                },
                onRemoveHistory = { mediaId -> viewModel.onAction(MediaLibraryAction.RemoveFromHistory(mediaId)) },
                onClearHistory = { viewModel.onAction(MediaLibraryAction.ClearHistory) },
                onClose = { showMyStuff = false }
            )
        }

        // Tab bar depois da aba Meu: no protótipo ela fica visível por cima da tela Meu.
        if (!navRail) {
            MainBottomNav(
                selected = if (showMyStuff) MainTab.MyStuff else MainTab.Library,
                onLibrary = { showMyStuff = false },
                onSettings = onOpenSettings,
                onSearch = { searching = true },
                onMyStuff = { showMyStuff = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        TourTipHere(TourTip.ContinueWatching, continueRow.isNotEmpty() && !libraryCovered && !channelPicker)
        detailsMedia?.let { opened ->
            // Progresso pode ter mudado depois que os Detalhes abriram (ex.: voltou do player).
            val media = state.progressOverrides[opened.mediaId]
                ?.let { opened.copy(progress = it) } ?: opened
            // key: trocar de filme (clique numa recomendação) recria a tela — foco no Assistir,
            // rolagem no topo e anel de foco novo; antes o poster clicado sumia e o foco se perdia.
            androidx.compose.runtime.key(media.mediaId) {
            MovieDetailsOverlay(
                media = media,
                details = viewModel.detailsFor(media.mediaId),
                showCastPhotos = state.castPhotos,
                showCovers = state.showCovers,
                lowRamPlaybackWarnings = lowRamPlaybackWarnings,
                animationsEnabled = state.animationsEnabled,
                trailerPreviewEnabled = state.trailerPreviewEnabled,
                onPlay = {
                    // Não fecha os detalhes aqui: fechar antes da navegação (assíncrona) fazia a grid
                    // "piscar" no intervalo. O player cobre o overlay; ao voltar, os detalhes reabrem
                    // via returnToDetailsMediaId.
                    viewModel.onAction(MediaLibraryAction.OpenVideo(media))
                },
                onRestart = { viewModel.onAction(MediaLibraryAction.RestartVideo(media)) },
                onReport = { reason, note, onResult ->
                    viewModel.onAction(MediaLibraryAction.ReportMedia(media, reason, note, onResult))
                },
                isTv = adaptive.isTv,
                isFavorite = state.favoriteIds.contains(media.mediaId),
                onToggleFavorite = { viewModel.onAction(MediaLibraryAction.ToggleFavorite(media)) },
                recommendations = androidx.compose.runtime.produceState(emptyList<MediaCardUi>(), media.mediaId, state.items.size) {
                    value = viewModel.recommendationsFor(media.mediaId, limit = 20)
                }.value,
                onRecommendationClick = { rec ->
                    // Troca de Detalhes: fecha o atual, senão o pré-download dele seguia disputando banda.
                    viewModel.onAction(MediaLibraryAction.DetailsClosed(media.mediaId))
                    viewModel.onAction(MediaLibraryAction.DetailsOpened(rec))
                    detailsMedia = rec
                },
                onFilterClick = { filter ->
                    // Chip de ano/gênero: fecha os Detalhes e lista as mídias do canal; ao fechar um
                    // Detalhe aberto a partir da lista, a busca reabre (searchReturnMediaId).
                    searchReturnMediaId = media.mediaId
                    detailsMedia = null
                    viewModel.onAction(MediaLibraryAction.ConsumeReturnToDetails)
                    viewModel.onAction(MediaLibraryAction.DetailsClosed(media.mediaId))
                    touchSearchGrid = androidx.compose.foundation.lazy.grid.LazyGridState() // lista nova começa do topo
                    viewModel.onAction(MediaLibraryAction.SearchByFilter(filter))
                    searching = true
                },
                onDismiss = {
                    detailsMedia = null
                    viewModel.onAction(MediaLibraryAction.ConsumeReturnToDetails)
                    viewModel.onAction(MediaLibraryAction.DetailsClosed(media.mediaId))
                    val track = detailsReturnTrack
                    detailsReturnTrack = null
                    val target = detailsCloseTarget(searchReturnMediaId != null, myListReturnMediaId != null, heroReturn, track)
                    heroReturn = false
                    when (target) {
                        DetailsCloseTarget.SEARCH -> searching = true
                        DetailsCloseTarget.MY_LIST -> showHistory = true
                        DetailsCloseTarget.HERO -> focusHero()
                        DetailsCloseTarget.TRACK -> focusTrackCard(track!!, media.mediaId)
                        DetailsCloseTarget.GRID -> focusCard(media.mediaId)
                    }
                },
                playLoading = state.isOpeningVideo,
                playFailed = state.openVideoFailed,
                playFailedText = state.openVideoFailureText
            )
            }
        }

        if (showHistory) {
            MyListHistoryOverlay(
                tab = shelfTab,
                onTabChange = { shelfTab = it },
                myList = state.myList,
                entries = state.history,
                showCovers = state.showCovers,
                useTvLayout = useTvLayout,
                focusMediaId = myListReturnMediaId,
                onOpenDetails = { media ->
                    showHistory = false
                    myListReturnMediaId = media.mediaId
                    viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                    viewModel.onAction(MediaLibraryAction.DetailsOpened(media))
                    scope.launch {
                        viewModel.ensureDetails(media)
                        detailsMedia = media
                    }
                },
                onContinue = { media ->
                    showHistory = false
                    viewModel.onAction(MediaLibraryAction.VideoFocused(media.mediaId))
                    viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                    viewModel.onAction(MediaLibraryAction.OpenVideo(media))
                },
                onRemove = { mediaId -> viewModel.onAction(MediaLibraryAction.RemoveFromHistory(mediaId)) },
                onClear = { viewModel.onAction(MediaLibraryAction.ClearHistory) },
                onClose = { showHistory = false; myListReturnMediaId = null }
            )
        }

        if (durationPicker) {
            val close = {
                durationPicker = false
                scope.launch {
                    withFrameNanos { }
                    withFrameNanos { }
                    runCatching { headerDurationFocus.requestFocus() }
                }
                Unit
            }
            DurationFilterOverlay(
                current = state.minDurationMinutes,
                onSelect = { viewModel.onAction(MediaLibraryAction.SetMinDuration(it)); close() },
                onDismiss = close
            )
        }

        if (channelPicker) {
            ChannelPickerOverlay(
                channels = state.enabledChannels,
                activeId = state.activeChannelId,
                onSelect = { id ->
                    viewModel.onAction(MediaLibraryAction.SelectActiveChannel(id))
                    channelPicker = false
                    pickerFromHeader = false
                    // A grade vai recarregar: foco estável na barra de ações.
                    scope.launch {
                        withFrameNanos { }
                        withFrameNanos { }
                        runCatching { initialActionsFocus.requestFocus() }
                    }
                },
                onDismiss = {
                    channelPicker = false
                    if (pickerFromHeader) {
                        pickerFromHeader = false
                        scope.launch {
                            withFrameNanos { }
                            withFrameNanos { }
                            if (runCatching { headerChannelFocus.requestFocus() }.isFailure) {
                                focusCard(lastFocusedCard[0])
                            }
                        }
                    } else {
                        focusCard(lastFocusedCard[0])
                    }
                }
            )
        }

        // Mesmo id da célula na grade da busca: ao fechar a série, o foco volta a ela.
        val openSeriesFromSearch: (com.ntv2.app.feature.media.domain.SeriesSummary) -> Unit = { s ->
            seriesFromSearch = true
            searchReturnMediaId = "series_${s.tmdbId}"
            openSeriesTmdbId = s.tmdbId
            searching = false
        }
        if (searching) IsolatedStateScope {
            @Suppress("NAME_SHADOWING") val state = fullState.value
            val searchInProgress = state.isSearchPending || state.isSearchLoading
            val filtersActive = state.searchFilters.hasAttribute
            val searchHidden = (state.searchQuery.isBlank() && !filtersActive) || searchInProgress
            val resultCount = if (searchHidden) 0 else state.searchResults.size + state.searchSeries.size
            // Busca de TV (teclado na tela, D-pad) só com o menu lateral; no toque, a busca do celular.
            if (navRail) {
                TvSearchOverlay(
                    showCovers = state.showCovers,
                    query = state.searchQuery.ifBlank { state.searchFilters.label },
                    resultCount = resultCount,
                    searchInProgress = searchInProgress,
                    searchFailed = state.isSearchFailed,
                    results = if (searchHidden) emptyList() else state.searchResults,
                    hasMore = state.searchHasMore,
                    loadingMore = state.isSearchLoadingMore,
                    restoreFocusMediaId = searchReturnMediaId,
                    onRestoreConsumed = { searchReturnMediaId = null },
                    onLoadMore = { viewModel.onAction(MediaLibraryAction.LoadMoreSearch) },
                    onSubmit = { viewModel.onAction(MediaLibraryAction.SubmitSearch) },
                    onSelect = { media ->
                        // Mantém a consulta: ao fechar os Detalhes a busca reabre neste resultado.
                        viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                        viewModel.onAction(MediaLibraryAction.DetailsOpened(media))
                        searchReturnMediaId = media.mediaId
                        detailsMedia = media
                        searching = false
                    },
                    series = if (searchHidden) emptyList() else state.searchSeries,
                    onSeriesSelect = openSeriesFromSearch,
                    textEnabled = state.searchFilters.actor == null,
                    actorCount = state.searchActorCount,
                    filters = state.searchFilters,
                    filterOptions = state.searchFilterOptions,
                    onFiltersChange = { viewModel.onAction(MediaLibraryAction.SetSearchFilters(it)) },
                    // Lê o estado atual do ViewModel, não o capturado na composição: duas teclas antes da
                    // recomposição (Fire TV lento, repetição do Apagar) faziam a segunda apagar a primeira.
                    onKey = { c ->
                        val now = viewModel.uiState.value
                        if (now.searchFilters.actor == null) {
                            viewModel.onAction(MediaLibraryAction.SearchChanged(now.searchQuery + c))
                        }
                    },
                    onBackspace = {
                        val q = viewModel.uiState.value.searchQuery
                        if (q.isNotEmpty() && state.searchFilters.actor == null) {
                            viewModel.onAction(MediaLibraryAction.SearchChanged(q.dropLast(1)))
                        }
                    },
                    onClear = {
                        viewModel.onAction(MediaLibraryAction.SearchChanged(""))
                        viewModel.onAction(MediaLibraryAction.SetSearchFilters(com.ntv2.app.feature.media.presentation.state.SearchFilters()))
                    },
                    onClose = {
                        searching = false
                        searchReturnMediaId = null
                        viewModel.onAction(MediaLibraryAction.SearchChanged(""))
                        viewModel.onAction(MediaLibraryAction.SetSearchFilters(com.ntv2.app.feature.media.presentation.state.SearchFilters()))
                    }
                )
            } else {
                TouchSearchOverlay(
                    gridState = touchSearchGrid,
                    showCovers = state.showCovers,
                    query = state.searchQuery,
                    searchInProgress = searchInProgress,
                    searchFailed = state.isSearchFailed,
                    suggestions = if (searchHidden) emptyList() else state.searchResults,
                    hasMore = state.searchHasMore,
                    loadingMore = state.isSearchLoadingMore,
                    onQueryChange = { viewModel.onAction(MediaLibraryAction.SearchChanged(it)) },
                    onClear = { viewModel.onAction(MediaLibraryAction.SearchChanged("")) },
                    onClose = {
                        searching = false
                        searchReturnMediaId = null
                        touchSearchGrid = androidx.compose.foundation.lazy.grid.LazyGridState()
                        viewModel.onAction(MediaLibraryAction.SearchChanged(""))
                        viewModel.onAction(MediaLibraryAction.SetSearchFilters(com.ntv2.app.feature.media.presentation.state.SearchFilters()))
                    },
                    onLoadMore = { viewModel.onAction(MediaLibraryAction.LoadMoreSearch) },
                    onSubmit = { viewModel.onAction(MediaLibraryAction.SubmitSearch) },
                    onSelect = { media ->
                        viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                        viewModel.onAction(MediaLibraryAction.DetailsOpened(media))
                        // Mantém a consulta: ao fechar os Detalhes a busca reabre com os resultados.
                        searchReturnMediaId = media.mediaId
                        detailsMedia = media
                        searching = false
                    },
                    series = if (searchHidden) emptyList() else state.searchSeries,
                    onSeriesSelect = openSeriesFromSearch,
                    cardLoadingStyle = state.cardLoadingStyle,
                    animationsEnabled = state.animationsEnabled,
                    filters = state.searchFilters,
                    filterOptions = state.searchFilterOptions,
                    onFiltersChange = { viewModel.onAction(MediaLibraryAction.SetSearchFilters(it)) },
                    actorCount = state.searchActorCount
                )
            }
        }

        seriesDetails?.let { series ->
            SeriesDetailsOverlay(
                series = series,
                episodeProgress = state.episodeProgress,
                selectedSeason = state.seriesSeason[series.tmdbId],
                lastWatchedEpisodeId = state.seriesLastWatched[series.tmdbId],
                onSelectSeason = { n -> viewModel.onAction(MediaLibraryAction.SelectSeason(series.tmdbId, n)) },
                showCovers = state.showCovers,
                isFavorite = state.favoriteIds.contains("series_${series.tmdbId}"),
                onToggleFavorite = { viewModel.onAction(MediaLibraryAction.ToggleSeriesFavorite(series)) },
                animationsEnabled = state.animationsEnabled,
                onPlayEpisode = { ep, following ->
                    viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                    // Ao voltar do player, os detalhes reabrem na temporada do episódio tocado.
                    ep.seasonNumber?.let { viewModel.onAction(MediaLibraryAction.SelectSeason(series.tmdbId, it)) }
                    viewModel.onAction(MediaLibraryAction.OpenEpisode(ep, following))
                },
                onRestartEpisode = { ep, following ->
                    viewModel.onAction(MediaLibraryAction.ClearOpenVideoState)
                    ep.seasonNumber?.let { viewModel.onAction(MediaLibraryAction.SelectSeason(series.tmdbId, it)) }
                    viewModel.onAction(MediaLibraryAction.OpenEpisode(ep, following, restart = true))
                },
                episodeReportSender = { ep ->
                    { reason, note, onResult ->
                        viewModel.onAction(MediaLibraryAction.ReportEpisode(ep, episodeReportTitle(series.title, ep), reason, note, onResult))
                    }
                },
                onFilterClick = { filter ->
                    seriesFromSearch = true
                    openSeriesTmdbId = -1L
                    viewModel.onAction(MediaLibraryAction.ConsumeReturnToDetails)
                    touchSearchGrid = androidx.compose.foundation.lazy.grid.LazyGridState() // lista nova começa do topo
                    viewModel.onAction(MediaLibraryAction.SearchByFilter(filter))
                    searching = true
                },
                onClose = {
                    openSeriesTmdbId = -1L
                    viewModel.onAction(MediaLibraryAction.ConsumeReturnToDetails)
                    val track = seriesReturnTrack
                    seriesReturnTrack = null
                    when {
                        seriesFromSearch -> searching = true
                        // Série aberta pelo destaque: o foco volta ao destaque (não há card "hero_" para achar,
                        // e o fallback rolava a tela até a série lá embaixo na grade).
                        track?.startsWith("hero_") == true -> focusHero()
                        track != null -> focusTrackCard(track, lastFocusedSeriesId ?: "")
                        // Na grade única o card da série está na grade comum.
                        else -> focusCard(lastFocusedSeriesId)
                    }
                }
            )
        }
    }
    }
}

/** Escopo de recomposição próprio: o que o conteúdo lê de estado não invalida a tela em volta. */
@Composable
private fun IsolatedStateScope(content: @Composable () -> Unit) = content()

/** Fatia do estado sem os campos que mudam a cada tecla/etapa da busca (lidos só pelo overlay da busca). */
private fun com.ntv2.app.feature.media.presentation.state.MediaLibraryUiState.withoutSearchTyping() = copy(
    searchQuery = "",
    searchFilters = com.ntv2.app.feature.media.presentation.state.SearchFilters(),
    searchActorCount = 0,
    searchResults = emptyList(),
    isSearchPending = false,
    isSearchLoading = false,
    searchHasMore = false,
    isSearchLoadingMore = false
)

/** Formata a duração em horas e minutos (ex.: 71 min → "1h11min"; 45 min → "45min"). */
internal fun durationLabel(durationSeconds: Int): String {
    val totalMinutes = durationSeconds / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}h${minutes}min"
        hours > 0 -> "${hours}h"
        else -> "${minutes}min"
    }
}

internal fun MediaCardUi.needsLowRamPlaybackWarning(): Boolean = videoHeight >= 1000

/**
 * Foco só rola a grade e as fileiras quando o item sai da tela (com folga para o zoom e o anel). O
 * padrão do Compose na TV leva o item focado a 30% da área: brigava com a revelação da grade (a tela
 * balançava na rolagem rápida) e girava o carrossel ao entrar numa fileira.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun scrollOnlyIfHidden(content: @Composable () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val spec = remember(density) { ScrollOnlyIfHidden(with(density) { 20.dp.toPx() }) }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}
