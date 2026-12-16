package com.ntv2.app.core.backend.notifications

import com.ntv2.app.core.backend.BackendConfig
import com.ntv2.app.core.backend.BackendResponse
import com.ntv2.app.core.backend.HttpTransport
import com.ntv2.app.core.backend.SupabaseClient
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationsRepositoryTest {

    private val bodies = mutableListOf<String?>()

    private fun repo(calls: MutableList<String>, respond: (String) -> BackendResponse): NotificationsRepository {
        val transport = HttpTransport { req ->
            val path = req.url.substringAfter("/rest/v1/")
            calls += path
            bodies += req.body
            respond(path)
        }
        val client = SupabaseClient(BackendConfig("http://local", "anon"), transport, maxAttempts = 1)
        client.tokenProvider = { "t1" }
        return NotificationsRepository(client)
    }

    private val sample = """{"unread":true,"items":[
        {"id":3,"kind":"request_done","title":"Pedido atendido: Matrix (1999)","body":"Já está no NTV.","ref":"m_603","created_at":"2026-12-10T10:00:00Z","read":false},
        {"id":2,"kind":"tipo_novo","title":"Novidade","body":null,"ref":null,"created_at":"2026-12-09T10:00:00Z","read":true},
        {"id":1,"kind":"x","title":"","read":true}]}"""

    @Test
    fun `le a caixa, ignora aviso sem titulo e aceita tipo desconhecido`() = runTest {
        val r = repo(mutableListOf()) { BackendResponse(200, sample) }
        r.refresh()
        val s = r.state.value
        assertTrue(s.unread)
        assertEquals(listOf(3L, 2L), s.items.map { it.id })
        assertEquals(NotificationKind.RequestDone, NotificationKind.of(s.items[0].kind))
        assertEquals("m_603", s.items[0].ref)
        assertEquals(NotificationKind.Other, NotificationKind.of(s.items[1].kind))
        assertEquals(null, s.items[1].body)
    }

    @Test
    fun `abrir a caixa apaga a bolinha e avisa o servidor uma vez`() = runTest {
        val calls = mutableListOf<String>()
        val r = repo(calls) { path -> if (path.endsWith("my_notifications")) BackendResponse(200, sample) else BackendResponse(200, "1") }
        r.refresh()
        r.markAllRead()
        assertFalse(r.state.value.unread)
        assertTrue(r.state.value.items.all { it.read })
        r.markAllRead() // já lido: não chama de novo
        assertEquals(1, calls.count { it.endsWith("mark_notifications_read") })
        // Só o aviso não lido que estava na tela (id 3); um que chegue depois fica para a bolinha.
        assertEquals("""{"ids":[3]}""", bodies[calls.indexOfFirst { it.endsWith("mark_notifications_read") }])
    }

    @Test
    fun `backend sem a funcao fica vazio`() = runTest {
        val r = repo(mutableListOf()) { BackendResponse(404, """{"code":"PGRST202"}""") }
        r.refresh()
        assertFalse(r.state.value.unread)
        assertTrue(r.state.value.items.isEmpty())
    }

    private fun withRef(ref: String?) = AppNotification(1, "request_done", "t", null, ref, null, false)

    @Test
    fun `titleRef de titulo valido`() {
        assertEquals("m_603", withRef("m_603").titleRef())
        assertEquals("s_95396", withRef("s_95396").titleRef())
    }

    @Test
    fun `titleRef ignora outros`() {
        listOf(null, "", "pay_12", "m_abc").forEach { assertEquals(null, withRef(it).titleRef()) }
    }
}
