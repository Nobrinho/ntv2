package com.ntv2.app.feature.media.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.BrandShapes
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.tmdbAtWidth
import com.ntv2.app.feature.media.presentation.state.LibraryTab
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Até 5 itens do destaque: recomendações com arte; sem elas, "Novo no acervo". Respeita o filtro. */
internal fun heroItems(recommendations: List<MediaCardUi>, newRow: List<MediaCardUi>, tab: LibraryTab): List<MediaCardUi> {
    fun fits(c: MediaCardUi) = when (tab) {
        LibraryTab.MOVIES -> !c.isSeries
        LibraryTab.SERIES -> c.isSeries
        LibraryTab.ALL -> true
    }
    fun art(c: MediaCardUi) = c.backdropPath != null || c.posterPath != null
    val recs = recommendations.filter { fits(it) && art(it) }
    return (recs.ifEmpty { newRow.filter { fits(it) && art(it) } }).take(5)
}

/** "2024 · Ação · 2h 10min · 14": só o que existir. */
private fun heroMeta(m: MediaCardUi): String = listOfNotNull(
    m.year?.toString(),
    m.genres.firstOrNull(),
    m.durationSeconds.takeIf { it > 0 }?.let { durationLabel(it) },
    m.ageRating
).joinToString(" · ")

private const val TV_HERO_CACHE = 3

/**
 * Destaque da TV/tablet deitado (240 dp). O backdrop e os dois degradês são desenhados UMA vez num bitmap
 * opaco do tamanho do destaque, fora da Main: por quadro sobra 1 desenho opaco em vez de 3 camadas com
 * mistura (a GPU do Fire TV é o gargalo, ver PLANO-FLUIDEZ-FIRETV.md).
 *
 * D-pad ([touch] = false): um único item focável. OK = Assistir; segurar OK = Detalhes; ◀ ▶ trocam o item
 * (◀ no 1º devolve o foco ao menu lateral). Sem troca automática na TV.
 * Toque ([touch] = true, tablet deitado): botões Assistir/Detalhes, setas e arrastar; troca automática a
 * cada 6 s, pausada por 10 s após um toque.
 */
@Composable
internal fun HomeHeroTv(
    items: List<MediaCardUi>,
    touch: Boolean,
    showCovers: Boolean,
    animationsEnabled: Boolean,
    focusRequester: FocusRequester,
    onFocused: (Boolean) -> Unit,
    onPlay: (MediaCardUi) -> Unit,
    onDetails: (MediaCardUi) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    var index by rememberSaveable { mutableIntStateOf(0) }
    if (index >= items.size) index = 0
    val item = items[index]
    val context = LocalContext.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    val cache = remember { HeroBitmapCache(TV_HERO_CACHE) }
    val bitmap by produceState<Bitmap?>(cache.get(item.mediaId, size), item.mediaId, size, showCovers) {
        if (size == IntSize.Zero) return@produceState
        value = cache.getOrRender(context, item, size, showCovers)
    }
    // Pré-carrega os vizinhos: a troca não espera download nem desenho.
    LaunchedEffect(index, size, items, showCovers) {
        if (size == IntSize.Zero) return@LaunchedEffect
        listOf(index + 1, index - 1).mapNotNull { items.getOrNull(it) }
            .forEach { cache.getOrRender(context, it, size, showCovers) }
    }
    var focused by remember { mutableStateOf(false) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    val currentItems by rememberUpdatedState(items)
    if (touch && animationsEnabled && items.size > 1) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(6_000)
                if (SystemClock.uptimeMillis() - lastTouch >= 10_000) index = (index + 1) % currentItems.size
            }
        }
    }
    val shape = RoundedCornerShape(12.dp)
    var longPress by remember { mutableStateOf(false) }
    // OK apertado AQUI: o OK que escolhe o perfil (ou fecha um overlay) é solto já com o foco no destaque
    // e, sem isto, o "soltar" dava play sozinho.
    val okDown = remember { booleanArrayOf(false) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            // Tablet (toque): destaque alto como o da Netflix. TV fica em 240 (bitmap de ~3 MB no Fire TV).
            .height(if (touch) 330.dp else 240.dp)
            .onSizeChanged { size = it }
            .then(
                if (touch) Modifier.pointerInput(items.size) {
                    var drag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f; lastTouch = SystemClock.uptimeMillis() },
                        onDragEnd = {
                            if (drag < -80f) index = (index + 1) % items.size
                            else if (drag > 80f) index = (index - 1 + items.size) % items.size
                        }
                    ) { _, d -> drag += d }
                }.clickable { lastTouch = SystemClock.uptimeMillis(); onDetails(item) } else Modifier
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused = it.isFocused; if (!it.isFocused) okDown[0] = false; onFocused(it.isFocused) }
                    .onPreviewKeyEvent { e ->
                        when (e.key) {
                            Key.DirectionLeft -> if (e.type == KeyEventType.KeyDown && index > 0) { index--; true } else false
                            Key.DirectionRight -> {
                                if (e.type == KeyEventType.KeyDown && index < items.size - 1) index++
                                true // no último item fica (não pula para fora do destaque)
                            }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                if (e.type == KeyEventType.KeyDown) {
                                    if (e.nativeKeyEvent.repeatCount == 0) { longPress = false; okDown[0] = true }
                                    else if (okDown[0] && !longPress) { longPress = true; onDetails(items[index]) }
                                } else if (e.type == KeyEventType.KeyUp) {
                                    if (okDown[0] && !longPress) onPlay(items[index])
                                    longPress = false
                                    okDown[0] = false
                                }
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable()
            )
            .clip(shape)
            .background(BrandColors.Background)
            .then(if (focused) Modifier.border(3.dp, BrandColors.Accent, shape) else Modifier)
    ) {
        Crossfade(
            targetState = bitmap,
            animationSpec = tween(if (animationsEnabled) 200 else 0),
            label = "hero"
        ) { b ->
            if (b != null) Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.None, modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(BrandColors.SurfaceAlt))
        }
        Column(
            // Tablet: título e botões embaixo à esquerda, sobre a arte (como a Netflix).
            modifier = Modifier.align(if (touch) Alignment.BottomStart else Alignment.CenterStart)
                .padding(start = 28.dp, end = 28.dp, bottom = if (touch) 28.dp else 0.dp).fillMaxWidth(0.55f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val logo = item.logoPath
            if (showCovers && logo != null) {
                AsyncImage(
                    model = tmdbAtWidth(logo, "w300"),
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.widthIn(max = if (touch) 400.dp else 320.dp).heightIn(max = if (touch) 120.dp else 90.dp)
                )
            } else {
                Text(item.title, style = NbrType.PageTitle.copy(fontSize = 28.sp, lineHeight = 32.sp), color = BrandColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val meta = heroMeta(item)
            if (meta.isNotEmpty()) Text(meta, style = NbrType.Caption.copy(fontSize = 13.sp), color = BrandColors.TextSecondary, maxLines = 1)
            if (touch) {
                // Toque no card abre os Detalhes; um botão só para assistir direto.
                HeroButton("Assistir", primary = true) { lastTouch = SystemClock.uptimeMillis(); onPlay(item) }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.clip(BrandShapes.Pill).background(BrandColors.Accent).padding(horizontal = 14.dp, vertical = 6.dp)
                    ) { Text("OK  Assistir", style = NbrType.Chip, color = BrandColors.OnCta) }
                    Text("segure OK: Detalhes", style = NbrType.Caption, color = BrandColors.TextSecondary)
                }
            }
        }
        if (touch && items.size > 1) {
            HeroArrow(left = true, Modifier.align(Alignment.CenterStart)) { lastTouch = SystemClock.uptimeMillis(); index = (index - 1 + items.size) % items.size }
            HeroArrow(left = false, Modifier.align(Alignment.CenterEnd)) { lastTouch = SystemClock.uptimeMillis(); index = (index + 1) % items.size }
        }
        if (items.size > 1) HeroDots(items.size, index, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp))
    }
}

@Composable
private fun HeroButton(label: String, primary: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(if (primary) Modifier.background(BrandColors.Accent) else Modifier.border(1.dp, BrandColors.Border, RoundedCornerShape(8.dp)))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = NbrType.Button, color = if (primary) BrandColors.OnCta else BrandColors.TextPrimary)
    }
}

@Composable
private fun HeroArrow(left: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier.padding(horizontal = 4.dp).size(40.dp).clip(CircleShape).background(Color(0x66000000)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(if (left) NbrIcons.ChevronLeft else NbrIcons.ChevronRight, contentDescription = if (left) "Anterior" else "Próximo", tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun HeroDots(count: Int, active: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(
                Modifier.height(6.dp).width(if (i == active) 16.dp else 6.dp).clip(BrandShapes.Pill)
                    .background(if (i == active) BrandColors.Accent else BrandColors.BorderStrong)
            )
        }
    }
}

/** Bitmaps prontos do destaque (atual + vizinhos). Pequeno de propósito: cada um tem ~3 MB no Fire TV. */
private class HeroBitmapCache(private val max: Int) {
    private val map = object : LinkedHashMap<String, Bitmap>(max, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > max
    }
    private fun key(id: String, size: IntSize) = "$id@${size.width}x${size.height}"
    fun get(id: String, size: IntSize): Bitmap? = synchronized(map) { map[key(id, size)] }

    suspend fun getOrRender(context: Context, item: MediaCardUi, size: IntSize, showCovers: Boolean): Bitmap {
        get(item.mediaId, size)?.let { return it }
        val url = if (!showCovers) null else (item.backdropPath ?: item.posterPath)?.let { tmdbAtWidth(it, "w1280") }
        val b = renderHeroBitmap(context, url, size.width, size.height)
        synchronized(map) { map[key(item.mediaId, size)] = b }
        return b
    }
}

/** Backdrop alinhado à direita (Crop) + degradê esquerda→direita e baixo→cima, num bitmap opaco. */
private suspend fun renderHeroBitmap(context: Context, url: String?, w: Int, h: Int): Bitmap {
    val src = url?.let {
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context).data(it).size(w, h).scale(Scale.FILL).allowHardware(false).build()
        )
        (result as? SuccessResult)?.drawable?.toBitmap()
    }
    return withContext(Dispatchers.Default) {
        val bg = android.graphics.Color.rgb(0x09, 0x0B, 0x0F) // BrandColors.Background
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(bg)
        if (src != null) {
            val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
            val dw = src.width * scale
            val dh = src.height * scale
            canvas.drawBitmap(src, null, RectF(w - dw, 0f, w.toFloat(), dh), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        fun alpha(a: Float) = android.graphics.Color.argb((a * 255).toInt(), 0x09, 0x0B, 0x0F)
        val paint = Paint()
        paint.shader = LinearGradient(0f, 0f, w * 0.6f, 0f, alpha(0.9f), alpha(0f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = LinearGradient(0f, h.toFloat(), 0f, h * 0.6f, alpha(1f), alpha(0f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        out
    }
}

/**
 * Carrossel 4:5 do celular e do tablet em pé: pôster sem logo nem título por cima (o pôster já traz o
 * nome); sem pôster, backdrop + logo. Espia o próximo card; auto-avanço de 6 s, pausa 10 s após tocar.
 */
@Composable
internal fun HomeHeroPhone(
    items: List<MediaCardUi>,
    showCovers: Boolean,
    animationsEnabled: Boolean,
    onPlay: (MediaCardUi) -> Unit,
    onDetails: (MediaCardUi) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    // Lista nova (Filmes -> Séries) = pager novo. Reaproveitado, ele pedia a página antiga (crash 0.12.10).
    key(items.map { it.mediaId }) {
        val pager = rememberPagerState { items.size }
        val dragged by pager.interactionSource.collectIsDraggedAsState()
        var lastTouch by remember { mutableLongStateOf(0L) }
        if (dragged) lastTouch = SystemClock.uptimeMillis()
        if (animationsEnabled && items.size > 1) {
            LaunchedEffect(items.size) {
                while (true) {
                    delay(6_000)
                    if (SystemClock.uptimeMillis() - lastTouch >= 10_000) {
                        pager.animateScrollToPage((pager.currentPage + 1) % items.size)
                    }
                }
            }
        }
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Largura = tela − margem − 40 (espia o próximo); no tablet em pé, no máximo 360 dp.
                // Proporção 2:3 do pôster: a capa aparece inteira (antes 4:5 cortava em cima e embaixo).
                val page = min(maxWidth - 40.dp, 360.dp)
                HorizontalPager(
                    state = pager,
                    pageSize = PageSize.Fixed(page),
                    pageSpacing = 12.dp,
                    contentPadding = PaddingValues(end = 40.dp),
                    key = { items[it].mediaId }
                ) { i ->
                    val m = items[i]
                    Box(
                        Modifier.width(page).aspectRatio(2f / 3f).clip(BrandShapes.Lg).background(BrandColors.SurfaceAlt)
                            .clickable { lastTouch = SystemClock.uptimeMillis(); onDetails(m) }
                    ) {
                        val poster = m.posterPath
                        if (showCovers) {
                            AsyncImage(
                                model = poster?.let { tmdbAtWidth(it, "w500") } ?: m.backdropPath?.let { tmdbAtWidth(it, "w780") },
                                contentDescription = m.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to BrandColors.Background.copy(alpha = 0.85f))))
                        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (poster == null || !showCovers) {
                                val logo = m.logoPath
                                if (showCovers && logo != null) AsyncImage(model = tmdbAtWidth(logo, "w300"), contentDescription = m.title, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, modifier = Modifier.widthIn(max = 220.dp).heightIn(max = 70.dp))
                                else Text(m.title, style = NbrType.PageTitle, color = BrandColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            val meta = listOfNotNull(m.genres.firstOrNull(), m.year?.toString(), m.ageRating).joinToString(" · ")
                            if (meta.isNotEmpty()) Text(meta, style = NbrType.Caption, color = BrandColors.TextSecondary)
                            HeroButton("Assistir", primary = true) { lastTouch = SystemClock.uptimeMillis(); onPlay(m) }
                        }
                    }
                }
            }
            if (items.size > 1) HeroDots(items.size, pager.currentPage)
        }
    }
}

/** Para onde vai o foco ao fechar os Detalhes (TV). */
internal enum class DetailsCloseTarget { SEARCH, MY_LIST, HERO, TRACK, GRID }

/**
 * [fromSearch]/[fromMyList] reabrem a origem; [heroReturn] = o vídeo foi tocado pelo destaque e o player
 * voltou pelos Detalhes; [track] = trilha que abriu os Detalhes ("hero_<id>", "cw_<id>"...), ou null.
 */
internal fun detailsCloseTarget(fromSearch: Boolean, fromMyList: Boolean, heroReturn: Boolean, track: String?): DetailsCloseTarget = when {
    fromSearch -> DetailsCloseTarget.SEARCH
    fromMyList -> DetailsCloseTarget.MY_LIST
    heroReturn || track?.startsWith("hero_") == true -> DetailsCloseTarget.HERO
    track != null -> DetailsCloseTarget.TRACK
    else -> DetailsCloseTarget.GRID
}

/**
 * Mantém os títulos já mostrados ([keptIds]) na mesma ordem, procurando-os na lista nova e na grade
 * ([pool]); sem lista guardada (ou nenhum achado) usa a nova.
 */
internal fun stableHero(fresh: List<MediaCardUi>, keptIds: List<String>, pool: List<MediaCardUi>): List<MediaCardUi> {
    if (keptIds.isEmpty()) return fresh
    val byId = HashMap<String, MediaCardUi>(pool.size + fresh.size)
    pool.forEach { byId[it.mediaId] = it }
    fresh.forEach { byId[it.mediaId] = it }
    return keptIds.mapNotNull { byId[it] }.ifEmpty { fresh }
}
