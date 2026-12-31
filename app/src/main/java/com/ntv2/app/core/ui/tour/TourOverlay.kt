package com.ntv2.app.core.ui.tour

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.ntv2.app.core.ui.BRAND_FOCUS_SCALE
import com.ntv2.app.core.ui.BrandButton
import com.ntv2.app.core.ui.BrandButtonLabel
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.BrandShapes
import com.ntv2.app.core.ui.NbrType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

private val RING_GAP = 6.dp
private val BALLOON_FILL = BrandColors.SurfaceAlt
/** Espera máxima pelo alvo (tela abrindo ou rolando) antes de pular o passo. */
private const val TARGET_WAIT_MS = 2_500L
/** Depois do fim, o controle só volta ao app após este tempo sem nenhuma tecla. */
private const val QUIET_MS = 600L
/** O destaque de um item colado na borda da tela não é cortado por ela. */
private val EDGE = 4.dp

internal enum class BalloonSide { Below, Above, Right, Left, Over }

internal data class BalloonSpot(val offset: IntOffset, val side: BalloonSide)

/** Onde o balão cabe sem cobrir o alvo, dentro de [area] (a tela sem barras do sistema e margens). */
internal fun placeBalloon(target: Rect, balloon: IntSize, area: Rect, gap: Float, beside: Boolean): BalloonSpot {
    fun fits(side: BalloonSide) = when (side) {
        BalloonSide.Below -> target.bottom + gap + balloon.height <= area.bottom
        BalloonSide.Above -> target.top - gap - balloon.height >= area.top
        BalloonSide.Right -> target.right + gap + balloon.width <= area.right
        BalloonSide.Left -> target.left - gap - balloon.width >= area.left
        BalloonSide.Over -> true
    }
    val vertical = listOf(BalloonSide.Below, BalloonSide.Above)
    val horizontal = listOf(BalloonSide.Right, BalloonSide.Left)
    val side = ((if (beside) horizontal + vertical else vertical + horizontal) + BalloonSide.Over).first(::fits)
    val x = when (side) {
        BalloonSide.Right -> target.right + gap
        BalloonSide.Left -> target.left - gap - balloon.width
        else -> target.center.x - balloon.width / 2f
    }
    val y = when (side) {
        BalloonSide.Below -> target.bottom + gap
        BalloonSide.Above -> target.top - gap - balloon.height
        BalloonSide.Over -> area.bottom - balloon.height
        else -> target.center.y - balloon.height / 2f
    }
    return BalloonSpot(
        IntOffset(
            x.coerceIn(area.left, maxOf(area.left, area.right - balloon.width)).roundToInt(),
            y.coerceIn(area.top, maxOf(area.top, area.bottom - balloon.height)).roundToInt()
        ),
        side
    )
}

/**
 * Tour por cima do app: escurece a tela, pisca o alvo do passo e mostra o balão. Fica numa janela própria
 * (Dialog): as teclas do controle nunca chegam à tela de baixo, que mantém o próprio foco.
 */
@Composable
fun TourOverlay(tour: TourState, keyNavigation: Boolean, animations: Boolean) {
    val step = tour.current
    if (step == null && !tour.closing) return
    Dialog(
        onDismissRequest = { if (tour.current != null) tour.end() },
        properties = DialogProperties(
            dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.run { setDimAmount(0f); setWindowAnimations(0) }
        }
        val density = LocalDensity.current
        var screen by remember { mutableStateOf(IntSize.Zero) }
        var origin by remember { mutableStateOf(Offset.Zero) }
        val ringGap = with(density) { RING_GAP.toPx() }
        // Alvo em coordenadas desta janela; áreas altas (a grade do celular) destacam só o começo.
        val edge = with(density) { EDGE.toPx() }
        val target = step?.let { tour.bounds[it.target] }
            ?.takeIf { it.width > ringGap && it.height > ringGap && screen != IntSize.Zero }
            ?.translate(-origin)
            ?.let { Rect(it.left, it.top, it.right, minOf(it.bottom, it.top + screen.height * 0.4f)) }
            ?.let { if (step.ownFocus) it.inflate(it.width * (BRAND_FOCUS_SCALE - 1f) / 2f) else it.inflate(ringGap) }
            ?.intersect(Rect(edge, edge, screen.width - edge, screen.height - edge))

        var keys by remember { mutableIntStateOf(0) }
        LaunchedEffect(step, keys) {
            if (step == null) { delay(QUIET_MS); tour.closing = false }
        }
        LaunchedEffect(step) {
            if (step == null) return@LaunchedEffect
            withTimeoutOrNull(TARGET_WAIT_MS) {
                snapshotFlow { tour.bounds[step.target] }.first { it != null && it.width > ringGap && it.height > ringGap }
            } ?: tour.skipMissing()
        }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        val hit by rememberUpdatedState(target)
        // Só vale o OK apertado aqui: o fim de um OK segurado na tela de baixo não avança o tour.
        val okDown = remember { booleanArrayOf(false) }

        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { c ->
                    screen = c.size
                    val at = IntArray(2).also { view.getLocationOnScreen(it) }
                    origin = Offset(at[0].toFloat(), at[1].toFloat())
                }
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    keys++
                    val down = e.type == KeyEventType.KeyDown
                    // Tecla segurada repete: cada toque vale um passo só.
                    val pressed = down && e.nativeKeyEvent.repeatCount == 0
                    when (e.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (pressed) okDown[0] = true
                            else if (!down && okDown[0]) { okDown[0] = false; if (hit != null) tour.next() }
                            true
                        }
                        Key.DirectionRight -> { if (pressed && hit != null) tour.next(); true }
                        Key.DirectionLeft -> { if (pressed && hit != null) tour.back(); true }
                        Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                }
                .focusable()
                .pointerInput(Unit) { detectTapGestures { at -> if (hit?.contains(at) == true) tour.next() } }
        ) {
            if (step != null) TourSpotlight(target, animations, ring = !step.ownFocus)
            if (step != null && target != null) TourBalloonLayout(target, step.beside) {
                TourBalloon(tour, step, keyNavigation)
            }
        }
    }
}

@Composable
private fun TourSpotlight(target: Rect?, animations: Boolean, ring: Boolean) {
    val pulse = if (animations) {
        rememberInfiniteTransition(label = "tour").animateFloat(
            0f, 1f, infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "pulse"
        )
    } else null
    Canvas(Modifier.fillMaxSize()) {
        val scrim = Color(0xC7000000)
        if (target == null) { drawRect(scrim); return@Canvas }
        val radius = CornerRadius((if (ring) 14.dp else 12.dp * BRAND_FOCUS_SCALE).toPx())
        drawPath(
            Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, size))
                addRoundRect(RoundRect(target, radius))
            },
            scrim
        )
        if (!ring) return@Canvas
        val p = pulse?.value ?: 1f
        val inset = 3.dp.toPx()
        val halo = target.inflate(6.dp.toPx() * p).intersect(Rect(inset, inset, size.width - inset, size.height - inset))
        drawRoundRect(
            BrandColors.Accent.copy(alpha = 0.15f + 0.35f * p), halo.topLeft, halo.size,
            CornerRadius(radius.x + 6.dp.toPx() * p), Stroke(6.dp.toPx())
        )
        drawRoundRect(BrandColors.Accent.copy(alpha = 0.45f + 0.55f * p), target.topLeft, target.size, radius, Stroke(2.5.dp.toPx()))
    }
}

/** Posiciona o balão ao redor do alvo, com a setinha apontando para ele. */
@Composable
private fun TourBalloonLayout(target: Rect, beside: Boolean, balloon: @Composable () -> Unit) {
    val insets = WindowInsets.safeDrawing
    Layout(
        content = {
            Box(Modifier.size(14.dp).rotate(45f).background(BALLOON_FILL))
            Box { balloon() }
        },
        modifier = Modifier.fillMaxSize()
    ) { (arrow, content), constraints ->
        val margin = 16.dp.toPx()
        val area = Rect(
            insets.getLeft(this, layoutDirection) + margin,
            insets.getTop(this) + margin,
            constraints.maxWidth - insets.getRight(this, layoutDirection) - margin,
            constraints.maxHeight - insets.getBottom(this) - margin
        )
        val box = content.measure(Constraints(maxWidth = area.width.toInt(), maxHeight = area.height.toInt()))
        val tip = arrow.measure(Constraints())
        val spot = placeBalloon(target, IntSize(box.width, box.height), area, 18.dp.toPx(), beside)
        val half = tip.width / 2f
        // A seta não sai dos cantos arredondados do balão.
        val pad = 14.dp.toPx() + half
        val ax = target.center.x.coerceIn(spot.offset.x + pad, spot.offset.x + box.width - pad)
        val ay = target.center.y.coerceIn(spot.offset.y + pad, spot.offset.y + box.height - pad)
        val at = when (spot.side) {
            BalloonSide.Below -> Offset(ax, spot.offset.y.toFloat())
            BalloonSide.Above -> Offset(ax, (spot.offset.y + box.height).toFloat())
            BalloonSide.Right -> Offset(spot.offset.x.toFloat(), ay)
            BalloonSide.Left -> Offset((spot.offset.x + box.width).toFloat(), ay)
            BalloonSide.Over -> null
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (at != null) tip.place((at.x - half).roundToInt(), (at.y - half).roundToInt())
            box.place(spot.offset)
        }
    }
}

@Composable
private fun TourBalloon(tour: TourState, step: TourStep, keyNavigation: Boolean) {
    val last = tour.index == tour.steps.lastIndex
    Column(
        Modifier
            .widthIn(max = 320.dp)
            .clip(BrandShapes.Lg)
            .background(BALLOON_FILL)
            // Toque no balão não conta como toque no alvo que ele possa cobrir.
            .pointerInput(Unit) { detectTapGestures {} }
            .padding(16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(step.title, style = NbrType.Section, color = BrandColors.TextPrimary, modifier = Modifier.weight(1f))
            if (tour.steps.size > 1) {
                Text("${tour.index + 1} de ${tour.steps.size}", style = NbrType.Caption, color = BrandColors.TextMuted)
            }
        }
        Text(step.body, style = NbrType.Body, color = BrandColors.TextSecondary)
        if (keyNavigation) {
            val ok = when { step.opens -> "OK abre"; last -> "OK conclui"; else -> "OK avança" }
            Text(
                listOfNotNull(ok, "◀ volta".takeIf { tour.index > 0 }, "Voltar encerra".takeIf { !last }).joinToString("  ·  "),
                style = NbrType.Caption, color = BrandColors.Accent, modifier = Modifier.padding(top = 4.dp)
            )
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (last) Box(Modifier) else Text(
                    if (tour.steps.size > 2) "Pular tour" else "Pular",
                    style = NbrType.BodyStrong, color = BrandColors.TextMuted,
                    modifier = Modifier.clip(BrandShapes.Sm).clickable(onClick = tour::end).padding(vertical = 12.dp, horizontal = 4.dp)
                )
                BrandButton(onClick = tour::next, modifier = Modifier.height(44.dp)) {
                    BrandButtonLabel(when { step.opens -> "Abrir"; last -> "Entendi"; else -> "Próximo" })
                }
            }
        }
    }
}
