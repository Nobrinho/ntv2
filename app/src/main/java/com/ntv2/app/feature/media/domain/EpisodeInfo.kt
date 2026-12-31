package com.ntv2.app.feature.media.domain

internal fun tdlibMessageId(messageId: Long): Long = if (messageId in 1..0xFFFFF) messageId shl 20 else messageId

/** O mesmo vídeo pode vir com o id do Bot API (índice) ou do TDLib (grade do canal): os dois dão a mesma chave. */
internal fun mediaKey(mediaId: String): String {
    val message = mediaId.substringAfterLast('_').toLongOrNull() ?: return mediaId
    return mediaId.substringBeforeLast('_') + "_" + tdlibMessageId(message)
}

/** Posição do episódio na série, para o player. [total] = o que se conhece da temporada (pode faltar episódio). */
data class EpisodeInfo(
    val seriesTitle: String,
    val season: Int,
    val seasonLabel: String,
    val number: Int,
    val total: Int
) {
    /** "Ep. 1/10 · Nome"; sem nome próprio ("Episódio 1" ou "S01E01 — Série"), só "Ep. 1/10". */
    fun titleLine(title: String): String =
        listOfNotNull("Ep. $number/$total", title.takeUnless { it.isBlank() || it.endsWith("— $seriesTitle") || it.matches(GENERIC_NAME) })
            .joinToString(" · ")

    /** "Série · Temporada 1". */
    val seriesLine: String get() = "$seriesTitle · $seasonLabel"

    /** "T1 E3 de 10". */
    val shortLine: String get() = "T$season E$number de $total"
}

private val GENERIC_NAME = Regex("epis[oó]dio\\s*\\d+", RegexOption.IGNORE_CASE)

/** [EpisodeInfo] por mediaId (singleton em memória, como o [SkipTimes]): a série registra, o player consulta. */
object EpisodeInfos {
    private val map = java.util.concurrent.ConcurrentHashMap<String, EpisodeInfo>()

    fun register(series: SeriesSummary) = series.seasons.forEach { season ->
        val numbers = season.episodes.mapNotNull { it.episodeNumber }.distinct()
        // O maior número também conta: temporada com buracos nunca mostra "8/5".
        val total = maxOf(numbers.size, numbers.maxOrNull() ?: 0)
        season.episodes.forEach { episode ->
            val number = episode.episodeNumber ?: return@forEach
            map[mediaKey(episode.mediaId)] = EpisodeInfo(series.title, season.number, season.label, number, total)
        }
    }

    operator fun get(mediaId: String): EpisodeInfo? = map[mediaKey(mediaId)]
}
