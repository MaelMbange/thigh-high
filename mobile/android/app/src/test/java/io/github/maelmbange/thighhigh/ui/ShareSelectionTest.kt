package io.github.maelmbange.thighhigh.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import io.github.maelmbange.thighhigh.library.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Selection mode of "Tout" (docs/share.md): a long press starts it, taps add or remove tracks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ShareSelectionTest {
    private val ACTIONS = "Actions pour"
    @get:Rule val rule = createComposeRule()

    private val tracks = listOf(
        Track(1, "Soul", "Puggy", null, "Pop rock", null, "/m/soul.mp3"),
        Track(2, "Gang Gang", "Vienna I", null, "Rap", null, "/m/gang.mp3"),
        Track(3, "Tidal", "Moonlake", null, "Électro", null, "/m/tidal.mp3"),
    )

    private fun show(selection: TrackSelection, onMenu: (Track) -> Unit = {}, onPlay: (Track) -> Unit = {}) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ThighHighTheme {
                CompositionLocalProvider(LocalTrackSelection provides selection) {
                    LibraryScreen(
                        tracks = tracks, currentId = null, isPlaying = false, filter = null, genreScan = null,
                        refreshing = false, onRefresh = {}, onTrackClick = onPlay, onTrackLongClick = onMenu,
                        onDelete = {}, onClearFilter = {}, query = "", onQueryChange = {}, onShufflePlay = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
    }

    @Test fun longPressStartsSelectionWithThatTrack() {
        val selection = TrackSelection()
        var menu: Track? = null
        var played: Track? = null
        show(selection, onMenu = { menu = it }, onPlay = { played = it })
        rule.onNodeWithText("Gang Gang").performTouchInput { longClick() }
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue(selection.active)
        assertEquals(setOf(2L), selection.ids)
        // The long press no longer opens the actions.
        assertNull(menu)
        // A tap now checks a track instead of playing it, another unchecks it.
        rule.onNodeWithText("Tidal").performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(setOf(2L, 3L), selection.ids)
        rule.onNodeWithText("Gang Gang").performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(setOf(3L), selection.ids)
        assertNull(played)
        // The ⋮ buttons give way to the checks.
        assertEquals(0, rule.onAllNodesWithContentDescription(ACTIONS, substring = true).fetchSemanticsNodes().size)
        selection.selectAll()
        assertEquals(listOf(1L, 2L, 3L), selection.tracks().map { it.id })
        selection.clear()
        assertFalse(selection.active)
    }

    @Test fun outsideSelectionATapPlaysAndTheMenuButtonOpensActions() {
        val selection = TrackSelection()
        var menu: Track? = null
        var played: Track? = null
        show(selection, onMenu = { menu = it }, onPlay = { played = it })
        rule.onNodeWithText("Soul").performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1L, played?.id)
        assertFalse(selection.active)
        rule.onAllNodesWithContentDescription("$ACTIONS Tidal")[0].performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(3L, menu?.id)
        assertFalse(selection.active)
    }
}
