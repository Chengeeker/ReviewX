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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

data class GalleryPlane(val bitmap: ImageBitmap, val rect: Rect, val viewport: Rect)

internal fun galleryChromeAlpha(scrim: Float): Float {
    val t = (scrim / 0.6f).coerceIn(0f, 1f)
    return 1f - t * t * (3f - 2f * t)
}

@Composable
internal fun Modifier.galleryChromeFade(): Modifier {
    val backdrop = LocalBackdrop.current ?: return this
    return graphicsLayer { alpha = galleryChromeAlpha(backdrop.galleryScrim) }
}

data class GalleryAnchor(val bounds: Rect, val visibleBounds: Rect, internal val obscured: Float = 0f) {
    internal val retainedHeight: Float get() = 0f

    internal fun inOverlay(originOnScreen: Offset): GalleryAnchor = copy(
        bounds = bounds.translate(-originOnScreen), visibleBounds = visibleBounds.translate(-originOnScreen),
    )

    internal fun clipTo(destination: Rect, fraction: Float): Rect = lerpRect(visibleBounds, destination, fraction)
}

internal fun galleryAnchor(bounds: Rect, visible: Rect, header: Rect? = null): GalleryAnchor? {
    if (bounds.isEmpty || visible.isEmpty) return null
    return GalleryAnchor(bounds, visible)
}

internal fun LayoutCoordinates.galleryAnchor(page: Backdrop?): GalleryAnchor? {
    if (!isAttached) return null
    val position = positionInWindow()
    val visible = boundsInWindow()
    val bounds = Rect(position, Size(size.width.toFloat(), size.height.toFloat()))
    return galleryAnchor(bounds, visible)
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

internal fun DrawScope.drawGalleryFlightImage(
    source: GalleryAnchor,
    image: ImageBitmap,
    progress: Float,
    viewport: Size,
    sourceRadiusPx: Float,
    sourceCovers: Boolean,
    returning: Boolean,
    closingPlane: GalleryPlane?,
    offset: Offset = Offset.Zero,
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
    val (rawFrame, rawClip, rawPlane) = galleryGeometry(source, full, imageSize, fraction, sourceCovers, fullImage, fullClip)
    val frame = rawFrame.translate(offset)
    val clip = rawClip.translate(offset)
    val plane = rawPlane.translate(offset)
    val radius = sourceRadiusPx * (1f - fraction)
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
    val radiusPx = with(LocalDensity.current) { sourceRadius.dp.toPx() }
    Canvas(Modifier.fillMaxSize()) {
        drawGalleryFlightImage(source, image, progress, viewport, radiusPx, sourceCovers, returning, closingPlane)
    }
}

// Same 400 logical px/s threshold and 120 logical px travel as ExtendedImage 8.3.1.
internal fun galleryInertia(velocity: Offset, density: Float): Offset {
    val magnitude = velocity.getDistance()
    return if (density > 0f && magnitude.isFinite() && magnitude >= 400f * density)
        velocity / magnitude * (120f * density)
    else Offset.Zero
}
