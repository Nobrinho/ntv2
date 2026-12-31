package com.ntv2.app.feature.media.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ntv2.app.core.ui.NbrType
import androidx.tv.material3.Text
import com.ntv2.app.feature.media.presentation.state.MediaCardUi

// Busca da biblioteca: teclado de TV, busca por toque e lista de resultados.

// Teclado da TV do protótipo (TV 08): letras em ordem alfabética, 6 colunas, números no fim.
internal val KEYBOARD_ROWS = listOf(
    "abcdef",
    "ghijkl",
    "mnopqr",
    "stuvwx",
    "yz1234",
    "567890"
)

/** Contagem/estado da busca: 11/400 muted ao lado dos chips da TV ("4 resultados"). */
@Composable
internal fun SearchStatusText(
    query: String,
    resultCount: Int,
    searchInProgress: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (searchInProgress && query.isNotBlank()) {
            CircularProgressIndicator(
                color = BRAND_ACCENT,
                strokeWidth = 2.dp,
                modifier = Modifier.size(12.dp)
            )
        }
        Text(
            text = when {
                query.isBlank() -> "Digite algo para buscar"
                searchInProgress -> "Pesquisando…"
                else -> resultCountLabel(resultCount)
            },
            color = com.ntv2.app.core.ui.BrandColors.TextMuted,
            style = NbrType.Caption.copy(fontSize = 11.sp, lineHeight = 13.sp),
            maxLines = 1
        )
    }
}

internal fun resultCountLabel(count: Int): String = if (count == 1) "1 resultado" else "$count resultados"

/** Resultados da busca no celular e no tablet: grade de capas 16:9 (séries primeiro). */
@Composable
internal fun TouchSearchResultsGrid(
    query: String,
    searchInProgress: Boolean,
    /** A última busca deu erro (rede/Telegram): o vazio mostra falha, não "nada encontrado". */
    searchFailed: Boolean = false,
    results: List<MediaCardUi>,
    hasMore: Boolean,
    loadingMore: Boolean,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    onLoadMore: () -> Unit,
    onSelect: (MediaCardUi) -> Unit,
    modifier: Modifier = Modifier,
    series: List<com.ntv2.app.feature.media.domain.SeriesSummary> = emptyList(),
    onSeriesSelect: (com.ntv2.app.feature.media.domain.SeriesSummary) -> Unit = {},
    showCovers: Boolean = true,
    cardLoadingStyle: com.ntv2.app.core.ui.CardLoadingStyle = com.ntv2.app.core.ui.CardLoadingStyle.DEFAULT,
    animationsEnabled: Boolean = true,
    // Gênero/ano ativos listam mídias mesmo sem texto digitado.
    filtersActive: Boolean = false
) {
    val hidden = (query.isBlank() && !filtersActive) || searchInProgress
    val visibleResults = remember(hidden, results) { if (hidden) emptyList() else results }
    val visibleSeries = remember(hidden, series) { if (hidden) emptyList() else series }
    val totalCovers = visibleSeries.size + visibleResults.size
    val shouldLoadMore by remember(totalCovers) {
        androidx.compose.runtime.derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            totalCovers > 0 && last >= totalCovers - 6
        }
    }
    LaunchedEffect(shouldLoadMore, hasMore, loadingMore) {
        if (shouldLoadMore && hasMore && !loadingMore) onLoadMore()
    }
    val coverImage: @Composable (String, String) -> Unit = { cover, title ->
        com.ntv2.app.core.ui.CoverWithLoading(cover, title, cardLoadingStyle, animationsEnabled, Modifier.fillMaxSize())
    }

    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(150.dp),
        state = gridState,
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 24.dp, end = 24.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(visibleSeries, key = { "series_${it.tmdbId}" }, contentType = { "series" }) { s ->
            SearchResultCard(s.title, s.searchMeta(), badge = "SÉRIE", onClick = { onSeriesSelect(s) }) {
                WideCover(showCovers, s.thumbUrl, s.backdropUrl, s.logoUrl, frame = null, poster = s.posterUrl) { coverImage(it, s.title) }
            }
        }
        items(visibleResults, key = { it.mediaId }, contentType = { "media" }) { media ->
            SearchResultCard(
                title = media.title,
                meta = media.searchMeta(),
                badge = com.ntv2.app.core.player.VideoResolution.label(height = media.videoHeight),
                onClick = { onSelect(media) }
            ) {
                WideCover(
                    showCovers, media.thumbPath, media.backdropPath, media.logoPath, media.thumbnailPath, media.posterPath
                ) { coverImage(it, media.title) }
            }
        }
        if (totalCovers > 0) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                SearchListFooter(loadingMore = loadingMore, hasMore = hasMore)
            }
        }
        if (searchInProgress && (query.isNotBlank() || filtersActive)) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 34.dp),
                    contentAlignment = Alignment.Center
                ) { SearchingIndicator() }
            }
        } else if (totalCovers == 0 && (query.isNotBlank() || filtersActive)) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                SearchEmptyPanel(query = query, failed = searchFailed)
            }
        }
    }
}

/**
 * Resultados da busca da TV (TV 08): grade de pôsteres com o título embaixo (séries primeiro).
 * Mesmas regras de exibição (esconde durante a busca, "Pesquisando…", sem resultado, "Fim da lista")
 * e paginação infinita ao aproximar do fim. [cellModifier] recebe o índice da célula na grade
 * (séries + filmes) e o id dela, para a TV anexar foco/D-pad.
 */
@Composable
internal fun SearchResultsList(
    query: String,
    searchInProgress: Boolean,
    /** A última busca deu erro (rede/Telegram): o vazio mostra falha, não "nada encontrado". */
    searchFailed: Boolean = false,
    results: List<MediaCardUi>,
    hasMore: Boolean,
    loadingMore: Boolean,
    listState: androidx.compose.foundation.lazy.grid.LazyGridState,
    onLoadMore: () -> Unit,
    onSelect: (MediaCardUi) -> Unit,
    modifier: Modifier = Modifier,
    cellModifier: (index: Int, id: String) -> Modifier = { _, _ -> Modifier },
    series: List<com.ntv2.app.feature.media.domain.SeriesSummary> = emptyList(),
    onSeriesSelect: (com.ntv2.app.feature.media.domain.SeriesSummary) -> Unit = {},
    showCovers: Boolean = true,
    columns: Int = 3,
    /** Repassado ao botão do vazio ("Pedir este título"). */
    emptyActionModifier: Modifier = Modifier
) {
    val visibleResults = remember(query, searchInProgress, results) {
        if (query.isBlank() || searchInProgress) emptyList() else results
    }
    val visibleSeries = remember(query, searchInProgress, series) {
        if (query.isBlank() || searchInProgress) emptyList() else series
    }
    val totalCovers = visibleSeries.size + visibleResults.size
    // Paginação infinita: dispara ao aproximar do fim da grade.
    val shouldLoadMore by remember(totalCovers) {
        androidx.compose.runtime.derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            totalCovers > 0 && last >= totalCovers - 6
        }
    }
    LaunchedEffect(shouldLoadMore, hasMore, loadingMore) {
        if (shouldLoadMore && hasMore && !loadingMore) onLoadMore()
    }

    // Sem isto o Compose da TV reposiciona a grade a cada foco, mesmo andando na mesma linha.
    scrollOnlyIfHidden {
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns),
        state = listState,
        modifier = modifier,
        // Folga para o zoom e o brilho do foco não serem cortados nas bordas.
        // (zoom de 1,07 + aro: a 1ª linha era cortada em cima com 8 dp).
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        itemsIndexed(visibleSeries, key = { _, s -> "series_${s.tmdbId}" }, contentType = { _, _ -> "series" }) { i, s ->
            TvSearchPoster(
                cover = if (showCovers) (s.posterUrl ?: s.backdropUrl)?.let { com.ntv2.app.core.ui.gridCoverUrl(it) } else null,
                title = s.title,
                modifier = cellModifier(i, "series_${s.tmdbId}"),
                onClick = { onSeriesSelect(s) }
            )
        }
        itemsIndexed(visibleResults, key = { _, m -> m.mediaId }, contentType = { _, _ -> "media" }) { j, media ->
            TvSearchPoster(
                cover = if (showCovers) (media.posterPath ?: media.thumbnailPath)?.let { com.ntv2.app.core.ui.gridCoverUrl(it) } else null,
                title = media.title,
                modifier = cellModifier(visibleSeries.size + j, media.mediaId),
                onClick = { onSelect(media) }
            )
        }
        if (totalCovers > 0 && (loadingMore || !hasMore)) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                SearchListFooter(loadingMore = loadingMore, hasMore = hasMore)
            }
        }
        if (searchInProgress && query.isNotBlank()) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 34.dp),
                    contentAlignment = Alignment.Center
                ) { SearchingIndicator(tv = true) }
            }
        } else if (totalCovers == 0 && query.isNotBlank()) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                SearchEmptyPanel(query = query, tv = true, failed = searchFailed, actionModifier = emptyActionModifier)
            }
        }
    }
    }
}

/** Tecla genérica do teclado da TV (mantida para quem já a usa): mesmo visual de [TvKey]. */
@Composable
internal fun KeyButton(
    label: String,
    modifier: Modifier,
    onClick: () -> Unit
) {
    TvKey(label = label, modifier = modifier, onClick = onClick)
}
