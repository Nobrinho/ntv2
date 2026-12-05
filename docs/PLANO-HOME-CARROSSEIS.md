# Plano: home única com trilhas (filmes + séries), TV/tablet e celular

Decidido com o usuário em 05/12/2026 (mockups no chat). Revisado no mesmo dia: **séries entram na mesma
página e na mesma grade** que os filmes, e correções conferidas no código (seção 7).

A grade "Todos os títulos" continua no fim da página. A trilha "Recomendados para você" sai (aprovado),
porque vira o destaque.

## 1. Como é hoje (base da comparação)

| Aspecto | Hoje |
|---|---|
| Separação | Abas **Filmes / Séries** (`LibraryTab`). A aba Séries só aparece se o canal tiver séries. |
| Filmes | `LazyMediaGrid` paginada pelo **TDLib** (24–30 por página, até 1.000 retidos em `MAX_RETAINED_ITEMS`). |
| Séries | `LazySeriesGrid` montada do **índice local** (`loadSeriesForChannel`): `SeriesSummary` com temporadas. |
| Trilhas | "Continuar assistindo" e "Recomendados" num **único item** de cabeçalho (`key "library-header"`) da grade de filmes. Na aba Séries o cabeçalho muda. |
| Foco | Lembrado à mão (`detailsReturnTrack` para `cw_`/`rec_`). |
| Fluidez (Fire TV, após `24bfd8d`) | Grade de filmes: 0,4% de quadros > 16,7 ms, média 3,4 ms. |

Problemas da estrutura atual que o plano resolve:
- Quem vê filmes não vê séries (e vice-versa) sem trocar de aba; séries novas ficam escondidas.
- A 1ª tela depende da rede do Telegram (página de filmes), mesmo com o índice local já em cache.
- O cabeçalho único fica inteiro composto até sair da tela.

## 2. Decisões

| Tema | Decisão |
|---|---|
| Conteúdo | **Filmes e séries juntos** em todas as trilhas e na grade. Card de série = 1 card por série (não por episódio), com selo "Série" e nº de temporadas. |
| Abas Filmes/Séries | Viram **filtro** no topo: **Tudo** (padrão) / Filmes / Séries. Nada some: quem preferia só filmes continua tendo. Escolha lembrada por perfil. |
| Destaque do topo | **Recomendados** (`RecommendationEngine`), filmes e séries. Sem histórico: cai para "Novo no acervo". |
| Celular | Carrossel grande **4:5** no topo; pôster + logo por cima. |
| TV/tablet | Destaque estático (backdrop + logo); "Continuar" em 16:9; categorias em pôster 2:3. |
| Categorias | "Novo no acervo" + gêneros (lista abaixo), misturando filmes e séries. |
| Capa horizontal | `moviethumb`/`tvthumb` do fanart.tv, **pt → en → sem idioma**; sem nenhuma, backdrop + logo. |
| Troca automática do destaque | Só com o foco **no destaque** (TV) ou com o carrossel parado à vista (celular); pausa quando o foco sai; desligada com "Animações" off ou movimento reduzido. |

### Ordem da página
- **TV/tablet:** Destaque → Continuar assistindo (16:9) → Novo no acervo → gêneros (2:3) → Todos os títulos.
- **Celular:** Carrossel 4:5 → Continuar assistindo (16:9) → Novo no acervo → gêneros (2:3) → Todos os títulos.

"Continuar assistindo" de série mostra o episódio (ex.: "T2 E5"), como já faz hoje; abrir leva aos
Detalhes da série no episódio. O filtro Tudo/Filmes/Séries vale para **todas** as trilhas e para a grade.

### Categorias
Ordem fixa, cada uma só se tiver **≥ 8 títulos** (filmes + séries) no acervo do perfil, no máximo 8 trilhas:
1. Novo no acervo (20 mais recentes do canal ativo: `video_message_id` decrescente; série entra pelo
   episódio postado mais recente, `latestPostId()` em `SearchIndexRepository`, que já existe)
2. Ação (séries: "Ação e Aventura" do TMDB conta como Ação)
3. Comédia
4. Terror
5. Ficção científica (séries: "Sci-Fi & Fantasy")
6. Drama
7. Animação
8. Suspense (no TMDB pt-BR o gênero se chama **"Thriller"**: 848 filmes)
9. Romance (entra se alguma acima não tiver 8)
10. Documentário (entra se alguma acima não tiver 8; é o gênero de 72 das 102 séries)

Os gêneros de TV do TMDB têm nomes próprios ("Action & Adventure", "Sci-Fi & Fantasy", "War & Politics"),
que o TMDB em pt-BR às vezes deixa em inglês. O bot grava o que o TMDB devolve em pt-BR; o app não tem
hoje nenhuma tabela de equivalência. Uma tabela fixa, comparando sem acento e sem caixa (como o
`KidsFilter.normalize`), mapeia as duas formas (pt e en) para as trilhas acima.

Levantado no index.json de 02/12:
- Séries (102): Documentário 72, Crime 28, Drama 21, **Action & Adventure 10**, Animação 9,
  **Sci-Fi & Fantasy 6**, Comédia 5, Mistério 3, **Kids 3**, Família 2, **War & Politics 2**, Talk 1, Reality 1.
  Os nomes em inglês são exatamente os quatro do TMDB TV que não têm tradução.
- Filmes (3.207): Drama 1.065, Comédia 927, Ação 899, Thriller 848, Aventura 664, Terror 553,
  Ficção científica 519, Crime 455, Família 407, Fantasia 386, Animação 290, Romance 289, Mistério 254,
  Documentário 210.
- Equivalência: Action & Adventure → Ação; Sci-Fi & Fantasy → Ficção científica; Kids → Animação
  (e conta para o filtro Kids, que já reconhece "kids"); War & Politics → Drama.
- Efeito prático: as séries são 3% do acervo e quase todas documentários. Nas trilhas de gênero elas
  aparecem pouco; por isso entra a trilha "Documentário" e o filtro "Séries" no topo continua importante. Respeita classificação do perfil, canal
ativo e duração mínima (esta só para filmes).

## 3. Grade "Todos os títulos" unificada

A parte mais delicada: filmes vêm paginados do TDLib, séries vêm do índice local. Alternativas:

| | Como | Prós | Contras |
|---|---|---|---|
| **G-A (recomendada)** | Grade toda a partir do **índice local** (filmes + séries), ordenada por recência; o TDLib só resolve o arquivo ao abrir/tocar. | Uma fonte só; ordem estável; sem esperar a rede; filtro Tudo/Filmes/Séries é só um `filter`. | Filme que ainda não está no índice (postado há minutos, antes do índice ser publicado) não aparece até o próximo índice. Depende do índice estar em dia. |
| G-B | Filmes continuam paginados do TDLib; séries intercaladas a cada N cards. | Mudança menor no carregamento. | Ordem artificial; ao chegar nova página, as séries "pulam" de lugar; foco do D-pad instável. |
| G-C | Duas seções na mesma rolagem: "Filmes" e depois "Séries". | Simples. | Não é uma grade única de fato; séries ficam lá no fim. |

Com G-A, `MAX_RETAINED_ITEMS` e a paginação do TDLib saem da grade (ficam só para a busca e para canais
sem índice). **Canal sem índice publicado:** mantém o comportamento atual (grade de filmes pelo TDLib,
sem trilhas de gênero), para não quebrar canais adicionados pelo usuário.

Cards: um só `contentType` por tipo (`"movie"`, `"series"`), mesmo tamanho 2:3, mesmo aro de foco. Ao
abrir: filme → `MovieDetailsOverlay`; série → `SeriesDetailsOverlay` (já existem).

## 4. Backend e bot: capa horizontal (`thumb_url`)

Mesmo caminho do `trailer_url` (coluna própria, não `extra`, porque o import-index sobrescreve o `extra`).

### ntv2-backend
1. Migration `2026120x_catalog_thumb.sql`: `thumb_url text` em `catalog_movies` e `catalog_series`, com check `https://` e ≤ 300 caracteres.
2. `catalog-upsert`: aceita e valida `thumb_url`.
3. `import-index`: copia `thumb_url` do `index.json`. Conferido: o upsert já agrupa os lotes por conjunto
   de colunas (`groupByColumns`), então linha sem o campo não apaga o valor gravado.
4. Busca remota (`RemoteCatalogSearch`): devolve `thumb_url`.

### NBR Studio (bot)
1. `adaptadores/imagens_externas.py`: acrescentar `"thumbs": ("moviethumb",)` em `"movie"` e `("tvthumb",)`
   em `"tv"` (hoje só há capas, fundos e logos). Conferido: o adaptador já devolve `idioma` (`"00"`/vazio
   viram `None`) e `votos` (= `likes`). Série é buscada pelo **tvdb_id** (`tvdb_id_da_serie`, já existe).
2. Escolha: `pt` → `en` → sem idioma (`None`) → nenhuma. Empate: mais votos.
3. `publicacao/catalogo.py`: grava `thumb_url` em `item_filme` e no item da série, igual ao `trailer_url`
   (o arquivo já tem o reenvio sem o campo quando o backend ainda não conhece a coluna, `unknown_column`;
   generalizar esse reenvio para `thumb_url`).
4. `publicacao/indice.py`: o `index.json` passa a levar `runtime_min` e `certification` (filme) e
   `certification` (série), lidos do `extra`. Hoje o índice não leva nenhum dos dois (0 de 3.207 filmes).
5. **Backfill** (≈ 3.300 títulos, retomável, ≤ 2/s): por título, 1 chamada ao fanart.tv (thumb) e, se faltar
   duração ou classificação, 1 ao TMDB (`runtime` + `release_dates`/`content_ratings` BR). Grava pelo
   `catalog-upsert` e depois publica o índice. Tempo estimado: ~30–50 min. Custo: zero (chaves pessoais).

A thumb fica hospedada no fanart.tv (sem cópia própria). Se o endereço sumir ou o serviço limitar o acesso,
o card cai para backdrop + logo.

### Ordem do deploy
db push → deploy de `catalog-upsert` e `import-index` → bot → backfill + publicar índice → release do app.
O app funciona antes do backfill.

## 5. App

### Dados
1. **Catálogo local sem mudança de esquema:** `CatalogItemEntity` guarda o item inteiro em JSON (`data`).
   `thumb_url` entra só no parser (`CatalogCardResolver`) e em `CatalogIndexSnapshot`; **não sobe a versão**
   do `CatalogDatabase`, então não há recarga completa do catálogo nos aparelhos. Os itens ganham a thumb
   pelo sync incremental: o trigger `private.catalog_track_change` (migration `20261030000100_catalog_sync`)
   compara a linha inteira e atualiza o `changed_at` sozinho, então coluna nova entra no sync sem mudar
   função nenhuma (foi assim com o `trailer_url`). Conferido.
2. `MediaCardUi` ganha `thumbPath` e `logoPath`; `SeriesSummary` ganha `thumbUrl` (`logoUrl` já existe).
3. Modelo comum para trilhas e grade: `HomeCard` = `Movie(MediaCardUi)` | `Series(SeriesSummary)`.
4. URL da thumb: a do fanart sem mudar (1000×562); o Coil reduz para o tamanho do card.
5. **Filtros do perfil (conferido):** o bot já grava `extra.runtime_min` e `extra.certification` no filme e
   `extra.certification` na série (`publicacao/catalogo.py`). O app só não lê: `CatalogIndexSnapshot.movie()`
   ignora esses campos e o `IndexMovie` não os tem. Hoje a duração mínima usa a duração do vídeo do Telegram
   e o filtro Kids usa os detalhes da legenda (`mediaDetailsCache`). Na G-A, passar a ler os dois do `extra`.
   Item sem o campo (títulos antigos vindos só do import-index): duração ausente = mostra (não esconde por
   falta de dado); classificação ausente no perfil Kids = segue a regra atual do `KidsFilter` (gênero).
   **Medido (index.json de 02/12, 3.207 filmes e 102 séries): nenhum item tem `runtime_min` nem
   `certification`.** O `index.json` não leva o `extra`; só as linhas que o backend devolve pelo sync
   incremental trazem (as publicadas pelo bot depois da geração do índice). Ou seja: na prática o app
   **não tem** duração nem classificação para quase todo o acervo. Consequência para a G-A:
   - opção 1: o bot passa a escrever `runtime_min` e `certification` no `index.json` (o dado existe no
     Studio para o que ele publicou; títulos antigos precisam de backfill via TMDB, igual ao da thumb);
   - opção 2: manter a duração mínima e o Kids como hoje (dados do Telegram), aplicados quando o card é
     resolvido — mas aí as trilhas e a grade mostram itens que somem depois, o que quebra o foco.
   **Aprovado em 05/12: opção 1**, no mesmo backfill da thumb. É pré-requisito da G-A (etapa 2).

### ViewModel (`MediaLibraryViewModel`)
- `homeRows: List<HomeRow>` e `homeGrid: List<HomeCard>` no `MediaLibraryUiState`, calculados em
  `computeDispatcher` a partir do índice local + progresso/recomendações.
- Recalcula quando muda o índice, o perfil, o canal ativo ou o filtro Tudo/Filmes/Séries.
- `libraryTab` vira `libraryFilter: ALL | MOVIES | SERIES` (lembrado por perfil).
- Destaque = `recommendations` (até 8); fallback = "Novo no acervo".

### Componentes
| Componente | Onde | Base |
|---|---|---|
| `HomeHeroTv` | TV/tablet | novo; backdrop w1280 + logo + Assistir/Detalhes; ◀ ▶ e troca automática (regra da seção 2) |
| `HomeHeroPhone` | celular | `HorizontalPager` 4:5, pôster w500 + logo, indicador, avanço pausado ao tocar |
| `ContinueWatchingRow` | todos | já existe; capa `thumbPath ?: backdrop + logo ?: frame ?: pôster` |
| `PosterTrackRow` | categorias | já existe; passa a aceitar `HomeCard` (filme ou série) |
| Grade | todos | `LazyMediaGrid` + `LazySeriesGrid` viram uma grade só de `HomeCard` |
| Filtro | topo | o seletor de abas atual (`LibraryTabSelector`) ganha "Tudo" |

### Estrutura da lista
Cada trilha é um **item próprio** da `LazyVerticalGrid` (`span = maxLineSpan`, `key` e `contentType` por
tipo), seguido dos cards da grade na mesma lista. Só as trilhas visíveis ficam compostas. O D-pad desce
da última trilha para a grade como hoje.

### Foco (TV)
- `Modifier.focusRestorer` em cada trilha (existe no Compose UI 1.12.1 fixado): ao voltar, o foco cai no card onde estava.
- O retorno dos Detalhes continua por `detailsReturnTrack`, estendido para as trilhas novas e para séries.
- Menu lateral: entra em "Início" (já corrigido em `85c6040`).

## 6. Desempenho em relação à grade atual

**Estimativas, sem medição.** A medição real é a etapa 7 (mesmo roteiro do PLANO-FLUIDEZ-FIRETV).

| Aspecto | Grade atual | Home única | Efeito esperado |
|---|---|---|---|
| Origem da 1ª tela | página de filmes pelo TDLib | índice local (Room) | 1ª tela sem esperar o Telegram (< 300 ms com o índice em cache) |
| Imagens na 1ª tela (TV 1080p) | ~18 pôsteres | 1 backdrop + 4 thumbs + ~7 pôsteres | ~⅓ menos decodificação no início; o backdrop é a maior textura |
| Itens em memória | até 1.000 cards de filmes | trilhas (≤ 160) + grade do índice (itens leves, imagens sob demanda) | menos objetos de UI; o índice já está em memória hoje para as séries |
| Composição ao rolar | cabeçalho composto como um bloco | só as trilhas visíveis | menos recomposição |
| GPU | 0,4% de quadros lentos na grade | parecida; risco no destaque | troca do backdrop pode gerar pico: por isso a troca automática só com foco no destaque |
| Troca Filmes ↔ Séries | recarrega outra grade | `filter` em memória | instantâneo |

Ressalvas:
- Backdrop do destaque em w1280 na TV, nunca `original`.
- Thumb do fanart (~100–200 KB) é maior que o pôster w342 (~30 KB) na 1ª vez; depois vem do cache de disco.
- Pré-carregar as imagens da próxima trilha quando o foco chega à atual.

## 7. Correções em relação à 1ª versão do plano
- O catálogo local é o `CatalogDatabase` (`ntv2_catalog.db`), não o `AppDatabase`: não precisa de migration
  nem de caso no `AppDatabaseMigrationTest`. E como o item é guardado em JSON, nem a versão sobe.
- `focusRestorer` existe na versão fixada do Compose (1.12.1): usar em vez de lembrar o foco à mão.
- (Corrigido depois) `IndexMappers.kt` existe, em `presentation/viewmodel`: é onde o índice vira `MediaItemSummary`/`SeriesSummary`.
- G1 e A1 do plano de fluidez já estão feitos e publicados (0.12.2); a ressalva foi trocada pela regra da troca automática do destaque.

## 8. Etapas

| # | Etapa | Repo | Depende de |
|---|---|---|---|
| 1 | Migration + `catalog-upsert` + `import-index` com `thumb_url` | ntv2-backend | — |
| 2 | Bot: thumb + `runtime_min`/`certification` no índice + backfill (pré-requisito da G-A) | nbr-studio | 1 |
| 3 | Dados no app: `thumbUrl`/`logoPath` no parser, `MediaCardUi`, `SeriesSummary`; `HomeCard` | ntv2 | contrato de 1 |
| 4 | `homeRows` + `homeGrid` (G-A) + filtro Tudo/Filmes/Séries; duração/Kids lidos do índice; canal sem índice no caminho antigo | ntv2 | 3 (e 2 publicado antes da release) |
| 5 | Lista com trilhas como itens + grade única + `focusRestorer` | ntv2 | 4 |
| 6 | `HomeHeroTv`, `HomeHeroPhone`, capa nova no `ContinueWatchingRow` | ntv2 | 3, 5 |
| 7 | Medir no Fire TV e no S23; ajustar | ntv2 | 6 |
| 8 | Deploy na ordem da seção 4 + backfill | todos | 1–7, com seu OK |

Testes: equivalência de gêneros filme/série, agrupamento por trilha, fallback do destaque, filtro
Tudo/Filmes/Séries, ordem por recência com filmes e séries misturados, escolha da thumb (bot).

## 8.1 Resultado das etapas 1–4 (05/12)

Feito: etapas 1 a 4 (backend 653a5e9, nbr-studio ef78462, app 46f175f e 002cd0c). Da etapa 4 entrou
o `homeGrid` com o filtro Tudo/Filmes/Séries; o `homeRows` (trilhas por gênero) fica para a etapa 5,
que é quem o desenha. Nada foi publicado: deploy do backend e backfill aguardam o OK.

Teste de ponta a ponta no Fire TV (`.bench`): aba Tudo abre por padrão, selo "Série", duração e
classificação vindas do índice, série abre o overlay, filme abre os Detalhes e reproduz (720p).
Erros achados e corrigidos (84b290e e o commit seguinte):
- o foco ao fechar a série, voltar do player ou apertar Início ia para a trilha Recomendados (as
  funções de foco liam a grade paginada, não a exibida);
- a paginação por rolagem continuava pedindo páginas do Telegram na aba Tudo.

Desempenho (mesmo roteiro de teclas, Perfetto, 25 s). A base foi remedida nas mesmas condições
porque o aparelho mudou: o `audioserver` passou a gastar ~6,7 s de CPU nos 25 s (som de clique
das teclas com a saída de áudio fora de standby), contra 0,5 s na medição da seção anterior.

| Build / grade | Quadros > 16,7 ms | > 33 ms | Média / máx. |
|---|---|---|---|
| v0.12.2 (base), Filmes | 8/179 (4,5%) | 2 | 5,6 / 35,9 ms |
| novo, Tudo (capas frias) | 9/174 (5,2%) | 1 | 6,2 / 37,6 ms |
| novo, Tudo (capas em cache) | 5/170 (2,9%) | 0 | 4,4 / 27,1 ms |
| novo, Filmes | 8/175 (4,6%) | 0 | 5,1 / 30,4 ms |

A grade única não piorou a navegação. Os quadros lentos são `draw` esperando a RenderThread
("flush commands"/`dequeueBuffer`), isto é, GPU, como antes. Para voltar aos 0,4% da medição
anterior, medir de novo com o aparelho reiniciado.

## 9. O que foi conferido e o que não foi (05/12)

| Item | Resultado |
|---|---|
| Classificação e duração no índice | Gravadas em `extra` pelo bot, mas **ausentes em 100% do index.json** (3.207 filmes). Precisa de backfill. |
| `changed_at` no backend | **Automático** pelo trigger; coluna nova entra no sync sem mudar função. |
| `import-index` com campo ausente | **Não apaga** (lotes agrupados por colunas). |
| Bot: idioma e votos do fanart | **Já vêm** do adaptador; série usa tvdb_id. Falta só o tipo `thumbs`. |
| Recência de série | **Já existe** (`latestPostId`). |
| Gêneros de série | Levantados: 4 nomes em inglês (TMDB TV); 72 de 102 séries são documentários. "Suspense" = "Thriller". |
| Atraso do índice (risco da G-A) | **Não medido.** |
| Termos e limite da API do fanart.tv | **Não conferidos.** |

## 10. Riscos
- **Índice atrasado (G-A):** filme recém-postado só aparece no próximo índice publicado. Mitigação: o bot já publica o índice ao postar; conferir o atraso real.
- Muitos títulos sem `moviethumb`/`tvthumb`: o fallback backdrop + logo cobre.
- Foco do D-pad entre destaque, trilhas, filtro e grade: é o que mais exige teste no aparelho.
- Séries com poucos episódios no canal aparecem como série completa: o card mostra as temporadas disponíveis.
- Canal sem índice: fica no fluxo antigo; dois caminhos de grade para manter até todo canal ter índice.
