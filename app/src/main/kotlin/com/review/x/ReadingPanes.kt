package com.review.x

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo

/** Pane bounds are calculated in the host window, before the keyboard resizes either page. */
internal data class ReadingPanes(val listWidth: Dp, val detailWidth: Dp)

internal fun readingPanes(
    width: Dp, height: Dp, hinge: Pair<Dp, Dp>? = null,
    leftInset: Dp = 0.dp, rightInset: Dp = 0.dp,
): ReadingPanes? {
    if (height < 480.dp || width <= height) return null
    if (hinge != null) {
        val list = hinge.first - 8.dp
        val detail = width - hinge.second - 8.dp
        if (list - leftInset < 316.dp || detail - rightInset < 416.dp) return null
        return ReadingPanes(list, detail)
    }
    val usable = width - leftInset - rightInset
    if (width < 840.dp || usable < 748.dp) return null
    val list = (usable * .41f).coerceIn(316.dp, minOf(560.dp, usable - 432.dp))
    return ReadingPanes(list + leftInset, usable - list - 16.dp + rightInset)
}

@Composable
internal fun currentReadingPanes(): ReadingPanes? {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val width = with(density) { size.width.toDp() }
    val height = with(density) { size.height.toDp() }
    if (width <= height || height < 480.dp || width < 748.dp) return null
    val activity = LocalActivity.current
    val info = if (activity == null) null else remember(activity) {
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity)
    }.collectAsStateWithLifecycle<WindowLayoutInfo?>(initialValue = null).value
    val separator = info?.displayFeatures?.filterIsInstance<FoldingFeature>()
        ?.firstOrNull { it.isSeparating || it.occlusionType == FoldingFeature.OcclusionType.FULL }
    if (separator?.orientation == FoldingFeature.Orientation.HORIZONTAL) return null
    val hinge = separator?.bounds?.let { with(density) { it.left.toDp() to it.right.toDp() } }
    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.safeDrawing
    val left = safe.getLeft(density, direction)
    val right = safe.getRight(density, direction)
    return with(density) { readingPanes(width, height, hinge, left.toDp(), right.toDp()) }
}
