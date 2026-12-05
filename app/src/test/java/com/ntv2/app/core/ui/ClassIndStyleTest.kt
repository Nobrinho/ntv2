package com.ntv2.app.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassIndStyleTest {
    @Test fun `mapeia classificacoes do app para o selo`() {
        assertEquals("L", classIndStyle("Livre")?.label)
        assertEquals("L", classIndStyle("L")?.label)
        assertEquals("12", classIndStyle("12 anos")?.label)
        assertEquals("18", classIndStyle("18")?.label)
        assertNull(classIndStyle(null))
        assertNull(classIndStyle("PG-13"))
    }
}
