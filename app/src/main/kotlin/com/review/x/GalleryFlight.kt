package com.review.x

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

data class GalleryPlane(val bitmap: ImageBitmap, val rect: Rect, val viewport: Rect)

data class GalleryAnchor(val bounds: Rect, val visibleBounds: Rect, internal val obscured: Float = 0f) {
    internal val retainedHeight: Float get() = if (obscured > 0f) visibleBounds.top - bounds.top else 0f

    internal fun inOverlay(originOnScreen: Offset): GalleryAnchor = copy(
        bounds = bounds.translate(-originOnScreen), visibleBounds = visibleBounds.translate(-originOnScreen),
    )

    internal fun clipTo(destination: Rect, fraction: Float): Rect {
        val clip = lerpRect(visibleBounds, destination, fraction)
        if (obscured == 0f) return clip
        // Keep the source half of the flight below the bar, regardless of direction.
        val imageTop = clip.top - obscured * (1f - fraction)
        val t = (fraction * 2f - 1f).coerceIn(0f, 1f)
        val edge = visibleBounds.top + minOf(0f, destination.top - visibleBounds.top) * t * t * (3f - 2f * t)
        return Rect(clip.left, maxOf(imageTop, edge).coerceAtMost(clip.bottom), clip.right, clip.bottom)
    }
}

internal fun galleryAnchor(bounds: Rect, visible: Rect, header: Rect?): GalleryAnchor? {
    if (bounds.isEmpty || visible.isEmpty) return null
    if (header == null || header.isEmpty || header.top > visible.top || header.bottom <= visible.top ||
        header.left >= visible.right || header.right <= visible.left
    ) return GalleryAnchor(bounds, visible)
    if (header.bottom >= visible.bottom) return null
    return GalleryAnchor(bounds, Rect(visible.left, header.bottom, visible.right, visible.bottom),
        header.bottom - visible.top)
}

private fun LayoutCoordinates.visibleOnScreen(): Rect? {
    if (!isAttached) return null
    val screen = positionOnScreen().takeIf { it.isSpecified } ?: return null
    return boundsInWindow().translate(screen - positionInWindow())
}

internal fun LayoutCoordinates.galleryAnchor(page: Backdrop?): GalleryAnchor? {
    if (!isAttached) return null
    val screen = positionOnScreen()
    if (!screen.isSpecified) return null
    val visible = boundsInWindow().translate(screen - positionInWindow())
    val bounds = Rect(screen, Size(size.width.toFloat(), size.height.toFloat()))
    return galleryAnchor(bounds, visible, page?.galleryHeader?.visibleOnScreen())
}

class GalleryFlightState(
    val sourceScope: Any?,
    val sourceImage: ImageBitmap?,
    initialIndex: Int,
) {
    var index by mutableIntStateOf(initialIndex)
    var active by mutableStateOf(false)
    internal var retainedHeight by mutableFloatStateOf(0f)
}

internal val LocalGalleryFlight = staticCompositionLocalOf<GalleryFlightState?> { null }

@Composable
internal fun Modifier.hideGallerySource(scope: Any, index: Int): Modifier {
    val flight = LocalGalleryFlight.current ?: return this
    if (flight.sourceScope !== scope || flight.index != index) return this
    return drawWithContent {
        if (!flight.active) drawContent()
        else if (flight.retainedHeight > 0f) {
            // Leave the covered strip available to the live glass backdrop.
            clipRect(bottom = flight.retainedHeight.coerceAtMost(size.height)) { this@drawWithContent.drawContent() }
        }
    }
}

internal fun galleryImagePlane(bounds: Rect, image: Size, crop: Boolean): Rect {
    if (bounds.width <= 0f || bounds.height <= 0f || image.width <= 0f || image.height <= 0f)
        return bounds
    val scaleX = bounds.width / image.width
    val scaleY = bounds.height / image.height
    val scale = if (crop) max(scaleX, scaleY) else min(scaleX, scaleY)
    val width = image.width * scale
    val height = image.height * scale
    return Rect(
        bounds.center.x - width / 2,
        bounds.center.y - height / 2,
        bounds.center.x + width / 2,
        bounds.center.y + height / 2,
    )
}

internal fun galleryHeroProgress(progress: Float, returning: Boolean): Float {
    val value = progress.coerceIn(0f, 1f)
    return if (returning) 1f - FastOutSlowInEasing.transform(1f - value)
    else FastOutSlowInEasing.transform(value)
}

internal data class FlightGeometry(val frame: Rect, val clip: Rect, val image: Rect)

internal fun galleryGeometry(
    source: GalleryAnchor,
    full: Rect,
    image: Size,
    fraction: Float,
    covers: Boolean,
    fullImage: Rect = galleryImagePlane(full, image, crop = false),
    fullClip: Rect = full,
): FlightGeometry {
    val sourceImage = galleryImagePlane(source.bounds, image, crop = covers)
    return FlightGeometry(
        lerpRect(source.bounds, fullClip, fraction),
        source.clipTo(fullClip, fraction),
        lerpRect(sourceImage, fullImage, fraction),
    )
}

private fun lerpRect(start: Rect, end: Rect, fraction: Float) = when {
    fraction <= 0f -> start
    fraction >= 1f -> end
    else -> Rect(
        start.left + (end.left - start.left) * fraction,
        start.top + (end.top - start.top) * fraction,
        start.right + (end.right - start.right) * fraction,
        start.bottom + (end.bottom - start.bottom) * fraction,
    )
}

@Composable
internal fun GalleryFlight(
    source: GalleryAnchor,
    image: ImageBitmap,
    progress: Float,
    viewport: Size,
    sourceRadius: Float,
    sourceCovers: Boolean,
    returning: Boolean,
    closingPlane: GalleryPlane?,
) {
    val routeProgress = if (returning) 1f - progress else progress
    val t = galleryHeroProgress(routeProgress, returning)
    val fraction = if (returning) 1f - t else t
    val full = Rect(0f, 0f, viewport.width, viewport.height)
    val imageSize = Size(image.width.toFloat(), image.height.toFloat())
    val fullImage = closingPlane?.rect ?: galleryImagePlane(full, imageSize, crop = false)
    val fullClip = if (returning) {
        fullImage.intersect(full).intersect(closingPlane?.viewport ?: full)
            .takeUnless { it.isEmpty } ?: full
    } else full
    val (frame, clip, plane) = galleryGeometry(source, full, imageSize, fraction, sourceCovers, fullImage, fullClip)
    val radius = with(LocalDensity.current) { sourceRadius.dp.toPx() } * (1f - fraction)

    Canvas(Modifier.fillMaxSize()) {
        val path = Path().apply {
            addRoundRect(RoundRect(frame, CornerRadius(radius.coerceAtMost(min(frame.width, frame.height) / 2))))
        }
        clipRect(clip.left, clip.top, clip.right, clip.bottom) {
            clipPath(path) {
                translate(plane.left, plane.top) {
                    scale(plane.width / image.width, plane.height / image.height, Offset.Zero) {
                        drawImage(image)
                    }
                }
            }
        }
    }
}

// Same 400 logical px/s threshold and 120 logical px travel as ExtendedImage 8.3.1.
internal fun galleryInertia(velocity: Offset, density: Float): Offset {
    val magnitude = velocity.getDistance()
    return if (density > 0f && magnitude.isFinite() && magnitude >= 400f * density)
        velocity / magnitude * (120f * density)
    else Offset.Zero
}
