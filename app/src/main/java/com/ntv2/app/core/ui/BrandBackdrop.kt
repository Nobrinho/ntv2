package com.ntv2.app.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver

/**
 * Fundos da marca, desenhados por código (antes eram imagens de 240×135 esticadas, que pixelavam na TV):
 * - [Gradient]: o mesmo "mesh" parado da biblioteca (entrada, canais, busca), sem emenda ao trocar de tela;
 * - [Minimal]: degradê vertical escuro com grão (configurações).
 */
enum class BrandBackdropKind { Minimal, Gradient }

/** Preenche a área do pai. */
@Composable
fun BoxWithConstraintsScope.BrandBackdrop(kind: BrandBackdropKind) {
    Box(Modifier.fillMaxSize().brandBackdrop(kind))
}

/** Versão em Modifier, para raízes sem escopo de BoxWithConstraints. */
@Composable
fun Modifier.brandBackdrop(kind: BrandBackdropKind): Modifier = when (kind) {
    BrandBackdropKind.Gradient -> brandMeshBackdrop(animate = false)
    BrandBackdropKind.Minimal -> {
        val grain = rememberGrainBrush()
        drawWithCache {
            val bg = BrandColors.Background
            val v = Brush.verticalGradient(
                0f to BrandColors.Surface.copy(alpha = 0.55f).compositeOver(bg),
                0.55f to bg,
                1f to androidx.compose.ui.graphics.Color(0xFF05070B)
            )
            onDrawBehind {
                drawRect(v)
                drawRect(grain, alpha = 0.05f)
            }
        }
    }
}
