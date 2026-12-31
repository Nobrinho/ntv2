package com.ntv2.app.feature.media.presentation.viewmodel

import com.ntv2.app.feature.media.domain.MediaItemSummary
import com.ntv2.app.feature.media.domain.tdlibMessageId

/** Conversores puros do índice de catálogo (v2) para os modelos da Biblioteca. */

internal fun com.ntv2.app.feature.media.data.index.IndexMovie.toSummary(
    channelId: Long,
    channelTitle: String
): MediaItemSummary = MediaItemSummary(
    mediaId = "${channelId}_${tdlibMessageId(videoMessageId)}",
    channelId = channelId,
    channelTitle = channelTitle,
    title = title,
    caption = null,
    fileName = null,
    // Duração do índice (extra.runtime_min); sem ela, 0 como antes (o Telegram completa ao resolver).
    durationSeconds = (runtimeMin ?: 0) * 60,
    thumbnailPath = null,
    fileId = 0,
    coverAspectRatio = 0f,
    posterPath = posterUrl,
    synopsis = overview,
    year = year?.take(4)?.toIntOrNull(),
    genres = genres.joinToString(", ").ifBlank { null },
    originalTitle = originalTitle,
    backdropPath = backdropUrl,
    logoPath = logoUrl,
    cast = cast,
    tmdbId = tmdbId.toString(),
    trailerUrl = trailerUrl,
    thumbPath = thumbUrl,
    ageRating = certification
)

/** Episódio do índice v2 → unidade reproduzível. Herda pôster/fundo/gêneros da série quando
 *  o episódio não os traz. [mediaId] = channelId_videoMessageId (chave local do progresso). */
internal fun com.ntv2.app.feature.media.data.index.IndexEpisode.toSummary(
    channelId: Long,
    channelTitle: String,
    series: com.ntv2.app.feature.media.data.index.IndexSeries,
    seasonPoster: String? = series.seasonInfo[seasonNumber]?.posterUrl
): MediaItemSummary {
    com.ntv2.app.feature.media.domain.SkipTimes.put("${channelId}_$videoMessageId", skip)
    return toSummaryInternal(channelId, channelTitle, series, seasonPoster)
}

private fun com.ntv2.app.feature.media.data.index.IndexEpisode.toSummaryInternal(
    channelId: Long,
    channelTitle: String,
    series: com.ntv2.app.feature.media.data.index.IndexSeries,
    seasonPoster: String?
): MediaItemSummary = MediaItemSummary(
    mediaId = "${channelId}_$videoMessageId",
    channelId = channelId,
    channelTitle = channelTitle,
    title = title ?: "$code — ${series.title}",
    caption = null,
    fileName = null,
    durationSeconds = (durationMin ?: 0) * 60,
    thumbnailPath = null,
    fileId = 0,
    coverAspectRatio = 0f,
    posterPath = posterUrl ?: seasonPoster ?: series.posterUrl,
    synopsis = overview,
    genres = series.genres.joinToString(", ").ifBlank { null },
    backdropPath = backdropUrl ?: series.backdropUrl,
    logoPath = logoUrl ?: series.logoUrl,
    quality = quality,
    audio = audio,
    tmdbId = series.tmdbId.toString(),
    mediaType = com.ntv2.app.feature.media.domain.MediaType.EPISODE,
    seriesTmdbId = series.tmdbId,
    episodeTmdbId = episodeTmdbId,
    seriesTitle = series.title,
    seasonNumber = seasonNumber,
    episodeNumber = episodeNumber,
    airDate = airDate,
    // O trailer do episódio é sempre o da série.
    trailerUrl = series.trailerUrl
)

/** Série do índice v2 → agrupador não reproduzível (para o card e o overlay de temporadas). */
internal fun com.ntv2.app.feature.media.data.index.IndexSeries.toSeriesSummary(
    channelId: Long,
    channelTitle: String
): com.ntv2.app.feature.media.domain.SeriesSummary =
    com.ntv2.app.feature.media.domain.SeriesSummary(
        tmdbId = tmdbId,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        genres = genres,
        year = year,
        trailerUrl = trailerUrl,
        logoUrl = logoUrl,
        thumbUrl = thumbUrl,
        certification = certification,
        overview = overview?.takeIf { it.isNotBlank() },
        seasons = seasons.map { season ->
            val info = seasonInfo[season.number]
            com.ntv2.app.feature.media.domain.SeasonSummary(
                number = season.number,
                episodes = season.episodes.map { it.toSummary(channelId, channelTitle, this) },
                title = info?.title,
                posterUrl = info?.posterUrl
            )
        }
    ).also(com.ntv2.app.feature.media.domain.EpisodeInfos::register)
