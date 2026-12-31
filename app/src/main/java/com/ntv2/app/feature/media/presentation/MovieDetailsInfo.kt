package com.ntv2.app.feature.media.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.ntv2.app.core.ui.glideActive
import com.ntv2.app.core.ui.glideTarget
import com.ntv2.app.core.ui.tmdbAtWidth
import com.ntv2.app.core.ui.imageTiming
import com.ntv2.app.core.ui.fadeInUpStaggered
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.BrandShapes
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.feature.media.domain.MovieDetails
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import com.ntv2.app.feature.media.presentation.state.SearchFilter
import com.ntv2.app.feature.media.presentation.state.SearchFilterKind

@Composable
internal fun DetailsInfo(
    media: MediaCardUi,
    details: MovieDetails?,
    showCastPhotos: Boolean,
    lowRamPlaybackWarnings: Boolean,
    animationsEnabled: Boolean,
    playFocus: FocusRequester,
    onPlay: () -> Unit,
    onDismiss: () -> Unit,
    actionsFirst: Boolean,
    modifier: Modifier = Modifier,
    playLoading: Boolean = false,
    playFailed: Boolean = false,
    playFailedText: String? = null,
    onRestart: () -> Unit = {},
    tv: Boolean = true,
    /** Celular: título e linha de metadados já estão sobre a capa; aqui ficam só os chips. */
    headerInHero: Boolean = false,
    showCast: Boolean = true,
    onReportClick: () -> Unit = {},
    onTrailerClick: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    recommendations: List<MediaCardUi> = emptyList(),
    onRecommendationClick: (MediaCardUi) -> Unit = {},
    showInlineRecommendations: Boolean = true,
    showCovers: Boolean = true,
    onFilterClick: (SearchFilter) -> Unit = {}
) {
    val title = details?.title ?: media.title
    val showPlaybackWarning = lowRamPlaybackWarnings && media.needsLowRamPlaybackWarning()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 18.dp)) {
        if (tv) {
            // "‹ Voltar" no topo da coluna (protótipo 09); ↓ vai direto para o Assistir.
            MovieDetailBackLink(onDismiss, Modifier.focusProperties { down = playFocus })
        }
        if (!headerInHero) {
            DetailHeader(media, details, tv, onFilterClick)
        } else if (hasChips(details, media.partCount)) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) { DetailChips(details, media.partCount, tv = false) }
        }
        if (showPlaybackWarning) {
            Text(
                text = "Este aparelho pode tocar apenas o som em vídeos 1080p. Prefira versão 720p quando disponível.",
                color = BrandColors.Warning,
                style = NbrType.Caption,
                modifier = Modifier
                    .clip(BrandShapes.Md)
                    .background(BrandColors.Warning.copy(alpha = 0.10f))
                    .border(1.dp, BrandColors.Warning.copy(alpha = 0.4f), BrandShapes.Md)
                    .padding(12.dp)
            )
        }
        val actions: @Composable () -> Unit = {
            DetailsActionRow(
                media, showPlaybackWarning, playFocus, onPlay, playLoading, playFailed, onRestart,
                tv = tv,
                playFailedText = playFailedText,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                onReportClick = onReportClick,
                onTrailerClick = onTrailerClick
            )
            if (isFavorite) InListLabel()
        }
        if (actionsFirst) actions()
        details?.synopsis?.takeIf { it.isNotBlank() }?.let { SynopsisText(it, tv) }
        details?.director?.takeIf { it.isNotBlank() }?.let { dir ->
            // Cada diretor vira chip: OK/toque lista as obras dele (filtro por diretor).
            val names = dir.split(',', '&', ';').map { it.trim() }.filter { it.isNotEmpty() }
            Row(
                modifier = Modifier.focusGroup().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Direção", color = BrandColors.TextMuted, style = if (tv) NbrType.Caption else NbrType.Secondary)
                names.forEach { n ->
                    MovieDetailChip(n, tv = tv) { onFilterClick(SearchFilter(SearchFilterKind.DIRECTOR, n)) }
                }
            }
        }

        val cast = details?.cast.orEmpty().photosFirst()
        if (showCast && cast.isNotEmpty()) {
            Text("Elenco", color = MovieDetailTextPrimary, style = NbrType.Section.copy(fontSize = 18.sp))
            if (showCastPhotos) {
                Row(
                    // focusGroup mantém o D-pad dentro da fileira (←/→ andam entre os atores).
                    modifier = Modifier.focusGroup().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    // Entrada nº 11 (stagger): os rostos sobem em sequência, um pouco depois do
                    // anterior, em vez de a fileira inteira piscar junto.
                    var castVisible by remember(cast) { mutableStateOf(false) }
                    LaunchedEffect(cast) { castVisible = true }
                    cast.forEachIndexed { index, c ->
                        var actorFocused by remember { mutableStateOf(false) }
                        val gliding = glideActive()
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            // Protótipo: coluna de 64 dp, foto redonda de 56 e nome embaixo (6 dp).
                            modifier = Modifier.width(64.dp)
                                .fadeInUpStaggered(castVisible, index, animationsEnabled)
                                .glideTarget(8.dp)
                                .clip(BrandShapes.Sm)
                                .onFocusChanged { actorFocused = it.isFocused }
                                .clickable { onFilterClick(SearchFilter(SearchFilterKind.ACTOR, c.name)) }
                                .then(if (actorFocused && !gliding) Modifier.border(3.dp, BrandColors.Accent, BrandShapes.Sm) else Modifier),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CastPhoto(c.name, c.photoUrl, index, 56.dp)
                            Text(
                                c.name,
                                color = if (actorFocused) Color.White else BrandColors.TextSecondary,
                                style = NbrType.Caption.copy(fontSize = 11.sp),
                                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    cast.forEach { c ->
                        MovieDetailChip(c.name, tv = tv) { onFilterClick(SearchFilter(SearchFilterKind.ACTOR, c.name)) }
                    }
                }
            }
        }

        if (!actionsFirst) actions()

        // Tela 20: aviso de falha sob o conteúdo, além do botão vermelho.
        if (playFailed && !playLoading) {
            MovieDetailFailureNotice(PLAY_FAILED_NOTICE, Modifier.fillMaxWidth())
        }

        if (showInlineRecommendations && recommendations.isNotEmpty()) {
            RecommendationsRow(
                seedTitle = title,
                items = recommendations,
                showCovers = showCovers,
                onClick = onRecommendationClick
            )
        }
    }
}

/** Elenco com foto primeiro (os sem foto vão para o fim, com a inicial). */
internal fun List<com.ntv2.app.core.telegram.media.CastMemberMeta>.photosFirst() =
    sortedBy { if (it.photoUrl.isNullOrBlank()) 1 else 0 }

/**
 * Foto redonda do ator. Enquanto carrega o espaço fica vazio (sem círculo) e a foto surge com fade e
 * leve zoom quando chega; sem foto ou se falhar, a inicial sobre a cor do nome.
 */
@Composable
private fun CastPhoto(name: String, photoUrl: String?, index: Int, size: androidx.compose.ui.unit.Dp) {
    var failed by remember(photoUrl) { mutableStateOf(false) }
    if (photoUrl != null && !failed) {
        val castTiming = imageTiming("elenco#$index", photoUrl)
        var loaded by remember(photoUrl) { mutableStateOf(false) }
        val shown by androidx.compose.animation.core.animateFloatAsState(
            if (loaded) 1f else 0f, androidx.compose.animation.core.tween(280), label = "castPhoto"
        )
        AsyncImage(
            model = tmdbAtWidth(photoUrl, "w185"), contentDescription = name, contentScale = ContentScale.Crop,
            onState = {
                castTiming(it)
                when (it) {
                    is coil.compose.AsyncImagePainter.State.Success -> loaded = true
                    is coil.compose.AsyncImagePainter.State.Error -> failed = true
                    else -> Unit
                }
            },
            modifier = Modifier.size(size)
                .graphicsLayer { alpha = shown; val sc = 0.85f + 0.15f * shown; scaleX = sc; scaleY = sc }
                .clip(CircleShape)
        )
    } else {
        Box(
            modifier = Modifier.size(size).clip(CircleShape).background(colorForTitle(name)),
            contentAlignment = Alignment.Center
        ) { Text(initialFor(name), color = Color.White, style = NbrType.ItemTitle) }
    }
}

/** TV (protótipo 09): "Elenco" e a lista vertical de atores (foto de 40 dp + nome) à direita. */
@Composable
internal fun MovieDetailCastColumn(
    cast: List<com.ntv2.app.core.telegram.media.CastMemberMeta>,
    showPhotos: Boolean,
    animationsEnabled: Boolean,
    onFilterClick: (SearchFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Elenco", color = MovieDetailTextPrimary, style = NbrType.Section.copy(fontSize = 16.sp))
        var castVisible by remember(cast) { mutableStateOf(false) }
        LaunchedEffect(cast) { castVisible = true }
        val castScroll = rememberScrollState()
        val endSpace = 20.dp
        Column(
            modifier = Modifier
                .focusGroup()
                // Pista de que o elenco continua: a base da lista some em degradê enquanto há mais abaixo.
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    if (castScroll.maxValue - castScroll.value > endSpace.toPx()) {
                        val fade = 56.dp.toPx().coerceAtMost(size.height / 2f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Black, 1f to Color.Transparent,
                                startY = size.height - fade, endY = size.height
                            ),
                            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - fade),
                            size = androidx.compose.ui.geometry.Size(size.width, fade),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                        )
                    }
                }
                .verticalScroll(castScroll)
                // Maior que a folga do ScrollOnlyIfHidden (16 dp): sem espaço para ela no último ator, a
                // rolagem que sobra passava para a tela e descia até as recomendações.
                .padding(bottom = endSpace),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            cast.forEachIndexed { index, c ->
                var focused by remember { mutableStateOf(false) }
                val ring = focused && !glideActive()
                Row(
                    modifier = Modifier
                        .fadeInUpStaggered(castVisible, index, animationsEnabled)
                        .glideTarget(8.dp)
                        .clip(BrandShapes.Sm)
                        .onFocusChanged { focused = it.isFocused }
                        .clickable { onFilterClick(SearchFilter(SearchFilterKind.ACTOR, c.name)) }
                        .then(if (ring) Modifier.border(3.dp, BrandColors.Accent, BrandShapes.Sm) else Modifier)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showPhotos) CastPhoto(c.name, c.photoUrl, index, 40.dp)
                    Text(
                        c.name,
                        color = if (focused) Color.White else BrandColors.TextSecondary,
                        style = NbrType.Secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Rolagem por foco mínima: só rola se o item focado não estiver inteiro na área visível. A área do item
 * é ampliada por [marginPx] (afastamento + traço do anel de foco, que é desenhado FORA do item), para o
 * anel nunca ser cortado na borda da tela.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class ScrollOnlyIfHidden(private val marginPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val start = offset - marginPx
        val end = offset + size + marginPx
        return when {
            start >= 0f && end <= containerSize -> 0f // já visível (com folga do anel)
            end - start > containerSize -> start // maior que a tela: alinha o topo
            start < 0f -> start // acima: sobe o necessário
            else -> end - containerSize // abaixo: desce o necessário
        }
    }
}
