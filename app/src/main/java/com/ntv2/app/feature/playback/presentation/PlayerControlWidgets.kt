@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.ntv2.app.feature.playback.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.icons.NbrIcons

internal val CENTER_PLAY_SIZE = 64.dp
internal val CENTER_PLAY_ICON = 34.dp

/**
 * Toque simples → [onTap]; toque duplo na metade esquerda/direita → volta/avança [DPAD_SEEK_MS]
 * (substitui os botões -10/+10). Toques duplos seguidos acumulam no feedback de seek.
 */
internal fun Modifier.tapToSeek(onTap: () -> Unit, onSeek: (Long) -> Unit): Modifier = composed {
    val tap by rememberUpdatedState(onTap)
    val seek by rememberUpdatedState(onSeek)
    pointerInput(Unit) {
        detectTapGestures(
            onTap = { tap() },
            onDoubleTap = { offset -> seek(if (offset.x < size.width / 2f) -DPAD_SEEK_MS else DPAD_SEEK_MS) }
        )
    }
}

@Composable
internal fun PortraitTopIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = true,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val tint = when {
        focused -> com.ntv2.app.core.ui.BrandColors.OnCta
        !enabled -> com.ntv2.app.core.ui.BrandColors.ContentDisabled
        active -> com.ntv2.app.core.ui.BrandColors.TextPrimary
        else -> com.ntv2.app.core.ui.BrandColors.ContentDisabled
    }

    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .background(if (focused) com.ntv2.app.core.ui.BrandColors.Accent else Color.Transparent),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
internal fun FullscreenControlButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            NbrIcons.Maximize,
            contentDescription = "Tela cheia",
            tint = Color.White,
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
internal fun OverlayRoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp = 24.dp,
    strong: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            // Protótipo (tela 21): círculo branco@15% com contorno border; em foco, accent.
            .background(
                when {
                    strong -> Color(0xE6FFFFFF)
                    focused -> com.ntv2.app.core.ui.BrandColors.Accent
                    else -> PlayerGlass
                }
            )
            .border(
                width = 1.dp,
                color = if (focused) com.ntv2.app.core.ui.BrandColors.Accent else com.ntv2.app.core.ui.BrandColors.Border,
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (strong || focused) com.ntv2.app.core.ui.BrandColors.OnCta else com.ntv2.app.core.ui.BrandColors.TextPrimary,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
internal fun OverlayChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    contentDescription: String = label,
    showLabel: Boolean = true,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val tint = if (focused) Color.Black else if (enabled) Color.White else Color(0xB3FFFFFF)
    val background = when {
        focused -> Color.White
        enabled -> com.ntv2.app.core.ui.BrandColors.Border
        else -> Color(0x22000000)
    }
    val baseModifier = Modifier
        .clip(RoundedCornerShape(4.dp))
        .onFocusChanged { focused = it.isFocused }
        .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
        .background(background)
        .border(1.dp, com.ntv2.app.core.ui.BrandColors.BorderSubtle, RoundedCornerShape(4.dp))

    if (!showLabel) {
        Box(
            modifier = baseModifier.size(40.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        return
    }

    Row(
        modifier = baseModifier.padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, color = tint, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

/** Linha do tempo com buffer, progresso e knob. ← / → dão seek. */
@Composable
internal fun Scrubber(
    modifier: Modifier,
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    onSeekTo: ((Long) -> Unit)? = null,
    onToggle: (() -> Unit)? = null,
    showTimeBubble: Boolean = false,
    /** Espessura do trilho (protótipo: 4 no celular, 5 na TV). */
    trackHeight: androidx.compose.ui.unit.Dp = 4.dp
) {
    var focused by remember { mutableStateOf(false) }
    val played = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val buffered = if (durationMs > 0L) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    fun seekAt(x: Float, width: Float) {
        if (durationMs <= 0L || width <= 0f) return
        val target = ((x / width).coerceIn(0f, 1f) * durationMs).toLong()
        onSeekTo?.invoke(target)
    }
    BoxWithConstraints(
        modifier = modifier
            .height(28.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> { onSeek(-dpadSeekStep(event)); true }
                    Key.DirectionRight -> { onSeek(dpadSeekStep(event)); true }
                    Key.DirectionCenter, Key.Enter -> {
                        if (onToggle == null) false else { onToggle(); true }
                    }
                    else -> false
                }
            }
            .pointerInput(durationMs, onSeekTo) {
                if (onSeekTo != null) {
                    detectTapGestures { offset -> seekAt(offset.x, size.width.toFloat()) }
                }
            }
            .pointerInput(durationMs, onSeekTo) {
                if (onSeekTo != null) {
                    detectDragGestures { change, _ ->
                        seekAt(change.position.x, size.width.toFloat())
                        change.consume()
                    }
                }
            }
            .focusable()
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(28.dp)) {
            val w = size.width
            val cy = size.height / 2f
            // Com foco (dpad), trilho mais grosso para ser legível à distância.
            val trackH = if (focused) (trackHeight * 2).toPx() else trackHeight.toPx()
            val radius = CornerRadius(trackH / 2f, trackH / 2f)
            // Trilho: branco@20%; buffer branco@33%; assistido accent (protótipo 21 / TV 11).
            drawRoundRect(
                color = Color(0x33FFFFFF),
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(w, trackH),
                cornerRadius = radius
            )
            // Buffer
            if (buffered > 0f) {
                drawRoundRect(
                    color = Color(0x54FFFFFF),
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(w * buffered, trackH),
                    cornerRadius = radius
                )
            }
            // Reproduzido
            // Trecho assistido e marcador em azul da marca (antes branco), como as barras de progresso dos cards.
            drawRoundRect(
                color = com.ntv2.app.core.ui.BrandColors.Accent,
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(w * played, trackH),
                cornerRadius = radius
            )
            // Knob
            // O protótipo não desenha marcador; fica um pequeno (6 dp) para a área de arrastar continuar visível.
            val knobR = if (focused) 10.dp.toPx() else 6.dp.toPx()
            if (focused) {
                drawCircle(color = com.ntv2.app.core.ui.BrandColors.Accent.copy(alpha = 0.33f), radius = knobR + 6.dp.toPx(), center = Offset(w * played, cy))
            }
            drawCircle(color = com.ntv2.app.core.ui.BrandColors.Accent, radius = knobR, center = Offset(w * played, cy))
        }
        // Tempo sobre o knob enquanto a linha do tempo está focada (TV).
        if (showTimeBubble && focused) {
            val bubbleW = 96.dp
            val x = (maxWidth * played - bubbleW / 2).coerceIn(0.dp, (maxWidth - bubbleW).coerceAtLeast(0.dp))
            Text(
                text = formatTime(positionMs),
                color = com.ntv2.app.core.ui.BrandColors.OnCta,
                style = com.ntv2.app.core.ui.NbrType.Chip,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .offset(x = x, y = (-40).dp)
                    .width(bubbleW)
                    .background(com.ntv2.app.core.ui.BrandColors.Accent, RoundedCornerShape(50))
                    .padding(vertical = 4.dp)
            )
        }
    }
}
