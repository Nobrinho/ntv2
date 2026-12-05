# Plano de fluidez no Fire TV (05/12/2026)

Alvo: Fire TV AFTKM (Fire OS, API 30, 1920x1080 a 59,94 Hz). O teste usou o build `com.ntv2.app.bench`.

## O que foi medido

Gravei 25 s de navegação com o D-pad na Biblioteca, com trace Perfetto e vídeo da tela ao mesmo tempo.

| Métrica | Valor |
|---|---|
| Quadros | 160 |
| Acima de 16,7 ms (perdem o vsync) | 55 (34%) |
| Acima de 33 ms (2+ vsyncs perdidos) | 44 (27%) |
| Média / máximo | 15,5 ms / 53 ms |
| RenderThread DrawFrame (média) | 21,7 ms |
| queueBuffer/eglSwap (média) | 23 ms |
| dequeueBuffer (média) | 9 ms |
| Record View#draw na thread principal | ~1,5 ms |

**Conclusão: o gargalo é a GPU, não o Compose.** Recomposição, layout e gravação da UI custam pouco. O custo está na pintura: cada quadro repinta a janela inteira (1920x1080), e o que pesa é a área de tela cheia com gradientes e transparência. Os uploads de textura das capas (até 22 ms) aparecem como picos extras.

## Causa 1: o fundo `brandMeshBackdrop` (maior suspeito)

`core/ui/BrandMeshBackdrop.kt` desenha em toda a tela, **em todos os quadros**:
- 4 `drawCircle` com `radialGradient` de raio entre 0,5 e 0,62 da maior dimensão. Cada um cobre quase a tela toda, com blending.
- um `drawRect` de tela cheia com o shader de grão 128x128 repetido, com alpha 0,06.

Na TV a animação fica desligada, mas isso não ajuda: o HWUI repinta a janela a cada quadro de foco ou rolagem, então são ~6 passes de tela cheia por quadro. A GPU do AFTKM (MT8695) não aguenta isso a 60 Hz.

Alternativas (da mais barata para a mais trabalhosa):
- **G1. Pré-renderizar o fundo num bitmap 1x** (`drawWithCache` + `ImageBitmap` desenhado só quando o tamanho muda). Passa a ser 1 blit opaco por quadro. O visual fica idêntico. **Recomendado.**
- G2. Mesma coisa, mas em resolução reduzida (ex.: 960x540) e escalado: o gradiente é suave, então a perda não aparece, e o blit fica mais leve ainda.
- G3. Pôr o bitmap como background da janela (`window.setBackgroundDrawable`). O Compose deixa de desenhar o fundo. É o mais barato, mas aplica-se ao app todo.
- G4. Na TV, tirar só o grão (1 pass a menos). É paliativo: sozinho não resolve.

## Causa 2: o anel de foco (`core/ui/FocusGlide.kt`)

Como funciona hoje: um overlay em tela cheia desenha o anel. A posição do card focado chega por `onGloballyPositioned` e vira estado (`live`), lido no draw do overlay. O anel desliza de `from` até `live` em 160 ms e infla pela escala do card.

Efeitos estranhos e causa provável:
1. **O anel atrasa um quadro e "escorrega" na rolagem.** `onGloballyPositioned` roda depois do layout, e a escrita no estado só aparece no quadro seguinte. Durante a rolagem da grade, o card anda e o anel vem atrás (no vídeo, o anel fica deslocado do card em quadros de rolagem).
2. **Deslize misturado com rolagem.** Quando o foco muda e a lista rola junto, `from` é a posição antiga em tela e `live` se move a cada quadro: o anel faz uma curva em vez de ir reto.
3. **Escala dessincronizada.** O anel infla pela escala final (1,07) na hora, enquanto o card ainda está animando a escala. Por alguns quadros o anel fica maior que o card.
4. **O anel não respeita o clip da lista.** Como é overlay de tela cheia, pode aparecer por cima do header ou do rail enquanto o card está saindo da área visível.
5. **Dois anéis possíveis.** O `MediaGrid` tem anel próprio quando a tela não fornece um, e os overlays de detalhes reaproveitam o da tela de baixo. Na troca entre eles, o anel pode piscar ou saltar.
6. **Custo.** O overlay é uma camada de tela cheia: mais um pass de blending por quadro (pequeno perto do fundo, mas soma).

Alternativas:
- **A1. Anel desenhado no próprio card** (`drawWithContent` + borda animada pelo estado de foco, dentro do `graphicsLayer` de escala do card). Sem overlay, sem estado global e sem atraso: o anel anda colado ao card, respeita o clip da lista e escala junto. Perde o "deslize" entre cards (troca por fade/scale de 120 ms, que é o padrão das UIs de TV). **Recomendado:** elimina os efeitos 1 a 6 de uma vez e é o mais barato.
- A2. Manter o overlay deslizante, mas corrigir: ler as coordenadas sob demanda no draw (`LayoutCoordinates` guardadas fora de estado, com `localPositionOf` calculado no draw), clip do anel à área da lista e escala do anel lida da mesma animação do card. Mantém o deslize, mas é mais código e continua com o pass de tela cheia. Resolve 1, 3 e 4. O 2 só melhora se o deslize for desligado durante a rolagem.
- A3. Híbrido: A1 como padrão; deslize só entre cards da mesma fileira sem rolagem. Mais complexo, e o ganho visual é pequeno.
- A4. Só desligar o deslize na TV (`FOCUS_ANIM_MS = 0` quando `useTvLayout`). É a correção de uma linha, mas continua com o atraso de 1 quadro (efeito 1) e o pass extra.

## Causa 3: capas (picos de upload de textura)

- **C1. Tamanho exato da capa** no Coil (`size` do card, ~240x360 já é bom; garantir que nada decodifica maior) e `allowHardware(true)` (bitmap de hardware: o upload sai do quadro). Verificar se está ligado.
- C2. Pré-carregar a próxima fileira/página (`ImageRequest` com `enqueue` ao chegar perto do fim da grade).
- C3. `Bitmap.prepareToDraw()` antecipado em background para capas já em cache.

## Causa 4: custos menores por card

- **M1.** `CardLoading.kt:291` cria uma camada `ModulateAlpha` por card. Trocar pelo alpha na cor desenhada, sem camada offscreen.
- M2. Gradientes de legenda nos cards: usar `drawWithCache` para o `Brush` (cria uma vez por tamanho).
- M3. Ativar `Baseline Profile` para a navegação da Biblioteca (reduz o jank de JIT nas primeiras rolagens). O módulo de benchmark e a geração exigem setup novo.

## Ordem sugerida

1. G1 (fundo em bitmap) + A1 (anel no card). São as duas maiores causas visíveis.
2. Medir de novo no Fire TV com o mesmo roteiro (meta: menos de 5% dos quadros acima de 16,7 ms).
3. C1 e M1.
4. Se ainda houver jank: C2, M2 e depois M3.

Nada aqui exige subir Compose, Navigation, DataStore, Cast ou MediaRouter. Nada remove item ou informação da UI. A1 troca o efeito de deslize do anel por um efeito no próprio card: é uma mudança visual que precisa da sua aprovação.

## Resultado após G1 + A1 (mesma grade, mesmo roteiro de teclas)

| | Antes | Depois |
|---|---|---|
| Quadros > 16,7 ms | 55/160 (34%) | 1/266 (0,4%) |
| Quadros > 33 ms | 44/160 (27%) | 0 |
| Média / máximo | 15,5 / 53 ms | 3,4 / 20 ms |
| Upload de capa mais lento | 22 ms | 7 ms |

C1 e M1 descartados com base no trace:
- C1: as capas usam RGB_565 de propósito (memória). Bitmap de hardware exige ARGB_8888 (o dobro) e o upload já não causa quadro perdido: os 22 ms de antes eram a GPU ocupada com o fundo.
- M1: `CompositingStrategy.ModulateAlpha` já é a forma sem camada offscreen; não há o que tirar.
