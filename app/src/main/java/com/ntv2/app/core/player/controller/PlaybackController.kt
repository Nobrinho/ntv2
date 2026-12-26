package com.ntv2.app.core.player.controller

import androidx.media3.common.Player
import com.ntv2.app.core.player.PlaybackCoordinator
import com.ntv2.app.core.player.PlaybackMedia
import com.ntv2.app.core.player.PlaybackSnapshot
import com.ntv2.app.core.player.progress.PlaybackProgressStore
import com.ntv2.app.core.player.source.MediaAvailability
import com.ntv2.app.core.player.source.PlaybackSource
import com.ntv2.app.core.player.source.PlaybackSourceResolution
import com.ntv2.app.core.player.source.PlaybackSourceRequest
import com.ntv2.app.core.player.source.PlaybackSourceResolver
import com.ntv2.app.core.storage.PlaybackStorageGuard
import com.ntv2.app.core.storage.StorageBudget
import com.ntv2.app.core.storage.StorageSnapshot
import kotlinx.coroutines.flow.StateFlow

data class PlaybackPrepareRequest(
    val mediaId: String,
    val fileId: Int,
    val title: String,
    val durationSeconds: Int
)

sealed interface PlaybackPrepareResult {
    data object Started : PlaybackPrepareResult
    data class MissingSource(
        val availability: MediaAvailability,
        val detail: String? = null
    ) : PlaybackPrepareResult
    /** Espaço livre abaixo do mínimo para tocar, mesmo após a limpeza automática. */
    data class InsufficientStorage(
        val freeBytes: Long,
        val requiredBytes: Long,
        /** Ainda dá para tocar se o usuário aceitar ([PlaybackController.acceptLowStorage]). */
        val canContinue: Boolean
    ) : PlaybackPrepareResult
    data class Failed(
        val message: String
    ) : PlaybackPrepareResult
}

interface PlaybackController {
    val player: Player?
    val snapshot: StateFlow<PlaybackSnapshot>
    suspend fun prepare(request: PlaybackPrepareRequest): PlaybackPrepareResult
    fun play()
    fun pause()
    fun retry()
    fun seekTo(positionMs: Long)
    fun onAppStop()
    fun onAppResume()

    /** Encerra a sessão do vídeo [ownerFileId]; não faz nada se outro vídeo já estiver tocando. */
    fun release(ownerFileId: Int)
    fun selectAudioTrack(id: String)
    fun selectTextTrack(id: String?)
    fun discardMedia(fileId: Int)

    /** Transmitindo: para o player local (mantém o arquivo aberto para o servidor do Cast). */
    fun suspendForCast()

    /** Para o player e o download (mantém o arquivo); [resumeLocalAt] continua. */
    suspend fun suspendDownload(fileId: Int)

    /** O usuário viu o aviso de pouco espaço e quis continuar; vale até fechar o app. */
    fun acceptLowStorage()

    /** Fim da transmissão: volta a tocar aqui a partir de [positionMs]. */
    fun resumeLocalAt(positionMs: Long)

    /** Download travado: cancela e pede de novo ao TDLib (retoma de onde parou). */
    suspend fun restartDownload(fileId: Int)

    /** Faz o TDLib descartar as conexões e reconectar (sockets mortos após queda/economia de Wi‑Fi). */
    fun refreshNetwork()

    /**
     * Espaço atual se estiver ABAIXO do piso de download (o player parou de baixar de propósito);
     * null se há espaço ou se não dá para saber. Distingue "sem espaço" de "rede parada".
     */
    fun storageBlockingDownload(): StorageSnapshot? = null
}

class DefaultPlaybackController(
    private val coordinator: PlaybackCoordinator,
    private val sourceResolver: PlaybackSourceResolver,
    private val progressStore: PlaybackProgressStore,
    private val storageGuard: PlaybackStorageGuard? = null,
    private val networkRefresher: () -> Unit = {}
) : PlaybackController {

    override val player: Player? get() = coordinator.player

    @Volatile
    private var admittedFileId: Int = 0

    @Volatile
    private var lowStorageAccepted = false

    override val snapshot: StateFlow<PlaybackSnapshot> = coordinator.snapshot

    override suspend fun prepare(request: PlaybackPrepareRequest): PlaybackPrepareResult {
        // Troca de vídeo (próximo episódio): apaga o anterior e espera, ANTES de checar o espaço — senão
        // o arquivo do vídeo que acabou ainda ocupava o disco e o próximo era recusado por falta de espaço.
        coordinator.releasePrevious(request.fileId)
        // Checagem ANTES de abrir o arquivo (abrir já começa a baixar): sem espaço, limpa caches;
        // se ainda faltar, não inicia — em vez de lotar o aparelho no meio do filme.
        // Checa só na 1ª tentativa de cada arquivo: o prepare é repetido a cada 1s enquanto o
        // início baixa, e esse próprio download não deve reprovar o vídeo já admitido.
        if (request.fileId != admittedFileId) {
            // Cada vídeo é avaliado pelo piso normal; o reduzido só vale se faltar espaço e houver aceite.
            StorageBudget.tightMode = false
            storageGuard?.ensureSpaceForPlayback()?.let { storage ->
                if (!storage.canStartPlayback) {
                    val canContinue = StorageBudget.canStartTight(storage.freeBytes)
                    if (!canContinue || !lowStorageAccepted) {
                        return PlaybackPrepareResult.InsufficientStorage(
                            freeBytes = storage.freeBytes,
                            requiredBytes = if (canContinue) StorageBudget.startFloor(storage.totalBytes)
                            else StorageBudget.TIGHT_FLOOR_BYTES + StorageBudget.START_HEADROOM_BYTES,
                            canContinue = canContinue
                        )
                    }
                    StorageBudget.tightMode = true
                }
            }
            admittedFileId = request.fileId
        }
        val resolution = sourceResolver.resolve(
            PlaybackSourceRequest(
                mediaId = request.mediaId,
                fileId = request.fileId
            )
        )

        val source = when (resolution) {
            is PlaybackSourceResolution.Available -> resolution.source
            is PlaybackSourceResolution.Missing -> {
                return PlaybackPrepareResult.MissingSource(resolution.availability, resolution.detail)
            }
        }

        val durationMs = request.durationSeconds * 1_000L
        val media = when (source) {
            is PlaybackSource.TelegramFile -> PlaybackMedia(
                mediaId = source.mediaId,
                fileId = source.fileId,
                title = request.title,
                durationMs = durationMs,
                sourceUri = source.playbackUri,
                // Retoma de onde parou (0 se não houver progresso útil salvo).
                startPositionMs = progressStore.resumePositionMs(source.mediaId, durationMs)
            )
        }

        return try {
            coordinator.prepare(media)
            PlaybackPrepareResult.Started
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Nova tentativa cancelou esta: não vira "Falha" (a tela mostrava erro por cima da nova).
            throw e
        } catch (error: Exception) {
            PlaybackPrepareResult.Failed(
                message = error.message ?: "Falha ao inicializar reprodução"
            )
        }
    }

    override fun play() = coordinator.play()

    override fun pause() = coordinator.pause()

    override fun retry() = coordinator.retry()

    override fun acceptLowStorage() {
        lowStorageAccepted = true
        // Vídeo já em andamento (o espaço acabou no meio): o download volta sem novo preparo.
        StorageBudget.tightMode = true
    }

    override fun seekTo(positionMs: Long) = coordinator.seekTo(positionMs)

    override fun onAppStop() = coordinator.onAppStop()

    override fun onAppResume() = coordinator.onAppResume()

    override fun release(ownerFileId: Int) {
        if (admittedFileId == ownerFileId) admittedFileId = 0
        coordinator.releaseIfOwner(ownerFileId)
    }

    override fun selectAudioTrack(id: String) = coordinator.selectAudioTrack(id)

    override fun selectTextTrack(id: String?) = coordinator.selectTextTrack(id)

    override fun discardMedia(fileId: Int) = coordinator.discardMedia(fileId)

    override fun suspendForCast() = coordinator.stopForCast()

    override suspend fun suspendDownload(fileId: Int) {
        coordinator.stop()
        // stop() só para o player: o TDLib seguiria baixando o trecho já pedido.
        coordinator.restartDownload(fileId)
    }

    override fun resumeLocalAt(positionMs: Long) = coordinator.retryAt(positionMs)

    override suspend fun restartDownload(fileId: Int) = coordinator.restartDownload(fileId)

    override fun refreshNetwork() = networkRefresher()

    override fun storageBlockingDownload(): StorageSnapshot? =
        storageGuard?.currentStorage()?.takeIf { !it.canDownload }
}
