package com.ntv2.app.feature.splash.presentation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.ntv2.app.core.ui.BrandColors
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Mensagem de Ano Novo na intro, de dezembro de 2026 a 6 de janeiro de 2027 (data do aparelho). */
internal fun newYearGreeting(today: Calendar = Calendar.getInstance()): String? {
    val month = today.get(Calendar.MONTH)
    val show = when (today.get(Calendar.YEAR)) {
        2026 -> month == Calendar.DECEMBER
        2027 -> month == Calendar.JANUARY && today.get(Calendar.DAY_OF_MONTH) <= 6
        else -> false
    }
    return if (show) "Feliz 2027!" else null
}

/** Um estouro: posição em fração da tela, instante (s) na linha do tempo da intro e tamanho relativo. */
private class Burst(val x: Float, val y: Float, val start: Float, val scale: Float, val color: Color)

private const val BURST_SECONDS = 1.1f
private const val SPARKS = 14

// Fora do centro: não passam por cima da logo nem do texto.
private val BURSTS = listOf(
    Burst(0.20f, 0.26f, 0.5f, 1.0f, BrandColors.Accent),
    Burst(0.80f, 0.20f, 0.8f, 1.1f, BrandColors.Warning),
    Burst(0.14f, 0.62f, 1.1f, 0.8f, BrandColors.Rose),
    Burst(0.86f, 0.58f, 1.3f, 0.9f, BrandColors.Violet),
    Burst(0.30f, 0.14f, 1.55f, 0.9f, BrandColors.Cyan)
)

/** Fogos da intro no instante [t] (s). Só linhas e pontos: leve o bastante para o Fire TV. */
internal fun DrawScope.drawFireworks(t: Float) {
    val maxRadius = size.minDimension * 0.2f
    BURSTS.forEach { b ->
        val p = (t - b.start) / BURST_SECONDS
        if (p <= 0f || p >= 1f) return@forEach
        val spread = 1f - (1f - p) * (1f - p) * (1f - p)
        val alpha = 1f - p * p
        val center = Offset(size.width * b.x, size.height * b.y + maxRadius * 0.25f * p * p)
        repeat(SPARKS) { i ->
            val angle = 2.0 * PI * i / SPARKS
            // Faíscas alternadas mais curtas: o estouro não vira um círculo perfeito.
            val radius = maxRadius * b.scale * spread * if (i % 2 == 0) 1f else 0.65f
            val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
            val tip = center + direction * radius
            drawLine(
                color = b.color.copy(alpha = 0.55f * alpha),
                start = center + direction * (radius * (0.55f + 0.4f * p)),
                end = tip,
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(b.color.copy(alpha = alpha), radius = 2.dp.toPx(), center = tip)
        }
    }
}
