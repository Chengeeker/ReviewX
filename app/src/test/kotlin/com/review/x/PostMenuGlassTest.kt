package com.review.x

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-mdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PostMenuGlassTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java)
    @get:Rule val compose = AndroidComposeTestRule(TestRule { test, _ -> test }) { activity.get() }
    @After fun cleanup() { activity.pause().stop().destroy() }

    private fun checkWindow(label: String, sheet: Boolean) {
        val row = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val bounds = row.boundsInRoot
        val window = (row.root as ViewRootForTest).view
        assertNotSame(compose.activity.window.decorView, window.rootView)
        val node = android.graphics.RenderNode("post-menu").apply { setPosition(0, 0, window.width, window.height) }
        compose.runOnUiThread { window.draw(node.beginRecording()); node.endRecording() }
        val hardware = android.graphics.HardwareRenderer::class.java.getDeclaredMethod(
            "createHardwareBitmap", android.graphics.RenderNode::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        ).invoke(null, node, window.width, window.height) as Bitmap
        val image = hardware.copy(Bitmap.Config.ARGB_8888, false)
        hardware.recycle()
        node.discardDisplayList()
        try {
            if (sheet) {
                assertTrue("Menu must be at bottom: $bounds", bounds.center.y > image.height / 2)
                val scrim = image.getPixel(image.width / 2, image.height / 4)
                assertTrue("Glass leaked above the sheet", Color.alpha(scrim) < 180)
            }
            var count = 0
            for (y in bounds.top.toInt() until bounds.bottom.toInt()) {
                for (x in bounds.left.toInt() until bounds.right.toInt()) {
                    val pixel = image.getPixel(x, y)
                    if (Color.alpha(pixel) > 200 && Color.green(pixel) > 145) count++
                }
            }
            assertTrue("Menu text clipped in its own window: $count", count > 25)
        } finally { image.recycle() }
    }

    @Test fun sheetPaintsRowsAndReceiveTouchesAcrossStyleChanges() {
        activity.setup()
        var visible by mutableStateOf(false)
        var clear by mutableStateOf(true)
        var enabled by mutableStateOf(true)
        var taps = 0
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val layer = rememberGraphicsLayer()
                var host by remember { mutableStateOf<LayoutCoordinates?>(null) }
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { host = it }.drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    }.background(androidx.compose.ui.graphics.Color(0xFF18365C)))
                    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                    val glass = postMenuGlass(shape, layer.takeIf { enabled }, clear) { host }
                    fun close() { visible = false }
                    fun choose() { taps++; close() }
                    if (visible) PostMenuSheet(::close, glass, shape) {
                        Text("Copy text", Modifier.fillMaxWidth().clickable { choose() }.padding(16.dp))
                        Text("Copy link", Modifier.fillMaxWidth().padding(16.dp))
                    }
                }
            }
        }
        for (style in listOf(1, 2, 0)) {
            compose.runOnIdle { enabled = style != 0; clear = style == 1; visible = true }
            checkWindow("Copy text", true)
            if (style == 1) {
                compose.onNode(isDialog()).performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, height / 4f)) }
                compose.onNode(isDialog()).assertDoesNotExist()
                compose.runOnIdle { visible = true }
                checkWindow("Copy link", true)
            }
            compose.onNodeWithText("Copy text").performTouchInput { click() }
            compose.onNodeWithText("Copy text").assertDoesNotExist()
        }
        assertEquals(3, taps)
    }

    @Test fun popupPaintsRowsAndReceiveTouchesAcrossStyleChanges() {
        activity.setup()
        var visible by mutableStateOf(false)
        var clear by mutableStateOf(true)
        var enabled by mutableStateOf(true)
        var taps = 0
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val layer = rememberGraphicsLayer()
                var host by remember { mutableStateOf<LayoutCoordinates?>(null) }
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { host = it }.drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    }.background(androidx.compose.ui.graphics.Color(0xFF18365C)))
                    val shape = RoundedCornerShape(12.dp)
                    val glass = postMenuGlass(shape, layer.takeIf { enabled }, clear) { host }
                    fun close() { visible = false }
                    fun choose() { taps++; close() }
                    Box(Modifier.padding(start = 180.dp, top = 240.dp)) {
                        PostDropdownMenu(visible, ::close, glass, shape) {
                            DropdownMenuItem(text = { Text("Copy text") }, onClick = ::choose)
                            DropdownMenuItem(text = { Text("Copy link") }, onClick = ::close)
                        }
                    }
                }
            }
        }
        for (style in listOf(1, 2, 0)) {
            compose.runOnIdle { enabled = style != 0; clear = style == 1; visible = true }
            checkWindow("Copy text", false)
            compose.onNodeWithText("Copy text").performTouchInput { click() }
            compose.onNodeWithText("Copy text").assertDoesNotExist()
        }
        assertEquals(3, taps)
    }

    @Test fun profileFilterOffersHighlightsAndVideoWithoutFloatingNavigation() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val settings = org.json.JSONObject().put("floating_nav", false).put("use_liquid_glass_effect", true)
        var media by mutableStateOf(false)
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val page = rememberBackdrop()
                CompositionLocalProvider(LocalBackdrop provides page, LocalSettings provides settings) {
                    Box(Modifier.fillMaxSize().recordBackdrop(page, notify = false)) {
                        key(media) {
                            ProfileTabs(ReaderScreen(Feed(if (media) "UserPhotoTimeline" else "UserTweets")), model)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("推文").performClick()
        compose.onNodeWithText("亮点").assertIsDisplayed()
        compose.runOnIdle { media = true }
        compose.onNodeWithText("亮点").assertDoesNotExist()
        compose.onNodeWithText("照片").performScrollTo().performClick()
        compose.onNodeWithText("视频").assertIsDisplayed()
    }
}
