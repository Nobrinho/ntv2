package com.ntv2.app.feature.media.presentation.viewmodel

import com.ntv2.app.core.player.progress.PlaybackProgressPolicy
import com.ntv2.app.core.player.progress.WatchedItem
import com.ntv2.app.feature.media.domain.MediaItemSummary
import com.ntv2.app.feature.media.domain.mediaKey
import com.ntv2.app.feature.media.domain.SeriesSummary

/** Episódio dentro da sua série; [following] = os seguintes, em ordem (autoplay). */
internal class EpisodeRef(val series: SeriesSummary, private val ordered: List<MediaItemSummary>, private val index: Int) {
    val episode: MediaItemSummary get() = ordered[index]
    val following: List<MediaItemSummary> get() = ordered.drop(index + 1)
    val next: EpisodeRef? get() = if (index < ordered.lastIndex) EpisodeRef(series, ordered, index + 1) else null
}

/** Localiza o episódio pelo mediaId, com o id da mensagem no formato do Bot API ou do TDLib. */
internal class EpisodeLookup(series: List<SeriesSummary>) {
    private val byKey = HashMap<String, EpisodeRef>().apply {
        series.forEach { s ->
            val ordered = s.seasons.sortedBy { it.number }.flatMap { it.episodes.sortedBy { e -> e.episodeNumber } }
            ordered.forEachIndexed { i, ep -> put(mediaKey(ep.mediaId), EpisodeRef(s, ordered, i)) }
        }
    }

    fun find(mediaId: String): EpisodeRef? = byKey[mediaKey(mediaId)]
}

/**
 * Uma entrada do "Continuar assistindo": título avulso ([episode] null) ou uma série no episódio a ver.
 * [mediaId] é o id a tocar: o do histórico, se houver, porque é nele que a posição está salva.
 */
internal class ContinueEntry(val item: WatchedItem, val episode: EpisodeRef?, val progress: Float, val mediaId: String = item.mediaId)

/**
 * "Continuar assistindo" a partir do histórico (mais recente primeiro): um item por série, no último
 * episódio visto ou no seguinte se ele acabou; série em dia fica de fora. Episódio desconhecido do
 * índice conta como título avulso.
 */
internal fun continueEntries(history: List<WatchedItem>, episodes: EpisodeLookup, limit: Int = 20): List<ContinueEntry> {
    // Invertido: com o mesmo episódio nos dois formatos de id, fica o mais recente.
    val byKey = history.asReversed().associateBy { mediaKey(it.mediaId) }
    fun fraction(i: WatchedItem) = if (i.durationMs > 0L) (i.lastPositionMs.toFloat() / i.durationMs).coerceIn(0f, 1f) else 0f
    val seen = HashSet<Long>()
    val out = ArrayList<ContinueEntry>(limit)
    for (item in history) {
        if (out.size == limit) break
        val resumable = PlaybackProgressPolicy.isResumable(item.lastPositionMs, item.durationMs)
        val ref = episodes.find(item.mediaId)
        if (ref == null) {
            if (resumable) out += ContinueEntry(item, null, fraction(item))
            continue
        }
        // Só aberto por alguns segundos: quem decide a série é o episódio visto antes dele.
        if (!resumable && !item.completed) continue
        if (!seen.add(ref.series.tmdbId)) continue
        if (resumable && !PlaybackProgressPolicy.isFinished(item.lastPositionMs, item.durationMs)) {
            out += ContinueEntry(item, ref, fraction(item))
            continue
        }
        val next = ref.next ?: continue
        val started = byKey[mediaKey(next.episode.mediaId)]?.takeIf {
            PlaybackProgressPolicy.isResumable(it.lastPositionMs, it.durationMs) &&
                !PlaybackProgressPolicy.isFinished(it.lastPositionMs, it.durationMs)
        }
        out += ContinueEntry(item, next, started?.let(::fraction) ?: 0f, started?.mediaId ?: next.episode.mediaId)
    }
    return out
}
