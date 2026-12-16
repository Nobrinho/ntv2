package com.ntv2.app.feature.profiles.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.ntv2.app.core.backend.notifications.AppNotification
import com.ntv2.app.core.backend.notifications.NotificationKind
import com.ntv2.app.core.backend.notifications.titleRef
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.BrandShapes
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.initialKeyFocus
import com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo
import com.ntv2.app.core.ui.trapFocus

/** Bolinha vermelha de "tem novidade" (sem número): no ícone do perfil e em "Avisos". */
@Composable
fun UnreadDot(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(BrandColors.Background)
            .padding(1.5.dp)
            .clip(CircleShape)
            .background(BrandColors.Error)
            .semantics { contentDescription = "Avisos não lidos" }
    )
}

/** Ícone e cor de cada tipo; tipo desconhecido (versão antiga do app) usa o sino. */
private fun NotificationKind.look(): Pair<ImageVector, Color> = when (this) {
    NotificationKind.RequestDone -> NbrIcons.CircleCheck to BrandColors.Success
    NotificationKind.RequestRejected -> NbrIcons.CircleX to BrandColors.Error
    NotificationKind.ReportResolved -> NbrIcons.ShieldCheck to BrandColors.Success
    NotificationKind.ReportClosed -> NbrIcons.Flag to BrandColors.TextSecondary
    NotificationKind.PaymentApproved -> NbrIcons.Crown to BrandColors.Violet
    NotificationKind.PaymentRefunded -> NbrIcons.Receipt to BrandColors.Warning
    NotificationKind.AdminMessage -> NbrIcons.MessageSquareWarning to BrandColors.Accent
    NotificationKind.Other -> NbrIcons.Bell to BrandColors.TextSecondary
}

/**
 * Caixa de avisos da conta (aberta por "Avisos" no painel do perfil). Ao abrir, atualiza e marca tudo
 * como lido ([onOpened]); os que eram novos continuam destacados enquanto a tela estiver aberta.
 */
@Composable
fun NotificationsOverlay(
    items: List<AppNotification>,
    onOpened: suspend () -> Unit,
    onClose: () -> Unit,
    /** Aviso com título (`m_`/`s_`): recebe o `ntv_id` para abrir os Detalhes. */
    onOpenTitle: (String) -> Unit = {}
) {
    BackHandler { onClose() }
    val adaptive = rememberAdaptiveLayoutInfo()
    val tv = adaptive.useTvLayout
    // Lidos quando a tela abriu: o resto (inclusive o que chegar com ela aberta) aparece como novo.
    val readAtOpen = remember { items.filter { it.read }.map { it.id }.toSet() }
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { closeFocus.requestFocus() }
        onOpened()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(BrandColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .initialKeyFocus(closeFocus)
            .trapFocus()
            .clickable(enabled = false) {}, // bloqueia toques na tela de baixo
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .padding(horizontal = if (tv) adaptive.tvSafeHorizontal else 16.dp, vertical = if (tv) adaptive.tvSafeVertical else 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                com.ntv2.app.core.ui.FocusSurface(Modifier.focusRequester(closeFocus), onClick = onClose, shape = BrandShapes.Pill, padding = PaddingValues(10.dp)) {
                    Icon(NbrIcons.ArrowLeft, contentDescription = "Voltar", tint = BrandColors.TextPrimary, modifier = Modifier.size(22.dp))
                }
                Text("Avisos", style = NbrType.PageTitle, color = BrandColors.TextPrimary)
            }
            if (items.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(NbrIcons.Bell, contentDescription = null, tint = BrandColors.TextMuted, modifier = Modifier.size(40.dp))
                    Text("Nenhum aviso por enquanto", style = NbrType.ItemTitle, color = BrandColors.TextPrimary)
                    Text(
                        "Respostas aos seus pedidos, denúncias e pagamentos aparecem aqui.",
                        style = NbrType.Secondary, color = BrandColors.TextMuted, textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(items, key = { it.id }) { n -> NotificationRow(n, isNew = n.id !in readAtOpen, onOpenTitle) }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(n: AppNotification, isNew: Boolean, onOpenTitle: (String) -> Unit) {
    val (icon, tint) = NotificationKind.of(n.kind).look()
    // Sempre focável (o D-pad percorre a lista e ela rola junto); só o aviso de um título abre algo.
    val titleRef = n.titleRef()
    com.ntv2.app.core.ui.FocusSurface(Modifier.fillMaxWidth(), onClick = { titleRef?.let(onOpenTitle) },shape = BrandShapes.Lg, padding = PaddingValues(14.dp),
        background = if (isNew) BrandColors.Accent.copy(alpha = 0.06f) else BrandColors.Fill) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(n.title, style = NbrType.ItemTitle, color = BrandColors.TextPrimary)
                n.body?.let { Text(it, style = NbrType.Body, color = BrandColors.TextSecondary) }
                relativeDate(n.createdAtIso)?.let { Text(it, style = NbrType.Caption, color = BrandColors.TextMuted) }
            }
            if (isNew) UnreadDot(Modifier.padding(top = 4.dp))
        }
    }
}

/** "Agora", "Há 5 min", "Há 3 h", "Ontem", "Há 4 dias" ou a data (dd/mm/aaaa). */
internal fun relativeDate(iso: String?, nowMs: Long = System.currentTimeMillis()): String? {
    val ms = iso?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: return null
    val min = (nowMs - ms) / 60_000L
    return when {
        min < 1 -> "Agora"
        min < 60 -> "Há $min min"
        min < 24 * 60 -> "Há ${min / 60} h"
        min < 48 * 60 -> "Ontem"
        min < 7 * 24 * 60 -> "Há ${min / (24 * 60)} dias"
        else -> java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")
            .format(java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()))
    }
}
