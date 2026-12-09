package com.ntv2.app.feature.media.domain

/** Um episódio "a seguir" já resolvido (fileId pronto), para o autoplay ao terminar o atual. */
data class UpNextEpisode(
    val mediaId: String,
    val fileId: Int,
    val title: String,
    val channelName: String,
    val durationSeconds: Int,
    val fileName: String?,
    val thumbnailPath: String?,
    /** Logo do título (a da série); o aviso de próximo episódio mostra ela antes da capa. */
    val logoPath: String? = null
)

/**
 * Fila "próximo episódio" em memória (singleton). A Biblioteca registra, ao iniciar um episódio, o
 * próximo da mesma série (já resolvido no TDLib) sob a chave do episódio atual. A tela de reprodução
 * consulta por [mediaId] ao chegar ao fim e oferece/reproduz o seguinte. Fora de séries fica vazia.
 */
class UpNextQueue {
    private val map = java.util.concurrent.ConcurrentHashMap<String, UpNextEpisode>()

    fun put(afterMediaId: String, next: UpNextEpisode) {
        map[afterMediaId] = next
    }

    fun nextAfter(mediaId: String): UpNextEpisode? = map[mediaId]

    fun clear(mediaId: String) {
        map.remove(mediaId)
    }

    /**
     * Encadeia a série a partir de [currentMediaId]: cada episódio de [following] (em ordem) vira o
     * próximo do anterior, para o autoplay seguir até o fim. Para no primeiro que [resolve] não
     * conseguir; o último resolvido fica sem próximo.
     *
     * Os [eager] primeiros saem na hora; antes do resto roda [beforeRest] (ex.: uma pausa), para não
     * resolver a série inteira no TDLib justo enquanto o player começa a tocar.
     */
    suspend fun <T> registerChain(
        currentMediaId: String,
        following: List<T>,
        eager: Int = Int.MAX_VALUE,
        beforeRest: suspend () -> Unit = {},
        resolve: suspend (T) -> UpNextEpisode?
    ) {
        var after = currentMediaId
        for ((i, item) in following.withIndex()) {
            if (i == eager) beforeRest()
            val episode = resolve(item) ?: return
            put(after, episode)
            after = episode.mediaId
        }
        clear(after)
    }
}
