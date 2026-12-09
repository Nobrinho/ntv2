@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.ntv2.app.feature.playback.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.animation.core.tween
import com.ntv2.app.core.player.MediaTrackOption
import com.ntv2.app.core.player.MediaTracksInfo
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.sp
import com.ntv2.app.core.ui.icons.NbrIcons

@Composable
internal fun PlayerSettingsOverlay(
    tracks: MediaTracksInfo,
    onOpenAudio: () -> Unit,
    onOpenSubtitle: () -> Unit,
    fillScreen: Boolean = false,
    onToggleFillScreen: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val selectedSubtitle = tracks.subtitles.firstOrNull { it.isSelected }?.label ?: "Desativadas"
    val selectedAudio = tracks.audios.firstOrNull { it.isSelected }?.label ?: "Padrão"
    val firstFocus = remember { FocusRequester() }

    BackHandler(enabled = true) { onDismiss() }

    PlayerSidePanel(onDismiss = onDismiss, focusTarget = firstFocus) {
        PanelGroupTitle("Opções")
        Column(
            modifier = Modifier.focusGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PlayerSettingsRow(
                icon = NbrIcons.Captions,
                label = "Legendas",
                value = selectedSubtitle,
                enabled = tracks.subtitles.isNotEmpty(),
                // Foco inicial na primeira linha habilitada (desabilitada não recebe foco).
                modifier = if (tracks.subtitles.isNotEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = onOpenSubtitle
            )
            PlayerSettingsRow(
                icon = NbrIcons.AudioLines,
                label = "Áudio",
                value = selectedAudio,
                enabled = tracks.audios.size > 1,
                modifier = if (tracks.subtitles.isEmpty() && tracks.audios.size > 1) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = onOpenAudio
            )
            PlayerSettingsRow(
                icon = NbrIcons.Maximize,
                label = "Preencher tela",
                value = if (fillScreen) "Ligado" else "Desligado",
                enabled = true,
                modifier = if (tracks.subtitles.isEmpty() && tracks.audios.size <= 1) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = onToggleFillScreen
            )
        }
    }
}

/**
 * Painel do player no estilo do protótipo (tela 22): em paisagem, coluna à direita com 340 de largura, altura
 * cheia, fundo surface@95%, contorno border-subtle, padding 24 e espaço 10. Em pé não cabe ao lado, então vira
 * a sheet padrão (2.13). focusTarget: alvo focado depois que o painel entra (dpad/TV), pedido com retry porque
 * o conteúdo do AnimatedVisibility só existe depois de composto.
 */
@Composable
internal fun PlayerSidePanel(
    onDismiss: () -> Unit,
    focusTarget: FocusRequester? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    if (focusTarget != null) {
        LaunchedEffect(shown) {
            if (shown) {
                repeat(12) {
                    if (runCatching { focusTarget.requestFocus() }.isSuccess) return@LaunchedEffect
                    delay(16)
                }
            }
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val side = maxWidth > maxHeight
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (side) Color(0x59000000) else Color(0xB3000000))
                .clickable(onClick = onDismiss),
            contentAlignment = if (side) Alignment.CenterEnd else Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = shown,
                enter = if (side) slideInHorizontally(tween(220)) { it } + fadeIn(tween(220))
                else slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
                exit = if (side) slideOutHorizontally { it } + fadeOut() else slideOutVertically { it } + fadeOut()
            ) {
                if (side) {
                    Column(
                        modifier = Modifier
                            .width(340.dp)
                            .fillMaxHeight()
                            .background(PlayerPanelBg)
                            .border(1.dp, com.ntv2.app.core.ui.BrandColors.BorderSubtle)
                            .clickable(onClick = {})
                            .windowInsetsPadding(
                                WindowInsets.displayCutout.only(WindowInsetsSides.End)
                            )
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = content
                    )
                } else {
                    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(com.ntv2.app.core.ui.BrandColors.Surface)
                            .border(1.dp, com.ntv2.app.core.ui.BrandColors.BorderSubtle, shape)
                            .clickable(onClick = {})
                            .navigationBarsPadding()
                            .padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 4.dp)
                                .width(40.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(com.ntv2.app.core.ui.BrandColors.Border)
                        )
                        content()
                    }
                }
            }
        }
    }
}

/** Título de grupo do painel ("Áudio", "Legendas"): 16/700 text. */
@Composable
internal fun PanelGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = com.ntv2.app.core.ui.BrandColors.TextPrimary,
        style = com.ntv2.app.core.ui.NbrType.Section.copy(fontSize = 16.sp),
        modifier = modifier.padding(top = 2.dp, bottom = 2.dp)
    )
}

@Composable
internal fun PlayerSettingsRow(
    icon: ImageVector,
    label: String,
    value: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val contentColor = if (enabled) com.ntv2.app.core.ui.BrandColors.TextPrimary else com.ntv2.app.core.ui.BrandColors.TextMuted
    val shape = RoundedCornerShape(10.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .background(if (focused) com.ntv2.app.core.ui.BrandColors.Fill else Color.Transparent)
            .border(if (focused) 2.dp else 0.dp, if (focused) com.ntv2.app.core.ui.BrandColors.Accent else Color.Transparent, shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            color = contentColor,
            style = com.ntv2.app.core.ui.NbrType.Chip,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            color = if (enabled) com.ntv2.app.core.ui.BrandColors.TextSecondary else com.ntv2.app.core.ui.BrandColors.TextMuted,
            style = com.ntv2.app.core.ui.NbrType.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp)
        )
        if (enabled) {
            Spacer(Modifier.width(6.dp))
            Icon(NbrIcons.ChevronRight, contentDescription = null, tint = com.ntv2.app.core.ui.BrandColors.TextSecondary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun TrackPickerOverlay(
    title: String,
    options: List<MediaTrackOption>,
    allowOff: Boolean,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    BackHandler(enabled = true) { onDismiss() }

    PlayerSidePanel(onDismiss = onDismiss, focusTarget = firstFocus) {
        PanelGroupTitle(title)
        Column(
            modifier = Modifier.focusGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (allowOff) {
                val noneSelected = options.none { it.isSelected }
                TrackRow(
                    label = "Desativadas",
                    selected = noneSelected,
                    modifier = Modifier.focusRequester(firstFocus),
                    onClick = { onSelect(null) }
                )
            }
            options.forEachIndexed { index, option ->
                val mod = if (!allowOff && index == 0) Modifier.focusRequester(firstFocus) else Modifier
                TrackRow(
                    label = option.label,
                    selected = option.isSelected,
                    modifier = mod,
                    onClick = { onSelect(option.id) }
                )
            }
        }
        CloseTrackPickerButton(onClick = onDismiss)
    }
}

/** "Fechar" (fora do protótipo, mantido): botão secundário em pílula. */
@Composable
internal fun CloseTrackPickerButton(onClick: () -> Unit) {
    PlayerSecondaryButton(
        label = "Fechar",
        onClick = onClick,
        height = 44.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
    )
}

/**
 * Opção do painel (tela 22): altura 40, padding 0/12, raio 10. Selecionada: fundo accent@12%, texto 13/700
 * accent e check 16. Demais: transparente, 13/500 text. Em foco (D-pad): contorno accent.
 */
@Composable
internal fun TrackRow(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val accent = com.ntv2.app.core.ui.BrandColors.Accent
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .background(
                when {
                    selected -> accent.copy(alpha = 0.12f)
                    focused -> com.ntv2.app.core.ui.BrandColors.Fill
                    else -> Color.Transparent
                }
            )
            .border(if (focused) 2.dp else 0.dp, if (focused) accent else Color.Transparent, shape)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (selected) accent else com.ntv2.app.core.ui.BrandColors.TextPrimary,
            style = com.ntv2.app.core.ui.NbrType.Chip.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(NbrIcons.Check, contentDescription = "Selecionado", tint = accent, modifier = Modifier.size(16.dp))
        }
    }
}
