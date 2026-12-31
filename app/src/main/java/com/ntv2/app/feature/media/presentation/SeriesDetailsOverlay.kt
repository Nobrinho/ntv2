package com.ntv2.app.feature.media.presentation

import com.ntv2.app.core.ui.initialKeyFocus
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.ntv2.app.core.player.progress.PlaybackProgressPolicy.FINISHED_FRACTION
import com.ntv2.app.core.player.progress.PlaybackProgressPolicy.WATCHED_FRACTION
import com.ntv2.app.core.ui.BrandButton
import com.ntv2.app.core.ui.BrandButtonLabel
import com.ntv2.app.core.ui.BrandButtonStyle
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.FocusGlideScope
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.core.ui.glideActive
import com.ntv2.app.core.ui.glideTarget
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.tour.TourTip
import com.ntv2.app.core.ui.tour.TourTipHere
import com.ntv2.app.core.ui.tour.TourTarget
import com.ntv2.app.core.ui.tour.tourTarget
import com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo
import com.ntv2.app.core.ui.trapFocus
import androidx.compose.ui.graphics.graphicsLayer
import com.ntv2.app.feature.media.domain.MediaItemSummary
import com.ntv2.app.feature.media.domain.SeasonSummary
import com.ntv2.app.feature.media.domain.SeriesSummary
import com.ntv2.app.feature.media.presentation.state.SearchFilter
import com.ntv2.app.feature.media.presentation.state.SearchFilterKind

/**
 * Detalhes de uma série, no visual do protótipo (celular 16/17/18, TV 10): capa atrás da barra de
 * status, botão "Assistir T_ · E_", seletor de temporada, lista de episódios com miniatura, progresso
 * e estado assistido. Cada linha reproduz seu próprio vídeo; o botão principal toca o próximo
 * episódio ainda não iniciado.
 * Celular = coluna única rolável (temporada no sheet; toque longo no episódio abre as opções).
 * TV = info à esquerda e episódios à direita, foco inicial no botão Assistir.
 *
 * [onRestartEpisode] e [episodeReportSender] são opcionais: quando a tela que abre a série os
 * passar, as opções do episódio ganham "Recomeçar episódio" e "Reportar problema".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeriesDetailsOverlay(
    series: SeriesSummary,
    episodeProgress: Map<String, Float>,
    // Temporada escolhida (guardada no ViewModel: sobrevive à ida ao player). null = a do próximo episódio.
    selectedSeason: Int?,
    onSelectSeason: (Int) -> Unit,
    // Episódio aberto por último (histórico); null = deduz pela ordem da série.
    lastWatchedEpisodeId: String? = null,
    showCovers: Boolean,
    // (episódio, seguintes da série em ordem) — alimentam o autoplay encadeado no player.
    onPlayEpisode: (MediaItemSummary, List<MediaItemSummary>) -> Unit,
    onClose: () -> Unit,
    onFilterClick: (SearchFilter) -> Unit = {},
    onRestartEpisode: ((MediaItemSummary, List<MediaItemSummary>) -> Unit)? = null,
    episodeReportSender: ((MediaItemSummary) -> ReportSender)? = null,
    // Minha lista (null = sem o botão).
    isFavorite: Boolean? = null,
    onToggleFavorite: () -> Unit = {},
    animationsEnabled: Boolean = true
) {
    BackHandler(enabled = true) { onClose() }
    val adaptiveInfo = rememberAdaptiveLayoutInfo()
    val isTv = adaptiveInfo.useTvLayout
    // TV de verdade: abas de temporada e fileira de episódios por D-pad. Tablet deitado: lista por toque.
    val episodeFocusMode = adaptiveInfo.isTv

    val seasons = series.seasons.filter { it.episodes.isNotEmpty() }
    val ordered = remember(series.tmdbId) {
        seasons.sortedBy { it.number }.flatMap { s -> s.episodes.sortedBy { it.episodeNumber } }
    }
    val nextEpisode = resumeEpisode(ordered, episodeProgress, lastWatchedEpisodeId)
    val shownSeason = selectedSeason ?: nextEpisode?.seasonNumber ?: seasons.firstOrNull()?.number ?: 0
    val current: SeasonSummary? = seasons.firstOrNull { it.number == shownSeason } ?: seasons.firstOrNull()
    fun followingOf(ep: MediaItemSummary): List<MediaItemSummary> {
        val i = ordered.indexOfFirst { it.mediaId == ep.mediaId }
        return if (i >= 0) ordered.drop(i + 1) else emptyList()
    }
    fun watchedIn(season: SeasonSummary?): Int =
        season?.episodes?.count { (episodeProgress[it.mediaId] ?: 0f) >= WATCHED_FRACTION } ?: 0

    // Episódio com os detalhes abertos (OK no card abre; Voltar fecha antes de sair da série).
    var expandedEpisode by remember(series.tmdbId) { mutableStateOf<String?>(null) }
    BackHandler(enabled = expandedEpisode != null && !episodeFocusMode) { expandedEpisode = null }
    val playFocus = remember { FocusRequester() }
    val hasSeasonRow = seasons.size > 1
    // TV: o botão pode não estar anexado no 1º frame; tenta por alguns frames até pegar.
    LaunchedEffect(series.tmdbId) {
        repeat(10) {
            if (runCatching { playFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            withFrameNanos { }
        }
    }

    // Sheets do celular (17 = temporadas, 18 = opções do episódio) e o diálogo de reporte.
    var seasonSheet by remember { mutableStateOf(false) }
    var optionsFor by remember { mutableStateOf<MediaItemSummary?>(null) }
    var reportFor by remember { mutableStateOf<MediaItemSummary?>(null) }
    // Botão "Trailer": tela cheia com som. Só aparece com link do YouTube reconhecido.
    val trailerVideoId = remember(series.trailerUrl) {
        com.ntv2.app.feature.media.presentation.trailer.YouTubeIds.videoId(series.trailerUrl)
    }
    var trailerOpen by remember(series.tmdbId) { mutableStateOf(false) }
    val openTrailer: () -> Unit = { if (trailerVideoId != null) trailerOpen = true }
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

    TourTipHere(
        TourTip.Series,
        episodeReportSender != null && !trailerOpen && !seasonSheet && optionsFor == null && reportFor == null && expandedEpisode == null
    )
    FocusGlideScope(Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandColors.Background)
            // Aberto por toque: a 1ª tecla do D-pad leva o foco ao Assistir (sem anel durante o toque).
            .initialKeyFocus(playFocus)
            // A biblioteca continua composta por trás: o foco não pode escapar para ela.
            .trapFocus()
    ) {
        if (isTv) {
            SeriesDetailsWide(
                series = series,
                seasons = seasons,
                current = current,
                episodeProgress = episodeProgress,
                nextEpisode = nextEpisode,
                showCovers = showCovers,
                keyNav = episodeFocusMode,
                playFocus = playFocus,
                watchedIn = ::watchedIn,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                onTrailer = if (trailerVideoId != null) openTrailer else null,
                onPlay = { ep -> onPlayEpisode(ep, followingOf(ep)) },
                // Só abre o painel com algo além de "Assistir" (Recomeçar/Reportar); sem isso o OK segurado reproduz.
                onEpisodeOptions = { ep ->
                    (episodeReportSender != null || (onRestartEpisode != null && (episodeProgress[ep.mediaId] ?: 0f) > 0f))
                        .also { if (it) optionsFor = ep }
                },
                hasEpisodeOptions = episodeReportSender != null,
                optionsEpisodeId = (optionsFor ?: reportFor)?.mediaId,
                onSelectSeason = onSelectSeason,
                onOpenSeasonSheet = { seasonSheet = true },
                onFilterClick = onFilterClick,
                onClose = onClose
            )
        } else {
            // ── Celular: coluna única rolável (16) ──
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val phoneList = androidx.compose.foundation.lazy.rememberLazyListState()
            // Item 2 = 1º episódio, com uma folga em cima para o cabeçalho da lista continuar à vista.
            val tipTop = with(androidx.compose.ui.platform.LocalDensity.current) { 220.dp.roundToPx() }
            ScrollForEpisodeTip(phoneList, item = 2, offset = -tipTop)
            LazyColumn(
                state = phoneList,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = navBottom + 24.dp)
            ) {
                item(key = "hero") {
                    SeriesHero(series, current, showCovers, onClose, onFilterClick)
                }
                item(key = "content") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, top = 14.dp, end = 24.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        SeriesCountChips(series, tv = false)
                        series.overview?.let { SeriesOverview(it, tv = false) }
                        nextEpisode?.let { ep ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                BrandButton(
                                    onClick = { onPlayEpisode(ep, followingOf(ep)) },
                                    modifier = Modifier.fillMaxWidth().focusRequester(playFocus)
                                ) {
                                    Icon(NbrIcons.PlayFilled, contentDescription = null, tint = BrandColors.OnCta, modifier = Modifier.size(20.dp))
                                    BrandButtonLabel(playLabel(ep, episodeProgress[ep.mediaId] ?: 0f))
                                }
                                Text(
                                    ctaHint(ep, episodeProgress[ep.mediaId] ?: 0f, seasons),
                                    style = NbrType.Caption,
                                    color = BrandColors.Accent,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (trailerVideoId != null) {
                                    BrandButton(
                                        onClick = openTrailer,
                                        style = BrandButtonStyle.Secondary,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(NbrIcons.Clapperboard, contentDescription = null, tint = SeriesText, modifier = Modifier.size(20.dp))
                                        BrandButtonLabel("Ver trailer")
                                    }
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Episódios",
                                    style = NbrType.SheetTitle.copy(fontSize = 20.sp, lineHeight = 24.sp),
                                    color = SeriesText
                                )
                                if (hasSeasonRow && current != null) {
                                    SeriesSeasonSelectorChip(current.label) { seasonSheet = true }
                                }
                            }
                            SeriesSeasonProgress(watchedIn(current), current?.episodes?.size ?: 0, tv = false)
                        }
                    }
                }
                itemsIndexed(current?.episodes.orEmpty(), key = { _, ep -> ep.mediaId }, contentType = { _, _ -> "episode" }) { i, ep ->
                    SeriesEpisodeCard(
                        episode = ep,
                        progress = episodeProgress[ep.mediaId] ?: 0f,
                        showCovers = showCovers,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp)
                            .tourTarget(TourTarget.Episode, i == 0),
                        onLongClick = { optionsFor = ep },
                        expanded = expandedEpisode == ep.mediaId,
                        animationsEnabled = animationsEnabled,
                        onPlay = { onPlayEpisode(ep, followingOf(ep)) },
                        onRestart = onRestartEpisode?.let { r -> { r(ep, followingOf(ep)) } },
                        onReport = if (episodeReportSender != null) ({ reportFor = ep }) else null,
                        onClick = { expandedEpisode = if (expandedEpisode == ep.mediaId) null else ep.mediaId }
                    )
                }
            }

        }
            // 17 — escolher temporada.
            SeriesSheet(visible = seasonSheet, title = "Temporadas", onDismiss = { seasonSheet = false }) {
                SeriesSeasonOptions {
                    seasons.forEach { s ->
                        val total = s.episodes.size
                        SeriesSeasonOption(
                            label = s.label,
                            subtitle = "${if (total == 1) "1 episódio" else "$total episódios"} · ${watchedIn(s)} assistidos",
                            selected = s.number == current?.number,
                            onClick = { onSelectSeason(s.number); seasonSheet = false }
                        )
                    }
                }
            }

            // 18 — opções do episódio (toque longo no cartão).
            val opt = optionsFor
            SeriesSheet(
                visible = opt != null,
                title = opt?.seriesEpisodeTitle().orEmpty(),
                onDismiss = { optionsFor = null }
            ) {
                if (opt != null) {
                    Column {
                        SeriesSheetAction(NbrIcons.PlayFilled, "Assistir episódio") {
                            optionsFor = null
                            onPlayEpisode(opt, followingOf(opt))
                        }
                        if (onRestartEpisode != null && (episodeProgress[opt.mediaId] ?: 0f) > 0f) {
                            SeriesSheetAction(NbrIcons.RotateCcw, "Recomeçar episódio") {
                                optionsFor = null
                                onRestartEpisode(opt, followingOf(opt))
                            }
                        }
                        if (episodeReportSender != null) {
                            SeriesSheetAction(NbrIcons.Flag, "Reportar problema", color = BrandColors.Warning) {
                                optionsFor = null
                                reportFor = opt
                            }
                        }
                    }
                }
            }
        if (trailerOpen && trailerVideoId != null) {
            com.ntv2.app.feature.media.presentation.trailer.TrailerFullscreen(
                videoId = trailerVideoId,
                onClose = {
                    trailerOpen = false
                    restoreFocusAfterTrailer = true
                }
            )
        }
        // Dentro do trapFocus da tela: fora dele o diálogo não conseguia receber o foco.
        val rep = reportFor
        if (rep != null && episodeReportSender != null) {
            ReportMediaDialog(
                title = rep.seriesEpisodeTitle(),
                onReport = episodeReportSender(rep),
                onDismiss = { reportFor = null }
            )
        }
    }
    }
}

/** Hero 2.16 do celular (300): capa atrás da barra de status, voltar e o bloco do título no fundo. */
@Composable
private fun SeriesHero(
    series: SeriesSummary,
    season: SeasonSummary?,
    showCovers: Boolean,
    onClose: () -> Unit,
    onFilterClick: (SearchFilter) -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp)) {
        SeriesBackdrop(series, season, showCovers, Modifier.matchParentSize())
        // Ações no topo e título no fundo; título longo empurra o hero para baixo em vez de subir.
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .statusBarsPadding()
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0x1AFFFFFF))
                        .border(1.dp, BrandColors.Border, CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(NbrIcons.ChevronLeft, "Voltar", tint = SeriesText, modifier = Modifier.size(20.dp))
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, top = 40.dp, end = 24.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DetailTitle(series.title, series.logoUrl, tv = false)
                SeriesMetaLine(series, tv = false, onFilterClick = onFilterClick)
            }
        }
    }
}

/**
 * Meta "2022 · Drama · Fantasia" (13/400 text-2). Ano e gêneros continuam clicáveis (listam as
 * mídias do canal com aquele filtro); na TV cada parte é focável com o anel da tela.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeriesMetaLine(series: SeriesSummary, tv: Boolean, onFilterClick: (SearchFilter) -> Unit) {
    val parts = buildList {
        series.year?.let { y -> add(y.toString() to SearchFilter(SearchFilterKind.YEAR, y.toString())) }
        series.genres.map { it.trim() }.filter { it.isNotEmpty() }.forEach { g -> add(genrePt(g) to SearchFilter(SearchFilterKind.GENRE, g)) }
    }
    val hasBadge = com.ntv2.app.core.ui.classIndStyle(series.certification) != null
    if (parts.isEmpty() && !hasBadge) return
    val style = if (tv) NbrType.Caption else NbrType.Secondary
    // Selo ClassInd (informativo) + pílulas de ano/gênero (clicáveis: filtram a busca).
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        com.ntv2.app.core.ui.ClassIndBadge(series.certification, tv = tv)
        parts.forEach { (label, filter) -> MetaLink(label, style, tv) { onFilterClick(filter) } }
    }
}

/** Pílula clicável de ano/gênero; também usada nos detalhes de filme ([DetailMetaLine]). */
@Composable
internal fun MetaLink(label: String, style: androidx.compose.ui.text.TextStyle, tv: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val gliding = glideActive()
    val pill = com.ntv2.app.core.ui.BrandShapes.Pill
    Text(
        label,
        style = style,
        color = SeriesText,
        maxLines = 1,
        modifier = Modifier
            .then(if (tv) Modifier.glideTarget(12.dp) else Modifier)
            .clip(pill)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
                        // Vidro escuro: lê bem sobre capa clara ou escura.
            .background(if (tv && focused) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.38f))
            .border(
                if (tv && focused && !gliding) 2.dp else 1.dp,
                if (tv && focused && !gliding) BrandColors.Accent else Color.White.copy(alpha = 0.28f),
                pill
            )
            .padding(horizontal = 10.dp, vertical = 3.dp)
    )
}

/** Chips informativos (não clicáveis): temporadas, episódios e qualidade. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeriesCountChips(series: SeriesSummary, tv: Boolean) {
    val seasons = series.seasons.count { it.episodes.isNotEmpty() }
    val episodes = series.seasons.sumOf { it.episodes.size }
    val quality = series.seasons.asSequence().flatMap { it.episodes.asSequence() }
        .firstNotNullOfOrNull { it.quality?.takeIf { q -> q.isNotBlank() } }
        ?.trim()?.replace(RX_COMMA_SEP, " • ")
    if (seasons == 0 && episodes == 0 && quality == null) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 8.dp)
    ) {
        if (seasons > 0) SeriesChip(if (seasons == 1) "1 temporada" else "$seasons temporadas", tv)
        if (episodes > 0) SeriesChip(if (episodes == 1) "1 episódio" else "$episodes episódios", tv)
        quality?.let { SeriesChip(it, tv) }
    }
}

/** Capa da série no hero do celular: degradê vertical bg@33% → bg@13% (40%) → bg@93%. */
@Composable
private fun SeriesBackdrop(series: SeriesSummary, season: SeasonSummary?, showCovers: Boolean, modifier: Modifier) {
    val hero = (series.backdropUrl ?: season?.posterUrl ?: series.posterUrl)?.let { com.ntv2.app.core.ui.tmdbAtWidth(it, "w780") }
    Box(modifier = modifier) {
        if (showCovers && hero != null) {
            AsyncImage(model = hero, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(modifier = Modifier.fillMaxSize().drawWithCache {
            val bg = BrandColors.Background
            val v = Brush.verticalGradient(
                0f to bg.copy(alpha = 0.33f),
                0.4f to bg.copy(alpha = 0.13f),
                0.75f to bg.copy(alpha = 0.6f),
                1f to bg.copy(alpha = 0.93f)
            )
            onDrawBehind { drawRect(v) }
        })
    }
}

/**
 * Episódio do botão principal: parte do episódio visto por último ([lastWatchedId], pelo histórico;
 * sem ele, o último na ordem da série com progresso). Se ele não
 * terminou, continua nele; se terminou, vai para o seguinte. Sem nada assistido, o primeiro. Na última
 * temporada toda vista, cai no primeiro ainda não visto (ou no último, se a série inteira foi vista).
 */
internal fun resumeEpisode(
    ordered: List<MediaItemSummary>,
    progress: Map<String, Float>,
    lastWatchedId: String? = null
): MediaItemSummary? {
    fun p(ep: MediaItemSummary) = progress[ep.mediaId] ?: 0f
    val last = ordered.indexOfFirst { it.mediaId == lastWatchedId && p(it) > 0f }
        .takeIf { it >= 0 } ?: ordered.indexOfLast { p(it) > 0f }
    if (last < 0) return ordered.firstOrNull()
    if (p(ordered[last]) < FINISHED_FRACTION) return ordered[last]
    return ordered.getOrNull(last + 1)
        ?: ordered.firstOrNull { p(it) < FINISHED_FRACTION }
        ?: ordered[last]
}

/** "Assistir T1 · E3" ou, começado e não terminado, "Continuar T1 · E3" (sem números: só o verbo). */
private fun playLabel(ep: MediaItemSummary, progress: Float): String {
    val verb = if (progress > 0f && progress < FINISHED_FRACTION) "Continuar" else "Assistir"
    val s = ep.seasonNumber
    val e = ep.episodeNumber
    return if (s != null && e != null) "$verb T$s · E$e" else verb
}

/** "Faltam 22min · Episódio 3 de 10" (o "Faltam" só quando já começou e a duração é conhecida). */
private fun ctaHint(ep: MediaItemSummary, progress: Float, seasons: List<SeasonSummary>): String {
    val season = seasons.firstOrNull { s -> s.episodes.any { it.mediaId == ep.mediaId } }
    val total = season?.episodes?.size ?: 0
    val pos = season?.episodes?.sortedBy { it.episodeNumber }?.indexOfFirst { it.mediaId == ep.mediaId }?.plus(1) ?: 0
    val parts = buildList {
        if (progress > 0f && ep.durationSeconds > 0) {
            val left = (ep.durationSeconds * (1f - progress)).toInt().coerceAtLeast(60)
            add("Faltam ${durationLabel(left)}")
        }
        if (pos > 0 && total > 0) add("Episódio ${ep.episodeNumber ?: pos} de $total")
    }
    return parts.joinToString(" · ")
}

/** Voltar da TV (detalhes do filme): só o ícone, no canto superior direito. */
@Composable
internal fun BackChip(onClose: () -> Unit, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val gliding = glideActive()
    Box(
        modifier = modifier
            .size(48.dp)
            .glideTarget(22.dp)
            .clip(CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClose)
            .background(if (focused) BrandColors.Border else Color(0x1AFFFFFF))
            .then(if (focused && !gliding) Modifier.border(2.dp, Color.White, CircleShape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(NbrIcons.ChevronLeft, "Voltar", tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

// Regex compilado uma vez (criar a cada chamada custava CPU no Fire TV, em caminhos por item/página).
private val RX_COMMA_SEP = Regex("\\s*,\\s*")

/** Sinopse da série nos Detalhes (até 4 linhas). */
@Composable
private fun SeriesOverview(text: String, tv: Boolean) {
    Text(
        text,
        style = if (tv) NbrType.Caption.copy(fontSize = 12.sp, lineHeight = 17.sp) else NbrType.Caption.copy(fontSize = 14.sp, lineHeight = 20.sp),
        color = SeriesText.copy(alpha = 0.85f),
        maxLines = 4,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
    )
}

/** Gêneros de TV do TMDB que vêm sem tradução (o filtro continua usando o nome original). */
internal fun genrePt(g: String): String = when (g.trim().lowercase()) {
    "action & adventure" -> "Ação e aventura"
    "sci-fi & fantasy" -> "Ficção científica e fantasia"
    "war & politics" -> "Guerra e política"
    "kids" -> "Infantil"
    "news" -> "Notícias"
    "soap" -> "Novela"
    "talk" -> "Entrevistas"
    else -> g
}
