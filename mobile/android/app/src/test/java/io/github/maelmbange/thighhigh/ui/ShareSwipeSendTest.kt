package io.github.maelmbange.thighhigh.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import io.github.maelmbange.thighhigh.library.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Envoi rapide (docs/share.md v1.3): a row swiped to the right goes to the default device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ShareSwipeSendTest {
    @get:Rule val rule = createComposeRule()

    private val tracks = listOf(
        Track(1, "Soul", "Puggy", null, "Pop rock", null, "/m/soul.mp3"),
        Track(2, "Gang Gang", "Vienna I", null, "Rap", null, "/m/gang.mp3"),
    )

    private fun show(selection: TrackSelection, sent: MutableList<Track>, deleted: MutableList<Track>) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ThighHighTheme {
                CompositionLocalProvider(
                    LocalTrackSelection provides selection,
                    LocalSwipeSend provides SwipeSend("Wetwork") { sent += it },
                ) {
                    LibraryScreen(
                        tracks = tracks, currentId = null, isPlaying = false, filter = null, genreScan = null,
                        refreshing = false, onRefresh = {}, onTrackClick = {}, onTrackLongClick = {},
                        onDelete = { deleted += it }, onClearFilter = {}, query = "", onQueryChange = {}, onShufflePlay = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
    }

    @Test fun swipeRightSendsAndSpringsBack() {
        val sent = mutableListOf<Track>()
        val deleted = mutableListOf<Track>()
        show(TrackSelection(), sent, deleted)
        rule.onNodeWithText("Gang Gang").performTouchInput { swipeRight(startX = left + 10f, endX = right - 10f) }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(listOf(2L), sent.map { it.id })
        assertTrue(deleted.isEmpty())
        // A swipe to the left still only opens the delete action.
        rule.onNodeWithText("Soul").performTouchInput { swipeLeft() }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(listOf(2L), sent.map { it.id })
    }

    @Test fun aShortPullDoesNotSend() {
        val sent = mutableListOf<Track>()
        show(TrackSelection(), sent, mutableListOf())
        rule.onNodeWithText("Soul").performTouchInput { swipeRight(startX = left + 10f, endX = left + 120f) }
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue(sent.isEmpty())
    }

    @Test fun noSwipeSendInSelectionMode() {
        val sent = mutableListOf<Track>()
        val selection = TrackSelection()
        show(selection, sent, mutableListOf())
        rule.onNodeWithText("Soul").performTouchInput { longClick() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("Gang Gang").performTouchInput { swipeRight(startX = left + 10f, endX = right - 10f) }
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue(sent.isEmpty())
    }
}
