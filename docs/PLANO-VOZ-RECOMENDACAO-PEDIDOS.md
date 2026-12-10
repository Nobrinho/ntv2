# Plano — busca por voz, recomendação e pedidos de mídia

Data: 09/12/2026. Plano, sem código. Envolve o app (ntv2), o backend (ntv2-backend), o painel admin
(`site/admin`) e o NBR Studio.

Ordem sugerida: **1. Pedidos** (o que mais muda para o usuário) → **2. Voz no celular** →
**3. Recomendação** → **4. Voz na TV** → **5. Voz na Fire TV** (depende de teste no aparelho).

---

## 1. Pedidos de mídia

Hoje o usuário já pode **reportar** um título com problema (`submit_report`, tabela `media_reports`, limite
por dia e alerta no Telegram do admin). E o admin já pede **repostagem** ao Studio
(`private.repost_requests`, lida pelo Studio pela Edge Function `repost-requests`). O pedido segue o
mesmo molde: o usuário pede pelo app, o pedido fica no backend, o Studio e o admin leem.

### 1.1 Fluxo no app

1. Entrada em dois lugares:
   - **Busca sem resultado:** botão "Pedir este título", já com o texto da busca.
   - **Menu "Meu" (celular) / trilho (TV):** "Pedidos", com a lista "Meus pedidos" e o botão "Novo pedido".
2. A pessoa escolhe **Filme** ou **Série** e digita o nome (ou fala, ver seção 2).
3. O app busca o nome no **TMDB** e mostra uma lista com pôster, título, título original e ano.
4. A pessoa **seleciona o título certo**. O pedido é feito em cima dessa seleção (`tmdb_id`), não do texto.
5. Antes de enviar, o app confere o catálogo pelo `tmdb_id`:
   - **Filme já no app:** "Já está no NTV" + botão Assistir. Não cria pedido.
   - **Série já no app com todas as temporadas:** idem.
   - **Série no app faltando temporada:** só deixa pedir as temporadas que faltam.
6. Tela de confirmação com o resumo e "Enviar pedido".
7. "Meus pedidos" mostra o andamento: **Aberto**, **Atendido** (com botão Assistir) ou **Recusado**
   (com o motivo).

### 1.2 Regras obrigatórias

| | Filme | Série |
|---|---|---|
| Nome | obrigatório | obrigatório |
| Ano | obrigatório (ano de lançamento) | obrigatório (ano de estreia) |
| Seleção no TMDB | obrigatória (exceto pedido manual) | obrigatória (exceto pedido manual) |
| Temporadas | — | obrigatório escolher: "Todas" ou temporadas específicas |
| Observação | opcional (ex.: "versão dublada", "4K"), até 300 caracteres | opcional, até 300 caracteres |

- Com a seleção do TMDB, **nome e ano vêm preenchidos e não se editam**: a regra fica garantida sem a
  pessoa digitar.
- **Pedido manual** (o título não aparece no TMDB): nome com pelo menos 2 caracteres, ano com 4 dígitos entre
  1900 e o ano seguinte ao atual, tipo (filme/série) e observação obrigatória dizendo onde achar.
- **IMDb:** o IMDb não tem API pública de busca. O que dá para aceitar é colar o link ou o código do
  IMDb (`tt1234567`): o backend acha o título no TMDB pelo endpoint de busca por ID externo do TMDB. Se não
  achar, vira pedido manual com o código do IMDb anexado.
- **Limite:** 5 pedidos por conta a cada 24 h (mesmo esquema do `submit_report`, com trava por usuário).
- **Pedido repetido:** se já existe pedido aberto do mesmo `tmdb_id` (e mesmas temporadas), não cria
  outro: soma **+1 voto** e coloca a pessoa como interessada. O admin vê os mais pedidos primeiro.
- **Perfil infantil:** não faz pedido (o botão não aparece). Decisão a confirmar.
- Toda validação é repetida no backend; o app só ajuda.

### 1.3 Busca no TMDB: pelo backend, não direto do app

A chave do TMDB fica só no Studio hoje. Pôr no APK expõe a chave (qualquer um extrai e usa a cota).
Proposta: Edge Function **`tmdb-search`**:
- exige login (mesma sessão do app);
- recebe `{tipo, texto}` ou `{imdb_id}` e devolve no máximo 10 itens: `tmdb_id`, título, título original,
  ano, pôster, e se já está no catálogo (consulta `catalog_movies`/`catalog_series` pelo `tmdb_id`);
- idioma pt-BR, sem conteúdo adulto;
- limite por usuário (ex.: 30 buscas por hora) e cache curto por texto, para não gastar invocação.
  No app a busca só sai ao confirmar o texto (botão Buscar), não a cada tecla.

Custo: poucas buscas por pedido; cabe na cota grátis das Edge Functions com folga. Segue o plano de
segurança e custo do backend (`PLANO-SEGURANCA-CUSTO.md`).

### 1.4 Backend

- Tabela `public.media_requests` (sem acesso direto do app, como `media_reports`):
  `id`, `kind` (movie/series), `tmdb_id` (nulo no manual), `imdb_id`, `title`, `year`,
  `seasons` (int[]; "Todas" o app expande com as temporadas do TMDB, para o atendimento saber quando terminou), `note`, `status` (open/done/rejected), `reject_reason`,
  `votes`, `created_at`, `done_at`, `ntv_id` (preenchido quando atendido).
- Tabela `media_request_users` (pedido × conta): quem pediu e quem votou; é o que alimenta "Meus pedidos".
- RPCs: `submit_request` (valida regras, limite e duplicado), `my_requests` (lista da conta).
- **Atendimento automático:** um gatilho no `catalog-upsert`: quando entra no catálogo um filme ou
  episódio com o `tmdb_id` de um pedido aberto (e, para série, as temporadas pedidas), o pedido vira
  **Atendido** e guarda o `ntv_id`. Ninguém precisa marcar à mão.
- Aviso ao admin: resumo diário no Telegram, como o dos reports (`send_report_digest`).
- Edge Function `media-requests` para o Studio (mesmo token do `catalog-upsert`, como `repost-requests`):
  listar abertos e marcar recusado com motivo.

### 1.5 Studio e admin

- **Studio:** fila "Pedidos" ordenada por votos, com o `tmdb_id` pronto para a identificação (o
  título já entra identificado quando o arquivo chegar). Botão "Recusar" com motivo.
- **Painel admin (`site/admin`):** aba Pedidos (ver, recusar, reabrir), como a de reports.

### 1.6 Testes

- Backend: regras do `submit_request` (ano fora do intervalo, série sem temporadas, limite, duplicado vira
  voto) e o gatilho de atendimento.
- App: validação do formulário manual e o mapeamento da resposta do `tmdb-search`.
- Aparelho: pedido completo no celular e na TV (teclado do app + voz).

---

## 2. Busca por voz

Hoje não há voz no app. A busca do celular usa o teclado do sistema (`TouchSearchOverlay`). A da TV
usa o teclado próprio do app (`TvSearchOverlay`). O texto reconhecido entra pela mesma ação de busca
(`MediaLibraryAction.SearchChanged`) e serve também para o nome no **pedido** (seção 1).

### 2.1 Celular
- Botão de microfone no campo de busca. Abre o reconhecimento de fala do Android (`RecognizerIntent`), em pt-BR.
- Não pede permissão de microfone: quem grava é o reconhecedor do sistema.
- Sem reconhecedor no aparelho, o botão não aparece.

### 2.2 Android TV / Google TV
- Tecla de microfone no teclado próprio da busca. Ao apertar, o app escuta (`SpeechRecognizer`) e mostra
  o texto parcial no campo. Ícone pulsando enquanto escuta; Voltar cancela.
- Pede a permissão de microfone (`RECORD_AUDIO`) na primeira vez. Se negada, a tecla explica e some.
- No Google TV o botão de microfone do controle abre o Assistente, não o app: por isso a entrada é a
  tecla na tela. Controles que mandam a tecla de busca abrem a busca já escutando.

### 2.3 Fire TV (testar antes)
- A Fire TV costuma não ter o reconhecedor do Google: nesse caso a tecla de microfone não aparece.
- A testar no AFTKM: o teclado do sistema da Fire TV aceita ditado segurando o microfone do controle.
  Se funcionar, a busca ganha "Ditar", que abre o teclado do sistema em vez do teclado do app.
- "Alexa, procura X no NTV" exige integrar o catálogo com a Amazon: fora de alcance para app instalado por
  fora da loja.

### 2.4 Comum
- Limpar o texto falado: tirar "procurar", "buscar", "assistir", "NTV" e ajustar maiúsculas. Com
  teste de unidade.
- Testes no S23, no Fire TV e no emulador Pixel.

---

## 3. Recomendação (adaptada do esquema "NBR Play")

O esquema recebido é de outro produto (vídeos de drone com etiquetas de local e tema). Aqui o catálogo
é de filmes e séries com dados do TMDB. O que existe hoje: `RecommendationEngine` (gêneros; favorito
peso 3, histórico peso 1), trilha "Recomendados para você" na home e "Porque você viu X" nos detalhes.

### 3.1 Fórmula

```
Score (0–100) = 0,60 × Similaridade + 0,25 × Popularidade + 0,15 × Novidade
```

- **Similaridade (60):** gêneros (como hoje) + elenco e diretor (já no catálogo). Peso por sinal:
  favorito +3, terminou +2, abriu +1, **abandonou antes de 10 min −2**. O mais recente vale mais
  (metade do peso a cada 30 dias). Exclui o que já foi visto e o que está na lista.
- **Popularidade (25):** visualizações dos últimos 7 dias (70%) e 30 dias (30%), normalizadas pelo
  mais visto. Com poucos usuários fica instável: misturar com a popularidade/nota do TMDB.
- **Novidade (15):** 100 no dia em que o título entrou no NTV, caindo até 0 em 60 dias.
- **Sessão/continuidade** do esquema original: **fora**. Em série isso já é o "Continuar assistindo" e o
  próximo episódio; em filme já está na similaridade (o mais recente pesa mais).

### 3.2 O que falta de dado
- **Popularidade:** o histórico de cada conta já sobe para o backend (`watch_history`). Um cálculo
  diário (cron no Supabase) soma por título e grava `catalog_popularity` (`ntv_id`, `views_7d`,
  `views_30d`). O histórico guarda o vídeo (`media_id` = canal + mensagem), então precisa ligar ao título,
  como o `catalog_ntv_for_media` dos reports já faz. Só números somados, sem dado de quem viu.
- **Data de entrada no NTV:** o app não recebe hoje; mandar `created_at` na linha do catálogo.

### 3.3 Fileiras da home
1. Continuar assistindo — já existe, por progresso, sem score.
2. Recomendados para você — já existe; passa a usar o Score.
3. **Em alta no NTV** — nova (depende da popularidade).
4. **Novos no NTV** — nova (depende da data de entrada).
5. Descubra algo diferente — 1–2 títulos de gênero que a pessoa ainda não viu. Baixa prioridade.

- **Sem histórico** (perfil novo): Em alta + Novos + um título de cada gênero. Depois de 3 títulos
  vistos, a fileira 2 aparece.
- **Por perfil**, e o perfil infantil só recebe títulos da classificação permitida.
- O cálculo fica no aparelho, como hoje (catálogo e histórico já estão lá; custo zero de servidor). Só a
  popularidade vem do backend, uma vez por dia.
- "Quem viu X também viu Y": fase 2, quando houver volume de usuários.

### 3.4 Testes
- `RecommendationEngine`: abandono reduz, recente pesa mais, popularidade desempata, perfil infantil filtra.

---

## Decisões em aberto
- Limite de pedidos por dia (proposto: 5) e se o perfil infantil pode pedir (proposto: não).
- Pesos da recomendação (proposto: 60/25/15).
- Fire TV: depende do teste do ditado no aparelho.
