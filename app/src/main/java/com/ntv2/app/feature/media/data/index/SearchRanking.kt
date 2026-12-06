package com.ntv2.app.feature.media.data.index

/**
 * Ordem dos resultados de uma busca por texto. Antes o app reordenava tudo por ano (mais novo
 * primeiro) e "thor" mostrava Terrifier 3 e Divinity (casaram pela sinopse/elenco) antes dos filmes
 * do Thor. Agora, por faixa de relevância do título:
 * 0 = título começa com a busca ("Thor", "Thor: Ragnarok");
 * 1 = cada termo começa uma palavra do título ("Hulk vs. Thor");
 * 2 = o título contém os termos;
 * 3 = casou por outro campo (sinopse, elenco) — mantém a ordem recebida.
 * Nas faixas 0–2, do mais antigo ao mais novo (a franquia em ordem); sem ano vai ao fim da faixa.
 */
internal fun titleTier(query: String, title: String, originalTitle: String?): Int {
    val tokens = splitWords(query)
    if (tokens.isEmpty()) return 3
    val q = tokens.joinToString(" ")
    return listOfNotNull(title, originalTitle).minOf { raw ->
        val words = splitWords(raw)
        val key = words.joinToString(" ")
        when {
            key.startsWith(q) -> 0
            tokens.all { t -> words.any { it.startsWith(t) } } -> 1
            tokens.all { key.contains(it) } -> 2
            else -> 3
        }
    }
}

/** Palavras normalizadas (sem acento, minúsculas), ignorando pontuação e hífen. */
private fun splitWords(s: String): List<String> = normalizeForIndex(s).split(NON_WORD).filter { it.isNotEmpty() }

/** Ordena [this] para a busca [query] (estável: empates mantêm a ordem de entrada). */
internal fun <T> List<T>.rankedForQuery(
    query: String,
    title: (T) -> String,
    originalTitle: (T) -> String?,
    year: (T) -> Int?
): List<T> {
    if (query.isBlank()) return this
    val tiers = map { titleTier(query, title(it), originalTitle(it)) }
    return indices.sortedWith(
        compareBy<Int> { tiers[it] }
            .thenBy { if (tiers[it] == 3) 0 else (year(this[it]) ?: Int.MAX_VALUE) }
    ).map { this[it] }
}
