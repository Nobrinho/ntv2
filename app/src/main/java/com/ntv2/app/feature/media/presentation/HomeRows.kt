package com.ntv2.app.feature.media.presentation

import com.ntv2.app.feature.media.presentation.state.LibraryTab
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import java.text.Normalizer

/** Uma trilha da home (Novo no acervo ou gênero). [key] é estável e vira a key do bloco na grade. */
internal data class HomeRow(val key: String, val title: String, val items: List<MediaCardUi>)

/**
 * Trilhas da home a partir da grade única (já filtrada por perfil Kids e duração mínima), na ordem do
 * PLANO-HOME-CARROSSEIS.md: Novo no acervo + gêneros fixos com equivalência pt/en do TMDB TV.
 */
internal object HomeRows {
    const val MIN_ITEMS = 8
    const val MAX_GENRE_ROWS = 6
    const val ROW_SIZE = 20

    /** Trilha → nomes aceitos (sem acento/caixa). Os ingleses são os gêneros de TV do TMDB sem tradução. */
    private val GENRES: List<Pair<String, Set<String>>> = listOf(
        "Ação" to setOf("acao", "action & adventure", "acao e aventura"),
        "Comédia" to setOf("comedia"),
        "Terror" to setOf("terror"),
        "Ficção científica" to setOf("ficcao cientifica", "sci-fi & fantasy"),
        "Drama" to setOf("drama", "war & politics"),
        "Animação" to setOf("animacao", "kids"),
        "Suspense" to setOf("thriller", "suspense"),
        "Romance" to setOf("romance"),
        "Documentário" to setOf("documentario")
    )

    fun build(cards: List<MediaCardUi>, tab: LibraryTab): List<HomeRow> {
        val pool = when (tab) {
            LibraryTab.MOVIES -> cards.filterNot { it.isSeries }
            LibraryTab.SERIES -> cards.filter { it.isSeries }
            LibraryTab.ALL -> cards
        }
        if (pool.isEmpty()) return emptyList()
        val rows = ArrayList<HomeRow>(1 + MAX_GENRE_ROWS)
        // A grade já vem do mais novo ao mais antigo.
        if (pool.size >= MIN_ITEMS) rows += HomeRow("new", "Novo no acervo", pool.take(ROW_SIZE))
        // Gênero normalizado uma vez por nome distinto (eram ~10 mil Normalizer+Regex por troca de aba: 2,2 s no Fire TV).
        val norm = HashMap<String, String>()
        val keys = pool.map { c -> c.genres.mapTo(HashSet()) { g -> norm.getOrPut(g) { normalize(g) } } }
        for ((title, names) in GENRES) {
            if (rows.size - (if (rows.firstOrNull()?.key == "new") 1 else 0) >= MAX_GENRE_ROWS) break
            val items = pool.indices.asSequence().filter { i -> keys[i].any { it in names } }
                .map { pool[it] }.take(ROW_SIZE).toList()
            if (items.size >= MIN_ITEMS) rows += HomeRow("g-${normalize(title).replace(' ', '-')}", title, items)
        }
        return rows
    }

    private val MARKS = Regex("\\p{Mn}+")

    internal fun normalize(s: String): String =
        Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
}

internal val MediaCardUi.isSeries: Boolean get() = mediaId.startsWith("series_")
