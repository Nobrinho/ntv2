package com.ntv2.app.core.backend.notifications

import com.ntv2.app.core.backend.BackendException
import com.ntv2.app.core.backend.SupabaseClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/** Um aviso da conta (resposta a pedido, denúncia, pagamento, mensagem do administrador). */
data class AppNotification(
    val id: Long,
    /** Tipo vindo do servidor; ver [NotificationKind]. Tipos novos chegam aqui sem versão nova do app. */
    val kind: String,
    val title: String,
    val body: String?,
    /** Referência do tipo: `ntv_id` do título (pedido/denúncia) ou id do pagamento. */
    val ref: String?,
    val createdAtIso: String?,
    val read: Boolean
)

private val TITLE_REF = Regex("^[ms]_\\d+$")

/** `ntv_id` do título que o aviso abre (`m_<tmdb>` filme, `s_<tmdb>` série); outro ref (pagamento etc.) = null. */
fun AppNotification.titleRef(): String? = ref?.takeIf { TITLE_REF.matches(it) }

data class NotificationsState(
    /** Há aviso não lido na conta: acende a bolinha no ícone do perfil. */
    val unread: Boolean = false,
    val items: List<AppNotification> = emptyList()
)

/** Tipos conhecidos (contrato em ntv2-backend/CONTRATO.md, "Avisos da conta"). */
enum class NotificationKind(val wire: String) {
    RequestDone("request_done"),
    RequestRejected("request_rejected"),
    ReportResolved("report_resolved"),
    ReportClosed("report_closed"),
    PaymentApproved("payment_approved"),
    PaymentRefunded("payment_refunded"),
    AdminMessage("admin_message"),
    /** Tipo que esta versão do app não conhece: mostra só título e texto. */
    Other("");

    companion object {
        fun of(wire: String): NotificationKind = entries.firstOrNull { it.wire == wire && it != Other } ?: Other
    }
}

/**
 * Caixa de avisos da conta (`my_notifications` / `mark_notifications_read`). Por conta: lido num
 * aparelho, a bolinha some nos outros na próxima atualização.
 */
class NotificationsRepository(private val client: SupabaseClient) {
    private val _state = MutableStateFlow(NotificationsState())
    val state: StateFlow<NotificationsState> = _state.asStateFlow()

    /** Busca no servidor. Backend sem a função (404): fica vazio. Outras falhas propagam. */
    suspend fun refresh() {
        val body = try {
            client.rpc("my_notifications", "{}")
        } catch (e: BackendException) {
            if (e.code == 404) return else throw e
        }
        _state.value = parseNotifications(body)
    }

    /**
     * Abriu a caixa: apaga a bolinha na hora e avisa o servidor (falha propaga; a próxima atualização corrige).
     * Marca só os avisos mostrados: um que chegou depois da última leitura continua não lido.
     */
    suspend fun markAllRead() {
        val shown = _state.value
        if (!shown.unread) return
        val ids = shown.items.filter { !it.read }.map { it.id }
        _state.update { s -> s.copy(unread = false, items = s.items.map { it.copy(read = true) }) }
        if (ids.isNotEmpty()) client.rpc("mark_notifications_read", JSONObject().put("ids", JSONArray(ids)).toString())
    }
}

internal fun parseNotifications(json: String): NotificationsState {
    val o = JSONObject(json)
    val arr = o.optJSONArray("items")
    val items = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
        val n = arr!!.optJSONObject(i) ?: return@mapNotNull null
        val title = n.str("title") ?: return@mapNotNull null
        AppNotification(
            id = n.optLong("id"),
            kind = n.str("kind").orEmpty(),
            title = title,
            body = n.str("body"),
            ref = n.str("ref"),
            createdAtIso = n.str("created_at"),
            read = n.optBoolean("read", true)
        )
    }
    return NotificationsState(unread = o.optBoolean("unread", items.any { !it.read }), items = items)
}

private fun JSONObject.str(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
