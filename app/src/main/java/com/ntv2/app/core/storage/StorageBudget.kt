package com.ntv2.app.core.storage

import android.os.Build
import kotlin.math.min

/**
 * Limites de disco derivados do tamanho da partição. O Android (e o Fire OS) avisa "armazenamento
 * baixo" quando o livre cai abaixo de min(5% do total, 500 MB); até o Android 8, 10%. O app precisa parar de baixar
 * ANTES disso — o guarda antigo (300 MB fixos) deixava o disco passar do limiar do sistema e o
 * Fire OS mostrava o aviso sugerindo desinstalar apps.
 */
object StorageBudget {
    private const val MB = 1024L * 1024L
    // StorageManager.DEFAULT_THRESHOLD_PERCENTAGE no AOSP: 10 no 6.0 e 7.1, 5 no 9 em diante.
    private val SYSTEM_LOW_PERCENT = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) 5L else 10L
    private const val SYSTEM_LOW_MAX_BYTES = 500L * MB

    /** Folga acima do limiar do sistema que nunca consumimos com download de vídeo. */
    const val SAFETY_MARGIN_BYTES = 100L * MB

    /**
     * Espaço extra exigido para INICIAR uma reprodução: a menor janela de disco que o player usa
     * (ver StreamProfiles.forMedia). Menos que isso, o vídeo começava e travava no meio.
     */
    const val START_HEADROOM_BYTES = 200L * MB

    /**
     * Livre mínimo quando o usuário aceitou tocar com pouco espaço: já dentro da faixa em que o sistema
     * avisa, mas longe do disco cheio (que derruba o TDLib e fecha o app).
     */
    const val TIGHT_FLOOR_BYTES = 150L * MB

    /** O vídeo atual foi iniciado com pouco espaço, com o aceite do usuário (ver PlaybackController). */
    @Volatile
    var tightMode = false

    /** Teto do cache de pôsteres/miniaturas/avatares do TDLib. */
    const val IMAGE_CACHE_MAX_BYTES = 150L * MB

    /** Teto do cache de imagens em situação de emergência (disco baixo). */
    const val IMAGE_CACHE_EMERGENCY_BYTES = 40L * MB

    /** Limiar em que o sistema passa a avisar armazenamento baixo. */
    fun systemLowThreshold(totalBytes: Long, percent: Long = SYSTEM_LOW_PERCENT): Long =
        min(totalBytes.coerceAtLeast(0L) * percent / 100L, SYSTEM_LOW_MAX_BYTES)

    /** Abaixo desse livre o player para de baixar adiante (degrada em vez de lotar o aparelho). */
    fun downloadFloor(totalBytes: Long): Long {
        val normal = systemLowThreshold(totalBytes) + SAFETY_MARGIN_BYTES
        return if (tightMode) min(normal, TIGHT_FLOOR_BYTES) else normal
    }

    /** Livre mínimo para começar a tocar um vídeo. */
    fun startFloor(totalBytes: Long): Long = downloadFloor(totalBytes) + START_HEADROOM_BYTES

    /** Livre mínimo para o usuário poder continuar mesmo com pouco espaço. */
    fun canStartTight(freeBytes: Long): Boolean = freeBytes >= TIGHT_FLOOR_BYTES + START_HEADROOM_BYTES

    fun canDownload(freeBytes: Long, totalBytes: Long): Boolean = freeBytes >= downloadFloor(totalBytes)

    fun canStartPlayback(freeBytes: Long, totalBytes: Long): Boolean = freeBytes >= startFloor(totalBytes)
}
