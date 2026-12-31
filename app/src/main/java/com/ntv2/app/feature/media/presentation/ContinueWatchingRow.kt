package com.ntv2.app.feature.media.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ntv2.app.core.ui.BrandShapes
import com.ntv2.app.core.ui.NbrType
import coil.compose.AsyncImage
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.focusGlow
import com.ntv2.app.core.ui.glideActive
import com.ntv2.app.core.ui.glideTarget
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.tour.TourTarget
import com.ntv2.app.core.ui.tour.tourTarget

/** Título de seção do protótipo: 18 bold no celular, 32 px → 16 sp na TV. */
@Composable
internal fun LibrarySectionTitle(text: androidx.compose.ui.text.AnnotatedString, useTvLayout: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        style = NbrType.Section.copy(fontSize = if (useTvLayout) 16.sp else 18.sp, lineHeight = if (useTvLayout) 19.sp else 22.sp),
        color = TEXT_PRIMARY,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
internal fun LibrarySectionTitle(text: String, useTvLayout: Boolean, modifier: Modifier = Modifier) =
    LibrarySectionTitle(androidx.compose.ui.text.AnnotatedString(text), useTvLayout, modifier)

/**
 * Trilha horizontal "Continuar assistindo" exibida acima da grade da biblioteca. Cada card é o
 * frame/pôster do vídeo com barra de progresso e "faltam X"; selecionar toca direto, e segurar (OK ou
 * toque longo) abre os Detalhes.
 * Medidas do protótipo: celular 240×135 dp, raio 12; TV 360×203 px → 180×101 dp, raio 10.
 */
@Composable
internal fun ContinueWatchingRow(
    items: List<MediaCardUi>,
    showCovers: Boolean,
    useTvLayout: Boolean,
    onCardClick: (MediaCardUi) -> Unit,
    modifier: Modifier = Modifier,
    /** Segurar OK / toque longo: Detalhes. */
    onCardLongClick: (MediaCardUi) -> Unit,
    /** Requester do card (por [MediaCardUi.continueKey]): ao voltar do player ou dos Detalhes o foco volta a ele. */
    focusRequesterFor: ((String) -> androidx.compose.ui.focus.FocusRequester)? = null,
    /** Card ([MediaCardUi.continueKey]) cujo vídeo está sendo localizado, e o que falhou. */
    openingKey: String? = null,
    /** Card a manter na tela: ao abrir, ele vai para o começo da trilha. */
    scrollToKey: String? = null,
    failedKey: String? = null,
    failedText: String? = null
) {
    if (items.isEmpty()) return
    val cardWidth = if (useTvLayout) 180.dp else 240.dp
    val cardHeight = if (useTvLayout) 101.dp else 135.dp
    val listState = rememberLazyListState()
    val scrollToIndex = if (scrollToKey == null) -1 else items.indexOfFirst { it.continueKey == scrollToKey }
    androidx.compose.runtime.LaunchedEffect(scrollToKey, scrollToIndex) {
        if (scrollToIndex >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.key == scrollToKey && it.offset >= 0 }) {
            listState.scrollToItem(scrollToIndex)
        }
    }
    val carousel = !useTvLayout && com.ntv2.app.core.ui.motionEnabled()
    val shownAt = remember { android.os.SystemClock.uptimeMillis() }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (useTvLayout) 4.dp else PHONE_GRID_GAP)) {
        LibrarySectionTitle("Continuar assistindo", useTvLayout)
        LazyRow(
            state = listState,
            modifier = if (useTvLayout) Modifier.bleedHorizontal(FOCUS_BLEED) else Modifier,
            // Celular: a rolagem para com um card encostado na margem (snap).
            flingBehavior = if (useTvLayout) androidx.compose.foundation.gestures.ScrollableDefaults.flingBehavior()
                else rememberSnapFlingBehavior(listState),
            // Celular: mesmo espaço da grade (grid de 8pt).
            horizontalArrangement = Arrangement.spacedBy(if (useTvLayout) 12.dp else PHONE_GRID_GAP),
            // Folga para o foco (escala + brilho) da TV não ser cortado.
            contentPadding = PaddingValues(horizontal = if (useTvLayout) FOCUS_BLEED else 0.dp, vertical = if (useTvLayout) 6.dp else 0.dp)
        ) {
            itemsIndexed(items, key = { _, it -> it.continueKey }, contentType = { _, _ -> "continue" }) { index, media ->
                ContinueCard(
                    media = media,
                    showCovers = showCovers,
                    width = cardWidth,
                    height = cardHeight,
                    useTvLayout = useTvLayout,
                    focusRequester = focusRequesterFor?.invoke(media.continueKey),
                    modifier = Modifier.carouselItem(listState, index, shownAt, carousel)
                        .tourTarget(TourTarget.ContinueCard, index == 0),
                    opening = openingKey == media.continueKey,
                    failure = if (failedKey == media.continueKey) failedText ?: "Não foi possível abrir" else null,
                    onLongClick = { onCardLongClick(media) },
                    onClick = { onCardClick(media) }
                )
            }
        }
    }
}

/**
 * OK do controle: toque curto = [onClick]; segurado = [onLongClick], só ao soltar (abrir a tela com a
 * tecla ainda apertada fazia o botão focado nela receber o fim do clique e tocar).
 */
@Composable
internal fun Modifier.okClickOrHold(onClick: () -> Unit, onLongClick: () -> Unit): Modifier {
    val downAndHeld = remember { booleanArrayOf(false, false) }
    return onPreviewKeyEvent { e ->
        if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onPreviewKeyEvent false
        if (e.type == KeyEventType.KeyDown) {
            if (e.nativeKeyEvent.repeatCount == 0) { downAndHeld[0] = true; downAndHeld[1] = false } else downAndHeld[1] = true
        } else if (e.type == KeyEventType.KeyUp && downAndHeld[0]) {
            downAndHeld[0] = false
            if (downAndHeld[1]) onLongClick() else onClick()
        }
        true
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ContinueCard(
    media: MediaCardUi,
    showCovers: Boolean,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    useTvLayout: Boolean,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    modifier: Modifier = Modifier,
    opening: Boolean = false,
    failure: String? = null,
    onLongClick: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val gliding = glideActive()
    val shape = if (useTvLayout) RoundedCornerShape(10.dp) else BrandShapes.Md
    Column(modifier = modifier.width(width), verticalArrangement = Arrangement.spacedBy(if (useTvLayout) 6.dp else 8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .glideTarget(if (useTvLayout) 10.dp else 12.dp)
                // Foco do protótipo (TV): contorno azul com brilho.
                .then(
                    Modifier.focusGlow(focused && !gliding, if (useTvLayout) 10.dp else 12.dp, BRAND_ACCENT)
                )
                .clip(shape)
                .onFocusChanged { focused = it.isFocused }
                .okClickOrHold(onClick, onLongClick)
                .combinedClickable(onClick = onClick, onLongClickLabel = "Ver detalhes", onLongClick = onLongClick)
                .background(com.ntv2.app.core.ui.BrandColors.SurfaceAlt)
        ) {
            WideCover(
                showCovers, media.thumbPath, media.backdropPath, media.logoPath, media.thumbnailPath, media.posterPath
            ) { cover ->
                AsyncImage(
                    model = cover,
                    contentDescription = media.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Botão de play ao focar; localizando o vídeo no Telegram, vira carregando.
            if (focused || opening) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(if (useTvLayout) 40.dp else 46.dp)
                        .clip(CircleShape)
                        .background(Color(0x80000000)),
                    contentAlignment = Alignment.Center
                ) {
                    if (opening) androidx.compose.material3.CircularProgressIndicator(
                        color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp)
                    )
                    else Icon(NbrIcons.PlayFilled, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
            // Barra de progresso: trilho branco 20% e progresso azul, colados no rodapé.
            if (media.progress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(if (useTvLayout) 3.dp else 4.dp)
                        .background(Color(0x33FFFFFF))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(media.progress)
                            .fillMaxSize()
                            .background(BRAND_ACCENT)
                    )
                }
            }
            if (focused && !gliding) {
                Box(Modifier.matchParentSize().border(if (useTvLayout) 1.5.dp else 2.dp, BRAND_ACCENT, shape))
            }
            // Celular: play sempre visível no canto (acima da barra de progresso).
            if (!useTvLayout) {
                CarouselPlayButton(onClick, Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 8.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(if (useTvLayout) 6.dp else 8.dp)) {
            Text(
                media.title,
                color = TEXT_PRIMARY,
                style = if (useTvLayout) NbrType.ItemTitle.copy(fontSize = 11.sp, lineHeight = 13.sp) else NbrType.BodyStrong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            (failure ?: continueSubtitle(media))?.let {
                Text(
                    it,
                    color = if (failure != null) com.ntv2.app.core.ui.BrandColors.Error else BRAND_ACCENT,
                    style = if (useTvLayout) NbrType.Caption.copy(fontSize = 10.sp, lineHeight = 12.sp) else NbrType.Caption,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Capa 16:9 de um card: oficial ([thumb], já com o título) > [backdrop] + [logo] desenhado > [frame] do
 * vídeo > [poster] (retrato, só como último recurso). [image] desenha a capa escolhida.
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.WideCover(
    showCovers: Boolean,
    thumb: String?,
    backdrop: String?,
    logo: String?,
    frame: String?,
    poster: String?,
    image: @Composable (String) -> Unit
) {
    val cover = (thumb ?: backdrop ?: frame ?: poster)?.takeIf { showCovers }
    if (cover != null) image(com.ntv2.app.core.ui.tmdbAtWidth(cover, "w500"))
    // Degradê do protótipo: transparente até a metade, 70% preto embaixo (leitura da barra).
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xB3000000)))
    )
    // Banner sem título: logo do filme no canto inferior esquerdo (máx 50% × 30% do card).
    if (showCovers && thumb == null && backdrop != null && logo != null) {
        AsyncImage(
            model = com.ntv2.app.core.ui.tmdbAtWidth(logo, "w300"),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 10.dp)
                .fillMaxWidth(0.5f)
                .fillMaxHeight(0.3f)
        )
    }
}

/**
 * Trilha horizontal de pôsteres (2:3) — "Recomendados para você", "Minha lista" etc. Selecionar abre os Detalhes.
 * [libraryStyle] = visual da Biblioteca do protótipo (título de seção, nome sob o pôster, selo).
 */
@Composable
internal fun PosterTrackRow(
    label: String,
    items: List<MediaCardUi>,
    showCovers: Boolean,
    useTvLayout: Boolean,
    onCardClick: (MediaCardUi) -> Unit,
    modifier: Modifier = Modifier,
    libraryStyle: Boolean = false,
    focusRequesterFor: ((String) -> androidx.compose.ui.focus.FocusRequester)? = null,
    onPlay: ((MediaCardUi) -> Unit)? = null
) = PosterTrackRow(androidx.compose.ui.text.AnnotatedString(label), items, showCovers, useTvLayout, onCardClick, modifier, libraryStyle, focusRequesterFor, onPlay)

/** Igual, com título formatado (ex.: "Porque você viu" + título em destaque). */
@Composable
internal fun PosterTrackRow(
    label: androidx.compose.ui.text.AnnotatedString,
    items: List<MediaCardUi>,
    showCovers: Boolean,
    useTvLayout: Boolean,
    onCardClick: (MediaCardUi) -> Unit,
    modifier: Modifier = Modifier,
    libraryStyle: Boolean = false,
    /** Requester do pôster (por mediaId): ao fechar os Detalhes o foco volta a ele, não à grade. */
    focusRequesterFor: ((String) -> androidx.compose.ui.focus.FocusRequester)? = null,
    /** Biblioteca no celular: botão de play no pôster (toca direto; o pôster abre os Detalhes). */
    onPlay: ((MediaCardUi) -> Unit)? = null
) {
    if (items.isEmpty()) return
    val listState = rememberLazyListState()
    val shownAt = remember { android.os.SystemClock.uptimeMillis() }
    // Biblioteca no celular: pôster com a largura exata de uma coluna da grade logo abaixo (mesma conta
    // de colunas e espaço), para as trilhas e a grade ficarem alinhadas. TV/Detalhes: medidas do protótipo
    // (celular 112×168 dp; TV 200×300 px → 100×150 dp).
    val phoneLibrary = libraryStyle && !useTvLayout
    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier) {
    val tablet = useTvLayout && !com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo().isTv
    val posterWidth = when {
        // Celular (toque, sem zoom de foco): capas maiores, 2,5 por tela; a meia capa convida a rolar.
        phoneLibrary -> (maxWidth - PHONE_GRID_GAP * 2) / 2.5f
        // Tablet deitado (visto de perto): pôster maior, ~6–7 por linha como na Netflix (com a escala de 1,3×).
        libraryStyle && tablet -> 123.dp
        libraryStyle && useTvLayout -> 100.dp
        useTvLayout -> 132.dp
        else -> 112.dp
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(if (libraryStyle) (if (useTvLayout) 4.dp else PHONE_GRID_GAP) else 10.dp)
    ) {
        if (libraryStyle) {
            LibrarySectionTitle(label, useTvLayout)
        } else {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = Color.White)
        }
        val carousel = phoneLibrary && com.ntv2.app.core.ui.motionEnabled()
        LazyRow(
            state = listState,
            // Respiro lateral para o zoom/aro do 1º e do último pôster, sem desalinhar da grade e do título.
            modifier = if (useTvLayout) Modifier.bleedHorizontal(FOCUS_BLEED) else Modifier,
            // Biblioteca no celular: a rolagem para com um pôster encostado na margem (snap).
            flingBehavior = if (phoneLibrary) rememberSnapFlingBehavior(listState)
                else androidx.compose.foundation.gestures.ScrollableDefaults.flingBehavior(),
            // Biblioteca no celular: mesmo espaço da grade (grid de 8pt). Detalhes e TV seguem com 12.
            horizontalArrangement = Arrangement.spacedBy(if (libraryStyle && tablet) 8.dp else if (libraryStyle && !useTvLayout) PHONE_GRID_GAP else 12.dp),
            contentPadding = PaddingValues(horizontal = if (useTvLayout) FOCUS_BLEED else 0.dp, vertical = if (libraryStyle && !useTvLayout) 0.dp else 6.dp)
        ) {
            itemsIndexed(items, key = { _, it -> it.mediaId }, contentType = { _, _ -> "continue" }) { index, media ->
                if (libraryStyle) {
                    Column(
                        modifier = Modifier.width(posterWidth).carouselItem(listState, index, shownAt, carousel),
                        verticalArrangement = Arrangement.spacedBy(if (useTvLayout) 6.dp else 8.dp)
                    ) {
                        Box {
                            PosterCard(
                                media = media,
                                showCovers = showCovers,
                                width = posterWidth,
                                showBadge = true,
                                radius = if (useTvLayout) 10.dp else 12.dp,
                                modifier = focusRequesterFor?.let { Modifier.focusRequester(it(media.mediaId)) } ?: Modifier,
                                onClick = { onCardClick(media) }
                            )
                            if (phoneLibrary && onPlay != null) {
                                CarouselPlayButton({ onPlay(media) }, Modifier.align(Alignment.BottomEnd).padding(end = 2.dp, bottom = 2.dp))
                            }
                        }
                    }
                } else {
                    PosterCard(
                        media = media,
                        showCovers = showCovers,
                        width = posterWidth,
                        onClick = { onCardClick(media) }
                    )
                }
            }
        }
    }
    }
}

/** Pôster 2:3 do protótipo: raio 12, contorno sutil; [showBadge] põe o selo (FHD/SÉRIE) embaixo à esquerda. */
@Composable
internal fun PosterCard(
    media: MediaCardUi,
    showCovers: Boolean,
    width: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    showBadge: Boolean = false,
    radius: androidx.compose.ui.unit.Dp = 12.dp,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(radius)
    val cover = (media.posterPath ?: media.thumbnailPath)?.let { com.ntv2.app.core.ui.gridCoverUrl(it) }
    // Mesma transição dos cards da grade "Todos os títulos": zoom e aro com fade, na frente dos vizinhos.
    val focus = rememberFocusFraction(focused, com.ntv2.app.core.ui.LocalAnimationsEnabled.current)
    Box(
        modifier = modifier
            .width(width)
            .height(width * 3 / 2)
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .focusZoom(focus)
            .clip(shape)
            .background(com.ntv2.app.core.ui.BrandColors.SurfaceAlt)
            .focusRing(focus, radius, com.ntv2.app.core.ui.BrandColors.BorderSubtle)
    ) {
        if (showCovers && cover != null) {
            AsyncImage(
                model = cover,
                contentDescription = media.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Sem capa o nome vai dentro do pôster (não há mais nome embaixo); com selo, no topo.
            Text(
                media.title,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(if (showBadge) Alignment.TopStart else Alignment.BottomStart).padding(8.dp)
            )
        }
        if (showBadge) {
            val badge = if (media.mediaId.startsWith("series_")) "SÉRIE"
                else com.ntv2.app.core.player.VideoResolution.label(height = media.videoHeight)
            if (badge != null) {
                PosterBadge(badge, Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
        }
    }
}

/** Selo do protótipo sobre a capa: fundo preto 67%, raio 6, texto 10 bold. */
@Composable
internal fun PosterBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = TEXT_PRIMARY,
        style = NbrType.Tab.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
        maxLines = 1,
        modifier = modifier
            .clip(BrandShapes.Xs)
            .background(Color(0xAA000000))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/** Texto principal do protótipo (#F5F5F7). */
internal val TEXT_PRIMARY = com.ntv2.app.core.ui.BrandColors.TextPrimary

/**
 * Botão de play das fileiras no celular: círculo de 36 dp (vidro escuro + borda clara) num alvo de toque de
 * 44 dp. Toca direto, sem passar pelos Detalhes.
 */
@Composable
internal fun CarouselPlayButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0x99090B0F))
                .border(1.dp, Color(0x4DFFFFFF), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(NbrIcons.PlayFilled, contentDescription = "Assistir", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * Efeito de carrossel de cada item da fileira (celular), tudo na fase de desenho (sem recompor por quadro):
 * - entrada escalonada: sobe 8 dp e aparece (300 ms, 60 ms entre itens) só na 1ª exibição da fileira;
 * - "focus carousel": o item cortado na borda da tela encolhe até 0,94 e esmaece até 0,7 conforme sai;
 * - toque: afunda para 0,97 enquanto o dedo está em cima.
 */
@Composable
internal fun Modifier.carouselItem(
    listState: androidx.compose.foundation.lazy.LazyListState,
    index: Int,
    rowShownAt: Long,
    enabled: Boolean
): Modifier {
    if (!enabled) return this
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Itens que aparecem depois da entrada (rolando a fileira) já nascem prontos.
    val late = android.os.SystemClock.uptimeMillis() - rowShownAt > 800
    val appear = remember { androidx.compose.animation.core.Animatable(if (late) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (appear.value < 1f) {
            kotlinx.coroutines.delay((index.coerceAtMost(6) * com.ntv2.app.core.ui.Motion.Stagger).toLong())
            appear.animateTo(1f, androidx.compose.animation.core.tween(com.ntv2.app.core.ui.Motion.In, easing = com.ntv2.app.core.ui.Motion.EaseOut))
        }
    }
    var pressed by remember { mutableStateOf(false) }
    val press by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.97f else 1f,
        androidx.compose.animation.core.tween(com.ntv2.app.core.ui.Motion.Fast, easing = com.ntv2.app.core.ui.Motion.EaseOut),
        label = "carouselPress"
    )
    val rise = with(density) { 8.dp.toPx() }
    return this
        // Só observa o dedo (não consome): o clique do card continua funcionando.
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pressed = true
                waitForUpOrCancellation()
                pressed = false
            }
        }
        .graphicsLayer {
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == index }
            val visible = if (item == null || item.size == 0) 1f else {
                val start = maxOf(item.offset, info.viewportStartOffset)
                val end = minOf(item.offset + item.size, info.viewportEndOffset)
                ((end - start).toFloat() / item.size).coerceIn(0f, 1f)
            }
            val edge = 0.94f + 0.06f * visible
            val s = edge * press
            scaleX = s
            scaleY = s
            alpha = appear.value * (0.7f + 0.3f * visible)
            translationY = (1f - appear.value) * rise
        }
}

/** "T1 · E3 · faltam 22min" (o que existir). */
internal fun continueSubtitle(media: MediaCardUi): String? =
    listOfNotNull(media.episodeLabel, remainingLabel(media)).joinToString(" · ").ifEmpty { null }

/** "faltam X" a partir da fração assistida e da duração; null se não dá para estimar. */
private fun remainingLabel(media: MediaCardUi): String? {
    if (media.durationSeconds <= 0 || media.progress <= 0f) return null
    val remainingSeconds = (media.durationSeconds * (1f - media.progress)).toInt()
    if (remainingSeconds <= 0) return null
    return "faltam ${durationLabel(remainingSeconds)}"
}

/** Folga lateral das fileiras para o zoom de foco (1,07×) e o aro não serem cortados nas pontas. */
internal val FOCUS_BLEED = 10.dp

/** Mede [bleed] mais largo de cada lado e desloca para fora: o conteúdo continua alinhado ao pai. */
internal fun Modifier.bleedHorizontal(bleed: androidx.compose.ui.unit.Dp): Modifier = this.layout { measurable, constraints ->
    val extra = bleed.roundToPx() * 2
    val c = if (constraints.hasBoundedWidth)
        constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra) else constraints
    val p = measurable.measure(c)
    val w = (p.width - extra).coerceAtLeast(0)
    layout(w, p.height) { p.place(-extra / 2, 0) }
}
