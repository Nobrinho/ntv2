package com.ntv2.app.core.ui.tour

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay

/** Botões e áreas que o tour destaca; cada um é marcado na tela com [tourTarget]. */
enum class TourTarget {
    Channel, Profile, ManageProfiles, Requests, Notifications, Search, MyList, Refresh, Config,
    Index, ChannelSelection, HowTo, ContinueCard, DetailFavorite, DetailReport, Episode
}

/** Tela em que o passo acontece: ao chegar nele, a navegação leva o app até lá. */
enum class TourPlace { Home, ProfileMenu, Settings }

/** Dicas mostradas na primeira vez em cada tela. */
enum class TourTip { Movie, Series, ContinueWatching }

data class TourStep(
    val target: TourTarget,
    val title: String,
    val body: String,
    /** null = dica: fica na tela atual. */
    val place: TourPlace? = null,
    /** O botão destacado abre a tela do passo seguinte. */
    val opens: Boolean = false,
    /** Balão ao lado do alvo (menus verticais), para não cobrir os itens vizinhos. */
    val beside: Boolean = false,
    /** O próprio botão se mostra focado (menu lateral): sem a borda do tour. */
    val ownFocus: Boolean = false
)

/** Tour principal. Os nomes entre aspas são os dos botões reais: ao renomear um botão, atualizar aqui. */
internal fun mainTourSteps(isTv: Boolean, requests: Boolean, notifications: Boolean): List<TourStep> = listOfNotNull(
    TourStep(TourTarget.Channel, "Canal", "Mostra o canal aberto. Selecione aqui para trocar.", TourPlace.Home),
    TourStep(
        TourTarget.Profile, "Seu perfil", "Aqui você troca de perfil, faz pedidos e vê os avisos.",
        TourPlace.Home, opens = true
    ),
    TourStep(
        TourTarget.ManageProfiles, "Gerenciar perfis",
        "Crie um perfil para cada pessoa, com PIN se quiser. O infantil mostra só o que a idade permite.",
        TourPlace.ProfileMenu, beside = true
    ),
    TourStep(
        TourTarget.Requests, "Pedidos", "Não achou um filme ou série? Peça por aqui.",
        TourPlace.ProfileMenu, beside = true
    ).takeIf { requests },
    TourStep(
        TourTarget.Notifications, "Avisos", "As respostas dos seus pedidos e reportes chegam aqui.",
        TourPlace.ProfileMenu, beside = true
    ).takeIf { notifications },
    TourStep(
        TourTarget.Search, "Busca", "Procure pelo nome ou use os filtros de tipo e gênero.",
        TourPlace.Home, beside = isTv, ownFocus = isTv
    ),
    TourStep(
        TourTarget.MyList, if (isTv) "Minha lista" else "Meu",
        if (isTv) "Os títulos que você salvou e o seu histórico." else "O que você está assistindo, os títulos salvos e o histórico.",
        TourPlace.Home, beside = isTv, ownFocus = isTv
    ),
    TourStep(
        TourTarget.Refresh, "Atualizar",
        if (isTv) "Busca os vídeos novos do canal aberto e o índice do NBRlib."
        else "Puxe esta área para baixo para buscar os vídeos novos do canal aberto e o índice do NBRlib.",
        TourPlace.Home, beside = isTv, ownFocus = isTv
    ),
    TourStep(
        TourTarget.Config, "Configurações", "Canais, índice, aparência e atualizações do app.",
        TourPlace.Home, opens = true, beside = isTv, ownFocus = isTv
    ),
    TourStep(
        TourTarget.ChannelSelection, "Seleção de canais", "Adicione ou tire canais do app.", TourPlace.Settings
    ),
    TourStep(
        TourTarget.Index, "Índice de filmes e séries",
        "Organiza os filmes e séries do canal NBRlib. Os outros canais funcionam sem ele.", TourPlace.Settings
    ),
    TourStep(TourTarget.HowTo, "Como usar o app", "Para rever este tour, é só voltar aqui.", TourPlace.Settings)
)

/** [tapPlays] = tocar no episódio já reproduz (tablet deitado); no celular ele abre os detalhes. */
internal fun tipSteps(tip: TourTip, isTv: Boolean, tapPlays: Boolean): List<TourStep> = when (tip) {
    TourTip.Movie -> listOf(
        TourStep(TourTarget.DetailFavorite, "Minha lista", "Salve o título para achar depois."),
        TourStep(TourTarget.DetailReport, "Reportar problema", "Vídeo trocado, sem áudio ou que não abre? Avise por aqui.")
    )
    TourTip.Series -> listOf(
        TourStep(
            TourTarget.Episode, "Episódios",
            if (isTv) "Aperte OK para assistir. Segure OK para recomeçar ou reportar um problema."
            else if (tapPlays) "Toque para assistir. Toque e segure para recomeçar ou reportar um problema."
            else "Toque para ver os detalhes, assistir ou reportar um problema."
        )
    )
    TourTip.ContinueWatching -> listOf(
        TourStep(
            TourTarget.ContinueCard, "Continuar assistindo",
            if (isTv) "Aperte OK para voltar direto ao vídeo. Segure OK para ver os detalhes."
            else "Toque para voltar direto ao vídeo. Toque e segure para ver os detalhes."
        )
    )
}

@Stable
class TourState {
    /** Onde cada alvo está agora, em coordenadas da tela. */
    val bounds = mutableStateMapOf<TourTarget, Rect>()
    /** Dicas das telas abertas neste momento. */
    val tips = mutableStateListOf<TourTip>()
    var steps by mutableStateOf<List<TourStep>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    /** Acabou, mas ainda segura as teclas: um OK repetido cairia no botão focado da tela de baixo. */
    var closing by mutableStateOf(false)
    private var id = ""
    private var goingBack = false
    var onEnd: (id: String, main: Boolean) -> Unit = { _, _ -> }

    val current: TourStep? get() = steps.getOrNull(index)

    fun start(id: String, steps: List<TourStep>) {
        this.id = id
        goingBack = false
        closing = false
        index = 0
        this.steps = steps
    }

    fun next() {
        goingBack = false
        if (index < steps.lastIndex) index++ else end()
    }

    fun back() {
        if (index > 0) { goingBack = true; index-- }
    }

    /** O alvo do passo não existe nesta tela (item que o aparelho ou o perfil não tem): segue adiante. */
    fun skipMissing() { if (goingBack && index > 0) back() else next() }

    fun end() {
        val main = current?.place != null
        steps = emptyList()
        closing = true
        onEnd(id, main)
    }
}

val LocalTour = staticCompositionLocalOf<TourState?> { null }

/** Marca o elemento que o tour destaca; na vez dele, rola a tela até aparecer. */
@Composable
fun Modifier.tourTarget(target: TourTarget, enabled: Boolean = true): Modifier {
    val tour = LocalTour.current
    if (tour == null || !enabled) return this
    val view = LocalView.current
    val requester = remember { BringIntoViewRequester() }
    DisposableEffect(tour, target) { onDispose { tour.bounds.remove(target) } }
    val active = tour.current?.target == target
    val cut = remember { booleanArrayOf(false) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        withFrameNanos { } // recém-criado ainda não tem posição, e o pedido de rolagem se perderia
        // Repete enquanto estiver cortado: o foco inicial da tela que abriu também rola e desfaz a 1ª vez.
        repeat(8) {
            if (it == 0 || cut[0]) runCatching { requester.bringIntoView() }
            delay(250)
        }
    }
    return this.bringIntoViewRequester(requester).onGloballyPositioned { c ->
        val window = IntArray(2).also { view.rootView.getLocationOnScreen(it) }
        val visible = c.boundsInWindow()
        cut[0] = visible.height < c.size.height - 1 || visible.width < c.size.width - 1
        tour.bounds[target] = visible.translate(Offset(window[0].toFloat(), window[1].toFloat()))
    }
}

/** A tela tem uma dica de primeira vez; [enabled] = false enquanto algo a cobre. */
@Composable
fun TourTipHere(tip: TourTip, enabled: Boolean = true) {
    val tour = LocalTour.current ?: return
    DisposableEffect(tour, tip, enabled) {
        if (enabled) tour.tips.add(tip)
        onDispose { tour.tips.remove(tip) }
    }
}
