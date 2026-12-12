package io.github.maelmbange.thighhigh.ui

import io.github.maelmbange.thighhigh.QueueEntry
import io.github.maelmbange.thighhigh.Repeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpNextTitleTest {
    private fun e(i: Int, t: String) = QueueEntry(index = i, id = i.toLong(), title = t, artist = null, genre = null, duration = null)
    private val heard = listOf(e(0, "Premier"), e(1, "Deuxième"))

    @Test fun nextInQueue() = assertEquals("Suivant", upNextTitle(listOf(e(3, "Suivant")), heard, Repeat.All))
    @Test fun lastTrackLoopingShowsFirst() = assertEquals("Premier", upNextTitle(emptyList(), heard, Repeat.All))
    @Test fun lastTrackNoLoopShowsNothing() = assertNull(upNextTitle(emptyList(), heard, Repeat.Off))
}
