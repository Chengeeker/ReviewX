package com.review.x

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryHeaderFlightTest {
    private val bounds = Rect(20f, 30f, 180f, 190f)
    private val visible = Rect(20f, 45f, 180f, 190f)
    private val bar = Rect(0f, 20f, 400f, 100f)
    private val viewport = Rect(0f, 0f, 400f, 800f)

    @Test fun overlayTranslationKeepsFullCropAndUnclippedBounds() {
        val source = requireNotNull(galleryAnchor(bounds, visible, bar)).inOverlay(Offset(10f, 20f))
        val result = galleryGeometry(source, viewport, Size(2f, 1f), 0f, covers = true)
        assertEquals(Rect(10f, 10f, 170f, 170f), result.frame)
        assertEquals(Rect(10f, 25f, 170f, 170f), result.clip)
        assertEquals(Rect(-70f, 10f, 250f, 170f), result.image)
        assertEquals(0f, source.retainedHeight, 0f)
        assertEquals(0f, source.obscured, 0f)
    }

    @Test fun headerNoLongerMasksOrHidesSource() {
        val clear = GalleryAnchor(bounds, visible)
        assertEquals(clear, galleryAnchor(bounds, visible, null))
        assertEquals(clear, galleryAnchor(bounds, visible, bar))
        assertEquals(clear, galleryAnchor(bounds, visible, Rect(0f, 0f, 400f, 190f)))
        assertNull(galleryAnchor(bounds, Rect.Zero, bar))
        assertNull(galleryAnchor(Rect.Zero, visible, bar))
    }

    @Test fun chromeAlphaSmoothlyFadesOutBeforeFullScrim() {
        assertEquals(1f, galleryChromeAlpha(0f), 0f)
        assertTrue(galleryChromeAlpha(0.3f) in 0.49f..0.51f)
        assertEquals(0f, galleryChromeAlpha(0.6f), 0f)
        assertEquals(0f, galleryChromeAlpha(1f), 0f)
    }
}
