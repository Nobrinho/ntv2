package com.ntv2.app.feature.media.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ntv2.app.feature.media.presentation.state.MediaCardUi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeHeroPhoneTest {
    @get:Rule
    val rule = createComposeRule()

    private fun card(id: String) = MediaCardUi(
        mediaId = id, channelId = 1, channelName = "c", title = "T$id", caption = null,
        fileName = null, durationSeconds = 0, thumbnailPath = null, fileId = 0
    )

    // Crash da 0.12.10: destaque de Filmes no 3º item, aba Séries com 2 itens -> IndexOutOfBounds.
    @Test
    fun trocarParaListaMenorNaoQuebra() {
        var items by mutableStateOf((0..4).map { card("f$it") })
        var opened: MediaCardUi? = null
        rule.setContent {
            HomeHeroPhone(items, showCovers = false, animationsEnabled = false, onPlay = {}, onDetails = { opened = it })
        }
        repeat(2) { page ->
            rule.onNodeWithText("Tf$page").performTouchInput { swipeLeft() }
            rule.waitForIdle()
        }
        rule.onNodeWithText("Tf2").assertExists()

        items = listOf(card("s0"), card("s1"))
        rule.waitForIdle()

        rule.onNodeWithText("Ts0").performClick()
        rule.runOnIdle { check(opened?.mediaId == "s0") }
    }
}
