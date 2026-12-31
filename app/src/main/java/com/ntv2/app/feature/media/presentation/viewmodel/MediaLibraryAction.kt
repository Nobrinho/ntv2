package com.ntv2.app.feature.media.presentation.viewmodel

import com.ntv2.app.feature.media.domain.MediaItemSummary
import com.ntv2.app.feature.media.presentation.state.MediaCardUi

sealed interface MediaLibraryAction {
    data object Load : MediaLibraryAction
    data object Refresh : MediaLibraryAction
    data class SearchChanged(val query: String) : MediaLibraryAction
    data object SubmitSearch : MediaLibraryAction
    data class SearchByFilter(val filter: com.ntv2.app.feature.media.presentation.state.SearchFilter) : MediaLibraryAction
    data class SetSearchFilters(val filters: com.ntv2.app.feature.media.presentation.state.SearchFilters) : MediaLibraryAction
    data object LoadMoreSearch : MediaLibraryAction
    data object ClearOpenVideoState : MediaLibraryAction
    data class VideoFocused(val mediaId: String) : MediaLibraryAction
    data class OpenVideo(val media: MediaCardUi) : MediaLibraryAction
    /** Reproduz um episódio a partir do overlay de série (converte o summary em card e abre).
     *  [following] = episódios seguintes da série, em ordem, para o autoplay encadear até o fim. */
    data class OpenEpisode(
        val summary: MediaItemSummary,
        val following: List<MediaItemSummary> = emptyList(),
        /** Do início: apaga o progresso salvo antes de abrir o player. */
        val restart: Boolean = false
    ) : MediaLibraryAction
    /** Toca do início: apaga o progresso salvo antes de abrir o player. */
    data class RestartVideo(val media: MediaCardUi) : MediaLibraryAction
    data class LoadMoreChannel(val channelId: Long) : MediaLibraryAction
    data object LoadMore : MediaLibraryAction
    /** Subiu perto do início com o topo descartado: busca a página de mensagens mais novas. */
    data object LoadPrevious : MediaLibraryAction
    data class SelectActiveChannel(val channelId: Long) : MediaLibraryAction
    /** Filtro de tempo do topo: grava o mesmo ajuste das Configurações. */
    data class SetMinDuration(val minutes: Int) : MediaLibraryAction
    /** Alterna entre a grade de Filmes e a de Séries (canal ativo). */
    data class SelectTab(val tab: com.ntv2.app.feature.media.presentation.state.LibraryTab) : MediaLibraryAction
    /** Abriu uma série (grade): carrega o progresso salvo dos episódios para o overlay. */
    data class OpenSeries(val series: com.ntv2.app.feature.media.domain.SeriesSummary) : MediaLibraryAction
    /** Detalhes de filme na tela (abriu ou voltou do player): relê o progresso salvo para o "Continuar". */
    data class RefreshDetailsProgress(val mediaId: String) : MediaLibraryAction
    /** Temporada escolhida nos detalhes da série; sobrevive à ida ao player. */
    data class SelectSeason(val seriesTmdbId: Long, val season: Int) : MediaLibraryAction
    data object ConsumeNavigation : MediaLibraryAction
    data object ConsumeReturnToDetails : MediaLibraryAction
    data object ScreenResumed : MediaLibraryAction
    data object ClearError : MediaLibraryAction
    /** Usuário abriu os Detalhes: começa a baixar o início do vídeo em segundo plano. */
    data class DetailsOpened(val media: MediaCardUi) : MediaLibraryAction
    /** Fechou os Detalhes sem assistir: cancela o pré-download. */
    data class DetailsClosed(val mediaId: String) : MediaLibraryAction
    /**
     * Usuário reportou um problema na mídia: vai pelo backend (RPC submit_report) ou, sem ele, por DM
     * no Telegram; o que não sair fica na fila. [onResult] recebe o resultado para o diálogo mostrar.
     */
    data class ReportMedia(
        val media: MediaCardUi,
        val reason: com.ntv2.app.feature.media.presentation.MediaReportReason,
        val note: String? = null,
        val onResult: (com.ntv2.app.feature.media.data.report.ReportOutcome) -> Unit = {}
    ) : MediaLibraryAction
    /** Como [ReportMedia], para um episódio; [title] identifica série e número. */
    data class ReportEpisode(
        val episode: MediaItemSummary,
        val title: String,
        val reason: com.ntv2.app.feature.media.presentation.MediaReportReason,
        val note: String? = null,
        val onResult: (com.ntv2.app.feature.media.data.report.ReportOutcome) -> Unit = {}
    ) : MediaLibraryAction
    /** Adiciona/remove o título da "Minha lista". */
    data class ToggleFavorite(val media: MediaCardUi) : MediaLibraryAction
    /** Minha lista nos Detalhes da série (vale mesmo sem o card dela na grade atual). */
    data class ToggleSeriesFavorite(val series: com.ntv2.app.feature.media.domain.SeriesSummary) : MediaLibraryAction
    /** Remove um título do histórico. */
    data class RemoveFromHistory(val mediaId: String) : MediaLibraryAction
    /** Limpa todo o histórico. */
    data object ClearHistory : MediaLibraryAction
}
