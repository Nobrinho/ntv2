# Plano — séries, busca e celular (31/12/2026)

Base: 0.14.0. **Etapas 1, 2 e 3 implementadas em 31/12/2026 (sem commit; falta testar no Fire TV).** Etapa 4 pendente. Causas marcadas **(código)** foram lidas no fonte; **(hipótese)** precisam de
reprodução no aparelho antes de corrigir.

## Lista por categoria

| # | Item | Tipo | Tamanho | Etapa |
|---|---|---|---|---|
| A1 | Busca TV: foco volta ao teclado, não ao resultado | bug | P | 1 |
| A2 | Busca TV: grade sobe e desce ao navegar | bug | P | 1 |
| B1 | Reportar episódio de série | melhoria | P | 1 |
| E1 | Celular: tirar "Canais" da barra, Busca perto do polegar | melhoria | P | 1 |
| B2 | Episódio assistido a partir de 75% | regra | M | 2 |
| C1 | Continuar assistindo: um card por série | melhoria | M | 2 |
| C2 | Continuar assistindo: clicar toca direto | melhoria | M | 2 |
| D1 | Player: "Ep. 1/10" junto do nome | melhoria | P | 3 |
| D2 | Painel "Estado da rede" para episódios e partes | melhoria | P/M | 3 |
| E2 | Busca no celular com capas horizontais | melhoria | P/M | 3 |
| B3 | Fundo e logo por temporada | planejar | M | 4 |

P = um ou dois arquivos; M = estado, tela e testes.

## A. Busca na TV

### A1. Foco vai para o teclado ao voltar
- **Causa (código), séries:** ao abrir um filme, a tela guarda `searchReturnMediaId`; ao abrir uma série, só
  `seriesFromSearch = true`. A busca reabre sem saber qual item focar (`MediaLibraryScreen.kt:1187`).
- **Filmes (hipótese):** o id é guardado, então deveria funcionar. Suspeito: o efeito de `restoreSignal` em
  `TvSearchOverlay.kt` roda ao reabrir e manda o foco ao teclado, disputando com a restauração. Reproduzir primeiro.
- **Correção:** guardar `"series_<tmdbId>"` (mesmo formato das células da grade) em `onSeriesSelect`; no
  `restoreSignal`, não focar o teclado enquanto houver `pendingRestore`.
- **Cuidado:** `searchReturnMediaId` também decide para onde os Detalhes de filme voltam (`detailsCloseTarget`).
  Limpar ao sair da busca de vez.
- **Pronto quando:** filme e série, na 1ª linha e abaixo da dobra, voltam ao mesmo card, inclusive depois de assistir.

### A2. Grade se movimenta
- **Causa provável (código):** a expansão do card é só visual (`graphicsLayer`) e não muda o layout. A grade da busca
  usa a rolagem padrão do Compose na TV, que reposiciona o item focado a cada foco. A biblioteca já resolveu isso com
  `ScrollOnlyIfHidden`; a busca ficou de fora.
- **Correção:** aplicar o mesmo `scrollOnlyIfHidden` à grade da busca (tirar o `private`). O efeito de zoom fica.
- **Pronto quando:** ← → na mesma linha não rola nada; ↑ ↓ só rola se a linha estiver cortada, sem cortar o anel.

## B. Séries

### B1. Reportar episódio
- **Achado (código):** a tela de série já tem "Reportar problema" nas opções do episódio (toque longo / segurar OK),
  mas a `MediaLibraryScreen` nunca passa `episodeReportSender`. O backend já reconhece episódio pelo `media_id`.
- **Correção:** passar `episodeReportSender`, com título "Série · T1E3 · Nome" (hoje iria só o nome do episódio).
  Passar também `onRestartEpisode`, que está desligado do mesmo jeito ("Recomeçar episódio").
- **Descoberta:** toque longo é escondido. Adicionar um "Reportar" visível no cartão expandido do celular; na TV,
  a dica "Segure OK para opções" no painel do episódio em foco.
- **Teste:** título montado para episódio com e sem número.

### B2. Marcar como assistido
- **Hoje (código):** o selo de assistido e o "3 de 10 assistidos" já existem, mas só a partir de 92%
  (`SERIES_WATCHED_FRACTION`). O histórico usa outra regra: faltar menos de 10 s.
- **Proposta:** o selo aparece aos 75%, como pedido, e **a posição continua salva** até o fim real.
  - 75% de um episódio de 45 min ainda deixa 11 min. Apagar a posição ou pular para o próximo aí perderia o final de
    quem parou no meio do clímax.
  - O "Continuar" passa ao próximo episódio aos 90%.
- **Uma regra só:** as duas frações ficam em `PlaybackProgressPolicy`; tela, histórico, trilha e
  sincronização (`PersonalizationSyncer.kt:400`) passam a usá-la. Filmes seguem como estão.
- **Falhas a corrigir junto (código):**
  - reabrir um episódio concluído e ver alguns segundos zera o `completed`, e o selo some;
  - ao terminar, o progresso vai como apagado, e o outro aparelho não aplica posição nem conclusão. Conferir se a
    posição que fica no registro apagado permite marcar lá, sem confundir com "remover do histórico".
- **Testes:** 74/75/89/90%, reabrir concluído, sincronização; ajustar `ResumeEpisodeTest` e
  `RoomPlaybackProgressStoreTest`.

### B3. Fundo e logo por temporada (planejamento)
- **Já existe:** título e pôster por temporada chegam ao app (`SeasonSummary.posterUrl`), mas o fundo usa sempre o
  banner da série; o pôster da temporada só entra quando a série não tem banner.
- **Limite:** o TMDB não tem logo por temporada (já anotado no NBR Studio). O logo continua o da série, e o nome
  da temporada ("A Batalha Final") aparece como texto embaixo dele.
- **Opções de fundo:**
  1. **Recomendada, só no app:** banner da série no fundo e o pôster da temporada em destaque, trocando com fade.
     Pôster é vertical: esticado em tela cheia na TV, corta e perde nitidez.
  2. Imagem do 1º episódio da temporada como fundo. Também só no app, mas pode dar spoiler e varia em qualidade.
  3. Fundo próprio por temporada (`backdrop_url` em `seasons`), escolhido no NBR Studio. Melhor resultado; mexe no
     Studio e no app, e exige completar o catálogo antigo. Conferir antes se o fanart.tv oferece fundo por temporada.
- **Ordem:** opção 1 agora; a 3 depois, com a 1 como reserva para temporada sem fundo.
- **Antes de codar:** protótipo da TV e do celular para aprovação.

## C. Continuar assistindo

### C1. Um card por série
- **Hoje (código):** a trilha é o histórico por vídeo, e o histórico não guarda a série do episódio.
- **Proposta (padrão dos streamings):** um card por série, com o episódio mais recente.
  - Card: capa da série, nome da série, "T1 · E3" e "faltam 22min".
  - Terminou o episódio: o card passa ao **próximo**, sem barra de progresso. Série em dia: sai da trilha.
  - O histórico completo continua listando todos os episódios.
- **Como:** achar a série pelo índice em memória (episódio → série), sem mudar o banco. Agrupar **antes** do limite de
  20 itens, senão uma maratona ainda esconde os outros títulos. Usar `resumeEpisode`, que já faz a conta do próximo.
- **Reserva:** episódio de canal fora do índice continua com card próprio, como hoje.
- **Cuidado:** o índice pode carregar depois do histórico; reagrupar quando ele chegar. Vale também para a aba "Meu".
- **Testes:** duas séries e um filme; série concluída; episódio fora do índice; mais de 20 episódios da mesma série.

### C2. Tocar direto
- **Hoje (código):** o card abre os Detalhes (decisão da 0.9.2, que este pedido reverte). O botão de play do
  celular já toca direto.
- **Proposta:** clicar toca, em filmes e episódios; segurar OK / toque longo abre os Detalhes (da série, se episódio).
- **Cuidados:**
  - episódio precisa ir por `OpenEpisode`, com os seguintes; pelo caminho do filme o próximo automático não funciona;
  - localizar o vídeo no Telegram pode demorar: mostrar carregando no card e avisar se falhar. Hoje esse aviso só
    existe na tela de Detalhes;
  - o Voltar do player deve cair no card da trilha, não nos Detalhes (`returnToDetailsMediaId`).

## D. Player

### D1. Número do episódio
- **Formato:** `Ep. 1/10 · Nome do episódio`, com série e temporada na linha de baixo.
- **Como:** o player recebe só o título. Registrar número e total por `mediaId` em memória, como `SkipTimes` já faz;
  assim o próximo automático atualiza sozinho.
- **Total:** o app conhece os episódios **disponíveis no canal**, não o total oficial. Usar o maior entre a quantidade e
  o maior número, para nunca mostrar "8/5". Temporada incompleta pode mostrar total menor que o real.

### D2. Estado da rede
- **Hoje (código):** em título dividido o painel diz sempre "Filme todo", mesmo em episódio, e mistura "Partes",
  "Parte atual" e "À frente" sem hierarquia.
- **Proposta:** a mesma estrutura para todos: situação da conexão, velocidade e buffer no topo; depois o download.

```
Estado da rede
● Conectado · Reproduzindo
Velocidade 1,4 MB/s        Buffer 42 s
Série · T1 E3 de 10
Episódio inteiro     820 MB / 2,1 GB (39%)
[■■■■□□□□]  Parte 2 de 4 · 310 / 540 MB
Próximo episódio     pronto
Vídeo … / Áudio …
```
- "Episódio inteiro" ou "Filme inteiro" conforme o tipo (depende de D1). A linha do próximo diz "pronto" quando já
  está na fila, e some se não houver. Ajustar também os textos de `PartsTexts` ("Este filme…").

## E. Celular

### E1. Barra inferior
- **Achado (código):** a Busca **já está** na barra, em 2º de 5. Falta tirar "Canais" e mudar a ordem.
- **Proposta:** Biblioteca · Meu · **Busca** · Config. Mesma ordem em Configurações, que hoje não mostra "Meu".
- **Sem perder função:** a troca de canal continua na pílula do canal, no topo da Biblioteca. Conferir que ela aparece
  sem canal ativo e, em Configurações, que ainda há caminho para a lista de canais; senão, criar lá.

### E2. Capas horizontais na busca
- **Proposta:** grade de 2 colunas com capas 16:9 como no "Continuar assistindo" da TV, título embaixo e selo SÉRIE.
- **Capa:** `thumb` oficial → banner com logo → quadro do vídeo → pôster. Os campos já existem em filmes e séries;
  resultado de canal fora do índice cai no quadro do vídeo.
- **Como:** extrair a capa do `ContinueCard` e reusar. Tablet: mais colunas, mesma célula.

## Ordem de execução

1. **Correções rápidas:** A2, A1, B1, E1. Independentes e com pouco risco.
2. **Progresso:** B2 → C1 → C2, nessa ordem; C1 usa a regra de B2.
3. **Player e busca do celular:** D1 → D2, E2.
4. **Temporadas:** B3, depois do protótipo aprovado.

Cada etapa: testes JVM + compilar, conferir no emulador (Pixel_10a) e no Fire TV o que depende de controle (A1, A2, C2).
Sem commit nem release até o pedido.
