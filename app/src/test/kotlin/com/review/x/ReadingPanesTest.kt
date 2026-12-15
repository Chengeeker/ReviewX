package com.review.x

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class ReadingPanesTest {
    @Test fun readingNeedsRoomInBothDimensions() {
        assertNull(readingPanes(839.dp, 500.dp))
        assertNull(readingPanes(1200.dp, 1300.dp))
        assertNull(readingPanes(900.dp, 479.dp))
        assertNull(readingPanes(840.dp, 600.dp, leftInset = 110.dp))
        val pair = requireNotNull(readingPanes(840.dp, 480.dp))
        assertEquals(840.dp, pair.listWidth + pair.detailWidth + 16.dp)
        assertEquals(560.dp, readingPanes(1900.dp, 920.dp)?.listWidth)
    }

    @Test fun aPhysicalSeparatorSetsTheBoundaryOnlyWhenBothPanesFit() {
        assertNull(readingPanes(1024.dp, 700.dp, 280.dp to 304.dp))
        assertNull(readingPanes(1024.dp, 700.dp, 598.dp to 618.dp))
        val pair = requireNotNull(readingPanes(820.dp, 660.dp, 350.dp to 370.dp))
        assertEquals(342.dp, pair.listWidth)
        assertEquals(442.dp, pair.detailWidth)
    }
}
