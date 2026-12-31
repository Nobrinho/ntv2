package com.ntv2.app.core.navigation

import com.ntv2.app.core.ui.initialKeyFocus
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import com.ntv2.app.feature.auth.domain.model.AuthState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.currentBackStackEntryAsState
import com.ntv2.app.core.ui.ConfirmDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ntv2.app.di.AppContainer
import com.ntv2.app.feature.auth.presentation.LoginScreen
import com.ntv2.app.feature.auth.presentation.viewmodel.LoginViewModel
import com.ntv2.app.feature.auth.presentation.viewmodel.LoginViewModelFactory
import com.ntv2.app.feature.auth.domain.model.LoginMode
import com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo
import com.ntv2.app.feature.channels.presentation.ChannelSelectionScreen
import com.ntv2.app.feature.channels.presentation.viewmodel.ChannelSelectionViewModel
import com.ntv2.app.feature.channels.presentation.viewmodel.ChannelSelectionViewModelFactory
import com.ntv2.app.feature.media.presentation.MediaLibraryScreen
import com.ntv2.app.feature.media.presentation.viewmodel.MediaLibraryViewModel
import com.ntv2.app.feature.media.presentation.viewmodel.MediaLibraryViewModelFactory
import com.ntv2.app.feature.playback.presentation.PlaybackScreen
import com.ntv2.app.feature.playback.presentation.PlayerScreenViewModel
import com.ntv2.app.feature.playback.presentation.PlayerScreenViewModelFactory
import com.ntv2.app.feature.settings.presentation.SettingsScreen
import com.ntv2.app.feature.splash.presentation.SplashScreen
import com.ntv2.app.feature.update.presentation.UpdateStage
import com.ntv2.app.feature.update.presentation.UpdateViewModel
import com.ntv2.app.feature.update.presentation.UpdateViewModelFactory
import com.ntv2.app.core.ui.icons.NbrIcons

@Composable
fun AppNavHost(
    appContainer: AppContainer
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val updateViewModel: UpdateViewModel = viewModel(
        factory = UpdateViewModelFactory(
            repository = appContainer.updateRepository,
            downloader = appContainer.updateDownloadManager,
            verifier = appContainer.updateVerifier,
            installer = appContainer.updateInstaller,
            preferences = appContainer.updatePreferences,
            replacer = appContainer.appReplacer
        )
    )
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val activityManager = remember(context) {
        context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    }
    val lowRamDevice = remember(activityManager) { activityManager?.isLowRamDevice == true }
    // Teto de cards mantidos na grade, automático por aparelho: o que passa disso volta pela
    // página "para cima" ao subir. Aparelhos fracos mantêm menos (a cada página a lista inteira é
    // refiltrada/projetada — custo de CPU proporcional ao tamanho).
    val maxRetainedCards = remember(activityManager, lowRamDevice) {
        val memoryClassMb = activityManager?.memoryClass ?: 256
        // Android < 8 com heap de até 192 MB (Fire TV Stick 4K): as capas vivem no heap Java, então
        // mantém menos cards em memória.
        val legacyHeap = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O && memoryClassMb <= 192
        when {
            lowRamDevice || memoryClassMb <= 128 -> 300
            legacyHeap -> 500
            else -> 1_000
        }
    }
    // Do NavHost, não da tela do player: ela sai da composição ao trocar de episódio.
    val playNextScope = rememberCoroutineScope()
    var showExitDialog by remember { mutableStateOf(false) }
    // Sinal para a tela de baixo restaurar o foco quando o "Fechar o aplicativo?" é cancelado.
    var focusRestoreSignal by remember { mutableStateOf(0) }
    // Pedidos vindos do rail das Configurações: abrir a busca / atualizar a Biblioteca.
    var openSearchRequest by remember { mutableStateOf(0) }
    var refreshLibraryRequest by remember { mutableStateOf(0) }
    var dismissedUpdatePromptVersion by remember { mutableStateOf<Long?>(null) }
    // Cobre a tela com feedback enquanto o logout (recriação do cliente TDLib) acontece.
    var loggingOut by remember { mutableStateOf(false) }
    // Splash como OVERLAY: o app real (Login → Biblioteca) monta e carrega POR TRÁS enquanto a
    // intro cobre a tela; ao terminar, ela some (fade) e revela a Biblioteca já pronta.
    // Respeita o toggle "Animações" das Configurações (off → pula a intro).
    var showSplash by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (!appContainer.settingsRepository.animationsEnabled.first()) showSplash = false
    }
    // Introdução da primeira abertura (overlay sobre o Login, logo após o splash). Quem já está
    // logado (ex.: atualizou o app) nunca a vê. replayOnboarding = reaberta pelas Configurações.
    var showOnboarding by rememberSaveable { mutableStateOf(false) }
    var replayOnboarding by rememberSaveable { mutableStateOf(false) }
    // Tour "Como usar o app" e dicas por tela: uma vez por perfil, ou de novo pelas Configurações.
    val tour = remember { com.ntv2.app.core.ui.tour.TourState() }
    val tourAdaptive = rememberAdaptiveLayoutInfo()
    val isTvDevice = tourAdaptive.isTv
    LaunchedEffect(Unit) {
        val prefs = appContainer.userPreferencesDataStore
        if (prefs.onboardingCompleted.first()) return@LaunchedEffect
        if (appContainer.authSessionStore.session.first().isLoggedIn) {
            prefs.setOnboardingCompleted(true)
        } else {
            showOnboarding = true
        }
    }

    // O app não deve fechar direto no "Voltar" quando está na raiz (sem tela anterior).
    // Nesse caso, pedimos confirmação. Fora da raiz, o Voltar navega normalmente (callback desabilitado).
    val currentEntry by navController.currentBackStackEntryAsState()
    val atRoot = currentEntry != null && navController.previousBackStackEntry == null
    BackHandler(enabled = atRoot) { showExitDialog = true }

    // Sessão do Telegram revogada/deslogada FORA do app: detecção + reação global.
    val rootScope = rememberCoroutineScope()
    val authUi by appContainer.authRepository.authState.collectAsStateWithLifecycle(initialValue = AuthState())
    val lifecycleOwner = LocalLifecycleOwner.current
    // Ao voltar ao foreground, sonda a sessão (GetMe leve): se foi revogada, vira sessionExpired.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                rootScope.launch { runCatching { appContainer.authRepository.verifySessionActive() } }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Quando cai a sessão estando numa tela autenticada, volta ao Login (o aviso é exibido lá).
    // Mantém os canais escolhidos: ao relogar, o usuário retorna direto à biblioteca.
    val currentRoute = currentEntry?.destination?.route

    // O splash só some quando o que vem por trás está pronto: logado → saiu do Login e, na Biblioteca,
    // a 1ª página já carregou (sem esqueleto) e o "Quem está assistindo?" já foi aberto por baixo.
    // Deslogado → o Login aparece no tempo normal da intro. Teto de espera para nunca prender o app.
    var libraryReady by remember { mutableStateOf(false) }
    var splashWaitsForLibrary by remember { mutableStateOf<Boolean?>(null) }
    var splashWaitExpired by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        splashWaitsForLibrary = runCatching { appContainer.authSessionStore.session.first().isLoggedIn }
            .getOrDefault(false)
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(SPLASH_MAX_WAIT_MS)
        splashWaitExpired = true
    }
    val splashReady = splashWaitExpired || when (splashWaitsForLibrary) {
        null -> false
        false -> true
        true -> currentRoute != null && currentRoute != RoutePath.LOGIN &&
            (currentRoute != RoutePath.MEDIA_LIBRARY || libraryReady)
    }

    LaunchedEffect(authUi.sessionExpired, currentRoute) {
        if (authUi.sessionExpired && currentRoute != null &&
            currentRoute != RoutePath.LOGIN && !loggingOut
        ) {
            // MESMA mecânica do logout manual (overlay "Saindo…" + logout completo): a sessão foi
            // revogada, então canais/mídias/estado anteriores não valem mais. logout() recria o
            // cliente TDLib; limpamos canais + canal ativo para o próximo login ser um "primeiro
            // login" (checa canais → seleção), evitando grade vazia presa carregando dados inacessíveis.
            loggingOut = true
            runCatching { appContainer.authRepository.logout() }
            runCatching { appContainer.channelRepository.clearSelectedChannels() }
            runCatching { appContainer.settingsRepository.updateActiveChannelId(0L) }
            navController.navigate(RoutePath.LOGIN) {
                popUpTo(navController.graph.id) { inclusive = true }
            }
            loggingOut = false
        }
    }

  // Perfis de acesso (ProfileStore, sincronizados com a conta): "Quem está assistindo?" na primeira abertura da
  // Biblioteca de cada execução quando há mais de um perfil; troca rápida pelo topo e Configurações.
  val profileStore = remember(appContainer) { appContainer.profileStore }
  var profileScreen by remember { mutableStateOf<com.ntv2.app.feature.profiles.presentation.ProfileScreen?>(null) }
  // Caixa de avisos da conta: atualiza ao voltar para o app e a cada 5 min com ele aberto; bolinha no perfil.
  val notificationsRepo = appContainer.notificationsRepository
  val notificationsState by (notificationsRepo?.state
      ?: remember { kotlinx.coroutines.flow.MutableStateFlow(com.ntv2.app.core.backend.notifications.NotificationsState()) })
      .collectAsStateWithLifecycle()
  var showNotifications by rememberSaveable { mutableStateOf(false) }
  // Aviso tocado com título (m_/s_): a Biblioteca abre os Detalhes e zera o pedido.
  val pendingOpenNtvId = remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }
  // Pedidos de mídia: aberto pelo perfil (sem texto) ou pela busca sem resultado (com o texto buscado).
  val requestsRepo = appContainer.requestsRepository
  var requestsQuery by rememberSaveable { mutableStateOf<String?>(null) }
  var showRequests by rememberSaveable { mutableStateOf(false) }
  val notifLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(notificationsRepo) {
      val repo = notificationsRepo ?: return@LaunchedEffect
      notifLifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
          while (true) {
              runCatching { repo.refresh() }.onFailure { android.util.Log.w("NtvAvisos", "avisos: ${it.message}") }
              kotlinx.coroutines.delay(5 * 60_000L)
          }
      }
  }
  var profilePickedThisRun by rememberSaveable { mutableStateOf(false) }
  val activeProfileId by profileStore.activeId.collectAsStateWithLifecycle()
  val profileList by profileStore.profiles.collectAsStateWithLifecycle()
  // Abre já por baixo do splash: quando ele some, revela direto o seletor (e não a grade antes dele).
  LaunchedEffect(currentRoute, showOnboarding) {
      if (!profilePickedThisRun && currentRoute == RoutePath.MEDIA_LIBRARY && !showOnboarding) {
          profilePickedThisRun = true
          if (profileStore.profiles.value.size > 1) {
              profileScreen = com.ntv2.app.feature.profiles.presentation.ProfileScreen.Picker
          }
      }
  }
  val toursSeen by appContainer.userPreferencesDataStore.toursSeen.collectAsStateWithLifecycle(initialValue = null)
  fun goToLibrary() {
      if (navController.currentDestination?.route == RoutePath.MEDIA_LIBRARY) return
      navController.navigate(RoutePath.MEDIA_LIBRARY) {
          popUpTo(RoutePath.MEDIA_LIBRARY) { inclusive = false }
          launchSingleTop = true
      }
  }
  // Cada passo do tour leva o app à tela dele (também ao voltar um passo).
  LaunchedEffect(tour.current) {
      val place = tour.current?.place ?: return@LaunchedEffect
      profileScreen = com.ntv2.app.feature.profiles.presentation.ProfileScreen.Switcher
          .takeIf { place == com.ntv2.app.core.ui.tour.TourPlace.ProfileMenu }
      if (place == com.ntv2.app.core.ui.tour.TourPlace.Settings) navController.navigate(RoutePath.SETTINGS) { launchSingleTop = true }
      else goToLibrary()
  }
  tour.onEnd = { id, main ->
      rootScope.launch { appContainer.userPreferencesDataStore.setTourSeen(id) }
      if (main) {
          profileScreen = null
          goToLibrary()
          focusRestoreSignal++
      }
  }
  val profileActions = remember(activeProfileId, profileList, notificationsState.unread) {
      com.ntv2.app.core.profiles.ProfileActions(
          current = profileList.firstOrNull { it.id == activeProfileId } ?: profileList.firstOrNull(),
          openSwitcher = { profileScreen = com.ntv2.app.feature.profiles.presentation.ProfileScreen.Switcher },
          openManage = { profileScreen = com.ntv2.app.feature.profiles.presentation.ProfileScreen.Manage },
          hasUnreadNotifications = notificationsState.unread,
          openRequests = if (requestsRepo == null) null else { q -> requestsQuery = q; showRequests = true }
      )
  }

  val startMainTour = {
      tour.start(
          "$activeProfileId:$MAIN_TOUR",
          com.ntv2.app.core.ui.tour.mainTourSteps(
              isTv = isTvDevice,
              requests = requestsRepo != null && profileActions.current?.kids != true,
              notifications = notificationsRepo != null
          )
      )
  }

  // "Animações" (Configurações) para qualquer tela: liga o anel de foco deslizante.
  val settingAnimations by appContainer.settingsRepository.animationsEnabled.collectAsStateWithLifecycle(initialValue = true)
  // Respeita também o "movimento reduzido" do sistema (escala de animações = 0).
  val appContext = androidx.compose.ui.platform.LocalContext.current
  val systemAnimations = remember {
      runCatching {
          android.provider.Settings.Global.getFloat(appContext.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
      }.getOrDefault(true)
  }
  val globalAnimations = settingAnimations && systemAnimations
  // Perfis abertos por cima: se o foco estiver na tela de baixo (ex.: a biblioteca pediu foco ao
  // carregar), o D-pad agiria num item invisível e o app pareceria travado. Redireciona para o overlay.
  val profileFocus = remember { androidx.compose.ui.focus.FocusRequester() }
  var profileHasFocus by remember { mutableStateOf(false) }
  // Diálogos (atualização, sair etc.) ficam por cima dos perfis: com o foco num deles, os perfis
  // não podem tomar o foco nem as teclas, senão o D-pad age na tela escondida atrás do diálogo.
  var rootHasFocus by remember { mutableStateOf(false) }
  var navHasFocus by remember { mutableStateOf(false) }
  val dialogHasFocus = rootHasFocus && !navHasFocus && !profileHasFocus
  // Abre já com o 1º perfil focado e recupera o foco se a tela de baixo o tomar ao carregar.
  // (Aberta por toque, o pedido é recusado; a 1ª tecla entrega o foco via initialKeyFocus.)
  // Com o splash por cima, o foco fica com ele (as teclas não podem escolher um perfil invisível).
  androidx.compose.runtime.LaunchedEffect(profileScreen != null, profileHasFocus, showSplash) {
      if (profileScreen == null || profileHasFocus || showSplash) return@LaunchedEffect
      repeat(10) {
          kotlinx.coroutines.delay(80)
          if (profileHasFocus) return@LaunchedEffect
          if (rootHasFocus && !navHasFocus) return@repeat // um diálogo está com o foco
          runCatching { profileFocus.requestFocus() }
      }
  }
  // Overlays registram o item inicial; a 1ª tecla depois do toque leva o foco até ele (sem anel no toque).
  val initialFocusStack = com.ntv2.app.core.ui.rememberInitialFocusStack()
  Box(modifier = Modifier.fillMaxSize()
      .onFocusChanged { rootHasFocus = it.hasFocus }
      .onPreviewKeyEvent { e ->
      if (profileScreen == null || profileHasFocus || dialogHasFocus || e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
      val nav = when (e.key) {
          Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
          Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> true
          else -> false
      }
      if (nav) runCatching { profileFocus.requestFocus() }
      nav
  }) {
   androidx.compose.runtime.CompositionLocalProvider(
       com.ntv2.app.core.ui.LocalFocusRestoreSignal provides focusRestoreSignal,
       com.ntv2.app.core.ui.LocalAnimationsEnabled provides globalAnimations,
       com.ntv2.app.core.profiles.LocalProfileActions provides profileActions,
       com.ntv2.app.core.ui.LocalInitialFocusStack provides initialFocusStack,
       com.ntv2.app.core.ui.tour.LocalTour provides tour
   ) {
    NavHost(
        navController = navController,
        startDestination = RoutePath.LOGIN,
        modifier = Modifier.onFocusChanged { navHasFocus = it.hasFocus },
        enterTransition = { androidx.compose.animation.EnterTransition.None },
        exitTransition = { androidx.compose.animation.ExitTransition.None },
        popEnterTransition = { androidx.compose.animation.EnterTransition.None },
        popExitTransition = { androidx.compose.animation.ExitTransition.None }
    ) {
        composable(RoutePath.LOGIN) {
            // TV inicia no QR Code; celular inicia no telefone.
            val loginAdaptive = rememberAdaptiveLayoutInfo()
            val initialLoginMode = if (loginAdaptive.isTv) LoginMode.QrCode else LoginMode.Phone
            val loginViewModel: LoginViewModel = viewModel(
                factory = LoginViewModelFactory(appContainer.authRepository, initialLoginMode)
            )
            val scope = rememberCoroutineScope()
            LoginScreen(
                viewModel = loginViewModel,
                sessionEndedNotice = authUi.sessionExpired,
                onLoginSuccess = {
                    // Já logado: se já há canais escolhidos, pula a seleção e vai direto para a
                    // biblioteca; só mostra a seleção de canais na primeira vez (nenhum selecionado).
                    scope.launch {
                        val hasChannels = appContainer.channelRepository
                            .observeSelectedChannelIds().first().isNotEmpty()
                        val destination = if (hasChannels) {
                            RoutePath.MEDIA_LIBRARY
                        } else {
                            RoutePath.CHANNEL_SELECTION
                        }
                        navController.navigate(destination) {
                            popUpTo(RoutePath.LOGIN) { inclusive = true }
                        }
                    }
                }
            )
        }

        composable(RoutePath.CHANNEL_SELECTION) {
            val channelScope = rememberCoroutineScope()
            val channelViewModel: ChannelSelectionViewModel = viewModel(
                factory = ChannelSelectionViewModelFactory(
                    channelRepository = appContainer.channelRepository,
                    authRepository = appContainer.authRepository
                )
            )
            ChannelSelectionScreen(
                viewModel = channelViewModel,
                // "Voltar" só quando há tela anterior (veio das Configurações); no 1º login é a raiz.
                showBack = navController.previousBackStackEntry != null,
                onOpenLibrary = {
                    // Vai para a biblioteca sem empilhar a seleção de canais (evita duplicatas
                    // ao abrir "Canais" pela própria biblioteca).
                    navController.navigate(RoutePath.MEDIA_LIBRARY) {
                        popUpTo(RoutePath.CHANNEL_SELECTION) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onBack = { navController.popBackStack() },
                onLogout = {
                    // Mesmo fluxo das Configurações: overlay "Saindo…" + aguarda o logout (recria o
                    // cliente TDLib) antes de ir ao Login, limpando canais + canal ativo.
                    loggingOut = true
                    channelScope.launch {
                        runCatching { appContainer.authRepository.logout() }
                        runCatching { appContainer.channelRepository.clearSelectedChannels() }
                        runCatching { appContainer.settingsRepository.updateActiveChannelId(0L) }
                        navController.navigate(RoutePath.LOGIN) {
                            popUpTo(navController.graph.id) { inclusive = true }
                        }
                        loggingOut = false
                    }
                }
            )
        }

        composable(RoutePath.MEDIA_LIBRARY) {
            // Passo da grade (reflete na paginação em múltiplos): TV e tablet mostram muitas colunas
            // (5-6), celular 2. Pelo aparelho e não pelo layout: o ViewModel não é recriado ao girar.
            val mediaGridStep = if (rememberAdaptiveLayoutInfo().isPhone) 2 else 5
            val mediaViewModel: MediaLibraryViewModel = viewModel(
                factory = MediaLibraryViewModelFactory(
                    mediaRepository = appContainer.mediaRepository,
                    channelRepository = appContainer.channelRepository,
                    settingsRepository = appContainer.settingsRepository,
                    progressStore = appContainer.playbackProgressStore,
                    userLibraryRepository = appContainer.userLibraryRepository,
                    mediaDetailsCache = appContainer.mediaDetailsCache,
                    maxRetainedItems = maxRetainedCards,
                    gridStep = mediaGridStep,
                    searchIndexRepository = appContainer.searchIndexRepository,
                    catalogSearch = appContainer.catalogSearch,
                    videoPrefetcher = appContainer.videoPrefetcher,
                    mediaReporter = appContainer.mediaReporter,
                    upNextQueue = appContainer.upNextQueue,
                    multiPartPreparer = appContainer.multiPartPreparer,
                    telemetry = appContainer.telemetryLogger,
                    trailerPreviewRemote = {
                        appContainer.remoteConfigRepository.current.flag(
                            com.ntv2.app.core.backend.config.RemoteConfig.FLAG_TRAILER_PREVIEW,
                            default = true
                        )
                    },
                    // Perfil infantil ativo: a biblioteca só mostra o que ele pode ver (KidsFilter).
                    kidsMaxRating = kotlinx.coroutines.flow.combine(profileStore.activeId, profileStore.profiles) { id, list ->
                        list.firstOrNull { it.id == id }?.takeIf { it.kids }?.maxRating
                    }
                )
            )
            // Sinal para o splash: a 1ª página da grade já saiu do esqueleto.
            LaunchedEffect(mediaViewModel) {
                mediaViewModel.uiState.first { !it.isLoading }
                libraryReady = true
            }
            MediaLibraryScreen(
                viewModel = mediaViewModel,
                openSearchRequest = openSearchRequest,
                onSearchRequestConsumed = { openSearchRequest = 0 },
                refreshRequest = refreshLibraryRequest,
                onRefreshRequestConsumed = { refreshLibraryRequest = 0 },
                openTitleRequest = pendingOpenNtvId,
                lowRamPlaybackWarnings = lowRamDevice,
                onOpenSettings = { navController.navigate(RoutePath.SETTINGS) { launchSingleTop = true } },
                onOpenPlaybackPlaceholder = { mediaId, fileId, title, channelName, durationSeconds, fileName, thumbnailPath ->
                    navController.navigate(
                        RoutePath.playbackPlaceholder(
                            mediaId = Uri.encode(mediaId),
                            fileId = fileId,
                            title = Uri.encode(title),
                            channel = Uri.encode(channelName),
                            duration = durationSeconds,
                            fileName = Uri.encode(fileName ?: ""),
                            thumbnail = Uri.encode(thumbnailPath ?: "")
                        )
                    )
                }
            )
        }

        composable(RoutePath.SETTINGS) {
            val scope = rememberCoroutineScope()
            val settings = appContainer.settingsRepository
            val showCovers by settings.showCovers.collectAsStateWithLifecycle(initialValue = true)
            val animationsEnabled by settings.animationsEnabled.collectAsStateWithLifecycle(initialValue = true)
            val minDuration by settings.minDurationMinutes.collectAsStateWithLifecycle(initialValue = 15)
            val castPhotos by settings.castPhotos.collectAsStateWithLifecycle(initialValue = true)
            val trailerPreview by settings.trailerPreview.collectAsStateWithLifecycle(initialValue = true)
            val nativeBlurGlow by settings.nativeBlurGlow.collectAsStateWithLifecycle(initialValue = true)
            val cardLoadingStyleName by settings.cardLoadingStyle
                .collectAsStateWithLifecycle(initialValue = com.ntv2.app.core.ui.CardLoadingStyle.DEFAULT.name)
            val searchIndex = appContainer.searchIndexRepository
            val indexStatus by searchIndex.status.collectAsStateWithLifecycle()
            SettingsScreen(
                showCovers = showCovers,
                animationsEnabled = animationsEnabled,
                castPhotos = castPhotos,
                trailerPreview = trailerPreview,
                nativeBlurGlow = nativeBlurGlow,
                minDurationMinutes = minDuration,
                cardLoadingStyle = com.ntv2.app.core.ui.CardLoadingStyle.fromName(cardLoadingStyleName),
                onToggleCovers = { scope.launch { settings.updateShowCovers(it) } },
                onToggleAnimations = { scope.launch { settings.updateAnimationsEnabled(it) } },
                onToggleCastPhotos = { scope.launch { settings.updateCastPhotos(it) } },
                onToggleTrailerPreview = { scope.launch { settings.updateTrailerPreview(it) } },
                onToggleNativeBlurGlow = { scope.launch { settings.updateNativeBlurGlow(it) } },
                onChangeMinDuration = { scope.launch { settings.updateMinDurationMinutes(it) } },
                onChangeCardLoadingStyle = { style -> scope.launch { settings.updateCardLoadingStyle(style.name) } },
                onShowIntro = { replayOnboarding = true; showOnboarding = true },
                onShowGuide = {
                    // As dicas por tela também voltam a aparecer.
                    rootScope.launch { appContainer.userPreferencesDataStore.clearToursSeen(activeProfileId) }
                    startMainTour()
                },
                onManageChannels = {
                    navController.navigate(RoutePath.CHANNEL_SELECTION) { launchSingleTop = true }
                },
                onLogout = {
                    // Aguarda o logout concluir (recria o cliente TDLib) ANTES de ir ao Login —
                    // senão a tela de QR abre com o cliente ainda não pronto e trava em "gerando".
                    // Limpa canais + canal ativo para que o próximo login seja um "primeiro login"
                    // (checa canais → seleção quando não houver), sem herdar IDs de outra conta.
                    // Mostra o overlay "Saindo…" enquanto a requisição roda (leva alguns segundos).
                    loggingOut = true
                    scope.launch {
                        runCatching { appContainer.authRepository.logout() }
                        runCatching { appContainer.channelRepository.clearSelectedChannels() }
                        runCatching { appContainer.settingsRepository.updateActiveChannelId(0L) }
                        navController.navigate(RoutePath.LOGIN) {
                            popUpTo(navController.graph.id) { inclusive = true }
                        }
                        loggingOut = false
                    }
                },
                onSearch = {
                    openSearchRequest += 1
                    navController.navigate(RoutePath.MEDIA_LIBRARY) {
                        popUpTo(RoutePath.MEDIA_LIBRARY) { inclusive = false }
                        launchSingleTop = true
                    }
                },
                onRefresh = {
                    refreshLibraryRequest += 1
                    navController.navigate(RoutePath.MEDIA_LIBRARY) {
                        popUpTo(RoutePath.MEDIA_LIBRARY) { inclusive = false }
                        launchSingleTop = true
                    }
                },
                onOpenLibrary = {
                    // Volta para a Biblioteca EXISTENTE (colapsa a pilha) em vez de empilhar outra —
                    // sem isso, alternar Config/Biblioteca acumulava telas e o "voltar" refazia todo
                    // o caminho antes de sair.
                    navController.navigate(RoutePath.MEDIA_LIBRARY) {
                        popUpTo(RoutePath.MEDIA_LIBRARY) { inclusive = false }
                        launchSingleTop = true
                    }
                },
                updateState = updateState,
                onCheckForUpdates = { updateViewModel.check(manual = true) },
                onStartUpdateDownload = updateViewModel::startDownload,
                onInstallUpdate = updateViewModel::install,
                onReplaceInstalledApp = updateViewModel::replaceInstalledApp,
                onCancelUpdateDownload = updateViewModel::cancelDownload,
                indexStatus = indexStatus,
                indexLocked = appContainer.accountRepository?.catalogLocked?.collectAsStateWithLifecycle()?.value == true,
                onRefreshIndex = { scope.launch { searchIndex.refresh(byUser = true) } },
                runConnectionTest = {
                    com.ntv2.app.core.network.ConnectionTester(
                        navController.context,
                        appContainer.tdlibPlaybackGateway
                    ).run()
                },
                deviceLink = appContainer.deviceLinkRepository,
                telegramLink = appContainer.telegramLinkRepository,
                syncRunner = appContainer.syncRunner,
                premium = appContainer.premiumRepository,
                account = appContainer.accountRepository
            )
        }

        composable(
            route = RoutePath.PLAYBACK_PLACEHOLDER,
            arguments = listOf(
                navArgument("mediaId") { type = NavType.StringType },
                navArgument("fileId") { type = NavType.IntType },
                navArgument("title") { type = NavType.StringType; nullable = true },
                navArgument("channel") { type = NavType.StringType; nullable = true },
                navArgument("duration") { type = NavType.IntType },
                navArgument("fileName") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = ""
                },
                navArgument("thumbnail") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            val playerViewModel: PlayerScreenViewModel = viewModel(
                factory = PlayerScreenViewModelFactory(
                    appContainer.playbackController,
                    appContainer.mediaDetailsCache,
                    appContainer.tdlibPlaybackGateway.networkReady,
                    castManager = appContainer.castManager,
                    streamServer = appContainer.localStreamServer,
                    progressStore = appContainer.playbackProgressStore,
                    upNextQueue = appContainer.upNextQueue,
                    partsLookup = appContainer.partsLookup,
                    mobileDataGate = appContainer.mobileDataGate
                )
            )
            val playerAnimations by appContainer.settingsRepository.animationsEnabled.collectAsStateWithLifecycle(initialValue = true)
            val playerNativeBlur by appContainer.settingsRepository.nativeBlurGlow.collectAsStateWithLifecycle(initialValue = true)
            PlaybackScreen(
                animationsEnabled = playerAnimations,
                nativeBlurGlow = playerNativeBlur,
                mediaId = Uri.decode(backStackEntry.arguments?.getString("mediaId").orEmpty()),
                fileId = backStackEntry.arguments?.getInt("fileId") ?: 0,
                title = Uri.decode(backStackEntry.arguments?.getString("title").orEmpty()),
                channelName = Uri.decode(backStackEntry.arguments?.getString("channel").orEmpty()),
                durationSeconds = backStackEntry.arguments?.getInt("duration") ?: 0,
                fileName = Uri.decode(backStackEntry.arguments?.getString("fileName").orEmpty()),
                thumbnailPath = Uri.decode(backStackEntry.arguments?.getString("thumbnail").orEmpty()),
                viewModel = playerViewModel,
                onBack = { navController.popBackStack() },
                onPlayNext = { next ->
                    // Sem isto o episódio aberto pelo próximo automático não entrava no histórico.
                    playNextScope.launch {
                        runCatching {
                            appContainer.playbackProgressStore.recordOpened(
                                com.ntv2.app.core.player.progress.WatchedMediaMeta(
                                    mediaId = next.mediaId,
                                    channelId = next.mediaId.substringBeforeLast('_').toLongOrNull() ?: 0L,
                                    channelTitle = next.channelName,
                                    title = next.title,
                                    posterPath = next.thumbnailPath,
                                    thumbnailPath = null,
                                    durationSeconds = next.durationSeconds,
                                    genres = appContainer.mediaDetailsCache.get(next.mediaId)?.genres
                                )
                            )
                        }
                    }
                    // Substitui o player atual pelo do próximo episódio (não empilha players).
                    navController.navigate(
                        RoutePath.playbackPlaceholder(
                            mediaId = Uri.encode(next.mediaId),
                            fileId = next.fileId,
                            title = Uri.encode(next.title),
                            channel = Uri.encode(next.channelName),
                            duration = next.durationSeconds,
                            fileName = Uri.encode(next.fileName ?: ""),
                            thumbnail = Uri.encode(next.thumbnailPath ?: "")
                        )
                    ) { popUpTo(RoutePath.PLAYBACK_PLACEHOLDER) { inclusive = true } }
                }
            )
        }
    }

   }

    val canShowUpdatePrompt = !showSplash && !showOnboarding && tour.current == null &&
        currentRoute != RoutePath.LOGIN &&
        currentRoute != RoutePath.PLAYBACK_PLACEHOLDER &&
        (updateState.mandatory || dismissedUpdatePromptVersion != updateState.update?.versionCode)
    // Aparelho bloqueado pelo administrador (403 BLOCKED): avisa uma vez por execução. Os detalhes e o
    // identificador para suporte ficam em Configurações > Minha conta.
    val accountBlocked = appContainer.accountRepository?.blocked?.collectAsStateWithLifecycle()?.value == true
    var blockedNoticeSeen by rememberSaveable { mutableStateOf(false) }
    val showBlockedNotice = accountBlocked && !blockedNoticeSeen && !showSplash && !showOnboarding && tour.current == null
    // Índice recusado (403 CATALOG_LOCKED): só membro do NBRlib o baixa (ou o vínculo com o Telegram não
    // completou). Os outros canais funcionam sem ele, então só avisa quem pediu para atualizar, uma vez
    // por execução, e depois da tentativa de vínculo: antes disso a recusa é esperada.
    val catalogLocked = appContainer.accountRepository?.catalogLocked?.collectAsStateWithLifecycle()?.value == true
    val linkChecked = appContainer.telegramLinkRepository?.checked?.collectAsStateWithLifecycle()?.value == true
    val libraryIndexStatus by appContainer.searchIndexRepository.status.collectAsStateWithLifecycle()
    var catalogNoticeSeen by rememberSaveable { mutableStateOf(false) }
    val showCatalogNotice = catalogLocked && linkChecked && libraryIndexStatus.userRefreshes > 0 && !accountBlocked &&
        !catalogNoticeSeen && !showSplash && !showOnboarding && tour.current == null &&
        currentRoute != RoutePath.PLAYBACK_PLACEHOLDER
    // Diálogo global aberto: os perfis soltam a trava de foco para o diálogo poder pegá-lo.
    val globalDialogOpen = showExitDialog || showBlockedNotice || showCatalogNotice ||
        (canShowUpdatePrompt && com.ntv2.app.feature.update.presentation.updateDialogVisible(updateState))
    // A pilha também dentro dos perfis: telas internas (ex.: o teclado do PIN) registram o próprio item inicial.
    androidx.compose.runtime.CompositionLocalProvider(
        com.ntv2.app.core.ui.LocalInitialFocusStack provides initialFocusStack,
        com.ntv2.app.core.ui.tour.LocalTour provides tour
    ) {
    com.ntv2.app.feature.profiles.presentation.ProfilesHost(
        store = profileStore,
        screen = profileScreen,
        modifier = Modifier
            .initialKeyFocus(profileFocus, initialFocusStack)
            .focusRequester(profileFocus)
            .onFocusChanged { profileHasFocus = it.hasFocus },
        onExitRequest = { showExitDialog = true },
        trapFocus = !globalDialogOpen,
        hasUnreadNotifications = notificationsState.unread,
        onOpenNotifications = if (notificationsRepo == null) null else {
            { profileScreen = null; showNotifications = true }
        },
        onOpenRequests = if (requestsRepo == null) null else {
            { profileScreen = null; requestsQuery = null; showRequests = true }
        },
        onNavigate = { next ->
            profileScreen = next
            if (next == null) focusRestoreSignal++
        }
    )
    }
    if (showRequests && requestsRepo != null) {
        com.ntv2.app.feature.requests.presentation.RequestsOverlay(
            repo = requestsRepo,
            initialQuery = requestsQuery,
            onClose = { showRequests = false; focusRestoreSignal++ }
        )
    }
    if (showNotifications && notificationsRepo != null) {
        com.ntv2.app.feature.profiles.presentation.NotificationsOverlay(
            items = notificationsState.items,
            // Atualiza ao abrir (pode ter chegado algo) e marca tudo como lido: a bolinha apaga.
            onOpened = { runCatching { notificationsRepo.refresh() }; runCatching { notificationsRepo.markAllRead() } },
            onClose = { showNotifications = false; focusRestoreSignal++ },
            // Fecha os Avisos (o foco volta à grade) e a Biblioteca abre o título por cima, com o foco nele.
            onOpenTitle = { ntvId ->
                showNotifications = false
                focusRestoreSignal++
                pendingOpenNtvId.value = ntvId
                if (currentRoute != RoutePath.MEDIA_LIBRARY) {
                    navController.navigate(RoutePath.MEDIA_LIBRARY) {
                        popUpTo(RoutePath.MEDIA_LIBRARY) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            }
        )
    }

    if (showBlockedNotice) {
        com.ntv2.app.core.ui.ConfirmDialog(
            title = "Aparelho bloqueado",
            message = "O administrador bloqueou este aparelho: busca, sincronização e denúncias estão pausadas. " +
                "Veja o identificador para suporte em Configurações > Minha conta.",
            icon = com.ntv2.app.core.ui.icons.NbrIcons.TriangleAlert,
            // Aviso informativo: um botão só ("Fechar" fazia a mesma coisa) e sem estilo destrutivo.
            confirmLabel = "Entendi",
            confirmIcon = com.ntv2.app.core.ui.icons.NbrIcons.ShieldCheck,
            cancelLabel = null,
            cancelIcon = null,
            onConfirm = { blockedNoticeSeen = true },
            onDismiss = { blockedNoticeSeen = true }
        )
    }

    if (showCatalogNotice) {
        com.ntv2.app.core.ui.ConfirmDialog(
            title = "Índice só para o canal NBRlib",
            message = "Os seus outros canais funcionam normalmente sem ele. O índice organiza os filmes e séries do NBRlib: " +
                "para baixá-lo, entre nesse canal com o Telegram deste aparelho e abra o app de novo.",
            icon = com.ntv2.app.core.ui.icons.NbrIcons.TriangleAlert,
            confirmLabel = "Entendi",
            confirmIcon = com.ntv2.app.core.ui.icons.NbrIcons.ShieldCheck,
            cancelLabel = null,
            cancelIcon = null,
            onConfirm = { catalogNoticeSeen = true },
            onDismiss = { catalogNoticeSeen = true }
        )
    }

    val connectionNotice by remember(appContainer) {
        com.ntv2.app.core.network.connectionNotices(
            appContainer.networkMonitor.state, appContainer.tdlibPlaybackGateway.networkReady
        )
    }.collectAsStateWithLifecycle(initialValue = null)
    com.ntv2.app.core.ui.ConnectionBanner(connectionNotice, Modifier.align(Alignment.TopCenter))

    if (showOnboarding) {
        // Fechar pelo Voltar também devolve o foco à tela de baixo (senão caía no menu lateral).
        BackHandler(enabled = replayOnboarding) { showOnboarding = false; replayOnboarding = false; focusRestoreSignal++ }
        com.ntv2.app.feature.onboarding.presentation.OnboardingScreen(
            onFinished = {
                showOnboarding = false
                if (!replayOnboarding) {
                    rootScope.launch { appContainer.userPreferencesDataStore.setOnboardingCompleted(true) }
                }
                replayOnboarding = false
                focusRestoreSignal++
            }
        )
    }

    // Depois do que cobre a tela: o tour não começa por cima de outro aviso ou tela.
    val tourBlocked = showSplash || showOnboarding || globalDialogOpen || loggingOut || showNotifications || showRequests ||
        profileScreen != null || !profilePickedThisRun || !libraryReady || currentRoute != RoutePath.MEDIA_LIBRARY
    // O infantil não recebe o tour nem as dicas sozinho (são para quem administra o app).
    val tourAllowed = !tourBlocked && tour.current == null && !tour.closing && profileActions.current?.kids == false
    val nextTour: String? = toursSeen?.let { seen ->
        when {
            !tourAllowed -> null
            "$activeProfileId:$MAIN_TOUR" !in seen -> MAIN_TOUR
            else -> tour.tips.sorted().firstOrNull { "$activeProfileId:${it.name}" !in seen }?.name
        }
    }
    LaunchedEffect(nextTour, activeProfileId) {
        val name = nextTour ?: return@LaunchedEffect
        // Espera a tela assentar: se algo mudar nesse meio tempo, este efeito é cancelado.
        kotlinx.coroutines.delay(700)
        if (name == MAIN_TOUR) startMainTour()
        else tour.start("$activeProfileId:$name", com.ntv2.app.core.ui.tour.tipSteps(com.ntv2.app.core.ui.tour.TourTip.valueOf(name), isTvDevice, tapPlays = tourAdaptive.useTvLayout))
    }
    com.ntv2.app.core.ui.tour.TourOverlay(tour, keyNavigation = isTvDevice, animations = globalAnimations)

    // Intro de marca por cima de tudo, enquanto o app carrega por trás.
    if (showSplash) {
        SplashScreen(ready = splashReady, onFinished = { showSplash = false })
    }

    if (showExitDialog) {
        // Fechar não perde nada (a sessão continua): confirmação comum, sem o vermelho de ação destrutiva.
        ConfirmDialog(
            title = "Fechar o NBR Play?",
            message = null,
            icon = NbrIcons.LogOut,
            confirmLabel = "Fechar app",
            confirmIcon = NbrIcons.LogOut,
            cancelLabel = "Cancelar",
            cancelIcon = NbrIcons.X,
            onConfirm = { (context as? Activity)?.finish() },
            onDismiss = { showExitDialog = false; focusRestoreSignal++ }
        )
    }

    // Fluxo de atualização inteiro num modal só (oferta, download com progresso, instalação, erro).
    com.ntv2.app.feature.update.presentation.UpdateFlowDialog(
        state = updateState,
        visible = canShowUpdatePrompt,
        onDownload = {
            dismissedUpdatePromptVersion = null
            updateViewModel.startDownload()
        },
        // Ao fechar o modal o foco volta à tela (na TV o 1º clique não se perde).
        onLater = {
            dismissedUpdatePromptVersion = updateState.update?.versionCode
            updateViewModel.ignoreCurrentVersion()
            focusRestoreSignal++
        },
        onCancelDownload = updateViewModel::cancelDownload,
        onInstall = updateViewModel::install,
        onInstallLater = { dismissedUpdatePromptVersion = updateState.update?.versionCode; focusRestoreSignal++ },
        onRetry = updateViewModel::retry,
        onCloseError = { updateViewModel.clearTransientMessage(); focusRestoreSignal++ }
    )

    // Overlay de saída: cobre tudo com feedback enquanto o logout é processado.
    if (loggingOut) {
        LogoutOverlay()
    }
  }
}

/** Espera máxima do splash pelo carregamento (conta desde a abertura, intro incluída). */
private const val SPLASH_MAX_WAIT_MS = 8_000L

private const val MAIN_TOUR = "tour"

@Composable
private fun LogoutOverlay() {
    // Segura o foco e engole todas as teclas: nada da tela de trás pode ser acionado no logout.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF20E0E0E))
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { true },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            androidx.compose.material3.CircularProgressIndicator(
                color = com.ntv2.app.core.ui.BrandColors.Accent,
                modifier = Modifier.size(52.dp)
            )
            androidx.compose.material3.Text(
                text = "Saindo da conta…",
                color = Color.White,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium
            )
            androidx.compose.material3.Text(
                text = "Encerrando a sessão do Telegram com segurança",
                color = com.ntv2.app.core.ui.BrandColors.TextSecondary,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall
            )
        }
    }
}
