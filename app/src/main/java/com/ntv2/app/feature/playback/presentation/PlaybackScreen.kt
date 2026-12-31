@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.ntv2.app.feature.playback.presentation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.ntv2.app.feature.media.domain.activeAt
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.animation.core.tween
import com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo
import com.ntv2.app.core.player.PlaybackState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal const val DPAD_SEEK_MS = 10_000L
internal const val CONTROLS_TIMEOUT_MS = 6_000L
internal const val GESTURE_ADJUSTMENT_TIMEOUT_MS = 900L
// Seek do dpad é acumulado e só aplicado ao player após essa pausa sem teclas.
internal const val SEEK_COMMIT_DELAY_MS = 500L
internal const val BACK_EXIT_WINDOW_MS = 2_000L

/** Passo do seek do dpad com aceleração conforme a tecla é segurada (repetições). */
internal fun dpadSeekStep(event: KeyEvent): Long {
    val repeat = event.nativeKeyEvent.repeatCount
    return when {
        repeat < 10 -> DPAD_SEEK_MS
        repeat < 30 -> 30_000L
        else -> 60_000L
    }
}

internal enum class TrackPicker { Audio, Subtitle, Settings }
internal enum class PlayerGestureTarget { Volume, Brightness }

internal data class GestureAdjustment(
    val target: PlayerGestureTarget,
    val percent: Int
)

/** Players na composição (na troca de episódio, dois por um instante). Só a thread principal mexe. */
private var immersivePlayers = 0

@OptIn(UnstableApi::class)
@Composable
fun PlaybackScreen(
    mediaId: String,
    fileId: Int,
    title: String,
    channelName: String,
    durationSeconds: Int,
    fileName: String?,
    thumbnailPath: String?,
    viewModel: PlayerScreenViewModel,
    onBack: () -> Unit,
    onPlayNext: (com.ntv2.app.feature.media.domain.UpNextEpisode) -> Unit = {},
    // Configurações: "Animações" (luz pulsante + fade) e a variante da iluminação da capa.
    animationsEnabled: Boolean = true,
    nativeBlurGlow: Boolean = true
) {
    val fullState = viewModel.uiState.collectAsStateWithLifecycle()
    // O download muda bytes/velocidade 2x por segundo: a tela toda só recompõe quando muda outra coisa.
    // Quem mostra os bytes (painel de rede) lê fullState.
    val state by remember {
        derivedStateOf {
            val s = fullState.value
            s.copy(
                networkSpeedBytesPerSec = 0L,
                snapshot = s.snapshot.copy(downloadedBytes = 0L, progressBytes = 0L, stallBytes = 0L, parts = null)
            )
        }
    }
    // No Android < 8 os pixels das capas ficam no heap Java, junto do buffer do ExoPlayer: ao entrar
    // no player, devolve metade do cache de capas (a grade não está visível).
    val trimContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        runCatching {
            coil.Coil.imageLoader(trimContext).memoryCache
                ?.trimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val videoFocusRequester = remember { FocusRequester() }
    val scrubberFocus = remember { FocusRequester() }
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val activity = context.findActivity()
    val view = LocalView.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val adaptive = rememberAdaptiveLayoutInfo()
    val videoIsFullscreen = !(adaptive.usePhoneLayout && adaptive.isPortrait)
    val compactControls = adaptive.usePhoneLayout && adaptive.isPortrait
    val videoHeightDp = if (adaptive.usePhoneLayout && adaptive.isPortrait) {
        configuration.screenHeightDp.dp
    } else {
        configuration.screenHeightDp.dp
    }

    // Modo de saída da TV conforme o vídeo (ver DisplayModeChooser):
    //  - vídeo 4K e TV aceita 4K na cadência dele: sai em 4K (o Fire TV não reduz cada quadro p/ 1080p);
    //  - VP9 no AFTKM: casa a cadência (bloqueios do compositor com 23,976 fps em 59,94 Hz).
    // Só em TV; celulares não trocam o modo da tela.
    // Guarda o último vídeo conhecido: num retry as faixas zeram por um instante, e trocar o modo
    // da TV (4K ↔ 1080p) a cada retry deixaria a tela preta por alguns segundos.
    val tracks = state.snapshot.tracks
    // Só os campos de vídeo: trocar áudio/legenda não pode disparar troca de modo da TV.
    var displayVideo by remember { mutableStateOf<DisplayVideo?>(null) }
    LaunchedEffect(tracks.videoFrameRate, tracks.videoWidth, tracks.videoHeight, tracks.videoMimeType) {
        if (tracks.videoFrameRate > 0f) {
            displayVideo = DisplayVideo(tracks.videoWidth, tracks.videoHeight, tracks.videoFrameRate, tracks.videoMimeType)
        }
    }
    DisposableEffect(activity, displayVideo) {
        val window = activity?.window
        val originalModeId = window?.attributes?.preferredDisplayModeId ?: 0
        val video = displayVideo
        val videoFrameRate = video?.frameRate ?: 0f
        val videoMimeType = video?.mimeType
        val videoWidth = video?.width ?: 0
        val videoHeight = video?.height ?: 0
        if (window != null && adaptive.isTv && videoFrameRate > 0f) {
            val matchFrameRate = Build.MANUFACTURER.equals("Amazon", ignoreCase = true) &&
                Build.MODEL.equals("AFTKM", ignoreCase = true) &&
                videoMimeType == MimeTypes.VIDEO_VP9
            @Suppress("DEPRECATION")
            val display = activity.windowManager.defaultDisplay
            fun android.view.Display.Mode.spec() =
                DisplayModeSpec(modeId, physicalWidth, physicalHeight, refreshRate)
            val current = display.mode.spec()
            val best = DisplayModeChooser.choose(
                current = current,
                supported = display.supportedModes.map { it.spec() },
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                videoFrameRate = videoFrameRate,
                matchFrameRate = matchFrameRate
            )
            if (best != null) {
                window.attributes = window.attributes.apply { preferredDisplayModeId = best.id }
                android.util.Log.i(
                    "NtvPlayer",
                    "modo da tela: ${current.width}x${current.height}@${current.refreshRate}Hz → " +
                        "${best.width}x${best.height}@${best.refreshRate}Hz para vídeo " +
                        "${videoWidth}x$videoHeight@${videoFrameRate}fps ($videoMimeType)"
                )
            }
        }
        onDispose {
            if (window != null && window.attributes.preferredDisplayModeId != originalModeId) {
                window.attributes = window.attributes.apply { preferredDisplayModeId = originalModeId }
            }
        }
    }

    DisposableEffect(activity, view) {
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness
        if (window != null) {
            immersivePlayers++
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, view).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }

        onDispose {
            if (window != null) {
                originalBrightness?.let { brightness ->
                    window.attributes = window.attributes.apply {
                        screenBrightness = brightness
                    }
                }
                // Próximo episódio: o player novo já escondeu as barras quando este sai; só o último as devolve.
                if (--immersivePlayers == 0) WindowCompat.getInsetsController(window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
                // O app inteiro é edge-to-edge (MainActivity): ao sair do player não volta a encaixar nas barras.
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Mantém a tela ligada durante a reprodução (evita o protetor de tela do Fire TV).
    val keepScreenOn = !state.isPlaceholderMode && state.snapshot.isPlaying
    DisposableEffect(keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(mediaId, fileId) {
        viewModel.onAction(
            PlayerScreenAction.Prepare(
                mediaId = mediaId,
                fileId = fileId,
                title = title,
                channelName = channelName,
                durationSeconds = durationSeconds,
                fileName = fileName,
                thumbnailPath = thumbnailPath
            )
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onAction(PlayerScreenAction.OnAppStop)
                Lifecycle.Event.ON_RESUME -> viewModel.onAction(PlayerScreenAction.OnAppResume)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onAction(PlayerScreenAction.Release)
        }
    }

    // Ticker de posição (o ExoPlayer só pode ser lido na Main; o snapshot não atualiza a cada segundo).
    var positionMs by remember { mutableStateOf(0L) }
    // O snapshot só traz o buffer nas trocas de estado: lido aqui junto da posição para não ficar parado.
    var liveBufferedMs by remember { mutableStateOf(0L) }
    var durationMs by remember(durationSeconds) { mutableStateOf(durationSeconds * 1000L) }

    // Barra de controles estilo TV (abas + linha de tempo + ícones). Aparece ao interagir e some
    // sozinha após alguns segundos durante a reprodução; permanece visível quando pausado.
    var controlsVisible by remember { mutableStateOf(false) }
    var controlsNonce by remember { mutableStateOf(0) }

    // Picture-in-picture (celular): armado enquanto toca; na janelinha só o vídeo aparece.
    val pipSupported = remember(activity) { !adaptive.isTv && PlayerPip.isSupported(activity) }
    var inPip by remember {
        mutableStateOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true)
    }
    DisposableEffect(activity) {
        val component = activity as? androidx.activity.ComponentActivity
        val listener = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> {
            inPip = it.isInPictureInPictureMode
        }
        component?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { component?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    val pipArmed = pipSupported && !state.isPlaceholderMode && state.snapshot.isPlaying && state.loadError == null &&
        state.castingTo == null
    LaunchedEffect(pipArmed, state.snapshot.tracks.videoWidth, state.snapshot.tracks.videoHeight) {
        if (pipSupported) {
            PlayerPip.update(activity, pipArmed, state.snapshot.tracks.videoWidth, state.snapshot.tracks.videoHeight)
        }
    }
    DisposableEffect(Unit) {
        onDispose { if (pipSupported) PlayerPip.update(activity, armed = false, videoWidth = 0, videoHeight = 0) }
    }
    fun reveal() {
        if (state.isPlaceholderMode) return
        controlsVisible = true
        controlsNonce++
    }
    LaunchedEffect(controlsVisible) {
        if (controlsVisible) runCatching { scrubberFocus.requestFocus() }
        else runCatching { videoFocusRequester.requestFocus() }
    }
    LaunchedEffect(controlsNonce, controlsVisible, state.snapshot.isPlaying) {
        if (controlsVisible && state.snapshot.isPlaying) {
            delay(CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }
    // Foco inicial no vídeo.
    LaunchedEffect(Unit) { runCatching { videoFocusRequester.requestFocus() } }
    // Fechou a tela de erro (Tentar novamente): o foco volta ao vídeo para o D-pad seguir funcionando.
    val hasLoadError = state.loadError != null
    LaunchedEffect(hasLoadError) {
        if (!hasLoadError) runCatching { videoFocusRequester.requestFocus() }
    }

    // Feedback central de seek (segundos acumulados na "rajada" de ← / →); some após ~1s.
    var seekFeedbackMs by remember { mutableStateOf(0L) }
    var seekNonce by remember { mutableStateOf(0) }
    // Alvo do seek em andamento (rajada de ← / →); aplicado ao player após SEEK_COMMIT_DELAY_MS.
    var pendingSeekMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(seekNonce) {
        if (seekNonce > 0) {
            delay(SEEK_COMMIT_DELAY_MS)
            pendingSeekMs?.let { target ->
                viewModel.onAction(PlayerScreenAction.SeekTo(target))
                positionMs = target
            }
            pendingSeekMs = null
            delay(400)
            seekFeedbackMs = 0L
        }
    }
    // Função, não valor: a posição muda 2x/s e só quem desenha o tempo deve ler (e recompor).
    fun displayPositionMs() = pendingSeekMs ?: positionMs

    // "Voltar" duas vezes para sair (TV), quando os controles estão ocultos.
    var backArmed by remember { mutableStateOf(false) }
    LaunchedEffect(backArmed) {
        if (backArmed) {
            delay(BACK_EXIT_WINDOW_MS)
            backArmed = false
        }
    }

    // Painel "Estado da rede" aberto sobre o player.
    var showNetworkPanel by remember { mutableStateOf(false) }
    LaunchedEffect(showNetworkPanel) { viewModel.onNetworkPanelVisible(showNetworkPanel) }

    // O ticker só roda quando a posição aparece (controles, painel de rede ou transmitindo). Antes
    // rodava sempre e recompunha a tela inteira 2x/s durante o filme — pesava no Fire TV.
    val positionShown = controlsVisible || showNetworkPanel || state.castingTo != null
    LaunchedEffect(state.isPlaceholderMode, positionShown) {
        while (positionShown) {
            val current = viewModel.uiState.value
            if (current.castingTo != null) {
                // Transmitindo: a posição vem do Chromecast (o player local está parado).
                positionMs = current.snapshot.currentPositionMs
            } else viewModel.player?.let { p ->
                positionMs = p.currentPosition.coerceAtLeast(0L)
                liveBufferedMs = p.bufferedPosition.coerceAtLeast(0L)
                if (p.duration > 0L) durationMs = p.duration
            }
            delay(500)
        }
    }
    // Seletor de faixa (legenda) aberto sobre o player.
    var trackPicker by remember { mutableStateOf<TrackPicker?>(null) }
    LaunchedEffect(inPip) {
        if (inPip) {
            controlsVisible = false
            trackPicker = null
        }
    }
    // Sub-seletor (áudio/legenda) aberto a partir de Opções: Voltar retorna para Opções.
    var pickerFromSettings by remember { mutableStateOf(false) }
    // Preencher tela: corta as bordas pretas (como o zoom do YouTube). Pinça no celular, opção no painel.
    var fillScreen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Ao fechar o modal, devolve o foco ao botão Opções (ou à linha do tempo, se indisponível).
    val settingsFocus = remember { FocusRequester() }
    LaunchedEffect(trackPicker) {
        if (trackPicker == null && controlsVisible) {
            if (runCatching { settingsFocus.requestFocus() }.isFailure) {
                runCatching { scrubberFocus.requestFocus() }
            }
        }
    }

    // Gestos verticais em tela cheia: esquerda controla volume, direita controla brilho.
    var gestureAdjustment by remember { mutableStateOf<GestureAdjustment?>(null) }
    var gestureNonce by remember { mutableStateOf(0) }
    var activeGestureTarget by remember { mutableStateOf<PlayerGestureTarget?>(null) }
    var gestureVolumeLevel by remember { mutableStateOf(0f) }
    var gestureBrightnessLevel by remember { mutableStateOf(0.5f) }
    LaunchedEffect(gestureNonce) {
        if (gestureNonce > 0) {
            delay(GESTURE_ADJUSTMENT_TIMEOUT_MS)
            gestureAdjustment = null
        }
    }

    fun showGestureAdjustment(target: PlayerGestureTarget, percent: Int) {
        gestureAdjustment = GestureAdjustment(target, percent.coerceIn(0, 100))
        gestureNonce++
    }

    fun startVerticalAdjustment(x: Float, width: Float) {
        if (state.isPlaceholderMode || !videoIsFullscreen || controlsVisible || width <= 0f) return
        val target = if (x < width / 2f) PlayerGestureTarget.Volume else PlayerGestureTarget.Brightness
        activeGestureTarget = target
        when (target) {
            PlayerGestureTarget.Volume -> {
                val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                gestureVolumeLevel = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                showGestureAdjustment(
                    target = target,
                    percent = ((gestureVolumeLevel / maxVolume) * 100f).roundToInt()
                )
            }
            PlayerGestureTarget.Brightness -> {
                gestureBrightnessLevel = activity?.window?.attributes?.screenBrightness
                    ?.takeIf { it >= 0f }
                    ?: 0.5f
                showGestureAdjustment(
                    target = target,
                    percent = (gestureBrightnessLevel * 100f).roundToInt()
                )
            }
        }
    }

    fun adjustVerticalGesture(deltaY: Float, height: Float) {
        val target = activeGestureTarget ?: return
        if (height <= 0f) return
        val fractionDelta = -deltaY / height
        when (target) {
            PlayerGestureTarget.Volume -> {
                val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                gestureVolumeLevel = (gestureVolumeLevel + fractionDelta * maxVolume * 1.35f)
                    .coerceIn(0f, maxVolume.toFloat())
                val newVolume = gestureVolumeLevel.roundToInt().coerceIn(0, maxVolume)
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVolume, 0)
                showGestureAdjustment(target, ((newVolume.toFloat() / maxVolume) * 100f).roundToInt())
            }
            PlayerGestureTarget.Brightness -> {
                gestureBrightnessLevel = (gestureBrightnessLevel + fractionDelta * 1.15f)
                    .coerceIn(0.05f, 1f)
                activity?.window?.let { window ->
                    window.attributes = window.attributes.apply {
                        screenBrightness = gestureBrightnessLevel
                    }
                }
                showGestureAdjustment(target, (gestureBrightnessLevel * 100f).roundToInt())
            }
        }
    }

    fun finishVerticalAdjustment() {
        activeGestureTarget = null
    }

    var tapSeekFeedback by remember { mutableStateOf<TapSeekFeedback?>(null) }
    LaunchedEffect(tapSeekFeedback?.nonce) {
        if (tapSeekFeedback != null) {
            delay(TAP_SEEK_FEEDBACK_MS)
            tapSeekFeedback = null
        }
    }

    fun seekBy(delta: Long) {
        if (state.isPlaceholderMode) return
        val base = pendingSeekMs ?: (if (state.castingTo != null) positionMs else viewModel.player?.currentPosition) ?: positionMs
        val max = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        val target = (base + delta).coerceIn(0L, max)
        seekFeedbackMs += target - base
        pendingSeekMs = target
        seekNonce++
        controlsNonce++
    }

    // Toque duplo (celular): mostra na lateral tocada quanto voltou/avançou; toques seguidos no
    // mesmo lado somam (10s, 20s, 30s…) enquanto o indicador está na tela.
    fun tapSeek(delta: Long) {
        if (state.isPlaceholderMode) return
        seekBy(delta)
        val forward = delta > 0
        val previous = tapSeekFeedback?.takeIf { it.forward == forward }
        tapSeekFeedback = TapSeekFeedback(
            forward = forward,
            totalMs = (previous?.totalMs ?: 0L) + kotlin.math.abs(delta),
            nonce = (tapSeekFeedback?.nonce ?: 0) + 1
        )
    }

    fun seekTo(position: Long) {
        if (state.isPlaceholderMode) return
        pendingSeekMs = null
        viewModel.onAction(PlayerScreenAction.SeekTo(position))
        positionMs = position
        controlsNonce++
    }

    fun togglePlay() {
        if (state.isPlaceholderMode) return
        viewModel.onAction(
            if (state.snapshot.isPlaying) PlayerScreenAction.Pause else PlayerScreenAction.Play
        )
    }

    // Back fecha a barra de controles em vez de sair, quando ela está visível.
    BackHandler(enabled = controlsVisible) { controlsVisible = false }
    // Voltar duas vezes para sair: com controle remoto/teclado é fácil apertar Voltar sem querer
    // (TV ou tablet com controle). Só toque sai direto, como num app de celular.
    BackHandler(enabled = adaptive.hasKeyNavigation && !controlsVisible && trackPicker == null) {
        if (backArmed) onBack() else backArmed = true
    }
    // Com a tela de erro aberta, Voltar sai do player direto.
    BackHandler(enabled = state.loadError != null) { onBack() }

    // Vídeo terminou: fecha o player e volta aos Detalhes.
    val ended = (!state.isPlaceholderMode && state.snapshot.state == PlaybackState.Ended) || state.castEnded
    // Pular abertura/resumo: ticker próprio (1x/s, só em episódio com tempos), porque o da posição só
    // roda com os controles abertos. Só recompõe quando o trecho muda.
    var activeSkip by remember { mutableStateOf<com.ntv2.app.feature.media.domain.SkipSegment?>(null) }
    // Trecho que acabou de sumir e quando: um OK nesse instante pula em vez de pausar.
    var lastSkip by remember { mutableStateOf<Pair<com.ntv2.app.feature.media.domain.SkipSegment, Long>?>(null) }
    // Só se ainda estiver antes do fim: quem já passou do trecho (avançou na mão) pausa normalmente.
    fun skipNow() = activeSkip ?: lastSkip?.takeIf {
        android.os.SystemClock.uptimeMillis() - it.second < SKIP_GRACE_MS &&
            (viewModel.player?.currentPosition ?: Long.MAX_VALUE) < it.first.endMs
    }?.first
    LaunchedEffect(state.skip, state.isPlaceholderMode, state.castingTo) {
        activeSkip = null
        if (state.skip.isEmpty() || state.isPlaceholderMode || state.castingTo != null) return@LaunchedEffect
        while (true) {
            val position = viewModel.player?.currentPosition ?: 0L
            val segment = state.skip.activeAt(position)
            if (segment != activeSkip) {
                if (segment == null) activeSkip?.let { lastSkip = it to android.os.SystemClock.uptimeMillis() }
                activeSkip = segment
            }
            delay(1_000L)
        }
    }
    fun skipSegment() {
        val segment = skipNow() ?: return
        activeSkip = null
        lastSkip = null
        seekTo(segment.endMs)
    }

    // Ao terminar: se há próximo episódio, a UpNextOverlay assume (autoplay/escolha); senão, volta.
    LaunchedEffect(ended, state.upNext) { if (ended && state.upNext == null) onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // Qualquer tecla com os controles visíveis reinicia o timer de ocultar.
                if (controlsVisible) controlsNonce++
                if (event.key != Key.Back) backArmed = false
                // Com o "Pular" na tela e os controles fechados, o OK pula (como nos streamings).
                if (skipNow() != null && !controlsVisible && trackPicker == null &&
                    (event.key == Key.DirectionCenter || event.key == Key.Enter)
                ) {
                    skipSegment()
                    return@onPreviewKeyEvent true
                }
                // Teclas de mídia do controle remoto.
                when (event.key) {
                    Key.MediaPlayPause -> { togglePlay(); reveal(); true }
                    Key.MediaPlay -> {
                        if (!state.snapshot.isPlaying) togglePlay()
                        reveal(); true
                    }
                    Key.MediaPause -> {
                        if (state.snapshot.isPlaying) togglePlay()
                        reveal(); true
                    }
                    Key.MediaFastForward -> { seekBy(dpadSeekStep(event)); reveal(); true }
                    Key.MediaRewind -> { seekBy(-dpadSeekStep(event)); reveal(); true }
                    else -> false
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(videoHeightDp)
            ) {
                VideoSurface(
                    modifier = Modifier.fillMaxSize(),
                    focusRequester = videoFocusRequester,
                    isPlaceholderMode = state.isPlaceholderMode,
                    thumbnailPath = state.thumbnailPath,
                    logoPath = state.details?.logoPath,
                    title = state.title,
                    playbackState = state.snapshot.state,
                    player = { viewModel.player },
                    // Com os controles visíveis a linha do tempo já mostra o alvo; evita sobrepor o play.
                    seekFeedbackMs = if (controlsVisible) 0L else seekFeedbackMs,
                    animationsEnabled = animationsEnabled,
                    nativeBlurGlow = nativeBlurGlow,
                    verticalAdjustmentEnabled = videoIsFullscreen && !controlsVisible,
                    controlsVisible = controlsVisible,
                    isTv = adaptive.isTv,
                    fillScreen = fillScreen,
                    onFillScreenChange = { fillScreen = it },
                    onReveal = { reveal() },
                    onSeek = { delta -> seekBy(delta); reveal() },
                    onTapSeek = { delta -> tapSeek(delta) },
                    onToggle = { togglePlay(); reveal() },
                    onVerticalAdjustmentStart = ::startVerticalAdjustment,
                    onVerticalAdjustment = ::adjustVerticalGesture,
                    onVerticalAdjustmentEnd = ::finishVerticalAdjustment
                )

                tapSeekFeedback?.let { feedback ->
                    TapSeekIndicator(feedback = feedback, modifier = Modifier.fillMaxSize())
                }

                // Transmitindo: no lugar do vídeo, a capa + "Transmitindo para…" (controles por cima).
                state.castingTo?.let { device ->
                    CastingOverlay(
                        deviceName = device,
                        connecting = state.castConnecting,
                        posterPath = state.thumbnailPath,
                        onStop = { viewModel.stopCastingByUser() },
                        onReveal = { reveal() },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                gestureAdjustment?.let { adjustment ->
                    GestureAdjustmentOverlay(
                        modifier = Modifier.fillMaxSize(),
                        adjustment = adjustment
                    )
                }

                // Aparecer/sumir dos controles com fade (ligado ao toggle "Animações" das configurações).
                val controlsOverlay: @Composable () -> Unit = {
                    StreamingControlsOverlay(
                        modifier = Modifier.fillMaxSize(),
                        title = state.episode?.titleLine(state.title) ?: state.title,
                        seriesLine = state.episode?.seriesLine,
                        year = if (state.episode == null) titleYear(state.title, state.details?.year, state.fileName) else null,
                        animationsEnabled = animationsEnabled,
                        tracks = state.snapshot.tracks,
                        isPlaying = state.snapshot.isPlaying,
                        positionMs = displayPositionMs(),
                        bufferedMs = (liveBufferedMs.takeIf { it > 0L } ?: state.snapshot.bufferedPositionMs),
                        durationMs = durationMs,
                        scrubberFocus = scrubberFocus,
                        settingsFocus = settingsFocus,
                        compact = compactControls,
                        isTv = adaptive.isTv,
                        keyNavigation = adaptive.hasKeyNavigation,
                        showFullscreen = compactControls,
                        onBack = onBack,
                        onDismiss = { controlsVisible = false },
                        onInteract = { controlsNonce++ },
                        onSeek = { delta -> seekBy(delta) },
                        onTapSeek = { delta -> tapSeek(delta) },
                        onSeekTo = { position -> seekTo(position) },
                        onRestart = { seekBy(-displayPositionMs()) },
                        onToggle = { togglePlay(); controlsNonce++ },
                        onOpenAudio = { pickerFromSettings = false; trackPicker = TrackPicker.Audio },
                        onOpenSubtitle = { pickerFromSettings = false; trackPicker = TrackPicker.Subtitle },
                        onToggleSubtitle = {
                            val subtitles = state.snapshot.tracks.subtitles
                            if (subtitles.isNotEmpty()) {
                                val selected = subtitles.firstOrNull { it.isSelected }
                                viewModel.onAction(PlayerScreenAction.SelectSubtitle(if (selected == null) subtitles.first().id else null))
                                controlsNonce++
                            }
                        },
                        onOpenSettings = { trackPicker = TrackPicker.Settings },
                        onFullscreen = {
                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            controlsNonce++
                        },
                        onPip = if (pipSupported && state.castingTo == null) ({ PlayerPip.enter(activity) }) else null,
                        onCast = if (state.castAvailable && !adaptive.isTv) ({ activity?.let { viewModel.openCastPicker(it) } }) else null,
                        castActive = state.castingTo != null,
                        onOpenNetwork = { showNetworkPanel = true; controlsNonce++ },
                        connectionReady = state.connectionReady,
                        onNextEpisode = state.nextEpisode
                            ?.takeIf { state.castingTo == null }
                            ?.let { next -> { onPlayNext(next) } }
                    )
                }
                if (inPip) {
                    // Janelinha do PiP: sem controles (o sistema oferece play/fechar).
                } else if (animationsEnabled) {
                    // FQN: dentro do Column externo o Kotlin escolheria ColumnScope.AnimatedVisibility.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = controlsVisible,
                        enter = fadeIn(tween(CONTROLS_FADE_IN_MS)),
                        exit = fadeOut(tween(CONTROLS_FADE_OUT_MS))
                    ) { controlsOverlay() }
                } else if (controlsVisible) {
                    controlsOverlay()
                }
            }
        }

        if (backArmed) {
            Text(
                text = "Pressione Voltar novamente para sair",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 48.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(6.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }

        state.castMessage?.let { message ->
            LaunchedEffect(message) {
                delay(5_000L)
                viewModel.dismissCastMessage()
            }
            Text(
                text = message,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp, start = 16.dp, end = 16.dp)
                    .background(Color(0xE6000000), RoundedCornerShape(6.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        if (tracks.videoUnsupported) {
            UnsupportedVideoBanner(tracks.videoFormatLabel)
        }

        state.loadError?.let { error ->
            LoadErrorOverlay(
                error = error,
                onRetry = { viewModel.onAction(PlayerScreenAction.RetryLoad) },
                onContinue = { viewModel.onAction(PlayerScreenAction.ContinueAnyway) },
                onBack = onBack
            )
        }

        if (showNetworkPanel) {
            val state = fullState.value
            NetworkStatusOverlay(
                speedBytesPerSec = state.networkSpeedBytesPerSec,
                downloadedBytes = state.snapshot.downloadedBytes,
                expectedBytes = state.snapshot.expectedBytes,
                positionMs = { displayPositionMs() },
                bufferedMs = (liveBufferedMs.takeIf { it > 0L } ?: state.snapshot.bufferedPositionMs),
                playbackState = state.snapshot.state,
                connectionReady = state.connectionReady,
                fileName = state.fileName,
                fileId = fileId,
                onDismiss = { showNetworkPanel = false; controlsNonce++ },
                parts = state.snapshot.parts,
                tracks = state.snapshot.tracks,
                episode = state.episode,
                nextReady = state.nextEpisode != null
            )
        }

        trackPicker?.let { picker ->
            val tracks = state.snapshot.tracks
            when (picker) {
                TrackPicker.Settings -> PlayerSettingsOverlay(
                    tracks = tracks,
                    onOpenAudio = { pickerFromSettings = true; trackPicker = TrackPicker.Audio; controlsNonce++ },
                    onOpenSubtitle = { pickerFromSettings = true; trackPicker = TrackPicker.Subtitle; controlsNonce++ },
                    fillScreen = fillScreen,
                    onToggleFillScreen = { fillScreen = !fillScreen; controlsNonce++ },
                    onDismiss = { trackPicker = null; controlsNonce++ }
                )
                TrackPicker.Audio,
                TrackPicker.Subtitle -> TrackPickerOverlay(
                    title = if (picker == TrackPicker.Audio) "Áudio" else "Legendas",
                    options = if (picker == TrackPicker.Audio) tracks.audios else tracks.subtitles,
                    allowOff = picker == TrackPicker.Subtitle,
                    onSelect = { id ->
                        when (picker) {
                            TrackPicker.Audio -> id?.let { viewModel.onAction(PlayerScreenAction.SelectAudio(it)) }
                            TrackPicker.Subtitle -> viewModel.onAction(PlayerScreenAction.SelectSubtitle(id))
                            TrackPicker.Settings -> Unit
                        }
                        trackPicker = null
                        pickerFromSettings = false
                        controlsNonce++
                    },
                    onDismiss = {
                        trackPicker = if (pickerFromSettings) TrackPicker.Settings else null
                        pickerFromSettings = false
                        controlsNonce++
                    }
                )
            }
        }

        activeSkip?.takeIf { state.upNext == null }?.let { segment ->
            SkipSegmentButton(
                label = segment.kind.label,
                // Com os controles abertos sobe acima da linha do tempo.
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 32.dp, bottom = if (controlsVisible) 140.dp else 48.dp),
                onClick = { skipSegment() }
            )
        }

        // Próximo episódio (série): aparece ao terminar o vídeo, com autoplay em contagem regressiva.
        state.upNext?.let { next ->
            UpNextOverlay(
                next = next,
                autoplaySeconds = UP_NEXT_AUTOPLAY_SECONDS,
                onPlayNext = onPlayNext,
                onCancel = { onBack() }
            )
        }
    }
}

private const val UP_NEXT_AUTOPLAY_SECONDS = 8

/** Botão "Pular abertura/resumo". Não pega o foco: no controle, o OK da tela é que pula. */
@Composable
private fun SkipSegmentButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clickable(onClick = onClick)
            .background(Color(0xCC000000), RoundedCornerShape(8.dp))
            .border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(horizontal = 22.dp, vertical = 12.dp)
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.titleSmall)
    }
}
/** Quanto a pinça precisa abrir (ou fechar, o inverso) para trocar o modo de tela. */
private const val PINCH_FILL = 1.15f

@Composable
private fun UpNextOverlay(
    next: com.ntv2.app.feature.media.domain.UpNextEpisode,
    autoplaySeconds: Int,
    onPlayNext: (com.ntv2.app.feature.media.domain.UpNextEpisode) -> Unit,
    onCancel: () -> Unit
) {
    var remaining by remember(next.mediaId) { mutableStateOf(autoplaySeconds) }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(next.mediaId) {
        playFocus.requestFocus()
        while (remaining > 0) {
            delay(1_000L)
            remaining--
        }
        onPlayNext(next)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE6000000)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Logo sempre que houver; a capa só como alternativa.
            val art = next.logoPath ?: next.thumbnailPath
            if (art != null) {
                coil.compose.AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier
                        .padding(bottom = 16.dp)
                        .then(
                            if (next.logoPath != null) Modifier.fillMaxWidth(0.6f).height(80.dp)
                            else Modifier.height(140.dp)
                        )
                )
            }
            Text(
                "Próximo episódio",
                color = com.ntv2.app.core.ui.BrandColors.TextSecondary,
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                next.title,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall
            )
            Box(
                modifier = Modifier
                    .padding(top = 20.dp)
                    .focusRequester(playFocus)
                    .focusable()
                    .clickable { onPlayNext(next) }
                    .background(com.ntv2.app.core.ui.BrandColors.Accent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 28.dp, vertical = 12.dp)
            ) {
                Text(
                    "Assistir agora ($remaining)",
                    color = Color.Black,
                    style = MaterialTheme.typography.titleSmall
                )
            }
            Box(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .focusable()
                    .clickable { onCancel() }
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text("Cancelar", color = com.ntv2.app.core.ui.BrandColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun VideoSurface(
    modifier: Modifier,
    focusRequester: FocusRequester,
    isPlaceholderMode: Boolean,
    thumbnailPath: String?,
    /** Logo do título: na espera aparece no centro, no lugar do pôster nítido. */
    logoPath: String?,
    title: String,
    playbackState: PlaybackState,
    player: () -> Player?,
    seekFeedbackMs: Long,
    animationsEnabled: Boolean,
    nativeBlurGlow: Boolean,
    verticalAdjustmentEnabled: Boolean,
    /** Controles abertos: o aviso de carregamento desce para baixo da barra superior. */
    controlsVisible: Boolean = false,
    isTv: Boolean,
    fillScreen: Boolean = false,
    onFillScreenChange: (Boolean) -> Unit = {},
    onReveal: () -> Unit,
    onSeek: (Long) -> Unit,
    onTapSeek: (Long) -> Unit = onSeek,
    onToggle: () -> Unit,
    onVerticalAdjustmentStart: (Float, Float) -> Unit,
    onVerticalAdjustment: (Float, Float) -> Unit,
    onVerticalAdjustmentEnd: () -> Unit
) {
    Box(
        modifier = modifier
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionUp, Key.DirectionDown -> { onReveal(); true }
                    Key.DirectionLeft -> { onSeek(-dpadSeekStep(event)); true }
                    Key.DirectionRight -> { onSeek(dpadSeekStep(event)); true }
                    Key.DirectionCenter, Key.Enter -> { onToggle(); true }
                    else -> false
                }
            }
            .pointerInput(verticalAdjustmentEnabled) {
                if (verticalAdjustmentEnabled) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            onVerticalAdjustmentStart(offset.x, size.width.toFloat())
                        },
                        onVerticalDrag = { change, dragAmount ->
                            onVerticalAdjustment(dragAmount, size.height.toFloat())
                            change.consume()
                        },
                        onDragEnd = onVerticalAdjustmentEnd,
                        onDragCancel = onVerticalAdjustmentEnd
                    )
                }
            }
            // Pinça com dois dedos (celular/tablet): abrir preenche a tela, fechar volta ao vídeo inteiro.
            .then(if (isTv) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    var zoom = 1f
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } >= 2) {
                            zoom *= event.calculateZoom()
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (zoom > PINCH_FILL) onFillScreenChange(true) else if (zoom < 1f / PINCH_FILL) onFillScreenChange(false)
                }
            })
            // Celular: toque duplo nas laterais volta/avança (no lugar dos botões -10/+10).
            .then(if (isTv) Modifier.clickable { onReveal() } else Modifier.tapToSeek(onTap = onReveal, onSeek = onTapSeek)),
        contentAlignment = Alignment.Center
    ) {
        if (!isPlaceholderMode) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        setKeepContentOnPlayerReset(true)
                        layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                    }
                },
                update = { view ->
                    view.player = player()
                    view.resizeMode = if (fillScreen) androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                onRelease = { view -> view.player = null },
                modifier = Modifier.fillMaxSize()
            )
            // A capa iluminada da fase de download continua até o PRIMEIRO FRAME ser desenhado
            // (preparar + buffer inicial deixariam a tela preta); aí some com fade sobre o vídeo.
            val currentPlayer = player()
            var firstFrameRendered by remember { mutableStateOf(false) }
            DisposableEffect(currentPlayer) {
                val listener = object : Player.Listener {
                    override fun onRenderedFirstFrame() { firstFrameRendered = true }
                }
                currentPlayer?.addListener(listener)
                onDispose { currentPlayer?.removeListener(listener) }
            }
            val showPoster = !firstFrameRendered && !thumbnailPath.isNullOrBlank()
            if (animationsEnabled) {
                AnimatedVisibility(visible = showPoster, enter = fadeIn(), exit = fadeOut(tween(700))) {
                    AmbientPoster(thumbnailPath.orEmpty(), title, nativeBlurGlow, animationsEnabled, logoPath)
                }
            } else if (showPoster) {
                AmbientPoster(thumbnailPath.orEmpty(), title, nativeBlurGlow, animationsEnabled, logoPath)
            }
            // Só o spinner enquanto prepara/armazena em buffer (sem texto nem dados de download).
            if (loadingLabel(playbackState) != null) LoadingStatus(isTv, belowTopBar = controlsVisible)
            // Feedback central de seek: seta + segundos acumulados.
            if (seekFeedbackMs != 0L) {
                val seconds = kotlin.math.abs(seekFeedbackMs) / 1000
                val label = if (seekFeedbackMs < 0L) "◀◀  ${seconds}s" else "${seconds}s  ▶▶"
                Box(
                    modifier = Modifier
                        .background(Color(0xB3000000), RoundedCornerShape(6.dp))
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Text(label, color = Color.White, style = MaterialTheme.typography.titleLarge)
                }
            }
        } else {
            if (!thumbnailPath.isNullOrBlank()) {
                AmbientPoster(thumbnailPath, title, nativeBlurGlow, animationsEnabled, logoPath)
            }
            LoadingStatus(isTv)
        }
    }
}

internal fun formatTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Depois que o "Pular" some (1 s antes do fim do trecho), o OK ainda pula por este tempo. */
private const val SKIP_GRACE_MS = 1_500L
