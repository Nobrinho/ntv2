package com.ntv2.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

private val BRAND = com.ntv2.app.core.ui.BrandColors.Accent
private val DESTRUCTIVE = com.ntv2.app.core.ui.BrandColors.Error
private val TEXT = com.ntv2.app.core.ui.BrandColors.TextPrimary // token "text" do protótipo

/**
 * Diálogo de confirmação padronizado do app.
 *
 * - Escurece a tela inteira e prende o foco (Voltar/Esc cancelam; ← / → são consumidos
 *   para o foco não escapar para o conteúdo ao fundo).
 * - Ícone em círculo no topo, título e mensagem centralizados.
 * - Dois botões **empilhados** (confirmar em cima, cancelar embaixo com foco inicial),
 *   largura total, com ícone e forte feedback visual de foco.
 * - [destructive] pinta o acento em vermelho: só para ações que perdem algo (sair da conta, excluir).
 * - [cancelLabel] null: aviso informativo (ou ação obrigatória) com um botão só, que recebe o foco.
 *   Voltar continua chamando [onDismiss].
 * - Textos: título verbo + substantivo ("Sair da conta?") e confirmar repetindo o verbo ("Sair da conta"),
 *   nada de "Sim/Não".
 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String?,
    icon: ImageVector,
    confirmLabel: String,
    confirmIcon: ImageVector,
    cancelLabel: String?,
    cancelIcon: ImageVector?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false
) {
    val accent = if (destructive) DESTRUCTIVE else BRAND
    val hasCancel = cancelLabel != null && cancelIcon != null
    val cancelFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    // Modal: enquanto aberto, recupera o foco se a tela de baixo o tomar (ex.: o diálogo de atualização
    // abre junto com o seletor de perfis/home, que pedem foco ao carregar e o deixavam sem foco).
    val inside = remember { booleanArrayOf(false) }
    // Só nos primeiros ~3 s (quando a tela de baixo ainda carrega e pede foco): sem limite, dois
    // diálogos abertos juntos (sair + atualização) disputariam o foco para sempre.
    LaunchedEffect(Unit) {
        repeat(20) {
            if (!inside[0]) runCatching { (if (hasCancel) cancelFocus else confirmFocus).requestFocus() }
            kotlinx.coroutines.delay(150)
        }
    }

    val tv = rememberAdaptiveLayoutInfo().useTvLayout
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xC7000000))
            // Segura o toque: sem isto ele passava para a tela de baixo.
            .pointerInput(Unit) { detectTapGestures {} }
            .onFocusChanged { inside[0] = it.hasFocus }
            .onPreviewKeyEvent { e ->
                when {
                    e.type == KeyEventType.KeyUp && (e.key == Key.Back || e.key == Key.Escape) -> {
                        onDismiss(); true
                    }
                    // Prende o foco: só navega com ↑ / ↓ entre os botões empilhados.
                    e.type == KeyEventType.KeyDown &&
                        (e.key == Key.DirectionLeft || e.key == Key.DirectionRight) -> true
                    else -> false
                }
            }
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        // Protótipo (36 Sair da conta / TV 16): cartão surface, raio 24 (18 na TV), padding 24 (28 na TV),
        // ícone em círculo de 56, título 20 bold, mensagem 14 com 1,45 de entrelinha, botões em pílula.
        val shape = RoundedCornerShape(if (tv) 18.dp else 24.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(BrandColors.Surface)
                .border(1.dp, BrandColors.BorderSubtle, shape)
                .padding(if (tv) 28.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (tv) 12.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(26.dp))
            }
            Text(
                title,
                style = NbrType.SheetTitle.copy(fontSize = 20.sp, lineHeight = 24.sp),
                color = TEXT,
                textAlign = TextAlign.Center
            )
            if (message != null) {
                Text(
                    message,
                    style = NbrType.Body.copy(lineHeight = 20.sp),
                    color = BrandColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .trapFocus(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DialogButton(
                    label = confirmLabel,
                    icon = confirmIcon,
                    primary = true,
                    accent = accent,
                    destructive = destructive,
                    tv = tv,
                    modifier = Modifier.focusRequester(confirmFocus),
                    onClick = onConfirm
                )
                if (hasCancel) DialogButton(
                    label = cancelLabel!!,
                    icon = cancelIcon!!,
                    primary = false,
                    accent = accent,
                    destructive = false,
                    tv = tv,
                    modifier = Modifier.focusRequester(cancelFocus),
                    onClick = onDismiss
                )
            }
        }
    }
}

/** Botão do diálogo como no protótipo: pílula de 52 dp (44 na TV); confirmar cheio, cancelar neutro. */
@Composable
internal fun DialogButton(
    label: String,
    icon: ImageVector,
    primary: Boolean,
    accent: Color,
    destructive: Boolean,
    tv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = BrandShapes.Pill
    val fill = if (primary) accent else BrandColors.Fill
    val content = when {
        primary && destructive -> Color.White
        primary -> BrandColors.OnCta
        else -> TEXT
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.scale(1.03f) else Modifier)
            .clip(shape)
            .clickable { onClick() }
            .background(fill)
            .border(
                width = if (focused) 2.dp else if (primary) 0.dp else 1.dp,
                color = if (focused) (if (primary) Color.White else BrandColors.Accent) else BrandColors.BorderSubtle,
                shape = shape
            )
            .heightIn(min = if (tv) 44.dp else 52.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // O protótipo não tem ícone nos botões; na TV ele ajuda a ler à distância.
        if (tv) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(label, color = content, style = NbrType.Button)
    }
}
