package com.review.x

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeTimelineRefresh(
    refreshing: Boolean,
    failed: Boolean,
    active: Boolean,
    enabled: Boolean,
    onRefresh: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val pull = rememberPullToRefreshState()
    var wasRefreshing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var updated by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(active, refreshing) {
        if (!active) {
            wasRefreshing = false
            result = null
        } else if (refreshing) {
            wasRefreshing = true
            result = null
        } else if (wasRefreshing) {
            wasRefreshing = false
            result = if (failed) "刷新失败" else "刷新成功"
            if (!failed) updated = LocalTime.now().format(DateTimeFormatter.ofPattern("H:mm"))
            delay(1000)
            result = null
        }
    }

    val header = LocalHeaderInset.current
    val threshold = 70.dp
    val height = with(LocalDensity.current) { threshold.toPx() }
    val armed by remember(pull) { derivedStateOf { pull.distanceFraction >= 1f } }
    val pulling by remember(pull) { derivedStateOf { pull.distanceFraction > 0f } }
    val rotation by animateFloatAsState(if (armed) -180f else 0f, tween(200), label = "refresh arrow")
    Box(Modifier.fillMaxSize().clipToBounds().pullToRefresh(
        active && (refreshing || wasRefreshing || result != null), pull, enabled = active && enabled,
        threshold = threshold, onRefresh = hapticClick(onRefresh),
    )) {
        content(Modifier.graphicsLayer { translationY = if (active) pull.distanceFraction * height else 0f })
        if (active && (pulling || refreshing || wasRefreshing || result != null)) {
            Box(Modifier.fillMaxWidth().padding(top = header).height(threshold).graphicsLayer {
                translationY = (pull.distanceFraction * height - height).coerceAtMost(0f) / 2f
                alpha = pull.distanceFraction.coerceIn(0f, 1f)
            }, contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                        AnimatedContent(if (refreshing || wasRefreshing) "loading" else result ?: "arrow", transitionSpec = {
                            (fadeIn(tween(300)) + scaleIn(tween(300)))
                                .togetherWith(fadeOut(tween(200)) + scaleOut(tween(200)))
                        }, contentAlignment = Alignment.Center, label = "refresh state") { phase ->
                            when (phase) {
                                "loading" -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSurface)
                                "arrow" -> Glyph("arrow_downward", modifier = Modifier.graphicsLayer { rotationZ = rotation })
                                "刷新失败" -> Glyph("error_outline")
                                else -> Glyph("check")
                            }
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(if (refreshing || wasRefreshing) "正在刷新..." else result ?: if (armed) "释放立即刷新" else "下拉刷新",
                            style = MaterialTheme.typography.titleMedium)
                        Text(updated?.let { "最后更新于 $it" } ?: "暂无刷新记录",
                            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
