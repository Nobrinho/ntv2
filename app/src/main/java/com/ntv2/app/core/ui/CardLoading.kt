package com.ntv2.app.core.ui

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest

/**
 * Animação mostrada no card enquanto a capa não chega. Escolhida nas Configurações, com prévia.
 * Os efeitos vêm dos exemplos em components/preview.html.
 */
enum class CardLoadingStyle(val label: String, val description: String) {
    DARK_SHIMMER("Shimmer escuro", "Brilho passando na horizontal, em tons escuros — combina com o fundo do app."),
    BREATHING_GRADIENT("Gradiente respirando", "Gradiente suave que se move devagar, sem repetição marcada."),
    BLUR_UP("Blur-up", "Mostra a capa em baixa resolução, desfocada, até a definitiva chegar."),
    FADE_IN("Fade-in", "Fundo neutro e a capa surgindo aos poucos, sem troca seca."),
    SPINNER("Spinner", "O indicador circular verde no centro do card.");

    /**
     * Placeholder é só um fundo parado (o card já pinta esse fundo): não compor nada nem agendar o
     * atraso de 180 ms por card. Na rolagem da grade cada card a menos de trabalho conta no Fire TV.
     */
    val staticPlaceholder: Boolean
        get() = this == FADE_IN || (this == BLUR_UP && Build.VERSION.SDK_INT < Build.VERSION_CODES.S)

    /** Precisa aparecer imediatamente (a miniatura do blur-up tem que comecar a baixar ja). Antes do
     *  Android 12 não há desfoque e o blur-up vira fundo neutro (sem a 2ª imagem por card). */
    val startsImmediately: Boolean get() = this == BLUR_UP && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    companion object {
        // Fade-in: fundo parado e a capa surgindo. O blur-up (padrão antigo) custa, no Android 12+,
        // uma 2ª imagem e um desfoque em camada própria por card durante a rolagem; continua
        // disponível nas Configurações para quem escolher.
        val DEFAULT = FADE_IN
        fun fromName(name: String?): CardLoadingStyle =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Prévia da capa em resolução mínima para o blur-up: no TMDB troca a largura na URL (w342/w780 →
 * w92), o que baixa ~5 KB e costuma chegar antes da capa. Em caminhos locais (miniatura do
 * Telegram) devolve o próprio caminho.
 */
fun tinyCoverUrl(cover: String): String = tmdbAtWidth(cover, "w92")

/** Capa de card (grade/busca/trilhas, ~150-240 dp): w342 basta e decodifica bem menos que w780/original. */
fun gridCoverUrl(cover: String): String = tmdbAtWidth(cover, "w342")

/**
 * Força a largura de uma URL do TMDB. As legendas dos canais às vezes trazem o endereço já com uma
 * largura enorme (w1280 na arte de fundo): pedir uma menor é a diferença entre centenas de KB e
 * algumas dezenas em quem está numa rede ruim. Caminhos locais passam sem alteração.
 */
fun tmdbAtWidth(url: String, width: String): String =
    if (url.startsWith("http") && "image.tmdb.org" in url) TMDB_WIDTH.replace(url, "/$width/") else url

private val TMDB_WIDTH = Regex("/(?:w(?:45|92|154|185|300|342|500|632|780|1280)|h632|original)/")

@Composable
fun CardLoadingPlaceholder(
    style: CardLoadingStyle,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    /** Capa em tamanho real; só o blur-up usa (baixa a versão mínima dela). */
    cover: String? = null,
    /** Prévia das Configurações: simula o efeito em laço, sem uma capa real. */
    preview: Boolean = false
) {
    when (style) {
        CardLoadingStyle.DARK_SHIMMER -> Shimmer(modifier, animate, DARK_SHIMMER)
        CardLoadingStyle.BREATHING_GRADIENT -> BreathingGradient(modifier, animate)
        CardLoadingStyle.BLUR_UP -> BlurUp(modifier, animate, cover, preview)
        CardLoadingStyle.FADE_IN -> FadeIn(modifier, animate, preview)
        CardLoadingStyle.SPINNER -> Box(modifier.background(PLACEHOLDER_BG), Alignment.Center) {
            CircularProgressIndicator(color = BRAND_ACCENT, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
        }
    }
}

private val DARK_SHIMMER = listOf(Color(0xFF202A37), Color(0xFF364356), Color(0xFF202A37))
private val PLACEHOLDER_BG = com.ntv2.app.core.ui.BrandColors.SurfaceAlt
private val BRAND_ACCENT = com.ntv2.app.core.ui.BrandColors.Accent
// "Pôster" falso das prévias (fade-in e blur-up não têm capa real para mostrar ali).
private val FAKE_POSTER = listOf(Color(0xFF7A4FA3), Color(0xFF2F6FB0), Color(0xFF1F9C8B))

@Composable
private fun Shimmer(modifier: Modifier, animate: Boolean, colors: List<Color>) {
    // State lido só dentro do drawBehind: anima redesenhando, sem recompor o card a cada quadro.
    val progress: androidx.compose.runtime.State<Float> = if (animate) {
        rememberInfiniteTransition(label = "shimmer").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_250, easing = LinearEasing)),
            label = "shimmer-progress"
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) }
    }
    Box(
        modifier = modifier.drawBehind {
            // A faixa clara percorre o card: desloca o gradiente de fora a fora da largura.
            val span = size.width * 2f
            val start = -span + progress.value * (size.width + span)
            drawRect(
                brush = Brush.linearGradient(
                    colors = colors,
                    start = Offset(start, 0f),
                    end = Offset(start + span, size.height)
                )
            )
        }
    )
}

@Composable
private fun BreathingGradient(modifier: Modifier, animate: Boolean) {
    val shift: androidx.compose.runtime.State<Float> = if (animate) {
        rememberInfiniteTransition(label = "breath").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3_200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "breath-shift"
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) }
    }
    Box(
        modifier = modifier.drawBehind {
            val offset = shift.value * size.minDimension
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF283242), Color(0xFF3C4A5E), Color(0xFF232C39)),
                    start = Offset(-offset, -offset),
                    end = Offset(size.width + offset, size.height + offset)
                )
            )
        }
    )
}

/**
 * Fundo neutro: o efeito em si é a CAPA surgindo por cima (entrada com alpha no MediaCard).
 * Na prévia, uma "capa" falsa aparece em laço para dar para ver o efeito.
 */
@Composable
private fun FadeIn(modifier: Modifier, animate: Boolean, preview: Boolean) {
    Box(modifier = modifier.background(Color(0xFF232C39))) {
        if (!preview) return@Box
        val alpha = if (animate) {
            rememberInfiniteTransition(label = "fade").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1_400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "fade-alpha"
            ).value
        } else {
            1f
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { this.alpha = alpha; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }
                .background(Brush.linearGradient(FAKE_POSTER))
        )
    }
}

@Composable
private fun BlurUp(modifier: Modifier, animate: Boolean, cover: String?, preview: Boolean) {
    Box(modifier = modifier.background(PLACEHOLDER_BG)) {
        if (cover == null) {
            // Sem capa real (prévia): um "pôster" falso saindo do desfoque, em laço.
            val radius = if (animate && preview) {
                rememberInfiniteTransition(label = "blur-preview").animateFloat(
                    initialValue = 18f,
                    targetValue = 2f,
                    animationSpec = infiniteRepeatable(tween(1_600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "blur-radius"
                ).value
            } else {
                12f
            }
            val fake = Modifier.fillMaxSize().background(Brush.linearGradient(FAKE_POSTER))
            Box(
                modifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.fillMaxSize().blur(radius.dp).then(fake)
                } else {
                    fake
                }
            )
            return@Box
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@Box
        val context = LocalContext.current
        val tiny = remember(cover) { ImageRequest.Builder(context).data(tinyCoverUrl(cover)).build() }
        // API 31+: desfoque real. Abaixo disso a própria ampliação da miniatura já borra.
        val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.fillMaxSize().blur(16.dp)
        } else {
            Modifier.fillMaxSize()
        }
        AsyncImage(
            model = tiny,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = blurModifier
        )
    }
}

/**
 * Capa com a animação de carregamento escolhida nas Configurações (blur-up, fade-in, etc.).
 * O placeholder fica ATRÁS e só sai quando a capa termina de aparecer; o blur-up entra já (a
 * miniatura tem que baixar antes da capa) e os demais só se a capa demorar (>180 ms), para
 * cache hit não piscar. Vindo da memória a capa aparece na hora, sem fade.
 */
@Composable
fun CoverWithLoading(
    cover: String,
    contentDescription: String?,
    style: CardLoadingStyle,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    // Cache hit decidido antes de compor: escrever isso no onState recompunha cada card uma 2ª vez.
    val imageLoader = coil.Coil.imageLoader(androidx.compose.ui.platform.LocalContext.current)
    val fromMemory = remember(cover, imageLoader) {
        runCatching { imageLoader.memoryCache?.get(coil.memory.MemoryCache.Key(cover)) != null }.getOrDefault(false)
    }
    var loaded by remember(cover) { mutableStateOf(fromMemory) }
    var showLoading by remember(cover, style) { mutableStateOf(style.startsImmediately && !fromMemory) }
    val coverAlpha by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = tween(if (animationsEnabled && !fromMemory) 320 else 0),
        label = "cover-alpha"
    )
    val fadeDone by remember(cover) { androidx.compose.runtime.derivedStateOf { coverAlpha >= 1f } }
    // Fundo neutro só enquanto a capa não cobre o card: depois dela é pintura escondida (overdraw)
    // em cada card de cada quadro da rolagem.
    Box(modifier = modifier.drawBehind { if (!fadeDone) drawRect(PLACEHOLDER_BG) }) {
        if (showLoading && !fadeDone && !style.staticPlaceholder) {
            CardLoadingPlaceholder(
                style = style,
                modifier = Modifier.fillMaxSize(),
                animate = animationsEnabled,
                cover = cover
            )
        }
        AsyncImage(
            model = cover,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            onState = { st ->
                if (st is coil.compose.AsyncImagePainter.State.Success ||
                    st is coil.compose.AsyncImagePainter.State.Error
                ) {
                    loaded = true
                }
            },
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = coverAlpha; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }
        )
        if (!style.staticPlaceholder) LaunchedEffect(cover, style) {
            if (showLoading) return@LaunchedEffect
            kotlinx.coroutines.delay(180)
            if (!loaded) showLoading = true
        }
    }
}
