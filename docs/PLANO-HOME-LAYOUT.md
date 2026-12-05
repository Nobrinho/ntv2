# Plano: layout da home (só a tela)

05/12/2026. Complementa o `PLANO-HOME-CARROSSEIS.md`. Aquele plano já foi executado na parte de dados
(`46f175f`: thumb, logo, duração e classificação até o card; `002cd0c`: grade única Tudo/Filmes/Séries pelo
índice; `84b290e`: foco da grade única). **A tela não mudou:** a home ainda é cabeçalho único
("Continuar" + "Recomendados") + grade. Este plano trata só do que aparece na tela.

Fora do escopo: backend, bot, backfill e dados (já feitos ou no outro plano).

Revisado em 05/12 após análise de desempenho e design (aprovada): destaque com foco único, sem troca
automática na TV, destaque desenhado num bitmap, no máximo 6 trilhas de gênero, carrossel do celular sem
título duplicado e medição em A/B.

## 1. Como fica cada tela

### TV e tablet (`useTvLayout`)
Base: tela 1080p = 960×540 dp. Margens laterais = área segura da TV (`tvSafeHorizontal`, 48 dp).

```
┌──────────────────────────────────────────────────────────────┐
│ [rail]         Tudo | Filmes | Séries                         │  filtro (seletor atual, centralizado)
│                                                              │
│  ┌────────────────────────────────────────────────────────┐  │
│  │ backdrop w1280 + degradê                               │  │  DESTAQUE  altura 240 dp
│  │ LOGO (máx 320×90)                                      │  │
│  │ 2024 · Ação · 2h 10min · 14                            │  │
│  │ ◀  OK = Assistir  ▶                       ● ○ ○ ○ ○    │  │  um foco só
│  └────────────────────────────────────────────────────────┘  │
│  Continuar assistindo                                        │
│  [16:9 180×101][16:9][16:9][16:9][16:9 cortado…              │  barra de progresso + "Restam 48 min"
│  Novo no acervo                                              │
│  [2:3 100×150][ ][ ][ ][ ][ ][ ][ cortado…                   │
│  Ação  …  (até 6 gêneros)                                    │
│  Todos os títulos                                            │
│  [grade atual 2:3]                                           │
└──────────────────────────────────────────────────────────────┘
```

| Elemento | Medida (dp) | Observação |
|---|---|---|
| Destaque | largura total − margens; altura 240; raio 12 | backdrop `ContentScale.Crop`, alinhado ao topo-direita. 240 (não 300): os cards do Continuar terminam em ~490 de 540 dp e aparecem sem rolar |
| Degradê do destaque | esquerda→direita 90%→0% de `Background` até 60% da largura; baixo→cima 100%→0% nos últimos 40% | **desenhado uma vez junto com o backdrop num bitmap opaco** do tamanho do destaque (mesma técnica do fundo, `24bfd8d`): 1 desenho opaco por quadro em vez de 3 camadas com mistura |
| Logo | caixa máx 320×90, `ContentScale.Fit`, alinhado à esquerda | sem logo: título em `NbrType` 28 sp |
| Linha de dados | 13 sp, `TextSecondary` | ano · 1º gênero · duração · classificação (o que existir) |
| Foco do destaque | o destaque inteiro é **um só item focável** (aro de foco no próprio card) | dentro dele: dica "OK Assistir" em pílula `Accent` e "▼ Detalhes" em texto `TextSecondary`; sem botões focáveis separados |
| Indicador | pontos 6, ativo 16×6 `Accent` | canto inferior direito, só se houver ≥ 2 itens (mostra que ◀ ▶ trocam o item) |
| Título de trilha | `LibrarySectionTitle` (16 sp TV) | já existe |
| Card Continuar | 180×101, raio 10, espaço 12 | já é assim |
| Card pôster | 100×150, raio 8, espaço 12 | `PosterTrackRow(libraryStyle = true)` já é assim |
| Espaço entre trilhas | 14 | o mesmo do cabeçalho atual |

**Tablet deitado**: layout desta seção com a barra inferior do celular e o destaque em versão de toque (ver `PLANO-TABLET-DEITADO.md`).

**Tablet em pé** (`useTvLayout = false`, largura ≥ 600): usa o layout do celular com cards maiores
(destaque 4:5 limitado a 360 dp de largura, centralizado na 1ª posição).

### Celular (`usePhoneLayout`)
Base: 360–412 dp de largura. Margem 16 (`PHONE_SCREEN_MARGIN`), espaço 16 (`PHONE_GRID_GAP`).

```
┌──────────────────────────┐
│ NTV                 (🔍) │
│ Tudo | Filmes | Séries   │  filtro
│ ┌───────────────────┐┌─┐ │
│ │ pôster w500       ││ │ │  CARROSSEL 4:5
│ │                   ││ │ │  largura = tela − 16 − 40 (espia o próximo)
│ │ LOGO (máx 220×70) ││ │ │
│ │ Ação · 2024 · 14  ││ │ │
│ │ [▶ Assistir]      ││ │ │
│ └───────────────────┘└─┘ │
│        ━ ○ ○ ○ ○         │  indicador
│ Continuar assistindo     │
│ [16:9 240×135][16:9 …    │
│ Novo no acervo           │
│ [2:3 112×168][ ][ …      │
│ …gêneros                 │
│ Todos os títulos (grade) │
│ ─────── tab bar ──────── │
└──────────────────────────┘
```

| Elemento | Medida (dp) | Observação |
|---|---|---|
| Card do carrossel | largura = tela − 56 (ex.: 412 → 356×445); raio 16; espaço 12 | `HorizontalPager` com `pageSize` fixo e `contentPadding(start 16, end 40)` |
| Imagem | pôster w500 `Crop` (2:3 em 4:5 perde ~8% em cima e embaixo) | sem pôster: backdrop w780 `Crop` + logo |
| Degradê | baixo→cima 0%→85% `Background` nos últimos 45% | |
| Logo / título | **sem logo nem título sobre o pôster** (o pôster já traz o nome; repetir duplicava) | logo (máx 220×70) só no caso de backdrop |
| Botão | Assistir, altura 40, `Accent` | tocar no card = Detalhes |
| Indicador | igual à TV, centralizado, 8 abaixo do card | |
| Continuar | 240×135, raio 12 | já é assim |
| Pôster | 112×168 | já é assim |

## 2. Conteúdo de cada card

| Card | Mostra | Fallback de imagem |
|---|---|---|
| Destaque TV | backdrop, logo, ano, gênero, duração, classificação, dica OK/▼ | backdrop → pôster desfocado não (custo de GPU): cor `SurfaceAlt` |
| Carrossel celular | pôster (sem logo), gênero · ano · classificação, Assistir | pôster → backdrop + logo → `SurfaceAlt` + título |
| Continuar | `thumbPath` (já com título); senão backdrop + **logo desenhado** no canto inferior esquerdo (máx 50% da largura × 30% da altura, logo pedido em w300); barra + "Restam X" ou "T2 E5" | thumb → backdrop+logo → frame → pôster |
| Pôster (trilhas e grade) | pôster; selo "Série" e nº de temporadas em série | como hoje |

## 3. Estados

| Estado | TV/tablet | Celular |
|---|---|---|
| Carregando (índice ainda não lido) | destaque e 2 trilhas em skeleton (`MediaGridSkeleton` / mesma cor `SurfaceAlt`) | carrossel + 2 trilhas em skeleton |
| Sem recomendações | destaque usa "Novo no acervo" | idem |
| Trilha com < 8 itens | não aparece | idem |
| Muitos gêneros | no máximo **6 trilhas de gênero** (as com mais títulos); o resto fica nos chips Filmes/Séries e na busca por gênero | idem |
| Nada no índice (canal sem índice) | layout atual, sem destaque nem gêneros | idem |
| Filtro Filmes/Séries | destaque e trilhas filtrados; trilha que ficar < 8 some | idem |
| Capas desligadas (`showCovers = false`) | destaque só com título e dados sobre `SurfaceAlt` | idem |
| Animações desligadas | troca sem fade, sem escala no foco do destaque | sem auto-avanço |

## 4. Comportamento e foco

### TV
- Entrada na tela: foco no **destaque** (um item focável só).
- OK no destaque: Assistir (filme toca; série abre a tela da série). ▼: vai para "Continuar"; os Detalhes
  abrem pelo menu/tecla longa do OK ou pelo card na trilha. (Antes eram dois botões, e ◀ ▶ brigavam com
  a ida ao rail e ao botão Detalhes.)
- ◀ ▶ no destaque: troca o item (fade de 200 ms; sem fade com animações desligadas). ◀ no 1º item → rail.
- **Sem troca automática na TV**: trocar sob o foco podia reproduzir o título errado e cada troca custa
  um envio de backdrop à GPU. O backdrop do item seguinte e do anterior é pré-carregado (e o bitmap do
  destaque, item 1.1, montado fora da Main) para a troca não ter quadro > 33 ms.
- ▼ do destaque → 1º card de "Continuar" (ou da 1ª trilha). ▲ da 1ª trilha → destaque.
- Cada trilha lembra o último card (`Modifier.focusRestorer`, disponível no Compose 1.12.1 fixado).
- ▼ da última trilha → 1ª linha da grade (como hoje). ▲ da grade volta à última trilha no card lembrado.
- Ao rolar para uma trilha, a lista alinha o título da trilha a 24 dp do topo (o destaque sai da tela).
- Voltar dos Detalhes: `detailsReturnTrack` estendido com `hero_`, `new_` e `g_<gênero>_`.
- Voltar (botão) com foco abaixo do destaque: rola ao topo e foca o destaque. Já no destaque: abre o
  "Fechar o aplicativo?" de hoje.

### Celular
- Carrossel: swipe com snap por página; auto-avanço a cada 6 s, pausa ao tocar e por 10 s depois.
- Tocar no card = Detalhes; Assistir = toca direto (filme) ou abre a série.
- Trilhas: o snap que já existe (`rememberSnapFlingBehavior`).

## 5. Estrutura da lista (como montar)

Hoje: um item `library-header` com tudo. Novo: **um item por bloco** na mesma `LazyVerticalGrid` da grade única:

| key | contentType | span |
|---|---|---|
| `hero` | `"hero"` | linha toda |
| `row_continue` | `"row16x9"` | linha toda |
| `row_new` | `"rowPoster"` | linha toda |
| `row_g_<gênero>` (até 6) | `"rowPoster"` | linha toda |
| `grid_title` | `"title"` | linha toda |
| cards da grade | `"movie"` / `"series"` | 1 |

Assim as trilhas fora da tela são descartadas e o `contentType` permite reaproveitar uma trilha de gênero na outra.
O cabeçalho `library-header` e a trilha "Recomendados para você" saem (aprovado).

### Arquivos
| Arquivo | Mudança |
|---|---|
| `HomeHero.kt` (novo) | `HomeHeroTv` (bitmap pré-desenhado com backdrop + degradês, foco único) e `HomeHeroPhone` |
| `ContinueWatchingRow.kt` | capa `thumb ?: backdrop + logo`; `PosterTrackRow` aceita filme e série |
| `MediaGrid.kt` | aceita lista de blocos antes dos cards (no lugar de `headerContent`) |
| `MediaLibraryScreen.kt` | monta os blocos; foco do destaque e das trilhas; remove `libraryHeader` |
| `MediaLibraryViewModel.kt` | `homeRows` (Novo no acervo + até 6 gêneros, equivalência de gêneros) e `hero` (das recomendações; sem elas, Novo no acervo) |

## 6. Desempenho (o que medir)

Mesmo roteiro do `PLANO-FLUIDEZ-FIRETV.md` (25 s de D-pad, Perfetto) no Fire TV AFTKM, mais 20 s de swipe no S23.

**Sempre em A/B na mesma sessão:** Fire TV reiniciado, build anterior medido logo antes do novo, mesmo
roteiro, e duas rodadas cada (a 1ª com capas frias). Motivo: em 05/12 a mesma v0.12.2 deu 0,4% e, horas
depois, 4,5% (o `audioserver` passou a gastar ~6,7 s de CPU em 25 s); número absoluto de outro dia não compara.

| Métrica | Referência | Meta |
|---|---|---|
| Quadros > 16,7 ms (TV, navegando nas trilhas) | build anterior, mesma sessão | não pior que a referência + 1 ponto; ≤ 2% com o aparelho reiniciado |
| Quadros > 16,7 ms com o destaque na tela | idem | idem (é onde o custo de GPU do destaque aparece) |
| Composição ao entrar uma trilha na tela | — | nenhum quadro > 33 ms |
| Troca do destaque | — | sem quadro > 33 ms |
| 1ª tela visível (índice em cache) | depende do TDLib | < 300 ms |
| Memória do app após 2 min de navegação | medir | não maior que hoje |

Cuidados já previstos: backdrop w1280 (nunca `original`; esticado ~1,35× no destaque, perda aceita),
pôster do carrossel w500, logo em w300, Coil com o tamanho do card, pré-carga das imagens da trilha
seguinte e do backdrop vizinho, destaque em bitmap opaco (backdrop + degradês desenhados uma vez), sem blur
nem sombra no destaque. Medir depois da etapa 1 (só estrutura) e depois da etapa 4 (destaque) para separar
o custo de cada um.

## 7. Etapas

| # | Etapa | Pronto quando |
|---|---|---|
| 1 | Blocos na grade (`MediaGrid` + `MediaLibraryScreen`), sem visual novo | mesma tela de hoje, montada por blocos; foco igual; medido em A/B |
| 2 | `homeRows` no ViewModel + trilhas Novo no acervo e gêneros | trilhas aparecem com as regras de ≥ 8 itens, máx. 6 gêneros e filtro |
| 3 | Capa nova do Continuar (thumb / backdrop + logo) | card com título em todas as capas |
| 4 | `HomeHeroTv` (bitmap pré-desenhado) + foco único | navegação da seção 4 no emulador de TV; medido em A/B no Fire TV |
| 5 | `HomeHeroPhone` | carrossel 4:5 sem título duplicado no celular e tablet em pé |
| 6 | Tirar "Recomendados para você" e o `library-header` | |
| 7 | Medir (seção 6) no Fire TV e no S23 | metas atingidas ou ajustes listados |

Testes: montagem dos blocos por estado (sem recomendação, filtro, trilha < 8, limite de 6 gêneros), equivalência de gêneros,
escolha da capa do Continuar. Teste de tela no emulador de TV e no Pixel_10a (o AVD de Fire TV x86 não instala o app).

## 8. Em aberto
- Tablet deitado: decidido — layout de TV com a barra inferior do celular e interação por toque. Plano em `PLANO-TABLET-DEITADO.md`.
- Decidido em 05/12: destaque com 240 dp; a paginação desligada na aba Tudo já entrou (`0ce69c7`).
