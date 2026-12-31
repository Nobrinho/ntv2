package com.ntv2.app.feature.playback.presentation

import com.ntv2.app.core.multipart.PartsSnapshot

/**
 * Textos de um vídeo dividido em partes para o carregamento e o painel "Estado da rede". Funções puras (a
 * tela só as exibe), para testar na JVM sem Compose.
 */
internal object PartsTexts {

    /** "820 MB / 2,1 GB (39%)"; sem o total conhecido, só o baixado. */
    fun loadedText(downloaded: Long, total: Long): String =
        if (total <= 0L) formatBytes(downloaded)
        else "${formatBytes(downloaded)} / ${formatBytes(total)} (${(downloaded * 100.0 / total).toInt()}%)"

    /** Dica enquanto o player espera o começo: o índice do MKV pode estar no fim do arquivo (última parte). */
    fun indexHint(parts: PartsSnapshot?, episode: Boolean = false): String =
        if (parts == null) {
            "Este vídeo precisa baixar mais dados antes de começar (índice no fim do arquivo)."
        } else {
            "${if (episode) "Este episódio" else "Este filme"} precisa ler o índice no fim do arquivo (parte ${parts.partCount} de ${parts.partCount}) " +
                "antes de começar."
        }
}
