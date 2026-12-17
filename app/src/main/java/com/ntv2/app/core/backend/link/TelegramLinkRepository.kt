package com.ntv2.app.core.backend.link

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ntv2.app.core.backend.BackendSession
import com.ntv2.app.core.backend.SupabaseClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.json.JSONObject

private val Context.telegramLinkStore by preferencesDataStore(name = "telegram_link")
private val markKey = stringPreferencesKey("member_mark")

/** Marca local de [TelegramLinkRepository] guardada no DataStore. */
suspend fun Context.loadTelegramLinkMark(): String? = telegramLinkStore.data.first()[markKey]
suspend fun Context.saveTelegramLinkMark(mark: String) { telegramLinkStore.edit { it[markKey] = mark } }

/** Situação da conta deste aparelho no backend (RPC telegram_link_status). */
data class TelegramLinkStatus(
    val linked: Boolean,
    val member: Boolean,
    val username: String?,
    /** IDs do Telegram ligados à conta (mais de um quando contas se juntaram). */
    val telegramIds: List<Long> = emptyList()
)

/**
 * Liga a conta do aparelho ao usuário do Telegram (contrato em ntv2-backend/CONTRATO.md, "Conta ligada
 * ao Telegram"). O app pede um código, manda "/start <código>" ao bot pelo TDLib e o webhook do bot
 * confirma com o ID que o próprio Telegram informa: o app nunca diz quem é. Sem a pessoa tocar em nada.
 */
class TelegramLinkRepository(
    private val client: SupabaseClient,
    private val session: BackendSession,
    private val botUsername: () -> String?,
    private val sendBotStart: suspend (bot: String, parameter: String) -> Boolean,
    /** Nome que aparece em "Conectar aparelhos" (ex.: "TV · AFTKM"). */
    private val deviceName: () -> String? = { null },
    private val onAccountChanged: () -> Unit = {},
    /** Marca "este Telegram, neste usuário do backend, já é membro" (`tg:usuário:quando`); null = nenhuma. */
    private val loadMark: suspend () -> String? = { null },
    private val saveMark: suspend (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val pollIntervalMs: Long = POLL_INTERVAL_MS,
    private val pollAttempts: Int = POLL_ATTEMPTS
) {
    private val _checked = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** O vínculo já foi tentado nesta execução (deu certo ou não): o aviso de catálogo recusado espera por ele. */
    val checked: kotlinx.coroutines.flow.StateFlow<Boolean> get() = _checked

    /** Marca [checked] depois da tentativa ([ensureLinked] + a releitura do catálogo). */
    fun markChecked() { _checked.value = true }

    suspend fun status(): TelegramLinkStatus {
        session.userId()
        val json = JSONObject(client.rpc("telegram_link_status", "{}"))
        return TelegramLinkStatus(
            linked = json.optBoolean("linked"),
            member = json.optBoolean("member"),
            username = json.optString("username").takeIf { it.isNotBlank() && it != "null" },
            telegramIds = json.optJSONArray("telegram_ids")?.let { a -> List(a.length()) { a.getLong(it) } }.orEmpty()
        )
    }

    /**
     * Já ligado e membro → devolve o status (null se a marca local ainda vale e nem consultou).
     * Senão manda o código ao bot; se ainda não estava ligado, espera o webhook confirmar.
     * Devolve null se não deu (sem bot configurado, envio falhou ou o webhook não respondeu a tempo).
     */
    suspend fun ensureLinked(telegramUserId: Long): TelegramLinkStatus? {
        val bot = botUsername() ?: return null
        val backendUser = session.userId() ?: return null
        val markPrefix = "$telegramUserId:$backendUser:"
        // Membro confirmado há menos de MARK_TTL_MS: não consulta. Vence sozinho para pegar o que mudou
        // no servidor (apagar meus dados, saiu do canal, sessão do backend nova).
        val mark = loadMark()
        if (mark != null && mark.startsWith(markPrefix) &&
            now() - (mark.removePrefix(markPrefix).toLongOrNull() ?: 0L) in 0 until MARK_TTL_MS
        ) return null
        val before = status()
        // A conta do aparelho pode ser de outro Telegram (outra pessoa entrou no mesmo aparelho).
        val mine = telegramUserId in before.telegramIds
        if (mine && before.member) {
            saveMark(markPrefix + now())
            return before
        }
        val nonce = JSONObject(client.rpc("telegram_link_start", JSONObject().put("device_name", deviceName()).toString())).getString("nonce")
        if (!sendBotStart(bot, nonce)) return null
        // Este Telegram já está na conta, mas fora do canal: o webhook reconfere (a pessoa pode ter
        // entrado depois). A conta não muda, então não há o que esperar.
        if (mine) return before
        repeat(pollAttempts) {
            delay(pollIntervalMs)
            val s = status()
            if (telegramUserId in s.telegramIds) {
                // A conta pode ter mudado (mesmo Telegram em outro aparelho): sincroniza tudo de novo.
                onAccountChanged()
                if (s.member) saveMark(markPrefix + now())
                return s
            }
        }
        return null
    }

    companion object {
        const val POLL_INTERVAL_MS = 2_000L
        const val POLL_ATTEMPTS = 15
        const val MARK_TTL_MS = 24 * 60 * 60 * 1000L
    }
}
