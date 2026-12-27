package com.review.x

import dev.chengeeker.glass.currentGlass
import dev.chengeeker.glass.customOptics
import android.graphics.RenderEffect
import android.os.Build
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.effect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun rememberReadingBars(page: Any?, enabled: Boolean): ReadingBars? {
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    return remember(page, enabled, threshold) {
        if (enabled) ReadingBars(scope, threshold) else null
    }
}

internal class ReadingBars(private val scope: CoroutineScope, private val threshold: Float) :
    NestedScrollConnection {
    private val hidden = mutableFloatStateOf(0f)
    private var target = 0f
    private var settle: Job? = null

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (consumed.y == 0f && available.y <= 0f) return Offset.Zero
        settle?.cancel()
        target = if (consumed.y < 0f) 1f else 0f
        hidden.floatValue = if (consumed.y >= 0f && available.y > 0f) 0f
            else (hidden.floatValue - consumed.y / threshold).coerceIn(0f, 1f)
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        settle?.cancel()
        val destination = target
        if (hidden.floatValue != destination) settle = scope.launch {
            animate(hidden.floatValue, destination, animationSpec = tween(180)) { value, _ ->
                hidden.floatValue = value
            }
        }
        return Velocity.Zero
    }

    fun slide(top: Boolean): Modifier = Modifier.layout { measurable, constraints ->
        val bar = measurable.measure(constraints)
        val travel = if (top) -bar.height else bar.height + 20.dp.roundToPx()
        layout(bar.width, bar.height) { bar.placeRelative(0, (hidden.floatValue * travel).roundToInt()) }
    }.semantics { if (hidden.floatValue == 1f) hideFromAccessibility() }
}

internal fun Modifier.readingScroll(bars: ReadingBars?): Modifier =
    if (bars == null) this else nestedScroll(bars)

internal fun Modifier.readingSlide(bars: ReadingBars?, top: Boolean): Modifier =
    if (bars == null) this else then(bars.slide(top))

@Composable
internal fun readingHeaderGlass(
    layer: GraphicsLayer?, origin: () -> Offset, color: Color, enabled: Boolean, translucent: Boolean,
    shape: Shape = RoundedCornerShape(0.dp),
): Modifier? {
    if (!enabled || layer == null || Build.VERSION.SDK_INT < 33) return null
    val custom = currentGlass()
    val source = remember(layer, color) { NavigationBackdrop(layer, origin, color) }
    val tint = (if (LocalDarkTheme.current) color else Color.White)
        .copy(alpha = if (custom != null || translucent) .70f else .92f)
    return Modifier.drawBackdrop(
        backdrop = source,
        shape = { shape },
        effects = {
            if (custom != null) return@drawBackdrop customOptics(custom, header = true)
            blur((if (translucent) 6.dp else 2.dp).toPx())
            val edge = minOf(24.dp.toPx(), size.height / 2f)
            if (edge > 0f) {
                val shader = obtainRuntimeShader("ReadingHeaderRefraction", HEADER_REFRACTION_SHADER)
                shader.setFloatUniform("height", size.height)
                shader.setFloatUniform("inset", padding)
                shader.setFloatUniform("edge", edge)
                effect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
            }
        },
        highlight = null,
        shadow = null,
        onDrawSurface = { drawRect(tint) },
    )
}

// The screen sides are clipped, so only the horizontal glass edges refract.
internal const val HEADER_REFRACTION_SHADER = """
    uniform shader content;
    uniform float height;
    uniform float inset;
    uniform float edge;

    half4 main(float2 coord) {
        float top = coord.y - inset;
        float bottom = height - top;
        float t = clamp(1.0 - min(top, bottom) / edge, 0.0, 1.0);
        float shift = (1.0 - sqrt(1.0 - t * t)) * edge;
        float2 sampleAt = coord + float2(0.0, top < bottom ? shift : -shift);
        return content.eval(sampleAt);
    }
"""
