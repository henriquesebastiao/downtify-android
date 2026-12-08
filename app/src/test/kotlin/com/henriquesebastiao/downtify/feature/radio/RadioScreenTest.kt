package com.henriquesebastiao.downtify.feature.radio

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.player.PlayingRadio
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en")
class RadioScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a failed status request leaves listen available`() {
        var clicks = 0
        compose.setContent {
            DowntifyTheme {
                RadioScreen(RadioUiState(problem = RadioProblem.Network), null, { clicks++ }, {}, {}, {})
            }
        }
        compose.onNodeWithText("Listen").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun `a playing station exposes stop without a second player`() {
        var stops = 0
        compose.setContent {
            DowntifyTheme {
                RadioScreen(RadioUiState(), PlayingRadio("A track", "Artist", null), {}, { stops++ }, {}, {})
            }
        }
        compose.onNodeWithText("Stop listening").performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }
}
