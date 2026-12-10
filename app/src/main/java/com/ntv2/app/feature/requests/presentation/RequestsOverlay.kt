package com.ntv2.app.feature.requests.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.ntv2.app.core.backend.requests.MediaRequestDraft
import com.ntv2.app.core.backend.requests.MyRequest
import com.ntv2.app.core.backend.requests.RequestKind
import com.ntv2.app.core.backend.requests.RequestRules
import com.ntv2.app.core.backend.requests.RequestsRepository
import com.ntv2.app.core.backend.requests.SubmitResult
import com.ntv2.app.core.backend.requests.TmdbHit
import com.ntv2.app.core.backend.requests.TmdbSeason
import com.ntv2.app.core.ui.BrandButton
import com.ntv2.app.core.ui.BrandButtonLabel
import com.ntv2.app.core.ui.BrandButtonStyle
import com.ntv2.app.core.ui.BrandColors
import com.ntv2.app.core.ui.BrandShapes
import com.ntv2.app.core.ui.DpadTextField
import com.ntv2.app.core.ui.FocusSurface
import com.ntv2.app.core.ui.NbrType
import com.ntv2.app.core.ui.icons.NbrIcons
import com.ntv2.app.core.ui.initialKeyFocus
import com.ntv2.app.core.ui.rememberAdaptiveLayoutInfo
import com.ntv2.app.core.ui.trapFocus
import kotlinx.coroutines.launch

/** Etapas da tela de pedidos. */
private sealed interface Step {
    data object Home : Step
    data object Search : Step
    data class Selected(val hit: TmdbHit) : Step
    data object Manual : Step
    data class Sent(val result: SubmitResult, val title: String) : Step
}

/**
 * Pedidos de mídia: "Meus pedidos" + "Novo pedido" (busca no TMDB → escolher o título certo → temporadas
 * → enviar). Sem achar no TMDB, pedido manual com nome, ano e onde encontrar. Aberta pela busca sem
 * resultado (já com o texto) ou por "Pedidos" no painel do perfil.
 */
@Composable
fun RequestsOverlay(
    repo: RequestsRepository,
    initialQuery: String?,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val adaptive = rememberAdaptiveLayoutInfo()
    val tv = adaptive.useTvLayout
    val currentYear = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    val startedFromSearch = !initialQuery.isNullOrBlank()

    var step by remember { mutableStateOf<Step>(if (startedFromSearch) Step.Search else Step.Home) }
    var kind by remember { mutableStateOf(RequestKind.Movie) }
    var query by remember { mutableStateOf(initialQuery.orEmpty()) }
    var yearText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val hits = remember { mutableStateListOf<TmdbHit>() }
    var searched by remember { mutableStateOf(false) }
    val seasons = remember { mutableStateListOf<TmdbSeason>() }
    val picked = remember { mutableStateListOf<Int>() }
    val mine = remember { mutableStateListOf<MyRequest>() }
    var mineLoaded by remember { mutableStateOf(false) }

    fun loadMine() = scope.launch {
        runCatching { repo.myRequests() }
            .onSuccess { mine.clear(); mine.addAll(it); mineLoaded = true }
            .onFailure { mineLoaded = true }
    }
    // Recarrega ao (re)entrar em "Pedidos": o status pode ter mudado desde o envio.
    LaunchedEffect(step == Step.Home) { if (step == Step.Home) loadMine() }

    fun go(next: Step) { error = null; step = next }

    fun search() {
        val text = query.trim()
        val year = yearText.toIntOrNull()
        if (text.length < 2) { error = "Digite pelo menos 2 letras."; return }
        busy = true; error = null
        scope.launch {
            runCatching {
                RequestRules.imdbIdIn(text)?.let { repo.searchImdb(it) } ?: repo.search(kind, text, year)
            }.onSuccess { hits.clear(); hits.addAll(it); searched = true }
                .onFailure { error = if ((it as? com.ntv2.app.core.backend.BackendException)?.isRateLimited == true)
                    "Muitas buscas seguidas. Espere um minuto." else "Não deu para buscar agora. Confira a internet." }
            busy = false
        }
    }

    // Carga de temporadas em andamento: escolher outra série cancela a anterior (senão as listas se misturam).
    var seasonsJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun select(hit: TmdbHit) {
        seasonsJob?.cancel()
        seasons.clear(); picked.clear(); note = ""
        go(Step.Selected(hit))
        if (hit.kind == RequestKind.Series) {
            busy = true
            seasonsJob = scope.launch {
                runCatching { repo.seasons(hit.tmdbId) }
                    .onSuccess { list ->
                        seasons.addAll(list)
                        // Padrão: todas as que faltam no NTV.
                        picked.addAll(list.filter { !it.inCatalog }.map { it.number })
                    }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = "Não deu para carregar as temporadas." }
                busy = false
            }
        }
    }

    fun submit(draft: MediaRequestDraft) {
        RequestRules.problem(draft, currentYear)?.let { error = it; return }
        busy = true; error = null
        scope.launch {
            runCatching { repo.submit(draft) }
                .onSuccess { r ->
                    if (r is SubmitResult.Invalid) error = r.message else { go(Step.Sent(r, draft.title)); loadMine() }
                }
                .onFailure { error = "Não deu para enviar agora. Confira a internet." }
            busy = false
        }
    }

    fun back() {
        when (step) {
            Step.Home -> onClose()
            Step.Search -> if (startedFromSearch) onClose() else go(Step.Home)
            is Step.Selected, Step.Manual -> go(Step.Search)
            is Step.Sent -> go(Step.Home)
        }
    }
    BackHandler { back() }

    val firstFocus = remember { FocusRequester() }
    // O "Voltar" está num item da LazyColumn, composto só na medição: tenta por alguns quadros, senão o
    // foco fica na tela de baixo (ex.: o teclado da busca da TV).
    // A tela de baixo pode prender o foco (trapFocus da busca da TV): então solta à força e tenta de novo.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(step::class) {
        repeat(10) { attempt ->
            androidx.compose.runtime.withFrameNanos { }
            if (attempt > 0) focusManager.clearFocus(force = true)
            if (firstFocus.requestFocus()) return@LaunchedEffect
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(BrandColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .initialKeyFocus(firstFocus)
            .trapFocus()
            .clickable(enabled = false) {},
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = if (tv) adaptive.tvSafeHorizontal else 16.dp,
                vertical = if (tv) adaptive.tvSafeVertical else 12.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FocusSurface(Modifier.focusRequester(firstFocus), onClick = { back() }, shape = BrandShapes.Pill, padding = PaddingValues(10.dp)) {
                        Icon(NbrIcons.ArrowLeft, contentDescription = "Voltar", tint = BrandColors.TextPrimary, modifier = Modifier.size(22.dp))
                    }
                    Text(
                        when (step) {
                            Step.Home -> "Pedidos"
                            Step.Search -> "Novo pedido"
                            is Step.Selected -> "Confirmar pedido"
                            Step.Manual -> "Pedido sem o TMDB"
                            is Step.Sent -> "Pedido"
                        },
                        style = NbrType.PageTitle, color = BrandColors.TextPrimary
                    )
                }
            }
            when (val s = step) {
                Step.Home -> homeItems(mine, mineLoaded, onNew = { hits.clear(); searched = false; go(Step.Search) })
                Step.Search -> searchItems(
                    kind = kind, onKind = { kind = it; hits.clear(); searched = false },
                    query = query, onQuery = { query = it },
                    yearText = yearText, onYear = { yearText = it.filter(Char::isDigit).take(4) },
                    busy = busy, searched = searched, hits = hits, error = error,
                    onSearch = { search() }, onPick = { select(it) },
                    onManual = { note = ""; go(Step.Manual) }
                )
                is Step.Selected -> selectedItems(
                    hit = s.hit, seasons = seasons, picked = picked, busy = busy, note = note,
                    onNote = { note = it.take(RequestRules.MAX_NOTE) }, error = error,
                    onSubmit = {
                        submit(MediaRequestDraft(
                            kind = s.hit.kind, title = s.hit.title, year = s.hit.year, tmdbId = s.hit.tmdbId,
                            originalTitle = s.hit.originalTitle, posterUrl = s.hit.posterUrl,
                            seasons = picked.toList(), note = note
                        ))
                    }
                )
                Step.Manual -> manualItems(
                    kind = kind, onKind = { kind = it }, title = query, onTitle = { query = it },
                    yearText = yearText, onYear = { yearText = it.filter(Char::isDigit).take(4) },
                    note = note, onNote = { note = it.take(RequestRules.MAX_NOTE) }, busy = busy, error = error,
                    onSubmit = {
                        submit(MediaRequestDraft(
                            kind = kind, title = query.trim(), year = yearText.toIntOrNull(),
                            imdbId = RequestRules.imdbIdIn(query),
                            // Manual de série: pede a 1ª temporada como marcador; a observação diz quais.
                            seasons = if (kind == RequestKind.Series) listOf(1) else emptyList(),
                            note = note
                        ))
                    }
                )
                is Step.Sent -> item(key = "sent") {
                    SentMessage(s.result, s.title, onMine = { go(Step.Home) }, onAnother = {
                        query = ""; yearText = ""; hits.clear(); searched = false; go(Step.Search)
                    })
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Meus pedidos

private fun LazyListScope.homeItems(mine: List<MyRequest>, loaded: Boolean, onNew: () -> Unit) {
    item(key = "new") {
        BrandButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) {
            Icon(NbrIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp), tint = BrandColors.OnCta)
            BrandButtonLabel("Novo pedido")
        }
    }
    item(key = "rules") {
        Text(
            "Escolha o título certo na busca: nome e ano vêm dele. Até 5 pedidos por dia; se alguém já pediu, seu pedido vira voto.",
            style = NbrType.Secondary, color = BrandColors.TextMuted
        )
    }
    item(key = "mine-title") { Text("Meus pedidos", style = NbrType.Section, color = BrandColors.TextPrimary, modifier = Modifier.padding(top = 8.dp)) }
    when {
        !loaded -> item(key = "mine-loading") { Text("Carregando…", style = NbrType.Secondary, color = BrandColors.TextMuted) }
        mine.isEmpty() -> item(key = "mine-empty") {
            Text("Você ainda não fez pedidos.", style = NbrType.Secondary, color = BrandColors.TextMuted)
        }
        else -> items(mine, key = { "mine-${it.id}" }) { MyRequestRow(it) }
    }
}

@Composable
private fun MyRequestRow(r: MyRequest) {
    val (label, color) = when (r.status) {
        "done" -> "Atendido" to BrandColors.Success
        "rejected" -> "Recusado" to BrandColors.Error
        else -> "Aberto" to BrandColors.Warning
    }
    FocusSurface(Modifier.fillMaxWidth(), onClick = {}, shape = BrandShapes.Lg, padding = PaddingValues(12.dp), background = BrandColors.Fill) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(r.posterUrl)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(r.title + (r.year?.let { " ($it)" } ?: ""), style = NbrType.ItemTitle, color = BrandColors.TextPrimary)
                val detail = buildList {
                    add(r.kind.label)
                    if (r.kind == RequestKind.Series && r.seasons.isNotEmpty()) add("Temporadas " + r.seasons.joinToString(", "))
                    if (r.votes > 1) add("${r.votes} pedidos")
                }.joinToString(" · ")
                Text(detail, style = NbrType.Caption, color = BrandColors.TextMuted)
                if (r.status == "rejected" && r.rejectReason != null) {
                    Text(r.rejectReason, style = NbrType.Secondary, color = BrandColors.TextSecondary)
                }
                if (r.status == "done") Text("Já está no NTV: procure pelo nome na busca.", style = NbrType.Secondary, color = BrandColors.TextSecondary)
            }
            Text(label, style = NbrType.Chip, color = color)
        }
    }
}

// ---------------------------------------------------------------- busca no TMDB

private fun LazyListScope.searchItems(
    kind: RequestKind, onKind: (RequestKind) -> Unit,
    query: String, onQuery: (String) -> Unit,
    yearText: String, onYear: (String) -> Unit,
    busy: Boolean, searched: Boolean, hits: List<TmdbHit>, error: String?,
    onSearch: () -> Unit, onPick: (TmdbHit) -> Unit, onManual: () -> Unit
) {
    item(key = "kind") { KindChips(kind, onKind) }
    item(key = "query") {
        DpadTextField(query, onQuery, placeholder = "Nome do título ou link do IMDb",
            capitalization = KeyboardCapitalization.Words, onDone = onSearch)
    }
    item(key = "year") {
        DpadTextField(yearText, onYear, placeholder = "Ano (opcional, ajuda a achar)",
            keyboardType = KeyboardType.Number, onDone = onSearch)
    }
    item(key = "search") {
        BrandButton(onClick = onSearch, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Icon(NbrIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = BrandColors.OnCta)
            BrandButtonLabel(if (busy) "Buscando…" else "Buscar no TMDB")
        }
    }
    error?.let { item(key = "error") { ErrorText(it) } }
    if (searched) {
        if (hits.isEmpty()) item(key = "none") {
            Text("Nada encontrado. Confira o nome, tente o título original ou cole o link do IMDb.",
                style = NbrType.Secondary, color = BrandColors.TextMuted)
        } else {
            item(key = "pick") { Text("Escolha o título certo", style = NbrType.Section, color = BrandColors.TextPrimary) }
            items(hits, key = { "hit-${it.kind}-${it.tmdbId}" }) { HitRow(it) { onPick(it) } }
        }
        item(key = "manual") {
            BrandButton(onClick = onManual, style = BrandButtonStyle.Secondary, modifier = Modifier.fillMaxWidth()) {
                BrandButtonLabel("Não está na lista: pedir sem o TMDB")
            }
        }
    }
}

@Composable
private fun KindChips(kind: RequestKind, onKind: (RequestKind) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestKind.entries.forEach { k ->
            FocusSurface(Modifier, onClick = { onKind(k) }, shape = BrandShapes.Pill,
                padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp), background = BrandColors.Fill, selected = k == kind) {
                Text(k.label, style = NbrType.Chip, color = if (k == kind) BrandColors.Accent else BrandColors.TextPrimary)
            }
        }
    }
}

@Composable
private fun HitRow(hit: TmdbHit, onClick: () -> Unit) {
    FocusSurface(Modifier.fillMaxWidth(), onClick = onClick, shape = BrandShapes.Lg, padding = PaddingValues(10.dp), background = BrandColors.Fill) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(hit.posterUrl)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(hit.title + (hit.year?.let { " ($it)" } ?: ""), style = NbrType.ItemTitle, color = BrandColors.TextPrimary)
                hit.originalTitle?.let { Text(it, style = NbrType.Caption, color = BrandColors.TextMuted) }
                hit.overview?.let { Text(it, style = NbrType.Caption, color = BrandColors.TextSecondary, maxLines = 2) }
            }
            if (hit.inCatalog) Text("Já no NTV", style = NbrType.Chip, color = BrandColors.Success)
        }
    }
}

// ---------------------------------------------------------------- confirmar

private fun LazyListScope.selectedItems(
    hit: TmdbHit, seasons: List<TmdbSeason>, picked: MutableList<Int>, busy: Boolean,
    note: String, onNote: (String) -> Unit, error: String?, onSubmit: () -> Unit
) {
    item(key = "summary") {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(hit.posterUrl, big = true)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(hit.title, style = NbrType.SheetTitle, color = BrandColors.TextPrimary)
                Text(listOfNotNull(hit.kind.label, hit.year?.toString(), hit.originalTitle).joinToString(" · "),
                    style = NbrType.Secondary, color = BrandColors.TextMuted)
            }
        }
    }
    val movieAvailable = hit.kind == RequestKind.Movie && hit.inCatalog
    val allInCatalog = hit.kind == RequestKind.Series && seasons.isNotEmpty() && seasons.all { it.inCatalog }
    if (movieAvailable || allInCatalog) {
        item(key = "available") {
            Text("Este título já está no NTV: procure pelo nome na busca.", style = NbrType.Body, color = BrandColors.Success)
        }
        return
    }
    if (hit.kind == RequestKind.Series) {
        item(key = "seasons-title") { Text("Temporadas", style = NbrType.Section, color = BrandColors.TextPrimary) }
        if (busy && seasons.isEmpty()) item(key = "seasons-loading") { Text("Carregando temporadas…", style = NbrType.Secondary, color = BrandColors.TextMuted) }
        val missing = seasons.filter { !it.inCatalog }.map { it.number }
        if (missing.size > 1) item(key = "season-all") {
            val all = picked.containsAll(missing)
            SeasonRow("Todas que faltam", null, checked = all, enabled = true) {
                picked.clear(); if (!all) picked.addAll(missing)
            }
        }
        items(seasons, key = { "season-${it.number}" }) { s ->
            val detail = if (s.inCatalog) "Já no NTV" else s.episodes?.takeIf { it > 0 }?.let { "$it episódios" }
            SeasonRow(s.name ?: "Temporada ${s.number}", detail, checked = s.number in picked, enabled = !s.inCatalog) {
                if (s.number in picked) picked.remove(s.number) else picked.add(s.number)
            }
        }
    }
    item(key = "note") {
        DpadTextField(note, onNote, placeholder = "Observação (opcional): dublado, 4K…")
    }
    error?.let { item(key = "error") { ErrorText(it) } }
    item(key = "send") {
        BrandButton(onClick = onSubmit, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Icon(NbrIcons.Send, contentDescription = null, modifier = Modifier.size(18.dp), tint = BrandColors.OnCta)
            BrandButtonLabel(if (busy) "Enviando…" else "Enviar pedido")
        }
    }
}

@Composable
private fun SeasonRow(label: String, detail: String?, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    FocusSurface(Modifier.fillMaxWidth(), onClick = onToggle, shape = BrandShapes.Field, padding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
        background = BrandColors.Fill, enabled = enabled) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(20.dp).clip(BrandShapes.Xs)
                    .background(if (checked) BrandColors.Accent else BrandColors.Surface),
                contentAlignment = Alignment.Center
            ) {
                if (checked) Icon(NbrIcons.Check, contentDescription = "Marcada", tint = BrandColors.OnCta, modifier = Modifier.size(14.dp))
            }
            Text(label, style = NbrType.ItemTitle, color = BrandColors.TextPrimary, modifier = Modifier.weight(1f))
            detail?.let { Text(it, style = NbrType.Caption, color = BrandColors.TextMuted) }
        }
    }
}

// ---------------------------------------------------------------- manual

private fun LazyListScope.manualItems(
    kind: RequestKind, onKind: (RequestKind) -> Unit,
    title: String, onTitle: (String) -> Unit,
    yearText: String, onYear: (String) -> Unit,
    note: String, onNote: (String) -> Unit,
    busy: Boolean, error: String?, onSubmit: () -> Unit
) {
    item(key = "manual-help") {
        Text("Sem o TMDB, nome e ano são obrigatórios. Diga na observação onde encontrar (e, em série, quais temporadas).",
            style = NbrType.Secondary, color = BrandColors.TextMuted)
    }
    item(key = "kind") { KindChips(kind, onKind) }
    item(key = "m-title") { DpadTextField(title, onTitle, placeholder = "Nome", capitalization = KeyboardCapitalization.Words) }
    item(key = "m-year") { DpadTextField(yearText, onYear, placeholder = "Ano (4 dígitos)", keyboardType = KeyboardType.Number) }
    item(key = "m-note") { DpadTextField(note, onNote, placeholder = "Onde encontrar (obrigatório)") }
    error?.let { item(key = "error") { ErrorText(it) } }
    item(key = "send") {
        BrandButton(onClick = onSubmit, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            BrandButtonLabel(if (busy) "Enviando…" else "Enviar pedido")
        }
    }
}

// ---------------------------------------------------------------- resultado

@Composable
private fun SentMessage(result: SubmitResult, title: String, onMine: () -> Unit, onAnother: () -> Unit) {
    val (headline, text) = when (result) {
        SubmitResult.Created -> "Pedido enviado" to "Avisamos aqui no app quando \"$title\" chegar."
        SubmitResult.Voted -> "Pedido somado" to "Alguém já tinha pedido \"$title\". Seu pedido virou voto e você também recebe o aviso."
        SubmitResult.Duplicate -> "Você já pediu" to "\"$title\" já está nos seus pedidos."
        is SubmitResult.Available -> "Já está no NTV" to "\"$title\" já está no catálogo: procure pelo nome na busca."
        SubmitResult.RateLimited -> "Limite do dia" to "São até 5 pedidos por dia. Tente de novo amanhã."
        is SubmitResult.Invalid -> "Pedido não enviado" to result.message
    }
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            if (result == SubmitResult.RateLimited) NbrIcons.Hourglass else NbrIcons.CircleCheck,
            contentDescription = null, tint = if (result == SubmitResult.RateLimited) BrandColors.Warning else BrandColors.Success,
            modifier = Modifier.size(44.dp)
        )
        Text(headline, style = NbrType.SheetTitle, color = BrandColors.TextPrimary)
        Text(text, style = NbrType.Body, color = BrandColors.TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BrandButton(onClick = onMine) { BrandButtonLabel("Meus pedidos") }
            if (result != SubmitResult.RateLimited) BrandButton(onClick = onAnother, style = BrandButtonStyle.Secondary) { BrandButtonLabel("Pedir outro") }
        }
    }
}

// ---------------------------------------------------------------- peças

@Composable
private fun Poster(url: String?, big: Boolean = false) {
    val w = if (big) 72.dp else 46.dp
    Box(Modifier.width(w).height(w * 1.5f).clip(BrandShapes.Sm).background(BrandColors.Surface), contentAlignment = Alignment.Center) {
        if (url != null) {
            coil.compose.AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(NbrIcons.ImageOff, contentDescription = null, tint = BrandColors.TextMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(text, style = NbrType.Secondary, color = BrandColors.Error)
}
