package com.ntv2.app.feature.media.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.BrandButton
import com.ntv2.app.core.ui.BrandButtonLabel
import com.ntv2.app.core.ui.BrandButtonStyle
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.BrandShapes
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.tour.TourTarget
import com.ntv2.app.core.ui.tour.tourTarget
import com.ntv2.app.feature.settings.presentation.durationLabel

/**
 * Topo da Biblioteca: filtros (Tudo/Filmes/Séries) à esquerda; pílula do canal (abre o seletor) e
 * avatar do perfil (abre a troca) à direita. Os dois recebem foco no controle remoto, como os chips.
 */
@Composable
internal fun LibraryHeader(
    channelName: String,
    channelFocus: androidx.compose.ui.focus.FocusRequester,
    onChannelClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Celular: espaçamento menor e pílula do canal mais estreita para os filtros caberem. */
    compact: Boolean = false,
    /** Duração mínima ao lado do canal; null = sem o filtro (canal organizado). */
    minDurationMinutes: Int? = null,
    durationFocus: FocusRequester = FocusRequester.Default,
    onDurationClick: () -> Unit = {},
    filters: @Composable () -> Unit
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) { filters() }
        if (minDurationMinutes != null && channelName.isNotBlank()) {
            HeaderPill(
                if (minDurationMinutes <= 0) durationLabel(0) else "$minDurationMinutes+ min",
                Modifier.focusRequester(durationFocus), maxWidth = 140.dp, icon = NbrIcons.Timer,
                iconDescription = "Duração mínima", onClick = onDurationClick
            )
        }
        if (channelName.isNotBlank()) {
            HeaderPill(channelName, Modifier.focusRequester(channelFocus).tourTarget(TourTarget.Channel), maxWidth = if (compact) 116.dp else 180.dp, onClick = onChannelClick)
        }
        // Perfil atual (protótipo 45/66): avatar 36 dp que abre a troca de perfil; no infantil, selo violeta.
        val profiles = com.ntv2.app.core.profiles.LocalProfileActions.current
        profiles.current?.let { profile ->
            if (profile.kids) com.ntv2.app.feature.profiles.presentation.KidsBadge()
            var focused by remember { mutableStateOf(false) }
            val focus = rememberFocusFraction(focused, com.ntv2.app.core.ui.LocalAnimationsEnabled.current)
            Box(
                Modifier
                    .tourTarget(TourTarget.Profile)
                    .onFocusChanged { focused = it.isFocused }
                    .focusZoom(focus)
                    .clip(BrandShapes.Sm)
                    .clickable(onClick = profiles.openSwitcher)
                    .focusRing(focus, 10.dp, Color.Transparent)
                    .padding(3.dp)
            ) {
                com.ntv2.app.feature.profiles.presentation.ProfileAvatar(profile = profile, size = 34.dp)
                // Aviso não lido na conta: bolinha no canto, sem número (o avatar não se mexe).
                if (profiles.hasUnreadNotifications) {
                    com.ntv2.app.feature.profiles.presentation.UnreadDot(Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

/** Pílula do topo (canal, duração mínima): 36 dp, fundo translúcido, borda sutil, nome 13 semibold + seta. Foco igual aos chips. */
@Composable
private fun HeaderPill(
    name: String,
    modifier: Modifier,
    maxWidth: androidx.compose.ui.unit.Dp,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconDescription: String? = null,
    onClick: () -> Unit
) {
    val shape = BrandShapes.Pill
    var focused by remember { mutableStateOf(false) }
    val focus = rememberFocusFraction(focused, com.ntv2.app.core.ui.LocalAnimationsEnabled.current)
    Row(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusZoom(focus)
            .widthIn(max = maxWidth)
            .height(36.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .background(BrandColors.Fill)
            .focusRing(focus, 18.dp, BrandColors.BorderSubtle)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) Icon(icon, contentDescription = iconDescription, tint = BrandColors.TextSecondary, modifier = Modifier.size(14.dp))
        Text(
            name,
            style = NbrType.Chip,
            color = TEXT_PRIMARY,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Icon(NbrIcons.ChevronDown, contentDescription = null, tint = BrandColors.TextSecondary, modifier = Modifier.size(14.dp))
    }
}

/**
 * Estado "11 Biblioteca sem canal" do protótipo: ícone em círculo, título, texto e botão "Escolher canal"
 * (leva às Configurações, onde se escolhe o canal). O "Tentar novamente" que o app já tinha continua,
 * como botão secundário.
 */
@Composable
internal fun NoChannelPanel(
    onChooseChannel: () -> Unit,
    onRetry: () -> Unit,
    primaryFocus: FocusRequester,
    onLeft: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (onLeft != null && e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) {
                    onLeft(); true
                } else false
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.width(280.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(BrandColors.SurfaceAlt),
                contentAlignment = Alignment.Center
            ) {
                Icon(NbrIcons.Library, contentDescription = null, tint = BrandColors.Accent, modifier = Modifier.size(40.dp))
            }
            Text(
                "Nenhum canal selecionado",
                style = NbrType.SheetTitle.copy(fontSize = 20.sp, lineHeight = 24.sp),
                color = TEXT_PRIMARY,
                textAlign = TextAlign.Center
            )
            Text(
                "Escolha ao menos um canal em Configurações.",
                style = NbrType.Body.copy(lineHeight = 17.sp),
                color = BrandColors.TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            BrandButton(
                onClick = onChooseChannel,
                modifier = Modifier.fillMaxWidth().focusRequester(primaryFocus)
            ) { BrandButtonLabel("Escolher canal") }
            BrandButton(
                onClick = onRetry,
                style = BrandButtonStyle.Secondary,
                modifier = Modifier.fillMaxWidth()
            ) { BrandButtonLabel("Tentar novamente") }
        }
    }
}
