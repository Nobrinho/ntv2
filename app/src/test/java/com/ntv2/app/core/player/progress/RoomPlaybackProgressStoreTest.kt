package com.ntv2.app.core.player.progress

import com.ntv2.app.core.backend.sync.LocalChange
import com.ntv2.app.core.database.InMemoryHistoryDao
import com.ntv2.app.core.database.InMemoryProgressDao
import com.ntv2.app.core.database.dao.PlaybackProgressDao
import com.ntv2.app.core.database.entity.PlaybackProgressEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomPlaybackProgressStoreTest {

    private class RecordingDao(private val rows: Map<String, Long>) : PlaybackProgressDao {
        var queries = 0
        val deleted = mutableListOf<String>()
        override suspend fun get(profileId: String, mediaId: String): PlaybackProgressEntity? = null
        override suspend fun getAll(profileId: String): List<PlaybackProgressEntity> {
            queries++
            return rows.map { (id, pos) -> PlaybackProgressEntity(mediaId = id, positionMs = pos, durationMs = 0L, updatedAt = 0L) }
        }
        override suspend fun upsert(entity: PlaybackProgressEntity) = Unit
        override suspend fun markDeleted(profileId: String, mediaId: String, updatedAt: Long) { deleted += mediaId }
        override suspend fun getForSync(profileId: String, mediaId: String): PlaybackProgressEntity? = null
        override suspend fun changedSince(sinceMs: Long): List<PlaybackProgressEntity> = emptyList()
        override suspend fun markProfileDeleted(profileId: String, updatedAt: Long) = Unit
        override suspend fun deleteAll() = Unit
    }

    private fun meta(id: String, durationSeconds: Int = 7200) = WatchedMediaMeta(
        mediaId = id, channelId = 1L, channelTitle = "Canal", title = "Filme $id",
        posterPath = null, thumbnailPath = null, durationSeconds = durationSeconds, genres = "Drama"
    )

    @Test
    fun `uma consulta so, qualquer que seja o tamanho da grade`() = runTest {
        val ids = (1..1_200).map { "m$it" }
        val dao = RecordingDao(mapOf("m1" to 10L, "m700" to 20L, "fora-da-grade" to 30L))
        val result = RoomPlaybackProgressStore(dao).savedPositions(ids)

        assertEquals(1, dao.queries)
        assertEquals(mapOf("m1" to 10L, "m700" to 20L), result)
    }

    @Test
    fun `lista vazia nao consulta o banco`() = runTest {
        val dao = RecordingDao(mapOf("m1" to 10L))
        assertEquals(emptyMap<String, Long>(), RoomPlaybackProgressStore(dao).savedPositions(emptyList()))
        assertTrue(dao.queries == 0)
    }

    @Test
    fun `fracao assistida usa a duracao e concluido vale 1`() = runTest {
        val hist = InMemoryHistoryDao()
        val store = RoomPlaybackProgressStore(InMemoryProgressDao(), hist)
        store.recordOpened(meta("ep1", durationSeconds = 2700))
        store.recordOpened(meta("ep2", durationSeconds = 2700))
        store.onProgress("ep1", positionMs = 2_700_000L - 2_000L, durationMs = 2_700_000L)
        store.onProgress("ep2", positionMs = 900_000L, durationMs = 2_700_000L)

        val f = store.watchedFractions(listOf("ep1", "ep2", "ep3"))
        assertEquals(1f, f["ep1"])
        assertEquals(1f / 3f, f.getValue("ep2"), 0.001f)
        assertNull(f["ep3"])
    }

    @Test
    fun `selo aos 75 por cento, posicao continua salva`() = runTest {
        val hist = InMemoryHistoryDao()
        val store = RoomPlaybackProgressStore(InMemoryProgressDao(), hist)
        store.recordOpened(meta("ep"))
        store.onProgress("ep", positionMs = 74_000L * 72, durationMs = 7_200_000L)
        assertFalse(hist.rows.getValue("ep").completed)
        store.onProgress("ep", positionMs = 75_000L * 72, durationMs = 7_200_000L)
        assertTrue(hist.rows.getValue("ep").completed)
        assertEquals(75_000L * 72, store.resumePositionMs("ep", 7_200_000L))
        assertEquals(listOf("ep"), store.continueWatching().map { it.mediaId })
        assertFalse(store.history().single().completed)
    }

    @Test
    fun `rever um concluido mantem o selo e volta a em andamento`() = runTest {
        val store = RoomPlaybackProgressStore(InMemoryProgressDao(), InMemoryHistoryDao())
        store.recordOpened(meta("ep"))
        store.onProgress("ep", positionMs = 7_199_000L, durationMs = 7_200_000L)
        assertEquals(1f, store.watchedFractions(listOf("ep"))["ep"])

        store.recordOpened(meta("ep"))
        store.onProgress("ep", positionMs = 5_000L, durationMs = 7_200_000L)
        assertEquals(1f, store.watchedFractions(listOf("ep"))["ep"])
        assertTrue(store.history().single().completed)

        store.onProgress("ep", positionMs = 720_000L, durationMs = 7_200_000L)
        assertEquals(PlaybackProgressPolicy.WATCHED_FRACTION, store.watchedFractions(listOf("ep"))["ep"])
        assertFalse(store.history().single().completed)
    }

    @Test
    fun `recordOpened cria a linha e progresso na janela util vira continuar assistindo`() = runTest {
        val hist = InMemoryHistoryDao()
        val store = RoomPlaybackProgressStore(RecordingDao(emptyMap()), hist)

        store.recordOpened(meta("a"))
        // Parou aos 30 min de 2 h: não concluído, na janela útil.
        store.onProgress("a", positionMs = 30 * 60_000L, durationMs = 7200 * 1_000L)

        val cont = store.continueWatching()
        assertEquals(1, cont.size)
        assertEquals("a", cont.first().mediaId)
        assertEquals(30 * 60_000L, cont.first().lastPositionMs)
        assertFalse(cont.first().completed)
    }

    @Test
    fun `perto do fim marca concluido, sai de continuar mas fica no historico`() = runTest {
        val hist = InMemoryHistoryDao()
        val store = RoomPlaybackProgressStore(RecordingDao(emptyMap()), hist)

        store.recordOpened(meta("a"))
        // A 2 s do fim (dentro do END_GUARD de 10 s) → concluído.
        store.onProgress("a", positionMs = 7200 * 1_000L - 2_000L, durationMs = 7200 * 1_000L)

        assertTrue(store.continueWatching().isEmpty())
        val h = store.history()
        assertEquals(1, h.size)
        assertTrue(h.first().completed)
    }

    @Test
    fun `posicao no comeco nao entra em continuar assistindo`() = runTest {
        val hist = InMemoryHistoryDao()
        val store = RoomPlaybackProgressStore(RecordingDao(emptyMap()), hist)

        store.recordOpened(meta("a"))
        // Abaixo de MIN_POSITION_MS (10 s): recém-aberto, ainda não conta como "continuar".
        store.onProgress("a", positionMs = 3_000L, durationMs = 7200 * 1_000L)

        assertTrue(store.continueWatching().isEmpty())
        // Mas continua no histórico (foi aberto).
        assertEquals(1, store.history().size)
    }

    @Test
    fun `recordOpened preserva a posicao ja assistida`() = runTest {
        val hist = InMemoryHistoryDao()
        val store = RoomPlaybackProgressStore(RecordingDao(emptyMap()), hist)

        store.recordOpened(meta("a"))
        store.onProgress("a", positionMs = 40 * 60_000L, durationMs = 7200 * 1_000L)
        // Reabrir o mesmo título não pode zerar a posição.
        store.recordOpened(meta("a"))

        assertEquals(40 * 60_000L, store.history().first().lastPositionMs)
    }

    @Test
    fun `remover do historico apaga do historico e do progresso`() = runTest {
        val hist = InMemoryHistoryDao()
        val prog = RecordingDao(emptyMap())
        val store = RoomPlaybackProgressStore(prog, hist)

        store.recordOpened(meta("a"))
        store.onProgress("a", positionMs = 30 * 60_000L, durationMs = 7200 * 1_000L)
        store.removeFromHistory("a")

        assertTrue(store.history().isEmpty())
        assertTrue(prog.deleted.contains("a"))
    }

    @Test
    fun `limpar historico esvazia tudo`() = runTest {
        val hist = InMemoryHistoryDao()
        val store = RoomPlaybackProgressStore(RecordingDao(emptyMap()), hist)
        store.recordOpened(meta("a"))
        store.recordOpened(meta("b"))
        store.clearHistory()
        assertTrue(store.history().isEmpty())
    }

    @Test
    fun `sem historyDao, historico e continuar ficam vazios (compat)`() = runTest {
        val store = RoomPlaybackProgressStore(RecordingDao(emptyMap()))
        store.recordOpened(meta("a")) // no-op
        assertTrue(store.history().isEmpty())
        assertTrue(store.continueWatching().isEmpty())
        assertNull(null) // sanidade
    }

    @Test
    fun `remocoes viram tombstone com updatedAt e avisam a sincronizacao`() = runTest {
        val hist = InMemoryHistoryDao()
        val prog = InMemoryProgressDao()
        val changes = mutableListOf<LocalChange>()
        var clock = 1_000L
        val store = RoomPlaybackProgressStore(prog, hist, now = { clock }, onLocalChange = { changes += it })

        store.recordOpened(meta("a"))
        clock = 2_000L
        store.onProgress("a", positionMs = 30 * 60_000L, durationMs = 7200 * 1_000L)
        clock = 3_000L
        store.removeFromHistory("a")

        // Some da UI, mas as linhas ficam marcadas para a remoção chegar aos outros aparelhos.
        assertTrue(store.history().isEmpty())
        assertEquals(0L, store.resumePositionMs("a", 7200 * 1_000L))
        assertTrue(hist.rows.getValue("a").deleted)
        assertEquals(3_000L, hist.rows.getValue("a").updatedAt)
        assertTrue(prog.rows.getValue("a").deleted)
        assertEquals(3_000L, prog.rows.getValue("a").updatedAt)
        assertEquals(listOf(LocalChange.EDIT, LocalChange.PROGRESS, LocalChange.EDIT), changes)
    }

    @Test
    fun `tick nao ressuscita historico removido, mas reabrir sim`() = runTest {
        val hist = InMemoryHistoryDao()
        val store = RoomPlaybackProgressStore(InMemoryProgressDao(), hist)
        store.recordOpened(meta("a"))
        store.clearHistory()
        store.onProgress("a", positionMs = 30 * 60_000L, durationMs = 7200 * 1_000L)
        assertTrue(store.history().isEmpty())

        store.recordOpened(meta("a"))
        assertEquals(listOf("a"), store.history().map { it.mediaId })
        assertFalse(hist.rows.getValue("a").deleted)
        // Removido antes: volta sem a posição antiga.
        assertEquals(0L, store.history().first().lastPositionMs)
    }

    @Test
    fun `assistido ate o fim apaga o progresso via tombstone`() = runTest {
        val prog = InMemoryProgressDao()
        val store = RoomPlaybackProgressStore(prog, now = { 5_000L })
        store.onProgress("a", positionMs = 30 * 60_000L, durationMs = 7200 * 1_000L)
        store.onProgress("a", positionMs = 7200 * 1_000L - 1_000L, durationMs = 7200 * 1_000L)
        assertTrue(prog.rows.getValue("a").deleted)
        assertEquals(emptyMap<String, Long>(), store.savedPositions(listOf("a")))
    }

    @Test
    fun `sair antes de carregar nao tira o titulo de continuar assistindo`() = runTest {
        val store = RoomPlaybackProgressStore(InMemoryProgressDao(), InMemoryHistoryDao())
        store.recordOpened(meta("a"))
        store.onProgress("a", positionMs = 60_000L, durationMs = 7200 * 1_000L)
        store.onProgress("a", positionMs = 60_000L, durationMs = 0L)
        store.onProgress("a", positionMs = 0L, durationMs = 7200 * 1_000L)
        val item = store.continueWatching().single()
        assertEquals(60_000L, item.lastPositionMs)
        assertEquals(7200 * 1_000L, item.durationMs)
    }
}
