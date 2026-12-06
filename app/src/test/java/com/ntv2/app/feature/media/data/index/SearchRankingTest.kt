package com.ntv2.app.feature.media.data.index

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchRankingTest {
    private data class T(val title: String, val original: String?, val year: Int?)

    private fun List<T>.rank(q: String) = rankedForQuery(q, { it.title }, { it.original }, { it.year }).map { it.title }

    @Test
    fun `thor - filmes do Thor primeiro, em ordem, e os da sinopse depois na ordem recebida`() {
        // Ordem que o app mostrava (mais novo primeiro): Terrifier 3, Bat Mitzvá, Divinity, Thor 2022...
        val got = listOf(
            T("Terrifier 3", "Terrifier 3", 2024),
            T("Você Não Tá Convidada pro Meu Bat Mitzvá!", "You Are So Not Invited to My Bat Mitzvah", 2023),
            T("Divinity", "Divinity", 2023),
            T("Thor: Amor e Trovão", "Thor: Love and Thunder", 2022),
            T("Agente Oculto", "The Gray Man", 2022),
            T("Thor: Ragnarok", "Thor: Ragnarok", 2017),
            T("Thor: O Mundo Sombrio", "Thor: The Dark World", 2013),
            T("Thor", "Thor", 2011),
            T("Hulk vs. Thor", "Hulk vs. Thor", 2009)
        ).rank("thor")
        assertEquals(
            listOf(
                "Thor", "Thor: O Mundo Sombrio", "Thor: Ragnarok", "Thor: Amor e Trovão", "Hulk vs. Thor",
                "Terrifier 3", "Você Não Tá Convidada pro Meu Bat Mitzvá!", "Divinity", "Agente Oculto"
            ),
            got
        )
    }

    @Test
    fun `harry potter em ordem de lancamento`() {
        val got = listOf(
            T("Harry Potter e a Ordem da Fênix", null, 2007),
            T("Harry Potter e a Câmara Secreta", null, 2002),
            T("Harry Potter e a Pedra Filosofal", null, 2001)
        ).rank("harry potter")
        assertEquals(listOf("Harry Potter e a Pedra Filosofal", "Harry Potter e a Câmara Secreta", "Harry Potter e a Ordem da Fênix"), got)
    }

    @Test
    fun `hifen e acento nao atrapalham e titulo original conta`() {
        val got = listOf(
            T("O Espetacular Homem-Aranha", null, 2012),
            T("Homem-Aranha 2", null, 2004),
            T("Guerra nas Estrelas", "Star Wars", 1977)
        )
        assertEquals(listOf("Homem-Aranha 2", "O Espetacular Homem-Aranha", "Guerra nas Estrelas"), got.rank("homem aranha"))
        assertEquals(0, titleTier("star wars", "Guerra nas Estrelas", "Star Wars"))
    }

    @Test
    fun `sem texto mantem a ordem`() {
        val l = listOf(T("B", null, 2001), T("A", null, 2020))
        assertEquals(listOf("B", "A"), l.rank(" "))
    }
}
