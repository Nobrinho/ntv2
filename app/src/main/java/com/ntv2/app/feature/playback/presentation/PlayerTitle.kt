@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.ntv2.app.feature.playback.presentation

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.TextUnit

internal const val CONTROLS_FADE_IN_MS = 220
internal const val CONTROLS_FADE_OUT_MS = 280
// Velocidade de leitura do título que não cabe na linha.
internal const val TITLE_SCROLL_DP_PER_SEC = 40f
internal val YEAR_IN_TEXT = Regex("(?<!\\d)(19[2-9]\\d|20[0-4]\\d)(?!\\d)")

/** Ano do filme: dos detalhes (índice/TMDB) ou, na falta, do nome do arquivo. Null se já está no título. */
internal fun titleYear(title: String, detailsYear: Int?, fileName: String?): Int? {
    val year = detailsYear ?: fileName?.let { YEAR_IN_TEXT.find(it)?.value?.toIntOrNull() }
    return year?.takeIf { !title.contains(it.toString()) }
}

/**
 * Título "Nome (ano)" numa linha só. Se não couber, o excedente some num degradê e, a cada vez que
 * os controles aparecem, o texto rola até o fim para completar a leitura, volta ao início e repete
 * enquanto estiver visível. Com animações desligadas fica parado, só com o degradê no fim.
 */
@Composable
internal fun ScrollingTitle(
    title: String,
    year: Int?,
    fontSize: TextUnit,
    animate: Boolean,
    modifier: Modifier = Modifier
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val text = remember(title, year) {
        buildAnnotatedString {
            // Protótipo: "Resident Evil (2026)" inteiro no mesmo peso e cor.
            append(title)
            if (year != null) append(" ($year)")
        }
    }
    LaunchedEffect(text, animate, scroll.maxValue) {
        if (!animate || scroll.maxValue <= 0) {
            scroll.scrollTo(0)
            return@LaunchedEffect
        }
        val pxPerSecond = with(density) { TITLE_SCROLL_DP_PER_SEC.dp.toPx() }
        while (true) {
            delay(1_500L)
            val max = scroll.maxValue
            val durationMs = (max / pxPerSecond * 1_000f).toInt().coerceAtLeast(400)
            scroll.animateScrollTo(max, tween(durationMs, easing = LinearEasing))
            delay(2_000L)
            scroll.animateScrollTo(0, tween(600, easing = FastOutSlowInEasing))
        }
    }
    val fadeWidthPx = with(density) { 28.dp.toPx() }
    Text(
        text = text,
        color = com.ntv2.app.core.ui.BrandColors.TextPrimary,
        style = com.ntv2.app.core.ui.NbrType.Section,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            // Offscreen: o DstIn recorta a transparência só do próprio texto (degradê nas bordas).
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fade = fadeWidthPx.coerceAtMost(size.width / 2f)
                if (scroll.value > 0) {
                    drawRect(
                        brush = Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = fade),
                        size = Size(fade, size.height),
                        blendMode = BlendMode.DstIn
                    )
                }
                if (scroll.value < scroll.maxValue) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black,
                            1f to Color.Transparent,
                            startX = size.width - fade,
                            endX = size.width
                        ),
                        topLeft = Offset(size.width - fade, 0f),
                        size = Size(fade, size.height),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
            .horizontalScroll(scroll, enabled = false)
    )
}
