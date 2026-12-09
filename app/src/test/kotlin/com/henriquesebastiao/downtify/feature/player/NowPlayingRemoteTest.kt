package com.henriquesebastiao.downtify.feature.player

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.player.sync.RemoteView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private val view = RemoteView(
    song = SyncedSong("t1", "a.flac", "Midnight City", "M83", "Hurry Up", 243.0),
    positionSeconds = 70.0,
    playing = true,
    leaderName = "Living room",
)

@Config(qualifiers = "w411dp-h914dp", sdk = [34])
@RunWith(AndroidJUnit4::class)
class NowPlayingRemoteTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theRemoteShowsTheLeadersSongAndSendsItsButtons() {
        val calls = mutableListOf<String>()
        compose.setContent {
            DowntifyTheme {
                RemoteNowPlaying(
                    view = view,
                    coverUrl = null,
                    actions = RemoteActions(
                        onTogglePlay = { calls += "toggle" },
                        onNext = { calls += "next" },
                        onPrevious = { calls += "previous" },
                        onListenHere = { calls += "listen" },
                        onOpenDevices = { calls += "devices" },
                    ),
                )
            }
        }
        compose.onNodeWithText("Midnight City").assertIsDisplayed()
        compose.onNodeWithText("Playing on Living room").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithContentDescription("Next").performClick()
        compose.onNodeWithContentDescription("Previous").performClick()
        compose.onNodeWithContentDescription("Devices").performClick()
        compose.onNodeWithText("Tap to listen here").performClick()
        assertEquals(listOf("toggle", "next", "previous", "devices", "listen"), calls)
    }

    @Test
    fun theMiniPlayerIsTheSameRemote() {
        var toggles = 0
        compose.setContent {
            DowntifyTheme {
                RemoteMiniPlayer(
                    view = view,
                    coverUrl = null,
                    onOpen = {},
                    actions = RemoteActions(onTogglePlay = { toggles++ }),
                )
            }
        }
        compose.onNodeWithText("Midnight City").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause").performClick()
        assertEquals(1, toggles)
    }
}
