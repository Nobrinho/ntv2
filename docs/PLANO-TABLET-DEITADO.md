# Plano: tablet deitado = layout da TV + barra inferior do celular

05/12/2026. Decisão do usuário: com o tablet deitado, o **conteúdo** usa o layout da TV (grade, destaque,
trilhas, medidas e tipografia de TV), mas a **navegação** é a barra inferior do celular (`MainBottomNav`),
não o menu lateral (`NavRail`). Fecha o item em aberto do `PLANO-HOME-LAYOUT.md` (seção 8).

## 1. Situação hoje

- `AdaptiveLayoutInfo.useTvLayout = isTv || (largura ≥ 840 && deitado)`. Um tablet deitado ganha tudo da TV
  de uma vez: medidas, menu lateral, área segura de overscan (5% nas bordas), regras de foco do D-pad e
  ausência dos gestos de toque (puxar para atualizar, por exemplo).
- `useTvLayout` aparece 152 vezes em 21 arquivos. Ele mistura quatro decisões diferentes, e é isso que
  impede trocar só a navegação:

| Decisão | Exemplo no código | Tablet deitado deve |
|---|---|---|
| A. Medidas e visual (colunas, espaçamentos, tipografia, título sob o card) | `MediaLibraryScreen.kt:664-687`, `BrandTheme.kt:211`, `ContinueWatchingRow`, `MyStuffComponents` | seguir a TV |
| B. Navegação (menu lateral × barra inferior, reserva de espaço da barra) | `MediaLibraryScreen.kt:506/662/890`, `SettingsScreen.kt:309/354/381` | seguir o celular |
| C. Área segura de overscan | `MediaLibraryScreen.kt:552` (`tvSafeHorizontal/Vertical`) | não usar (tablet não tem overscan); usar os insets do sistema |
| D. Interação (toque × D-pad): puxar para atualizar, chip do canal clicável, foco de reserva no menu lateral | `MediaLibraryScreen.kt:561/704/711/753/827` | seguir o celular (toque) |

`App.kt:34` aplica o padding da barra de navegação do sistema no app inteiro quando é tablet com layout de
TV. Na implementação (etapa 2) ele **ficou como está**: ao consumir os insets ali, a pílula inferior não
reserva o espaço de novo (sem duplicar). Efeito colateral: um pouco de espaço a mais no fim das listas.

## 2. Mudança: separar as decisões em `AdaptiveLayoutInfo`

```kotlin
val useTvLayout: Boolean      // A — sem mudança: isTv || (isExpanded && !isPortrait)
val useNavRail: Boolean get() = isTv            // B — menu lateral só na TV de verdade
val useBottomNav: Boolean get() = !useNavRail   // B — celular, tablet em pé e tablet deitado
val useOverscanSafeArea: Boolean get() = isTv   // C
val touchFirst: Boolean get() = !isTv           // D — gestos de toque e alvos clicáveis
```

- Tablet deitado com teclado ou controle USB (`hasKeyNavigation`) continua com a barra inferior: ela é
  alcançável pelo D-pad (▼ no fim do conteúdo). Sem caso especial.
- Nada muda para TV (todas as flags = comportamento atual) nem para celular/tablet em pé
  (`useTvLayout = false` já implica barra inferior e toque).

Regra para o resto do código: cada uso de `useTvLayout` é reclassificado em A, B, C ou D. A continua
`useTvLayout`; B passa a `useNavRail`/`useBottomNav`; C passa a `useOverscanSafeArea`; D passa a `touchFirst`
(ou `!useNavRail` quando o motivo é "o menu lateral não existe").

## 3. Como fica cada tela no tablet deitado

Base: 1280×800 dp (Galaxy Tab S) a 1194×834 dp (iPad-like). Barra inferior: pílula de 60 dp + 12 dp + insets.

```
┌──────────────────────────────────────────────────────────────┐
│ Biblioteca      Tudo | Filmes | Séries         [NBRlib ▾] (V)│  status bar acima (insets)
│ ┌──────────────────────────────────────────────────────────┐ │
│ │ DESTAQUE 240 dp (versão toque: ‹ ›, Assistir, Detalhes)   │ │
│ └──────────────────────────────────────────────────────────┘ │
│ Continuar assistindo   [16:9][16:9][16:9][16:9][16:9 …       │
│ Novo no acervo          [2:3][2:3][2:3][2:3][2:3][2:3][…     │
│ … até 6 gêneros · Todos os títulos (grade de TV)             │
│        ╭──────────────────────────────────────────╮          │
│        │  Início   Minha lista   Canais   Config  │          │  MainBottomNav (pílula)
│        ╰──────────────────────────────────────────╯          │
└──────────────────────────────────────────────────────────────┘
```

| Item | Tablet deitado |
|---|---|
| Navegação | `MainBottomNav`, mesmas abas do celular; o conteúdo rola por trás e reserva `mainBottomNavReserve()` no fim |
| Margens | 24 dp nas laterais (sem os 5% de overscan); topo = `statusBarsPadding()` |
| Largura útil | a do menu lateral volta para o conteúdo: a grade de TV calcula colunas pela largura, ganha ~1 coluna |
| Grade, trilhas, Continuar, tipografia | iguais à TV |
| Destaque | `HomeHeroTv` com `touch = true`: mostra os botões **Assistir** e **Detalhes** e setas ‹ › tocáveis; deslizar troca o item. O foco único (seção 4 do plano da home) é só para D-pad: no toque não há conflito de setas |
| Troca automática do destaque | igual ao celular: a cada 6 s, pausa ao tocar e por 10 s depois; desligada com animações desligadas |
| Puxar para atualizar | sim (hoje desligado por ser layout de TV) |
| Chip do canal no cabeçalho | clicável, abre o seletor (como no celular) |
| Busca | aba/ícone do celular (o menu lateral não existe) |
| Detalhes, série, player | overlays de TV como hoje; botão Voltar do sistema fecha |
| Fundo `brandMeshBackdrop` | bitmap estático (como na TV); sem animação contínua |
| Voltar na Biblioteca | comportamento do celular (sai/minimiza), não o diálogo "Fechar o aplicativo?" da TV |

## 4. Desempenho

- Tablets são bem mais fortes que o AFTKM; o risco é só de regressão no Fire TV ao mexer nas flags.
- Medida de segurança: a TV não muda de comportamento (as novas flags são iguais a `useTvLayout` quando
  `isTv`). Medir o Fire TV em A/B (mesmo método do `PLANO-HOME-LAYOUT.md`, seção 6) depois da etapa 2.
- A pílula translúcida da barra inferior sobre a grade é uma camada com mistura a mais por quadro; no
  tablet não pesa, e na TV ela não existe.

## 5. Etapas

| # | Etapa | Pronto quando |
|---|---|---|
| 1 | Flags novas em `AdaptiveLayoutInfo` + testes puros da regra (TV, celular, tablet em pé, tablet deitado, tablet com teclado) | testes passam; nenhum uso trocado ainda |
| 2 | Reclassificar os usos de `useTvLayout` em A/B/C/D, arquivo por arquivo (21 arquivos); `App.kt:34` mantido (ver seção 1) | TV idêntica (A/B no Fire TV); celular idêntico |
| 3 | Biblioteca e Configurações com `MainBottomNav` no tablet deitado; foco de reserva sem o menu lateral (cai no seletor Tudo/Filmes/Séries) | navegação completa por toque no tablet deitado |
| 4 | Destaque com variante de toque (entra junto com a etapa 4 do `PLANO-HOME-LAYOUT.md`) | botões + deslizar no tablet; D-pad inalterado na TV |
| 5 | Teste de tela: AVD de tablet (criar um Pixel Tablet ARM; o Pixel_10a é celular e deitado não chega a 840 dp) nos dois sentidos, girando com a tela aberta | sem perder o estado ao girar (aba, rolagem, overlay aberto) |

## 6. Riscos

- **Girar o tablet** troca menu inferior ↔ layout de TV no meio do uso: foco e posição de rolagem precisam
  sobreviver (os `rememberSaveable` e `lastFocusedCard` atuais cobrem a grade; conferir os overlays).
- **Reclassificação errada** de um uso de `useTvLayout` muda a TV sem querer. Mitigação: etapa 2 sem nenhuma
  mudança visual intencional e conferência por captura de tela da TV antes/depois.
- Teclado físico no tablet deitado: a barra inferior precisa receber foco por ▼ no fim da lista; testar.
