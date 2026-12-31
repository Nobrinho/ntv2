package com.ntv2.app.feature.media.domain

import org.json.JSONObject

/** Trecho que dá para pular (abertura ou resumo), em ms do vídeo. */
data class SkipSegment(val kind: Kind, val startMs: Long, val endMs: Long) {
    enum class Kind(val label: String) { INTRO("Pular abertura"), RECAP("Pular resumo") }
}

/** O trecho em que [positionMs] está; some 1 s antes do fim, quando pular já não adianta. */
fun List<SkipSegment>.activeAt(positionMs: Long): SkipSegment? =
    firstOrNull { positionMs >= it.startMs && positionMs < it.endMs - 1_000L }

/**
 * `skip` do NBR Studio (`extra.skip` no catálogo, `skip` no índice), ex.:
 * `{"intro": {"start": 2.5, "end": 58}, "recap": null, ...}`, em segundos. Trecho com menos de 5 s é ignorado.
 */
fun parseSkipSegments(skip: JSONObject?): List<SkipSegment> {
    if (skip == null) return emptyList()
    return listOf("recap" to SkipSegment.Kind.RECAP, "intro" to SkipSegment.Kind.INTRO).mapNotNull { (key, kind) ->
        val o = skip.optJSONObject(key) ?: return@mapNotNull null
        val start = o.optDouble("start", Double.NaN)
        val end = o.optDouble("end", Double.NaN)
        if (start.isNaN() || end.isNaN() || start < 0 || end - start < 5) null
        else SkipSegment(kind, (start * 1000).toLong(), (end * 1000).toLong())
    }.sortedBy { it.startMs }
}

/** Volta ao formato do Studio (segundos), para o catálogo local guardar o `skip` vindo do index.json. */
fun List<SkipSegment>.toSkipJson(): JSONObject? = if (isEmpty()) null else JSONObject().also { o ->
    forEach { s -> o.put(if (s.kind == SkipSegment.Kind.INTRO) "intro" else "recap",
        JSONObject().put("start", s.startMs / 1000.0).put("end", s.endMs / 1000.0)) }
}

/**
 * Tempos de pular por mediaId (singleton em memória, como a [UpNextQueue]): o episódio registra os seus ao
 * virar item reproduzível e o player consulta ao abrir. Não precisa passar pela navegação.
 */
object SkipTimes {
    private val map = java.util.concurrent.ConcurrentHashMap<String, List<SkipSegment>>()

    fun put(mediaId: String, segments: List<SkipSegment>) {
        if (segments.isEmpty()) map.remove(mediaKey(mediaId)) else map[mediaKey(mediaId)] = segments
    }

    operator fun get(mediaId: String): List<SkipSegment> = map[mediaKey(mediaId)].orEmpty()
}
