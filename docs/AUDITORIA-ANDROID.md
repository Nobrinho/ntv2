# Auditoria Android — ntv2

Data: 05/12/2026. Auditoria somente leitura: nenhum código foi alterado, nenhum build de release foi rodado e nada foi instalado no aparelho.

**Limitações:**
- O Context7 não estava disponível: o servidor pede autorização por `/mcp`. Por isso, o que este relatório diz sobre APIs de bibliotecas foi conferido no código local (os jars no cache do Gradle e o mapping do build `benchmark`), e não na documentação oficial. Os itens que dependem de comportamento interno de biblioteca estão marcados como **(confirmar no trace)**.
- Versões envolvidas, todas de `gradle/libs.versions.toml`: Compose BOM 2026.09.00 (foundation 1.12.x), Media3 1.11.1, Coil 2.7.0, Room 2.8.5 e AGP 9.5.3.
- Nada aqui exige subir Compose, Navigation, DataStore, Cast ou MediaRouter.

**Auditoria anterior:** a versão de mais cedo deste arquivo, com a lista do que já foi corrigido, está no commit `a8f6314` (`git show a8f6314:docs/AUDITORIA-ANDROID.md`). Os achados abaixo são novos ou ainda estão abertos no código atual.

**Status (05/12/2026, mesmo dia):** corrigidos J1–J4, A1, A2, C1, C3, C4, C5 (deslize desligado de vez; a API ficou para não mexer nas telas), C6 e R2. Ficaram abertos: R1 (mantido por decisão anterior), C2 (baixo) e as lacunas de teste T1–T7. Testado no Fire TV (bench com R8): login, abas, detalhes de série, player e painel de rede. O caminho de crescimento do buffer do FFmpeg (J1) não foi exercitado no aparelho: faltou um arquivo com DTS/TrueHD.

Esforço: **P** = até 1 h · **M** = algumas horas · **G** = 1 dia ou mais.

---

## 1. ANR (anr-audit-and-fix)

Veredito: **há risco de ANR, no máximo alto**, no carregamento do TDLib durante a abertura do app.

### Alto

**A1. `libtdjni.so` (15–22 MB) é carregada na thread principal no início do app.**
- **Onde:**
  - `feature/auth/presentation/viewmodel/LoginViewModel.kt:118-125`
  - `core/telegram/tdlib/RealTdlibGateway.kt:82-100`, `:1110-1128`
- **Cadeia de chamadas verificada:**
  1. O `LoginViewModel.initialize()` usa `viewModelScope.launch`, que roda na thread principal (Main).
  2. `TelegramAuthRepository.initialize`
  3. `TdlibTelegramAuthDataSource.initialize` (linha 67)
  4. `RealTdlibGateway.initialize`
  5. `ensureConfigured`
  6. `ensureClient`
  7. `isNativeTdlibAvailable()`, que faz `System.loadLibrary("tdjni")`, além de reflexão em `TdApi`.
- **Por que bloqueia:** nenhum trecho dessa cadeia troca de dispatcher. A biblioteca nativa é carregada (`dlopen` e relocação de 22 MB) na thread principal. O `Client.create` também roda ali.
- **Quando aparece:** a tela de Login é sempre montada por trás do splash, mesmo para quem já está logado (`AppNavHost.kt:121`). Na abertura a frio do Fire TV (AFTKM), o splash trava e engasga enquanto a `.so` carrega. Num aparelho lento, com o armazenamento ocupado, um toque de tecla nesse intervalo pode virar ANR.
- **Agravante:** `isNativeTdlibAvailable` usa `synchronized(this)`. Se uma corrotina de IO já estiver carregando a biblioteca, a thread principal fica esperando no lock.
- **Correção:** envolver o corpo de `ensureClient()` (ou só `isNativeTdlibAvailable()` mais `Client.create`) em `withContext(Dispatchers.IO)`. Outra opção é carregar a `.so` num `Dispatchers.IO` disparado no `Ntv2Application.startBackend()`, antes de o Login pedir.
- **Esforço:** P.

### Baixo

**A2. Perfis lidos do `SharedPreferences` na thread principal, durante a composição.**
- **Onde:** `core/navigation/AppNavHost.kt:208` (`remember { appContainer.profileStore }`) e `core/profiles/ProfileStore.kt:86-97`.
- **Problema:** na primeira composição, o construtor lê `nbr_profiles` do disco: `loadTombstones`, `loadProfiles` e `getString`.
- **Quando aparece:** o arquivo é pequeno, então custa alguns ms. Vira um problema se crescer, ou se o disco estiver lento logo após o boot.
- **Correção:** pré-carregar `appContainer.profileStore` no `startBackend()` (IO), como já é feito com outros componentes.
- **Esforço:** P.

### Candidatos descartados (verificados)

| Candidato | Motivo do descarte |
|---|---|
| `GrowingFileDataSource.kt:258,305,446` e `MultiPartDataSource.kt:114` (`runBlocking`) | Rodam na thread de carregamento do ExoPlayer ou no worker do `LocalStreamServer`, não na principal. |
| `TdlibDatabaseKey.kt:63-86` (`commit()` e Keystore) | Chamados por `openDatabase()`, dentro de `scope.launch` com `Dispatchers.IO` (`RealTdlibGateway.kt:1209`). |
| `SupabaseClient.kt:54` e `SearchIndexRepository.kt:311` (`execute()`) | Chamadores em IO (o `ioDispatcher` do ViewModel). |
| `Ntv2Application.onCreate` | O trabalho pesado já roda em `Dispatchers.IO` (`startBackend`). |
| `InstallResultReceiver` | `onReceive` só faz `startActivity` e log, sem I/O. |
| Room | Todos os DAOs são `suspend` ou `Flow`. |
| `MediaLibraryViewModel` | As chamadas ao `progressStore` usam `withContext(ioDispatcher)`. |
| `DefaultPlaybackCoordinator.release()` (`ExoPlayer.release()`) | Thread não estabelecida: não há chamador do `release()` em produção (só `releasePrevious`/`releaseIfOwner`). |
| Locks em `ProfileStore`, `TelemetryLogger` e `CoverLoading` | Trechos curtos e só em memória. |

---

## 2. Compose (jetpack-compose-performance)

Pré-requisitos ok:
- O build `benchmark` usa R8, como o release.
- O baseline profile existe, mas tem 41 linhas escritas à mão (outubro) e não cobre a home atual (ver T5).

### Médio

**C1. A tela inteira do player recompõe 2 vezes por segundo durante o filme, mesmo com os controles escondidos.**
- **Onde:**
  - `feature/playback/presentation/PlaybackScreen.kt:117`: a tela coleta o `uiState` inteiro.
  - `core/player/session/DefaultPlaybackCoordinator.kt:709-718`: emite `downloadedBytes`/`progressBytes` a cada `FILE_STATE_SAMPLE_MS`, por `sample`.
- **Problema:** cada amostra do download cria um `PlaybackSnapshot` novo. A tela lê o estado inteiro com `by`, então o `PlaybackScreen` recompõe por completo a cada amostra.
- **Quando aparece:** no Fire TV, durante a reprodução em 4K com o decoder já no limite, a thread de UI faz trabalho de composição contínuo e disputa CPU com o renderizador.
- **Correção:** separar os bytes de download num `StateFlow` próprio, coletado só pelo painel de rede (`NetworkStatusOverlay`), e lido em lambda, como `positionMs` já é. O resto da tela lê um `derivedStateOf` sem esses campos, o mesmo padrão de `withoutSearchTyping()` da Biblioteca.
- **Esforço:** M.

**C3. Cada capa vinda do cache de memória faz o card compor 2 vezes.** (confirmar no trace)
- **Onde:** `core/ui/CardLoading.kt:255-290`.
- **Problema:** `loaded` e `fromMemory` são lidos na composição (`animationSpec`, `if (showLoading && !fadeDone ...)`) e escritos pelo callback `onState` do `AsyncImage`, depois do pass. No Coil 2.7, um acerto no cache de memória entrega `Success` logo após a composição, o que agenda uma segunda composição de cada card que entra na tela.
- **Quando aparece:** na rolagem por D-pad da grade (3.310 títulos), cada nova linha de 6 cards compõe duas vezes.
- **Correção:**
  - Usar `rememberAsyncImagePainter` e ler `painter.state` só no desenho (`graphicsLayer`/`drawBehind`).
  - Ou consultar o cache antes de compor: `imageLoader.memoryCache?.get(key) != null` dentro de `remember(cover)`, para decidir `fromMemory` sem esperar o callback.
- **Esforço:** M.

### Baixo

**C2. Com os controles visíveis, a posição é passada como valor ao overlay.**
- **Onde:** `PlaybackScreen.kt:360-372` (ticker de 500 ms) e `:618` (`positionMs = displayPositionMs()`).
- **Problema:** a leitura acontece dentro da lambda `controlsOverlay`, que tem escopo próprio. Por isso, só o `StreamingControlsOverlay` recompõe a cada 500 ms com os controles abertos; os filhos estáveis são pulados. O custo é pequeno.
- **Correção:** passar `positionMs: () -> Long` para `StreamingControlsOverlay` e para a barra, como já é feito em `NetworkStatusOverlay` (`:719`).
- **Esforço:** P.

**C4. Listas lazy sem `contentType`.**
- **Onde:** `MyStuffOverlay.kt:151`, `:189`; `SeriesDetailsOverlay.kt:315`, `:404`.
- **Problema:** sem `contentType`, os slots não são reaproveitados entre tipos de item.
- **Quando aparece:** listas de episódios de séries longas.
- **Correção:** adicionar `contentType = { "episode" }` e similares.
- **Esforço:** P.

**C5. Código morto do anel deslizante.**
- **Onde:** `core/ui/FocusGlide.kt:57` (`DISABLE_GLIDE = true`) e `:184-230`.
- **Problema:** o anel deslizante está desligado e o comentário já pede para apagar. Ainda há `onGloballyPositioned` pronto para voltar.
- **Correção:** remover o deslize e manter só o anel por card. Também reduz a superfície de `onGloballyPositioned`.
- **Esforço:** P.

**C6. `moveInLane` lê o estado errado na grade de linhas fixas.**
- **Onde:** `MediaGrid.kt:278-304`.
- **Problema:** a função lê `state` (o estado da grade em mosaico) mesmo quando a grade é a de linhas fixas (`uniform`). Ali, `visibleItemsInfo` vem vazio e a função devolve `false` sem fazer nada. Funciona por acaso, pela busca de foco padrão.
- **Correção:** retornar cedo quando `uniform`, ou usar `gridState.fixed`.
- **Esforço:** P.

### Descartados

| Candidato | Motivo do descarte |
|---|---|
| Biblioteca recompor a cada card focado | `VideoFocused` só é enviado no clique; o foco atualiza arrays que não são estado. |
| `BoxWithConstraints` em `MediaGrid.kt:255`, `MediaLibraryScreen.kt:525` e `HomeHero.kt:371` | Envolvem a grade ou tela inteira, não cada item da lista. |
| `coverAlpha` | Lido dentro de `graphicsLayer`, ou seja, já só no desenho. |
| `LazyRow`/`LazyGrid` da home e da busca | Todos têm `key` e `contentType`. |

---

## 3. JNI (android-jni-security)

### Alto

**J1. `ffmpeg_jni.cc` sobrescreve o áudio já decodificado quando o buffer de saída cresce.**
- **Onde:** `ffmpeg-decoder/src/main/jni/ffmpeg_jni.cc:170-179` (callback) e `:346-353`, `:373` (uso).
- **Problema:**
  1. Dentro do laço de quadros, `outputBuffer` avança `bufferOutSize` a cada quadro (`:373`).
  2. Quando falta espaço, `growBuffer(outputSize)` devolve o **início** do buffer novo (`GetDirectBufferAddress(newOutputData)`, `:178`).
  3. O Java (`SimpleDecoderOutputBuffer.grow`) copia os bytes antigos, mas o próximo `swr_convert` escreve a partir do byte 0, por cima dos quadros anteriores.
  4. Mesmo assim, `outSize` continua somando, então o fim do buffer fica com lixo do buffer novo (zeros ou dados antigos).
- **Quando aparece:** um pacote com vários quadros que passa do tamanho inicial do buffer, comum em TrueHD/Atmos e DTS-HD de remux 4K. O resultado são estalos, ruído ou silêncio no software decoder que o Fire TV usa para AC3/EAC3/DTS/TrueHD.
- **Correção:** devolver `GetDirectBufferAddress(newOutputData) + outSize`, passando `outSize` ao callback. Também tratar `newOutputData == nullptr` antes de `GetDirectBufferAddress`, e checar `GetDirectBufferCapacity(newOutputData) >= requiredSize`.
- **Esforço:** P, mais o teste T1.

### Baixo

**J2. Faltam checagens de exceção e de `NULL` no `ffmpeg_jni.cc`.**
- **Onde:** `ffmpeg_jni.cc:236-238` (`GetStringUTFChars` sem checar `NULL`) e `:251-263` (`GetByteArrayRegion` sem `ExceptionCheck`).
- **Problema:** se faltar memória, `avcodec_find_decoder_by_name(NULL)` falha, e o `extradata` pode seguir parcialmente copiado.
- **Correção:** checar `NULL` e `ExceptionCheck()`, liberando o contexto antes de sair.
- **Esforço:** P.

**J3. A exceção do `growOutputBuffer` fica pendente sem ser limpa.**
- **Onde:** `ffmpeg_jni.cc:173-176`.
- **Problema:** depois de `ExceptionDescribe()`, a função devolve `nullptr` com a exceção ainda pendente, e o código segue chamando `av_frame_free`. Não chama a JNI, então é seguro hoje, mas qualquer chamada JNI adicionada nesse caminho viola a regra.
- **Correção:** documentar com um comentário; se alguma chamada JNI for adicionada ali, limpar a exceção antes.
- **Esforço:** P.

**J4. Sem endurecimento no build nativo.**
- **Onde:** `ffmpeg-decoder/src/main/jni/CMakeLists.txt` e `app/src/main/cpp/CMakeLists.txt`.
- **Problema:** não usam `-fvisibility=hidden` nem `-Wl,--exclude-libs,ALL`, então exportam os símbolos internos das libs estáticas do FFmpeg.
- **Correção:** adicionar os dois flags. O `JNI_OnLoad` já usa `RegisterNatives`, então nada depende de símbolo exportado além dele.
- **Esforço:** P.

### Verificado e ok

- **libntv2io:**
  - `NativeFileIo.punch` abre o arquivo no Kotlin (`ParcelFileDescriptor.open`) e passa só o `fd` ao nativo, sem TOCTOU.
  - O nativo valida `fd`, `offset` e `length`, e usa `fallocate64` (offsets acima de 2 GB no ARMv7).
  - O `external` é `private` e tem wrapper.
  - O `fd` pertence ao `ParcelFileDescriptor` e não é fechado no C.
- **ffmpeg (entrada):**
  - `GetDirectBufferAddress` com checagem de `NULL`.
  - Capacidade validada.
  - `JNI_OnLoad` cacheia só `jmethodID`, nenhum `jobject`.
  - Sem `JNIEnv` compartilhado entre threads.

---

## 4. R8 (r8-analyzer)

> **Sem pontuação (score) de impacto.** O analisador precisa rodar o R8 em release (`analyzeReleaseR8Config`), que foi proibido nesta auditoria. A análise foi feita lendo `app/proguard-rules.pro` e o mapping do build `benchmark` (mesma configuração de release), em `app/build/outputs/mapping/benchmark/mapping.txt`.
>
> Configuração:
> - AGP 9.5.3, então o Path A (`:app:analyzeReleaseR8Config`) está disponível quando você liberar um build de release.
> - Sem `android.enableR8.fullMode=false` no `gradle.properties` (ok).

### Baixo (já decidido na auditoria anterior)

**R1. A regra do TDLib é a mais ampla do projeto.** A auditoria anterior (commit `a8f6314`) já revisou esta regra e decidiu mantê-la, porque as classes do `TdApi` são quase só campos e construtores. O item fica aqui apenas para medir com o analisador quando um build de release for liberado.
- **Onde:** `app/proguard-rules.pro:5` (`-keep class org.drinkless.tdlib.** { *; }`).
- **Problema:** mantém **3.284 classes** inteiras (o mapping tem 3.284 entradas `org.drinkless.tdlib`), sem encolher nem otimizar métodos. É provavelmente a maior parte do DEX que o R8 não consegue reduzir. O JNI do TDLib precisa dos nomes de classes, campos e construtores, mas não dos métodos Java de `TdApi`.
- **Correção:** estreitar para `-keep class org.drinkless.tdlib.** { <fields>; <init>(...); native <methods>; }`. Validar no release (login, canais, reprodução) e medir com `analyzeReleaseR8Config`.
- **Esforço:** M, porque exige teste de ponta a ponta.

### Baixo

**R2. O decoder FFmpeg depende de uma regra implícita.**
- **Onde:** `proguard-rules.pro:10-13`.
- **Problema:** o `JNI_OnLoad` usa a assinatura `(Landroidx/media3/decoder/SimpleDecoderOutputBuffer;I)...` em `GetMethodID` e `RegisterNatives` (`ffmpeg_jni.cc:415-440`). Se `SimpleDecoderOutputBuffer` fosse renomeado, o `JNI_OnLoad` falharia e o áudio por software sumiria no release.
- **Por que não quebra hoje:** o mapping mostra a classe com o nome preservado, pela regra padrão `-keepclasseswithmembernames,includedescriptorclasses ... native <methods>`. O artefato `media3-decoder` 1.11.1 não traz `proguard.txt`.
- **Correção:** tornar explícito com `-keepnames class androidx.media3.decoder.SimpleDecoderOutputBuffer`, ou adicionar `includedescriptorclasses` à regra do decoder.
- **Esforço:** P.

### Verificado e ok

- `FfmpegAudioRenderer`: o construtor por reflexão também é coberto pela regra de consumidor do `media3-exoplayer`.
- `NativeFileIo`: os `native <methods>` estão mantidos.
- `CastOptionsProvider`: o construtor está mantido; o nome está no manifest.
- Reflexão no app: só `TdApi.GIT_COMMIT_HASH`, coberta pela R1.

---

## 5. Testes (testing-setup, só análise)

**Situação atual:**
- **Unitários:** 84 arquivos JVM com JUnit4 e `kotlinx-coroutines-test`, usando fakes e DAOs em memória.
  - Boa cobertura em multipart, políticas de player, sync, backend, índice e lógica pura da home.
  - O CI roda `testDebugUnitTest` e `lintDebug` (`test.yml`); o release roda `testDebugUnitTest` + `assembleRelease` (no AGP 9 não existe `testReleaseUnitTest`: só o build type testado tem teste unitário).
- **Instrumentados:** `AppDatabaseMigrationTest`, com v1→6 e banco novo. O CI roda em emulador (`migration.yml`).
- **Ausentes:** Robolectric, testes de UI em Compose, screenshot, testes com mocks, JaCoCo, e qualquer teste no `:ffmpeg-decoder`.

**Lacunas, por prioridade:**

| # | Prioridade | Lacuna | Proposta |
|---|---|---|---|
| T1 | Alta | `:ffmpeg-decoder` sem teste: o bug J1 passou despercebido. | Teste instrumentado que decodifica um pacote TrueHD/EAC3 pequeno com buffer inicial menor que a saída e compara com PCM de referência. |
| T2 | Alta | `GrowingFileDataSource` e `MultiPartDataSource` (núcleo do streaming) sem teste unitário. | Testes JVM com um `partialFileAccessor` falso: leitura que espera cobertura, timeout de trava, `Range` no meio do arquivo e troca de parte. |
| T3 | Média | Foco D-pad da Biblioteca sem teste de UI. As regressões corrigidas hoje (volta ao destaque, rolagem, troca de aba) só têm testes da lógica pura (`detailsCloseTarget`, `stableHero`). | Exige adicionar `compose-ui-test` e Robolectric: testes de comportamento com `onNodeWithTag` e teclas do D-pad. |
| T4 | Média | `TdlibDatabaseKeyStore` (Keystore e chave do banco) sem teste em aparelho. Só o plano de tentativas (`TdlibKeyPlanTest`) é testado. | Teste instrumentado: criar, ler, promover e limpar, mais a chave do Keystore ausente. |
| T5 | Média | Sem módulo de macrobenchmark nem baseline profile gerado. | Módulo `:baselineprofile` com as jornadas: abertura a frio → Biblioteca, rolagem D-pad, troca de aba e abertura do player. |
| T6 | Baixa | `LocalStreamServer`: só `parseRange` tem teste. | Teste JVM do HTTP: token errado → 404, `Range` → 206 e `HEAD`. |
| T7 | Baixa | Sem cobertura medida. | Exige adicionar o plugin JaCoCo, só para os módulos com testes. |

---

## 6. Traces Perfetto a gravar no Fire TV (android-profiler — não executado)

| Trace | Configuração | Confirma |
|---|---|---|
| P1. Abertura a frio | `sched`, `freq`, `binder_driver`, atrace `am wm view dalvik`, app `com.ntv2.app.bench`; `am start -W` com o app parado | **A1:** tempo de `dlopen`/`System.loadLibrary` na thread principal, e jank do splash. |
| P2. Player 4K com controles escondidos, 60 s | atrace `view gfx`, app tracing, frame timeline, sem input | **C1:** recomposição a cada ~500 ms (`Recomposer:recompose` na thread principal) enquanto o vídeo toca. |
| P3. Player com controles visíveis, 30 s | igual ao P2 | **C2:** quanto custa recompor o overlay no ticker. |
| P4. Rolagem D-pad na grade (30 setas) | frame timeline, `RenderThread`, app tracing com `androidx.compose.runtime:runtime-tracing` no build bench | **C3:** número de composições por card novo; atribuição dos quadros lentos que sobraram (p99 de 30 ms). |
| P5. Remux TrueHD/DTS-HD tocando, 60 s | `sched` mais logcat `NtvPlayer`/ffmpeg | **J1:** relaciona os estalos com o caminho de crescimento do buffer de saída. |

---

## Top 5 geral

| # | Achado | Severidade | Esforço |
|---|---|---|---|
| 1 | **J1:** áudio sobrescrito quando o buffer de saída do FFmpeg cresce (TrueHD/DTS no Fire TV) | Alto | P |
| 2 | **A1:** `libtdjni.so` (22 MB) carregada na thread principal na abertura | Alto | P |
| 3 | **C1:** a tela do player recompõe 2x/s durante todo o filme | Médio | M |
| 4 | **T1 + T2:** sem testes do decoder FFmpeg nem das fontes de streaming | Alto (teste) | M |
| 5 | **C3:** composição dupla de cada card cuja capa vem do cache (rolagem D-pad) | Médio (confirmar no trace) | M |
