package com.ntv2.app.core.telegram.tdlib

import android.content.Context
import android.os.Build
import android.util.Log
import com.ntv2.app.BuildConfig
import com.ntv2.app.core.multipart.PartResolver
import com.ntv2.app.core.telegram.auth.TdAuthorizationState
import com.ntv2.app.core.telegram.auth.TdlibAuthGateway
import com.ntv2.app.core.telegram.channels.TelegramChatSummary
import com.ntv2.app.core.telegram.channels.TelegramChatType
import com.ntv2.app.core.telegram.channels.TdlibChannelsGateway
import com.ntv2.app.core.telegram.media.MovieMetadataParser
import com.ntv2.app.core.telegram.media.TelegramVideoMessage
import com.ntv2.app.core.telegram.media.TelegramVideoPage
import com.ntv2.app.core.telegram.media.TelegramVideoPartRef
import com.ntv2.app.core.telegram.media.TelegramVideoParts
import com.ntv2.app.core.telegram.media.TdlibMediaGateway
import com.ntv2.app.core.telegram.media.TdlibPlaybackFileState
import com.ntv2.app.core.telegram.media.TdlibPlaybackGateway
import com.ntv2.app.core.telegram.media.StorageFileKind
import com.ntv2.app.core.telegram.media.TdlibStorageGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.text.Normalizer
import kotlin.coroutines.resume

data class TdlibRuntimeConfig(
    val enabled: Boolean,
    val apiId: Int,
    val apiHash: String
)

class RealTdlibGateway(
    context: Context,
    private val config: TdlibRuntimeConfig,
    /** Catálogo local (flag `remote_catalog`); null ou sem item = cartão montado da legenda, como antes. */
    private val catalogResolver: () -> com.ntv2.app.core.catalog.CatalogCardResolver? = { null }
) : TdlibAuthGateway, TdlibChannelsGateway, TdlibMediaGateway, TdlibPlaybackGateway, TdlibStorageGateway {
    companion object {
        private const val TAG = "RealTdlibGateway"
        private const val SMALL_FILE_TIMEOUT_MS = 8_000L
        private const val CLOSE_TIMEOUT_MS = 20_000L
        private const val PAGE_CONCURRENCY = 8

        // Trecho inicial baixado ao abrir um arquivo (suficiente para começar; o resto vem pela
        // janela deslizante durante a reprodução).
        private const val INITIAL_DOWNLOAD_LIMIT_BYTES = 8L * 1024L * 1024L

        @Volatile
        private var nativeProbeDone = false

        @Volatile
        private var nativeAvailable = false

        @Volatile
        private var nativeFailureReason: String? = null

        fun nativeFailureReason(): String? = nativeFailureReason

        fun isNativeTdlibAvailable(): Boolean {
            if (nativeProbeDone) return nativeAvailable
            synchronized(this) {
                if (nativeProbeDone) return nativeAvailable
                if (!hasTdApiGitCommitHashField()) {
                    nativeFailureReason =
                        "Incompatibilidade TDLib Java/JNI: TdApi.GIT_COMMIT_HASH ausente/inválido."
                    nativeAvailable = false
                    nativeProbeDone = true
                    Log.e(TAG, nativeFailureReason ?: "TDLib Java/JNI mismatch")
                    return false
                }
                nativeAvailable = loadNative("tdjni") || loadNative("tdjsonjava")
                if (!nativeAvailable && nativeFailureReason == null) {
                    nativeFailureReason = "Biblioteca nativa TDLib não encontrada ou inválida."
                }
                if (!nativeAvailable) {
                    Log.e(TAG, nativeFailureReason ?: "Falha ao carregar TDLib nativa")
                }
                nativeProbeDone = true
                return nativeAvailable
            }
        }

        private fun loadNative(name: String): Boolean {
            return runCatching {
                System.loadLibrary(name)
                true
            }.getOrElse {
                nativeFailureReason = it.message ?: "Falha ao carregar biblioteca TDLib '$name'."
                Log.e(TAG, "Falha em System.loadLibrary('$name')", it)
                false
            }
        }

        private fun hasTdApiGitCommitHashField(): Boolean {
            return runCatching {
                val field = TdApi::class.java.getDeclaredField("GIT_COMMIT_HASH")
                field.type == String::class.java || field.type == Array<String>::class.java
            }.getOrDefault(false)
        }
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()

    @Volatile
    private var client: Client? = null
    // Geração do cliente atual: o Closed do cliente ANTIGO (pós-logout) chega na thread do TDLib
    // depois que logout() já criou o novo; sem isto o ClearClient atrasado zerava o cliente NOVO
    // ("TDLib client not initialized" ao tentar entrar de novo).
    @Volatile private var clientGeneration = 0
    private val auth = MutableStateFlow<TdAuthorizationState>(TdAuthorizationState.Unknown)
    // Acessado pela thread de callback do TDLib (handleUpdate) e por corrotinas.
    private val fileStates = java.util.concurrent.ConcurrentHashMap<Int, MutableStateFlow<TdlibPlaybackFileState>>()

    override val authorizationState: Flow<TdAuthorizationState> = auth.asStateFlow()

    // Estado da conexão do TDLib com os servidores. Começa "pronto" até o 1º UpdateConnectionState.
    private val connectionReady = MutableStateFlow(true)
    override val networkReady: kotlinx.coroutines.flow.StateFlow<Boolean> = connectionReady.asStateFlow()

    init {
        registerNetworkCallback()
    }

    /**
     * Informa o TDLib das trocas de rede. Sem isso, após muito tempo em segundo plano (ou troca de
     * Wi‑Fi) os sockets antigos morriam em silêncio e o TDLib insistia neles por um bom tempo:
     * vídeos demoravam/falhavam até ele perceber sozinho.
     */
    private fun registerNetworkCallback() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) = refreshNetwork()
            override fun onLost(network: android.net.Network) {
                // Na troca de rede (Wi-Fi → cabo) o onLost da antiga pode chegar depois do onAvailable
                // da nova: só avisa "sem rede" se não houver outra ativa.
                if (cm.activeNetwork == null) client?.send(TdApi.SetNetworkType(TdApi.NetworkTypeNone()), null)
                else refreshNetwork()
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(callback)
            } else {
                // Android 6 não tem registerDefaultNetworkCallback: escuta qualquer rede com internet.
                val request = android.net.NetworkRequest.Builder()
                    .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(request, callback)
            }
        }.onFailure { Log.w(TAG, "Sem callback de rede", it) }
    }

    override suspend fun pingTelegramMs(): Long? {
        ensureConfigured()
        // 1) PingProxy(0): abre uma conexão NOVA e crua com o servidor principal só para medir.
        //    Em algumas redes/aparelhos isso falha ou estoura o tempo mesmo com o app funcionando
        //    (a conexão já aberta do app segue ok) — por isso não é a única medida.
        val ping = withTimeoutOrNull(8_000L) { send(TdApi.PingProxy(0)) }
        if (ping is TdApi.Seconds) return (ping.seconds * 1000).toLong()
        Log.w(TAG, "PingProxy(0) falhou: ${(ping as? TdApi.Error)?.let { "${it.code} ${it.message}" } ?: "tempo esgotado"}")
        // 2) TestNetwork: requisição simples pela conexão que o app já usa — mede o que importa.
        val start = android.os.SystemClock.elapsedRealtime()
        val test = withTimeoutOrNull(10_000L) { send(TdApi.TestNetwork()) }
        if (test is TdApi.Ok) return android.os.SystemClock.elapsedRealtime() - start
        Log.w(TAG, "TestNetwork falhou: ${(test as? TdApi.Error)?.let { "${it.code} ${it.message}" } ?: "tempo esgotado"}")
        return null
    }

    /** SetNetworkType com o tipo atual: o TDLib descarta as conexões e reconecta na hora. */
    override fun refreshNetwork() {
        val active = client ?: return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val caps = runCatching { cm?.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        val type: TdApi.NetworkType = when {
            caps == null -> TdApi.NetworkTypeOther()
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> TdApi.NetworkTypeWiFi()
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ->
                TdApi.NetworkTypeMobile()
            else -> TdApi.NetworkTypeOther()
        }
        active.send(TdApi.SetNetworkType(type), null)
    }

    // Sinal one-shot de sessão revogada externamente. replay=1 sobrevive à recriação do cliente
    // (que emite WaitPhoneNumber logo em seguida) e garante entrega mesmo se o coletor for lento.
    private val _sessionRevoked = MutableSharedFlow<Unit>(
        replay = 1,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val sessionRevoked: Flow<Unit> = _sessionRevoked.asSharedFlow()

    // true enquanto a sessão esteve autenticada (Ready). Base para classificar uma queda como
    // revogação externa vs. um fluxo normal de login (que nunca esteve Ready).
    @Volatile private var wasReady = false
    // Ligado durante logout()/close() iniciados pelo usuário, para NÃO tratar a queda como revogação.
    @Volatile private var userInitiatedLogout = false

    private val authReducer = TdlibAuthReducer()

    // Chave do banco do TDLib (cifrada pelo Android Keystore). Ver openDatabase().
    private val dbKeyStore by lazy { TdlibDatabaseKeyStore(appContext) }

    /** Classifica e trata uma perda de sessão involuntária (revogação externa). Idempotente.
     *  Apenas SINALIZA — o app reage com o mesmo fluxo do logout manual (logout()), que fecha e
     *  recria o cliente com feedback visual. Não recriamos o cliente aqui para não duplicar o fluxo. */
    private fun onSessionRevoked() {
        if (userInitiatedLogout || !wasReady) return
        wasReady = false
        _sessionRevoked.tryEmit(Unit)
        auth.value = TdAuthorizationState.SessionExpired
    }

    override suspend fun initialize() {
        // Apenas cria o cliente. O estado inicial (WaitTdlibParameters → Ready/WaitPhoneNumber)
        // chega pelo update (handleUpdate). NÃO chamamos GetAuthorizationState aqui: isso rodava
        // mapAuthorizationState em paralelo com o update e disparava SetTdlibParameters duas vezes,
        // resetando o TDLib (Ready → WaitTdlibParameters → travado).
        ensureConfigured()
    }

    override suspend fun requestQrCodeAuthentication() {
        if (!config.enabled) return
        ensureClient()
        // Alternar para QR depois de já ter enviado o número (WaitCode) ou estar em 2FA (WaitPassword):
        // recria o cliente para voltar a WaitPhoneNumber e então pedir o QR (evita recusa por query
        // pendente). Mesmo mecanismo do caminho QR→telefone.
        if (auth.value is TdAuthorizationState.WaitCode || auth.value is TdAuthorizationState.WaitPassword) {
            restartUnauthenticatedClient()
        }
        sendAuth(TdApi.RequestQrCodeAuthentication(longArrayOf()))
    }

    override suspend fun setAuthenticationPhoneNumber(phoneNumber: String) {
        Log.i(TAG, "auth: enviando telefone (gen=$clientGeneration, client=${client != null}, estado=${auth.value})")
        ensureConfigured()
        // SetAuthenticationPhoneNumber só é aceito em WaitPhoneNumber. Se um QR já foi solicitado,
        // o TDLib fica em WaitOtherDeviceConfirmation e recusa ("call to ... unexpected"). Nesse
        // caso recriamos o cliente (Close → novo cliente → WaitPhoneNumber) antes de enviar.
        if (auth.value is TdAuthorizationState.WaitQrCode) {
            restartUnauthenticatedClient()
        }
        sendAuth(TdApi.SetAuthenticationPhoneNumber(phoneNumber, null))
    }

    override suspend fun checkAuthenticationCode(code: String) {
        ensureConfigured()
        sendAuth(TdApi.CheckAuthenticationCode(code))
    }

    override suspend fun checkAuthenticationPassword(password: String) {
        ensureConfigured()
        sendAuth(TdApi.CheckAuthenticationPassword(password))
    }

    /** Espera o fechamento REAL do cliente (Closed sem motivo); o "Closing" também vira Closed(motivo). */
    private suspend fun awaitRealClose(): Boolean =
        withTimeoutOrNull(CLOSE_TIMEOUT_MS) {
            auth.first { it is TdAuthorizationState.Closed && it.reason == null }
        } != null

    /**
     * Abrir outro cliente no mesmo banco com o antigo ainda fechando trava o td.binlog (o TDLib aborta o
     * processo ou corrompe o banco). Sem o Closed no prazo, não recria: mostra erro para tentar de novo.
     */
    private fun closeTimedOut(step: String) {
        Log.w(TAG, "auth: $step sem Closed em ${CLOSE_TIMEOUT_MS}ms; cliente antigo mantido")
        auth.value = TdAuthorizationState.Error("O Telegram está demorando para responder. Tente de novo.")
    }

    /**
     * Sai de um passo de login em andamento (QR, código, senha) de volta a WaitPhoneNumber. Fechar e
     * reabrir o MESMO banco não basta: o TDLib persiste o passo e volta nele (ex.: de novo no QR, onde
     * o telefone é recusado com "Call to setAuthenticationPhoneNumber unexpected"). Como ainda não há
     * sessão (nada a perder), fecha o cliente, apaga o banco e cria um cliente novo, que começa limpo.
     */
    private suspend fun restartUnauthenticatedClient() {
        Log.i(TAG, "auth: reiniciando login do zero (gen=$clientGeneration, estado=${auth.value})")
        runCatching { send(TdApi.Close()) }
        val closed = awaitRealClose()
        if (!closed) return closeTimedOut("reinício do login")
        Log.i(TAG, "auth: cliente fechado; apagando banco não autenticado")
        client = null
        runCatching { tdlibDbDir.deleteRecursively() }
            .onFailure { Log.w(TAG, "auth: não apagou o banco: ${it.message}") }
        ensureClient()
        val phone = withTimeoutOrNull(8_000L) { auth.first { it is TdAuthorizationState.WaitPhoneNumber } }
        Log.i(TAG, "auth: após reinício, estado=${auth.value} (WaitPhoneNumber ${if (phone != null) "ok" else "NÃO chegou"})")
    }

    // Comandos de autorização retornam o erro no resultado (não como update de estado). Sem checar,
    // número/código/senha inválidos — ou um estado incompatível — ficariam sem feedback na tela.
    // Lança em vez de mudar o estado: o data source captura e mostra a mensagem preservando o passo
    // atual (código/senha errados não devem jogar o usuário de volta à entrada de telefone).
    private suspend fun sendAuth(function: TdApi.Function<out TdApi.Object>) {
        val result = send(function)
        if (result is TdApi.Error) {
            throw IllegalStateException(authErrorMessage(result))
        }
    }

    private fun authErrorMessage(error: TdApi.Error): String {
        val raw = error.message ?: ""
        return when {
            raw.contains("PHONE_NUMBER_INVALID") -> "Número de telefone inválido."
            raw.contains("PHONE_NUMBER_BANNED") -> "Este número está banido no Telegram."
            raw.contains("PHONE_NUMBER_FLOOD") -> "Muitas tentativas com este número. Aguarde um pouco."
            raw.contains("PHONE_CODE_INVALID") || raw.contains("PHONE_CODE_EMPTY") -> "Código inválido."
            raw.contains("PHONE_CODE_EXPIRED") -> "Código expirado. Reenvie o código."
            raw.contains("PASSWORD_HASH_INVALID") || raw.contains("PASSWORD_INVALID") -> "Senha incorreta."
            raw.startsWith("FLOOD_WAIT") -> {
                val secs = raw.substringAfter("FLOOD_WAIT_", "").toIntOrNull()
                if (secs != null) "Muitas tentativas. Tente novamente em ${secs}s." else "Muitas tentativas. Aguarde e tente novamente."
            }
            raw.isBlank() -> "Falha na autenticação (código ${error.code})."
            else -> raw
        }
    }

    override suspend fun logout() {
        if (!config.enabled) return
        // Logout VOLUNTÁRIO: a queda que se segue (LoggingOut → Closed → WaitPhoneNumber) não deve
        // ser classificada como revogação externa.
        userInitiatedLogout = true
        wasReady = false
        Log.i(TAG, "auth: logout() início (gen=$clientGeneration, client=${client != null}, estado=${auth.value})")
        try {
            auth.value = TdAuthorizationState.LoggingOut
            runCatching { send(TdApi.LogOut()) }
                .onFailure { Log.w(TAG, "auth: LogOut falhou: ${it.message}") }
            // O TDLib exige um cliente NOVO para autenticar após LogOut. Esperamos o fechamento
            // (LogOut → Closed), zeramos o cliente e criamos um novo, que fluirá para WaitPhoneNumber
            // via updates — momento em que a UI pede o QR. Sem isso, o re-login não gerava QR.
            val closed = awaitRealClose()
            if (!closed) return closeTimedOut("logout")
            Log.i(TAG, "auth: logout() Closed recebido; recriando cliente (gen=$clientGeneration)")
            client = null
            // ensureClient() cria um cliente novo e já reseta o guard de parâmetros (onClientCreated).
            runCatching { ensureClient() }
                .onFailure { Log.e(TAG, "auth: logout() não conseguiu criar o cliente novo", it) }
            Log.i(TAG, "auth: logout() fim (gen=$clientGeneration, client=${client != null})")
        } finally {
            userInitiatedLogout = false
        }
    }

    override suspend fun close() {
        if (!config.enabled) return
        userInitiatedLogout = true
        try {
            send(TdApi.Close())
        } finally {
            userInitiatedLogout = false
        }
    }

    override suspend fun verifySessionActive() {
        if (!config.enabled || client == null) return
        // Só faz sentido quando julgamos estar logados: um GetMe que volta 401 = sessão revogada.
        if (auth.value !is TdAuthorizationState.Ready) return
        val result = runCatching { send(TdApi.GetMe()) }.getOrNull() ?: return
        if (result is TdApi.Error && isUnauthorized(result)) onSessionRevoked()
    }

    /** Erro do TDLib que indica sessão inválida/revogada (não um erro de request qualquer). */
    private fun isUnauthorized(error: TdApi.Error): Boolean {
        if (error.code == 401) return true
        val msg = error.message ?: return false
        return msg.contains("UNAUTHORIZED", ignoreCase = true) ||
            msg.contains("AUTH_KEY_UNREGISTERED", ignoreCase = true) ||
            msg.contains("SESSION_REVOKED", ignoreCase = true) ||
            msg.contains("SESSION_EXPIRED", ignoreCase = true)
    }

    override suspend fun listChats(limit: Int): List<TelegramChatSummary> {
        ensureConfigured()
        // GetChats sozinho pode vir vazio numa sessão nova: LoadChats popula as listas. Inclui os
        // ARQUIVADOS — no Telegram é comum arquivar canais, e antes eles nunca apareciam no app.
        val main = TdApi.ChatListMain()
        val archive = TdApi.ChatListArchive()
        var mainIds = longArrayOf()
        var archiveIds = longArrayOf()
        // Logo após o login a lista vinha VAZIA (o TDLib ainda sincronizava a sessão nova com o
        // servidor) e a tela de canais ficava sem nada até reiniciar o app. Conta logada sempre tem
        // ao menos um chat: lista vazia = ainda sincronizando → espera a conexão e tenta de novo.
        for (attempt in 1..ChatListLoading.EMPTY_LIST_ATTEMPTS) {
            withTimeoutOrNull(ChatListLoading.CONNECTION_WAIT_MS) { connectionReady.first { it } }
            loadChatList(main, limit)
            loadChatList(archive, limit)
            mainIds = (send(TdApi.GetChats(main, limit)) as? TdApi.Chats)?.chatIds ?: longArrayOf()
            archiveIds = (send(TdApi.GetChats(archive, limit)) as? TdApi.Chats)?.chatIds ?: longArrayOf()
            if (!ChatListLoading.looksUnsynced(mainIds, archiveIds)) break
            if (attempt < ChatListLoading.EMPTY_LIST_ATTEMPTS) {
                Log.w(TAG, "listChats: lista vazia (tentativa $attempt) — sessão ainda sincronizando")
                delay(ChatListLoading.EMPTY_LIST_RETRY_MS * attempt)
            }
        }
        val chatIds = ChatListLoading.mergeChatIds(mainIds, archiveIds, limit)

        // Resolve os chats em paralelo (antes: N+1 serial, ~1 round-trip por chat).
        return coroutineScope {
            chatIds
                .map { chatId ->
                    async {
                        val chat = send(TdApi.GetChat(chatId)) as? TdApi.Chat ?: return@async null
                        val summary = mapChat(chat)
                        // Baixa a miniatura do avatar (arquivo pequeno) para termos um caminho
                        // local — sem isso photo.small.local.path fica vazio e nada é exibido. Só
                        // de canais/supergrupos (os únicos listados no app): antes baixava de TODOS
                        // os chats, inclusive conversas privadas, e a 1ª carga esperava por isso.
                        val listed = summary.type == TelegramChatType.Channel ||
                            summary.type == TelegramChatType.Supergroup
                        if (!listed) return@async summary
                        summary.copy(avatarPath = resolveAvatarPath(chat) ?: summary.avatarPath)
                    }
                }
                .awaitAll()
                .filterNotNull()
        }.also { chats ->
            Log.i(
                TAG,
                "listChats: principal=${mainIds.size} arquivados=${archiveIds.size} total=${chatIds.size} " +
                    "resolvidos=${chats.size} por tipo=${chats.groupingBy { it.type }.eachCount()}"
            )
        }
    }

    /**
     * Garante um caminho local para o avatar (foto pequena) do chat. Se já estiver baixado,
     * reaproveita; senão dispara um download síncrono — a foto small tem poucos KB, então é
     * rápido e roda em paralelo por chat. Retorna null quando o chat não tem foto.
     */
    private suspend fun resolveAvatarPath(chat: TdApi.Chat): String? {
        val small = chat.photo?.small ?: return null
        small.local?.let { local ->
            if (local.isDownloadingCompleted && local.path.isNotBlank()) return local.path
        }
        val file = downloadSmallFile(small.id) ?: return null
        return file.local?.path?.takeIf { it.isNotBlank() }
    }

    /**
     * Garante um caminho local para a miniatura do vídeo (arquivo pequeno). Reaproveita se já
     * baixada; senão baixa de forma síncrona (roda em paralelo por item). Null se não houver.
     */
    private suspend fun resolveThumbnailPath(thumbnail: TdApi.Thumbnail?): String? {
        val thumb = thumbnail?.file ?: return null
        thumb.local?.let { local ->
            if (local.isDownloadingCompleted && local.path.isNotBlank()) return local.path
        }
        val file = downloadSmallFile(thumb.id) ?: return null
        return file.local?.path?.takeIf { it.isNotBlank() }
    }

    /**
     * Anda para trás a partir do vídeo, PULANDO apenas outros vídeos (episódios irmãos), até a 1ª
     * FOTO com legenda de filme. Aceita esse pôster quando:
     *  - o título dele CASA com o nome do vídeo (filme A/B), OU
     *  - o vídeo faz parte da sequência de episódios sob ele (pulou ≥1 vídeo) — SÉRIE, OU
     *  - o nome do vídeo parece episódio ("Episódio/EP/Cap/Temporada/SxEy").
     * Para na 1ª mensagem que não seja vídeo nem foto-pôster (fronteira) → evita capa de outro post.
     * GetChatHistory pode voltar vazio na 1ª chamada enquanto carrega do servidor — 1 retry.
     */
    private suspend fun findMatchingPoster(
        chatId: Long,
        beforeMessageId: Long,
        videoName: String,
        videoTmdbId: String?
    ): TdApi.Message? {
        repeat(2) {
            val res = send(TdApi.GetChatHistory(chatId, beforeMessageId, 0, 12, false)) as? TdApi.Messages
            val msgs = res?.messages?.filterNotNull().orEmpty()
            if (msgs.isEmpty()) return@repeat // provável carregamento — tenta de novo
            var skipped = 0
            for (m in msgs) {
                val c = m.content
                if (isVideoMessage(c)) {
                    skipped++
                    if (skipped > 12) return null
                    continue
                }
                when (c) {
                    is TdApi.MessageText -> {
                        // Formato rico: mensagem de texto (metadados) antes do vídeo.
                        val meta = MovieMetadataParser.parse(c.text?.text)
                        return when {
                            // Amarra por ID: só usa o texto cujo TMDB casa com o do vídeo.
                            videoTmdbId != null -> if (meta.tmdbId == videoTmdbId) m else null
                            // Sem ID no vídeo: adjacência (compat) — 1 texto rico logo antes.
                            meta.isRich -> m
                            else -> null
                        }
                    }
                    is TdApi.MessagePhoto -> {
                        val cap = c.caption?.text
                        val posterTitle = cap?.let {
                            MovieMetadataParser.parse(it).title
                                ?: it.lineSequence().map { l -> l.trim() }.firstOrNull { l -> l.isNotEmpty() }
                        } ?: return null // foto sem legenda de filme = fronteira
                        // Aceita: filme (título casa) OU episódio de série (nome do vídeo parece
                        // episódio). NÃO aceita só por "pulou vídeos" — evitava capa de outro post.
                        val accept = titlesMatch(videoName, posterTitle) || looksLikeEpisode(videoName)
                        return if (accept) m else null
                    }
                    else -> return null // fronteira (texto/serviço) — não é o mesmo bloco
                }
            }
            return null // só vídeos na janela, sem foto
        }
        return null
    }

    /**
     * Dado um pôster (foto/texto) que casou na busca, acha o vídeo do MESMO post — normalmente a
     * mensagem logo APÓS o pôster (id maior). O offset negativo do GetChatHistory traz também as
     * mensagens mais novas; escolhemos o vídeo mais próximo (após, ou antes como fallback).
     */
    private suspend fun findVideoNearPoster(chatId: Long, posterId: Long): TdApi.Message? {
        repeat(2) {
            val res = send(TdApi.GetChatHistory(chatId, posterId, -9, 19, false)) as? TdApi.Messages
            val msgs = res?.messages?.filterNotNull().orEmpty()
            if (msgs.isEmpty()) return@repeat
            val videos = msgs.filter { isVideoMessage(it.content) }
            (videos.filter { it.id > posterId }.minByOrNull { it.id }
                ?: videos.filter { it.id < posterId }.maxByOrNull { it.id })
                ?.let { return it }
        }
        return null
    }

    /** Heurística: o nome parece de episódio de série (número no início, "Episódio", "EP", "Cap"…). */
    private fun looksLikeEpisode(name: String): Boolean {
        // Número no início: "1. Ausência", "2) ...", "03 - ...".
        if (RX_NUMBERED_PREFIX.containsMatchIn(name)) return true
        val n = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).replace(RX_COMBINING_MARKS, "")
        return RX_EPISODE_WORDS.containsMatchIn(n)
    }

    /** Casa dois títulos por conjunto de tokens (ignora acentos, [MKV], stopwords e tags técnicas). */
    private fun titlesMatch(a: String, b: String): Boolean {
        val ta = titleTokens(a)
        val tb = titleTokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return false
        if (ta.all { it in tb } || tb.all { it in ta }) return true
        val inter = ta.intersect(tb).size.toDouble()
        val union = (ta + tb).size.toDouble()
        return union > 0 && inter / union >= 0.6
    }

    private val TITLE_STOPWORDS = setOf("de", "da", "do", "das", "dos", "e", "a", "o", "os", "as", "um", "uma", "the", "of")

    private fun titleTokens(s: String): Set<String> =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(RX_COMBINING_MARKS, "")
            .replace(RX_BRACKETED, " ")
            .replace(RX_NON_ALNUM_SPACE, " ")
            .split(RX_WHITESPACE)
            .filter { it.length >= 2 && it !in TITLE_STOPWORDS && it !in VIDEO_TECH_TAGS }
            .toSet()

    /** Baixa o pôster (maior tamanho da foto) e retorna o caminho local; null se não houver. */
    private suspend fun resolvePosterPath(photo: TdApi.Photo): String? {
        val sizes = photo.sizes?.takeIf { it.isNotEmpty() } ?: return null
        // Escolhe a MENOR variante com largura suficiente para o card (evita baixar/decodificar o
        // pôster full-res). O Coil ainda reamostra para o tamanho exato do card.
        val size = sizes.filter { it.width >= 500 }.minByOrNull { it.width * it.height }
            ?: sizes.maxByOrNull { it.width * it.height }
            ?: return null
        val f = size.photo ?: return null
        f.local?.let { local ->
            if (local.isDownloadingCompleted && local.path.isNotBlank()) return local.path
        }
        val file = downloadSmallFile(f.id) ?: return null
        return file.local?.path?.takeIf { it.isNotBlank() }
    }

    /**
     * Download síncrono de um arquivo pequeno (avatar, miniatura, pôster) com prazo. Sem prazo, um
     * arquivo preso (rede instável, TDLib reconectando) segurava a lista de canais ou a página inteira,
     * que espera todos os itens juntos. No prazo esgotado devolve null e o card fica sem imagem.
     */
    private suspend fun downloadSmallFile(fileId: Int): TdApi.File? =
        kotlinx.coroutines.withTimeoutOrNull(SMALL_FILE_TIMEOUT_MS) {
            send(TdApi.DownloadFile(fileId, 16, 0L, 0L, true)) as? TdApi.File
        }

    private suspend fun loadChatList(chatList: TdApi.ChatList, limit: Int) {
        // LoadChats carrega mais chats por vez e retorna Error 404 quando a lista acaba. Outros erros
        // (rede) têm novas tentativas; antes o 1º erro qualquer encerrava e a lista ficava incompleta.
        val complete = ChatListLoading.loadUntilEnd(maxCalls = (limit / 100) + 1) {
            when (val result = send(TdApi.LoadChats(chatList, limit))) {
                is TdApi.Error -> if (result.code == 404) LoadChatsOutcome.END else {
                    Log.w(TAG, "LoadChats(${chatList.javaClass.simpleName}) falhou: ${result.code} ${result.message}")
                    LoadChatsOutcome.ERROR
                }
                else -> LoadChatsOutcome.LOADED
            }
        }
        if (!complete) Log.w(TAG, "lista ${chatList.javaClass.simpleName} pode estar incompleta")
    }

    override suspend fun listVideoMessages(chatId: Long, fromMessageId: Long, limit: Int): TelegramVideoPage =
        searchVideos(chatId, query = "", fromMessageId = fromMessageId, limit = limit)

    override suspend fun searchVideoMessages(chatId: Long, query: String, fromMessageId: Long, limit: Int): TelegramVideoPage =
        searchVideos(chatId, query = query, fromMessageId = fromMessageId, limit = limit)

    override suspend fun listNewerVideoMessages(chatId: Long, newerThanMessageId: Long, limit: Int): TelegramVideoPage =
        searchVideos(chatId, query = "", fromMessageId = newerThanMessageId, limit = limit, newerOnly = true)

    /** Resolve o vídeo de uma mensagem (busca via índice): só o necessário para reproduzir — o card
     *  rico já vem do índice, então aqui basta fileId/duração/nome. Se o id apontado não for um
     *  vídeo (ex.: caiu na mensagem de texto do post), procura o vídeo do MESMO post. */
    override suspend fun getVideoByMessage(chatId: Long, messageId: Long): TelegramVideoMessage? {
        ensureConfigured()
        runCatching { send(TdApi.GetChat(chatId)) }
        // O índice guarda o message_id do Bot API (server id); o TDLib usa o id deslocado 20 bits.
        // Se vier um id "pequeno" (server id), converte para o formato do TDLib.
        val tdMessageId = if (messageId in 1..0xFFFFF) messageId shl 20 else messageId
        val direct = send(TdApi.GetMessage(chatId, tdMessageId)) as? TdApi.Message
        val found = direct?.takeIf { isVideoMessage(it.content) }
            ?: findVideoNearPoster(chatId, tdMessageId)
            ?: return null
        // Filme dividido: o índice pode apontar para qualquer parte; o filme é representado pela 1ª.
        val videoMsg = firstPartMessage(found) ?: return null
        val video = videoFileOf(videoMsg.content) ?: return null
        return TelegramVideoMessage(
            mediaId = "${videoMsg.chatId}_${videoMsg.id}",
            chatId = videoMsg.chatId,
            messageId = videoMsg.id,
            title = video.caption?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: "Video ${videoMsg.id}",
            caption = video.caption,
            fileName = video.logicalFileName.ifBlank { null },
            durationSeconds = video.durationSeconds,
            thumbnailPath = null,
            fileId = video.file.id,
            width = video.width,
            height = video.height,
            partCount = video.part?.total ?: 1
        )
    }

    /**
     * Todas as partes do filme dividido a que [messageId] pertence. As partes são subidas em
     * sequência, então ficam perto umas das outras: varre as mensagens ao redor (não depende da
     * ordem de upload). Se ainda faltar parte, busca pelo nome do arquivo no chat.
     */
    override suspend fun resolveVideoParts(chatId: Long, messageId: Long): TelegramVideoParts? {
        ensureConfigured()
        runCatching { send(TdApi.GetChat(chatId)) }
        val tdMessageId = if (messageId in 1..0xFFFFF) messageId shl 20 else messageId
        val anchor = send(TdApi.GetMessage(chatId, tdMessageId)) as? TdApi.Message ?: return null
        return resolvePartsOf(anchor)
    }

    private suspend fun resolvePartsOf(anchor: TdApi.Message): TelegramVideoParts? {
        val name = videoFileOf(anchor.content)?.part ?: return null
        val candidates = LinkedHashMap<Long, PartResolver.Candidate>()
        fun collect(messages: List<TdApi.Message>) {
            for (m in messages) {
                val v = videoFileOf(m.content) ?: continue
                candidates[m.id] = PartResolver.Candidate(
                    messageId = m.id,
                    fileId = v.file.id,
                    fileName = v.fileName,
                    sizeBytes = v.file.size.takeIf { it > 0L } ?: v.file.expectedSize
                )
            }
        }
        fun group() = PartResolver.resolve(name, anchor.id, candidates.values.toList())
        collect(listOf(anchor))

        // Janela ao redor da âncora (mais novas e mais antigas). GetChatHistory pode voltar vazio
        // na 1ª chamada enquanto carrega do servidor — 1 retry.
        val half = minOf(name.total + 10, 49)
        for (attempt in 0 until 2) {
            if (group().isComplete) break
            val res = send(TdApi.GetChatHistory(anchor.chatId, anchor.id, -half, half * 2 + 1, false)) as? TdApi.Messages
            collect(res?.messages?.filterNotNull().orEmpty())
        }
        // Partes mais distantes (upload intercalado com outras mensagens): busca pelo nome.
        if (!group().isComplete) {
            val res = send(
                TdApi.SearchChatMessages(
                    anchor.chatId, null, name.baseName, null, 0L, 0, 100, TdApi.SearchMessagesFilterDocument()
                )
            ) as? TdApi.FoundChatMessages
            collect(res?.messages?.filterNotNull().orEmpty())
        }

        val found = group()
        return TelegramVideoParts(
            baseName = found.baseName,
            total = found.total,
            parts = found.partsByIndex.toSortedMap().map { (index, c) ->
                TelegramVideoPartRef(index, c.messageId, c.fileId, c.sizeBytes)
            },
            missing = found.missing
        )
    }

    /**
     * A mensagem que representa o filme: a própria, se for arquivo único ou parte 1; se for outra
     * parte, a parte 1 (null se não achar). Usado onde um vídeo é resolvido a partir de uma
     * mensagem qualquer (busca, índice).
     */
    private suspend fun firstPartMessage(msg: TdApi.Message): TdApi.Message? {
        val name = videoFileOf(msg.content)?.part ?: return msg
        if (name.index == 1) return msg
        val first = resolvePartsOf(msg)?.parts?.firstOrNull { it.index == 1 } ?: return null
        return if (first.messageId == msg.id) msg
        else send(TdApi.GetMessage(msg.chatId, first.messageId)) as? TdApi.Message
    }

    // Envios aguardando confirmação do servidor: id temporário → id definitivo (null = falhou).
    private val pendingSends = java.util.concurrent.ConcurrentHashMap<Long, kotlinx.coroutines.CompletableDeferred<Long?>>()

    override suspend fun sendDirectMessage(username: String, text: String): Boolean {
        ensureConfigured()
        val chat = send(TdApi.SearchPublicChat(username.removePrefix("@"))) as? TdApi.Chat ?: return false
        val hadHistory = chat.lastMessage != null
        val content = TdApi.InputMessageText(TdApi.FormattedText(text, emptyArray()), null, false)
        val sent = send(TdApi.SendMessage(chat.id, null, null, null, null, content)) as? TdApi.Message ?: return false
        val done = kotlinx.coroutines.CompletableDeferred<Long?>()
        pendingSends[sent.id] = done
        // A confirmação pode ter chegado antes do registro acima: nesse caso a mensagem já não é "pendente".
        if (sent.sendingState == null) pendingSends.remove(sent.id)?.complete(sent.id)
        val finalId = withTimeoutOrNull(30_000L) { done.await() }
        pendingSends.remove(sent.id)
        if (finalId == null) return false
        // Some só para o usuário (revoke=false): não polui a lista de conversas dele.
        runCatching { send(TdApi.DeleteMessages(chat.id, longArrayOf(finalId), false)) }
        // Conversa criada só para o reporte: tira da lista (não mexe se já existia histórico).
        if (!hadHistory) runCatching { send(TdApi.DeleteChatHistory(chat.id, true, false)) }
        return true
    }

    private suspend fun searchVideos(
        chatId: Long,
        query: String,
        fromMessageId: Long,
        limit: Int,
        // Página "para cima": mensagens mais novas que fromMessageId (offset negativo do TDLib).
        newerOnly: Boolean = false
    ): TelegramVideoPage {
        ensureConfigured()
        // Garante que o TDLib conheça o chat (logo após o login a lista de diálogos pode não ter
        // carregado e SearchChatMessages volta vazio). GetChat força o carregamento do chat.
        runCatching { send(TdApi.GetChat(chatId)) }
        suspend fun search(filter: TdApi.SearchMessagesFilter?): TdApi.FoundChatMessages? = send(
            if (newerOnly) {
                // offset=-limit traz a mensagem âncora + até `limit` mais novas (limit > -offset).
                TdApi.SearchChatMessages(chatId, null, query, null, fromMessageId, -limit, limit + 1, filter)
            } else {
                TdApi.SearchChatMessages(chatId, null, query, null, fromMessageId, 0, limit, filter)
            }
        ) as? TdApi.FoundChatMessages

        val videoMessages: List<TdApi.Message>
        val nextFromMessageId: Long
        if (query.isBlank()) {
            // Listagem: vídeos E documentos (filmes em MKV costumam vir como documento). São duas
            // buscas que param em pontos diferentes do histórico — MessagePageMerge junta sem pular.
            val found = coroutineScope {
                listOf(TdApi.SearchMessagesFilterVideo(), TdApi.SearchMessagesFilterDocument())
                    .map { async { search(it) } }
                    .awaitAll()
            }
            if (found.all { it == null }) return TelegramVideoPage(emptyList(), 0L)
            val pages = found.filterNotNull().map { r ->
                MessagePageMerge.RawPage(r.messages.orEmpty().filterNotNull().map { it.id }, r.nextFromMessageId)
            }
            val selection = if (newerOnly) {
                MessagePageMerge.newer(pages, anchor = fromMessageId, limit = limit)
            } else {
                MessagePageMerge.older(pages, limit)
            }
            val byId = found.filterNotNull().flatMap { it.messages.orEmpty().filterNotNull() }.associateBy { it.id }
            // Documentos que não são vídeo (pdf, zip, legenda) ficam de fora aqui. Filme dividido:
            // só a parte 1 vira card (representa o filme); as demais ficam ocultas — a parte 1 é a
            // mais antiga do grupo, então aparece nesta página ou na seguinte.
            videoMessages = selection.ids.mapNotNull { byId[it] }
                .filter { isVideoMessage(it.content) && !isContinuationPart(it.content) }
            nextFromMessageId = selection.nextFromMessageId
        } else {
            // Busca por texto: SEM filtro, para varrer também as mensagens de PÔSTER/TEXTO — o título
            // costuma estar nelas (não na legenda do vídeo). Sem isso, buscar "ogiva" não achava o
            // filme (só casava a palavra na SINOPSE de outro). Vídeos diretos + o vídeo adjacente de
            // cada pôster/texto que casou.
            val result = search(null) ?: return TelegramVideoPage(emptyList(), 0L)
            // Até PAGE_CONCURRENCY por vez: sem teto, uma página de 50 disparava mais de 200 pedidos
            // ao TDLib juntos (histórico vizinho, parte 1, pôster, catálogo e download de cada item).
            val nearPermits = kotlinx.coroutines.sync.Semaphore(PAGE_CONCURRENCY)
            videoMessages = coroutineScope {
                result.messages.orEmpty().filterNotNull().map { msg ->
                    async { nearPermits.withPermit {
                        // Parte de filme dividido → a parte 1 (o card é do filme, não da parte).
                        when {
                            isVideoMessage(msg.content) -> firstPartMessage(msg)
                            msg.content is TdApi.MessagePhoto || msg.content is TdApi.MessageText ->
                                findVideoNearPoster(chatId, msg.id)?.let { firstPartMessage(it) }
                            else -> null
                        }
                    } }
                }.awaitAll().filterNotNull().distinctBy { it.id }
            }
            nextFromMessageId = result.nextFromMessageId
        }

        // Monta os itens em paralelo: cada um baixa sua miniatura (arquivo pequeno) para termos
        // um caminho local — sem isso thumbnail.file.local.path fica vazio e o card fica cinza.
        val itemPermits = kotlinx.coroutines.sync.Semaphore(PAGE_CONCURRENCY)
        val items = coroutineScope {
            videoMessages.mapNotNull { msg ->
                val video = videoFileOf(msg.content) ?: return@mapNotNull null
                async { itemPermits.withPermit {
                    val videoCaption = video.caption
                    val videoMeta = MovieMetadataParser.parse(videoCaption)
                    // Catálogo local: pelo ntv_id da legenda v3, senão pelo (chat, mensagem) do vídeo.
                    val catalogMeta = runCatching {
                        catalogResolver()?.metaFor(videoMeta.ntvId, msg.chatId, msg.id)
                    }.getOrNull()
                    // Nome do PRÓPRIO vídeo (fonte da verdade p/ casar com o pôster): catálogo →
                    // título da legenda → fileName limpo → 1ª linha da legenda (nunca a linha v3).
                    val videoName = com.ntv2.app.core.catalog.CardResolution.videoName(
                        catalog = catalogMeta,
                        caption = videoMeta,
                        cleanFileName = video.logicalFileName.ifBlank { null }?.let { cleanDisplayName(it).ifBlank { it } },
                        rawCaption = videoCaption
                    )

                    // 1) Dados COMPLETOS na própria legenda do vídeo (mensagem única) → usa direto,
                    //    sem parear (resolve o "capa no vídeo errado").
                    // 2) Senão, pareia com a mensagem anterior amarrando por TMDB id (texto rico) ou,
                    //    sem id, por adjacência/foto (Polemic).
                    // Legenda completa ou v3 (post v3 não tem pôster/texto separado): não pareia.
                    val ownFull = !com.ntv2.app.core.catalog.CardResolution.needsPosterPairing(videoMeta)
                    val metaMsg = if (ownFull) null
                        else videoName?.let { findMatchingPoster(msg.chatId, msg.id, it, videoMeta.tmdbId) }
                    val photoContent = metaMsg?.content as? TdApi.MessagePhoto
                    val textContent = metaMsg?.content as? TdApi.MessageText
                    val metaCaption = photoContent?.caption?.text ?: textContent?.text?.text
                    val captionMeta = if (ownFull) videoMeta else metaCaption?.let { MovieMetadataParser.parse(it) }
                    // Catálogo por cima; o que ele não tiver continua vindo da legenda.
                    val posterMeta = catalogMeta?.let {
                        com.ntv2.app.core.catalog.CardResolution.merge(it, captionMeta ?: videoMeta)
                    } ?: captionMeta
                    val richText = catalogMeta != null || ownFull || (textContent != null && posterMeta?.isRich == true)

                    // Episódio de série (só no modo foto): pareou com um pôster cujo título NÃO é o
                    // nome do vídeo → nome do episódio + sinopse do episódio, herdando pôster/metadados.
                    val posterTitle = posterMeta?.title
                    val isSeriesEpisode = !richText && posterTitle != null && videoName != null &&
                        !titlesMatch(videoName, posterTitle)
                    val displayTitle = when {
                        richText -> posterMeta?.title ?: videoName ?: "Video ${msg.id}"
                        isSeriesEpisode -> videoName.orEmpty().trim()
                        else -> ((posterMeta ?: videoMeta).title ?: videoName)
                            ?.let { cleanDisplayName(it).ifBlank { it } } ?: "Video ${msg.id}"
                    }

                    // Meta de episódio (formato v2, rótulos Série/Temporada/Episódio ou código
                    // SxxExx). Preferimos a legenda do vídeo; senão o pôster; senão o par legado.
                    val epMeta = when {
                        catalogMeta != null -> posterMeta?.takeIf { it.isEpisode }
                        videoMeta.isEpisode -> videoMeta
                        posterMeta?.isEpisode == true -> posterMeta
                        isSeriesEpisode -> videoMeta.copy(
                            seriesTitle = posterMeta?.title,
                            seasonNumber = videoMeta.seasonNumber
                                ?: MovieMetadataParser.extractEpisodeCode(displayTitle)?.first,
                            episodeNumber = videoMeta.episodeNumber
                                ?: MovieMetadataParser.extractEpisodeCode(displayTitle)?.second
                        ).takeIf { it.seasonNumber != null && it.episodeNumber != null }
                        else -> null
                    }

                    val synopsis = if (isSeriesEpisode) {
                        videoMeta.synopsis ?: posterMeta?.synopsis
                    } else {
                        posterMeta?.synopsis ?: videoMeta.synopsis
                    }
                    val year = posterMeta?.year ?: videoMeta.year
                    val director = posterMeta?.director ?: videoMeta.director
                    val audio = posterMeta?.audio ?: videoMeta.audio
                    val genres = posterMeta?.genres ?: videoMeta.genres

                    // Pôster: URL do post rico; senão a foto do Telegram (Polemic). Fundo: só rico.
                    val photo = photoContent?.photo
                    val posterPath = posterMeta?.posterUrl ?: photo?.let { resolvePosterPath(it) }
                    // Só baixa a miniatura do vídeo (round-trip no TDLib) quando NÃO há pôster — o
                    // card usa posterPath quando existe. No canal rico o pôster é URL, então isso
                    // elimina um download por item na busca/listagem.
                    val resolvedThumb = if (posterPath != null) null else resolveThumbnailPath(video.thumbnail)
                    val backdropPath = posterMeta?.backdropUrl
                    val logoPath = posterMeta?.logoUrl ?: videoMeta.logoUrl

                    // Proporção real só é conhecida para a foto do Telegram; URL → desconhecida (0).
                    val posterAspect = photo?.sizes
                        ?.firstOrNull { it.width > 0 && it.height > 0 }
                        ?.let { it.width.toFloat() / it.height }
                    val coverAspect = when {
                        posterMeta?.posterUrl != null -> 0f
                        posterAspect != null -> posterAspect
                        video.height > 0 -> video.width.toFloat() / video.height
                        else -> 0f
                    }

                    TelegramVideoMessage(
                        mediaId = "${msg.chatId}_${msg.id}",
                        chatId = msg.chatId,
                        messageId = msg.id,
                        title = displayTitle,
                        caption = metaCaption ?: videoCaption,
                        fileName = video.logicalFileName.ifBlank { null },
                        // Documento (MKV) não traz duração: usa a da legenda/pôster, se houver.
                        durationSeconds = video.durationSeconds.takeIf { it > 0 }
                            ?: ((posterMeta?.durationMin ?: videoMeta.durationMin)?.times(60) ?: 0),
                        thumbnailPath = resolvedThumb,
                        fileId = video.file.id,
                        width = video.width,
                        height = video.height,
                        coverAspectRatio = coverAspect,
                        posterPath = posterPath,
                        synopsis = synopsis,
                        year = year,
                        director = director,
                        audio = audio,
                        genres = genres,
                        originalTitle = posterMeta?.originalTitle,
                        backdropPath = backdropPath,
                        logoPath = logoPath,
                        rating = posterMeta?.rating,
                        imdbRating = posterMeta?.imdbRating,
                        rtScore = posterMeta?.rtScore,
                        ageRating = posterMeta?.ageRating,
                        country = posterMeta?.country,
                        quality = posterMeta?.quality,
                        studio = posterMeta?.studio,
                        cast = posterMeta?.cast ?: emptyList(),
                        trailerUrl = posterMeta?.trailerUrl,
                        // Mantém o id mesmo se o pareamento por texto falhar (dedup por tmdbId
                        // continua funcionando e o vínculo com o filme não se perde).
                        tmdbId = posterMeta?.tmdbId ?: videoMeta.tmdbId,
                        category = posterMeta?.category,
                        collection = posterMeta?.collection,
                        tags = posterMeta?.tags,
                        // Episódio: metadados na própria legenda do vídeo, ou herdados do pôster
                        // pareado. [tmdbId] legado guarda o id da SÉRIE, usado como fallback.
                        isEpisode = epMeta != null,
                        seriesTmdbId = (epMeta?.seriesTmdbId ?: epMeta?.tmdbId
                            ?: posterMeta?.tmdbId ?: videoMeta.tmdbId)?.toLongOrNull(),
                        episodeTmdbId = epMeta?.episodeTmdbId?.toLongOrNull(),
                        seriesTitle = epMeta?.seriesTitle ?: (if (isSeriesEpisode) posterMeta?.title else null),
                        seasonNumber = epMeta?.seasonNumber,
                        episodeNumber = epMeta?.episodeNumber,
                        airDate = epMeta?.airDate,
                        partCount = video.part?.total ?: 1
                    )
                } }
            }.awaitAll()
        }
        // O SearchChatMessages do TDLib faz busca de TEXTO em toda a legenda/sinopse do vídeo — por
        // isso "ogiva" trazia "007 Contra a Chantagem Atômica" (a palavra aparece na SINOPSE dele).
        // Filtramos por relevância de TÍTULO: só mantém itens cujo título/título original/arquivo
        // contenha todos os termos buscados (sem acento/caixa). Assim descarta os que só casaram na
        // descrição. (Limite conhecido: títulos que vivem só na mensagem do pôster e não na do vídeo
        // podem não ser retornados pelo TDLib.)
        val filtered = if (query.isBlank()) items else {
            val tokens = normalizeForSearch(query).split(' ').filter { it.isNotBlank() }
            if (tokens.isEmpty()) items
            else items.filter { item ->
                val hay = normalizeForSearch(
                    listOfNotNull(item.title, item.originalTitle, item.fileName).joinToString(" ")
                )
                tokens.all { hay.contains(it) }
            }
        }
        // nextFromMessageId=0 => fim (doc TDLib).
        return TelegramVideoPage(videos = filtered, nextFromMessageId = nextFromMessageId)
    }

    override suspend fun openFile(fileId: Int): TdlibPlaybackFileState {
        ensureConfigured()
        // Inicia o download de um trecho inicial (cria o arquivo local e chega ao mínimo de
        // playback) em prioridade alta. limit=0 baixava o arquivo INTEIRO (enchia o disco →
        // abort do TDLib); a janela deslizante continua durante a reprodução.
        val result = send(TdApi.DownloadFile(fileId, 32, 0L, INITIAL_DOWNLOAD_LIMIT_BYTES, false))
        // Propaga o motivo real do TDLib (ex.: arquivo removido, acesso negado) para a tela de erro.
        if (result is TdApi.Error) throw IllegalStateException("TDLib ${result.code}: ${result.message}")
        val file = (result as? TdApi.File) ?: throw IllegalStateException("Invalid TDLib file for fileId=$fileId")
        return mapFileState(file).also { state ->
            fileStates.computeIfAbsent(fileId) { MutableStateFlow(state) }.value = state
        }
    }

    override fun observeFile(fileId: Int): Flow<TdlibPlaybackFileState> {
        return fileStates.computeIfAbsent(fileId) {
            MutableStateFlow(
                TdlibPlaybackFileState(
                    fileId = fileId,
                    localPath = "",
                    downloadedBytes = 0L,
                    expectedBytes = 0L,
                    isDownloadComplete = false
                )
            )
        }.asStateFlow()
    }

    override suspend fun requestChunk(fileId: Int, offsetBytes: Long, lengthBytes: Long, priority: Int) {
        ensureConfigured()
        send(TdApi.DownloadFile(fileId, priority.coerceIn(1, 32), offsetBytes, lengthBytes, false))
    }

    override suspend fun cancelFile(fileId: Int) {
        if (!config.enabled) return
        send(TdApi.CancelDownloadFile(fileId, false))
    }

    override suspend fun downloadedPrefixSize(fileId: Int, offset: Long): Long {
        if (!config.enabled) return 0L
        val result = send(TdApi.GetFileDownloadedPrefixSize(fileId, offset))
        return (result as? TdApi.FileDownloadedPrefixSize)?.size ?: 0L
    }

    override suspend fun deleteFile(fileId: Int) {
        if (!config.enabled) return
        // Cancela o download ativo ANTES de deletar. Sem isso, o download seguia ativo após sair
        // do vídeo e ocupava os slots do TDLib, impedindo o próximo vídeo de baixar (downloaded=0).
        runCatching { send(TdApi.CancelDownloadFile(fileId, false)) }
        runCatching { send(TdApi.DeleteFile(fileId)) }
        fileStates.remove(fileId)
    }

    override suspend fun awaitStorageReady() {
        if (!config.enabled) return
        auth.first { it is TdAuthorizationState.Ready }
    }

    override suspend fun optimizeStorage(
        kinds: Set<StorageFileKind>,
        maxTotalBytes: Long,
        immunitySeconds: Int
    ): Long? {
        if (!config.enabled || client == null || kinds.isEmpty()) return null
        val types = kinds.flatMap { kind ->
            when (kind) {
                StorageFileKind.VIDEO -> listOf(
                    TdApi.FileTypeVideo(),
                    TdApi.FileTypeDocument(),
                    TdApi.FileTypeVideoNote(),
                    TdApi.FileTypeAnimation()
                )
                StorageFileKind.IMAGE -> listOf(
                    TdApi.FileTypePhoto(),
                    TdApi.FileTypeThumbnail(),
                    TdApi.FileTypeProfilePhoto()
                )
            }
        }.toTypedArray()
        val result = send(
            TdApi.OptimizeStorage(
                maxTotalBytes.coerceAtLeast(0L),
                // ttl/count: sem limite por idade ou quantidade — só o teto de tamanho decide.
                Int.MAX_VALUE,
                Int.MAX_VALUE,
                immunitySeconds.coerceAtLeast(0),
                types,
                LongArray(0),
                LongArray(0),
                true,
                0
            )
        )
        if (result is TdApi.Error) {
            Log.e(TAG, "OptimizeStorage falhou: ${result.code} ${result.message}")
            return null
        }
        return (result as? TdApi.StorageStatistics)?.size
    }

    override suspend fun deleteStoredFile(fileId: Int) = deleteFile(fileId)

    private suspend fun ensureClient() {
        if (client != null) return
        initMutex.withLock {
            if (client != null) return
            if (!isNativeTdlibAvailable()) {
                auth.value = TdAuthorizationState.Error(
                    nativeFailureReason() ?: "Biblioteca nativa TDLib indisponível no dispositivo"
                )
                Log.e(TAG, "Inicialização TDLib bloqueada: ${nativeFailureReason()}")
                throw IllegalStateException("TDLib native library unavailable")
            }
            // Reduz o log nativo do TDLib (default é altíssimo: milhares de linhas/s no download,
            // custo de I/O e ruído). 1 = apenas erros.
            runCatching { Client.execute(TdApi.SetLogVerbosityLevel(1)) }
            // Cliente novo: precisará receber SetTdlibParameters uma vez.
            authReducer.onClientCreated()
            val generation = ++clientGeneration
            Log.i(TAG, "auth: criando cliente TDLib (gen=$generation)")
            client = Client.create(
                { update -> handleUpdate(update, generation) },
                { error ->
                    Log.e(TAG, "TDLib update exception", error)
                    auth.value = TdAuthorizationState.Error(error.message ?: "TDLib error")
                },
                { error ->
                    Log.e(TAG, "TDLib fatal error", error)
                    auth.value = TdAuthorizationState.Error(error.message ?: "TDLib fatal error")
                }
            )
        }
    }

    private suspend fun ensureConfigured() {
        if (!config.enabled) {
            auth.value = TdAuthorizationState.Error("TDLib real disabled: configure telegramApiId/telegramApiHash")
            throw IllegalStateException("TDLib real disabled")
        }
        ensureClient()
    }

    private fun handleUpdate(update: TdApi.Object, generation: Int) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> mapAuthorizationState(update.authorizationState, generation)
            is TdApi.UpdateMessageSendSucceeded ->
                pendingSends.remove(update.oldMessageId)?.complete(update.message.id)
            is TdApi.UpdateMessageSendFailed ->
                pendingSends.remove(update.oldMessageId)?.complete(null)
            is TdApi.UpdateConnectionState -> {
                connectionReady.value = update.state is TdApi.ConnectionStateReady
                Log.i(TAG, "conexão TDLib: ${update.state.javaClass.simpleName}")
            }
            is TdApi.UpdateFile -> {
                // Só atualiza arquivos acompanhados (abertos/observados pelo player). Antes criava um
                // estado para TODO arquivo que o TDLib tocava (miniaturas, avatares, pôsteres) e o
                // mapa só crescia durante a sessão.
                fileStates[update.file.id]?.let { it.value = mapFileState(update.file) }
            }
        }
    }

    private fun mapAuthorizationState(state: TdApi.AuthorizationState, generation: Int) {
        Log.i(
            TAG,
            "auth: update ${state.javaClass.simpleName} (do gen=$generation, atual=$clientGeneration, " +
                "logoutVoluntário=$userInitiatedLogout, wasReady=$wasReady)"
        )
        // TDLib às vezes NOTIFICA a revogação (Ready → WaitPhoneNumber/Closed/LoggingOut sem ação do
        // usuário). Classifica antes do reduce, para navegar ao Login em vez de só "parar de carregar".
        if (!userInitiatedLogout && wasReady && (
                state is TdApi.AuthorizationStateWaitPhoneNumber ||
                state is TdApi.AuthorizationStateClosed ||
                state is TdApi.AuthorizationStateLoggingOut
            )
        ) {
            onSessionRevoked()
            return
        }

        val update = when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> TdlibAuthReducer.Update.WaitTdlibParameters
            is TdApi.AuthorizationStateWaitPhoneNumber -> TdlibAuthReducer.Update.WaitPhoneNumber
            is TdApi.AuthorizationStateWaitCode -> TdlibAuthReducer.Update.WaitCode
            is TdApi.AuthorizationStateWaitPassword -> TdlibAuthReducer.Update.WaitPassword
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation ->
                TdlibAuthReducer.Update.WaitOtherDeviceConfirmation(state.link)
            is TdApi.AuthorizationStateReady -> TdlibAuthReducer.Update.Ready
            is TdApi.AuthorizationStateLoggingOut -> TdlibAuthReducer.Update.LoggingOut
            is TdApi.AuthorizationStateClosed -> TdlibAuthReducer.Update.Closed(null)
            is TdApi.AuthorizationStateClosing -> TdlibAuthReducer.Update.Closing
            else -> return
        }

        val result = authReducer.reduce(update)
        result.state?.let { auth.value = it }
        result.effects.forEach { effect -> applyAuthEffect(effect, generation) }
    }

    private fun applyAuthEffect(effect: TdlibAuthReducer.Effect, generation: Int) {
        when (effect) {
            TdlibAuthReducer.Effect.SendParameters -> scope.launch {
                runCatching {
                    openDatabase()
                }.onFailure {
                    authReducer.onSendParametersFailed()
                    auth.value = TdAuthorizationState.Error(it.message ?: "Failed to configure TDLib")
                }
            }

            TdlibAuthReducer.Effect.FetchCurrentUser -> scope.launch {
                // runCatching: send() lança sem cliente (logout logo depois do Ready); sem handler no
                // scope, a exceção derrubava o app.
                val me = runCatching { send(TdApi.GetMe()) as? TdApi.User }.getOrNull()
                val display = me?.let {
                    listOf(it.firstName, it.lastName)
                        .filter { name -> name.isNotBlank() }
                        .joinToString(" ")
                        .ifBlank { null }
                }
                wasReady = true
                auth.value = TdAuthorizationState.Ready(
                    userId = me?.id ?: 0L,
                    displayName = display
                )
            }

            // TDLib fecha o cliente após LogOut/Close; zeramos a referência para que ensureClient
            // recrie um cliente novo no próximo login.
            // Só se o cliente que fechou ainda é o atual (senão já foi trocado por um novo).
            TdlibAuthReducer.Effect.ClearClient -> {
                if (generation == clientGeneration) {
                    Log.i(TAG, "auth: ClearClient aplicado (gen=$generation)")
                    client = null
                } else {
                    Log.i(TAG, "auth: ClearClient IGNORADO — cliente antigo (gen=$generation, atual=$clientGeneration)")
                }
            }
        }
    }

    private val tdlibRoot: File get() = File(appContext.filesDir, "tdlib")
    private val tdlibDbDir: File get() = File(tdlibRoot, "db")
    private val tdlibMediaDir: File get() = File(tdlibRoot, "files")

    /**
     * Envia SetTdlibParameters abrindo o banco CIFRADO. Antes a chave era vazia: a sessão do Telegram
     * e o cache de mensagens ficavam em texto claro no aparelho (e iam para o backup do Android).
     *
     * Tenta as chaves na ordem de [TdlibKeyPlan] (chave errada = erro 401, e dá para tentar de novo).
     * Banco antigo em claro: abre sem chave e cifra na hora, sem deslogar. Nenhuma chave abre (ex.:
     * dados restaurados em outro aparelho, sem a chave do Keystore): recria o banco — pede login.
     */
    private suspend fun openDatabase() {
        val databaseExists = tdlibDbDir.listFiles()?.isNotEmpty() == true
        val attempts = TdlibKeyPlan.attempts(
            activeReadable = dbKeyStore.activeKey() != null,
            pendingReadable = dbKeyStore.pendingKey() != null,
            databaseExists = databaseExists
        )
        for (source in attempts) {
            val key = when (source) {
                TdlibKeySource.ACTIVE -> dbKeyStore.activeKey()
                TdlibKeySource.PENDING -> dbKeyStore.pendingKey()
                TdlibKeySource.LEGACY_EMPTY -> byteArrayOf()
                TdlibKeySource.NEW -> dbKeyStore.createActiveKey()
            } ?: continue
            val result = send(setTdlibParameters(key))
            if (result !is TdApi.Error) {
                onDatabaseOpened(source)
                return
            }
            if (result.code != 401) throw IllegalStateException("TDLib ${result.code}: ${result.message}")
            Log.w(TAG, "banco do TDLib não abriu com a chave $source")
        }
        // Nenhuma chave abriu o banco existente: ilegível. Recria do zero (cifrado) e pede login.
        Log.w(TAG, "banco do TDLib ilegível — recriando (será preciso entrar de novo)")
        tdlibDbDir.deleteRecursively()
        tdlibMediaDir.deleteRecursively()
        dbKeyStore.clear()
        val result = send(setTdlibParameters(dbKeyStore.createActiveKey()))
        if (result is TdApi.Error) throw IllegalStateException("TDLib ${result.code}: ${result.message}")
    }

    private suspend fun onDatabaseOpened(source: TdlibKeySource) {
        if (source == TdlibKeySource.PENDING) {
            // Migração anterior chegou a cifrar mas não confirmou: a pendente é a chave certa.
            dbKeyStore.promotePending()
        }
        if (TdlibKeyPlan.needsEncryption(source)) {
            // Banco antigo em claro: grava a chave nova ANTES (pendente) e só a promove depois do OK.
            // Se o app morrer no meio, a próxima abertura tenta a pendente e depois sem chave.
            val newKey = dbKeyStore.createPendingKey()
            val result = send(TdApi.SetDatabaseEncryptionKey(newKey))
            if (result is TdApi.Error) {
                Log.w(TAG, "falha ao cifrar o banco do TDLib: ${result.code} ${result.message}")
            } else {
                dbKeyStore.promotePending()
                Log.i(TAG, "banco do TDLib cifrado")
            }
        }
    }

    private fun setTdlibParameters(encryptionKey: ByteArray): TdApi.SetTdlibParameters {
        if (!tdlibRoot.exists()) tdlibRoot.mkdirs()
        val dbDir = tdlibDbDir.apply { mkdirs() }
        val mediaDir = tdlibMediaDir.apply { mkdirs() }

        return TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = dbDir.absolutePath
            filesDirectory = mediaDir.absolutePath
            databaseEncryptionKey = encryptionKey
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = config.apiId
            apiHash = config.apiHash
            systemLanguageCode = "pt-BR"
            deviceModel = Build.MODEL ?: "AndroidTV"
            systemVersion = "Android ${Build.VERSION.RELEASE}"
            applicationVersion = BuildConfig.VERSION_NAME
        }
    }

    private fun mapChat(chat: TdApi.Chat): TelegramChatSummary {
        return TelegramChatSummary(
            id = chat.id,
            title = chat.title,
            type = when (val type = chat.type) {
                is TdApi.ChatTypePrivate -> TelegramChatType.Private
                is TdApi.ChatTypeBasicGroup -> TelegramChatType.Group
                is TdApi.ChatTypeSupergroup -> if (type.isChannel) TelegramChatType.Channel else TelegramChatType.Supergroup
                else -> TelegramChatType.Unknown
            },
            avatarPath = chat.photo?.small?.local?.path?.takeIf { it.isNotBlank() },
            canReadHistory = true
        )
    }

    private fun mapFileState(file: TdApi.File): TdlibPlaybackFileState {
        val localPath = file.local?.path.orEmpty()
        val downloaded = file.local?.downloadedSize ?: 0L
        val expected = when {
            file.expectedSize > 0L -> file.expectedSize
            file.size > 0L -> file.size
            else -> downloaded
        }
        return TdlibPlaybackFileState(
            fileId = file.id,
            localPath = localPath,
            downloadedBytes = downloaded,
            expectedBytes = expected,
            isDownloadComplete = file.local?.isDownloadingCompleted == true,
            downloadOffset = file.local?.downloadOffset ?: 0L,
            downloadedPrefixBytes = file.local?.downloadedPrefixSize ?: 0L
        )
    }

    private suspend fun send(function: TdApi.Function<out TdApi.Object>): TdApi.Object {
        val activeClient = client ?: run {
            Log.e(
                TAG,
                "send(${function.javaClass.simpleName}) sem cliente (gen=$clientGeneration, estado=${auth.value})",
                IllegalStateException("TDLib client not initialized")
            )
            throw IllegalStateException("TDLib client not initialized")
        }
        val result = suspendCancellableCoroutine { continuation ->
            activeClient.send(
                function,
                Client.ResultHandler { result -> continuation.resume(result) },
                Client.ExceptionHandler { exception ->
                    continuation.resume(TdApi.Error(500, exception.message ?: "Unknown TDLib error"))
                }
            )
        }
        // Uma requisição comum que volta 401 estando logado = a sessão foi revogada fora do app.
        // (Comandos de login nunca estão Ready, então o guard wasReady em onSessionRevoked os ignora.)
        if (result is TdApi.Error && isUnauthorized(result)) onSessionRevoked()
        return result
    }
}

// Tags técnicas comuns em nomes de arquivo/legendas de vídeo (fonte, qualidade, codec, áudio).
private val VIDEO_TECH_TAGS: Set<String> = setOf(
    "hdcam", "cam", "ts", "tc", "hdts", "hdtc", "telesync", "telecine",
    "hdrip", "dvdrip", "dvdscr", "brrip", "bdrip", "bluray", "blu-ray",
    "webdl", "web-dl", "webrip", "web", "hdtv", "hdr", "sdr",
    "1080p", "720p", "480p", "2160p", "4k", "uhd", "fullhd",
    "x264", "x265", "h264", "h265", "hevc", "avc", "10bit",
    "aac", "ac3", "eac3", "dts", "mp3",
    "dual", "dualaudio", "remux", "nacional", "dublado", "dub", "legendado", "leg", "extended"
)

internal val VIDEO_EXTENSION_REGEX =
    Regex("\\.(mp4|mkv|avi|mov|m4v|webm|ts|wmv|flv|mpg|mpeg)$", RegexOption.IGNORE_CASE)

/** Normaliza para busca: sem acentos e em caixa baixa (para comparar termos de forma tolerante). */
internal fun normalizeForSearch(raw: String): String =
    java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
        .replace(RX_COMBINING_MARKS, "")
        .lowercase()

/**
 * Limpa o nome exibido: remove a extensão de vídeo, troca separadores (._) por espaço e descarta
 * tokens técnicos (HDCAM, DUBLADO, 1080p, x264...). Mantém separadores como "-" e anos. Retorna
 * vazio só se sobrar nada — nesse caso o chamador cai de volta para o nome bruto.
 */
internal fun cleanDisplayName(raw: String): String {
    val noExt = VIDEO_EXTENSION_REGEX.replace(raw.trim(), "")
    val spaced = noExt.replace('_', ' ').replace('.', ' ')
    val kept = spaced
        .split(RX_WHITESPACE)
        .filter { it.isNotBlank() }
        .filterNot { token ->
            val normalized = token.trim('(', ')', '[', ']', '{', '}').lowercase()
            normalized in VIDEO_TECH_TAGS
        }
    return kept.joinToString(" ")
        .replace(RX_EMPTY_BRACKETS, "")
        .replace(RX_WHITESPACE, " ")
        .trim()
        .trim('-', '|', '•', '_', ' ')
        .trim()
}


// Regex compilados uma vez (criar a cada chamada custava CPU no Fire TV, em caminhos por item/página).
private val RX_BRACKETED = Regex("\\[.*?\\]|\\(.*?\\)")
private val RX_COMBINING_MARKS = Regex("\\p{Mn}+")
private val RX_EMPTY_BRACKETS = Regex("\\(\\s*\\)|\\[\\s*\\]")
private val RX_EPISODE_WORDS = Regex("epis|\\bep\\b|\\bep\\.?\\s*\\d|\\bcap\\b|capitulo|temporada|\\bs\\d+\\s*e\\d+\\b|\\bt\\d+\\b")
private val RX_NON_ALNUM_SPACE = Regex("[^a-z0-9 ]")
private val RX_NUMBERED_PREFIX = Regex("^\\s*\\d{1,3}\\s*[.)\\-]\\s")
private val RX_WHITESPACE = Regex("\\s+")
