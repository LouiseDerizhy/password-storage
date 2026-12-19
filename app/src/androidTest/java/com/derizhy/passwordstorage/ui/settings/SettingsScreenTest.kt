package com.derizhy.passwordstorage.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.domain.AppLanguage
import com.derizhy.passwordstorage.domain.ThemeMode
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings layout: Appearance (theme, language) · Security · Privacy · About, and its events. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<SettingsEvent>()

    private fun str(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    private fun launch(state: SettingsUiState = SettingsUiState()) {
        compose.setContent {
            PasswordStorageTheme {
                SettingsScreen(
                    state = state,
                    onEvent = { events += it },
                    onBack = {},
                    onChangePin = {},
                    onExport = {},
                    onImport = {},
                    versionName = "9.9.9",
                )
            }
        }
        compose.waitForIdle()
    }

    @Test fun sectionsAreHeadingsInOrderAndAboutShowsVersionLicenseAndAuthor() {
        launch()
        listOf(
            R.string.settings_section_appearance,
            R.string.settings_section_security,
            R.string.settings_section_privacy,
            R.string.settings_section_about,
        ).forEach { id ->
            compose.onNode(hasText(str(id)) and isHeading()).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText(str(R.string.settings_privacy_body)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(str(R.string.settings_about_version, "9.9.9")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(str(R.string.settings_about_license)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(str(R.string.settings_credit)).performScrollTo().assertIsDisplayed()
    }

    @Test fun currentThemeIsSelectedAndTappingAnotherSendsIt() {
        launch(SettingsUiState(themeMode = ThemeMode.LIGHT))
        compose.onNodeWithText(str(R.string.settings_theme_light)).assertIsSelected()
        compose.onNodeWithText(str(R.string.settings_theme_dark)).performClick()
        assertEquals(listOf<SettingsEvent>(SettingsEvent.SetTheme(ThemeMode.DARK)), events)
    }

    @Test fun languageOptionsShowTheirOwnNamesAndTappingSendsTheChoice() {
        launch(SettingsUiState(language = AppLanguage.SYSTEM))
        // "System" appears twice (theme and language); the language one is the second.
        compose.onAllNodesWithText(str(R.string.settings_option_system))[1].assertIsSelected()
        compose.onNodeWithText(str(R.string.language_indonesian)).performClick()
        assertEquals(listOf<SettingsEvent>(SettingsEvent.SetLanguage(AppLanguage.INDONESIAN)), events)
    }

    @Test fun lockNowSendsTheEvent() {
        launch()
        compose.onNodeWithText(str(R.string.settings_lock_now)).performScrollTo().performClick()
        assertEquals(listOf<SettingsEvent>(SettingsEvent.LockNow), events)
    }
}
