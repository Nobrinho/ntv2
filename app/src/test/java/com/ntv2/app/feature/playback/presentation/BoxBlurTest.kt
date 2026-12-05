package com.ntv2.app.feature.playback.presentation

import org.junit.Assert.assertEquals
import org.junit.Test

class BoxBlurTest {
    @Test fun `cor uniforme continua igual e degrau vira rampa`() {
        val w = 9; val h = 1
        val flat = IntArray(w) { 0xFF336699.toInt() }
        val out = IntArray(w)
        boxBlur(flat, out, w, h, 2, true)
        assertEquals(flat.toList(), out.toList())

        val step = IntArray(w) { if (it < 4) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        boxBlur(step, out, w, h, 2, true)
        val reds = out.map { (it shr 16) and 255 }
        assertEquals(0, reds[0]); assertEquals(255, reds[8])
        assert(reds.zipWithNext().all { (a, b) -> a <= b }) { reds.toString() }
        assert(reds[4] in 100..200) { reds.toString() }
    }
}
