package com.ntv2.app.core.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Squircle (cantos de curvatura contínua G², como os ícones da Apple). O canto comum cola uma reta num
 * quarto de círculo e a curvatura salta de 0 para 1/R (dá um "quebra" sutil); aqui cada canto usa a
 * geometria do "corner smoothing" do Figma: duas curvas de Bézier que entram suaves + um arco curto.
 *
 * [radiusFraction]: raio em fração do menor lado (0,28 = o mesmo dos avatares de antes).
 * [smoothing]: 0 = canto comum; 0,6 = padrão do Figma/iOS.
 */
class SquircleShape(
    private val radiusFraction: Float,
    private val smoothing: Float = 0.6f
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(squirclePath(size, min(size.width, size.height) * radiusFraction, smoothing))

    override fun equals(other: Any?): Boolean =
        other is SquircleShape && other.radiusFraction == radiusFraction && other.smoothing == smoothing

    override fun hashCode(): Int = 31 * radiusFraction.hashCode() + smoothing.hashCode()
}

private fun rad(deg: Float): Float = (deg * Math.PI / 180.0).toFloat()

internal fun squirclePath(size: Size, cornerRadius: Float, smoothingIn: Float): Path {
    val w = size.width
    val h = size.height
    val budget = min(w, h) / 2f
    val r = min(cornerRadius, budget)
    val path = Path()
    if (r <= 0f) {
        path.addRect(androidx.compose.ui.geometry.Rect(0f, 0f, w, h)); return path
    }
    // Quanto do lado o canto ocupa: (1 + suavização) × raio, limitado à metade do lado.
    val p = min((1f + smoothingIn) * r, budget)
    val xi = (p / r - 1f).coerceIn(0f, 1f)

    val arcMeasure = 90f * (1f - xi)
    val arcSection = sin(rad(arcMeasure / 2f)) * r * sqrt(2f)
    val angleAlpha = (90f - arcMeasure) / 2f
    val p3ToP4 = r * tan(rad(angleAlpha / 2f))
    val angleBeta = 45f * xi
    val c = p3ToP4 * cos(rad(angleBeta))
    val d = c * tan(rad(angleBeta))
    val b = (p - arcSection - c - d) / 3f
    val a = 2f * b
    val arcSweep = rad(arcMeasure)

    // Cantos em sentido horário: (ponto do canto, direção de chegada u, direção de saída v).
    val corners = listOf(
        Triple(Offset(w, 0f), Offset(1f, 0f), Offset(0f, 1f)),   // superior direito
        Triple(Offset(w, h), Offset(0f, 1f), Offset(-1f, 0f)),   // inferior direito
        Triple(Offset(0f, h), Offset(-1f, 0f), Offset(0f, -1f)), // inferior esquerdo
        Triple(Offset(0f, 0f), Offset(0f, -1f), Offset(1f, 0f))  // superior esquerdo
    )
    path.moveTo(p, 0f)
    for ((corner, u, v) in corners) {
        val start = corner - u * p
        path.lineTo(start.x, start.y)
        val e1 = start + u * (a + b + c) + v * d
        val c11 = start + u * a
        val c12 = start + u * (a + b)
        path.cubicTo(c11.x, c11.y, c12.x, c12.y, e1.x, e1.y)
        val e2 = e1 + (u + v) * arcSection
        if (arcSection > 0.01f) {
            // Arco do círculo de raio r (centro dentro do canto) por uma cúbica: k = 4/3·tan(θ/4)·r.
            val center = corner - u * r + v * r
            val k = 4f / 3f * tan(arcSweep / 4f) * r
            val t1 = tangent(e1, center, u + v)
            val t2 = tangent(e2, center, u + v)
            val ca = e1 + t1 * k
            val cb = e2 - t2 * k
            path.cubicTo(ca.x, ca.y, cb.x, cb.y, e2.x, e2.y)
        }
        val c21 = e2 + u * d + v * c
        val c22 = e2 + u * d + v * (b + c)
        val end = corner + v * p
        path.cubicTo(c21.x, c21.y, c22.x, c22.y, end.x, end.y)
    }
    path.close()
    return path
}

/** Tangente unitária ao círculo em [pt], no sentido do percurso (o que avança para [dir]). */
private fun tangent(pt: Offset, center: Offset, dir: Offset): Offset {
    val radial = pt - center
    var t = Offset(-radial.y, radial.x)
    val len = sqrt(t.x * t.x + t.y * t.y).takeIf { it > 0f } ?: return Offset.Zero
    t = t / len
    return if (t.x * dir.x + t.y * dir.y < 0f) -t else t
}
