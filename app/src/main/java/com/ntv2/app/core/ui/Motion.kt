package com.ntv2.app.core.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/**
 * Tempos e curvas de motion do app (tabela da skill css-visual-effects):
 * - pequenos (toque, switch): 100 ms ease-out;
 * - entrada de painel/elemento: 300 ms ease-out; saída: 200 ms ease-in (sai ~30% mais rápido);
 * - deslocamento grande na tela: 400 ms; nada de UI passa de 500 ms.
 * Animações contínuas (fundo, thinking bar) usam ciclos próprios e só rodam com [motionEnabled].
 */
object Motion {
    const val Fast = 100
    const val In = 300
    const val Out = 200
    const val Big = 400
    /** Atraso entre itens de uma entrada escalonada (fileiras). */
    const val Stagger = 60

    val EaseOut: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val EaseIn: Easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
}

/** Motion permitido: toggle "Animações" das Configurações + movimento reduzido do sistema (já somados). */
@Composable
@ReadOnlyComposable
fun motionEnabled(): Boolean = LocalAnimationsEnabled.current
