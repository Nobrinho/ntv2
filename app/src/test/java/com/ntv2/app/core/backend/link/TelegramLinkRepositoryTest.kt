package com.ntv2.app.core.backend.link

import com.ntv2.app.core.backend.BackendConfig
import com.ntv2.app.core.backend.BackendRequest
import com.ntv2.app.core.backend.BackendResponse
import com.ntv2.app.core.backend.BackendSession
import com.ntv2.app.core.backend.BackendTokenStore
import com.ntv2.app.core.backend.BackendTokens
import com.ntv2.app.core.backend.HttpTransport
import com.ntv2.app.core.backend.SupabaseClient
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TelegramLinkRepositoryTest {

    /** Status responde "não ligado" até [linkedAfter] consultas; depois, ligado. */
    private class FakeServer(
        private val linkedAfter: Int,
        private val member: Boolean = true,
        /** IDs do Telegram da conta; depois do telegram_link_start, [idsAfterStart] (null = não muda). */
        private val idsBefore: String = "[42]",
        private val idsAfterStart: String? = null
    ) : HttpTransport {
        val paths = mutableListOf<String>()
        val startBodies = mutableListOf<String>()
        private var statusCalls = 0
        private var started = false
        override fun execute(request: BackendRequest): BackendResponse {
            val path = request.url.substringAfter("54321")
            paths += path
            if (path.endsWith("/rpc/telegram_link_start")) startBodies += request.body.orEmpty()
            return when {
                path.startsWith("/auth/v1/signup") ->
                    BackendResponse(200, """{"access_token":"t1","refresh_token":"r1","expires_in":3600,"user":{"id":"u1"}}""")
                path.endsWith("/rpc/telegram_link_status") ->
                    if (statusCalls++ >= linkedAfter) BackendResponse(200, """{"linked":true,"member":$member,"username":"ana","telegram_ids":${if (started && idsAfterStart != null) idsAfterStart else idsBefore}}""")
                    else BackendResponse(200, """{"linked":false,"member":false,"username":null,"telegram_ids":[]}""")
                path.endsWith("/rpc/telegram_link_start") -> {
                    started = true
                    BackendResponse(200, """{"nonce":"0123456789abcdef0123456789abcdef","expires_at":"2026-12-15T20:00:00+00:00"}""")
                }
                else -> BackendResponse(404, "")
            }
        }
    }

    private class MemoryTokens : BackendTokenStore {
        var tokens: BackendTokens? = null
        override suspend fun load() = tokens
        override suspend fun save(tokens: BackendTokens) { this.tokens = tokens }
        override suspend fun clear() { tokens = null }
    }

    private val sent = mutableListOf<Pair<String, String>>()
    private val changes = mutableListOf<String>()
    private var mark: String? = null
    private var clock = 1_000L

    private fun repo(server: FakeServer, bot: String? = "nbrLoginBot", sendOk: Boolean = true): TelegramLinkRepository {
        val client = SupabaseClient(BackendConfig("http://local:54321", "anon"), server)
        return TelegramLinkRepository(
            client, BackendSession(client, MemoryTokens()), { bot },
            sendBotStart = { b, p -> sent += b to p; sendOk }, deviceName = { "TV · AFTKM" },
            onAccountChanged = { changes += "sync" },
            loadMark = { mark }, saveMark = { mark = it }, now = { clock },
            pollIntervalMs = 1, pollAttempts = 3
        )
    }

    @Test
    fun `ja ligado nao manda nada ao bot`() = runTest {
        val s = repo(FakeServer(linkedAfter = 0)).ensureLinked(TG)
        assertEquals(TelegramLinkStatus(true, true, "ana", listOf(42L)), s)
        assertEquals(emptyList<Pair<String, String>>(), sent)
        assertEquals(emptyList<String>(), changes)
    }

    @Test
    fun `manda o codigo ao bot e espera o webhook`() = runTest {
        val server = FakeServer(linkedAfter = 2)
        val s = repo(server).ensureLinked(TG)
        assertEquals(listOf("""{"device_name":"TV · AFTKM"}"""), server.startBodies)
        assertEquals("ana", s?.username)
        assertEquals(listOf("nbrLoginBot" to "0123456789abcdef0123456789abcdef"), sent)
        assertEquals(listOf("sync"), changes)
    }

    @Test
    fun `ligado fora do canal manda de novo sem esperar nem sincronizar`() = runTest {
        val s = repo(FakeServer(linkedAfter = 0, member = false)).ensureLinked(TG)
        assertEquals(TelegramLinkStatus(true, false, "ana", listOf(42L)), s)
        assertEquals(1, sent.size)
        assertEquals(emptyList<String>(), changes)
        assertNull(mark)
    }

    @Test
    fun `marca de membro pula a consulta por um dia`() = runTest {
        val server = FakeServer(linkedAfter = 0)
        repo(server).ensureLinked(TG)
        fun statusCalls() = server.paths.count { it.endsWith("/rpc/telegram_link_status") }
        val calls = statusCalls()
        clock += TelegramLinkRepository.MARK_TTL_MS - 1
        assertNull(repo(server).ensureLinked(TG))
        assertEquals(calls, statusCalls())
        repo(server).ensureLinked(TG + 1)  // outro Telegram: consulta (e manda o código)
        assertEquals(calls + 1 + 3, statusCalls())
        clock += 1
        mark = "$TG:u1:1000"
        assertEquals("ana", repo(server).ensureLinked(TG)?.username)  // venceu: consulta
    }

    @Test
    fun `outra pessoa no aparelho liga o proprio Telegram`() = runTest {
        // Conta do aparelho já é do Telegram 7 (outra pessoa); o 42 acabou de entrar.
        val s = repo(FakeServer(linkedAfter = 0, idsBefore = "[7]", idsAfterStart = "[7,42]")).ensureLinked(TG)
        assertEquals(listOf(7L, 42L), s?.telegramIds)
        assertEquals(1, sent.size)
        assertEquals(listOf("sync"), changes)
    }

    @Test
    fun `desiste sem bot, com envio falho ou sem resposta`() = runTest {
        assertNull(repo(FakeServer(linkedAfter = 99), bot = null).ensureLinked(TG))
        assertNull(repo(FakeServer(linkedAfter = 99), sendOk = false).ensureLinked(TG))
        assertNull(repo(FakeServer(linkedAfter = 99)).ensureLinked(TG))
        assertEquals(emptyList<String>(), changes)
    }

    private companion object {
        const val TG = 42L
    }
}
