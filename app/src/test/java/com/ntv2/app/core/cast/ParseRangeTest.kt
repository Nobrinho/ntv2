package com.ntv2.app.core.cast

import org.junit.Assert.assertEquals
import org.junit.Test

class ParseRangeTest {
    private val total = 1000L

    @Test fun semRangeEntregaTudo() = assertEquals(0L to 999L, parseRange(null, total))

    @Test fun intervaloAberto() = assertEquals(100L to 999L, parseRange("bytes=100-", total))

    @Test fun intervaloFechado() = assertEquals(0L to 99L, parseRange("bytes=0-99", total))

    @Test fun fimAlemDoArquivoEhCortado() = assertEquals(500L to 999L, parseRange("bytes=500-5000", total))

    @Test fun sufixoUltimosBytes() = assertEquals(500L to 999L, parseRange("bytes=-500", total))

    @Test fun sufixoMaiorQueArquivoComecaDoZero() = assertEquals(0L to 999L, parseRange("bytes=-5000", total))

    @Test fun inicioForaDoArquivoVira416() {
        val (start, _) = parseRange("bytes=1000-", total)
        assert(start >= total)
    }

    @Test fun usaSoOPrimeiroIntervalo() = assertEquals(0L to 9L, parseRange("bytes=0-9, 20-29", total))
}
