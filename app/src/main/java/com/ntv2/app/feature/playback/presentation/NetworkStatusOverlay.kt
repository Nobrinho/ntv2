@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.ntv2.app.feature.playback.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.ntv2.app.core.multipart.PartStatus
import com.ntv2.app.core.multipart.PartsSnapshot
import com.ntv2.app.core.player.MediaTracksInfo
import com.ntv2.app.core.player.PlaybackState
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.core.ui.icons.NbrIcons

/**
 * Painel "Estado da rede" (aberto pelo ícone da barra de controles). Como o app faz streaming via
 * Telegram (TDLib), e não P2P, no lugar de "Pares" mostra o estado real da conexão e o buffer à
 * frente. Todos os dados já existem no snapshot do player + o sinal de conexão do TDLib.
 */
@Composable
internal fun NetworkStatusOverlay(
    speedBytesPerSec: Long,
    downloadedBytes: Long,
    expectedBytes: Long?,
    positionMs: () -> Long,
    bufferedMs: Long,
    playbackState: PlaybackState,
    connectionReady: Boolean,
    fileName: String?,
    fileId: Int,
    onDismiss: () -> Unit,
    /** Vídeo dividido em partes: mostra a parte atual, o que há à frente e o mapa das partes. */
    parts: PartsSnapshot? = null,
    /** Formato real do vídeo e do áudio em uso (lido pelo ExoPlayer). */
    tracks: MediaTracksInfo = MediaTracksInfo(),
    /** Episódio de série; null = filme. */
    episode: com.ntv2.app.feature.media.domain.EpisodeInfo? = null,
    /** Há um próximo episódio já localizado para o autoplay. */
    nextReady: Boolean = false
) {
    BackHandler(enabled = true) { onDismiss() }

    val connectionColor = if (connectionReady) BrandColors.Accent else BrandColors.Warning
    val connectionLabel = if (connectionReady) "Conectado" else "Reconectando…"
    val stateLabel = when (playbackState) {
        PlaybackState.Ready -> "Reproduzindo"
        PlaybackState.Buffering, PlaybackState.Preparing -> "Armazenando buffer"
        PlaybackState.Paused -> "Pausado"
        else -> "—"
    }
    val bufferAheadMs = (bufferedMs - positionMs()).coerceAtLeast(0L)
    val loaded = parts?.downloadedBytes ?: downloadedBytes
    val total = parts?.totalBytes ?: expectedBytes ?: 0L

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(12.dp)
                .widthIn(max = 340.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(PlayerPanelBg)
                .border(1.dp, BrandColors.BorderSubtle, RoundedCornerShape(20.dp))
                .clickable(onClick = {})
                // Celular deitado: com partes e próximo episódio o painel pode passar da altura da tela.
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            // Mesmo cartão dos avisos do player (protótipo 24): surface@95%, raio 20, padding 20.
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Cabeçalho: ícone pequeno + título, inline (sem o círculo grande).
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    NbrIcons.Info,
                    contentDescription = null,
                    tint = BrandColors.Accent,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    "Estado da rede",
                    color = BrandColors.TextPrimary,
                    style = NbrType.Section
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(connectionColor))
                Text(
                    "  $connectionLabel · $stateLabel",
                    color = BrandColors.TextSecondary,
                    style = NbrType.Caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // 0 B/s fora do carregamento = download parado de propósito (buffer basta), não falha.
            val waiting = speedBytesPerSec <= 0L && playbackState != PlaybackState.Buffering && playbackState != PlaybackState.Preparing
            InfoLine("Velocidade", if (waiting) "em espera" else formatSpeed(speedBytesPerSec))
            InfoLine("Buffer", "${bufferAheadMs / 1000} s")

            if (episode != null) {
                Text(
                    "${episode.seriesTitle} · ${episode.shortLine}",
                    color = BrandColors.TextPrimary,
                    style = NbrType.Caption,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            InfoLine(if (episode != null) "Episódio inteiro" else "Filme inteiro", PartsTexts.loadedText(loaded, total))
            if (parts != null) {
                PartsMap(parts)
                InfoLine(
                    "Parte ${parts.currentPartNumber} de ${parts.partCount}",
                    "${formatBytes(parts.currentPartDownloaded)} / ${formatBytes(parts.currentPartSize)}"
                )
                InfoLine("À frente", if (parts.aheadBytes > 0L) formatBytes(parts.aheadBytes) else "—")
            } else if (total > 0L) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(BrandColors.BorderSubtle)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((loaded.toFloat() / total).coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(BrandColors.Accent)
                    )
                }
            }
            if (nextReady) InfoLine("Próximo episódio", "pronto")

            VideoInfoTexts.videoLine(tracks)?.let { InfoBlock("Vídeo", it) }
            VideoInfoTexts.audioLine(tracks)?.let { InfoBlock("Áudio", it) }

            Text(
                fileName ?: "arquivo #$fileId",
                color = BrandColors.TextMuted,
                style = NbrType.Caption.copy(fontSize = 11.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Rótulo pequeno e o valor embaixo, em até duas linhas (formatos longos não cabem ao lado do rótulo). */
@Composable
private fun InfoBlock(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, color = BrandColors.TextMuted, style = NbrType.Caption.copy(fontSize = 11.sp))
        Text(value, color = BrandColors.TextPrimary, style = NbrType.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = BrandColors.TextSecondary, style = NbrType.Caption)
        Text(
            value,
            color = BrandColors.TextPrimary,
            style = NbrType.Caption,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** "624 KB/s", "1,4 MB/s". Reusa o formatador de bytes do player. */
internal fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"


/**
 * Mapa das partes do vídeo: uma célula por parte (agrupadas se forem muitas), com a atual em destaque.
 * Legenda curta embaixo para ninguém precisar adivinhar as cores.
 */
@Composable
private fun PartsMap(parts: PartsSnapshot) {
    val accent = BrandColors.Accent
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            parts.groupedCells().forEach { cell ->
                val color = when (cell.status) {
                    PartStatus.WATCHED -> accent.copy(alpha = 0.35f)
                    PartStatus.CURRENT -> Color.White
                    PartStatus.DOWNLOADED -> accent
                    PartStatus.PARTIAL -> accent.copy(alpha = 0.25f + 0.5f * cell.fraction)
                    PartStatus.PENDING -> BrandColors.BorderSubtle
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .size(width = 1.dp, height = 9.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(color)
                )
            }
        }
        Text(
            "branca = lendo · azul = baixada · apagada = já assistida",
            color = BrandColors.TextMuted,
            style = NbrType.Caption.copy(fontSize = 10.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
