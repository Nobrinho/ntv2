package com.ntv2.app.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Cores do degradê que flui (a 1ª se repete no fim para o laço não ter emenda). */
private val ThinkingColors = listOf(
    BrandColors.Accent, BrandColors.Violet, BrandColors.Rose, BrandColors.Cyan, BrandColors.Accent
)

/**
 * "AI thinking bar" com neon (skill css-visual-effects): linha de 3 dp com o degradê da marca fluindo, pontas
 * esmaecidas e halo neon em 4 camadas (núcleo + 3 faixas mais largas e mais fracas, como a luz que vaza de um
 * tubo). [animate] false: a barra fica parada (Animações desligadas / movimento reduzido).
 */
@Composable
fun ThinkingBar(animate: Boolean, modifier: Modifier = Modifier) {
    val phase: State<Float> = if (animate) {
        rememberInfiniteTransition(label = "thinking").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_800, easing = LinearEasing), RepeatMode.Restart),
            label = "thinkingPhase"
        )
    } else remember { mutableFloatStateOf(0f) }
    androidx.compose.foundation.layout.Box(
        modifier
            .fillMaxWidth()
            .height(24.dp)
            // Offscreen: a máscara das pontas (DstIn) só recorta a própria barra.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                val w = size.width
                val span = w * 1.5f
                val shift = phase.value * span
                val brush = Brush.linearGradient(
                    ThinkingColors,
                    start = Offset(-shift, 0f),
                    end = Offset(span - shift, 0f),
                    tileMode = TileMode.Repeated
                )
                val core = 3.dp.toPx()
                val cy = size.height / 2f
                // Halo neon: 3 faixas largas e fracas por baixo do núcleo.
                listOf(16.dp to 0.07f, 9.dp to 0.16f, 5.dp to 0.35f).forEach { (h, a) ->
                    val hp = h.toPx()
                    drawRoundRect(brush, Offset(0f, cy - hp / 2f), Size(w, hp), CornerRadius(hp / 2f), alpha = a)
                }
                // Núcleo: a linha nítida, com um fio branco no meio (o "centro quente" do neon).
                drawRoundRect(brush, Offset(0f, cy - core / 2f), Size(w, core), CornerRadius(core / 2f))
                drawRect(Color.White.copy(alpha = 0.35f), Offset(0f, cy - 0.5.dp.toPx()), Size(w, 1.dp.toPx()))
                // Pontas esmaecidas.
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Transparent, 0.15f to Color.Black, 0.85f to Color.Black, 1f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    )
}
