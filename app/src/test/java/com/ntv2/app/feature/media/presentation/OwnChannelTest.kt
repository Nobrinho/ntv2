package com.ntv2.app.feature.media.presentation

import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import com.ntv2.app.feature.media.presentation.state.MediaLibraryUiState
import com.ntv2.app.feature.media.presentation.state.fromOwnChannel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnChannelTest {
    @Test
    fun `trilhas so no NBRlib e no backup, com ou sem indice`() {
        assertTrue(MediaLibraryUiState(activeChannelId = -1003819811669L).ownChannel)
        assertTrue(MediaLibraryUiState(activeChannelId = -1004483833987L).ownChannel)
        assertTrue(MediaLibraryUiState(activeChannelId = -1L, catalogChannel = true).ownChannel)
        assertFalse(MediaLibraryUiState(activeChannelId = -1L).ownChannel)
        assertFalse(MediaLibraryUiState().ownChannel)
    }

    @Test
    fun `continuar assistindo reconhece o canal pelo id do video`() {
        fun card(id: String) = MediaCardUi(
            mediaId = id, channelId = 0L, channelName = "", title = "", caption = null, fileName = null,
            durationSeconds = 0, thumbnailPath = null, posterPath = null, fileId = 0, progress = 0f
        )
        assertTrue(card("-1003819811669_10").fromOwnChannel)
        assertTrue(card("-1004483833987_10").fromOwnChannel)
        assertFalse(card("-1001_10").fromOwnChannel)
        assertFalse(card("x").fromOwnChannel)
    }
}
