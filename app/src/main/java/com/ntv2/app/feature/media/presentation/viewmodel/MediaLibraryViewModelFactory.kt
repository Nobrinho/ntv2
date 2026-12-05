package com.ntv2.app.feature.media.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.ntv2.app.feature.channels.domain.ChannelRepository
import com.ntv2.app.core.player.progress.PlaybackProgressStore
import com.ntv2.app.core.library.UserLibraryRepository
import com.ntv2.app.feature.media.domain.MediaDetailsCache
import com.ntv2.app.feature.media.domain.MediaRepository
import com.ntv2.app.feature.settings.domain.SettingsRepository

class MediaLibraryViewModelFactory(
    private val mediaRepository: MediaRepository,
    private val channelRepository: ChannelRepository,
    private val settingsRepository: SettingsRepository,
    private val progressStore: PlaybackProgressStore,
    private val userLibraryRepository: UserLibraryRepository? = null,
    private val mediaDetailsCache: MediaDetailsCache,
    private val gridStep: Int = 2,
    private val searchIndexRepository: com.ntv2.app.feature.media.data.index.SearchIndexRepository? = null,
    private val catalogSearch: com.ntv2.app.feature.media.data.index.CatalogSearch? = null,
    private val videoPrefetcher: com.ntv2.app.core.player.prefetch.VideoPrefetcher? = null,
    private val maxRetainedItems: Int = MAX_RETAINED_ITEMS,
    private val mediaReporter: com.ntv2.app.feature.media.data.report.MediaReporter? = null,
    private val upNextQueue: com.ntv2.app.feature.media.domain.UpNextQueue? = null,
    private val multiPartPreparer: com.ntv2.app.feature.media.domain.MultiPartPreparer? = null,
    // Eventos media_open/search_empty (null = sem telemetria, ex.: testes).
    private val telemetry: com.ntv2.app.core.backend.telemetry.Telemetry? = null,
    private val trailerPreviewRemote: () -> Boolean = { true },
    private val kidsMaxRating: kotlinx.coroutines.flow.Flow<Int?>? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MediaLibraryViewModel::class.java)) {
            return MediaLibraryViewModel(
                mediaRepository = mediaRepository,
                channelRepository = channelRepository,
                settingsRepository = settingsRepository,
                progressStore = progressStore,
                userLibraryRepository = userLibraryRepository,
                mediaDetailsCache = mediaDetailsCache,
                gridStep = gridStep,
                searchIndexRepository = searchIndexRepository,
                catalogSearch = catalogSearch,
                videoPrefetcher = videoPrefetcher,
                mediaReporter = mediaReporter,
                maxRetainedItems = maxRetainedItems,
                upNextQueue = upNextQueue,
                multiPartPreparer = multiPartPreparer,
                telemetry = telemetry,
                trailerPreviewRemote = trailerPreviewRemote,
                kidsMaxRating = kidsMaxRating
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
