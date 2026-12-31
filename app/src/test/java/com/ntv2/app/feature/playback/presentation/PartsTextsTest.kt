package com.ntv2.app.feature.playback.presentation

import com.ntv2.app.core.multipart.MultiPartProgress
import com.ntv2.app.core.multipart.PartName
import com.ntv2.app.core.multipart.VirtualFileMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartsTextsTest {

    private val gb = 1024L * 1024L * 1024L
    private val mb = 1024L * 1024L
    private val map = VirtualFileMap(List(12) { 2 * gb })

    private fun snapshot(raw: List<Long>, current: Int) = MultiPartProgress.snapshot(map, raw, current)

    @Test
    fun `total baixado conta as partes assistidas como feitas`() {
        val s = snapshot(List(12) { 0L }.toMutableList().also { it[2] = 1 * gb }, current = 2)   // 2 partes assistidas + 1 GB
        assertEquals(
            "${formatBytes(5 * gb)} / ${formatBytes(24 * gb)} (20%)",
            PartsTexts.loadedText(s.downloadedBytes, s.totalBytes)
        )
        assertEquals(formatBytes(5 * gb), PartsTexts.loadedText(5 * gb, 0L))
    }

    @Test
    fun `dica do indice cita a ultima parte so em filme dividido`() {
        assertTrue(PartsTexts.indexHint(null).contains("índice no fim do arquivo"))
        val dica = PartsTexts.indexHint(snapshot(List(12) { 0L }, 0))
        assertTrue(dica.contains("parte 12 de 12"))
        assertTrue(PartsTexts.indexHint(snapshot(List(12) { 0L }, 0), episode = true).startsWith("Este episódio"))
    }

    // ---- nome sem o sufixo da parte

    @Test
    fun `nome de exibicao tira o sufixo da parte`() {
        assertEquals("F1 - O Filme (2025) [2160p].mkv", PartName.displayName("F1 - O Filme (2025) [2160p].mkv.part01of39"))
        assertEquals("Filme.mp4", PartName.displayName("Filme.mp4.part3of12"))
    }

    @Test
    fun `nome comum e nulo ficam como estao`() {
        assertEquals("Filme.mkv", PartName.displayName("Filme.mkv"))
        assertNull(PartName.displayName(null))
        assertEquals("Filme.mkv.part00of12", PartName.displayName("Filme.mkv.part00of12"))   // índice inválido: não é parte
    }
}
