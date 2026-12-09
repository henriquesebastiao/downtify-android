package com.henriquesebastiao.downtify.feature.devices

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.model.SyncedSong
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private val song = SyncedSong("t1", "a.flac", "Midnight City", "M83", "Hurry Up", 243.0)

@Config(qualifiers = "w411dp-h914dp", sdk = [34])
@RunWith(AndroidJUnit4::class)
class DevicesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: DevicesUiState, actions: DevicesActions = DevicesActions()) {
        compose.setContent { DowntifyTheme { DevicesScreen(state, actions) } }
    }

    @Test
    fun nothingConnectedSaysSoAndKeepsThisDevice() {
        show(DevicesUiState(loaded = true))
        compose.onNodeWithText("This device").assertIsDisplayed()
        compose.onNodeWithText("No other device connected").assertIsDisplayed()
        compose.onNodeWithText("Other devices").assertDoesNotExist()
    }

    @Test
    fun beforeTheFirstAnswerOnlyTheHeaderShows() {
        show(DevicesUiState())
        compose.onNodeWithText("This device").assertDoesNotExist()
        compose.onNodeWithText("No other device connected").assertDoesNotExist()
    }

    @Test
    fun severalDevicesShowWhatTheyPlayAndTheirControls() {
        val calls = mutableListOf<String>()
        show(
            DevicesUiState(
                loaded = true,
                devices = listOf(
                    DeviceRow("a:1", "Pixel 8", song, playing = true, volume = 0.5f, hasSession = true),
                    DeviceRow("b:2", "", volume = null),
                ),
            ),
            DevicesActions(
                onContinueHere = { calls += "continue $it" },
                onTogglePlay = { id, playing -> calls += "toggle $id $playing" },
                onNext = { calls += "next $it" },
                onPrevious = { calls += "previous $it" },
            ),
        )
        compose.onNodeWithText("Pixel 8").assertIsDisplayed()
        compose.onNodeWithText("Midnight City · M83").assertIsDisplayed()
        compose.onNodeWithText("Connected device").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Nothing playing").assertExists()
        // This device's slider, the first device's (it told its volume); the second device has none.
        assertEquals(2, compose.onAllNodesWithContentDescription("Volume").fetchSemanticsNodes().size)

        compose.onNodeWithText("Continue here").performClick()
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithContentDescription("Next").performClick()
        compose.onNodeWithContentDescription("Previous").performClick()
        assertEquals(listOf("continue a:1", "toggle a:1 true", "next a:1", "previous a:1"), calls)
        // The second device has nothing to continue.
        assertEquals(1, compose.onAllNodesWithText("Continue here").fetchSemanticsNodes().size)
    }

    @Test
    fun noGroupMeansNoOutputButtons() {
        show(DevicesUiState(loaded = true, devices = listOf(DeviceRow("a:1", "Pixel 8", song, hasSession = true))))
        compose.onNodeWithText("Play here").assertDoesNotExist()
        compose.onNodeWithText("Play there").assertDoesNotExist()
        compose.onNodeWithText("Leave the group").assertDoesNotExist()
    }

    @Test
    fun aGroupOffersWhereTheSoundPlaysAndLeaving() {
        val calls = mutableListOf<String>()
        show(
            DevicesUiState(
                loaded = true,
                inGroup = true,
                devices = listOf(DeviceRow("a:1", "Living room", song, hasSession = true, sounding = true)),
            ),
            DevicesActions(
                onPlayHere = { calls += "here" },
                onPlayThere = { calls += "there $it" },
                onPlayOnAll = { calls += "all" },
                onLeaveGroup = { calls += "leave" },
            ),
        )
        compose.onNodeWithText("Play here").performClick()
        compose.onNodeWithText("Play on all devices").performClick()
        compose.onNodeWithText("Leave the group").performClick()
        compose.onNodeWithText("Play there").performScrollTo().performClick()
        assertEquals(listOf("here", "all", "leave", "there a:1"), calls)
    }

    @Test
    fun aMuteMemberIsTaggedAndStillControllable() {
        show(
            DevicesUiState(
                loaded = true,
                inGroup = true,
                onlyHere = true,
                devices = listOf(DeviceRow("a:1", "Living room", song, hasSession = true, silent = true)),
            ),
        )
        compose.onNodeWithText("Not sounding").assertIsDisplayed()
        compose.onNodeWithText("Play there").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aSilentFollowerNamesItsLeader() {
        show(DevicesUiState(loaded = true, inGroup = true, remoteLeader = "Living room"))
        compose.onNodeWithText("Playing on Living room").assertIsDisplayed()
    }

    @Test
    fun aFailedTransferShowsAMessage() {
        show(DevicesUiState(loaded = true, failed = true))
        compose.onNodeWithText("Couldn't continue that song here").assertExists()
    }
}
