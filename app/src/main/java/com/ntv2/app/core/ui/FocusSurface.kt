package com.ntv2.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Superfície clicável com o foco do D-pad do app (fundo azul claro + contorno azul). [selected] deixa o
 * contorno fixo (opção escolhida); [enabled] = false esmaece e não clica.
 */
@Composable
fun FocusSurface(
    modifier: Modifier,
    onClick: () -> Unit,
    shape: Shape,
    padding: PaddingValues,
    background: Color = Color.Transparent,
    selected: Boolean = false,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val line = when {
        focused -> BrandColors.Accent
        selected -> BrandColors.Accent.copy(alpha = 0.7f)
        else -> Color.Transparent
    }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick)
            .background(if (focused || selected) BrandColors.Accent.copy(alpha = 0.10f) else background)
            .border(if (focused || selected) 1.5.dp else 0.dp, line, shape)
            .padding(padding)
    ) { content() }
}
