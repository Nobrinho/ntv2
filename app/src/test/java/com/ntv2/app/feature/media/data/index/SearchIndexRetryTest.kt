package com.ntv2.app.feature.media.data.index

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexRetryTest {
    private val snapshot = IndexSnapshot(
        channelId = 1L,
        movies = listOf(
            IndexMovie(
                tmdbId = 1, title = "x", originalTitle = null, year = null, posterUrl = null, backdropUrl = null,
                logoUrl = null, overview = null, genres = emptyList(), cast = emptyList(), videoMessageId = 1
            )
        ),
        series = emptyList(),
        generatedAtMillis = null
    )

    @Test
    fun `primeiro login - a carga depois do vinculo nao espera o intervalo da falha anterior`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var linked = false
        var seeded = false
        lateinit var repo: SearchIndexRepository
        repo = SearchIndexRepository(
            client = okhttp3.OkHttpClient(),
            localIndex = { if (linked) snapshot else null },
            // Como o CatalogSync: a primeira carga pede o índice ao próprio repositório.
            refreshLocal = { seeded = repo.covers(1L) },
            ioDispatcher = dispatcher,
            computeDispatcher = dispatcher
        )
        assertFalse(repo.covers(1L)) // Biblioteca abriu antes do vínculo.
        linked = true
        assertTrue(repo.loadIfMissing())
        assertTrue(seeded)
        assertEquals(0L, currentTime)
    }

    @Test
    fun `falha passageira tenta de novo e para quando consegue ou esgota`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var tries = 0
        var succeedAt = 2
        fun repo() = SearchIndexRepository(
            client = okhttp3.OkHttpClient(),
            localIndex = { if (tries >= succeedAt) snapshot else null },
            refreshLocal = { tries++ },
            ioDispatcher = dispatcher,
            computeDispatcher = dispatcher
        )
        val ok = repo()
        assertTrue(ok.loadIfMissing(listOf(10L, 20L)))
        assertEquals(2, tries)
        // Já carregado: não refaz.
        assertTrue(ok.loadIfMissing(listOf(10L, 20L)))
        assertEquals(2, tries)

        tries = 0
        succeedAt = 99
        assertFalse(repo().loadIfMissing(listOf(10L, 20L)))
        assertEquals(3, tries)
    }

    @Test
    fun `so o pedido da pessoa conta como atualizacao dela, mesmo recusado`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = SearchIndexRepository(
            client = okhttp3.OkHttpClient(), ioDispatcher = dispatcher, computeDispatcher = dispatcher
        )
        assertFalse(repo.loadIfMissing(emptyList())) // tentativa do app ao abrir: não gera aviso
        assertEquals(0, repo.status.value.userRefreshes)
        assertFalse(repo.refresh(byUser = true))
        assertEquals(1, repo.status.value.userRefreshes)
    }
}
