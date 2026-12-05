package com.ntv2.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ntv2.app.feature.media.domain.KidsFilter

/** Selo da Classificação Indicativa (ClassInd): letra/idade e cor oficiais. */
internal data class ClassIndStyle(val label: String, val bg: Color, val fg: Color)

/** "Livre"/"L" → L verde; 10 azul; 12 amarelo; 14 laranja; 16 vermelho; 18 preto. Outro valor → null. */
internal fun classIndStyle(raw: String?): ClassIndStyle? = when (KidsFilter.parseRating(raw)) {
    0 -> ClassIndStyle("L", Color(0xFF0C9447), Color.White)
    10 -> ClassIndStyle("10", Color(0xFF0F7DC2), Color.White)
    12 -> ClassIndStyle("12", Color(0xFFF8C411), Color.Black)
    14 -> ClassIndStyle("14", Color(0xFFE67824), Color.White)
    16 -> ClassIndStyle("16", Color(0xFFDB2827), Color.White)
    18 -> ClassIndStyle("18", Color(0xFF1D1815), Color.White)
    else -> null
}

@Composable
fun ClassIndBadge(certification: String?, modifier: Modifier = Modifier, tv: Boolean = true) {
    val s = classIndStyle(certification) ?: return
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier
            .size(if (tv) 22.dp else 24.dp)
            .background(s.bg, shape)
            // O 18 é preto: contorno claro para não sumir no fundo escuro.
            .then(if (s.label == "18") Modifier.border(1.dp, Color.White.copy(alpha = 0.6f), shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(s.label, color = s.fg, style = TextStyle(fontSize = if (s.label == "L") 13.sp else 11.sp, fontWeight = FontWeight.ExtraBold))
    }
}
