package com.ntv2.app.feature.media.presentation

import com.ntv2.app.core.ui.initialKeyFocus
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import com.ntv2.app.core.ui.trapFocus
import com.ntv2.app.core.ui.FocusGlideScope
import com.ntv2.app.core.ui.tmdbAtWidth
import com.ntv2.app.core.ui.imageTiming
import com.ntv2.app.core.ui.slideInFromRight
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ntv2.app.feature.media.presentation.trailer.DetailsTrailerBackdrop
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.feature.media.domain.MovieDetails
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import com.ntv2.app.feature.media.presentation.state.SearchFilter
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import com.ntv2.app.core.ui.icons.NbrIcons

// Tela de detalhes do filme (Continuar/Recomeçar/Voltar), no visual do protótipo:
// celular 14 (detalhe), 15 (em andamento), 20 (abrindo e falha) e TV 09 (detalhe).

internal val BRAND_ACCENT = BrandColors.Accent

/** Altura da capa no celular (protótipo: Hero 390x330, atrás da barra de status). */
private val PHONE_HERO_HEIGHT = 330.dp

/** Texto do aviso de falha ao abrir (tela 20 do protótipo). */
internal const val PLAY_FAILED_NOTICE = "Não foi possível abrir o vídeo. Verifique a internet e tente de novo."

// Tela de Detalhes: responsiva (TV/paisagem com informações à esquerda e elenco à direita; celular em
// pé com capa no topo e conteúdo empilhado). O conteúdo aparece imediatamente; imagens secundárias
// carregam sem bloquear a tela.
@OptIn(ExperimentalFoundationApi::class) // LocalBringIntoViewSpec (rolagem por foco na TV)
@Composable
internal fun MovieDetailsOverlay(
    media: MediaCardUi,
    details: MovieDetails?,
    showCastPhotos: Boolean,
    lowRamPlaybackWarnings: Boolean,
    animationsEnabled: Boolean,
    onPlay: () -> Unit,
    onDismiss: () -> Unit,
    showCovers: Boolean = true,
    playLoading: Boolean = false,
    playFailed: Boolean = false,
    playFailedText: String? = null,
    onRestart: () -> Unit = {},
    isTv: Boolean = true,
    onReport: ReportSender = { _, _, _ -> },
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    recommendations: List<MediaCardUi> = emptyList(),
    onRecommendationClick: (MediaCardUi) -> Unit = {},
    onFilterClick: (SearchFilter) -> Unit = {},
    // Configuração local + flag remota já combinadas (MediaLibraryUiState.trailerPreviewEnabled).
    trailerPreviewEnabled: Boolean = false
) {
    BackHandler(enabled = true) { onDismiss() }
    var reporting by remember { mutableStateOf(false) }
    val playFocus = remember { FocusRequester() }
    // Botão "Trailer": tela cheia com som. Só aparece com link do YouTube reconhecido.
    val trailerVideoId = remember(details?.trailerUrl) {
        com.ntv2.app.feature.media.presentation.trailer.YouTubeIds.videoId(details?.trailerUrl)
    }
    var trailerOpen by remember(media.mediaId) { mutableStateOf(false) }
    // WebView do trailer compartilhado: o botão "Trailer" assume a prévia em andamento (sem recarregar).
    val trailerHandle = remember(media.mediaId) { com.ntv2.app.feature.media.presentation.trailer.TrailerHandle() }
    // Depois de ver em tela cheia, a prévia não volta a tocar nesta abertura.
    var trailerWatched by remember(media.mediaId) { mutableStateOf(false) }
    // Tela cheia usando a própria prévia (TV): a interface dos detalhes some por cima do vídeo.
    var trailerInPlace by remember(media.mediaId) { mutableStateOf(false) }
    // Ao fechar a tela cheia o foco volta ao botão principal. Pedido um quadro depois: enquanto a
    // tela cheia existe, o foco preso nela recusa o pedido e ia parar no "Voltar".
    var restoreFocusAfterTrailer by remember { mutableStateOf(false) }
    LaunchedEffect(restoreFocusAfterTrailer) {
        if (restoreFocusAfterTrailer) {
            withFrameNanos { }
            runCatching { playFocus.requestFocus() }
            restoreFocusAfterTrailer = false
        }
    }
    val onTrailerClick: (() -> Unit)? = trailerVideoId?.let { id ->
        {
            trailerHandle.handoff = trailerHandle.canHandOff(id)
            trailerInPlace = trailerHandle.handoff
            trailerWatched = true
            trailerOpen = true
        }
    }

    // O fundo é o banner do filme (nunca o pôster): só cai para a capa do card se não houver banner.
    // Com "Capas" desligadas nas configurações, a tela não exibe nenhuma imagem de capa/banner.
    val backdrop = if (!showCovers) null else details?.backdropPath?.let { tmdbAtWidth(it, "w780") }
        ?: media.posterPath ?: media.thumbnailPath
    // Entrada nº 4 (slide da direita): a arte de fundo entra quando termina de carregar, em vez de
    // simplesmente aparecer de um quadro para o outro.
    var backdropLoaded by remember(backdrop) { mutableStateOf(false) }
    val backdropTiming = imageTiming("fundo", backdrop)
    // Registra o que a tela TEM no instante em que abre: se o endereço já existe aqui e a imagem só
    // aparece 30 s depois, o atraso está no carregamento; se vier "sem imagem", está nos metadados.
    LaunchedEffect(media.mediaId, backdrop, details) {
        android.util.Log.i(
            "NtvImg",
            "detalhes ${media.mediaId}: fundo=${backdrop ?: "sem imagem"} " +
                "elenco=${details?.cast?.count { it.photoUrl != null } ?: 0} fotos"
        )
    }
    // Prévia do trailer visível na TV: o logo encolhe para sair de cima do vídeo (ver DetailTitle).
    var trailerShowing by remember(media.mediaId) { mutableStateOf(false) }
    androidx.compose.runtime.CompositionLocalProvider(LocalTrailerShowing provides trailerShowing) {
    // Rolagem única da coluna de conteúdo: começa sempre no TOPO. Focar o botão "Continuar" arrastava
    // a rolagem para o meio ao abrir; após posicionar o foco, trazemos a rolagem de volta ao topo.
    val contentScroll = rememberScrollState()
    LaunchedEffect(Unit) {
        runCatching { playFocus.requestFocus() }
        withFrameNanos { }
        withFrameNanos { }
        runCatching { contentScroll.scrollTo(0) }
    }

    com.ntv2.app.core.ui.tour.TourTipHere(com.ntv2.app.core.ui.tour.TourTip.Movie, !playLoading && !trailerOpen && !reporting)
    // trapFocus: a grade continua composta por trás — o foco não pode escapar para ela.
    FocusGlideScope(Modifier.fillMaxSize()) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(BrandColors.Background)
            // Aberto por toque: a 1ª tecla do D-pad leva o foco ao Assistir (sem anel durante o toque).
            .initialKeyFocus(playFocus)
            .trapFocus()
    ) {
        val portrait = maxHeight > maxWidth
        val compactLandscape = !portrait && maxHeight < 520.dp
        // Capturado aqui porque dentro do Column o receiver implícito passa a ser o ColumnScope.
        val screenHeight = maxHeight
        if (portrait) {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(contentScroll)) {
                // Capa de 330 dp atrás da barra de status; o título fica sobre o degradê do rodapé dela.
                Box(modifier = Modifier.fillMaxWidth().height(PHONE_HERO_HEIGHT)) {
                    if (backdrop != null) {
                        AsyncImage(
                            model = backdrop, contentDescription = null, contentScale = ContentScale.Crop,
                            onState = { backdropTiming(it); if (it.isDone()) backdropLoaded = true },
                            modifier = Modifier.fillMaxSize()
                                .slideInFromRight(backdropLoaded, animationsEnabled)
                        )
                        // Prévia do trailer por cima da imagem e por baixo do degradê; a imagem fica como reserva.
                        DetailsTrailerBackdrop(
                            trailerUrl = details?.trailerUrl,
                            // "Assistir" apertado ou trailer em tela cheia: sai a prévia (o WebView é destruído).
                            trailerPreviewEnabled = trailerPreviewEnabled && !playLoading &&
                                (if (trailerOpen) trailerInPlace else !trailerWatched),
                            showCovers = showCovers,
                            imageLoaded = backdropLoaded,
                            animationsEnabled = animationsEnabled,
                            modifier = Modifier.fillMaxSize(),
                            handle = trailerHandle
                        )
                    }
                    Box(
                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(118.dp).background(
                            Brush.verticalGradient(0f to Color(0x00090B0F), 1f to BrandColors.Background)
                        )
                    )
                    DetailHeader(
                        media = media,
                        details = details,
                        tv = false,
                        onFilterClick = onFilterClick,
                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, bottom = 20.dp)
                    )
                }
                DetailsInfo(
                    media, details, showCastPhotos, lowRamPlaybackWarnings, animationsEnabled,
                    playFocus, onPlay, onDismiss,
                    actionsFirst = true,
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 24.dp),
                    playLoading = playLoading,
                    playFailed = playFailed,
                    playFailedText = playFailedText,
                    onRestart = onRestart,
                    tv = false,
                    headerInHero = true,
                    onReportClick = { reporting = true },
                    onTrailerClick = onTrailerClick,
                    isFavorite = isFavorite,
                    onToggleFavorite = onToggleFavorite,
                    recommendations = recommendations,
                    showCovers = showCovers,
                    onRecommendationClick = onRecommendationClick,
                    onFilterClick = onFilterClick
                )
            }
        } else {
            // TV: herói (backdrop + infos à esquerda + elenco à direita) e ABAIXO uma fileira de
            // recomendações na largura toda. O herói deixa o topo das capas aparecendo no rodapé da tela,
            // sinalizando que há mais conteúdo ao rolar.
            val showRecommendations = recommendations.isNotEmpty()
            val hideUi = trailerOpen && trailerInPlace
            val heroMinHeight = if (showRecommendations && !hideUi) screenHeight - RECOMMENDATIONS_PEEK else screenHeight
            val scope = rememberCoroutineScope()
            var heroHeightPx by remember { mutableIntStateOf(0) }
            val density = androidx.compose.ui.platform.LocalDensity.current
            val cast = details?.cast.orEmpty().photosFirst()
            // A rolagem por foco padrão da TV reposiciona a tela a cada movimento (mantém o item focado
            // num ponto fixo): andar de Assistir para o botão ao lado já rolava para baixo. Aqui só rola
            // quando o item focado não está inteiro na tela — na prática, ao descer para "Porque você viu".
            CompositionLocalProvider(LocalBringIntoViewSpec provides remember(density) { ScrollOnlyIfHidden(with(density) { 16.dp.toPx() }) }) {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(contentScroll)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = heroMinHeight)
                        .onSizeChanged { heroHeightPx = it.height }
                ) {
                    if (backdrop != null) {
                        AsyncImage(
                            model = backdrop, contentDescription = null, contentScale = ContentScale.Crop,
                            onState = { backdropTiming(it); if (it.isDone()) backdropLoaded = true },
                            modifier = Modifier.matchParentSize()
                                .slideInFromRight(backdropLoaded, animationsEnabled)
                        )
                        // Prévia do trailer por cima da imagem e por baixo do degradê; a imagem fica como reserva.
                        DetailsTrailerBackdrop(
                            trailerUrl = details?.trailerUrl,
                            // "Assistir" apertado ou trailer em tela cheia: sai a prévia (o WebView é destruído).
                            trailerPreviewEnabled = trailerPreviewEnabled && !playLoading &&
                                (if (trailerOpen) trailerInPlace else !trailerWatched),
                            showCovers = showCovers,
                            imageLoaded = backdropLoaded,
                            animationsEnabled = animationsEnabled,
                            modifier = Modifier.matchParentSize(),
                            handle = trailerHandle,
                            fillsScreen = true,
                            onVisibleChange = { trailerShowing = it }
                        )
                    }
                    // Degradê do protótipo (da esquerda: 98% -> 80% em 45% -> 20%) e um escurecimento no
                    // rodapé para as recomendações. Um nó só, com os degradês em cache.
                    Box(modifier = Modifier.matchParentSize().graphicsLayer { alpha = if (hideUi) 0f else 1f }.drawWithCache {
                        val h = Brush.horizontalGradient(0f to Color(0xFA090B0F), 0.45f to Color(0xCC090B0F), 1f to Color(0x33090B0F))
                        val v = Brush.verticalGradient(0f to Color(0x00090B0F), 0.7f to Color(0x00090B0F), 1f to Color(0xE6090B0F))
                        onDrawBehind {
                            drawRect(h)
                            drawRect(v)
                        }
                    })
                    // Pista de que há mais abaixo: some quando a rolagem desce até as recomendações.
                    if (showRecommendations && !hideUi) {
                        Row(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                                .graphicsLayer { alpha = (1f - contentScroll.value / 120f).coerceIn(0f, 1f) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(NbrIcons.ChevronDown, contentDescription = null, tint = BrandColors.TextSecondary, modifier = Modifier.size(20.dp))
                            Text("Mais abaixo: recomendados", color = BrandColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    // Protótipo 09: padding 72/96 px e 96 px entre a coluna de informações e o elenco.
                    Row(
                        modifier = Modifier.fillMaxWidth().align(Alignment.TopStart)
                            .graphicsLayer { alpha = if (hideUi) 0f else 1f }
                            .padding(start = 48.dp, end = 48.dp, top = 36.dp, bottom = 44.dp),
                        horizontalArrangement = Arrangement.spacedBy(48.dp)
                    ) {
                        DetailsInfo(
                            media, details, showCastPhotos, lowRamPlaybackWarnings, animationsEnabled,
                            playFocus, onPlay, onDismiss,
                            actionsFirst = compactLandscape,
                            modifier = Modifier.weight(1f),
                            playLoading = playLoading,
                            playFailed = playFailed,
                            playFailedText = playFailedText,
                            onRestart = onRestart,
                            tv = true,
                            // O elenco vai na coluna da direita (protótipo 09).
                            showCast = false,
                            onReportClick = { reporting = true },
                            onTrailerClick = onTrailerClick,
                            isFavorite = isFavorite,
                            onToggleFavorite = onToggleFavorite,
                            // As recomendações vão nas fileiras full-width abaixo (não inline na coluna).
                            showInlineRecommendations = false,
                            onRecommendationClick = onRecommendationClick,
                            onFilterClick = onFilterClick
                        )
                        if (cast.isNotEmpty()) {
                            MovieDetailCastColumn(
                                cast = cast,
                                showPhotos = showCastPhotos,
                                animationsEnabled = animationsEnabled,
                                onFilterClick = onFilterClick,
                                // Cabe no herói (descontados os paddings 36/44 da linha): elenco longo rola
                                // por dentro em vez de esticar o herói e esconder as recomendações do rodapé.
                                modifier = Modifier.width(260.dp).heightIn(max = (heroMinHeight - 36.dp - 44.dp).coerceAtLeast(160.dp))
                            )
                        }
                    }
                }
                if (showRecommendations && !hideUi) {
                    PosterTrackRow(
                        label = recommendationsHeading(details?.title ?: media.title),
                        items = recommendations,
                        showCovers = showCovers,
                        useTvLayout = true,
                        onCardClick = onRecommendationClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            // Saindo das recomendações (de volta ao herói): rola ao topo, se o herói cabe
                            // na tela; senão fica a rolagem mínima para mostrar o item focado. O grupo é
                            // SÓ desta fileira: um grupo no herói (tela toda) cobria o botão voltar e o
                            // D-pad não achava mais nada abaixo/à esquerda dele.
                            .onFocusChanged { focus ->
                                if (!focus.hasFocus && contentScroll.value > 0 && heroHeightPx <= contentScroll.viewportSize) {
                                    scope.launch { contentScroll.animateScrollTo(0) }
                                }
                            }
                            .focusGroup()
                            .background(BrandColors.Background)
                            .padding(start = 48.dp, end = 32.dp, top = 6.dp, bottom = 44.dp)
                    )
                }
            }
            }
        }
        // Celular: voltar redondo de 48 dp no canto superior esquerdo, sobre a capa (protótipo 14).
        if (portrait) {
            MovieDetailRoundButton(
                icon = NbrIcons.ChevronLeft,
                description = "Voltar",
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp, top = 4.dp)
            )
        }
        if (trailerOpen && trailerVideoId != null) {
            com.ntv2.app.feature.media.presentation.trailer.TrailerFullscreen(
                videoId = trailerVideoId,
                handle = trailerHandle,
                onClose = {
                    trailerHandle.handoff = false
                    trailerInPlace = false
                    trailerOpen = false
                    restoreFocusAfterTrailer = true
                }
            )
        }
        if (reporting) {
            ReportMediaDialog(
                title = details?.title ?: media.title,
                onReport = onReport,
                onDismiss = {
                    reporting = false
                    runCatching { playFocus.requestFocus() }
                }
            )
        }
    }
    }
    }
}

internal fun coil.compose.AsyncImagePainter.State.isDone(): Boolean =
    this is coil.compose.AsyncImagePainter.State.Success || this is coil.compose.AsyncImagePainter.State.Error

/** Título (ou logo), título original e a linha "ano · gêneros · duração". */
@Composable
internal fun DetailHeader(
    media: MediaCardUi,
    details: MovieDetails?,
    tv: Boolean,
    onFilterClick: (SearchFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val title = details?.title ?: media.title
    val durationSecs = details?.durationSeconds?.takeIf { it > 0 } ?: media.durationSeconds
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (tv) 10.dp else 6.dp)) {
        DetailTitle(title, details?.logoPath, tv)
        details?.originalTitle?.takeIf { it.isNotBlank() && it != title }?.let {
            Text(it, color = BrandColors.TextSecondary, style = NbrType.BodyLarge)
        }
        if (tv) {
            // TV: a linha de texto e os chips na mesma fileira (protótipo 09).
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DetailMetaLine(details, durationSecs, tv = true, onFilterClick = onFilterClick)
                DetailChips(details, media.partCount, tv = true)
            }
        } else {
            DetailMetaLine(details, durationSecs, tv = false, onFilterClick = onFilterClick)
        }
    }
}
