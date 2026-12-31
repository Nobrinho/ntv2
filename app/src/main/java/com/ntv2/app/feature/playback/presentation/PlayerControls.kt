@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.ntv2.app.feature.playback.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.ntv2.app.core.player.MediaTracksInfo
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.unit.sp
import com.ntv2.app.core.ui.icons.NbrIcons

// Controles do player: sobreposições (paisagem/retrato), barra de progresso, título, configurações e faixas.

@Composable
internal fun GestureAdjustmentOverlay(
    modifier: Modifier,
    adjustment: GestureAdjustment
) {
    val alignment = when (adjustment.target) {
        PlayerGestureTarget.Volume -> Alignment.CenterStart
        PlayerGestureTarget.Brightness -> Alignment.CenterEnd
    }
    val icon = when (adjustment.target) {
        PlayerGestureTarget.Volume -> NbrIcons.Volume2
        PlayerGestureTarget.Brightness -> NbrIcons.Sun
    }
    val fill = adjustment.percent / 100f

    Box(
        modifier = modifier.padding(horizontal = 28.dp),
        contentAlignment = alignment
    ) {
        Column(
            modifier = Modifier
                .width(48.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xB3000000))
                .border(1.dp, com.ntv2.app.core.ui.BrandColors.Border, RoundedCornerShape(6.dp))
                .padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Só ícone + barra (sem texto): o ícone já diz se é volume ou brilho.
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            Box(
                modifier = Modifier
                    .height(96.dp)
                    .width(10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(com.ntv2.app.core.ui.BrandColors.Border),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight(fill.coerceIn(0f, 1f))
                        .fillMaxWidth()
                        .background(Color.White)
                )
            }
        }
    }
}

@Composable
internal fun StreamingControlsOverlay(
    modifier: Modifier,
    title: String,
    /** "Série · Temporada 1", na linha de baixo do título; null em filme. */
    seriesLine: String?,
    year: Int?,
    animationsEnabled: Boolean,
    tracks: MediaTracksInfo,
    isPlaying: Boolean,
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    scrubberFocus: FocusRequester,
    settingsFocus: FocusRequester,
    compact: Boolean,
    isTv: Boolean,
    /** Navegação por teclas (TV ou controle/teclado no tablet): liga os atalhos de foco do D-pad. */
    keyNavigation: Boolean = isTv,
    showFullscreen: Boolean,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onInteract: () -> Unit,
    onSeek: (Long) -> Unit,
    onTapSeek: (Long) -> Unit = onSeek,
    onSeekTo: (Long) -> Unit,
    onRestart: () -> Unit,
    onToggle: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onToggleSubtitle: () -> Unit,
    onOpenSettings: () -> Unit,
    onFullscreen: () -> Unit,
    onPip: (() -> Unit)? = null,
    onCast: (() -> Unit)? = null,
    castActive: Boolean = false,
    onOpenNetwork: (() -> Unit)? = null,
    connectionReady: Boolean = true,
    /** Série com próximo episódio: substitui o botão +10s. */
    onNextEpisode: (() -> Unit)? = null
) {
    if (compact) {
        PortraitControlsOverlay(
            modifier = modifier,
            title = title,
            seriesLine = seriesLine,
            tracks = tracks,
            isPlaying = isPlaying,
            positionMs = positionMs,
            bufferedMs = bufferedMs,
            durationMs = durationMs,
            scrubberFocus = scrubberFocus,
            showFullscreen = showFullscreen,
            onBack = onBack,
            onDismiss = onDismiss,
            onInteract = onInteract,
            onSeek = onSeek,
            onTapSeek = onTapSeek,
            onSeekTo = onSeekTo,
            onRestart = onRestart,
            onToggle = onToggle,
            onOpenAudio = onOpenAudio,
            onOpenSubtitle = onOpenSubtitle,
            onToggleSubtitle = onToggleSubtitle,
            onOpenSettings = onOpenSettings,
            onFullscreen = onFullscreen,
            onPip = onPip,
            onCast = onCast,
            castActive = castActive,
            onOpenNetwork = onOpenNetwork,
            connectionReady = connectionReady
        )
        return
    }

    LandscapeControlsOverlay(
        modifier = modifier,
        title = title,
        seriesLine = seriesLine,
        year = year,
        animationsEnabled = animationsEnabled,
        tracks = tracks,
        isPlaying = isPlaying,
        positionMs = positionMs,
        bufferedMs = bufferedMs,
        durationMs = durationMs,
        scrubberFocus = scrubberFocus,
        settingsFocus = settingsFocus,
        isTv = isTv,
        keyNavigation = keyNavigation,
        showFullscreen = showFullscreen,
        onBack = onBack,
        onDismiss = onDismiss,
        onInteract = onInteract,
        onSeek = onSeek,
        onTapSeek = onTapSeek,
        onSeekTo = onSeekTo,
        onToggle = onToggle,
        onToggleSubtitle = onToggleSubtitle,
        onOpenSettings = onOpenSettings,
        onFullscreen = onFullscreen,
        onOpenAudio = onOpenAudio,
        onOpenSubtitle = onOpenSubtitle,
        onPip = onPip,
        onCast = onCast,
        castActive = castActive,
        onOpenNetwork = onOpenNetwork,
        connectionReady = connectionReady,
        onNextEpisode = onNextEpisode
    )
}

@Composable
internal fun LandscapeControlsOverlay(
    modifier: Modifier,
    title: String,
    /** "Série · Temporada 1", na linha de baixo do título; null em filme. */
    seriesLine: String?,
    year: Int?,
    animationsEnabled: Boolean,
    tracks: MediaTracksInfo,
    isPlaying: Boolean,
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    scrubberFocus: FocusRequester,
    settingsFocus: FocusRequester,
    isTv: Boolean,
    /** Navegação por teclas (TV ou controle/teclado no tablet): liga os atalhos de foco do D-pad. */
    keyNavigation: Boolean = isTv,
    showFullscreen: Boolean,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onInteract: () -> Unit,
    onSeek: (Long) -> Unit,
    onTapSeek: (Long) -> Unit = onSeek,
    onSeekTo: (Long) -> Unit,
    onToggle: () -> Unit,
    onToggleSubtitle: () -> Unit,
    onOpenSettings: () -> Unit,
    onFullscreen: () -> Unit,
    onOpenAudio: () -> Unit = {},
    onOpenSubtitle: () -> Unit = {},
    onPip: (() -> Unit)? = null,
    onCast: (() -> Unit)? = null,
    castActive: Boolean = false,
    onOpenNetwork: (() -> Unit)? = null,
    connectionReady: Boolean = true,
    onNextEpisode: (() -> Unit)? = null
) {
    // Protótipo: celular 21 (Py3N1, paisagem 844×390) e TV 11 (IwV7b).
    // Amarração de foco para o dpad da TV: barra superior <-> linha do tempo <-> botões de baixo,
    // e a linha da barra superior (Voltar -> Rede -> Legenda -> Opções).
    val topBarFocus = settingsFocus
    val closeFocus = remember { FocusRequester() }
    val netFocus = remember { FocusRequester() }
    val ccFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val ccEnabled = tracks.subtitles.isNotEmpty()
    val audioEnabled = tracks.audios.size > 1
    val settingsEnabled = audioEnabled || ccEnabled
    val meta = listOfNotNull(seriesLine, playerMetaLine(tracks)).joinToString(" · ").ifBlank { null }
    // Link horizontal explícito com D-pad (TV ou controle conectado); só toque deixa a navegação espacial.
    fun Modifier.hLink(left: FocusRequester? = null, right: FocusRequester? = null): Modifier =
        if (!keyNavigation) this else this.focusProperties {
            down = scrubberFocus
            left?.let { this.left = it }
            right?.let { this.right = it }
        }
    // Margem lateral: TV respeita a área segura de overscan (5% da largura = 48 dp no Fire TV); celular 28 dp
    // como no protótipo, somando o recorte da câmera quando ele fica na lateral.
    val tvSafeSide = com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo().tvSafeHorizontal
    val sidePadding = if (isTv) tvSafeSide else 28.dp
    // Os ícones têm área de toque maior que o desenho; a sobra sai da margem para o desenho cair no lugar do protótipo.
    val iconTouch = if (isTv) 40.dp else 38.dp
    val iconSlack = (iconTouch - 22.dp) / 2
    val textColor = com.ntv2.app.core.ui.BrandColors.TextPrimary
    val timeStyle = com.ntv2.app.core.ui.NbrType.Caption.copy(fontWeight = FontWeight.SemiBold)
    val totalStyle = com.ntv2.app.core.ui.NbrType.Caption
    Box(
        modifier = modifier
            .then(
                if (isTv) Modifier.clickable(onClick = onDismiss)
                else Modifier.tapToSeek(onTap = onDismiss, onSeek = { onTapSeek(it); onInteract() })
            )
    ) {
        // Barra superior: altura 72 (TV 90), degradê preto → transparente.
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color(if (isTv) 0xB3000000 else 0xAA000000),
                        1f to Color.Transparent
                    )
                )
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .height(if (isTv) 90.dp else 72.dp)
                .padding(start = sidePadding - if (isTv) iconSlack else 7.dp, end = sidePadding - iconSlack)
                .focusProperties { down = scrubberFocus },
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerIconButton(
                icon = NbrIcons.ChevronLeft,
                contentDescription = "Voltar",
                onClick = onBack,
                iconSize = if (isTv) 22.dp else 26.dp,
                touchSize = 40.dp,
                modifier = Modifier
                    .focusRequester(closeFocus)
                    .hLink(right = if (onOpenNetwork != null) netFocus else if (ccEnabled) ccFocus else if (settingsEnabled) topBarFocus else null)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (isTv) 3.dp else 9.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (isTv) 3.dp else 2.dp)
            ) {
                ScrollingTitle(
                    title = title,
                    year = year,
                    fontSize = if (isTv) 20.sp else 17.sp,
                    animate = animationsEnabled
                )
                if (meta != null) {
                    Text(
                        meta,
                        color = com.ntv2.app.core.ui.BrandColors.TextSecondary,
                        style = com.ntv2.app.core.ui.NbrType.Caption.copy(fontSize = 11.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (isTv) 4.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // PiP e transmissão não se aplicam à TV.
                if (!isTv) {
                    if (onPip != null) PlayerIconButton(NbrIcons.PictureInPicture2, "Picture-in-picture", onPip, touchSize = iconTouch)
                    if (onCast != null) PlayerIconButton(NbrIcons.Cast, "Transmitir", { onCast(); onInteract() }, touchSize = iconTouch, active = !castActive)
                }
                // "Info" do protótipo = painel de estado da rede e formato do vídeo.
                if (onOpenNetwork != null) {
                    PlayerIconButton(
                        NbrIcons.Info,
                        "Estado da rede",
                        { onOpenNetwork(); onInteract() },
                        touchSize = iconTouch,
                        active = connectionReady,
                        modifier = Modifier
                            .focusRequester(netFocus)
                            .hLink(left = closeFocus, right = if (ccEnabled) ccFocus else if (settingsEnabled) topBarFocus else null)
                    )
                }
                // Fora do protótipo, mantidos: ligar/desligar legenda e Opções.
                PlayerIconButton(
                    NbrIcons.Captions,
                    "Ligar ou desligar legenda",
                    { onToggleSubtitle(); onInteract() },
                    touchSize = iconTouch,
                    enabled = ccEnabled,
                    active = tracks.subtitles.any { it.isSelected },
                    modifier = Modifier
                        .focusRequester(ccFocus)
                        .hLink(left = if (onOpenNetwork != null) netFocus else closeFocus, right = if (settingsEnabled) topBarFocus else null)
                )
                // Velocidade (1x) removida temporariamente: função ainda não implementada.
                PlayerIconButton(
                    NbrIcons.Settings,
                    "Opções",
                    { onOpenSettings(); onInteract() },
                    touchSize = iconTouch,
                    enabled = settingsEnabled,
                    modifier = Modifier
                        .focusRequester(topBarFocus)
                        .hLink(left = if (ccEnabled) ccFocus else if (onOpenNetwork != null) netFocus else closeFocus)
                )
            }
        }

        // Centro (celular): voltar 10 s · play/pausa 84 · avançar 10 s, espaço 44 entre os desenhos.
        if (!isTv) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(34.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayerIconButton(
                    NbrIcons.RotateCcw,
                    "Voltar 10 segundos",
                    { onSeek(-DPAD_SEEK_MS); onInteract() },
                    iconSize = 36.dp,
                    touchSize = 56.dp
                )
                OverlayRoundButton(
                    icon = if (isPlaying) NbrIcons.PauseFilled else NbrIcons.PlayFilled,
                    contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                    size = 84.dp,
                    iconSize = 38.dp,
                    onClick = { onToggle(); onInteract() }
                )
                if (onNextEpisode != null) PlayerIconButton(
                    NbrIcons.SkipForward,
                    "Próximo episódio",
                    { onNextEpisode() },
                    iconSize = 36.dp,
                    touchSize = 56.dp
                ) else PlayerIconButton(
                    NbrIcons.RotateCw,
                    "Avançar 10 segundos",
                    { onSeek(DPAD_SEEK_MS); onInteract() },
                    iconSize = 36.dp,
                    touchSize = 56.dp
                )
            }
        }

        // Barra inferior: altura 152 (TV 160), conteúdo no fundo, degradê transparente → preto.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color(if (isTv) 0xD9000000 else 0xCC000000)
                    )
                )
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(
                    start = sidePadding,
                    end = sidePadding,
                    top = if (isTv) 52.dp else 78.dp,
                    bottom = if (isTv) 32.dp else 18.dp
                ),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(formatTime(positionMs), color = textColor, style = timeStyle, maxLines = 1)
                Scrubber(
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(scrubberFocus)
                        .focusProperties {
                            up = if (settingsEnabled) topBarFocus else closeFocus
                            if (isTv) down = playFocus
                        },
                    positionMs = positionMs,
                    bufferedMs = bufferedMs,
                    durationMs = durationMs,
                    trackHeight = if (isTv) 5.dp else 4.dp,
                    showTimeBubble = isTv,
                    onToggle = { onToggle(); onInteract() },
                    onSeek = { delta -> onSeek(delta); onInteract() },
                    onSeekTo = { position -> onSeekTo(position); onInteract() }
                )
                // Mantido o tempo restante (o protótipo mostra a duração total).
                val remaining = (durationMs - positionMs).coerceAtLeast(0L)
                Text("-${formatTime(remaining)}", color = com.ntv2.app.core.ui.BrandColors.TextSecondary, style = totalStyle, maxLines = 1)
            }
            if (isTv) {
                val upToScrubber = Modifier.focusProperties { up = scrubberFocus }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerPillButton(
                        NbrIcons.RotateCcw, "-10s", "Voltar 10 segundos",
                        { onSeek(-DPAD_SEEK_MS); onInteract() },
                        modifier = upToScrubber
                    )
                    PlayerPillButton(
                        if (isPlaying) NbrIcons.PauseFilled else NbrIcons.PlayFilled,
                        label = null,
                        contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                        onClick = { onToggle(); onInteract() },
                        primary = true,
                        modifier = Modifier.focusRequester(playFocus).then(upToScrubber)
                    )
                    if (onNextEpisode != null) PlayerPillButton(
                        NbrIcons.SkipForward, "Próximo", "Próximo episódio",
                        { onNextEpisode() },
                        modifier = upToScrubber
                    ) else PlayerPillButton(
                        NbrIcons.RotateCw, "+10s", "Avançar 10 segundos",
                        { onSeek(DPAD_SEEK_MS); onInteract() },
                        modifier = upToScrubber
                    )
                    PlayerPillButton(
                        NbrIcons.AudioLines, "Áudio", "Áudio",
                        { onOpenAudio(); onInteract() },
                        enabled = audioEnabled,
                        modifier = upToScrubber
                    )
                    PlayerPillButton(
                        NbrIcons.Captions, "Legendas", "Legendas",
                        { onOpenSubtitle(); onInteract() },
                        enabled = ccEnabled,
                        modifier = upToScrubber
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.offset(x = (-6).dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerLabeledAction(NbrIcons.AudioLines, "Áudio", { onOpenAudio(); onInteract() }, enabled = audioEnabled)
                        PlayerLabeledAction(NbrIcons.Captions, "Legendas", { onOpenSubtitle(); onInteract() }, enabled = ccEnabled)
                    }
                    if (showFullscreen) {
                        PlayerIconButton(
                            NbrIcons.Maximize,
                            "Tela cheia",
                            { onFullscreen(); onInteract() },
                            touchSize = 38.dp,
                            modifier = Modifier.offset(x = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PortraitControlsOverlay(
    modifier: Modifier,
    title: String,
    /** "Série · Temporada 1", na linha de baixo do título; null em filme. */
    seriesLine: String?,
    tracks: MediaTracksInfo,
    isPlaying: Boolean,
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    scrubberFocus: FocusRequester,
    showFullscreen: Boolean,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onInteract: () -> Unit,
    onSeek: (Long) -> Unit,
    onTapSeek: (Long) -> Unit = onSeek,
    onSeekTo: (Long) -> Unit,
    onRestart: () -> Unit,
    onToggle: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onToggleSubtitle: () -> Unit,
    onOpenSettings: () -> Unit,
    onFullscreen: () -> Unit,
    onPip: (() -> Unit)? = null,
    onCast: (() -> Unit)? = null,
    castActive: Boolean = false,
    onOpenNetwork: (() -> Unit)? = null,
    connectionReady: Boolean = true
) {
    Box(
        modifier = modifier
            .background(Color(0x33000000))
            .tapToSeek(onTap = onDismiss, onSeek = { onTapSeek(it); onInteract() })
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.36f)
                .background(Brush.verticalGradient(0f to Color(0xCC000000), 1f to Color(0x66000000)))
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.34f)
                .background(Brush.verticalGradient(0f to Color(0x66000000), 1f to Color(0xCC000000)))
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 26.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PortraitTopIcon(NbrIcons.ChevronLeft, "Voltar", onBack)
                if (onPip != null) PortraitTopIcon(NbrIcons.PictureInPicture2, "Picture-in-picture", onPip)
                if (onCast != null) PortraitTopIcon(NbrIcons.Cast, "Transmitir", { onCast(); onInteract() }, active = !castActive)
                if (onOpenNetwork != null) PortraitTopIcon(
                    NbrIcons.Globe,
                    "Estado da rede",
                    { onOpenNetwork(); onInteract() },
                    active = connectionReady
                )
                PortraitTopIcon(
                    NbrIcons.Captions,
                    "Legenda",
                    { onToggleSubtitle(); onInteract() },
                    enabled = tracks.subtitles.isNotEmpty(),
                    active = tracks.subtitles.any { it.isSelected }
                )
                // Velocidade (1x) removida temporariamente: função ainda não implementada.
                PortraitTopIcon(
                    NbrIcons.Settings,
                    "Opções",
                    { onOpenSettings(); onInteract() },
                    enabled = tracks.audios.size > 1 || tracks.subtitles.isNotEmpty()
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    color = com.ntv2.app.core.ui.BrandColors.TextPrimary,
                    // Mesmo peso do título do player no protótipo (17/700), um pouco maior em pé.
                    style = com.ntv2.app.core.ui.NbrType.SheetTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (seriesLine != null) {
                    Text(
                        seriesLine,
                        color = com.ntv2.app.core.ui.BrandColors.TextSecondary,
                        style = com.ntv2.app.core.ui.NbrType.Caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Scrubber(
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .focusRequester(scrubberFocus),
                    positionMs = positionMs,
                    bufferedMs = bufferedMs,
                    durationMs = durationMs,
                    onToggle = { onToggle(); onInteract() },
                    onSeek = { delta -> onSeek(delta); onInteract() },
                    onSeekTo = { position -> onSeekTo(position); onInteract() }
                )
                if (showFullscreen) {
                    FullscreenControlButton { onFullscreen(); onInteract() }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(formatTime(positionMs), color = com.ntv2.app.core.ui.BrandColors.TextPrimary, style = com.ntv2.app.core.ui.NbrType.Caption.copy(fontWeight = FontWeight.SemiBold))
                val remaining = (durationMs - positionMs).coerceAtLeast(0L)
                Text("-${formatTime(remaining)}", color = com.ntv2.app.core.ui.BrandColors.TextSecondary, style = com.ntv2.app.core.ui.NbrType.Caption)
            }

            Row(
                modifier = Modifier.fillMaxWidth().focusGroup(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OverlayRoundButton(
                    icon = if (isPlaying) NbrIcons.PauseFilled else NbrIcons.PlayFilled,
                    contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                    size = CENTER_PLAY_SIZE,
                    iconSize = CENTER_PLAY_ICON,
                    strong = false,
                    onClick = { onToggle(); onInteract() }
                )
            }

            if (tracks.audios.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OverlayChip(
                        icon = NbrIcons.AudioLines,
                        label = "Áudio",
                        showLabel = false
                    ) { onOpenAudio(); onInteract() }
                }
            }
        }
    }
}
