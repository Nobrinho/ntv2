package com.ntv2.app.feature.media.presentation

import com.ntv2.app.core.ui.brandBackdrop
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.ntv2.app.core.ui.NbrType
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import com.ntv2.app.feature.media.presentation.state.SearchFilterOptions
import com.ntv2.app.feature.media.presentation.state.SearchFilters
import com.ntv2.app.feature.media.presentation.state.SearchTypeFilter
import com.ntv2.app.core.ui.icons.NbrIcons

/**
 * Busca do celular (12/13 do protótipo): título "Buscar", campo em pílula, chips Tipo/Gênero/Ano
 * (ativos em accent com "X"), contagem e lista de resultados em cartões.
 */
@Composable
internal fun TouchSearchOverlay(
    query: String,
    searchInProgress: Boolean,
    /** A última busca deu erro (rede/Telegram): o vazio mostra falha, não "nada encontrado". */
    searchFailed: Boolean = false,
    suggestions: List<MediaCardUi>,
    hasMore: Boolean,
    loadingMore: Boolean,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    onLoadMore: () -> Unit,
    onSubmit: () -> Unit,
    onSelect: (MediaCardUi) -> Unit,
    series: List<com.ntv2.app.feature.media.domain.SeriesSummary> = emptyList(),
    onSeriesSelect: (com.ntv2.app.feature.media.domain.SeriesSummary) -> Unit = {},
    showCovers: Boolean = true,
    cardLoadingStyle: com.ntv2.app.core.ui.CardLoadingStyle = com.ntv2.app.core.ui.CardLoadingStyle.DEFAULT,
    animationsEnabled: Boolean = true,
    filters: SearchFilters = SearchFilters(),
    filterOptions: SearchFilterOptions = SearchFilterOptions(),
    onFiltersChange: (SearchFilters) -> Unit = {},
    actorCount: Int = 0,
    // Vem da tela: a busca sai da composição ao abrir os detalhes; assim a rolagem volta onde estava.
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
) {
    var showFilterSheet by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Busca nova (texto/filtro mudou) volta ao topo; ao voltar dos detalhes a chave é a mesma e a posição fica.
    val openedWith = remember { query to filters }
    LaunchedEffect(query, filters) { if ((query to filters) != openedWith) gridState.scrollToItem(0) }

    // Busca por elenco (toque num ator): o texto fica desabilitado, o filtro é o ator. Com qualquer
    // filtro de gênero/ano/ator vindo de um chip o teclado não abre sozinho.
    val actorMode = filters.actor != null
    LaunchedEffect(Unit) {
        if (!filters.hasAttribute) {
            fieldFocus.requestFocus()
            keyboard?.show()
        }
    }
    BackHandler(enabled = true) { onClose() }

    val totalResults = series.size + suggestions.size
    val showCount = !searchInProgress && totalResults > 0 && (query.isNotBlank() || filters.hasAttribute)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(com.ntv2.app.core.ui.BrandColors.Background)
            .brandBackdrop(com.ntv2.app.core.ui.BrandBackdropKind.Gradient)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Título "Buscar" 28/700; o voltar fica à esquerda dele.
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    NbrIcons.ChevronLeft,
                    contentDescription = "Voltar",
                    tint = TEXT_PRIMARY,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text("Buscar", style = NbrType.ScreenTitle, color = TEXT_PRIMARY)
        }

        SearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = if (actorMode) "Elenco: ${filters.actor}" else "Digite para buscar por título, canal ou arquivo",
            onSearch = { keyboard?.hide(); onSubmit() },
            onClear = onClear,
            enabled = !actorMode,
            focusRequester = fieldFocus,
            modifier = Modifier.padding(horizontal = 24.dp)
        )

        SearchFilterChipsRow(
            filters = filters,
            options = filterOptions,
            actorCount = actorCount,
            onChange = onFiltersChange,
            onOpenFilters = { keyboard?.hide(); showFilterSheet = true }
        )

        if (showCount) {
            Text(
                resultCountLabel(totalResults),
                style = NbrType.Secondary,
                color = com.ntv2.app.core.ui.BrandColors.TextMuted,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }

        TouchSearchResultsGrid(
            query = query,
            searchInProgress = searchInProgress,
            searchFailed = searchFailed,
            results = suggestions,
            hasMore = hasMore,
            loadingMore = loadingMore,
            gridState = gridState,
            onLoadMore = onLoadMore,
            onSelect = onSelect,
            series = series,
            onSeriesSelect = onSeriesSelect,
            showCovers = showCovers,
            cardLoadingStyle = cardLoadingStyle,
            animationsEnabled = animationsEnabled,
            filtersActive = filters.hasAttribute,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
    }

    if (showFilterSheet) {
        SearchFilterSheet(
            filters = filters,
            options = filterOptions,
            onChange = onFiltersChange,
            onDismiss = { showFilterSheet = false }
        )
    }
}

/**
 * Chips do protótipo (12/13): Tipo, Gênero e Ano abrem o painel de filtros; com filtro aplicado o chip
 * vira o valor em accent com "X" (toque remove). O ator da busca por elenco também aparece aqui.
 */
@Composable
private fun SearchFilterChipsRow(
    filters: SearchFilters,
    options: SearchFilterOptions,
    actorCount: Int,
    onChange: (SearchFilters) -> Unit,
    onOpenFilters: () -> Unit
) {
    val showCategories = options.isAvailable
    if (!showCategories && !filters.isActive) return
    // Chips num LazyRow com chave: o filtro marcado no painel surge com fade e some com fade ao desmarcar.
    val chips = buildList {
        if (filters.type != SearchTypeFilter.ALL) {
            add(FilterChipSpec("type:on", filters.type.label, true) { onChange(filters.copy(type = SearchTypeFilter.ALL)) })
        } else if (showCategories) add(FilterChipSpec("type", "Tipo", false, onOpenFilters))
        filters.actor?.let { a ->
            val count = if (actorCount == 1) "1 filme" else "$actorCount filmes"
            add(FilterChipSpec("actor", if (actorCount > 0) "$a · $count" else a, true) { onChange(filters.copy(actor = null)) })
        }
        filters.director?.let { d -> add(FilterChipSpec("director", "Direção: $d", true) { onChange(filters.copy(director = null)) }) }
        filters.minImdbLabel?.let { add(FilterChipSpec("imdb", it, true) { onChange(filters.copy(minImdb = null)) }) }
        filters.minRtLabel?.let { add(FilterChipSpec("rt", it, true) { onChange(filters.copy(minRt = null)) }) }
        if (filters.genres.isNotEmpty()) {
            filters.genres.forEach { g -> add(FilterChipSpec("genre:$g", g, true) { onChange(filters.copy(genres = filters.genres - g)) }) }
        } else if (showCategories && options.genres.isNotEmpty()) add(FilterChipSpec("genre", "Gênero", false, onOpenFilters))
        if (filters.years.isNotEmpty()) {
            filters.years.sortedDescending().forEach { y -> add(FilterChipSpec("year:$y", y.toString(), true) { onChange(filters.copy(years = filters.years - y)) }) }
        } else if (showCategories && options.years.isNotEmpty()) add(FilterChipSpec("year", "Ano", false, onOpenFilters))
    }
    val fade = androidx.compose.animation.core.tween<Float>(220)
    androidx.compose.foundation.lazy.LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(chips, key = { it.key }, contentType = { "chip" }) { c ->
            SearchChip(
                c.label, active = c.active, removable = c.active,
                modifier = Modifier.animateItem(fadeInSpec = fade, fadeOutSpec = fade),
                onClick = c.onClick
            )
        }
    }
}

private class FilterChipSpec(val key: String, val label: String, val active: Boolean, val onClick: () -> Unit)

/** Painel de filtros: tipo (todos/filmes/séries) e vários gêneros/anos; aplica ao tocar. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SearchFilterSheet(
    filters: SearchFilters,
    options: SearchFilterOptions,
    onChange: (SearchFilters) -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = com.ntv2.app.core.ui.BrandColors.Surface,
        shape = com.ntv2.app.core.ui.BrandShapes.Sheet
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filtros", style = NbrType.SheetTitle, color = TEXT_PRIMARY)
                if (filters.isActive) {
                    Text(
                        "Limpar",
                        color = BRAND_ACCENT,
                        style = NbrType.Chip,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onChange(SearchFilters()) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
            FilterSection("Tipo") {
                SearchTypeFilter.entries.forEach { t ->
                    SearchFilterOptionChip(t.label, filters.type == t) { onChange(filters.copy(type = t)) }
                }
            }
            if (options.genres.isNotEmpty()) {
                FilterSection("Gênero") {
                    options.genres.forEach { g ->
                        SearchFilterOptionChip(g, g in filters.genres) {
                            onChange(filters.copy(genres = if (g in filters.genres) filters.genres - g else filters.genres + g))
                        }
                    }
                }
            }
            if (options.years.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ANO", color = com.ntv2.app.core.ui.BrandColors.TextMuted, style = NbrType.Overline)
                    YearAutocompleteFilter(options.years, filters.years.toSet(), tv = false) { y ->
                        onChange(filters.copy(years = if (y in filters.years) filters.years - y else filters.years + y))
                    }
                }
            }
            RatingFilterChips(filters, options, tv = false, onChange = onChange)
            Box(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title.uppercase(), color = com.ntv2.app.core.ui.BrandColors.TextMuted, style = NbrType.Overline)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) { content() }
    }
}

/** Meta do resultado (filme): canal · duração · partes. */
internal fun MediaCardUi.searchMeta(): String = listOfNotNull(
    channelName.takeIf { it.isNotBlank() },
    durationSeconds.takeIf { it > 0 }?.let { durationLabel(it) },
    partCount.takeIf { it > 1 }?.let { "$it partes" }
).joinToString(" · ")

/** Meta do resultado (série): ano · 1º gênero · temporadas. */
internal fun com.ntv2.app.feature.media.domain.SeriesSummary.searchMeta(): String = listOfNotNull(
    year?.toString(),
    genres.firstOrNull(),
    seasons.size.takeIf { it > 0 }?.let { if (it == 1) "1 temporada" else "$it temporadas" }
).joinToString(" · ")
