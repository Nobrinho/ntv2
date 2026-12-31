package com.ntv2.app.feature.media.presentation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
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
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.core.ui.glideActive
import com.ntv2.app.core.ui.glideTarget
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.tour.TourTarget
import com.ntv2.app.core.ui.tour.tourTarget
import com.ntv2.app.core.ui.tmdbAtWidth
import com.ntv2.app.feature.media.domain.MediaItemSummary
import com.ntv2.app.feature.media.domain.SeasonSummary
import com.ntv2.app.feature.media.domain.SeriesSummary
import com.ntv2.app.feature.media.presentation.state.SearchFilter
import kotlinx.coroutines.launch

/**
 * Detalhes da série em tela larga (TV e tablet deitado), no padrão da Netflix:
 * - a arte ocupa a tela, nítida, com degradê só à esquerda e embaixo (sem trailer automático);
 * - 1ª dobra: logo, meta, sinopse, Assistir/Continuar com barra de progresso e ações (lista, trailer);
 * - 2ª dobra: temporadas (abas na TV, seletor no tablet) e episódios.
 *   TV: fileira de miniaturas 16:9 com o resumo do episódio em foco num painel fixo acima (nada expande).
 *   Tablet: lista com a sinopse sempre visível; toque reproduz, toque longo abre as opções.
 */
@Composable
internal fun SeriesDetailsWide(
    series: SeriesSummary,
    seasons: List<SeasonSummary>,
    current: SeasonSummary?,
    episodeProgress: Map<String, Float>,
    nextEpisode: MediaItemSummary?,
    showCovers: Boolean,
    keyNav: Boolean,
    playFocus: FocusRequester,
    watchedIn: (SeasonSummary?) -> Int,
    isFavorite: Boolean?,
    onToggleFavorite: () -> Unit,
    onTrailer: (() -> Unit)?,
    onPlay: (MediaItemSummary) -> Unit,
    /** Abre as opções do episódio; false = não há opções (o toque longo vira "assistir"). */
    onEpisodeOptions: (MediaItemSummary) -> Boolean,
    /** Todo episódio tem opções: mostra a dica "Segure OK para opções". */
    hasEpisodeOptions: Boolean,
    /** Episódio com as opções (ou o reporte) abertas: ao fechar, o foco volta a ele. */
    optionsEpisodeId: String?,
    onSelectSeason: (Int) -> Unit,
    onOpenSeasonSheet: () -> Unit,
    onFilterClick: (SearchFilter) -> Unit,
    onClose: () -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val episodes = remember(current) { current?.episodes.orEmpty().sortedBy { it.episodeNumber } }
    // Foco descendo para temporadas/episódios: a 2ª dobra sobe inteira; voltando às ações, a 1ª.
    fun showFold(index: Int) { scope.launch { listState.animateScrollToItem(index) } }
    // TV: ↓ das ações e ↑ dos episódios caem na temporada atual (não na aba mais próxima na tela).
    val seasonTabs = keyNav && seasons.size > 1
    val seasonFocus = remember { FocusRequester() }
    val toSeason = Modifier.focusProperties { if (seasonTabs) down = seasonFocus }
    // ↓ das abas cai sempre no episódio 1 (não no card mais próximo na tela).
    val firstEpFocus = remember { FocusRequester() }
    val epRow = rememberLazyListState()
    // Cada temporada abre do início da fileira; o item 0 composto mantém o firstEpFocus anexado.
    LaunchedEffect(current?.number) { epRow.scrollToItem(0) }
    ScrollForEpisodeTip(listState, item = 1)
    // Na 2ª dobra a arte escurece para o texto do episódio ler bem sobre qualquer imagem.
    val folded by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }
    val dim by animateFloatAsState(if (folded) 0.6f else 0f, tween(300), label = "dim")

    Box(Modifier.fillMaxSize()) {
        WideBackdrop(series, current, showCovers)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim }.background(BrandColors.Background))
        LazyColumn(
            state = listState,
            // A lista rola por baixo da barra de status sem passar por trás dos ícones.
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, bottom = 36.dp)
        ) {
            item(key = "top", contentType = "top") {
                Column(
                    modifier = Modifier
                        // Começa no topo, como nos detalhes do filme (no tablet, abaixo do voltar fixo).
                        .padding(top = if (keyNav) 36.dp else 72.dp)
                        .widthIn(max = 620.dp)
                        .onFocusChanged { if (it.hasFocus) showFold(0) },
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (keyNav) MovieDetailBackLink(onClose, Modifier.focusProperties { if (nextEpisode != null) down = playFocus })
                    DetailTitle(series.title, series.logoUrl, tv = true)
                    SeriesWideMeta(series, keyNav, onFilterClick)
                    series.overview?.let {
                        Text(
                            it,
                            style = NbrType.Caption.copy(fontSize = 14.sp, lineHeight = 20.sp),
                            color = SeriesText.copy(alpha = 0.9f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    nextEpisode?.let { ep ->
                        val p = episodeProgress[ep.mediaId] ?: 0f
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                BrandButton(onClick = { onPlay(ep) }, modifier = Modifier.width(260.dp).focusRequester(playFocus).then(toSeason)) {
                                    Icon(NbrIcons.PlayFilled, contentDescription = null, tint = BrandColors.OnCta, modifier = Modifier.size(15.dp))
                                    BrandButtonLabel(playLabelWide(ep, p))
                                }
                            }
                            if (isFavorite != null) MovieDetailPillButton(
                                icon = if (isFavorite) NbrIcons.Check else NbrIcons.Plus,
                                label = "Minha lista",
                                onClick = onToggleFavorite,
                                modifier = toSeason
                            )
                            if (onTrailer != null) MovieDetailPillButton(NbrIcons.Clapperboard, "Trailer", onTrailer, modifier = toSeason)
                        }
                        // Progresso do episódio do botão (substitui "Episódio N de M" e o contador repetido).
                        if (p > 0f && p < FINISHED_FRACTION) {
                            Row(Modifier.width(260.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                ProgressTrack(p, Modifier.weight(1f))
                                if (ep.durationSeconds > 0) Text(
                                    "Faltam ${durationLabel((ep.durationSeconds * (1f - p)).toInt().coerceAtLeast(60))}",
                                    style = NbrType.Caption.copy(fontSize = 11.sp),
                                    color = BrandColors.TextSecondary
                                )
                            }
                        }
                    }
                }
            }
            item(key = "seasons", contentType = "seasons") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 12.dp)
                        .onFocusChanged { if (it.hasFocus) showFold(1) },
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (seasons.size > 1 && keyNav) {
                        // TV: abas — ◀ ▶ trocam de temporada direto, sem abrir menu.
                        // Row (não Lazy): toda aba existe, então o ↓ pode mirar a atual mesmo fora da tela.
                        Row(
                            modifier = Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()).padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            seasons.forEach { s ->
                                SeriesTvSeasonChip(
                                    label = if (seasons.size > 6) "T${s.number}" else s.label,
                                    selected = s.number == current?.number,
                                    modifier = (if (s.number == current?.number) Modifier.focusRequester(seasonFocus) else Modifier)
                                        .focusProperties { if (episodes.isNotEmpty()) down = firstEpFocus },
                                    onClick = { onSelectSeason(s.number) }
                                )
                            }
                        }
                    } else if (seasons.size > 1 && current != null) {
                        SeriesSeasonSelectorChip(current.label, onOpenSeasonSheet)
                    } else {
                        Text("Episódios", style = NbrType.SheetTitle.copy(fontSize = 18.sp), color = SeriesText)
                    }
                    if (episodes.isNotEmpty()) Text(
                        "${watchedIn(current)} de ${episodes.size} assistidos",
                        style = NbrType.Caption.copy(fontSize = 11.sp),
                        color = BrandColors.TextMuted
                    )
                }
            }
            if (keyNav) {
                item(key = "episodes-row", contentType = "episodes-row") {
                    var focusedEp by remember(current?.number) { mutableStateOf(episodes.firstOrNull()) }
                    Column(
                        modifier = Modifier.onFocusChanged { if (it.hasFocus) showFold(1) },
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Painel fixo com o resumo do episódio em foco: altura constante, nada pula.
                        Column(Modifier.height(64.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            focusedEp?.let { ep ->
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        listOf(ep.seriesEpisodeTitle(), ep.episodeFacts()).filter { it.isNotBlank() }.joinToString("  ·  "),
                                        style = NbrType.Secondary.copy(fontWeight = FontWeight.Bold),
                                        color = SeriesText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (hasEpisodeOptions) Text(
                                        "Segure OK para opções",
                                        style = NbrType.Caption.copy(fontSize = 11.sp),
                                        color = BrandColors.TextMuted, maxLines = 1
                                    )
                                }
                                ep.synopsis?.trim()?.takeIf { it.isNotEmpty() }?.let {
                                    Text(it, style = NbrType.Caption.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                        color = BrandColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        LazyRow(
                            state = epRow,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp)
                        ) {
                            itemsIndexed(episodes, key = { _, ep -> ep.mediaId }, contentType = { _, _ -> "tile" }) { i, ep ->
                                EpisodeTile(
                                    episode = ep,
                                    progress = episodeProgress[ep.mediaId] ?: 0f,
                                    showCovers = showCovers,
                                    onFocused = { focusedEp = ep },
                                    optionsOpen = ep.mediaId == optionsEpisodeId,
                                    modifier = (if (i == 0) Modifier.focusRequester(firstEpFocus) else Modifier)
                                        .focusProperties { if (seasonTabs) up = seasonFocus }
                                        .tourTarget(TourTarget.Episode, i == 0),
                                    onPlay = { onPlay(ep) },
                                    onLongClick = { if (!onEpisodeOptions(ep)) onPlay(ep) }
                                )
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(episodes, key = { _, ep -> ep.mediaId }, contentType = { _, _ -> "episode" }) { i, ep ->
                    EpisodeListRow(
                        modifier = Modifier.tourTarget(TourTarget.Episode, i == 0),
                        episode = ep,
                        progress = episodeProgress[ep.mediaId] ?: 0f,
                        showCovers = showCovers,
                        onPlay = { onPlay(ep) },
                        onLongClick = { if (!onEpisodeOptions(ep)) onPlay(ep) }
                    )
                }
            }
        }
        // Tablet: voltar em ícone no canto (na TV ele fica no topo da coluna).
        if (!keyNav) {
            Box(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(16.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(NbrIcons.ChevronLeft, "Voltar", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** Arte nítida em tela cheia; degradê só onde há texto (esquerda e base). */
@Composable
private fun WideBackdrop(series: SeriesSummary, season: SeasonSummary?, showCovers: Boolean) {
    val hero = (series.backdropUrl ?: season?.posterUrl ?: series.posterUrl)?.let { tmdbAtWidth(it, "w1280") }
    Box(Modifier.fillMaxSize().background(BrandColors.Background)) {
        if (showCovers && hero != null) {
            AsyncImage(model = hero, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopEnd, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().drawWithCache {
            val bg = BrandColors.Background
            val h = Brush.horizontalGradient(
                0f to bg.copy(alpha = 0.96f), 0.4f to bg.copy(alpha = 0.78f), 0.7f to Color.Transparent
            )
            val v = Brush.verticalGradient(
                0f to bg.copy(alpha = 0.3f), 0.15f to Color.Transparent, 0.5f to Color.Transparent, 0.85f to bg.copy(alpha = 0.9f), 1f to bg.copy(alpha = 0.98f)
            )
            onDrawBehind { drawRect(h); drawRect(v) }
        })
    }
}

/** "2005 · 16 · Drama · Mistério" (ano e gêneros clicáveis) + "15 temporadas · 316 episódios · 1080p". */
@Composable
private fun SeriesWideMeta(series: SeriesSummary, tv: Boolean, onFilterClick: (SearchFilter) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SeriesMetaLine(series, tv, onFilterClick)
        val s = series.seasons.count { it.episodes.isNotEmpty() }
        val e = series.seasons.sumOf { it.episodes.size }
        val q = series.seasons.asSequence().flatMap { it.episodes.asSequence() }
            .firstNotNullOfOrNull { it.quality?.takeIf { x -> x.isNotBlank() } }?.trim()
        val facts = listOfNotNull(
            s.takeIf { it > 0 }?.let { if (it == 1) "1 temporada" else "$it temporadas" },
            e.takeIf { it > 0 }?.let { if (it == 1) "1 episódio" else "$it episódios" },
            q
        ).joinToString("  ·  ")
        if (facts.isNotEmpty()) Text(facts, style = NbrType.Caption.copy(fontSize = 12.sp), color = BrandColors.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun ProgressTrack(fraction: Float, modifier: Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).background(BrandColors.Accent))
    }
}

/** Dica dos episódios: eles ficam abaixo da dobra, então a lista rola até o [item] e volta ao topo no fim. */
@Composable
internal fun ScrollForEpisodeTip(list: androidx.compose.foundation.lazy.LazyListState, item: Int, offset: Int = 0) {
    val showing = com.ntv2.app.core.ui.tour.LocalTour.current?.current?.target == TourTarget.Episode
    var scrolled by remember { mutableStateOf(false) }
    LaunchedEffect(showing) {
        if (showing) { scrolled = true; list.animateScrollToItem(item, offset) }
        else if (scrolled) { scrolled = false; list.animateScrollToItem(0) }
    }
}

/** TV: miniatura 16:9 com título embaixo; OK reproduz, segurar OK abre as opções. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeTile(
    episode: MediaItemSummary,
    progress: Float,
    showCovers: Boolean,
    onFocused: () -> Unit,
    optionsOpen: Boolean,
    modifier: Modifier,
    onPlay: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val tileFocus = remember { FocusRequester() }
    var hadOptions by remember { mutableStateOf(false) }
    LaunchedEffect(optionsOpen) {
        if (hadOptions && !optionsOpen) runCatching { tileFocus.requestFocus() }
        hadOptions = optionsOpen
    }
    val ring = focused && !glideActive()
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.width(232.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier
                .glideTarget(10.dp)
                .clip(shape)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
                .okClickOrHold(onPlay, onLongClick)
                .focusRequester(tileFocus)
                .combinedClickable(onClick = onPlay, onLongClick = onLongClick)
                .border(if (ring) 3.dp else 0.dp, if (ring) BrandColors.Accent else Color.Transparent, shape)
        ) {
            SeriesEpisodeThumb(episode, progress, showCovers, showTrack = progress > 0f && progress < WATCHED_FRACTION, width = 232, height = 130, radius = 10)
            if (focused) Icon(NbrIcons.PlayFilled, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.Center).size(26.dp))
            if (progress >= WATCHED_FRACTION) {
                Icon(NbrIcons.CircleCheck, "Assistido", tint = BrandColors.Success, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp))
            }
        }
        Text(
            episode.seriesEpisodeTitle(),
            style = NbrType.Caption.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = if (focused) SeriesText else BrandColors.TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (episode.durationSeconds > 0) Text(durationLabel(episode.durationSeconds), style = NbrType.Caption.copy(fontSize = 11.sp), color = BrandColors.TextMuted)
    }
}

/** Tablet: linha com miniatura, título, duração e sinopse sempre visível (sem expandir). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeListRow(
    episode: MediaItemSummary,
    progress: Float,
    showCovers: Boolean,
    modifier: Modifier,
    onPlay: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onPlay, onLongClick = onLongClick)
            .background(BrandColors.Surface.copy(alpha = 0.72f))
            .padding(10.dp)
            .heightIn(min = 90.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            SeriesEpisodeThumb(episode, progress, showCovers, showTrack = progress > 0f && progress < WATCHED_FRACTION, width = 176, height = 99, radius = 8)
            Icon(NbrIcons.PlayFilled, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.Center).size(26.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(episode.seriesEpisodeTitle(), style = NbrType.Secondary.copy(fontWeight = FontWeight.Bold), color = SeriesText,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (progress >= WATCHED_FRACTION) Icon(NbrIcons.CircleCheck, "Assistido", tint = BrandColors.Success, modifier = Modifier.size(18.dp))
            }
            if (episode.durationSeconds > 0) Text(durationLabel(episode.durationSeconds), style = NbrType.Caption.copy(fontSize = 11.sp), color = BrandColors.TextMuted)
            episode.synopsis?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Text(it, style = NbrType.Caption.copy(fontSize = 12.sp, lineHeight = 17.sp), color = BrandColors.TextSecondary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** "Assistir T1:E1" / "Continuar T2:E5" (sem números: só o verbo). */
private fun playLabelWide(ep: MediaItemSummary, progress: Float): String {
    val verb = if (progress > 0f && progress < FINISHED_FRACTION) "Continuar" else "Assistir"
    val s = ep.seasonNumber
    val e = ep.episodeNumber
    return if (s != null && e != null) "$verb T$s:E$e" else verb
}
