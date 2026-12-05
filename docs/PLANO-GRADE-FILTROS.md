# Plano: grade única nos filtros Tudo / Filmes / Séries

Status: diagnóstico e medição feitos em 05/12/2026. Ainda não implementado.

## Medição (Fire TV AFTKM, build `bench` com R8, canal NBRlib, 3.310 títulos no índice)

Tempo medido do clique no filtro até a tela recompor. A medição usou logs temporários, que já foram removidos.

| Troca | `HomeRows.build` (thread principal) | Até a tela recompor | Pior quadro (gfxinfo) |
|---|---|---|---|
| → Tudo | **2.107–2.359 ms** | 2.115–2.413 ms | 2.250 ms |
| → Filmes | **2.196 ms** | 2.210 ms | 150 ms (1ª medição) |
| → Séries | 62–66 ms | 73–87 ms | 150 ms; 65% dos quadros com jank |

A lentidão está quase toda em `HomeRows.build`, que monta as fileiras da home. Fora dela, a troca leva cerca de 20 ms.

## O que está errado

1. **Troca lenta (2,2 s congelada).** `HomeRows.build` ([HomeRows.kt](../app/src/main/java/com/ntv2/app/feature/media/presentation/HomeRows.kt)) roda dentro da composição e recalcula a cada troca de aba. Para cada card ele normaliza cada gênero com `Normalizer.normalize` e com um `Regex("\\p{Mn}+")` **compilado de novo a cada chamada**. São cerca de 3.310 cards × 3 gêneros, ou seja, uns 10 mil regex por troca. Em Séries a lista é menor, por isso lá a troca leva só 60 ms.
2. **Séries ainda usa a grade antiga.** [MediaLibraryScreen.kt:787](../app/src/main/java/com/ntv2/app/feature/media/presentation/MediaLibraryScreen.kt:787) troca para `LazySeriesGrid`, com `SeriesGridCard`, outro `LazyGridState` e outro anel de foco. Por isso:
   - não aparecem o destaque nem as fileiras;
   - o selo "SÉRIE" fica embaixo (na grade nova, "Série" fica no topo);
   - `heroShown` continua `true` sem haver destaque na tela, então o foco da troca de aba fica preso no chip.
3. **Filmes não usa o índice.** Em canal com catálogo, `gridItems` só é o índice na aba Tudo (`unified`). Em Filmes a grade volta a ser a lista paginada do Telegram (`state.items`), com esqueleto e "Carregar mais", e não tem o mesmo formato da grade principal.

## Plano de ação (um commit por item)

1. **Fileiras em tempo constante por troca.**
   - Normalizar cada gênero distinto uma vez só: guardar num `HashMap` e compilar o `Regex` uma única vez.
   - Calcular as fileiras das três abas uma vez por `homeItems`, num `remember(homeItems)` que devolve um mapa aba → fileiras. A troca vira só uma consulta a esse mapa.
   - Se o cálculo ainda passar de cerca de 50 ms, mover para o ViewModel no `computeDispatcher`, junto com `buildHomeGrid`.
   - Teste: as fileiras saem idênticas às de hoje para as 3 abas (comparar com a implementação atual num teste unitário).
2. **Uma grade só para as 3 abas** (canal com índice).
   - `unified = state.catalogChannel && homeGrid.isNotEmpty()`, independente da aba.
   - `gridItems` passa a ser `homeItems` filtrado pela aba (`isSeries`), com uma lista lembrada por aba.
   - Séries passa a usar o mesmo `LazyMediaGrid(uniform = true)`, com `headerBlocks`: destaque, Continuar e fileiras de séries.
   - O clique em card de série já abre a série por `openRecommendation`.
3. **Mesmas regras de foco.**
   - Com uma grade só, todas as abas usam o mesmo `focusGlideTarget`, o mesmo `revealFixedGridItem`, o mesmo `moveInLane` e o mesmo anel (`cardFrame`).
   - Na troca de aba, o foco vai ao destaque (`focusHero`), que agora existe nas três abas.
   - O selo "Série" no topo vem do próprio `MediaCard`.
4. **Apagar o que sobrou** (canal com índice e sem índice):
   - `LazySeriesGrid` e `SeriesGridCard`;
   - `seriesGridState`;
   - `focusSeriesCard` e o ramo `SERIES` do efeito de troca de aba.
   - A lista paginada (`state.items`) continua só para canal **sem** índice, que não tem aba Séries (`state.series` vazio).
5. **Medir de novo no Fire TV**, com o mesmo roteiro:
   - logs temporários de tempo;
   - `dumpsys gfxinfo` por troca;
   - Tudo → Filmes → Séries → Tudo, ida e volta.

## Critério de aceite

- Clique no filtro até a tela recompor: **< 100 ms** nas 3 trocas (hoje são 2,2 s).
- Nenhum quadro acima de 150 ms na troca, e p99 do gfxinfo abaixo de 50 ms.
- As 3 abas com o mesmo formato: destaque, Continuar, fileiras, "Todos os títulos" e cards 2:3 com o mesmo anel de foco.
- Na troca de aba o foco vai ao destaque, e ←/→ e OK funcionam como na aba Tudo.
- Testes unitários: fileiras por aba, `detailsCloseTarget` e `stableHero` passando.

## Riscos

- O destaque da aba Séries depende de `heroItems(..., SERIES)`, que usa as recomendações mais a fileira "Novo no acervo" de séries. Com poucas séries ele pode vir curto, e aí a tela cai no comportamento sem destaque, que já existe.
- Hoje Filmes mostra filmes do canal que podem não estar no índice. Com a mudança, Filmes mostra só o que está no índice, igual à aba Tudo.
