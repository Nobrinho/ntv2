package com.ntv2.app.feature.media.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.ntv2.app.core.ui.FocusGlideRing
import com.ntv2.app.core.ui.LocalFocusGlide
import com.ntv2.app.core.ui.drawFocusRing
import com.ntv2.app.core.ui.focusGlideHost
import com.ntv2.app.core.ui.focusGlideTarget
import com.ntv2.app.core.ui.rememberFocusGlide
import com.ntv2.app.core.ui.CardLoadingStyle
import com.ntv2.app.core.ui.CardLoadingPlaceholder
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import kotlin.math.roundToInt
import com.ntv2.app.core.ui.icons.NbrIcons

// Grade da biblioteca: cards, esqueleto de carregamento e "Carregar mais".

// Botão único, largo e centralizado no fim da grade. Feedback de foco (verde) e de carregamento
// (spinner). A visibilidade/fade é controlada por quem o exibe (AnimatedVisibility).
@Composable
internal fun LoadMoreButton(
    loading: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val accent = com.ntv2.app.core.ui.BrandColors.Accent
    val content = if (focused) com.ntv2.app.core.ui.BrandColors.OnCta else Color.White
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .height(44.dp)
            .clip(com.ntv2.app.core.ui.BrandShapes.Pill)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = !loading, onClick = onClick)
            .background(if (focused) accent else Color(0x14FFFFFF))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) accent else Color(0x33FFFFFF),
                shape = com.ntv2.app.core.ui.BrandShapes.Pill
            )
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(color = content, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            Text("Carregando…", color = content, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        } else {
            Icon(NbrIcons.ChevronDown, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
            Text("Carregar mais", color = content, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

// Layout masonry (empacotamento por altura) otimizado para TV.
// 5 colunas virtuais: card retrato (9:16) ocupa 1 coluna; card horizontal (16:9) ocupa 2
// colunas adjacentes. A proporção vem do post (pôster → retrato; só frame → horizontal).
// 6 colunas: card horizontal (2 col) cabe 3 por linha; retrato (1 col) até 6 por linha.
// Colunas pela largura DISPONÍVEL da grade (dp): ~130dp por card. Cards menores no celular
// (2 no retrato, ~5 na paisagem) e ~6 na TV (teto). Evita card gigante em telas largas.
internal const val GRID_TARGET_COL_DP = 107f
/** Folga em volta do card focado ao rolar para mostrá-lo (zoom de 1,07 + afastamento e traço do anel). */
private val FOCUS_REVEAL_MARGIN = 20.dp

/**
 * Card focado sempre inteiro na tela (com folga para o zoom e o anel). O "bring into view" do foco
 * aceitava card parcialmente visível: ao voltar dos Detalhes ele ficava cortado ao meio.
 */
private fun kotlinx.coroutines.CoroutineScope.revealGridItem(state: LazyStaggeredGridState, key: Any, marginPx: Float) {
    launch {
        // Espera a rolagem do próprio foco ("bring into view", restauração) assentar; só então mede.
        withFrameNanos { }
        var waited = 0
        while (state.isScrollInProgress && waited < 60) {
            withFrameNanos { }
            waited++
        }
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return@launch
        val top = item.offset.y - marginPx
        val bottom = item.offset.y + item.size.height + marginPx
        val delta = when {
            top < info.viewportStartOffset -> top - info.viewportStartOffset
            bottom > info.viewportEndOffset -> bottom - info.viewportEndOffset
            else -> 0f
        }
        if (delta != 0f) state.animateScrollBy(delta)
    }
}

/** [revealGridItem] para a grade de linhas fixas. */
private fun kotlinx.coroutines.CoroutineScope.revealFixedGridItem(
    state: androidx.compose.foundation.lazy.grid.LazyGridState, key: Any, marginPx: Float
) {
    launch {
        withFrameNanos { }
        var waited = 0
        while (state.isScrollInProgress && waited < 60) {
            withFrameNanos { }
            waited++
        }
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return@launch
        val top = item.offset.y - marginPx
        val bottom = item.offset.y + item.size.height + marginPx
        val delta = when {
            top < info.viewportStartOffset -> top - info.viewportStartOffset
            bottom > info.viewportEndOffset -> bottom - info.viewportEndOffset
            else -> 0f
        }
        if (delta != 0f) state.animateScrollBy(delta)
    }
}

/** Item visível da grade, igual nos dois tipos (mosaico e linhas fixas). */
internal data class GridVisibleItem(val key: Any, val index: Int)

/**
 * Estado da grade de filmes: mosaico (proporção de cada capa) ou linhas fixas (canal com catálogo,
 * cards 2:3). A tela fala só com este objeto; [uniform] diz qual dos dois está na tela.
 */
@androidx.compose.runtime.Stable
internal class LibraryGridState(
    val staggered: LazyStaggeredGridState,
    val fixed: androidx.compose.foundation.lazy.grid.LazyGridState
) {
    var uniform by mutableStateOf(false)
    val visibleItems: List<GridVisibleItem>
        get() = if (uniform) fixed.layoutInfo.visibleItemsInfo.map { GridVisibleItem(it.key, it.index) }
        else staggered.layoutInfo.visibleItemsInfo.map { GridVisibleItem(it.key, it.index) }
    suspend fun scrollToItem(index: Int) {
        if (uniform) fixed.scrollToItem(index) else staggered.scrollToItem(index)
    }
}

@Composable
internal fun rememberLibraryGridState(): LibraryGridState {
    val staggered = androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState()
    val fixed = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    return remember(staggered, fixed) { LibraryGridState(staggered, fixed) }
}

internal fun columnsForWidthDp(widthDp: Float): Int =
    (widthDp / GRID_TARGET_COL_DP).toInt().coerceIn(2, 6)
internal val GRID_GAP = 12.dp
// Celular, grid de 8pt (skill ui-ux-design-systems): margem da tela e espaço entre cards/blocos.
internal val PHONE_SCREEN_MARGIN = 16.dp
/** Tablet deitado: visual de TV sem a margem de overscan (5%); 24 dp no grid de 8 pt. */
internal val TABLET_SCREEN_MARGIN = 24.dp
internal val PHONE_GRID_GAP = 16.dp
// Quantos cards antes do fim o foco dispara o carregamento da próxima página.
internal const val AUTO_LOAD_THRESHOLD = 10
internal val CARD_TITLE_H = 56.dp

/**
 * Um bloco de largura total antes dos cards (destaque, trilha, título). Cada bloco é um item próprio da
 * grade: fora da tela é descartado, e [contentType] deixa uma trilha reaproveitar a composição de outra.
 */
internal class GridBlock(val key: String, val contentType: String, val content: @Composable () -> Unit)

/** Prefixo das keys dos blocos (nunca colide com mediaId de card). */
internal const val GRID_BLOCK_PREFIX = "blk_"

@Composable
internal fun LazyMediaGrid(
    items: List<MediaCardUi>,
    showCovers: Boolean,
    cardLoadingStyle: CardLoadingStyle,
    animationsEnabled: Boolean,
    lowRamPlaybackWarnings: Boolean,
    hasMore: Boolean,
    loadingMore: Boolean,
    gridState: LibraryGridState,
    focusRequesterFor: (String) -> FocusRequester,
    onCardFocused: (String) -> Unit,
    onCardClick: (MediaCardUi) -> Unit,
    loadMoreFocus: FocusRequester,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    // Blocos no topo da grade (destaque, trilhas, título), rolando junto com os cards.
    headerBlocks: List<GridBlock> = emptyList(),
    // Folga nas bordas: na TV o card focado cresce e ganha o aro; no celular o protótipo alinha a grade à margem.
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
    horizontalGap: Dp = GRID_GAP,
    verticalGap: Dp = GRID_GAP,
    // Celular (protótipo): nome sempre sob a capa; TV: nome só quando não há pôster.
    titleBelow: Boolean = false,
    // Canal com catálogo (pôsteres TMDB 2:3): cards de altura igual, então o mosaico vira linhas alinhadas.
    uniform: Boolean = false
) {
    val scope = rememberCoroutineScope()
    val state = gridState.staggered
    SideEffect { gridState.uniform = uniform }
    val hasHeader = headerBlocks.isNotEmpty()
    val revealMarginPx = with(androidx.compose.ui.platform.LocalDensity.current) { FOCUS_REVEAL_MARGIN.toPx() }
    // Grade de alturas mistas: a busca espacial padrão do ↑/↓ às vezes pula de coluna.
    // Aqui ↑/↓ seguem a mesma coluna (lane); se o alvo não está visível, rola um card e tenta de novo.
    fun moveInLane(mediaId: String, down: Boolean): Boolean {
        val cur = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == mediaId } ?: return false
        fun target() = state.layoutInfo.visibleItemsInfo
            .filter { it.lane == cur.lane && it.key != "load-more" && (it.key as? String)?.startsWith(GRID_BLOCK_PREFIX) != true }
            .filter { if (down) it.index > cur.index else it.index < cur.index }
            .let { l -> if (down) l.minByOrNull { it.index } else l.maxByOrNull { it.index } }
        fun focusLoadMore(): Boolean = down && hasMore &&
            runCatching { loadMoreFocus.requestFocus() }.isSuccess
        target()?.let { t ->
            runCatching { focusRequesterFor(t.key as String).requestFocus() }
            return true
        }
        // Subindo sem card acima na coluna (1ª linha): com cabeçalho (trilhas), deixa a busca de foco
        // padrão levar às trilhas — ela rola sozinha. Sem isto, ficava rolando preso na 1ª linha.
        if (!down && hasHeader) return false
        if (state.layoutInfo.visibleItemsInfo.any { it.key == "load-more" } && focusLoadMore()) return true
        val canScroll = if (down) state.canScrollForward else state.canScrollBackward
        if (!canScroll) return false
        scope.launch {
            val step = (cur.size.height + GRID_GAP.value * 2).toFloat()
            state.scrollBy(if (down) step else -step)
            withFrameNanos { }
            val t = target()
            if (t != null) runCatching { focusRequesterFor(t.key as String).requestFocus() } else focusLoadMore()
        }
        return true
    }
    // Com o anel da tela (rail + grade juntos) usa o dela; senão, um próprio só da grade.
    val screenGlide = LocalFocusGlide.current
    val ownGlide = rememberFocusGlide(animationsEnabled && screenGlide == null)
    val glide = screenGlide ?: ownGlide
    BoxWithConstraints(modifier = modifier.focusGlideHost(ownGlide)) {
        val columns = columnsForWidthDp(maxWidth.value)
        // Um card (o mesmo nos dois tipos de grade) e o "Carregar mais".
        val card: @Composable (MediaCardUi) -> Unit = { media ->
            val requester = focusRequesterFor(media.mediaId)
            MediaCard(
                media = media,
                showCover = showCovers,
                cardLoadingStyle = cardLoadingStyle,
                animationsEnabled = animationsEnabled,
                showPlaybackWarning = lowRamPlaybackWarnings && media.needsLowRamPlaybackWarning(),
                titleBelow = titleBelow,
                uniform = uniform,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusGlideTarget(media.mediaId, glide, radius = CARD_RADIUS, scale = com.ntv2.app.core.ui.BRAND_FOCUS_SCALE)
                    .focusRequester(requester)
                    .onFocusChanged { if (it.isFocused) { onCardFocused(media.mediaId); if (uniform) scope.revealFixedGridItem(gridState.fixed, media.mediaId, revealMarginPx) else scope.revealGridItem(state, media.mediaId, revealMarginPx) } }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionDown -> moveInLane(media.mediaId, down = true)
                            Key.DirectionUp -> moveInLane(media.mediaId, down = false)
                            else -> false
                        }
                    },
                onClick = { onCardClick(media) }
            )
        }
        val loadMore: @Composable () -> Unit = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                LoadMoreButton(
                    loading = loadingMore,
                    focusRequester = loadMoreFocus,
                    onClick = onLoadMore
                )
            }
        }
        if (uniform) {
            // Canal com catálogo: linhas fixas (o mosaico redistribuía os cards entre as colunas ao rolar).
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns),
                state = gridState.fixed,
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(horizontalGap),
                verticalArrangement = Arrangement.spacedBy(verticalGap)
            ) {
                val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> androidx.compose.foundation.lazy.grid.GridItemSpan =
                    { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                headerBlocks.forEach { b -> item(key = b.key, span = full, contentType = b.contentType) { b.content() } }
                items(items = items, key = { it.mediaId }, contentType = { if (it.posterPath != null) 0 else 1 }) { card(it) }
                if (hasMore) item(key = "load-more", span = full) { loadMore() }
            }
        } else LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(columns),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(horizontalGap),
            verticalItemSpacing = verticalGap
        ) {
            headerBlocks.forEach { b ->
                item(key = b.key, span = StaggeredGridItemSpan.FullLine, contentType = b.contentType) { b.content() }
            }
            items(
                items = items,
                key = { it.mediaId },
                contentType = { if (it.posterPath != null) 0 else 1 }
            ) { media -> card(media) }
            if (hasMore) {
                item(key = "load-more", span = StaggeredGridItemSpan.FullLine) { loadMore() }
            }
        }
        FocusGlideRing(ownGlide)
    }
}

internal fun MediaCardUi.gridAspectRatio(showCovers: Boolean): Float {
    val hasPoster = posterPath != null
    val aspect = when {
        !showCovers -> 2f / 3f
        coverAspectRatio > 0f -> coverAspectRatio
        hasPoster -> 2f / 3f
        else -> 16f / 9f
    }
    return aspect.coerceIn(0.45f, 2.2f)
}

// Skeleton do grid: um mosaico de placeholders com pulse suave, usando o MESMO empacotamento
// do masonry — dá a sensação de que a grade está preenchendo (melhor que um "Carregando…").
@Composable
internal fun MediaGridSkeleton(
    showCovers: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    // State lido só no desenho: o pulso redesenha os blocos sem recompor o esqueleto a cada quadro
    // (ele roda justamente enquanto a biblioteca carrega e a CPU está mais ocupada).
    val alpha = transition.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton-alpha"
    )
    // Mosaico determinístico: mistura paisagem (16:9) e retrato (2:3); capas OFF → tudo retrato.
    val aspects = remember(showCovers) {
        if (!showCovers) List(24) { 2f / 3f }
        else listOf(
            16f / 9f, 2f / 3f, 2f / 3f, 16f / 9f, 2f / 3f, 16f / 9f,
            2f / 3f, 16f / 9f, 2f / 3f, 2f / 3f, 16f / 9f, 2f / 3f,
            16f / 9f, 2f / 3f, 2f / 3f, 16f / 9f, 2f / 3f, 2f / 3f
        )
    }

    Layout(
        modifier = modifier.clipToBounds(),
        content = {
            aspects.forEach { _ ->
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .drawBehind { drawRect(Color.White, alpha = alpha.value) }
                    )
                    if (!showCovers) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .drawBehind { drawRect(Color.White, alpha = alpha.value) }
                        )
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val gapPx = GRID_GAP.roundToPx()
        val titlePx = if (showCovers) 0 else CARD_TITLE_H.roundToPx()
        val totalW = constraints.maxWidth
        val cols = columnsForWidthDp(totalW / density)
        val colW = ((totalW - gapPx * (cols - 1)) / cols).coerceAtLeast(1)
        val colHeights = IntArray(cols)
        val placed = ArrayList<Triple<Placeable, Int, Int>>(measurables.size)

        measurables.forEachIndexed { i, measurable ->
            val aspect = aspects[i].coerceIn(0.45f, 2.2f)
            val landscape = showCovers && aspect > 1.15f && cols >= 2
            val span = if (landscape) 2 else 1
            val wPx = if (span == 2) colW * 2 + gapPx else colW
            val hPx = (wPx / aspect).roundToInt() + titlePx

            val startCol = if (span == 1) {
                (0 until cols).minByOrNull { colHeights[it] } ?: 0
            } else {
                (0 until cols - 1).minByOrNull { maxOf(colHeights[it], colHeights[it + 1]) } ?: 0
            }
            val y = if (span == 1) colHeights[startCol]
                    else maxOf(colHeights[startCol], colHeights[startCol + 1])
            val x = startCol * (colW + gapPx)

            placed.add(Triple(measurable.measure(Constraints.fixed(wPx, hPx)), x, y))

            val bottom = y + hPx + gapPx
            if (span == 1) {
                colHeights[startCol] = bottom
            } else {
                colHeights[startCol] = bottom
                colHeights[startCol + 1] = bottom
            }
        }

        val maxH = if (constraints.hasBoundedHeight) constraints.maxHeight else (colHeights.maxOrNull() ?: 0)
        val totalH = (colHeights.maxOrNull() ?: 0).coerceAtMost(maxH)
        layout(totalW, totalH) {
            placed.forEach { (p, x, y) -> p.place(x, y) }
        }
    }
}

private val FOCUS_ACCENT = com.ntv2.app.core.ui.BrandColors.Accent

/** Raio da capa do protótipo (12 dp). */
internal val CARD_RADIUS = 12.dp
private val CardShape = RoundedCornerShape(CARD_RADIUS)

/** Borda neutra do card sem foco (some conforme o foco chega). */
private fun DrawScope.drawIdleBorder(fraction: Float) {
    if (fraction >= 1f) return
    val line = 1.dp.toPx()
    drawRoundRect(
        color = com.ntv2.app.core.ui.BrandColors.Border.copy(alpha = 0x33 / 255f * (1f - fraction)),
        topLeft = androidx.compose.ui.geometry.Offset(line / 2, line / 2),
        size = androidx.compose.ui.geometry.Size(size.width - line, size.height - line),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(CARD_RADIUS.toPx() - line / 2),
        style = androidx.compose.ui.graphics.drawscope.Stroke(line)
    )
}

@Composable
internal fun MediaCard(
    media: MediaCardUi,
    showCover: Boolean,
    cardLoadingStyle: CardLoadingStyle,
    animationsEnabled: Boolean,
    showPlaybackWarning: Boolean,
    modifier: Modifier,
    titleBelow: Boolean = false,
    // Canal com catálogo: todo card 2:3 com o nome dentro quando não há pôster (altura igual = linhas alinhadas).
    uniform: Boolean = false,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    // Com pôster → capa retrato (9:16). Sem pôster (capas ON) → frame 16:9. Capas OFF → placeholder.
    val cover = if (showCover) (media.posterPath ?: media.thumbnailPath)?.let { com.ntv2.app.core.ui.gridCoverUrl(it) } else null
    val noPoster = !showCover || media.posterPath == null
    val showTitle = !uniform && !titleBelow && noPoster
    // Foco: aro verde (cor de destaque do app) com contorno escuro por dentro, desenhado POR CIMA
    // da capa. Só a borda branca sumia em pôsteres claros e o usuário se perdia.
    // Tudo que muda com o foco (aro, fundo) segue UMA fração animada 0..1. Antes o aro e o
    // fundo trocavam de uma vez: ao passar de um card para o outro havia
    // um instante com nenhum card em destaque (e o zIndex caía antes da hora),
    // o que dava a impressão de a grade tremer.
    // State (sem `by`): lido só no graphicsLayer/desenho, então a animação de foco não recompõe o card.
    val focusFraction = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(if (animationsEnabled) com.ntv2.app.core.ui.FOCUS_ANIM_MS else 0, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "card-focus"
    )
    Box(
        modifier = modifier
            // Contínuo: sem "salto" de camada ao trocar o foco.
            .zIndex(if (focused) 1f else 0f)
            // O foco/clique vêm ANTES da escala: assim o "bring into view" da grade usa os limites sem
            // escala e não rola a tela por causa do zoom.
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .graphicsLayer {
                val sc = 1f + (com.ntv2.app.core.ui.BRAND_FOCUS_SCALE - 1f) * focusFraction.value
                scaleX = sc; scaleY = sc
            }
            // Sem título abaixo: o card inteiro é a "capa" (clip, borda e aro); com título abaixo (celular),
            // só a capa recebe esse acabamento e o nome fica solto embaixo, como no protótipo.
            .then(if (titleBelow) Modifier else Modifier.cardFrame(showTitle, focusFraction))
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Capa (proporção da imagem) com barra de progresso e alerta opcional de reprodução.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (uniform) 2f / 3f else media.gridAspectRatio(showCover))
                    .then(if (titleBelow) Modifier.cardFrame(false, focusFraction) else Modifier)
                    // Com capa, o fundo é pintado pela própria CoverWithLoading só até a imagem cobrir o card.
                    .then(if (cover == null) Modifier.background(com.ntv2.app.core.ui.BrandColors.SurfaceAlt) else Modifier)
            ) {
                if (cover != null) {
                    com.ntv2.app.core.ui.CoverWithLoading(
                        cover = cover,
                        contentDescription = media.title,
                        style = cardLoadingStyle,
                        animationsEnabled = animationsEnabled,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            NbrIcons.Clapperboard,
                            contentDescription = null,
                            tint = com.ntv2.app.core.ui.BrandColors.ContentDisabled,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }

                if (uniform && noPoster) PlaceholderTitle(media.title)
                if (media.mediaId.startsWith("series_")) {
                    PosterBadge(text = "Série", modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 8.dp))
                }

                // Selos nos cantos, em pílula escura: resolução no topo esquerdo, duração embaixo à direita
                // (acima da barra de progresso). Só aparecem quando o dado é conhecido.
                val resolutionBadge = com.ntv2.app.core.player.VideoResolution.label(height = media.videoHeight)
                val badgeBottom = if (media.progress > 0f) 12.dp else 8.dp
                if (resolutionBadge != null) {
                    PosterBadge(
                        text = resolutionBadge,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = badgeBottom)
                    )
                }
                if (media.durationSeconds > 0) {
                    PosterBadge(
                        text = durationLabel(media.durationSeconds),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = badgeBottom)
                    )
                }

                if (media.progress > 0f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Color(0x33FFFFFF))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(media.progress)
                                .height(4.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                if (showPlaybackWarning) {
                    // Ícone neutro de alerta (aparelho pode não decodificar vídeo em alta resolução).
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(Color(0xCC000000))
                            .padding(4.dp)
                    ) {
                        Icon(
                            NbrIcons.TriangleAlert,
                            contentDescription = "Pode não reproduzir vídeo neste aparelho",
                            tint = com.ntv2.app.core.ui.BrandColors.Warning,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (showTitle) {
                Text(
                    media.title,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(CARD_TITLE_H)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
            // Com capa, a própria arte identifica o título: o nome só aparece sem capa.
            if (!uniform && titleBelow && noPoster) {
                Text(
                    media.title,
                    color = TEXT_PRIMARY,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = com.ntv2.app.core.ui.NbrType.Chip
                )
            }
        }
    }
}

/** Nome do título dentro do card sem pôster (topo, sobre o placeholder): não muda a altura do card. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.PlaceholderTitle(title: String) {
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Text(
            title,
            color = Color.White,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall
        )
    }
}

/** Acabamento da capa: raio do protótipo, fundo do foco, borda sutil em repouso e aro (sem animações). */
private fun Modifier.cardFrame(filled: Boolean, focus: androidx.compose.runtime.State<Float>): Modifier = this
    .clip(CardShape)
    .drawBehind {
        val focusFraction = focus.value
        if (filled || focusFraction > 0f) {
            drawRect(androidx.compose.ui.graphics.lerp(com.ntv2.app.core.ui.BrandColors.Fill, com.ntv2.app.core.ui.BrandColors.BorderSubtle, focusFraction))
        }
    }
    .drawWithContent {
        drawContent()
        val focusFraction = focus.value
        drawIdleBorder(focusFraction)
        if (focusFraction > 0f) drawFocusRing(size, focusFraction, CARD_RADIUS.toPx())
    }

/** Selo do card: pílula escura de cantos baixos para o texto ler sobre qualquer capa. */
@Composable
private fun CardBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xCC090B0F))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/** Seletor de abas Filmes/Séries (segmented). Mostrado só quando o canal tem séries. */
@Composable
internal fun LibraryTabSelector(
    selected: com.ntv2.app.feature.media.presentation.state.LibraryTab,
    showAll: Boolean = false,
    onSelect: (com.ntv2.app.feature.media.presentation.state.LibraryTab) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showAll) LibraryTabChip(
            label = "Tudo",
            active = selected == com.ntv2.app.feature.media.presentation.state.LibraryTab.ALL,
            onClick = { onSelect(com.ntv2.app.feature.media.presentation.state.LibraryTab.ALL) }
        )
        LibraryTabChip(
            label = "Filmes",
            active = selected == com.ntv2.app.feature.media.presentation.state.LibraryTab.MOVIES,
            onClick = { onSelect(com.ntv2.app.feature.media.presentation.state.LibraryTab.MOVIES) }
        )
        LibraryTabChip(
            label = "Séries",
            active = selected == com.ntv2.app.feature.media.presentation.state.LibraryTab.SERIES,
            onClick = { onSelect(com.ntv2.app.feature.media.presentation.state.LibraryTab.SERIES) }
        )
    }
}

@Composable
private fun LibraryTabChip(label: String, active: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = com.ntv2.app.core.ui.BrandShapes.Pill
    Box(
        modifier = Modifier
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .background(if (active) FOCUS_ACCENT else com.ntv2.app.core.ui.BrandColors.Fill)
            .border(
                if (focused) 2.dp else 1.dp,
                when {
                    focused -> com.ntv2.app.core.ui.BrandColors.Accent
                    active -> FOCUS_ACCENT
                    else -> com.ntv2.app.core.ui.BrandColors.BorderSubtle
                },
                shape
            )
            .height(32.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (active) com.ntv2.app.core.ui.BrandColors.OnCta else com.ntv2.app.core.ui.BrandColors.TextSecondary,
            style = if (active) com.ntv2.app.core.ui.NbrType.Chip else com.ntv2.app.core.ui.NbrType.Chip.copy(fontWeight = FontWeight.Medium)
        )
    }
}

/** Grade de séries (pôster 2:3). Lista pequena, carregada de uma vez do índice (sem paginação). */
@Composable
internal fun LazySeriesGrid(
    series: List<com.ntv2.app.feature.media.domain.SeriesSummary>,
    showCovers: Boolean,
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    focusRequesterFor: (String) -> FocusRequester,
    onSeriesClick: (com.ntv2.app.feature.media.domain.SeriesSummary) -> Unit,
    onCardFocused: (String) -> Unit = {},
    cardLoadingStyle: CardLoadingStyle = CardLoadingStyle.DEFAULT,
    animationsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
    horizontalGap: Dp = GRID_GAP,
    verticalGap: Dp = GRID_GAP,
    titleBelow: Boolean = false
) {
    // Com o anel da tela (rail + grade juntos) usa o dela; senão, um próprio só da grade.
    val screenGlide = LocalFocusGlide.current
    val ownGlide = rememberFocusGlide(animationsEnabled && screenGlide == null)
    val glide = screenGlide ?: ownGlide
    val scope = rememberCoroutineScope()
    val revealMarginPx = with(androidx.compose.ui.platform.LocalDensity.current) { FOCUS_REVEAL_MARGIN.toPx() }
    BoxWithConstraints(modifier = modifier.focusGlideHost(ownGlide)) {
        val columns = columnsForWidthDp(maxWidth.value)
        // Grade de linhas fixas: toda série é 2:3 (pôster do catálogo). O mosaico redistribuía os cards
        // entre as colunas ao rolar e as desalinhava; aqui ↑/↓ também vão sempre ao card de cima/baixo.
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(horizontalGap),
            verticalArrangement = Arrangement.spacedBy(verticalGap)
        ) {
            items(items = series, key = { "series_${it.tmdbId}" }, contentType = { "series" }) { s ->
                val id = "series_${s.tmdbId}"
                SeriesGridCard(
                    series = s,
                    showCover = showCovers,
                    cardLoadingStyle = cardLoadingStyle,
                    animationsEnabled = animationsEnabled,
                    titleBelow = titleBelow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusGlideTarget(id, glide, radius = CARD_RADIUS, scale = com.ntv2.app.core.ui.BRAND_FOCUS_SCALE)
                        .focusRequester(focusRequesterFor(id))
                        .onFocusChanged { if (it.isFocused) { onCardFocused(id); scope.revealFixedGridItem(state, id, revealMarginPx) } },
                    onClick = { onSeriesClick(s) }
                )
            }
        }
        FocusGlideRing(ownGlide)
    }
}

@Composable
private fun SeriesGridCard(
    series: com.ntv2.app.feature.media.domain.SeriesSummary,
    showCover: Boolean,
    cardLoadingStyle: CardLoadingStyle,
    animationsEnabled: Boolean,
    modifier: Modifier,
    titleBelow: Boolean = false,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val cover = if (showCover) series.posterUrl?.let { com.ntv2.app.core.ui.gridCoverUrl(it) } else null
    // State (sem `by`): lido só no graphicsLayer/desenho, então a animação de foco não recompõe o card.
    val focusFraction = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(if (animationsEnabled) com.ntv2.app.core.ui.FOCUS_ANIM_MS else 0, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "series-card-focus"
    )
    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            // O foco/clique vêm ANTES da escala: assim o "bring into view" da grade usa os limites sem
            // escala e não rola a tela por causa do zoom.
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .graphicsLayer {
                val sc = 1f + (com.ntv2.app.core.ui.BRAND_FOCUS_SCALE - 1f) * focusFraction.value
                scaleX = sc; scaleY = sc
            }
            .then(if (titleBelow) Modifier else Modifier.cardFrame(true, focusFraction))
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .then(if (titleBelow) Modifier.cardFrame(false, focusFraction) else Modifier)
                    // Com capa, o fundo é pintado pela própria CoverWithLoading só até a imagem cobrir o card.
                    .then(if (cover == null) Modifier.background(com.ntv2.app.core.ui.BrandColors.SurfaceAlt) else Modifier)
            ) {
                if (cover != null) {
                    com.ntv2.app.core.ui.CoverWithLoading(
                        cover = cover,
                        contentDescription = series.title,
                        style = cardLoadingStyle,
                        animationsEnabled = animationsEnabled,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            NbrIcons.Clapperboard,
                            contentDescription = null,
                            tint = com.ntv2.app.core.ui.BrandColors.ContentDisabled,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
                // Sem capa (opção desligada ou série sem pôster), o nome vai DENTRO do card: embaixo dele
                // deixava o card mais alto e desalinhava as colunas da grade.
                if (series.posterUrl == null || !showCover) PlaceholderTitle(series.title)
                // Selo do protótipo para série.
                PosterBadge("SÉRIE", Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
        }
    }
}
