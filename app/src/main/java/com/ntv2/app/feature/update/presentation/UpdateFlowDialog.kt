package com.ntv2.app.feature.update.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.DialogButton
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo
import com.ntv2.app.core.ui.trapFocus

/** Etapas que o modal mostra; cada uma troca o conteúdo do cartão com fade. */
private enum class Phase { OFFER, PROGRESS, READY, INSTALLING, ERROR }

private fun phaseOf(state: UpdateUiState): Phase? = when (state.stage) {
    UpdateStage.AVAILABLE -> Phase.OFFER
    UpdateStage.WAITING_FOR_DOWNLOAD, UpdateStage.DOWNLOADING, UpdateStage.VERIFYING -> Phase.PROGRESS
    UpdateStage.READY_TO_INSTALL, UpdateStage.PERMISSION_REQUIRED -> Phase.READY
    UpdateStage.INSTALLING -> Phase.INSTALLING
    // Só o erro de um fluxo em andamento (com versão); a falha da checagem automática fica em Configurações.
    UpdateStage.ERROR -> if (state.update != null) Phase.ERROR else null
    else -> null
}

/** O modal de atualização tem algo a mostrar nesse estado (usado para soltar a trava de foco dos perfis). */
fun updateDialogVisible(state: UpdateUiState): Boolean = phaseOf(state) != null

/**
 * Modal único do fluxo de atualização: oferta → baixando (barra e MB) → verificando → pronta →
 * instalando → (o sistema fecha o app). Do download em diante o app fica travado: toque, controle
 * remoto e Voltar não passam para a tela de baixo; só o Cancelar do download (se não for obrigatória).
 */
@Composable
fun UpdateFlowDialog(
    state: UpdateUiState,
    visible: Boolean,
    onDownload: () -> Unit,
    onLater: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onInstallLater: () -> Unit,
    onRetry: () -> Unit,
    onCloseError: () -> Unit
) {
    val phase = phaseOf(state)
    val show = visible && phase != null
    val dismiss: () -> Unit = when (phase) {
        Phase.OFFER -> { { if (!state.mandatory) onLater() } }
        Phase.READY -> { { if (!state.mandatory) onInstallLater() } }
        Phase.ERROR -> { { if (!state.mandatory) onCloseError() } }
        else -> { {} }
    }
    BackHandler(enabled = show) { dismiss() }

    AnimatedVisibility(visible = show, enter = fadeIn(tween(220)), exit = fadeOut(tween(180))) {
        val tv = rememberAdaptiveLayoutInfo().useTvLayout
        val rootFocus = remember { FocusRequester() }
        val buttonFocus = remember { FocusRequester() }
        // Vigia o foco enquanto o modal está aberto: na troca de etapa o botão focado sai junto com o
        // conteúdo antigo (fade) e o foco ficaria em lugar nenhum — na TV o controle não faria mais nada.
        // Também recupera o foco se a tela de baixo o tomar (ela pede foco ao carregar).
        // [0] = foco dentro do modal; [1] = foco parado no fundo do modal (sem botão).
        val inside = remember { booleanArrayOf(false, false) }
        val showing by androidx.compose.runtime.rememberUpdatedState(show)
        LaunchedEffect(Unit) {
            while (showing) {
                if (!inside[0]) {
                    runCatching { buttonFocus.requestFocus() }.onFailure { runCatching { rootFocus.requestFocus() } }
                } else if (inside[1]) {
                    // Etapa nova já tem botão: tira o foco do fundo e põe nele.
                    runCatching { buttonFocus.requestFocus() }
                }
                kotlinx.coroutines.delay(200)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC7000000))
                // Toques fora do cartão não chegam à tela de baixo.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .onFocusChanged { inside[0] = it.hasFocus; inside[1] = it.isFocused }
                .focusRequester(rootFocus)
                .focusable()
                .onPreviewKeyEvent { e ->
                    when {
                        e.key == Key.Back || e.key == Key.Escape -> {
                            if (e.type == KeyEventType.KeyUp) dismiss(); true
                        }
                        // Só ↑/↓ entre os botões empilhados; o resto não sai do modal.
                        e.key == Key.DirectionLeft || e.key == Key.DirectionRight -> true
                        else -> false
                    }
                }
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            val shape = RoundedCornerShape(if (tv) 18.dp else 24.dp)
            AnimatedContent(
                targetState = phase,
                transitionSpec = {
                    (fadeIn(tween(240, delayMillis = 60)) togetherWith fadeOut(tween(160)))
                        .using(SizeTransform(clip = false))
                },
                label = "updatePhase",
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(BrandColors.Surface)
                    .border(1.dp, BrandColors.BorderSubtle, shape)
            ) { p ->
                Column(
                    modifier = Modifier.fillMaxWidth().padding(if (tv) 28.dp else 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (tv) 12.dp else 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (p) {
                        Phase.OFFER -> {
                            val update = state.update
                            val notes = update?.notes?.take(4)?.joinToString("\n") { "• $it" }.orEmpty()
                            Header(
                                NbrIcons.Download,
                                if (state.mandatory) "Atualização necessária" else "Nova versão disponível",
                                buildString {
                                    append("NTV ${update?.versionName.orEmpty()}")
                                    if (notes.isNotBlank()) append("\n\n").append(notes)
                                }
                            )
                            Buttons {
                                DialogButton("Baixar atualização", NbrIcons.Download, true, BrandColors.Accent, false, tv, onDownload, Modifier.focusRequester(buttonFocus))
                                if (!state.mandatory) DialogButton("Agora não", NbrIcons.X, false, BrandColors.Accent, false, tv, onLater)
                            }
                        }
                        Phase.PROGRESS -> {
                            val (title, detail) = when (state.stage) {
                                UpdateStage.WAITING_FOR_DOWNLOAD -> "Aguardando conexão" to "O download começa assim que houver internet."
                                UpdateStage.VERIFYING -> "Verificando segurança" to "Conferindo a assinatura do arquivo baixado."
                                else -> "Baixando atualização" to progressLabel(state)
                            }
                            Header(if (state.stage == UpdateStage.VERIFYING) NbrIcons.ShieldCheck else NbrIcons.Download, title, null)
                            ProgressBar(if (state.stage == UpdateStage.DOWNLOADING) state.progress else null)
                            Text(detail, style = NbrType.Body.copy(fontSize = 13.sp, lineHeight = 18.sp), color = BrandColors.TextSecondary, textAlign = TextAlign.Center)
                            if (!state.mandatory && state.stage != UpdateStage.VERIFYING) Buttons {
                                DialogButton("Cancelar download", NbrIcons.X, false, BrandColors.Accent, false, tv, onCancelDownload, Modifier.focusRequester(buttonFocus))
                            }
                        }
                        Phase.READY -> {
                            Header(
                                NbrIcons.Download,
                                "Atualização pronta",
                                state.message ?: "O download foi validado. Selecione Instalar para atualizar o app."
                            )
                            Buttons {
                                DialogButton("Instalar", NbrIcons.Download, true, BrandColors.Accent, false, tv, onInstall, Modifier.focusRequester(buttonFocus))
                                if (!state.mandatory) DialogButton("Depois", NbrIcons.X, false, BrandColors.Accent, false, tv, onInstallLater)
                            }
                        }
                        Phase.INSTALLING -> {
                            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = BrandColors.Accent, strokeWidth = 3.dp, modifier = Modifier.size(48.dp))
                            }
                            Title("Instalando…")
                            Message("O app vai fechar sozinho para trocar de versão e abrir de novo em seguida. Não desligue o aparelho.")
                        }
                        Phase.ERROR -> {
                            Header(NbrIcons.CircleAlert, "Não deu para atualizar", state.message ?: "Algo deu errado na atualização.", BrandColors.Error)
                            Buttons {
                                DialogButton("Tentar de novo", NbrIcons.RefreshCw, true, BrandColors.Accent, false, tv, onRetry, Modifier.focusRequester(buttonFocus))
                                if (!state.mandatory) DialogButton("Fechar", NbrIcons.X, false, BrandColors.Accent, false, tv, onCloseError)
                            }
                        }
                        null -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(icon: ImageVector, title: String, message: String?, tint: Color = BrandColors.Accent) {
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(tint.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp)) }
    Title(title)
    if (message != null) Message(message)
}

@Composable
private fun Title(text: String) = Text(
    text,
    style = NbrType.SheetTitle.copy(fontSize = 20.sp, lineHeight = 24.sp),
    color = BrandColors.TextPrimary,
    textAlign = TextAlign.Center
)

@Composable
private fun Message(text: String) = Text(
    text,
    style = NbrType.Body.copy(lineHeight = 20.sp),
    color = BrandColors.TextSecondary,
    textAlign = TextAlign.Center
)

@Composable
private fun Buttons(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp).trapFocus(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) { content() }
}

/** Barra com o progresso (animado entre as leituras de 1 s) ou, sem total, um trecho que corre. */
@Composable
private fun ProgressBar(progress: Float?) {
    val track = RoundedCornerShape(50)
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(6.dp).clip(track).background(BrandColors.Fill)
    ) {
        if (progress != null) {
            val shown by animateFloatAsState(progress, tween(900, easing = LinearEasing), label = "updateProgress")
            Box(Modifier.fillMaxHeight().fillMaxWidth(shown).clip(track).background(BrandColors.Accent))
        } else {
            val run by rememberInfiniteTransition(label = "updateIndeterminate").animateFloat(
                initialValue = -0.35f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
                label = "updateRun"
            )
            Box(
                Modifier.fillMaxHeight().width(maxWidth * 0.35f)
                    .offset(x = maxWidth * run).clip(track).background(BrandColors.Accent)
            )
        }
    }
}

private fun progressLabel(state: UpdateUiState): String {
    val total = state.totalBytes
    if (total <= 0L) return "Iniciando…"
    val mb = { b: Long -> "%.1f".format(java.util.Locale("pt", "BR"), b / 1_048_576.0) }
    val pct = ((state.progress ?: 0f) * 100).toInt()
    return "${mb(state.downloadedBytes)} de ${mb(total)} MB · $pct%"
}
