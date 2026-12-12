package io.github.maelmbange.thighhigh.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.maelmbange.thighhigh.playback.PulseSource
import io.github.maelmbange.thighhigh.playback.SeekStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class StyleSwitchTest {
    @get:Rule val rule = createComposeRule()

    @After fun reset() {
        Painterly.style = UiStyle.Classic
        Painterly.mode = UiMode.System
    }

    /** Picking another style or mode keeps Settings open (state under the theme survives). */
    @Test fun changingStyleOrModeStaysInSettings() {
        Painterly.style = UiStyle.Classic
        Painterly.mode = UiMode.Dark
        var created = 0
        rule.setContent {
            ThighHighTheme {
                var open by remember { created++; mutableStateOf(true) }
                if (open) {
                    SettingsScreen(
                        PulseSource.Bass, {}, SeekStyle.entries.first(), {}, false, null, {}, Backdrop(), {}, "Pixel", { open = false },
                        onUiStyle = { Painterly.style = it },
                        onUiMode = { Painterly.mode = it },
                    )
                }
            }
        }
        rule.onNodeWithText("Painterly").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(UiStyle.Painterly, Painterly.style)
        rule.onNodeWithText("Paramètres").assertIsDisplayed()
        rule.onNodeWithText("Clair").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(UiMode.Light, Painterly.mode)
        rule.onNodeWithText("Paramètres").assertIsDisplayed()
        rule.onNodeWithText("Classique").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Paramètres").assertIsDisplayed()
        rule.waitForIdle()
        // The screen under the theme was never rebuilt (its state kept).
        assertEquals(1, created)
    }
}
