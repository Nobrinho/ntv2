package com.ntv2.app.core.player.progress

import com.ntv2.app.core.backend.sync.LocalChange
import com.ntv2.app.core.database.dao.PlaybackProgressDao
import com.ntv2.app.core.database.dao.WatchHistoryDao
import com.ntv2.app.core.database.entity.PlaybackProgressEntity
import com.ntv2.app.core.database.entity.WatchHistoryEntity
import com.ntv2.app.core.profiles.ActiveProfile
import com.ntv2.app.core.profiles.FixedActiveProfile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

/** Metadados denormalizados de um título aberto, para renderizar histórico/continuar sem rede. */
data class WatchedMediaMeta(
    val mediaId: String,
    val channelId: Long,
    val channelTitle: String,
    val title: String,
    val posterPath: String?,
    val thumbnailPath: String?,
    val durationSeconds: Int,
    val genres: String?
)

/** Um item do histórico (ou de "continuar assistindo"). */
data class WatchedItem(
    val mediaId: String,
    val channelId: Long,
    val channelTitle: String,
    val title: String,
    val posterPath: String?,
    val thumbnailPath: String?,
    val durationMs: Long,
    val lastPositionMs: Long,
    val completed: Boolean,
    val genres: String?,
    val updatedAt: Long
)

/** Persiste a posição de reprodução por mídia, para retomar de onde parou. */
interface PlaybackProgressStore {
    /** Posição para retomar (0 se não houver nada útil salvo). */
    suspend fun resumePositionMs(mediaId: String, durationMs: Long): Long

    /** Registra progresso; salva, ignora ou limpa conforme a política. */
    suspend fun onProgress(mediaId: String, positionMs: Long, durationMs: Long)

    /** Remove o progresso salvo (ex.: assistido até o fim). */
    suspend fun clear(mediaId: String)

    /** Posição salva (ms) por mídia, apenas para os ids com progresso. Para exibir nos cards. */
    suspend fun savedPositions(mediaIds: List<String>): Map<String, Long>

    /**
     * Quanto de cada mídia foi assistido (0..1), só para os ids com algo salvo. Assistido até o fim
     * vale 1 (o progresso é apagado no fim, mas o histórico guarda `completed`); já assistido e aberto
     * de novo vale ao menos [PlaybackProgressPolicy.WATCHED_FRACTION], para não perder o selo. Padrão:
     * só sabe "começou" (0,01), para implementações sem duração.
     */
    suspend fun watchedFractions(mediaIds: List<String>): Map<String, Float> =
        savedPositions(mediaIds).filterValues { it > 0L }.mapValues { 0.01f }

    /** Emite o mediaId a cada gravação/limpeza — para a UI (ex.: Detalhes) refletir o progresso. */
    val changes: Flow<String> get() = emptyFlow()

    // ---- Histórico / Continuar assistindo (personalização) ----

    /** Grava os metadados ao ABRIR um título (preserva a posição já salva, se houver). */
    suspend fun recordOpened(meta: WatchedMediaMeta) {}

    /** Histórico reativo (tudo, mais recente primeiro). */
    fun observeHistory(): Flow<List<WatchedItem>> = emptyFlow()

    /** "Continuar assistindo": não concluídos, com posição na janela útil, mais recente primeiro. */
    suspend fun continueWatching(limit: Int = 20): List<WatchedItem> = emptyList()

    /** Histórico completo (tudo). */
    suspend fun history(): List<WatchedItem> = emptyList()

    /** Remove um item do histórico (também zera o progresso salvo). */
    suspend fun removeFromHistory(mediaId: String) {}

    /** Limpa todo o histórico (mantém favoritos). */
    suspend fun clearHistory() {}
}

class RoomPlaybackProgressStore(
    private val dao: PlaybackProgressDao,
    // Opcional: quando ausente (ex.: testes de resume), o histórico simplesmente não é mantido.
    private val historyDao: WatchHistoryDao? = null,
    /** Perfil ativo: progresso, histórico e "continuar" são por perfil. */
    private val profile: ActiveProfile = FixedActiveProfile(),
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * Avisa a sincronização de que algo mudou (no-op com o backend desligado). Os ticks do player
     * chegam como [LocalChange.PROGRESS]: o Room grava cada um, mas a escrita remota é agrupada.
     */
    private val onLocalChange: (LocalChange) -> Unit = {}
) : PlaybackProgressStore {

    private val changesFlow = MutableSharedFlow<String>(extraBufferCapacity = 16)
    override val changes: Flow<String> = changesFlow

    private val profileId: String get() = profile.activeId.value

    override suspend fun resumePositionMs(mediaId: String, durationMs: Long): Long {
        val saved = dao.get(profileId, mediaId)?.positionMs ?: return 0L
        return PlaybackProgressPolicy.resumePosition(saved, durationMs)
    }

    override suspend fun onProgress(mediaId: String, positionMs: Long, durationMs: Long) {
        // Perfil lido uma vez: um tick no meio da troca de perfil não divide a gravação entre dois.
        val pid = profileId
        var historyPosition = positionMs
        var historyDuration = durationMs
        when (val action = PlaybackProgressPolicy.onProgress(positionMs, durationMs)) {
            is PlaybackProgressPolicy.SaveAction.Save -> dao.upsert(
                PlaybackProgressEntity(
                    profileId = pid,
                    mediaId = mediaId,
                    positionMs = action.positionMs,
                    durationMs = action.durationMs,
                    updatedAt = now(),
                    deleted = false
                )
            )
            // Apagado, mas com a posição final: é por ela que os outros aparelhos sabem que terminou.
            PlaybackProgressPolicy.SaveAction.Clear -> dao.upsert(
                PlaybackProgressEntity(
                    profileId = pid,
                    mediaId = mediaId,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    updatedAt = now(),
                    deleted = true
                )
            )
            PlaybackProgressPolicy.SaveAction.Ignore -> {
                // Começo demais, ou saiu antes de o vídeo carregar: o ponto salvo continua valendo, e o
                // histórico o acompanha (zerado, o título sumia do "Continuar assistindo").
                dao.get(pid, mediaId)?.let { historyPosition = it.positionMs; historyDuration = it.durationMs }
            }
        }
        // Atualiza a posição/estado do histórico (no-op se a linha não existir ou sem historyDao).
        // `completed` só liga: rever um título assistido não desfaz o que já foi visto.
        val watched = PlaybackProgressPolicy.isWatched(historyPosition, historyDuration)
        historyDao?.updateProgress(pid, mediaId, historyPosition, historyDuration, watched, now())
        changesFlow.tryEmit(mediaId)
        onLocalChange(LocalChange.PROGRESS)
    }

    override suspend fun clear(mediaId: String) {
        dao.markDeleted(profileId, mediaId, now())
        changesFlow.tryEmit(mediaId)
        onLocalChange(LocalChange.EDIT)
    }

    override suspend fun savedPositions(mediaIds: List<String>): Map<String, Long> {
        if (mediaIds.isEmpty()) return emptyMap()
        // Lê a tabela inteira e cruza na memória: ela só tem os filmes começados (poucas linhas),
        // enquanto a grade pode ter até 1.000 cards — um IN (...) com todos os ids era mais caro e
        // estourava o limite de 999 parâmetros do SQLite antes do Android 11.
        val wanted = mediaIds.toHashSet()
        return dao.getAll(profileId)
            .filter { it.mediaId in wanted }
            .associate { it.mediaId to it.positionMs }
    }

    override suspend fun watchedFractions(mediaIds: List<String>): Map<String, Float> {
        if (mediaIds.isEmpty()) return emptyMap()
        val wanted = mediaIds.toHashSet()
        val result = HashMap<String, Float>()
        val pid = profileId
        val watched = HashSet<String>()
        historyDao?.getAll(pid)?.forEach { h ->
            if (h.mediaId !in wanted) return@forEach
            if (h.completed) watched += h.mediaId
            result[h.mediaId] = when {
                h.toItem().completed -> 1f
                h.durationMs > 0L && h.lastPositionMs > 0L -> fraction(h.lastPositionMs, h.durationMs)
                else -> return@forEach
            }
        }
        // Progresso salvo vale mais que o histórico (é a posição de retomar), menos para quem já terminou.
        dao.getAll(pid).forEach { p ->
            if (p.mediaId !in wanted || p.positionMs <= 0L || result[p.mediaId] == 1f) return@forEach
            result[p.mediaId] = if (p.durationMs > 0L) fraction(p.positionMs, p.durationMs) else 0.01f
        }
        watched.forEach { id -> result[id] = maxOf(result[id] ?: 1f, PlaybackProgressPolicy.WATCHED_FRACTION) }
        return result
    }

    private fun fraction(positionMs: Long, durationMs: Long): Float =
        (positionMs.toFloat() / durationMs).coerceIn(0.01f, 1f)

    // ---- Histórico / Continuar assistindo ----

    override suspend fun recordOpened(meta: WatchedMediaMeta) {
        val dao = historyDao ?: return
        val pid = profileId
        val existing = dao.get(pid, meta.mediaId)
        dao.upsert(
            WatchHistoryEntity(
                profileId = pid,
                mediaId = meta.mediaId,
                channelId = meta.channelId,
                channelTitle = meta.channelTitle,
                title = meta.title,
                posterPath = meta.posterPath,
                thumbnailPath = meta.thumbnailPath,
                durationMs = if (meta.durationSeconds > 0) meta.durationSeconds * 1_000L else existing?.durationMs ?: 0L,
                lastPositionMs = existing?.lastPositionMs ?: 0L,
                completed = existing?.completed ?: false,
                genres = meta.genres ?: existing?.genres,
                updatedAt = now(),
                deleted = false
            )
        )
        changesFlow.tryEmit(meta.mediaId)
        onLocalChange(LocalChange.EDIT)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeHistory(): Flow<List<WatchedItem>> {
        val dao = historyDao ?: return emptyFlow()
        return profile.activeId.flatMapLatest { id -> dao.observeAll(id) }.map { list -> list.map { it.toItem() } }
    }

    override suspend fun continueWatching(limit: Int): List<WatchedItem> {
        val dao = historyDao ?: return emptyList()
        return dao.getAll(profileId)
            .asSequence()
            .filter { PlaybackProgressPolicy.isResumable(it.lastPositionMs, it.durationMs) }
            .take(limit)
            .map { it.toItem() }
            .toList()
    }

    override suspend fun history(): List<WatchedItem> =
        historyDao?.getAll(profileId)?.map { it.toItem() } ?: emptyList()

    // Remoções via tombstone: precisam chegar aos outros aparelhos.
    override suspend fun removeFromHistory(mediaId: String) {
        val t = now()
        val pid = profileId
        historyDao?.markDeleted(pid, mediaId, t)
        dao.markDeleted(pid, mediaId, t)
        changesFlow.tryEmit(mediaId)
        onLocalChange(LocalChange.EDIT)
    }

    override suspend fun clearHistory() {
        historyDao?.markAllDeleted(profileId, now())
        onLocalChange(LocalChange.EDIT)
    }

    private fun WatchHistoryEntity.toItem() = WatchedItem(
        mediaId = mediaId,
        channelId = channelId,
        channelTitle = channelTitle,
        title = title,
        posterPath = posterPath,
        thumbnailPath = thumbnailPath,
        durationMs = durationMs,
        lastPositionMs = lastPositionMs,
        // Assistido, mas com posição para retomar (parou nos créditos ou está revendo): em andamento.
        completed = completed && !PlaybackProgressPolicy.isResumable(lastPositionMs, durationMs),
        genres = genres,
        updatedAt = updatedAt
    )
}
