package org.toneshelf.presentation.screens

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.toneshelf.R
import org.toneshelf.data.database.HiddenTrack

@RunWith(AndroidJUnit4::class)
class HiddenTracksDialogTest {
    @get:Rule val ui = createComposeRule()

    @Test fun canFindAndRestoreTheLastOfFiftyTracks() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        var restored: String? = null
        ui.setContent {
            var tracks by remember {
                mutableStateOf((1..50).map { HiddenTrack("/quiet/track-$it.wav", "Test $it") })
            }
            HiddenTracksDialog(tracks, {}) { path ->
                restored = path
                tracks = tracks.filterNot { it.path == path }
            }
        }
        ui.onNodeWithText(ctx.getString(R.string.shelf_hidden_search)).performTextInput("track-50")
        ui.onNodeWithText("Test 50").assertIsDisplayed()
        ui.onNodeWithText("Test 1").assertDoesNotExist()
        ui.onNodeWithText(ctx.getString(R.string.shelf_restore)).performClick()
        ui.onNodeWithText(ctx.getString(R.string.shelf_hidden_empty)).assertIsDisplayed()
        ui.runOnIdle { assertEquals("/quiet/track-50.wav", restored) }
    }
}
