package com.ntv2.app.feature.playback.presentation

import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.ntv2.app.core.network.MobileDataGate
import com.ntv2.app.core.network.NetworkState
import com.ntv2.app.core.player.PlaybackSnapshot
import com.ntv2.app.core.player.controller.PlaybackController
import com.ntv2.app.core.player.controller.PlaybackPrepareRequest
import com.ntv2.app.core.player.controller.PlaybackPrepareResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

/** Vídeo parado pelo aviso de dados móveis: quando para, quando continua e de onde. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerMobileDataHoldTest {
    private val dispatcher = StandardTestDispatcher()
    private val wifi = NetworkState()
    private val mobile = NetworkState(mobileData = true)
    private val network = MutableStateFlow(wifi)
    private val events = mutableListOf<String>()
    private var playing = true

    private val controller = object : PlaybackController {
        override val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getCurrentPosition" -> 42_000L
                "getPlayWhenReady" -> playing
                else -> error("não esperado: ${method.name}")
            }
        } as Player
        override val snapshot = MutableStateFlow(PlaybackSnapshot())
        override suspend fun prepare(request: PlaybackPrepareRequest): PlaybackPrepareResult {
            events += "prepare"
            return PlaybackPrepareResult.Started
        }
        override suspend fun suspendDownload(fileId: Int) { events += "suspend" }
        override fun resumeLocalAt(positionMs: Long) { events += "resume:$positionMs" }
        override fun play() = Unit
        override fun pause() = Unit
        override fun retry() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun onAppStop() = Unit
        override fun onAppResume() = Unit
        override fun release(ownerFileId: Int) = Unit
        override fun selectAudioTrack(id: String) = Unit
        override fun selectTextTrack(id: String?) = Unit
        override fun discardMedia(fileId: Int) = Unit
        override fun suspendForCast() = Unit
        override fun acceptLowStorage() = Unit
        override suspend fun restartDownload(fileId: Int) = Unit
        override fun refreshNetwork() = Unit
    }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun run(body: TestScope.(PlayerScreenViewModel) -> Unit) = runTest(dispatcher) {
        val vm = PlayerScreenViewModel(controller, mobileDataGate = MobileDataGate(network), now = { testScheduler.currentTime })
        try {
            vm.onAction(PlayerScreenAction.Prepare("m", 7, "Filme", "Canal", 3_600, "f.mkv", null))
            runCurrent()
            body(vm)
        } finally {
            vm.viewModelScope.cancel() // Os laços de 1s do player não terminam sozinhos.
        }
    }

    private fun TestScope.switchTo(state: NetworkState) { network.value = state; runCurrent() }

    @Test
    fun `numero do episodio aparece se o catalogo carregar com o video aberto`() = run { vm ->
        assertNull(vm.uiState.value.episode)
        val ep = com.ntv2.app.feature.media.domain.MediaItemSummary(
            mediaId = "m", channelId = 1L, channelTitle = "c", title = "e", caption = null, fileName = null,
            durationSeconds = 1, thumbnailPath = null, fileId = 0, seasonNumber = 1, episodeNumber = 3
        )
        com.ntv2.app.feature.media.domain.EpisodeInfos.register(
            com.ntv2.app.feature.media.domain.SeriesSummary(
                1, "Série", null, null, emptyList(), listOf(com.ntv2.app.feature.media.domain.SeasonSummary(1, listOf(ep)))
            )
        )
        controller.snapshot.value = PlaybackSnapshot(currentPositionMs = 1_000L)
        runCurrent()
        assertEquals(3, vm.uiState.value.episode?.number)
    }

    @Test
    fun `volta do wifi continua sozinha do mesmo ponto`() = run { vm ->
        switchTo(mobile)
        assertEquals(ProceedReason.MobileData, vm.uiState.value.loadError?.proceed)
        switchTo(wifi)
        assertNull(vm.uiState.value.loadError)
        assertEquals(listOf("prepare", "suspend", "resume:42000"), events)
    }

    @Test
    fun `wifi volta com o app fora da tela - so continua quando o app volta`() = run { vm ->
        switchTo(mobile)
        vm.onAction(PlayerScreenAction.OnAppStop)
        switchTo(wifi)
        assertEquals(listOf("prepare", "suspend"), events)
        vm.onAction(PlayerScreenAction.OnAppResume)
        runCurrent()
        assertEquals(listOf("prepare", "suspend", "resume:42000"), events)
    }

    @Test
    fun `voltar ao app ainda nos dados moveis mantem o aviso`() = run { vm ->
        switchTo(mobile)
        vm.onAction(PlayerScreenAction.OnAppStop)
        vm.onAction(PlayerScreenAction.OnAppResume)
        runCurrent()
        assertEquals(ProceedReason.MobileData, vm.uiState.value.loadError?.proceed)
        assertEquals(listOf("prepare", "suspend"), events)
    }

    @Test
    fun `video que ja estava pausado nao continua sozinho`() = run { vm ->
        playing = false
        switchTo(mobile)
        switchTo(wifi)
        assertEquals(ProceedReason.MobileData, vm.uiState.value.loadError?.proceed)
        assertEquals(listOf("prepare", "suspend"), events)
    }

    @Test
    fun `aberto nos dados moveis so prepara depois do aceite`() {
        network.value = mobile
        run { vm ->
            assertEquals(listOf("suspend"), events)
            vm.onAction(PlayerScreenAction.ContinueAnyway)
            runCurrent()
            assertEquals(listOf("suspend", "prepare"), events)
        }
    }

    @Test
    fun `video ja baixado inteiro nao para`() = run { vm ->
        controller.snapshot.value = PlaybackSnapshot(downloadedBytes = 100L, expectedBytes = 100L)
        switchTo(mobile)
        assertNull(vm.uiState.value.loadError)
        assertEquals(listOf("prepare"), events)
    }
}
