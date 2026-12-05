# Auditoria Android — ntv2 (05/12/2026)

Somente leitura: nenhum código alterado, sem build de release, sem aparelho.

**Limitação:** o Context7 pede autorização (`/mcp`) e não estava disponível. As afirmações sobre API
de biblioteca abaixo estão marcadas **[não conferido no Context7]** e devem ser confirmadas na versão
do `gradle/libs.versions.toml` antes de corrigir. Nenhuma correção proposta exige subir Compose,
Navigation, DataStore, Cast ou MediaRouter.

Esforço: P = horas, M = 1–2 dias, G = mais que isso.

## Situação das correções (05/12/2026)

- **Corrigidos:** A1 (`onCreate` → IO), C2 (posição como função/lambda), C3 (`contentType`), J1, J2, J3
  (`ffmpeg_jni.cc`), R2 e R3 (regras mais estreitas), e o teste de migração no CI
  (`.github/workflows/migration.yml`, roda quando o banco muda).
- **Revistos e descartados ao corrigir:**
  - **A2:** o `DEFAULT_RELEASE_TIMEOUT_MS` do Media3 1.11.1 já é 500 ms (conferido no jar). O
    `release()` já tem limite; não é risco de ANR.
  - **C1:** o callback só faz trabalho de verdade no item focado. Trocar por `onPlaced` faria o anel
    parar de acompanhar o card quando a lista vertical rola. Rebaixado para baixo; só mexer se o
    trace T1 mostrar custo.
  - **R1:** as classes do `TdApi` são quase só campos, construtores e `getConstructor()`, que o JNI
    usa. Estreitar a regra não reduz o dex de forma relevante; mantida.
  - **A3:** ganho desprezível; tornar assíncrono exigiria reordenar leituras do player na main.
- **Lacunas de teste 2–6:** não implementadas (só a 1, o CI de migração).

---

## 1. ANR (`/anr-audit-and-fix`)

### Médio

**A1. `Application.onCreate` monta a árvore de dependências na main thread**
- `app/src/main/java/com/ntv2/app/Ntv2Application.kt:20-26`
- `storageJanitor.start()` (linha 22) força o `lazy` de `StorageJanitor` → `RealTdlibGateway`
  (`di/AppContainer.kt:152,189`), que no `init` registra o callback de rede
  (`RealTdlibGateway.kt:145-175`). `personalizationSync?.requestNow()` (linha 26) força `syncRunner`
  (`AppContainer.kt:460-478`) → `appDatabase`, `profileStore` (primeira leitura do
  `SharedPreferences` "nbr_profiles" + parse de JSON, `ProfileStore.kt:87,251`), `getSharedPreferences("sync_status")`
  e `backendSession`/`OkHttpClient`.
- Cenário: no Fire TV Stick (eMMC lento, abertura a frio depois de um reboot), a 1ª leitura dos
  `SharedPreferences` e o carregamento de classes atrasam a primeira tela. Não chega aos 5 s de ANR de
  input, mas soma no tempo de abertura; e se a migração do PIN (`ProfileStore.kt:251`) reescrever, a
  escrita é `apply()` (ok).
- Correção: chamar `storageJanitor.start()` e `personalizationSync?.requestNow()` dentro do
  `scope.launch` de `startBackend()` (já em `Dispatchers.IO`). O `lazy` é sincronizado, então construir
  fora da main é seguro.
- Esforço: P.

**A2. `ExoPlayer.release()` na main thread ao sair do player**
- `core/player/session/DefaultPlaybackCoordinator.kt:673-678`
- Cenário: no AFTKM com o decoder MTK travado (já visto, ver memória de Fire TV), `release()` espera a
  thread de reprodução liberar o codec; a main fica parada até o timeout de release. Com o FFmpeg em
  software decodificando TrueHD/DTS, o mesmo vale. Não há `setReleaseTimeoutMs` no projeto.
- Correção: definir explicitamente `ExoPlayer.Builder.setReleaseTimeoutMs(...)` curto no
  `ExoPlayerProvider` para limitar a espera **[não conferido no Context7: confirmar nome e default em
  Media3 da versão do toml]**. Validar com o trace T2 da seção 6 antes de mexer.
- Esforço: P.

### Baixo

**A3. `LocalStreamServer.serve()` abre `ServerSocket` sob `@Synchronized` na main**
- `core/cast/LocalStreamServer.kt:47-65`, chamado de `feature/playback/presentation/PlayerScreenViewModel.kt:274`.
- Bind em IP literal e `NetworkInterface` são rápidos; risco real baixo. Só ficaria lento se
  `localIpv4()` enumerasse muitas interfaces. Correção opcional: `withContext(Dispatchers.IO)` na chamada. P.

**A4. `commit()` síncrono em `TdlibDatabaseKey`** (`core/telegram/tdlib/TdlibDatabaseKey.kt:63,71,76,86`)
- Proposital e correto (a chave precisa estar no disco antes do TDLib cifrar). Só é chamado de
  `RealTdlibGateway.openDatabase()` (suspend, escopo `Dispatchers.IO`, linha 1261). **Não é risco**;
  listado para registro.

### Descartados (verificados)
- `runBlocking` em `GrowingFileDataSource.kt:258,305,446` e `MultiPartDataSource.kt:114`: rodam na
  thread de carregamento do ExoPlayer (`DataSource.open/read`), não na main.
- `Thread.sleep` em `DiskEvictor.kt:79` e `GrowingFileDataSource.kt:281,294`: threads de I/O.
- `synchronized` em `ProfileStore`, `TelemetryLogger`, `RemoteCatalogSearch`: seções curtas, sem I/O
  bloqueante (a escrita em `ProfileStore.writePrefs` usa `apply()`, `ProfileStore.kt:214`).
- `PlayerScreenViewModel.onCleared` (linha 406): já sai da main com `GlobalScope.launch(IO)`.
- DAOs do Room: os não-`suspend` retornam `Flow`.
- `InstallResultReceiver.onReceive`: só lê extras e chama `startActivity`.

---

## 2. Performance do Compose (`/jetpack-compose-performance`)

O código já segue boa parte das regras: animações lidas dentro de `graphicsLayer`
(`ImageEntrance.kt`, `CardLoading.kt:291`, `NavRail.kt:156`), `derivedStateOf` para o fim do fade
(`CardLoading.kt:263`), ticker de posição só com controles visíveis (`PlaybackScreen.kt:356-371`).

### Alto

**C1. `focusGlideTarget` usa `onGloballyPositioned` em cada card das fileiras**
- `core/ui/FocusGlide.kt:209,221` (27 usos em `feature/`).
- Cenário: ao segurar o D-pad para a direita numa fileira do catálogo no Fire TV, cada quadro de rolagem
  dispara o callback em todos os cards visíveis e pré-carregados, e o focado chama `boundsOf` +
  `onPositioned` a cada quadro. É trabalho no layout de cada frame, no pior momento (rolagem contínua).
- Correção: trocar por `Modifier.onPlaced` (ou `onLayoutRectChanged`, se existir na versão do BOM
  2026.09 **[não conferido no Context7]**) e guardar só as coordenadas; calcular os limites sob demanda
  em `onFocusChanged`. Para o item focado durante a rolagem, ler as coordenadas no momento em que o anel
  desenha. Manter o comportamento visual do anel.
- Esforço: M.

### Médio

**C2. Posição do player é estado do `PlaybackScreen` inteiro**
- `feature/playback/presentation/PlaybackScreen.kt:271,342,617,718` (composable de ~670 linhas, 102–776).
- Cenário: com os controles abertos, a cada 500 ms `positionMs` muda e o corpo inteiro de `PlaybackScreen`
  recompõe (overlay, abas, painel de rede). No Fire TV isso coincide com o D-pad de seek e pode dar
  engasgos na barra.
- Correção: passar `positionMs` como lambda (`() -> Long`) até a barra de tempo
  (`PlayerControlWidgets.kt:216`) e ao `NetworkStatusOverlay`, para que só eles leiam o estado. P–M.

**C3. Itens lazy sem `contentType`**
- `ContinueWatchingRow.kt:110,299`; `ChannelSelectionScreen.kt:253,385`; `HistoryOverlay.kt:179`;
  `MediaGrid.kt:811`; `MediaSearchViews.kt:115,126,207,215`.
- Cenário: na busca (`MediaSearchViews`) a grade mistura séries e filmes; sem `contentType` o Compose
  reutiliza slots entre tipos diferentes e recompõe mais ao rolar. `MediaGrid.kt:354,370` já faz certo.
- Correção: `contentType = { "series" }`/`{ "media" }` etc. P.

### Baixo

**C4. `BoxWithConstraints` dentro de fileira** — `ContinueWatchingRow.kt:271` envolve a `LazyRow`
(não está dentro de cada item, então o custo é uma subcomposição por fileira). Só mexer se o trace T1
mostrar custo. P.

**C5. `LocalContext.current` em `CardLoading.kt:224`** — lido por card. Custo pequeno; resolver no pai
só se o trace mostrar. P.

---

## 3. Fronteira JNI (`/android-jni-security`)

### Médio

**J1. `ffmpegDecode` não confere os endereços nem a capacidade dos `ByteBuffer`**
- `ffmpeg-decoder/src/main/jni/ffmpeg_jni.cc:144-152`
- `GetDirectBufferAddress` pode voltar `NULL` (buffer não-direto) e `inputSize`/`outputSize` não são
  comparados com `GetDirectBufferCapacity`. Hoje o Java (`FfmpegAudioDecoder`) sempre passa buffers
  diretos e tamanhos coerentes, então não há caminho de exploração conhecido; mas um erro no lado Java
  vira leitura/escrita fora do buffer em vez de exceção.
- Correção: checar `NULL` e `size <= capacity` e retornar erro. P (exige recompilar o módulo, ver skill
  `ntv2-ffmpeg-rebuild`; o `.cc` é compilado pelo CMake do módulo, não pelo FFmpeg).

**J2. `swr_convert` recebe tamanho em bytes como contagem de amostras**
- `ffmpeg_jni.cc:333-347`: `bufferOutSize = outSampleSize * channelCount * outSamples` (bytes) é
  passado como `out_count` (amostras por canal). A capacidade anunciada fica maior que a real.
- Cenário: hoje não estoura porque o resample entrega no máximo `outSamples` (estimativa de
  `swr_get_out_samples`); se essa estimativa ficar curta (mudança de taxa no meio do fluxo DTS/TrueHD),
  o `swr_convert` pode escrever além do buffer. O código veio do Media3 upstream.
- Correção: passar `outSamples`. P.

### Baixo

**J3. `extradata` sem zerar o padding** — `ffmpeg_jni.cc:244-252`: `av_malloc(size + AV_INPUT_BUFFER_PADDING_SIZE)`
sem `memset` do padding (o FFmpeg exige zeros). Correção: `av_mallocz` ou `memset`. P.

**J4. `GrowOutputBufferCallback` não limpa a exceção** — `ffmpeg_jni.cc:160-168`: `ExceptionDescribe`
sem `ExceptionClear`, e o caminho de erro ainda roda `av_frame_free` (não-JNI, ok) e retorna; a exceção
propaga ao Java, o que é o esperado. Registro apenas; sem correção necessária.

### Descartados
- `libntv2io` (`app/src/main/cpp/ntv2_fileio.c`): valida `fd/offset/length`, usa `fallocate64`
  (corrige o off_t de 32 bits no armv7) e recebe só o `fd` de um `ParcelFileDescriptor` aberto no
  Kotlin (`NativeFileIo.kt:29`), sem fechar. `external` é `private`. Sem TOCTOU de caminho no C.
  Resta só a troca do arquivo pelo TDLib entre a decisão e o `open` — tratada pela geração do
  `DiskEvictor` (`DiskEvictor.kt:53,93`).
- Sem chaves no C/C++; sem `JNIEnv`/local ref em global (`growOutputBufferMethod` é `jmethodID`, que é
  válido entre threads).

---

## 4. Regras do R8 (`/r8-analyzer`)

Sem pontuações de impacto: o analisador (`:app:analyzeReleaseR8Config`, AGP 9.5) exige compilar a
release, o que foi vetado. Achados por leitura das regras (`app/proguard-rules.pro`).

### Médio

**R1. `-keep class org.drinkless.tdlib.** { *; }` (linha 5)** — mantém todos os membros de milhares de
classes `TdApi$*`, inclusive métodos que o JNI não usa. O JNI precisa dos nomes de classe, campos e
construtores. Alternativa: `-keep class org.drinkless.tdlib.TdApi$* { <init>(...); <fields>; }` +
`-keep class org.drinkless.tdlib.Client { *; }` + o campo `GIT_COMMIT_HASH` (lido por reflexão em
`RealTdlibGateway.kt:119`). Ganho provável em tamanho do dex; **risco alto** (crash no login se faltar
algo): só com teste de login/reprodução na release-benchmark no Fire TV. Esforço: M.

### Baixo

**R2. `-keep class androidx.media3.decoder.ffmpeg.** { *; }` (linha 9)** — necessário em parte
(`FindClass`/`RegisterNatives` em `ffmpeg_jni.cc:397-415` e `Class.forName` do
`EXTENSION_RENDERER_MODE_ON` em `ExoPlayerProvider.kt:48`), mas amplo. Pacote pequeno, ganho pequeno.
Pode virar: `FfmpegAudioDecoder { native <methods>; growOutputBuffer(...); }` + construtores de
`FfmpegAudioRenderer`. P.

**R3. `CastOptionsProvider { *; }` (linha 17)** — basta `{ <init>(); }`. P.

**R4. `NativeFileIo { native <methods>; }` (linha 12)** — provavelmente redundante com o
`-keepclasseswithmembernames ... native <methods>` do `proguard-android-optimize.txt`, mas é barato e
documenta a intenção. Manter.

---

## 5. Estratégia de testes (`/testing-setup`, só análise)

Situação: 78 testes JVM (JUnit4 + coroutines-test, sem mock framework — usa fakes), cobrindo bem
multipart, sync, catálogo, políticas do player e repositórios. 1 teste instrumentado
(`app/src/androidTest/.../AppDatabaseMigrationTest.kt`, migrações 1→6 manuais). CI (`test.yml`) roda
`testDebugUnitTest` + `lintDebug`. Sem Robolectric, sem testes de UI Compose, sem screenshot.

Lacunas por prioridade:
1. **Migração do Room fora do CI** (alta): o teste existe mas só roda com emulador manual. Uma versão 7
   quebrada só aparece no aparelho do usuário. Rodar em CI com emulador (job separado) ou exigir antes de
   cada mudança de schema. M.
2. **`GrowingFileDataSource` / `MultiPartDataSource` sem teste direto** (alta): é a parte com
   `runBlocking`, espera de cobertura e rebaixamento (`resetLocalCopyAt`). Há testes das políticas
   (`StallPolicy`, `PartialReadPlanner`, `DiskWindowPolicy`), mas não do laço de leitura. Teste JVM com
   fake do `partialFileAccessor` e arquivo temporário. M.
3. **`LocalStreamServer`** (média): só o parse de Range é testado (`ParseRangeTest`); faltam token
   inválido, `stop()` com cliente lendo e troca de IP. P–M.
4. **Navegação por D-pad / foco** (média): nenhuma cobertura de UI; regressões de foco são o principal
   risco de TV. Exigiria Compose UI test (instalar `ui-test-junit4` + Robolectric) — **não instalado,
   decisão sua**. M.
5. **`TdlibDatabaseKey`** (baixa): o plano de chaves (`TdlibKeyPlanTest`) é testado, o armazenamento
   com Keystore não (só instrumentado). P.
6. `:ffmpeg-decoder` sem testes (baixa): coberto na prática pelo uso; um teste instrumentado de decode
   de uma amostra AC3 curta pegaria quebra na recompilação. M.

---

## 6. Traces Perfetto que valem gravar no Fire TV (`/android-profiler`, não executado)

Gravar com a variante de medição de desempenho (release + R8 + baseline profile, ID separado,
`app/build.gradle.kts`), nunca com debug.

- **T1 — Rolagem de fileira com D-pad segurado** (confirma C1, C3): categorias `gfx view input`,
  callstack sampling da main. Olhar duração de `Choreographer#doFrame`, tempo em layout, quantos
  frames passam de 16,6 ms.
- **T2 — Sair do player durante reprodução de TrueHD/DTS e de HEVC no AFTKM** (confirma A2): fatias
  `ExoPlayerImpl.release`/`MediaCodec.release` na main e estado da thread `ExoPlayer:Playback`.
- **T3 — Abertura a frio após `am force-stop`** (confirma A1): `bindApplication`, `activityStart`,
  I/O de disco na main (`disk` / `block`), tempo até o primeiro frame.
- **T4 — Controles do player abertos por 30 s + seek com D-pad** (confirma C2): contagem de
  recomposições de `PlaybackScreen` (com `compose` tracing ligado) e frames perdidos na barra.
- **T5 — Busca digitando rápido** (C3 e debounce já existente): frames da grade e GC durante as trocas
  de resultado.

---

## Top 5 para corrigir primeiro

1. **C1** — `onGloballyPositioned` no anel de foco das fileiras (alto, M): maior chance de queda de
   quadros no Fire TV. Confirmar com T1.
2. **A1** — tirar `storageJanitor.start()` e `personalizationSync.requestNow()` da main no
   `Application.onCreate` (médio, P): ganho certo na abertura, mudança pequena.
3. **J2** — `swr_convert` com contagem em bytes (médio, P): potencial escrita fora do buffer no áudio
   por software.
4. **A2** — limite de espera no `ExoPlayer.release()` (médio, P): travas na saída do player com decoder
   MTK. Confirmar com T2 e a API no Context7 antes.
5. **Teste da migração do Room no CI** (alta lacuna, M): única proteção contra perda de dados do usuário
   em mudança de schema.
