package com.ntv2.app.feature.media.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import com.ntv2.app.core.ui.glideActive
import com.ntv2.app.core.ui.glideTarget
import com.ntv2.app.core.ui.tmdbAtWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.BrandShapes
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.feature.media.domain.MovieDetails
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import com.ntv2.app.feature.media.presentation.state.SearchFilter
import com.ntv2.app.feature.media.presentation.state.SearchFilterKind
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.tour.TourTarget
import com.ntv2.app.core.ui.tour.tourTarget

/** Quanto das recomendações aparece no rodapé da TV antes de rolar: o título e o topo das capas. */
internal val RECOMMENDATIONS_PEEK = 170.dp

internal fun recommendationsHeading(seedTitle: String) = buildAnnotatedString {
    append("Porque você viu ")
    withStyle(SpanStyle(color = BRAND_ACCENT)) { append(seedTitle) }
}

/** "Porque você viu <título>": trilha de pôsteres recomendados dentro dos Detalhes. */
@Composable
internal fun RecommendationsRow(
    seedTitle: String,
    items: List<MediaCardUi>,
    showCovers: Boolean,
    onClick: (MediaCardUi) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(recommendationsHeading(seedTitle), color = MovieDetailTextPrimary, style = NbrType.Section)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items.forEach { rec ->
                RecommendationPoster(media = rec, showCovers = showCovers, onClick = { onClick(rec) })
            }
        }
    }
}

@Composable
private fun RecommendationPoster(media: MediaCardUi, showCovers: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val gliding = glideActive()
    val cover = if (showCovers) (media.posterPath ?: media.thumbnailPath)?.let { com.ntv2.app.core.ui.gridCoverUrl(it) } else null
    Box(
        modifier = Modifier
            .width(104.dp)
            .aspectRatio(2f / 3f)
            .glideTarget(12.dp)
            .clip(BrandShapes.Md)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .background(BrandColors.SurfaceAlt)
            .then(if (focused && !gliding) Modifier.border(3.dp, BRAND_ACCENT, BrandShapes.Md) else Modifier)
    ) {
        if (cover != null) {
            AsyncImage(model = cover, contentDescription = media.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                media.title,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
            )
        }
    }
}

/**
 * Título do filme: quando o índice/legenda traz o logo (PNG transparente do TMDB), mostra a arte; sem
 * logo — ou se a imagem falhar — cai no título em texto (NbrType.Hero; na TV, 80 px / 2 = 40 sp).
 * A altura é fixa em dp porque os logos variam muito de proporção: travar a altura mantém todos com o
 * mesmo peso visual, e o espaço já fica reservado enquanto a imagem carrega.
 */
@Composable
internal fun DetailTitle(title: String, logo: String?, tv: Boolean) {
    // Prévia do trailer visível: o logo encolhe a partir da base (o topo desce suavemente) para sair
    // de cima do vídeo, sem mudar o layout nem cobrir a linha de baixo. Volta quando a prévia some.
    val trailerShowing = LocalTrailerShowing.current
    val shrink by androidx.compose.animation.core.animateFloatAsState(
        if (trailerShowing) 0.72f else 1f, androidx.compose.animation.core.tween(700), label = "logoShrink"
    )
    val url = logo?.takeIf { it.isNotBlank() }?.let { tmdbAtWidth(it, "w500") }
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed) {
        val style = if (tv) NbrType.Hero.copy(fontSize = 40.sp, lineHeight = 48.sp) else NbrType.Hero
        Text(title, color = MovieDetailTextPrimary, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
        return
    }
    AsyncImage(
        model = url,
        contentDescription = title,
        contentScale = ContentScale.Fit,
        alignment = Alignment.CenterStart,
        onState = { if (it is coil.compose.AsyncImagePainter.State.Error) failed = true },
        modifier = Modifier.height(if (tv) 76.dp else 64.dp).widthIn(max = 320.dp)
            .graphicsLayer {
                scaleX = shrink; scaleY = shrink
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)
            }
    )
}

/** A prévia do trailer está visível atrás dos detalhes (o logo se afasta dela). */
internal val LocalTrailerShowing = androidx.compose.runtime.compositionLocalOf { false }

/**
 * Sinopse (NbrType.Paragraph) com "OK para ler tudo" em accent embaixo, como no protótipo. Toque ou OK
 * expande/recolhe o texto completo; na TV o bloco é focável pelo D-pad.
 */
@Composable
internal fun SynopsisText(text: String, tv: Boolean = true) {
    var expanded by remember(text) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    // Só oferece "ler tudo" quando o texto realmente não cabe nas linhas recolhidas.
    var overflows by remember(text) { mutableStateOf(false) }
    val expandable = overflows || expanded
    val ring = focused && !glideActive() && expandable
    Column(
        modifier = Modifier
            .glideTarget(10.dp)
            .clip(BrandShapes.Sm)
            .onFocusChanged { focused = it.isFocused }
            .then(if (expandable) Modifier.clickable { expanded = !expanded } else Modifier)
            .then(if (ring) Modifier.border(2.dp, BrandColors.Accent, BrandShapes.Sm) else Modifier)
            .then(if (tv) Modifier.padding(horizontal = 6.dp, vertical = 4.dp) else Modifier),
        verticalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 18.dp)
    ) {
        Text(
            text,
            color = BrandColors.TextSecondary,
            style = if (tv) NbrType.Paragraph.copy(lineHeight = 21.sp) else NbrType.Paragraph.copy(lineHeight = 21.sp),
            maxLines = if (expanded) Int.MAX_VALUE else if (tv) 3 else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow }
        )
        if (expandable) {
            Text(
                if (expanded) "OK para recolher" else "OK para ler tudo",
                color = BrandColors.Accent,
                style = NbrType.Caption.copy(fontWeight = FontWeight.SemiBold, fontSize = if (tv) 11.sp else 12.sp)
            )
        }
    }
}

@Composable
internal fun DetailsActionRow(
    media: MediaCardUi,
    showPlaybackWarning: Boolean,
    playFocus: FocusRequester,
    onPlay: () -> Unit,
    playLoading: Boolean = false,
    playFailed: Boolean = false,
    onRestart: () -> Unit = {},
    tv: Boolean = true,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onReportClick: () -> Unit = {},
    playFailedText: String? = null,
    /** Trailer em tela cheia; nulo = título sem trailer (o botão não aparece). */
    onTrailerClick: (() -> Unit)? = null
) {
    val playLabel = when {
        playLoading -> "Abrindo…"
        playFailed -> playFailedText ?: "Falhou — tentar de novo"
        showPlaybackWarning -> "Tentar assistir"
        media.progress > 0f -> continueLabel(media)
        else -> "Assistir"
    }
    // Vídeo parado no meio: "Recomeçar" zera o progresso e toca do início (útil também quando
    // o download a partir do ponto salvo não anda).
    val showRestart = media.progress > 0f && !playLoading
    val favoriteDescription = if (isFavorite) "Remover da minha lista" else "Adicionar à minha lista"
    val favoriteIcon = if (isFavorite) NbrIcons.HeartFilled else NbrIcons.Heart
    val favoriteTint = if (isFavorite) BrandColors.Rose else MovieDetailTextPrimary

    if (tv) {
        // TV (protótipo 09): pílulas com ícone e rótulo, 36 dp de altura e 10 dp entre elas.
        Row(
            modifier = Modifier.focusGroup().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MovieDetailPlayButton(
                label = playLabel,
                tv = true,
                onClick = onPlay,
                modifier = Modifier.widthIn(min = 160.dp).focusRequester(playFocus),
                loading = playLoading,
                failed = playFailed && !playLoading
            )
            // Secundários só com ícone (o rótulo aparece no foco): a fileira cabe ao lado do elenco.
            if (showRestart) MovieDetailExpandingButton(NbrIcons.RotateCcw, "Recomeçar", onRestart)
            if (onTrailerClick != null) MovieDetailExpandingButton(NbrIcons.Clapperboard, "Trailer", onTrailerClick)
            MovieDetailExpandingButton(favoriteIcon, favoriteDescription, onToggleFavorite, Modifier.tourTarget(TourTarget.DetailFavorite), tint = favoriteTint)
            MovieDetailExpandingButton(NbrIcons.Flag, "Reportar", onReportClick, Modifier.tourTarget(TourTarget.DetailReport))
        }
        return
    }

    // Celular (protótipos 14/15/20): Assistir em pílula ocupando o resto da linha e botões redondos
    // de 48 dp ao lado; no "Continuar", a barra de progresso fica sob o botão.
    Row(
        modifier = Modifier.focusGroup().fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MovieDetailPlayButton(
                label = playLabel,
                tv = false,
                onClick = onPlay,
                modifier = Modifier.fillMaxWidth().focusRequester(playFocus),
                loading = playLoading,
                failed = playFailed && !playLoading
            )
            if (media.progress > 0f && !playFailed) {
                MovieDetailProgress(media.progress, Modifier.fillMaxWidth())
            }
        }
        val roundTop = Modifier.padding(top = 2.dp)
        if (showRestart) MovieDetailRoundButton(NbrIcons.RotateCcw, "Recomeçar", onRestart, roundTop)
        if (onTrailerClick != null) MovieDetailRoundButton(NbrIcons.Clapperboard, "Ver trailer", onTrailerClick, roundTop)
        MovieDetailRoundButton(
            favoriteIcon, favoriteDescription, onToggleFavorite, roundTop.tourTarget(TourTarget.DetailFavorite),
            tint = favoriteTint,
            fill = if (isFavorite) BrandColors.Rose.copy(alpha = 0x22 / 255f) else Color(0x1AFFFFFF)
        )
        MovieDetailRoundButton(NbrIcons.Flag, "Reportar problema", onReportClick, roundTop.tourTarget(TourTarget.DetailReport))
    }
}

/** "Continuar • 1h27" — o tempo já assistido, como no protótipo. */
private fun continueLabel(media: MediaCardUi): String {
    if (media.durationSeconds <= 0) return "Continuar"
    val watched = (media.durationSeconds * media.progress).toInt()
    // Menos de 1 minuto assistido: sem o tempo (antes aparecia "Continuar • 0min").
    if (watched < 60) return "Continuar"
    return "Continuar • ${durationLabel(watched)}"
}

/**
 * Linha "nota · ano · gêneros · duração" do protótipo (13 sp, texto secundário). Ano e gêneros são
 * clicáveis: listam as mídias do canal com esse ano/gênero.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun DetailMetaLine(
    details: MovieDetails?,
    durationSecs: Int,
    tv: Boolean,
    onFilterClick: (SearchFilter) -> Unit
) {
    val style = NbrType.Secondary
    val genres = details?.genres?.split(',', ';', '/', '•')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    val parts = mutableListOf<@Composable () -> Unit>()
    details?.rating?.let { rating ->
        parts += {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(NbrIcons.StarFilled, contentDescription = null, tint = BRAND_ACCENT, modifier = Modifier.size(13.dp))
                Text("%.1f".format(rating), color = BRAND_ACCENT, style = style.copy(fontWeight = FontWeight.SemiBold))
            }
        }
    }
    details?.imdbRating?.let { imdb ->
        parts += { RatingBadge("IMDb", "%.1f".format(imdb), Color(0xFFF5C518), Color.Black, style) }
    }
    details?.rtScore?.let { rt ->
        // Tomatômetro: vermelho (fresh, >= 60%) ou verde (rotten), como no site.
        parts += { RatingBadge("RT", "$rt%", if (rt >= 60) Color(0xFFFA320A) else Color(0xFF0AC855), Color.White, style) }
    }
    if (durationSecs > 0) parts += { MetaText(durationLabel(durationSecs), style) }
    // Selo ClassInd + pílulas de ano/gênero, no mesmo formato dos detalhes de série.
    val pillStyle = if (tv) NbrType.Caption else NbrType.Secondary
    val pills = buildList {
        details?.year?.let { y -> add(y.toString() to SearchFilter(SearchFilterKind.YEAR, y.toString())) }
        genres.forEach { g -> add(genrePt(g) to SearchFilter(SearchFilterKind.GENRE, g)) }
    }
    val hasBadge = com.ntv2.app.core.ui.classIndStyle(details?.ageRating) != null
    if (parts.isEmpty() && pills.isEmpty() && !hasBadge) return
    // Linha 1: classificação, notas e duração (sempre à vista). Linha 2: pílulas de ano/gênero, quebrando linha.
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hasBadge || parts.isNotEmpty()) Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            com.ntv2.app.core.ui.ClassIndBadge(details?.ageRating, tv = tv)
            parts.forEach { it() }
        }
        if (pills.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            pills.forEach { (label, filter) -> MetaLink(label, pillStyle, tv) { onFilterClick(filter) } }
        }
    }
}

/** Classificação que não vira selo ClassInd (valor fora do padrão): continua como chip de texto. */
private fun ageChip(details: MovieDetails?): String? =
    details?.ageRating?.takeIf { it.isNotBlank() && com.ntv2.app.core.ui.classIndStyle(it) == null }

internal fun hasChips(details: MovieDetails?, partCount: Int): Boolean =
    ageChip(details) != null || !details?.quality.isNullOrBlank() || !details?.audio.isNullOrBlank() || partCount >= 2

/** Chips em pílula: classificação, qualidade (SD/HD/FHD/4K), áudio (Dublado/Legendado) e quantidade de partes. */
@Composable
internal fun DetailChips(details: MovieDetails?, partCount: Int, tv: Boolean) {
    ageChip(details)?.let { MovieDetailChip(it.trim().replace(RX_COMMA_SEP, " • "), tv) }
    // Mesmo selo da grade (SD/HD/FHD/4K); só cai no texto do canal quando ele não diz a resolução.
    details?.quality?.takeIf { it.isNotBlank() }?.let { q ->
        val badge = com.ntv2.app.core.player.VideoResolution.label(
            height = com.ntv2.app.feature.media.domain.QualityText.heightOf(q)
        )
        MovieDetailChip(badge ?: q.trim().replace(RX_COMMA_SEP, " • "), tv)
    }
    details?.audio?.takeIf { it.isNotBlank() }?.let { MovieDetailChip(it.trim(), tv) }
    // Filme dividido em partes no Telegram (>= 2): chip com a quantidade.
    if (partCount >= 2) MovieDetailChip("$partCount partes", tv)
}

@Composable
private fun MetaText(text: String, style: TextStyle) {
    Text(text, color = BrandColors.TextSecondary, style = style, modifier = Modifier.padding(horizontal = 2.dp))
}

/** Chip com borda; com [onClick] é focável (D-pad) e clicável (toque). Usado também nos detalhes da série. */
@Composable
internal fun MetaChip(text: String, onClick: (() -> Unit)? = null) {
    var focused by remember { mutableStateOf(false) }
    val gliding = glideActive()
    val ring = focused && !gliding
    Text(
        text,
        color = if (focused) Color.White else BrandColors.TextSecondary,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .then(if (onClick != null) Modifier.glideTarget(4.dp) else Modifier)
            .clip(RoundedCornerShape(4.dp))
            .then(if (onClick != null) Modifier.onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick) else Modifier)
            .border(if (ring) 2.dp else 1.dp, if (ring) Color.White else Color(0xFF33343A), RoundedCornerShape(4.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    )
}

/** Linha "Na sua lista" com check, exibida sob as ações quando favoritado. */
@Composable
internal fun InListLabel() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(NbrIcons.Check, contentDescription = null, tint = BRAND_ACCENT, modifier = Modifier.size(15.dp))
        Text("Na sua lista", color = BRAND_ACCENT, style = NbrType.Caption.copy(fontWeight = FontWeight.SemiBold))
    }
}

// Regex compilados uma vez (criar a cada chamada custava CPU no Fire TV, em caminhos por item/página).
private val RX_COMMA_SEP = Regex("\\s*,\\s*")

/** Selo de nota externa: etiqueta colorida ("IMDb"/"RT") + valor. */
@Composable
private fun RatingBadge(label: String, value: String, bg: Color, fg: Color, style: androidx.compose.ui.text.TextStyle) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            color = fg,
            style = style.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
            modifier = Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                .background(bg)
                .padding(horizontal = 4.dp, vertical = 1.dp)
        )
        Text(value, color = BrandColors.TextPrimary, style = style.copy(fontWeight = FontWeight.SemiBold))
    }
}
