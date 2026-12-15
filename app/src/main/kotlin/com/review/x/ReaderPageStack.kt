// Adapted from Review PageStack, Copyright 2026 Chengeeker, MIT.
package com.review.x

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner

internal data class ReaderRoute(val key: String, val state: ReaderState)

// Only the master page gets this value. A nested link opened on the right keeps its own history.
internal val LocalOpenDetail = compositionLocalOf<Feed?> { null }

internal fun ReaderState.masterDetail(): Feed? {
    val detail = screens.getOrNull(1)?.feed ?: return null
    return when (screens.first().feed.kind) {
        "HomeTimeline", "HomeLatestTimeline" -> detail.takeIf { it.kind == "TweetDetail" || it.kind == "Article" }
        "Settings" -> detail.takeIf { it.kind in setOf("Theme", "Reading", "Network", "NotificationSettings",
            "Storage", "Cache", "WebDAV", "Account", "Diagnostics", "Display", "Licenses") }
        else -> null
    }
}

private class ReaderPageLifecycle : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
}

@Composable
internal fun ReaderPageStack(
    routes: List<ReaderRoute>,
    backProgress: Map<String, Float>,
    content: @Composable (ReaderState) -> Unit,
) {
    val mounted = remember(routes.firstOrNull()?.key) { mutableStateListOf<ReaderRoute>().apply { addAll(routes) } }
    val liveKeys = routes.map { it.key }
    SideEffect {
        routes.forEach { route ->
            val index = mounted.indexOfFirst { it.key == route.key }
            if (index < 0) mounted.add(route) else mounted[index] = route
        }
    }
    val host = LocalLifecycleOwner.current
    val panes = currentReadingPanes()
    val detail = routes.lastOrNull()?.state?.masterDetail()?.takeIf { panes != null }
    val prediction = routes.getOrNull(1)?.key?.let { backProgress[it] }
    val openFraction by animateFloatAsState(
        targetValue = if (detail == null) 0f else 1f - (prediction ?: 0f).coerceIn(0f, 1f),
        animationSpec = when {
            prediction != null -> snap()
            detail != null -> tween(320, easing = CubicBezierEasing(.215f, .61f, .355f, 1f))
            else -> tween(220, easing = CubicBezierEasing(.55f, .055f, .675f, .19f))
        }, label = "timeline bounds",
    )
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val listWidth = if (panes != null) maxWidth - (maxWidth - panes.listWidth) * openFraction else maxWidth
        mounted.toList().forEach { route -> key(route.key) {
            val live = route.key in liveKeys
            val master = route.key == "root"
            val alongside = master && detail != null
            val active = live && (alongside || route.key == liveKeys.lastOrNull())
            val childPane = !master && panes != null && route.state.masterDetail() != null
            val paneWidth = when {
                master -> listWidth
                childPane -> panes!!.detailWidth
                else -> maxWidth
            }
            val width = with(androidx.compose.ui.platform.LocalDensity.current) { paneWidth.toPx() }
            val offset = remember { Animatable(if (route.key == "root") 0f else 1f) }
            val owner = remember { ReaderPageLifecycle() }
            val currentActive by rememberUpdatedState(active)
            DisposableEffect(host, owner) {
                fun sync() {
                    owner.lifecycle.currentState = if (currentActive) host.lifecycle.currentState
                    else minOf(host.lifecycle.currentState, Lifecycle.State.CREATED)
                }
                val observer = LifecycleEventObserver { _, _ -> sync() }
                host.lifecycle.addObserver(observer)
                sync()
                onDispose { host.lifecycle.removeObserver(observer); owner.lifecycle.currentState = Lifecycle.State.DESTROYED }
            }
            SideEffect {
                owner.lifecycle.currentState = if (active) host.lifecycle.currentState
                else minOf(host.lifecycle.currentState, Lifecycle.State.CREATED)
            }
            LaunchedEffect(live, backProgress[route.key]) {
                val progress = backProgress[route.key]
                if (live && progress != null) offset.snapTo(progress.coerceIn(0f, 1f))
                else if (live) offset.animateTo(0f, tween(320, easing = CubicBezierEasing(.215f, .61f, .355f, 1f)))
                else {
                    offset.animateTo(1f, tween(220, easing = CubicBezierEasing(.55f, .055f, .675f, .19f)))
                    mounted.remove(route)
                }
            }
            Box(
                Modifier.align(if (childPane) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft)
                    .width(paneWidth).fillMaxHeight().clipToBounds()
                    .graphicsLayer { translationX = offset.value * width * direction }
                    .then(if (active) Modifier else Modifier.clearAndSetSemantics {}),
            ) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides owner,
                    LocalOpenDetail provides detail.takeIf { alongside },
                ) { content(route.state) }
            }
        } }
    }
}
