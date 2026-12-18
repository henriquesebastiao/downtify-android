package com.henriquesebastiao.downtify.feature.settings

import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.henriquesebastiao.downtify.core.data.offline.DownloadActivity
import com.henriquesebastiao.downtify.core.data.offline.OfflineLocationChange
import com.henriquesebastiao.downtify.core.data.settings.ThemeMode
import com.henriquesebastiao.downtify.core.data.settings.UserSettings
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.model.AppFont
import com.henriquesebastiao.downtify.core.model.NormalizationLevel
import com.henriquesebastiao.downtify.core.model.OfflineProgress
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(qualifiers = "w411dp-h914dp", sdk = [34])
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: SettingsUiState = SettingsUiState(), actions: SettingsActions = SettingsActions()) {
        compose.setContent { DowntifyTheme { SettingsScreen(state, actions) } }
    }

    @Test
    fun groupsTheSettings() {
        show()
        listOf("Playback", "Downloads", "Appearance", "About", "Server").forEach {
            compose.onNodeWithText(it).performScrollTo().assertExists()
        }
    }

    @Test
    fun playbackLevelUsesTheAppsThreeChoiceGroupWhenNormalizationIsEnabled() {
        var level: NormalizationLevel? = null
        show(
            state = SettingsUiState(settings = UserSettings(normalizeVolume = true)),
            actions = SettingsActions(onNormalizationLevel = { level = it }),
        )
        compose.onNodeWithText("Playback level").performScrollTo().assertExists()
        compose.onNodeWithText("Normal").assertIsSelected()
        compose.onNodeWithText("Louder").performClick()
        assertEquals(NormalizationLevel.Louder, level)
        compose.onNodeWithText("Maximum").performClick()
        assertEquals(NormalizationLevel.Maximum, level)
    }

    @Test
    fun pureBlackIsASwitch() {
        var value: Boolean? = null
        show(actions = SettingsActions(onAmoled = { value = it }))
        compose.onNodeWithText("Pure black").performScrollTo().performClick()
        assertEquals(true, value)
    }

    @Test
    fun theThemeIsAGroupOfThreeChoicesOnTheRow() {
        var theme: ThemeMode? = null
        show(actions = SettingsActions(onTheme = { theme = it }))
        compose.onNodeWithText("System").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Dark").assertIsNotSelected()
        compose.onNodeWithText("Light").performClick()
        assertEquals(ThemeMode.Light, theme)
    }

    @Test
    fun theFloatingNavigationBarIsASwitchThatStartsOn() {
        var value: Boolean? = null
        show(actions = SettingsActions(onFloatingNavBar = { value = it }))
        compose.onNodeWithText("Floating navigation bar").performScrollTo().assertIsOn().performClick()
        assertEquals(false, value)
    }

    @Test
    fun theFontDialogOffersThreeFontsAndReportsTheChoice() {
        var font: AppFont? = null
        show(
            state = SettingsUiState(settings = UserSettings(font = AppFont.System)),
            actions = SettingsActions(onFont = { font = it }),
        )
        // The row shows the current choice.
        compose.onNodeWithText("System font").performScrollTo().assertExists()
        compose.onNodeWithText("Font").performScrollTo().performClick()
        compose.onNodeWithText("Google Sans Flex").assertExists()
        compose.onNodeWithText("Downtify classic").performClick()
        assertEquals(AppFont.Downtify, font)
    }

    @Test
    fun theAboutRowOpensTheAboutScreen() {
        var opened = false
        show(actions = SettingsActions(onOpenAbout = { opened = true }))
        compose.onNodeWithText("About Downtify").performScrollTo().performClick()
        assertEquals(true, opened)
    }

    @Test
    fun signingOutAsksFirst() {
        var unpaired = false
        show(actions = SettingsActions(onUnpair = { unpaired = true }))
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        assertEquals(false, unpaired)
        compose.onNodeWithText("Sign out of this server?").assertExists()
        compose.onNode(hasText("Sign out") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(true, unpaired)
    }

    @Test
    fun theLanguageRowOpensAndroidsAppLanguageSettings() {
        var opened = false
        show(actions = SettingsActions(onOpenLanguage = { opened = true }))
        compose.onNodeWithText("Language").performScrollTo().performClick()
        assertEquals(true, opened)
    }

    @Test
    fun readAheadOffersOffAndThreeCounts() {
        var count: Int? = null
        show(actions = SettingsActions(onReadAhead = { count = it }))
        compose.onNodeWithText("Preload upcoming songs").performScrollTo().performClick()
        compose.onNodeWithText("Songs ahead: 1").assertExists()
        compose.onNodeWithText("Songs ahead: 2").assertExists()
        compose.onNodeWithText("Songs ahead: 3").performClick()
        assertEquals(3, count)
    }

    @Test
    fun cancellingCacheLimitDoesNotPersistAnything() {
        var limit: Int? = null
        show(actions = SettingsActions(onStreamCacheMb = { limit = it }))
        compose.onNodeWithText("Temporary audio cache").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(null, limit)
    }

    @Test
    fun clientCertificateRowPicksWhenUnsetAndOpensDialogWhenSet() {
        var selected = false
        var cleared = false
        show(
            state = SettingsUiState(clientCertificate = "cloudflare-mtls"),
            actions = SettingsActions(
                onSelectClientCertificate = { selected = true },
                onClearClientCertificate = { cleared = true },
            ),
        )
        compose.onNodeWithText("cloudflare-mtls").performScrollTo().assertExists()
        compose.onNodeWithText("Client certificate").performScrollTo().performClick()
        compose.onNodeWithText("Change").assertExists()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(true, cleared)
        assertEquals(false, selected)
    }

    @Test
    fun downloadFolderShowsItsLocationAndOpensTheSystemPicker() {
        var choose = false
        val location = "Android/media/com.henriquesebastiao.downtify"
        show(
            state = SettingsUiState(offlineDirectory = location),
            actions = SettingsActions(onChooseOfflineDirectory = { choose = true }),
        )

        compose.onNodeWithText(location).performScrollTo().assertExists()
        compose.onNodeWithText("Download folder").performClick()
        assertEquals(true, choose)
    }

    @Test
    fun customDownloadFolderCanResetToTheDefault() {
        var reset = false
        show(
            state = SettingsUiState(
                settings = UserSettings(offlineDirectoryUri = "content://music/tree/primary%3AMusic"),
                offlineDirectory = "Music",
            ),
            actions = SettingsActions(onResetOfflineDirectory = { reset = true }),
        )

        compose.onNodeWithText("Use default download folder").performScrollTo().performClick()
        assertEquals(true, reset)
    }

    @Test
    fun downloadFolderReportsMoving() {
        show(state = SettingsUiState(locationChange = OfflineLocationChange.Moving))
        compose.onNodeWithText("Moving offline music…").performScrollTo().assertExists()
    }

    @Test
    fun downloadFolderReportsFailures() {
        show(state = SettingsUiState(locationChange = OfflineLocationChange.Failed(Throwable("denied"))))
        compose.onNodeWithText("Could not move offline music. Check folder access and try again.")
            .performScrollTo().assertExists()
    }

    @Test
    fun downloadAllSongsStartsImmediatelyWhenWithinLimit() {
        var removeLimit: Boolean? = null
        show(
            state = SettingsUiState(librarySongCount = 12, libraryBytes = 500_000_000L),
            actions = SettingsActions(onDownloadAllSongs = { removeLimit = it }),
        )
        compose.onNodeWithText("Download all songs").performScrollTo().performClick()
        assertEquals(false, removeLimit)
    }

    @Test
    fun downloadAllSongsAsksToRemoveLimitWhenLibraryExceedsLimit() {
        var removeLimit: Boolean? = null
        show(
            state = SettingsUiState(
                settings = UserSettings(offlineLimitBytes = 1_000_000_000L),
                librarySongCount = 40,
                libraryBytes = 2_000_000_000L,
            ),
            actions = SettingsActions(onDownloadAllSongs = { removeLimit = it }),
        )
        compose.onNodeWithText("Download all songs").performScrollTo().performClick()
        compose.onNodeWithText("Library exceeds storage limit").assertExists()
        compose.onNodeWithText("Remove limit & download").performClick()
        assertEquals(true, removeLimit)
    }

    @Test
    fun keptAllSongsShowsProgressAndConfirmsRemoval() {
        var removed = false
        show(
            state = SettingsUiState(
                keepAllSongs = true,
                allSongsProgress = OfflineProgress(total = 10, downloaded = 4, bytes = 400_000_000L, overLimit = 0),
                downloadActivity = DownloadActivity.Downloading,
            ),
            actions = SettingsActions(onRemoveAllSongs = { removed = true }),
        )
        compose.onNodeWithText("Downloading 4 of 10").performScrollTo().assertExists()
        compose.onNodeWithText("All songs kept offline").performClick()
        compose.onNodeWithText("Stop keeping all songs offline?").assertExists()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(true, removed)
    }
}
