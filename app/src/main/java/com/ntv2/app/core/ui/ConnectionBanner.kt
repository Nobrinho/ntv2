package com.ntv2.app.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ntv2.app.core.network.ConnectionNotice
import com.ntv2.app.core.ui.icons.NbrIcons

/** Faixa no topo de qualquer tela; não recebe foco nem toque, então não atrapalha o D-pad. */
@Composable
fun ConnectionBanner(notice: ConnectionNotice?, modifier: Modifier = Modifier) {
    // Guarda o último aviso para o texto não sumir antes do fade-out.
    var last by remember { mutableStateOf(ConnectionNotice.Offline) }
    if (notice != null) last = notice
    AnimatedVisibility(visible = notice != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        val offline = last == ConnectionNotice.Offline
        val color = if (offline) BrandColors.Warning else BrandColors.Success
        Row(
            modifier = Modifier
                .statusBarsPadding()
                .padding(12.dp)
                .clip(BrandShapes.Pill)
                .background(BrandColors.Surface)
                .border(1.dp, color, BrandShapes.Pill)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (offline) NbrIcons.WifiOff else NbrIcons.Wifi, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            Text(
                if (offline) "Sem internet. Verifique a conexão." else "Conexão restabelecida",
                style = NbrType.Secondary, color = BrandColors.TextPrimary
            )
        }
    }
}
