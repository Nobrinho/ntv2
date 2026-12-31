package com.ntv2.app.core.ui.tour

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TourTest {
    private val area = Rect(0f, 0f, 1000f, 500f)
    private val balloon = IntSize(300, 120)

    private fun side(target: Rect, beside: Boolean = false) = placeBalloon(target, balloon, area, 10f, beside).side

    @Test
    fun `balao vai para o lado em que cabe`() {
        assertEquals(BalloonSide.Below, side(Rect(800f, 10f, 850f, 60f)))
        assertEquals(BalloonSide.Above, side(Rect(800f, 440f, 850f, 490f)))
        assertEquals(BalloonSide.Right, side(Rect(0f, 200f, 80f, 260f), beside = true))
        assertEquals(BalloonSide.Left, side(Rect(700f, 200f, 990f, 260f), beside = true))
        assertEquals(BalloonSide.Over, side(area))
    }

    @Test
    fun `balao nao sai da tela`() {
        val at = placeBalloon(Rect(950f, 10f, 1000f, 60f), balloon, area, 10f, false).offset
        assertEquals(700, at.x)
    }

    @Test
    fun `passo sem alvo e pulado na direcao em que a pessoa ia`() {
        val tour = TourState()
        tour.start("t", mainTourSteps(isTv = true, requests = true, notifications = true))
        tour.next(); tour.next()
        tour.back()
        tour.skipMissing()
        assertEquals(0, tour.index)
        tour.skipMissing() // no primeiro passo não há para onde voltar
        assertEquals(1, tour.index)
    }

    @Test
    fun `terminar avisa uma vez e fecha`() {
        val ended = mutableListOf<Pair<String, Boolean>>()
        val tour = TourState().apply { onEnd = { id, main -> ended += id to main } }
        tour.start("dica", tipSteps(TourTip.Movie, isTv = true, tapPlays = false))
        tour.next(); tour.next()
        assertNull(tour.current)
        assertTrue(tour.closing) // segura o OK repetido até a pessoa parar de apertar
        assertEquals(listOf("dica" to false), ended)
    }

    @Test
    fun `passos seguem o aparelho e o perfil`() {
        val noServer = mainTourSteps(isTv = false, requests = false, notifications = false)
        assertFalse(noServer.any { it.target == TourTarget.Requests || it.target == TourTarget.Notifications })
        assertTrue(noServer.none { "OK" in it.body })
    }
}
