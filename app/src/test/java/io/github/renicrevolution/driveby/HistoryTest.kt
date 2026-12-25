package io.github.renicrevolution.driveby

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    private val files = (14 downTo 1).map { Entry("content://example/$it", "Trip-$it.pdf", null, "application/pdf") }

    @Test fun homeShowsOnlyTenNewest() {
        assertEquals((14 downTo 5).map { "Trip-$it.pdf" }, historyView(files, false).map { it.name })
    }

    @Test fun allIncludesOlderFilesInOrder() {
        assertEquals(files, historyView(files, true))
        assertEquals(listOf(files.last()), historyView(files, true, " trip-1.PDF "))
    }

    @Test fun smallLibraryDoesNotAddFakeRows() {
        for (size in 0..10) assertEquals(files.take(size), historyView(files.take(size), false))
    }

    @Test fun sameNameDoesNotMergeDifferentUris() {
        val same = files.map { it.copy(name = "image.jpg") }
        assertEquals(same.take(10), historyView(same, false))
        assertEquals(same, historyView(same, true))
    }
}
