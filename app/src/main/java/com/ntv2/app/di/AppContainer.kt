package com.ntv2.app.di

import android.content.Context
import kotlinx.coroutines.launch
import com.ntv2.app.core.backend.link.loadTelegramLinkMark
import com.ntv2.app.core.backend.link.saveTelegramLinkMark
import com.ntv2.app.core.database.AppDatabase
import com.ntv2.app.core.player.PlaybackCoordinator
import com.ntv2.app.core.player.controller.DefaultPlaybackController
import com.ntv2.app.core.player.controller.PlaybackController
import com.ntv2.app.core.player.config.PlaybackTuning
import com.ntv2.app.core.player.exoplayer.DefaultExoPlayerProvider
import com.ntv2.app.core.player.exoplayer.ExoPlayerProvider
import com.ntv2.app.core.player.io.DiskWindowPolicy
import com.ntv2.app.core.player.io.GrowingFileDataSourceFactory
import com.ntv2.app.core.player.progress.PlaybackProgressStore
import com.ntv2.app.core.player.progress.RoomPlaybackProgressStore
import com.ntv2.app.core.player.session.DefaultPlaybackCoordinator
import com.ntv2.app.core.player.source.DefaultPlaybackSourceResolver
import com.ntv2.app.core.player.source.PlaybackSourceResolver
import com.ntv2.app.core.player.telegram.TelegramPlaybackDataSource
import com.ntv2.app.core.player.telegram.TdlibTelegramPlaybackDataSource
import com.ntv2.app.core.preferences.UserPreferencesDataStore
import com.ntv2.app.core.telegram.auth.FakeTdlibAuthGateway
import com.ntv2.app.core.telegram.auth.TdlibAuthGateway
import com.ntv2.app.core.telegram.channels.FakeTdlibChannelsGateway
import com.ntv2.app.core.telegram.channels.TdlibChannelsGateway
import com.ntv2.app.core.telegram.media.FakeTdlibMediaGateway
import com.ntv2.app.core.telegram.media.FakeTdlibPlaybackGateway
import com.ntv2.app.core.telegram.media.TdlibMediaGateway
import com.ntv2.app.core.telegram.media.TdlibPlaybackGateway
import com.ntv2.app.core.telegram.tdlib.RealTdlibGateway
import com.ntv2.app.core.telegram.tdlib.TdlibRuntimeConfig
import com.ntv2.app.feature.auth.data.datasource.TelegramAuthDataSource
import com.ntv2.app.feature.auth.data.datasource.TdlibTelegramAuthDataSource
import com.ntv2.app.feature.auth.data.repository.TelegramAuthRepository
import com.ntv2.app.feature.auth.data.session.AuthSessionStore
import com.ntv2.app.feature.auth.domain.AuthRepository
import com.ntv2.app.feature.channels.data.datasource.TelegramChannelsDataSource
import com.ntv2.app.feature.channels.data.datasource.TdlibTelegramChannelsDataSource
import com.ntv2.app.feature.channels.data.repository.DefaultChannelRepository
import com.ntv2.app.feature.channels.domain.ChannelRepository
import com.ntv2.app.feature.media.data.datasource.TelegramMediaDataSource
import com.ntv2.app.feature.media.data.datasource.TdlibTelegramMediaDataSource
import com.ntv2.app.feature.media.data.index.SearchIndexRepository
import com.ntv2.app.feature.media.data.repository.DefaultMediaRepository
import com.ntv2.app.feature.media.domain.MediaRepository
import com.ntv2.app.feature.media.domain.MediaDetailsCache
import com.ntv2.app.feature.settings.domain.DataStoreSettingsRepository
import com.ntv2.app.feature.settings.domain.SettingsRepository
import com.ntv2.app.core.storage.PendingFileDeletions
import com.ntv2.app.core.storage.SharedPrefsPendingFileDeletions
import com.ntv2.app.core.storage.StatFsDeviceStorage
import com.ntv2.app.core.storage.StorageJanitor
import com.ntv2.app.core.storage.TrackingPlaybackGateway
import com.ntv2.app.core.telegram.media.FakeTdlibStorageGateway
import android.content.pm.ApplicationInfo
import coil.imageLoader
import java.io.File
import com.ntv2.app.feature.update.data.ApkDownloadManager
import com.ntv2.app.feature.update.data.HttpUpdateRepository
import com.ntv2.app.feature.update.data.UpdatePreferences
import com.ntv2.app.feature.update.domain.UpdateRepository
import com.ntv2.app.feature.update.installer.ApkVerifier
import com.ntv2.app.feature.update.installer.AppReplacer
import com.ntv2.app.feature.update.installer.AppUpdateInstaller

interface AppContainer {
    val tdlibAuthGateway: TdlibAuthGateway
    val tdlibChannelsGateway: TdlibChannelsGateway
    val tdlibMediaGateway: TdlibMediaGateway
    val tdlibPlaybackGateway: TdlibPlaybackGateway
    val networkMonitor: com.ntv2.app.core.network.NetworkMonitor
    val mobileDataGate: com.ntv2.app.core.network.MobileDataGate

    val telegramAuthDataSource: TelegramAuthDataSource
    val telegramChannelsDataSource: TelegramChannelsDataSource
    val telegramMediaDataSource: TelegramMediaDataSource
    val telegramPlaybackDataSource: TelegramPlaybackDataSource

    val playbackCoordinator: PlaybackCoordinator
    val playbackSourceResolver: PlaybackSourceResolver
    val playbackController: PlaybackController
    val castManager: com.ntv2.app.core.cast.CastManager
    /** Perfis de "Quem está assistindo?" (perfil ativo escopa lista, histórico e progresso). */
    val profileStore: com.ntv2.app.core.profiles.ProfileStore
    /** Cliente OkHttp único do app; usos com prazos próprios derivam dele com `newBuilder()`. */
    val httpClient: okhttp3.OkHttpClient
    val localStreamServer: com.ntv2.app.core.cast.LocalStreamServer
    val playbackProgressStore: PlaybackProgressStore
    val userLibraryRepository: com.ntv2.app.core.library.UserLibraryRepository
    val videoPrefetcher: com.ntv2.app.core.player.prefetch.VideoPrefetcher
    val storageJanitor: StorageJanitor

    val userPreferencesDataStore: UserPreferencesDataStore
    val authSessionStore: AuthSessionStore
    val appDatabase: AppDatabase

    val authRepository: AuthRepository
    val channelRepository: ChannelRepository
    val mediaRepository: MediaRepository
    val settingsRepository: SettingsRepository
    val mediaDetailsCache: MediaDetailsCache
    val upNextQueue: com.ntv2.app.feature.media.domain.UpNextQueue
    val multiPartPreparer: com.ntv2.app.feature.media.domain.MultiPartPreparer
    val partsLookup: com.ntv2.app.core.multipart.PartsLookup
    val searchIndexRepository: SearchIndexRepository
    val updateRepository: UpdateRepository
    val updateDownloadManager: ApkDownloadManager
    val updateVerifier: ApkVerifier
    val updateInstaller: AppUpdateInstaller
    val appReplacer: AppReplacer
    val updatePreferences: UpdatePreferences

    /** Backend Supabase (desligado sem supabaseUrl/supabaseAnonKey). */
    val backendClient: com.ntv2.app.core.backend.SupabaseClient
    val backendSession: com.ntv2.app.core.backend.BackendSession
    val remoteConfigRepository: com.ntv2.app.core.backend.config.RemoteConfigRepository
    val telemetryLogger: com.ntv2.app.core.backend.telemetry.TelemetryLogger
    val mediaReporter: com.ntv2.app.feature.media.data.report.MediaReporter

    /** Sincronização da personalização; null com o backend desligado (o app fica só no Room). */
    val personalizationSync: com.ntv2.app.core.backend.sync.PersonalizationSyncScheduler?

    /** Estado do sync e o "Sincronizar agora"; null com o backend desligado. */
    val syncRunner: com.ntv2.app.core.backend.sync.SyncRunner?

    /** NBR Play Premium por Pix; null com o backend desligado. */
    val premiumRepository: com.ntv2.app.core.backend.premium.PremiumRepository?

    /** Vincular aparelhos por código; null com o backend desligado. */
    val deviceLinkRepository: com.ntv2.app.core.backend.link.DeviceLinkRepository?
    /** Conta ligada ao usuário do Telegram; null com o backend desligado. */
    val telegramLinkRepository: com.ntv2.app.core.backend.link.TelegramLinkRepository?
    /** "Minha conta" (identificador, bloqueio, denúncias, apagar meus dados); null = backend desligado. */
    val accountRepository: com.ntv2.app.core.backend.account.AccountRepository?
    /** Caixa de avisos da conta (bolinha no perfil); null = backend desligado. */
    val notificationsRepository: com.ntv2.app.core.backend.notifications.NotificationsRepository?
    /** Pedidos de mídia (busca no TMDB pelo backend, enviar, meus pedidos); null = backend desligado. */
    val requestsRepository: com.ntv2.app.core.backend.requests.RequestsRepository?
    val catalogSearch: com.ntv2.app.feature.media.data.index.CatalogSearch

    /** Catálogo local (flag `remote_catalog`); null com o backend desligado. */
    val catalogSync: com.ntv2.app.core.catalog.CatalogSync?
}

class DefaultAppContainer(
    context: Context
) : AppContainer {
    private val appContext = context.applicationContext
    private val playbackTuning = PlaybackTuning()

    override val httpClient: okhttp3.OkHttpClient by lazy {
        com.ntv2.app.core.network.buildBaseOkHttpClient(appContext)
    }
    private val tdlibConfig = TdlibRuntimeConfig(
        enabled = com.ntv2.app.BuildConfig.TELEGRAM_REAL_ENABLED,
        apiId = com.ntv2.app.BuildConfig.TELEGRAM_API_ID,
        apiHash = com.ntv2.app.BuildConfig.TELEGRAM_API_HASH
    )

    private val realTdlibGateway: RealTdlibGateway? by lazy {
        if (!tdlibConfig.enabled) return@lazy null
        RealTdlibGateway(
            context = appContext,
            config = tdlibConfig,
            catalogResolver = { catalogResolver }
        )
    }

    override val tdlibAuthGateway: TdlibAuthGateway by lazy {
        realTdlibGateway ?: FakeTdlibAuthGateway()
    }

    override val authSessionStore: AuthSessionStore by lazy {
        AuthSessionStore(appContext)
    }

    override val tdlibChannelsGateway: TdlibChannelsGateway by lazy {
        realTdlibGateway ?: FakeTdlibChannelsGateway()
    }

    override val tdlibMediaGateway: TdlibMediaGateway by lazy {
        realTdlibGateway ?: FakeTdlibMediaGateway()
    }

    private val pendingFileDeletions: PendingFileDeletions by lazy {
        SharedPrefsPendingFileDeletions(appContext)
    }

    override val networkMonitor by lazy { com.ntv2.app.core.network.NetworkMonitor(appContext) }
    override val mobileDataGate by lazy { com.ntv2.app.core.network.MobileDataGate(networkMonitor.state) }

    // Todo vídeo que ganha bytes no disco fica registrado até ser apagado (limpeza de órfãos).
    override val tdlibPlaybackGateway: TdlibPlaybackGateway by lazy {
        TrackingPlaybackGateway(
            delegate = realTdlibGateway ?: FakeTdlibPlaybackGateway(appContext),
            pending = pendingFileDeletions
        )
    }

    override val storageJanitor: StorageJanitor by lazy {
        StorageJanitor(
            storageGateway = realTdlibGateway ?: FakeTdlibStorageGateway(),
            pending = pendingFileDeletions,
            deviceStorage = StatFsDeviceStorage(appContext.filesDir),
            clearImageDiskCache = { appContext.imageLoader.diskCache?.clear() },
            tdlibFilesDir = File(appContext.filesDir, "tdlib/files"),
            verboseLogging = appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        )
    }

    override val telegramAuthDataSource: TelegramAuthDataSource by lazy {
        TdlibTelegramAuthDataSource(
            tdlibGateway = tdlibAuthGateway,
            sessionStore = authSessionStore
        )
    }

    override val telegramChannelsDataSource: TelegramChannelsDataSource by lazy {
        TdlibTelegramChannelsDataSource(tdlibChannelsGateway)
    }

    override val telegramMediaDataSource: TelegramMediaDataSource by lazy {
        TdlibTelegramMediaDataSource(tdlibMediaGateway)
    }

    override val telegramPlaybackDataSource: TelegramPlaybackDataSource by lazy {
        TdlibTelegramPlaybackDataSource(tdlibPlaybackGateway)
    }

    private val videoDecoderPolicy = com.ntv2.app.core.player.exoplayer.VideoDecoderPolicy()

    private val exoPlayerProvider: ExoPlayerProvider by lazy {
        DefaultExoPlayerProvider(appContext, playbackTuning.ramBufferBytes, videoDecoderPolicy)
    }

    // Partes dos filmes divididos que o usuário abriu (preenchido ao abrir; lido pelo player).
    private val multiPartRegistry = com.ntv2.app.core.multipart.MultiPartRegistry()

    // Qual parte o player está lendo em cada filme dividido (o data source escreve; o coordinator lê).
    private val multiPartPlaybackState = com.ntv2.app.core.multipart.MultiPartPlaybackState()

    override val partsLookup: com.ntv2.app.core.multipart.PartsLookup get() = multiPartRegistry

    override val multiPartPreparer: com.ntv2.app.feature.media.domain.MultiPartPreparer by lazy {
        com.ntv2.app.feature.media.data.parts.DefaultMultiPartPreparer(tdlibMediaGateway, multiPartRegistry)
    }

    private val growingFileDataSourceFactory: GrowingFileDataSourceFactory by lazy {
        GrowingFileDataSourceFactory(
            partsLookup = multiPartRegistry,
            partsPlaybackState = multiPartPlaybackState,
            partialFileAccessor = telegramPlaybackDataSource,
            stallTimeoutMs = playbackTuning.ioStallTimeoutMs,
            readAheadBytes = playbackTuning.aheadWindowBytes,
            onLowStorage = { storageJanitor.onLowStorageDuringPlayback() },
            isNetworkReady = { tdlibPlaybackGateway.networkReady.value },
            // Libera do disco o trecho já assistido: um filme ocupa ~250 MB em vez do tamanho todo.
            diskWindow = DiskWindowPolicy(
                headPinBytes = playbackTuning.diskHeadPinBytes,
                tailPinBytes = playbackTuning.diskTailPinBytes,
                keepBehindBytes = playbackTuning.diskKeepBehindBytes,
                minEvictBytes = playbackTuning.diskMinEvictBytes
            )
        )
    }

    override val profileStore: com.ntv2.app.core.profiles.ProfileStore by lazy {
        com.ntv2.app.core.profiles.ProfileStore.get(appContext).also { store ->
            store.onLocalChange = { notifyPersonalizationChange(com.ntv2.app.core.backend.sync.LocalChange.EDIT) }
            // Perfil apagado (aqui ou em outro aparelho): a lista, o histórico e o progresso dele saem
            // por tombstone, para a remoção chegar também aos outros aparelhos.
            store.onProfileRemoved = { id ->
                profileCleanupScope.launch {
                    val t = System.currentTimeMillis()
                    runCatching {
                        appDatabase.favoriteDao().markProfileDeleted(id, t)
                        appDatabase.watchHistoryDao().markAllDeleted(id, t)
                        appDatabase.playbackProgressDao().markProfileDeleted(id, t)
                    }
                    notifyPersonalizationChange(com.ntv2.app.core.backend.sync.LocalChange.EDIT)
                }
            }
        }
    }

    private val profileCleanupScope by lazy {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    }

    override val playbackProgressStore: PlaybackProgressStore by lazy {
        RoomPlaybackProgressStore(
            appDatabase.playbackProgressDao(),
            appDatabase.watchHistoryDao(),
            profile = profileStore,
            onLocalChange = ::notifyPersonalizationChange
        )
    }

    override val userLibraryRepository: com.ntv2.app.core.library.UserLibraryRepository by lazy {
        com.ntv2.app.core.library.RoomUserLibraryRepository(
            appDatabase.favoriteDao(),
            profile = profileStore,
            onLocalChange = ::notifyPersonalizationChange
        )
    }

    override val playbackCoordinator: PlaybackCoordinator by lazy {
        DefaultPlaybackCoordinator(
            playbackDataSource = telegramPlaybackDataSource,
            exoPlayerProvider = exoPlayerProvider,
            dataSourceFactory = growingFileDataSourceFactory,
            progressStore = playbackProgressStore,
            ramBufferBytes = playbackTuning.ramBufferBytes.toLong(),
            refreshNetwork = { tdlibPlaybackGateway.refreshNetwork() },
            videoDecoderPolicy = videoDecoderPolicy,
            decoderTroubleMemory = com.ntv2.app.core.player.exoplayer.SharedPrefsDecoderTroubleMemory(appContext),
            partsLookup = multiPartRegistry,
            partsPlaybackState = multiPartPlaybackState,
            onPlaybackError = { mediaId, code, decoder, codec ->
                telemetryLogger.log(
                    com.ntv2.app.core.backend.telemetry.TelemetryEvents.PLAYBACK_ERROR,
                    mapOf("media_id" to mediaId, "code" to code, "decoder" to decoder, "codec" to codec)
                )
            },
            onPlaybackSettled = {
                notifyPersonalizationChange(com.ntv2.app.core.backend.sync.LocalChange.PLAYBACK_SETTLED)
            },
            supportsDolbyVision = { format ->
                com.ntv2.app.core.player.exoplayer.DolbyVisionFallback.deviceDecodesDolbyVision(appContext, format)
            }
        )
    }

    override val playbackSourceResolver: PlaybackSourceResolver by lazy {
        DefaultPlaybackSourceResolver(telegramPlaybackDataSource, multiPartRegistry)
    }

    override val videoPrefetcher: com.ntv2.app.core.player.prefetch.VideoPrefetcher by lazy {
        com.ntv2.app.core.player.prefetch.TdlibVideoPrefetcher(tdlibPlaybackGateway) { !mobileDataGate.shouldWarn }
    }

    override val castManager: com.ntv2.app.core.cast.CastManager by lazy {
        com.ntv2.app.core.cast.CastManager(appContext)
    }

    // Entrega o vídeo ao Chromecast pela mesma fonte do player (baixa do TDLib sob demanda).
    override val localStreamServer: com.ntv2.app.core.cast.LocalStreamServer by lazy {
        com.ntv2.app.core.cast.LocalStreamServer(appContext, growingFileDataSourceFactory)
    }

    override val playbackController: PlaybackController by lazy {
        DefaultPlaybackController(
            coordinator = playbackCoordinator,
            sourceResolver = playbackSourceResolver,
            progressStore = playbackProgressStore,
            storageGuard = storageJanitor,
            networkRefresher = { tdlibPlaybackGateway.refreshNetwork() }
        )
    }

    override val userPreferencesDataStore: UserPreferencesDataStore by lazy {
        UserPreferencesDataStore(appContext)
    }

    override val appDatabase: AppDatabase by lazy {
        AppDatabase.build(appContext)
    }

    override val authRepository: AuthRepository by lazy {
        TelegramAuthRepository(telegramAuthDataSource)
    }

    override val channelRepository: ChannelRepository by lazy {
        DefaultChannelRepository(
            telegramChannelsDataSource = telegramChannelsDataSource,
            selectedChannelDao = appDatabase.selectedChannelDao()
        )
    }

    override val mediaRepository: MediaRepository by lazy {
        DefaultMediaRepository(telegramMediaDataSource)
    }

    override val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(userPreferencesDataStore)
    }

    override val mediaDetailsCache: MediaDetailsCache by lazy { MediaDetailsCache() }

    override val upNextQueue: com.ntv2.app.feature.media.domain.UpNextQueue by lazy {
        com.ntv2.app.feature.media.domain.UpNextQueue()
    }

    override val searchIndexRepository: SearchIndexRepository by lazy {
        SearchIndexRepository(
            privateIndex = {
                backendSession.accessToken()?.let { token ->
                    okhttp3.Request.Builder()
                        .url("${com.ntv2.app.BuildConfig.SUPABASE_URL}/storage/v1/object/authenticated/catalog/index.json")
                        .header("apikey", com.ntv2.app.BuildConfig.SUPABASE_ANON_KEY)
                        .header("Authorization", "Bearer $token")
                        .build()
                }
            },
            client = httpClient,
            // Flag remote_catalog ligada e primeira carga concluída: a busca lê o catálogo local.
            localIndex = {
                if (remoteCatalogOn() && catalogStore.cursor() != null) {
                    com.ntv2.app.feature.media.data.index.CatalogIndexSnapshot.load(catalogStore)
                } else {
                    null
                }
            },
            refreshLocal = { if (remoteCatalogOn()) catalogSync?.syncOnce(force = true) }
        )
    }

    override val updateRepository: UpdateRepository by lazy {
        com.ntv2.app.feature.update.data.MinVersionUpdateRepository(
            delegate = HttpUpdateRepository(manifestUrl = UPDATE_MANIFEST_URL),
            minVersionCode = { remoteConfigRepository.refresh().minVersionCode }
        )
    }

    override val updateDownloadManager: ApkDownloadManager by lazy { ApkDownloadManager(appContext) }
    override val updateVerifier: ApkVerifier by lazy { ApkVerifier(appContext) }
    override val updateInstaller: AppUpdateInstaller by lazy { AppUpdateInstaller(appContext) }
    override val appReplacer: AppReplacer by lazy { AppReplacer(appContext) }
    override val updatePreferences: UpdatePreferences by lazy { UpdatePreferences(appContext) }

    override val backendClient: com.ntv2.app.core.backend.SupabaseClient by lazy {
        com.ntv2.app.core.backend.SupabaseClient(
            com.ntv2.app.core.backend.BackendConfig(
                url = com.ntv2.app.BuildConfig.SUPABASE_URL,
                anonKey = com.ntv2.app.BuildConfig.SUPABASE_ANON_KEY
            ),
            transport = com.ntv2.app.core.backend.OkHttpTransport(httpClient)
        )
    }

    override val backendSession: com.ntv2.app.core.backend.BackendSession by lazy {
        com.ntv2.app.core.backend.BackendSession(
            backendClient,
            com.ntv2.app.core.backend.DataStoreBackendTokenStore(appContext)
        )
    }

    override val remoteConfigRepository: com.ntv2.app.core.backend.config.RemoteConfigRepository by lazy {
        backendSession // liga o token do usuário no cliente antes da primeira chamada
        com.ntv2.app.core.backend.config.RemoteConfigRepository(
            backendClient,
            com.ntv2.app.core.backend.config.DataStoreRemoteConfigCache(appContext)
        )
    }

    override val telemetryLogger: com.ntv2.app.core.backend.telemetry.TelemetryLogger by lazy {
        backendSession
        com.ntv2.app.core.backend.telemetry.TelemetryLogger(
            client = backendClient,
            telemetryEnabled = { remoteConfigRepository.current.telemetryEnabled },
            appVersion = com.ntv2.app.BuildConfig.VERSION_NAME,
            deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
        )
    }

    override val mediaReporter: com.ntv2.app.feature.media.data.report.MediaReporter by lazy {
        backendSession
        com.ntv2.app.feature.media.data.report.MediaReporter(
            client = backendClient,
            directMessage = { to, text -> tdlibMediaGateway.sendDirectMessage(to, text) },
            pending = com.ntv2.app.feature.media.data.report.FilePendingReportStore(
                File(appContext.filesDir, "pending_reports.json")
            ),
            config = { remoteConfigRepository.current },
            telemetry = telemetryLogger
        )
    }

    override val syncRunner: com.ntv2.app.core.backend.sync.SyncRunner? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        val syncer = com.ntv2.app.core.backend.sync.PersonalizationSyncer(
            client = backendClient,
            session = backendSession,
            favoriteDao = appDatabase.favoriteDao(),
            progressDao = appDatabase.playbackProgressDao(),
            historyDao = appDatabase.watchHistoryDao(),
            marks = com.ntv2.app.core.backend.sync.DataStoreSyncMarks(appContext),
            profiles = profileStore,
            premiumCheck = { premiumRepository?.syncAllowed() ?: true }
        )
        val prefs = appContext.getSharedPreferences("sync_status", Context.MODE_PRIVATE)
        com.ntv2.app.core.backend.sync.SyncRunner(
            run = { forceFull -> syncer.sync(forceFull) },
            loadLastSuccess = { prefs.getLong("last_success", 0L) },
            saveLastSuccess = { prefs.edit().putLong("last_success", it).apply() }
        )
    }

    override val personalizationSync: com.ntv2.app.core.backend.sync.PersonalizationSyncScheduler? by lazy {
        val runner = syncRunner ?: return@lazy null
        com.ntv2.app.core.backend.sync.PersonalizationSyncScheduler(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO),
            runSync = { runner.auto() },
            onError = { android.util.Log.w("NtvSync", "sincronização falhou: ${it.message}") }
        )
    }

    override val premiumRepository: com.ntv2.app.core.backend.premium.PremiumRepository? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        com.ntv2.app.core.backend.premium.PremiumRepository(
            client = backendClient,
            session = backendSession,
            // Virou Premium: sincroniza já (sobe a Minha lista deste aparelho para a conta).
            onPremiumChanged = { personalizationSync?.requestNow() }
        )
    }

    override val accountRepository: com.ntv2.app.core.backend.account.AccountRepository? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        backendSession // liga o token do usuário no cliente antes da primeira chamada
        com.ntv2.app.core.backend.account.AccountRepository(
            client = backendClient,
            wipeLocal = {
                // Depois do apagamento no servidor: some tudo que é pessoal neste aparelho.
                appDatabase.favoriteDao().deleteAll()
                appDatabase.watchHistoryDao().deleteAll()
                appDatabase.playbackProgressDao().deleteAll()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { profileStore.resetToDefaults() }
            }
        )
    }

    override val notificationsRepository: com.ntv2.app.core.backend.notifications.NotificationsRepository? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        backendSession // liga o token do usuário no cliente antes da primeira chamada
        com.ntv2.app.core.backend.notifications.NotificationsRepository(backendClient)
    }

    override val requestsRepository: com.ntv2.app.core.backend.requests.RequestsRepository? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        backendSession // liga o token do usuário no cliente antes da primeira chamada
        com.ntv2.app.core.backend.requests.RequestsRepository(backendClient)
    }

    override val deviceLinkRepository: com.ntv2.app.core.backend.link.DeviceLinkRepository? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        com.ntv2.app.core.backend.link.DeviceLinkRepository(
            client = backendClient,
            session = backendSession,
            deviceName = { deviceDisplayName() },
            // Entrou ou saiu de uma conta: a sincronização sobe e baixa tudo da conta nova.
            onAccountChanged = {
                syncRunner?.requestFullNext()
                personalizationSync?.requestNow()
            }
        )
    }

    override val telegramLinkRepository: com.ntv2.app.core.backend.link.TelegramLinkRepository? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        com.ntv2.app.core.backend.link.TelegramLinkRepository(
            client = backendClient,
            session = backendSession,
            botUsername = { remoteConfigRepository.config.value.telegramLinkBot },
            sendBotStart = { bot, parameter -> tdlibMediaGateway.sendBotStart(bot, parameter) },
            deviceName = { deviceDisplayName() },
            onAccountChanged = {
                syncRunner?.requestFullNext()
                personalizationSync?.requestNow()
            },
            loadMark = { appContext.loadTelegramLinkMark() },
            saveMark = { appContext.saveTelegramLinkMark(it) }
        )
    }

    /** "TV · AFTKM" / "Celular · SM-S911B": aparece na lista de aparelhos conectados. */
    private fun deviceDisplayName(): String {
        val pm = appContext.packageManager
        val kind = if (pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) "TV" else "Celular"
        return "$kind · ${android.os.Build.MODEL}"
    }

    private fun notifyPersonalizationChange(change: com.ntv2.app.core.backend.sync.LocalChange) {
        personalizationSync?.onLocalChange(change)
    }

    // Busca no backend quando ligado (e flag remote_search não desligada); senão/erro/timeout, índice local.
    override val catalogSearch: com.ntv2.app.feature.media.data.index.CatalogSearch by lazy {
        val flag = com.ntv2.app.core.backend.catalog.RemoteSearchFlag(backendClient)
        com.ntv2.app.feature.media.data.index.FallbackCatalogSearch(
            remote = com.ntv2.app.core.backend.catalog.RemoteCatalogSearch(backendClient),
            local = com.ntv2.app.feature.media.data.index.LocalCatalogSearch(searchIndexRepository),
            backendEnabled = { backendClient.config.enabled },
            remoteEnabled = { flag.isEnabled() }
        )
    }

    private val catalogStore: com.ntv2.app.core.catalog.CatalogStore by lazy {
        com.ntv2.app.core.catalog.RoomCatalogStore(com.ntv2.app.core.catalog.CatalogDatabase.build(appContext))
    }

    /** Flag `remote_catalog` (ausente = desligada): desligada, cartão e busca ficam como antes. */
    private suspend fun remoteCatalogOn(): Boolean =
        backendClient.config.enabled &&
            remoteConfigRepository.get().flag(com.ntv2.app.core.backend.config.RemoteConfig.FLAG_REMOTE_CATALOG, default = false)

    private val catalogResolver: com.ntv2.app.core.catalog.CatalogCardResolver? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        com.ntv2.app.core.catalog.CatalogCardResolver(catalogStore) { remoteCatalogOn() }
    }

    override val catalogSync: com.ntv2.app.core.catalog.CatalogSync? by lazy {
        if (!backendClient.config.enabled) return@lazy null
        backendSession
        com.ntv2.app.core.catalog.CatalogSync(
            store = catalogStore,
            fetchChanges = com.ntv2.app.core.catalog.CatalogSync.rpcFetcher(backendClient),
            loadSeed = {
                searchIndexRepository.snapshot()
                    ?.let { com.ntv2.app.feature.media.data.index.IndexCatalogSeed.from(it) }
            },
            enabled = { remoteCatalogOn() }
        )
    }

    private companion object {
        // Índice de busca publicado pelo bot (GitHub Pages). Trocar aqui se mudar de host.
        const val UPDATE_MANIFEST_URL = "https://nobrinho.github.io/ntv2/update.json"
    }
}
