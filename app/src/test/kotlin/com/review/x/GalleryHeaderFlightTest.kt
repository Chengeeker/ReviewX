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

    @Test fun dialogTranslationKeepsFullCropAndOnlyMasksTheVisibleStrip() {
        val source = requireNotNull(galleryAnchor(bounds, visible, bar)).inOverlay(Offset(10f, 20f))
        val result = galleryGeometry(source, viewport, Size(2f, 1f), 0f, covers = true)
        assertEquals(Rect(10f, 10f, 170f, 170f), result.frame)
        assertEquals(Rect(10f, 80f, 170f, 170f), result.clip)
        assertEquals(Rect(-70f, 10f, 250f, 170f), result.image)
        assertEquals(70f, source.retainedHeight, 0f)
        assertEquals(55f, source.obscured, 0f)
    }

    @Test fun movingBarAndAncestorClipsDoNotHideUnrelatedSources() {
        val clear = GalleryAnchor(bounds, visible)
        assertEquals(clear, galleryAnchor(bounds, visible, null))
        assertEquals(clear, galleryAnchor(bounds, visible, bar.translate(Offset(0f, -55f))))
        assertEquals(clear, galleryAnchor(bounds, visible, bar.translate(Offset(180f, 0f))))
        assertEquals(60f, requireNotNull(galleryAnchor(bounds, visible, bar.translate(Offset(0f, -40f)))).visibleBounds.top, 0f)
        assertNull(galleryAnchor(bounds, visible, Rect(0f, 0f, 400f, 190f)))
        assertNull(galleryAnchor(bounds, Rect.Zero, bar))
    }

    @Test fun handoffStaysBelowBarAndPreservesZoomedDestination() {
        val source = requireNotNull(galleryAnchor(bounds, visible, bar))
        val zoomClip = Rect(0f, 12f, 400f, 760f)
        for (fraction in listOf(0f, .2f, .5f)) assertEquals(bar.bottom, source.clipTo(zoomClip, fraction).top, 0f)
        assertTrue(source.clipTo(zoomClip, .75f).top in zoomClip.top..bar.bottom)
        assertEquals(zoomClip, source.clipTo(zoomClip, 1f))
        val below = Rect(0f, 210f, 400f, 590f)
        assertEquals(below, source.clipTo(below, 1f))
    }
}
