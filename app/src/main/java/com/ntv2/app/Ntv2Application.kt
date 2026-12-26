package com.ntv2.app

import android.app.Application
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.ntv2.app.di.AppContainer
import com.ntv2.app.di.DefaultAppContainer
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class Ntv2Application : Application(), ImageLoaderFactory {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = DefaultAppContainer(this)
        registerForegroundWatcher()
        startBackend()
    }

    /**
     * Backend (desligado sem supabaseUrl/supabaseAnonKey: tudo vira no-op): atualiza a config remota,
     * liga o envio da telemetria e reenvia os reportes que ficaram na fila.
     */
    private fun startBackend() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        val telemetry = appContainer.telemetryLogger
        scope.launch {
            // Fora da main: montar estes dois constrói TDLib, Room, perfis (SharedPreferences) e HTTP,
            // o que atrasava a 1ª tela na abertura a frio do Fire TV.
            // Limpeza automática do armazenamento (órfãos de sessões anteriores + tetos de cache).
            // Perfis antes de tudo: a 1ª tela os lê e montar na main lia SharedPreferences em disco.
            appContainer.profileStore
            appContainer.storageJanitor.start()
            // Sincroniza a personalização na abertura (no-op com o backend desligado).
            appContainer.personalizationSync?.requestNow()
            runCatching { appContainer.remoteConfigRepository.refresh() }
            // Catálogo local: na abertura (com atraso, para não disputar com a biblioteca) e a cada 6 h.
            appContainer.catalogSync?.start(scope) { result ->
                android.util.Log.i("NtvCatalog", "sync do catálogo: $result")
                // Mudou algo: a busca relê o catálogo local na próxima consulta.
                if (result is com.ntv2.app.core.catalog.CatalogSyncResult.Done && (result.upserts > 0 || result.removed > 0)) {
                    appContainer.searchIndexRepository.invalidate()
                }
            }
            startTelegramLink(scope)
            telemetry.start(scope)
            telemetry.log(com.ntv2.app.core.backend.telemetry.TelemetryEvents.APP_OPEN, emptyMap())
            // Dá tempo ao TDLib de conectar: a fila pode precisar do fallback por DM.
            kotlinx.coroutines.delay(REPORT_QUEUE_DELAY_MS)
            runCatching { appContainer.mediaReporter.flushPending() }
        }
    }

    /**
     * A cada login no Telegram (uma vez por usuário), liga a conta do aparelho a esse usuário.
     * Sem rede, tenta mais algumas vezes; depois, só no próximo login ou na próxima abertura.
     */
    private fun startTelegramLink(scope: kotlinx.coroutines.CoroutineScope) {
        val link = appContainer.telegramLinkRepository ?: return
        scope.launch {
            appContainer.tdlibAuthGateway.authorizationState
                .mapNotNull { (it as? com.ntv2.app.core.telegram.auth.TdAuthorizationState.Ready)?.userId }
                .distinctUntilChanged()
                .collectLatest { telegramUserId ->
                    for (wait in LINK_ATTEMPT_DELAYS_MS) {
                        kotlinx.coroutines.delay(wait)
                        // Instalação nova sem rede na abertura: sem a config não se sabe qual é o bot.
                        val config = appContainer.remoteConfigRepository
                        val hasBot = (config.get().telegramLinkBot ?: config.refresh().telegramLinkBot) != null
                        val result = runCatching { link.ensureLinked(telegramUserId) }
                        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
                        android.util.Log.i("NtvLink", "vínculo com o Telegram: ${result.getOrNull() ?: result.exceptionOrNull()?.message}")
                        if (hasBot && result.isSuccess) break
                    }
                    // Relê o catálogo com o vínculo novo: membro limpa o CATALOG_LOCKED da abertura, quem não é
                    // membro confirma. Só então o aviso pode aparecer.
                    runCatching { appContainer.catalogSync?.syncOnce(force = true) }
                    link.markChecked()
                    val indexReady = appContainer.searchIndexRepository.loadIfMissing()
                    android.util.Log.i("NtvCatalog", "índice depois do login: ${if (indexReady) "ok" else "indisponível"}")
                }
        }
    }

    /**
     * Voltou de um bom tempo em segundo plano: força o TDLib a reconectar. As conexões antigas
     * costumam ter morrido (o sistema derruba sockets de apps parados) e, sem o aviso, o TDLib
     * insistia nelas — filmes demoravam ou falhavam até ele "acordar" sozinho.
     */
    private fun registerForegroundWatcher() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            private var backgroundSince = 0L
            override fun onActivityStarted(activity: android.app.Activity) {
                if (started++ == 0 && backgroundSince > 0L &&
                    android.os.SystemClock.elapsedRealtime() - backgroundSince >= RECONNECT_AFTER_BACKGROUND_MS
                ) {
                    runCatching { appContainer.tdlibPlaybackGateway.refreshNetwork() }
                }
                // Voltou do background: traz o que mudou nos outros aparelhos.
                if (started == 1 && backgroundSince > 0L) appContainer.personalizationSync?.requestNow()
            }
            override fun onActivityStopped(activity: android.app.Activity) {
                if (--started == 0) {
                    backgroundSince = android.os.SystemClock.elapsedRealtime()
                    runCatching { appContainer.telemetryLogger.onBackground() }
                    // Foi para o background: sobe o que ainda estava agrupado (ex.: último progresso).
                    appContainer.personalizationSync?.requestNow()
                }
            }
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
    }

    private companion object {
        const val RECONNECT_AFTER_BACKGROUND_MS = 60_000L
        const val REPORT_QUEUE_DELAY_MS = 15_000L
        val LINK_ATTEMPT_DELAYS_MS = listOf(0L, 10_000L, 30_000L)
    }

    // ImageLoader global do Coil, otimizado para TV (Fire TV tem RAM/CPU limitados):
    // - RGB_565 nas capas: metade da memória por bitmap.
    // - Sem crossfade: evita frames extras de fade ao rolar a grade.
    // - Cache de memória (25% da RAM) + disco (3% do volume, 64–256 MB): menos re-decode sem
    //   disputar espaço com os vídeos. Já foi 1%/80 MB, mas o pré-carregamento das capas enchia
    //   esse teto e expulsava o banner e o elenco dos Detalhes, que voltavam a baixar toda vez.
    // - OkHttp derivado do cliente único (core/network/HttpClients.kt: CAs Amazon/Starfield + IPv4).
    // Pouca memória no aparelho (TV/emulador de 2 GB): devolve o cache de capas ao sistema antes que o
    // lmkd mate o app (a saída aparecia como "PROCESS ENDED" sem exceção, motivo LOW_MEMORY).
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { coil.Coil.imageLoader(this).memoryCache?.trimMemory(level) }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            // Deriva do cliente único do app: mesmo pool de conexões, com dispatcher e prazos das capas.
            .okHttpClient {
                appContainer.httpClient.newBuilder().dispatcher(coverDispatcher()).applyImageTimeouts().build()
            }
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowRgb565(true)
            .crossfade(false)
            // Capas do TMDB nunca mudam no mesmo endereço: usa o disco direto, sem revalidar na rede.
            .respectCacheHeaders(false)
            // Tempo de carregamento das capas em lotes (logcat, tag NtvCovers).
            .eventListener(com.ntv2.app.core.ui.CoverTimingListener())
            .memoryCache {
                MemoryCache.Builder(this).apply {
                    // Antes do Android 8 os pixels dos bitmaps ficam no heap Java (192 MB no Fire TV),
                    // junto do buffer do ExoPlayer: 25% disso (~48 MB) gerava GC frequente. Teto fixo.
                    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) {
                        maxSizeBytes(24 * 1024 * 1024)
                    } else {
                        maxSizePercent(0.25)
                    }
                }.build()
            }
            // No máximo 2 decodificações JPEG ao mesmo tempo: no A53 (4 núcleos) 4 em paralelo
            // disputavam a CPU com a thread de UI durante a rolagem.
            .components { add(coil.decode.BitmapFactoryDecoder.Factory(maxParallelism = 2)) }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.03)
                    .minimumMaxSizeBytes(64L * 1024 * 1024)
                    .maximumMaxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .build()

    /**
     * Sem prazo, uma conexão que ficou pendurada segura o pedido por minutos — era isso que deixava
     * a arte da tela de Detalhes (a única imagem que não está em cache) sem aparecer. Com prazo, o
     * pedido falha rápido e a próxima tentativa costuma pegar uma conexão boa.
     */
    private fun OkHttpClient.Builder.applyImageTimeouts(): OkHttpClient.Builder = this
        .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(20, java.util.concurrent.TimeUnit.SECONDS)

    // O padrão do OkHttp é 5 requisições simultâneas por servidor: todas as capas vêm do
    // image.tmdb.org e carregavam em fila de 5 em 5. O TMDB usa HTTP/2 (multiplexa numa conexão).
    private fun coverDispatcher() = okhttp3.Dispatcher().apply {
        maxRequests = 64
        // Android < 8 (Fire TV de 1ª linha): menos downloads simultâneos para não competir com a UI.
        maxRequestsPerHost = if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) 8 else 16
    }
}
