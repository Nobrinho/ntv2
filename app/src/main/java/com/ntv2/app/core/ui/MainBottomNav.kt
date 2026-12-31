package com.ntv2.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.tour.TourTarget
import com.ntv2.app.core.ui.tour.tourTarget

/** Altura da pílula flutuante do protótipo (tab bar), sem a área das teclas de navegação. */
private val BarHeight = 60.dp
/** Distância da pílula ao fundo (acima da barra de navegação) e às laterais. */
private val BarBottomGap = 12.dp
private val BarSideGap = 16.dp
/** Largura máxima por aba: no celular a pílula ocupa a largura; em tela larga fica compacta. */
private val TabMaxWidth = 84.dp

/**
 * Reserva o espaço da barra (pílula + margem + teclas de navegação) para o conteúdo da tela
 * não ficar atrás dela, sem número fixo em cada tela.
 */
fun Modifier.reserveMainBottomNav(): Modifier =
    this.padding(bottom = BarHeight + BarBottomGap).navigationBarsPadding()

/**
 * Mesma reserva de [reserveMainBottomNav], em dp, para usar como padding de conteúdo de listas:
 * o conteúdo rola por trás da pílula translúcida (como no protótipo) e o último item ainda fica visível.
 */
@Composable
fun mainBottomNavReserve(): Dp =
    BarHeight + BarBottomGap + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

enum class MainTab {
    Library,
    MyStuff,
    Settings
}

/** Tab bar do protótipo: pílula flutuante de 60 dp, fundo #151A22EE, borda sutil, sombra, padding 6. */
@Composable
fun MainBottomNav(
    selected: MainTab,
    onLibrary: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    // "Meu" (histórico/personalização): só aparece quando a tela fornece a ação.
    onMyStuff: (() -> Unit)? = null
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = BarSideGap, end = BarSideGap, bottom = BarBottomGap),
        // Tablet/tela larga: pílula compacta no centro (como a Netflix), sem cobrir a fileira de baixo.
        contentAlignment = Alignment.BottomCenter
    ) {
        // Abas visíveis, na ordem (Busca/Meu só quando a tela fornece a ação).
        val tabs = buildList {
            add(Triple(MainTab.Library, NbrIcons.Clapperboard to "Biblioteca", onLibrary))
            if (onMyStuff != null) add(Triple(MainTab.MyStuff, NbrIcons.Heart to "Meu", onMyStuff))
            if (onSearch != null) add(Triple(null, NbrIcons.Search to "Busca", onSearch))
            add(Triple(MainTab.Settings, NbrIcons.Settings to "Config", onSettings))
        }
        val selectedIndex = tabs.indexOfFirst { it.first == selected }
        val grain = rememberGrainBrush()
        val motion = motionEnabled()
        // Vidro escuro (sem desfoque real do conteúdo de trás): fundo translúcido + luz especular no topo,
        // borda de vidro (fio de luz em cima, ciano sutil descendo) e grão de filme.
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = TabMaxWidth * tabs.size + 12.dp)
                .fillMaxWidth()
                .height(BarHeight)
                // Sombra do protótipo: #00000066, y 6, blur 20.
                .shadow(14.dp, BrandShapes.Pill, ambientColor = Color(0x66000000), spotColor = Color(0x66000000))
                .clip(BrandShapes.Pill)
                // 80%: deixa o conteúdo aparecer de leve sem competir com os rótulos (contraste).
                .background(Color(0xCC151A22))
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                            center = Offset(size.width * 0.5f, -size.height * 0.2f),
                            radius = size.width * 0.55f
                        )
                    )
                    drawRect(grain, alpha = 0.05f)
                }
                .border(
                    1.dp,
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.30f),
                        0.45f to BrandColors.Accent.copy(alpha = 0.16f),
                        1f to Color.White.copy(alpha = 0.06f)
                    ),
                    BrandShapes.Pill
                )
                .padding(6.dp)
        ) {
            val itemWidth = maxWidth / tabs.size
            // Pílula deslizante: o destaque da aba ativa corre até a nova aba (300 ms ease-out).
            val pillX by androidx.compose.animation.core.animateDpAsState(
                itemWidth * selectedIndex.coerceAtLeast(0),
                if (motion) androidx.compose.animation.core.tween(Motion.In, easing = Motion.EaseOut)
                else androidx.compose.animation.core.snap(),
                label = "navPill"
            )
            if (selectedIndex >= 0) {
                Box(
                    Modifier
                        .offset { androidx.compose.ui.unit.IntOffset(pillX.roundToPx(), 0) }
                        .width(itemWidth)
                        .fillMaxHeight()
                        .clip(BrandShapes.Pill)
                        .background(Color(0x2266D9FF))
                        .border(1.dp, BrandColors.Accent.copy(alpha = 0.22f), BrandShapes.Pill)
                )
            }
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEach { (tab, iconLabel, onClick) ->
                    val target = when (tab) {
                        null -> TourTarget.Search
                        MainTab.MyStuff -> TourTarget.MyList
                        MainTab.Settings -> TourTarget.Config
                        else -> null
                    }
                    // O tour destaca a barra da Biblioteca; nas outras telas a mesma barra não conta.
                    val tour = if (target != null) Modifier.tourTarget(target, selected == MainTab.Library) else Modifier
                    MainBottomNavItem(iconLabel.first, iconLabel.second, tab != null && tab == selected, Modifier.weight(1f).then(tour), onClick)
                }
            }
        }
    }
}

@Composable
private fun MainBottomNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val content = if (selected) BrandColors.Accent else BrandColors.TextMuted
    // O fundo da aba ativa é a pílula deslizante desenhada atrás (em MainBottomNav).
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(BrandShapes.Pill)
            .clickable(role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        Text(label, style = if (selected) NbrType.Tab.copy(fontWeight = FontWeight.SemiBold) else NbrType.Tab, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
