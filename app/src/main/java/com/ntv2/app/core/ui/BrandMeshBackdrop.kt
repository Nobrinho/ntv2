package com.ntv2.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fundo "mesh" da marca (skill css-visual-effects): base escura + 4 luzes radiais fora do centro nas cores
 * do projeto (azul NBR, violeta, ciano, rosa suave) e grão de filme por cima (tira o banding dos degradês).
 *
 * [animate]: as luzes derivam devagar (ciclo de 24 s, ~15 quadros/s, lido na fase de desenho, sem
 * recompor). Desligado (TV, "Animações" off, movimento reduzido) as luzes ficam paradas.
 * Use numa camada própria (graphicsLayer) atrás do conteúdo, para o redesenho não arrastar a tela toda.
 */
@Composable
fun Modifier.brandMeshBackdrop(animate: Boolean): Modifier {
    val grain = remember { ShaderBrush(ImageShader(grainBitmap(), TileMode.Repeated, TileMode.Repeated)) }
    // A deriva é lenta (ciclo de 24 s): ~15 quadros/s bastam para o olho e custam ~1/4 de redesenhar a tela
    // inteira a 60 quadros/s (medido no emulador: 18–25% de CPU parado a 60 fps).
    val phase = remember { mutableFloatStateOf(0f) }
    if (animate) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            val start = androidx.compose.runtime.withFrameMillis { it }
            while (true) {
                val now = androidx.compose.runtime.withFrameMillis { it }
                phase.floatValue = ((now - start) % MESH_CYCLE_MS).toFloat() / MESH_CYCLE_MS
                kotlinx.coroutines.delay(MESH_FRAME_MS)
            }
        }
    }
    if (!animate) {
        // Parado (TV): pinta uma vez num bitmap e só copia nos quadros seguintes. Os 4 degradês + grão em
        // tela cheia custavam ~6 passes de GPU por quadro e eram o gargalo no Fire TV (trace de 05/12).
        return this.drawWithCache {
            val w = size.width.toInt().coerceAtLeast(1)
            val h = size.height.toInt().coerceAtLeast(1)
            val bmp = ImageBitmap(w, h)
            CanvasDrawScope().draw(this, layoutDirection, Canvas(bmp), size) { paintMesh(0f, grain) }
            onDrawBehind { drawImage(bmp) }
        }
    }
    return this.drawBehind { paintMesh(phase.floatValue, grain) }
}

private fun DrawScope.paintMesh(phase: Float, grain: ShaderBrush) {
    drawRect(BrandColors.Background)
    val t = (phase * 2f * PI).toFloat()
    val m = size.maxDimension
    light(BrandColors.Accent, 0.30f, Offset(0.15f + 0.06f * sin(t), 0.12f + 0.05f * cos(t)), m * 0.62f)
    light(BrandColors.Violet, 0.22f, Offset(0.88f + 0.05f * cos(t), 0.20f + 0.06f * sin(t)), m * 0.55f)
    light(BrandColors.Cyan, 0.14f, Offset(0.80f + 0.06f * sin(t + 2f), 0.85f + 0.04f * cos(t + 2f)), m * 0.58f)
    light(BrandColors.Rose, 0.09f, Offset(0.18f + 0.05f * cos(t + 4f), 0.82f + 0.05f * sin(t + 4f)), m * 0.50f)
    // Grão de filme bem leve por cima de tudo.
    drawRect(grain, alpha = 0.06f)
}

private const val MESH_CYCLE_MS = 24_000L
private const val MESH_FRAME_MS = 66L

private fun DrawScope.light(color: Color, alpha: Float, rel: Offset, radius: Float) {
    val center = Offset(size.width * rel.x, size.height * rel.y)
    drawCircle(
        Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), center = center, radius = radius),
        radius = radius,
        center = center
    )
}

/** Ruído monocromático 128×128 (gerado uma vez por processo), repetido como textura. */
private val grainCache: ImageBitmap by lazy {
    val n = 128
    val rnd = java.util.Random(7)
    val px = IntArray(n * n) {
        val v = rnd.nextInt(256)
        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun grainBitmap(): ImageBitmap = grainCache

/** Pincel de grão de filme (textura repetida) para outras superfícies, ex.: a tab bar de vidro. */
@Composable
internal fun rememberGrainBrush(): ShaderBrush =
    remember { ShaderBrush(ImageShader(grainBitmap(), TileMode.Repeated, TileMode.Repeated)) }
