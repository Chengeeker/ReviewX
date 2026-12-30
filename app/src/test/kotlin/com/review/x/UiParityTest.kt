package com.review.x

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.getOrNull
import org.json.JSONObject
import org.junit.*
import org.junit.runner.RunWith
import org.junit.rules.TestRule
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w411dp-h891dp-xhdpi",application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiParityTest {
    private val activity=Robolectric.buildActivity(ComponentActivity::class.java)
    @get:Rule val compose = AndroidComposeTestRule(TestRule { test, _ -> test }) { activity.get() }
    @After fun cleanup(){activity.pause().stop().destroy()}
    @Test fun inlineLinksAndMentionsHonorHapticSetting() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val url = "https://example.org"
        val mention = "@review_x"
        var enabled by mutableStateOf(true)
        val targets = mutableListOf<String>()
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events += hapticFeedbackType
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ReviewTheme(JSONObject().put("haptics", enabled)) {
                    CompositionLocalProvider(LocalActions provides UiActions(model, {}, {}, { targets += it })) {
                        Column {
                            RichText(url)
                            Spacer(Modifier.height(24.dp))
                            RichText(mention, selectable = true)
                        }
                    }
                }
            }
        }
        val link = compose.onNodeWithText(url)
        val user = compose.onNodeWithText(mention)
        link.performTouchInput { down(center); cancel() }
        compose.runOnIdle {
            Assert.assertTrue(events.isEmpty())
            Assert.assertTrue(targets.isEmpty())
        }
        link.performTouchInput { click() }
        user.performTouchInput { click() }
        compose.runOnIdle {
            Assert.assertEquals(listOf(url, "https://x.com/review_x"), targets)
            Assert.assertEquals(List(2) { HapticFeedbackType.VirtualKey }, events)
            enabled = false
        }
        user.performTouchInput { click() }
        compose.runOnIdle {
            Assert.assertEquals("https://x.com/review_x", targets.last())
            Assert.assertEquals(3, targets.size)
            Assert.assertEquals(2, events.size)
        }
    }

    @Test fun scrollAndCancelledPressStaySilentWhileConfirmedTapHonorsSetting() {
        activity.setup()
        var enabled by mutableStateOf(true)
        var clicks = 0
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events.add(hapticFeedbackType)
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ReviewTheme(JSONObject().put("haptics", enabled)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(180.dp).testTag("card")
                            .hapticClickable { clicks++ })
                        Spacer(Modifier.height(1100.dp))
                    }
                }
            }
        }
        val card = compose.onNodeWithTag("card")
        card.performTouchInput { down(center) }
        compose.runOnIdle { Assert.assertTrue(events.isEmpty()) }
        card.performTouchInput { cancel() }
        card.performTouchInput { click() }
        compose.runOnIdle {
            Assert.assertEquals(1, clicks)
            Assert.assertEquals(listOf(HapticFeedbackType.VirtualKey), events)
            enabled = false
        }
        card.performTouchInput { click() }
        compose.runOnIdle {
            Assert.assertEquals(2, clicks)
            Assert.assertEquals(1, events.size)
            enabled = true
        }
        card.performTouchInput {
            down(center)
            advanceEventTime(40)
            moveBy(Offset(0f, -100f))
            up()
        }
        compose.runOnIdle {
            Assert.assertEquals(2, clicks)
            Assert.assertEquals(1, events.size)
        }
    }

    @Suppress("DEPRECATION")
    @Test fun immersiveStatusBarUsesTransparentWindowAndAppThemeIcons() {
        activity.setup()
        compose.runOnUiThread {
            val window = activity.get().window
            window.statusBarColor = android.graphics.Color.BLACK
            window.isStatusBarContrastEnforced = true
            window.isNavigationBarContrastEnforced = true
            val insets = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
            window.applyReaderWindow(androidx.compose.ui.graphics.Color.White)
            Assert.assertEquals(android.graphics.Color.TRANSPARENT, window.statusBarColor)
            Assert.assertFalse(window.isStatusBarContrastEnforced)
            Assert.assertFalse(window.isNavigationBarContrastEnforced)
            Assert.assertTrue(insets.isAppearanceLightNavigationBars)
            Assert.assertTrue(insets.isAppearanceLightStatusBars)
            val background = org.robolectric.Shadows.shadowOf(window).backgroundDrawable as android.graphics.drawable.ColorDrawable
            Assert.assertEquals(android.graphics.Color.WHITE, background.color)
            window.applyReaderWindow(androidx.compose.ui.graphics.Color.Black)
            Assert.assertFalse(insets.isAppearanceLightStatusBars)
            Assert.assertFalse(insets.isAppearanceLightNavigationBars)
        }
    }
    @Suppress("DEPRECATION")
    @Config(sdk = [25])
    @GraphicsMode(GraphicsMode.Mode.LEGACY)
    @Test fun legacyNavigationRetainsContrastWithoutDarkButtonSupport() {
        activity.setup()
        compose.runOnUiThread {
            val window = activity.get().window
            window.applyReaderWindow(androidx.compose.ui.graphics.Color.White)
            Assert.assertEquals(android.graphics.Color.BLACK, window.navigationBarColor)
        }
    }
    @Test fun restoredHomeFeedsAreReadyAndOnlyManualPaginationCanStartWithoutCursor() {
        activity.setup()
        val settings = AppSettings(activity.get())
        val snapshots = LocalSnapshots(settings)
        val user = User("51", "缓存作者", "reader", "", "")
        val post = Post("101", user, "之前打开的帖子", "", emptyList(), null, null, "", 0, 0, 0, "", false)
        val following = Feed("HomeLatestTimeline", title = "正在关注")
        snapshots.timeline("51", "for_you", listOf(post))
        snapshots.timeline("51", "following", listOf(post.copy(id = "102")))
        val restarted = LocalSnapshots(AppSettings(activity.get()))
        val restored = listOf(
            requireNotNull(restarted.homeScreen("51", Feed())),
            requireNotNull(restarted.homeScreen("51", following)),
        )
        Assert.assertEquals(listOf("101", "102"), restored.map { it.posts.single().id })
        restored.forEach {
            Assert.assertTrue(it.loaded)
            Assert.assertTrue(it.canLoadMore)
            Assert.assertNull(it.cursor)
            Assert.assertFalse(it.busy)
        }
        Assert.assertNull(restarted.homeScreen("52", Feed()))
        settings.set("reviewx_xcache_v1_51_timeline_following", "{broken")
        Assert.assertNull(restarted.homeScreen("51", following))
    }

    @Test fun articleKeepsCachedPreviewWithOnlyTopConnectionProgress() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val post = Post("101", User("51", "缓存作者", "reader", "", ""), "", "",
            emptyList(), null, null, "", 0, 0, 0, "", false,
            article = Article("2", "之前打开的文章", "保留原来的文章摘要", null, emptyList()))
        val state = ReaderState(screens = listOf(ReaderScreen(
            feed = Feed("Article", post.id), selectedPost = post, busy = true,
        )))
        compose.setContent {
            ReviewTheme(JSONObject()) {
                CompositionLocalProvider(LocalActions provides UiActions(model, {}, {}, {})) {
                    ArticleScreen(state, model)
                }
            }
        }
        compose.onNodeWithText("正在连接 X", substring = true).assertDoesNotExist()
        compose.onNodeWithText("保留原来的文章摘要").assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
            .assertCountEquals(0)
    }
    @Test fun originalGlassOpticalKernelCompilesOnHostSkia() {
        activity.setup()
        val source=activity.get().assets.open("glass/premium.agsl").bufferedReader().use {it.readText()}
        // Robolectric SDK 34 uses Android S Skia (upstream #9691); adapt only its child-sampling syntax.
        Assert.assertTrue(source.contains("uBackgroundTexture.eval("))
        val shader=android.graphics.RuntimeShader(source.replace("uBackgroundTexture.eval(","sample(uBackgroundTexture, "))
        GlassStyle(androidx.compose.ui.graphics.Color.White).uniforms(240,56,2f).forEach {(name,value)->shader.setFloatUniform(name,value)}
        val gallery=activity.get().assets.open("glass/gallery.agsl").bufferedReader().use {it.readText()}
        android.graphics.RuntimeShader(gallery.replace("uBackgroundTexture.eval(","sample(uBackgroundTexture, "))
        val navigation = activity.get().assets.open("glass/liquid_glass.agsl").bufferedReader().use { it.readText() }
        android.graphics.RuntimeShader(navigation.replace("background.eval(", "sample(background, "))
        val icons=JSONObject(activity.get().assets.open("flutter_icons.json").bufferedReader().use {it.readText()})
        listOf("chevron_right_rounded","notifications_active_outlined","more_vert","subdirectory_arrow_right").forEach {Assert.assertTrue(icons.has(it))}
    }
    @Test fun guestAndRootNavigationMatchOriginalEntryPoints() {
        activity.setup()
        val model=ReaderViewModel(activity.get().application)
        compose.runOnUiThread { activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",1)){Surface {Column {AppTopBar("ReviewX");Box(Modifier.weight(1f)){Guest(model)};BottomNavigation(0,{},{});Spacer(Modifier.height(24.dp))}}}} }
        compose.onNodeWithText("登录 X，阅读你的关注时间线").assertIsDisplayed()
        listOf("首页","探索","设置").forEach {compose.onNodeWithText(it).assertIsDisplayed()}
        capture("guest-light")
    }
    @Test fun settingsKeepOriginalSectionsAndRows() {
        activity.setup();val model=ReaderViewModel(activity.get().application);val settings=JSONObject().put("theme_mode",1)
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(settings){Surface {SettingsHome(model,ReaderState(authenticating=false,settings=settings))}}}}
        compose.onNodeWithText("偏好与功能").assertIsDisplayed();compose.onNodeWithText("WebDAV备份").assertIsDisplayed();compose.onNodeWithText("账号与应用").assertExists()
        capture("settings-light")
    }
    @Test fun rootShellRendersSettingsWithStandardNavigation() {
        activity.setup();val model=ReaderViewModel(activity.get().application)
        val settings=JSONObject().put("theme_mode",1).put("floating_nav",false)
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(settings){ReaderApp(model,ReaderState(authenticating=false,rootTab=2,settings=settings,screens=listOf(ReaderScreen(Feed("Settings",title="设置"),loaded=true))))}}}
        compose.onNodeWithText("偏好与功能").assertIsDisplayed();compose.onNodeWithText("首页").assertIsDisplayed()
        capture("root-settings-light")
    }
    @Test fun pullRefreshMovesContentAndShowsProgressBelowHeader() {
        activity.setup()
        var refreshing by mutableStateOf(false)
        var failed by mutableStateOf(false)
        var requests = 0
        val header = 96.dp
        compose.setContent {
            ReviewTheme(JSONObject()) {
                CompositionLocalProvider(LocalHeaderInset provides header) {
                    TimelinePullRefresh(refreshing, enabled = true, failed = failed, onRefresh = {
                        requests++
                        refreshing = true
                    }) { motion ->
                        androidx.compose.foundation.lazy.LazyColumn(
                            Modifier.fillMaxSize().then(motion),
                            contentPadding = PaddingValues(top = header),
                        ) { item { Text("现有帖子", Modifier.padding(24.dp)) } }
                    }
                }
            }
        }
        val post = compose.onNodeWithText("现有帖子")
        val top = post.fetchSemanticsNode().boundsInRoot.top
        val rowHeight = post.fetchSemanticsNode().boundsInRoot.height
        val surface = compose.onRoot()
        surface.performTouchInput {
            down(center)
            moveBy(Offset(0f, 80f))
        }
        Assert.assertTrue(post.fetchSemanticsNode().boundsInRoot.top > top)
        Assert.assertEquals(rowHeight, post.fetchSemanticsNode().boundsInRoot.height, 1f)
        surface.performTouchInput { up() }
        compose.runOnIdle { Assert.assertEquals(0, requests) }
        Assert.assertEquals(top, post.fetchSemanticsNode().boundsInRoot.top, 1f)

        surface.performTouchInput {
            down(center)
            moveBy(Offset(0f, 400f))
        }
        compose.onNodeWithText("释放立即刷新").assertIsDisplayed()
        surface.performTouchInput { up() }
        compose.runOnIdle { Assert.assertEquals(1, requests) }
        val indicator = compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
        indicator.assertIsDisplayed()
        Assert.assertTrue(indicator.getUnclippedBoundsInRoot().top >= header)
        compose.onNodeWithText("正在刷新...").assertIsDisplayed()
        compose.runOnIdle { failed = true; refreshing = false }
        compose.onNodeWithText("刷新失败").assertIsDisplayed()
        compose.onNodeWithText("刷新成功").assertDoesNotExist()
        compose.onNodeWithText("最后更新于", substring = true).assertDoesNotExist()
        Assert.assertTrue(post.fetchSemanticsNode().boundsInRoot.top > top)
        compose.mainClock.advanceTimeBy(1800)
        Assert.assertEquals(top, post.fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.onNodeWithText("刷新失败").assertDoesNotExist()
        indicator.assertIsNotDisplayed()
    }
    @Test fun pullRefreshInactivePagerCannotStartOrKeepARequestHeader() {
        activity.setup()
        var active by mutableStateOf(false)
        var refreshing by mutableStateOf(false)
        var requests = 0
        compose.setContent {
            ReviewTheme(JSONObject()) {
                TimelinePullRefresh(refreshing, enabled = true, active = active, onRefresh = {
                    requests++
                    refreshing = true
                }) { motion ->
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().then(motion)) {
                        item { Text("已收藏帖子", Modifier.padding(24.dp)) }
                    }
                }
            }
        }
        val post = compose.onNodeWithText("已收藏帖子")
        val top = post.fetchSemanticsNode().boundsInRoot.top
        compose.onRoot().performTouchInput { swipeDown() }
        compose.runOnIdle { Assert.assertEquals(0, requests); active = true }
        compose.onRoot().performTouchInput { swipeDown() }
        compose.onNodeWithText("正在刷新...").assertIsDisplayed()
        compose.runOnIdle { Assert.assertEquals(1, requests); active = false }
        compose.onNodeWithText("正在刷新...").assertDoesNotExist()
        Assert.assertEquals(top, post.fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.runOnIdle { refreshing = false }
        compose.waitForIdle()
        compose.runOnIdle { active = true }
        compose.onNodeWithText("刷新成功").assertDoesNotExist()
    }
    @Test fun homeRefreshFollowsDragAndShowsResultBelowHeader() {
        activity.setup()
        var refreshing by mutableStateOf(false)
        var requests = 0
        val header = 96.dp
        compose.setContent {
            ReviewTheme(JSONObject()) {
                CompositionLocalProvider(LocalHeaderInset provides header) {
                    HomeTimelineRefresh(refreshing, failed = false, active = true, enabled = true,
                        onRefresh = { requests++; refreshing = true }) { motion ->
                        androidx.compose.foundation.lazy.LazyColumn(
                            Modifier.fillMaxSize().then(motion),
                            contentPadding = PaddingValues(top = header),
                        ) { item { Text("现有帖子", Modifier.padding(24.dp)) } }
                    }
                }
            }
        }
        val post = compose.onNodeWithText("现有帖子")
        val top = post.fetchSemanticsNode().boundsInRoot.top
        val surface = compose.onRoot()
        surface.performTouchInput {
            down(center)
            moveBy(Offset(0f, 80f))
        }
        Assert.assertTrue(post.fetchSemanticsNode().boundsInRoot.top > top)
        surface.performTouchInput { up() }
        compose.runOnIdle { Assert.assertEquals(0, requests) }
        Assert.assertEquals(top, post.fetchSemanticsNode().boundsInRoot.top, 1f)

        surface.performTouchInput {
            down(center)
            moveBy(Offset(0f, 400f))
        }
        compose.onNodeWithText("释放立即刷新").assertIsDisplayed()
        surface.performTouchInput { up() }
        compose.runOnIdle { Assert.assertEquals(1, requests) }
        val progress = compose.onNodeWithText("正在刷新...")
        progress.assertIsDisplayed()
        Assert.assertTrue(progress.getUnclippedBoundsInRoot().top >= header)
        compose.runOnIdle { refreshing = false }
        compose.onNodeWithText("刷新成功").assertIsDisplayed()
        compose.onNodeWithText("最后更新于", substring = true).assertExists()
        compose.mainClock.advanceTimeBy(1500)
        Assert.assertEquals(top, post.fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test @Config(sdk=[35]) fun rootSettingsScrollsUnderFixedLiquidNavigation() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val settings = JSONObject().put("theme_mode", 1).put("floating_nav", true).put("use_liquid_glass_effect", true)
        val state = ReaderState(authenticating = false, rootTab = 2, settings = settings,
            screens = listOf(ReaderScreen(Feed("Settings", title = "设置"), loaded = true)))
        compose.setContent { ReviewTheme(settings) { ReaderApp(model, state) } }
        val row = compose.onNodeWithText("WebDAV备份")
        val tab = compose.onNodeWithText("首页")
        val start = row.fetchSemanticsNode().boundsInRoot.top
        val navigation = tab.fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput { swipeUp(startY = height * .75f, endY = height * .25f) }
        Assert.assertTrue(row.fetchSemanticsNode().boundsInRoot.top < start)
        Assert.assertEquals(navigation, tab.fetchSemanticsNode().boundsInRoot)
    }
    @Test fun settingsReversesAtBothScrollEdgesWithoutStretch() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val settings = JSONObject().put("floating_nav", true)
        val noStretch = object : androidx.compose.foundation.OverscrollFactory {
            override fun equals(other: Any?) = this === other
            override fun hashCode() = System.identityHashCode(this)
            override fun createOverscrollEffect(): androidx.compose.foundation.OverscrollEffect =
                error("Settings must not attach a stretch effect")
        }
        compose.setContent {
            ReviewTheme(settings) {
                CompositionLocalProvider(androidx.compose.foundation.LocalOverscrollFactory provides noStretch) {
                    SettingsHome(model, ReaderState(authenticating = false, settings = settings))
                }
            }
        }
        val range = androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange
        val list = compose.onNode(SemanticsMatcher.keyIsDefined(range))
        val axis = list.fetchSemanticsNode().config[range]
        Assert.assertEquals(0f, axis.value(), 0f)
        list.performTouchInput {
            down(center)
            moveBy(Offset(0f, 80f))
            moveBy(Offset(0f, -8f))
        }
        Assert.assertTrue(axis.value() > 0f)
        list.performTouchInput { cancel() }

        list.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        compose.waitForIdle()
        val bottom = axis.maxValue()
        Assert.assertEquals(bottom, axis.value(), 0f)
        list.performTouchInput {
            down(center)
            moveBy(Offset(0f, -80f))
            moveBy(Offset(0f, 8f))
        }
        Assert.assertTrue(axis.value() < bottom)
        list.performTouchInput { cancel() }
    }
    @Test fun originalSliderRetainsAccessibleProgressAction() {
        activity.setup();var value by mutableFloatStateOf(.5f);var committed=false
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",1)){Surface {OriginalSlider(value,{value=it},0f..1f,10,{committed=true})}}}}
        compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.SetProgress)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress){it(.8f)}
        compose.runOnIdle {Assert.assertEquals(.8f,value,.001f);Assert.assertTrue(committed)}
    }
    @Test fun sharedSettingsDoNotOverwriteBackgroundWorkerUpdates() {
        activity.setup();val a=AppSettings(activity.get());val b=AppSettings(activity.get())
        a.set("theme_mode",2);b.set("notification_seen_123","[\"one\"]");a.set("haptics",false)
        Assert.assertEquals("[\"one\"]",a.string("notification_seen_123"));Assert.assertEquals(2,b.int("theme_mode"));Assert.assertFalse(b.bool("haptics"))
    }
    @Test fun darkTextTracksAppThemeOnCustomSurfacesAndButtons() {
        activity.setup();var mode by mutableIntStateOf(1);var black by mutableStateOf(false);var palette by mutableIntStateOf(0)
        var foreground=androidx.compose.ui.graphics.Color.Unspecified;var buttonForeground=foreground
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",mode).put("key_is_pure_black_dark",black).put("key_theme_color_index",palette)){
            foreground=MaterialTheme.colorScheme.onSurface;buttonForeground=MaterialTheme.colorScheme.onPrimary
            Surface(color=LocalChrome.current.background){Column{Text("主题正文");Glyph("home_outlined","主题图标");Button(onClick={}){Text("主题按钮")}}}
        }}}
        fun color(text:String):androidx.compose.ui.graphics.Color {val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>();compose.onNodeWithText(text).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(layouts)};if(text=="主题正文")Assert.assertEquals(14f,layouts.single().layoutInput.style.fontSize.value,.001f);return layouts.single().layoutInput.style.color}
        for(index in 0..7)for(theme in listOf(1,2,3)) {
            compose.runOnIdle{palette=index;mode=if(theme==1)1 else 2;black=theme==3}
            compose.waitForIdle();Assert.assertEquals(foreground,color("主题正文"));Assert.assertEquals(buttonForeground,color("主题按钮"))
        }
        capture("theme-black-text")
    }
    @Test fun fullWidthHeaderRefractsAcrossEachRowWithoutDiagonalSeams() {
        activity.setup()
        val size = 96
        val input = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (y in 0 until size) for (x in 0 until size) {
            input.setPixel(x, y, android.graphics.Color.rgb(y * 2, x * 2, 0))
        }
        val shader = android.graphics.RuntimeShader(HEADER_REFRACTION_SHADER.replace("content.eval(", "sample(content, "))
        // Robolectric's native shader shadow only forwards the array uniform overload.
        shader.setFloatUniform("height", floatArrayOf(84f))
        shader.setFloatUniform("inset", floatArrayOf(6f))
        shader.setFloatUniform("edge", floatArrayOf(24f))
        shader.setInputShader("content", android.graphics.BitmapShader(input,
            android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP))
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(output)
        canvas.javaClass.getMethod("setHwFeaturesInSwModeEnabled", Boolean::class.javaPrimitiveType).invoke(canvas, true)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), android.graphics.Paint().apply { this.shader = shader })

        for (y in 6 until 90) {
            val centerRed = android.graphics.Color.red(output.getPixel(48, y))
            for (x in listOf(1, 12, 84, 94)) {
                val pixel = output.getPixel(x, y)
                Assert.assertEquals("Refraction must be uniform along row $y", centerRed, android.graphics.Color.red(pixel))
                Assert.assertEquals("Horizontal position must not shift", x * 2, android.graphics.Color.green(pixel))
            }
        }
        val top = android.graphics.Color.red(output.getPixel(48, 8))
        val bottom = android.graphics.Color.red(output.getPixel(48, 87))
        Assert.assertTrue("Top edge must sample inward, got $top", top > 20)
        Assert.assertTrue("Bottom edge must sample inward, got $bottom", bottom < 170)
        Assert.assertEquals(input.getPixel(48, 48), output.getPixel(48, 48))
    }

    @Test fun glassShaderActuallyRefractsAndKeepsTransparentCorners() {
        activity.setup()
        val source=activity.get().assets.open("glass/premium.agsl").bufferedReader().use{it.readText()}.replace("uBackgroundTexture.eval(","sample(uBackgroundTexture, ")
        val input=Bitmap.createBitmap(360,180,Bitmap.Config.ARGB_8888)
        for(y in 0 until 180)for(x in 0 until 360)input.setPixel(x,y,android.graphics.Color.rgb((x*9)%256,(y*7)%256,120))
        // Test-only: let native host Skia rasterize the kernel; this is not an Android GPU check.
        fun render(pinch:Float):Bitmap {
            val shader=android.graphics.RuntimeShader(source)
            GlassStyle(androidx.compose.ui.graphics.Color.Transparent,thickness=20f,refractiveIndex=1.18f,chromatic=.025f,light=2f,rimLight=0f,pinch=pinch,blur=0f,radius=100f).uniforms(360,180,2f,40f,androidx.compose.ui.unit.IntSize(822,1782)).forEach{(name,value)->shader.setFloatUniform(name,value)}
            shader.setInputShader("uBackgroundTexture",android.graphics.BitmapShader(input,android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP))
            return Bitmap.createBitmap(360,180,Bitmap.Config.ARGB_8888).also{val canvas=android.graphics.Canvas(it);canvas.javaClass.getMethod("setHwFeaturesInSwModeEnabled",Boolean::class.javaPrimitiveType).invoke(canvas,true);canvas.drawRect(0f,0f,360f,180f,android.graphics.Paint().apply{this.shader=shader})}
        }
        val normal=render(0f);val pinched=render(.7f)
        Assert.assertEquals(0,android.graphics.Color.alpha(normal.getPixel(41,41)))
        Assert.assertEquals(0,android.graphics.Color.alpha(normal.getPixel(180,10)))
        Assert.assertEquals(0,android.graphics.Color.alpha(normal.getPixel(10,90)))
        Assert.assertEquals(255,android.graphics.Color.alpha(normal.getPixel(180,90)))
        var differences=0;for(y in 55..125)for(x in 75..285)if(normal.getPixel(x,y)!=pinched.getPixel(x,y))differences++
        Assert.assertTrue("Pinch must alter real sampled pixels",differences>100)
        val file=File("build/parity/glass-kernel.png");requireNotNull(file.parentFile).mkdirs();file.outputStream().use{pinched.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    @Test @Config(sdk=[35]) fun darkSettingsWithLiquidBarRemainReadable() {
        activity.setup();val model=ReaderViewModel(activity.get().application)
        val settings=JSONObject().put("theme_mode",2).put("floating_nav",true).put("use_liquid_glass_effect",true)
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(settings){Surface(color=LocalChrome.current.background){ReaderApp(model,ReaderState(authenticating=false,rootTab=2,settings=settings,screens=listOf(ReaderScreen(Feed("Settings",title="设置"),loaded=true))))}}}}
        compose.onNodeWithText("偏好与功能").assertIsDisplayed();compose.onNodeWithText("首页").assertExists()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>();compose.onNodeWithText("个性化").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(layouts)}
        Assert.assertTrue(layouts.single().layoutInput.style.color.red>.5f)
        capture("settings-dark-liquid")
    }
    @Test fun readingLayoutSwitchUpdatesTheFullOfflinePreviewAndBothHomeFeeds() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        var readingPage by mutableStateOf(true)
        var feed by mutableStateOf(Feed())
        val post = Post("123", User("1", "排版作者", "layout", "", ""), "首页排版验证", "",
            emptyList(), null, null, "", 0, 0, 0, "", false)
        compose.setContent {
            val settings by model.settings.changes.collectAsState()
            ReviewTheme(JSONObject(settings.toString()).put("theme_mode", 2)) {
                Surface(color = LocalChrome.current.background) {
                    CompositionLocalProvider(LocalActions provides UiActions(model, {}, {}, {})) {
                        if (readingPage) ReadingSettings(model)
                        else TimelineScreen(model, ReaderState(screens = listOf(ReaderScreen(feed, posts = listOf(post), loaded = true))),
                            rememberLazyListState(), bottom = 0)
                    }
                }
            }
        }
        fun previewLeft(): Float {
            val body = compose.onNodeWithText("A quiet moment.", substring = true, useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val image = compose.onNodeWithContentDescription("演示配图", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val reply = compose.onNodeWithContentDescription("回复", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val settings = compose.onNodeWithText("相对时间", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            Assert.assertEquals(body.left, image.left, 1f)
            Assert.assertTrue("The complete post actions fit below the image and before the settings", image.bottom < reply.top && reply.bottom < settings.top)
            compose.onNodeWithText("Failed to load image").assertDoesNotExist()
            return body.left
        }
        val alignedLeft = previewLeft()
        capture("reading-preview-aligned")
        compose.onNodeWithText("首页帖子排版").performClick()
        compose.onNode(hasText("头像分栏") and isSelected()).assertExists()
        compose.onNodeWithText("经典全宽").performClick()
        Assert.assertFalse(model.settings.reading().getBoolean(HOME_POST_CONTENT_COLUMN))
        Assert.assertTrue(previewLeft() < alignedLeft)
        capture("reading-preview-classic")
        compose.runOnIdle { readingPage = false }
        for (kind in listOf("HomeTimeline", "HomeLatestTimeline")) {
            compose.runOnIdle { feed = Feed(kind) }
            val author = compose.onNodeWithText("排版作者", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val body = compose.onNodeWithText("首页排版验证", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            Assert.assertTrue("Classic layout uses the full column in $kind", body.left < author.left)
        }
        compose.runOnIdle { model.setReading(HOME_POST_CONTENT_COLUMN, true) }
        val author = compose.onNodeWithText("排版作者", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val body = compose.onNodeWithText("首页排版验证", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(author.left, body.left, 1f)
    }

    @Test @Config(sdk=[35]) fun loggedInFirstFrameAndRootTabTransitionKeepChromeInPlace() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val settings = JSONObject().put("theme_mode", 2).put("key_is_pure_black_dark", true)
            .put("floating_nav", true).put("use_liquid_glass_effect", true)
        val post = Post("104", User("1", "首屏作者", "reviewx", "", ""), "首屏图层验证", "",
            emptyList(), null, null, "", 0, 0, 0, "", false).copy(article = Article("preview", "内嵌文章卡片", "卡片描边预览", null, emptyList()))
        val posts = listOf(post) + List(7) { post.copy(id = (105 + it).toString(), text = "首屏测试帖子 $it", article = null) }
        val home = ReaderState(accountId = "1", authenticating = false, settings = settings,
            screens = listOf(ReaderScreen(posts = posts, loaded = true)))
        var current by mutableStateOf(home)
        compose.setContent {
            ReviewTheme(settings) { Surface { ReaderApp(model, current) } }
        }
        compose.onNodeWithText("为你推荐").assertIsDisplayed()
        compose.onNodeWithContentDescription("打开侧边栏").assertIsDisplayed()
        compose.onNodeWithContentDescription("切换分组").assertIsDisplayed()
        compose.onNodeWithContentDescription("发布帖子").assertIsDisplayed()
        compose.onNodeWithContentDescription("搜索").assertIsDisplayed()
        val title = compose.onNodeWithText("为你推荐").fetchSemanticsNode().boundsInRoot
        val postBounds = compose.onNodeWithText("首屏图层验证", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val authorBounds = compose.onAllNodesWithText("首屏作者", useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        Assert.assertEquals("The author and body share the same column", authorBounds.left, postBounds.left, 1f)
        val nav = compose.onNodeWithText("首页").fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(postBounds.top > title.bottom)
        val reference = JSONObject(File("../reference/layout/metrics.json").readText())
            .getJSONObject("home-logged-in-dark").getJSONObject("texts")
        val density = activity.get().resources.displayMetrics.density
        Assert.assertEquals(reference.getJSONObject("ReviewX").getDouble("x"), (title.left / density).toDouble(), .5)
        val label = compose.onAllNodesWithText("首页", useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(reference.getJSONObject("首页").getDouble("y"), (label.top / density).toDouble(), 1.5)
        val screenshot = capture("logged-in-home-black-liquid")
        fun hasColor(bounds: androidx.compose.ui.geometry.Rect, predicate: (Int) -> Boolean): Boolean =
            (bounds.top.toInt() until bounds.bottom.toInt()).any { y ->
                (bounds.left.toInt() until bounds.right.toInt()).any { x -> predicate(screenshot.getPixel(x, y)) }
            }
        Assert.assertTrue("Toolbar title must paint over its backdrop", hasColor(title) {
            android.graphics.Color.red(it) > 200
        })
        val reply = compose.onAllNodesWithContentDescription("回复", useUnmergedTree = true)
            .onFirst().fetchSemanticsNode().boundsInRoot
        var secondary = 0
        compose.runOnIdle {
            secondary = JSONObject(activity.get().assets.open("flutter_theme_tokens.json").bufferedReader().use { it.readText() })
                .getJSONObject("black_0").getJSONObject("colors").getLong("onSurfaceVariant").toInt()
        }
        Assert.assertTrue("Home actions use the secondary foreground", hasColor(reply) { it == secondary })
        val menu = compose.onAllNodesWithContentDescription("帖子操作").onFirst()
        menu.performClick()
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithText("分享帖子").assertExists()
        compose.onNodeWithText("复制正文").performClick()

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            current = home.copy(rootTab = 1, screens = listOf(
                ReaderScreen(feed = Feed("Explore", title = "探索", option = "true"), loaded = true)
            ))
        }
        repeat(6) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        capture("logged-in-explore-transition")
        val search = compose.onNodeWithText("搜索 X", useUnmergedTree = true)
        search.assertIsDisplayed()
        compose.onNodeWithText("ReviewX").assertDoesNotExist()
        val mid = search.fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(nav, compose.onNodeWithText("首页").fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(320)
        Assert.assertEquals(mid, search.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.autoAdvance = true
        capture("logged-in-explore-black-liquid")
    }

    @Test fun redNoteWaterNeedsLongPressAndBeginsContractingOnRelease() {
        activity.setup()
        var touching by mutableStateOf(true)
        var longPressed by mutableStateOf(false)
        lateinit var pressure: State<Float>
        compose.setContent { pressure = navigationGlassMotion(0, touching, true, 1f, longPressed).second }
        compose.runOnIdle { Assert.assertEquals(0f, pressure.value, .001f) }
        compose.runOnUiThread { longPressed = true }
        compose.waitForIdle()
        compose.runOnIdle { Assert.assertEquals(1f, pressure.value, .01f) }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { touching = false }
        repeat(6) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.runOnIdle { Assert.assertTrue(pressure.value in .001f..0.999f) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle { Assert.assertEquals(0f, pressure.value, .001f) }
    }

    @Test fun liquidBarSwitchesTabsOnReleaseWithoutWaitingForDoubleTap() {
        activity.setup()
        var selected = 0
        compose.runOnUiThread {
            activity.get().setContent {
                ReviewTheme(JSONObject()) { LiquidNavigation(0, { selected = it }, {}, 220.dp) }
            }
        }
        compose.onNodeWithText("探索").performTouchInput { click() }
        compose.runOnIdle { Assert.assertEquals(1, selected) }
    }

    @Test fun plainFloatingBarSwitchesOnReleaseAndOnlyDoubleTapsActiveTab() {
        activity.setup()
        var selected by mutableIntStateOf(0)
        val taps = mutableListOf<Int>()
        val refreshes = mutableListOf<Int>()
        compose.setContent {
            ReviewTheme(JSONObject().put("floating_nav", true).put("use_liquid_glass_effect", false)) {
                BottomNavigation(selected, { taps.add(it); selected = it }, { refreshes.add(it) })
            }
        }
        compose.onNodeWithText("探索").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        // Leave a pending home reselection before the first cross-tab click.
        compose.onNodeWithText("首页").performTouchInput { click() }
        for ((index, label) in listOf(1 to "探索", 2 to "设置", 0 to "首页")) {
            compose.onNodeWithText(label).performTouchInput { click() }
            compose.runOnIdle { Assert.assertEquals(index, selected) }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.mainClock.advanceTimeBy(400L)
        compose.runOnIdle {
            Assert.assertEquals(listOf(1, 2, 0), taps)
            Assert.assertTrue(refreshes.isEmpty())
        }
        compose.onNodeWithText("首页").performTouchInput { doubleClick() }
        compose.mainClock.advanceTimeBy(400L)
        compose.runOnIdle {
            Assert.assertEquals(listOf(1, 2, 0), taps)
            Assert.assertEquals(listOf(0), refreshes)
        }
        compose.mainClock.autoAdvance = true
    }
    @Test fun bottomNavigationReselectionFeedbackFollowsEachTapBeforeTheAction() {
        activity.setup()
        var mode by mutableIntStateOf(0)
        var enabled by mutableStateOf(true)
        val events = mutableListOf<String>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                Assert.assertEquals(HapticFeedbackType.VirtualKey, hapticFeedbackType)
                events.add("tap")
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                val settings = JSONObject().put("floating_nav", mode != 0)
                    .put("use_liquid_glass_effect", mode == 2).put("haptics", enabled)
                ReviewTheme(settings) {
                    BottomNavigation(0, { events.add("top") }, { events.add("refresh") })
                }
            }
        }
        val home = compose.onNodeWithText("首页")
        home.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        for (style in 0..2) {
            compose.runOnIdle { mode = style; enabled = true; events.clear() }
            compose.mainClock.advanceTimeByFrame()
            home.performTouchInput { down(center) }
            compose.runOnIdle { Assert.assertTrue(events.isEmpty()) }
            home.performTouchInput { cancel() }
            compose.runOnIdle { Assert.assertTrue(events.isEmpty()) }
            home.performTouchInput { click() }
            compose.runOnIdle { Assert.assertEquals(listOf("tap"), events) }
            compose.mainClock.advanceTimeBy(400)
            compose.runOnIdle {
                Assert.assertEquals(listOf("tap", "top"), events)
                events.clear()
            }
            home.performTouchInput { doubleClick() }
            compose.mainClock.advanceTimeBy(400)
            compose.runOnIdle {
                Assert.assertEquals(listOf("tap", "tap", "refresh"), events)
                enabled = false
                events.clear()
            }
            compose.mainClock.advanceTimeByFrame()
            home.performTouchInput { click() }
            compose.mainClock.advanceTimeBy(400)
            compose.runOnIdle { Assert.assertEquals(listOf("top"), events) }
        }
        compose.mainClock.autoAdvance = true
    }

    @Test fun liquidDropHapticsFireOnceOnLongPressAndRespectCancellationAndSetting() {
        activity.setup()
        var enabled by mutableStateOf(true)
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events.add(hapticFeedbackType)
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ReviewTheme(JSONObject().put("haptics", enabled)) {
                    LiquidNavigation(0, {}, {}, 220.dp)
                }
            }
        }
        val tab = compose.onNodeWithText("首页")
        compose.mainClock.autoAdvance = false
        tab.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(120)
        compose.runOnIdle { Assert.assertTrue(events.isEmpty()) }
        compose.mainClock.advanceTimeBy(200)
        compose.runOnIdle { Assert.assertEquals(listOf(HapticFeedbackType.LongPress), events) }
        compose.mainClock.advanceTimeBy(250)
        tab.performTouchInput { up() }
        tab.performTouchInput { down(center); cancel() }
        compose.mainClock.advanceTimeBy(280)
        tab.performTouchInput { down(center); moveBy(Offset(0f, 70f)) }
        compose.mainClock.advanceTimeBy(280)
        tab.performTouchInput { up() }
        compose.runOnIdle {
            Assert.assertEquals(listOf(HapticFeedbackType.LongPress), events)
            enabled = false
        }
        compose.mainClock.advanceTimeByFrame()
        tab.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(280)
        tab.performTouchInput { up() }
        compose.runOnIdle { Assert.assertEquals(listOf(HapticFeedbackType.LongPress), events) }
        compose.mainClock.autoAdvance = true
    }

    @Test fun imageDoubleTapEmitsOncePerZoomAndHonorsHapticSetting() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        var enabled by mutableStateOf(true)
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events.add(hapticFeedbackType)
            }
        }
        val preview = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).asImageBitmap()
        val request = GalleryRequest(listOf(Media("", "", false)), 0, "", sourceImage = preview)
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ReviewTheme(JSONObject().put("haptics", enabled)) { MediaGallery(request, model, {}) }
            }
        }
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
        val dialog = compose.onNodeWithTag("media-gallery")
        repeat(3) { index ->
            dialog.performTouchInput { doubleClick(center) }
            compose.runOnIdle { Assert.assertEquals(List(index + 1) { HapticFeedbackType.KeyboardTap }, events) }
        }
        compose.runOnIdle { enabled = false }
        dialog.performTouchInput { doubleClick(center) }
        compose.runOnIdle { Assert.assertEquals(3, events.size) }
        dialog.performTouchInput { swipeUp() }
        compose.runOnIdle { Assert.assertEquals(3, events.size) }
    }
    @Test fun galleryRetapCanCrossReturnEndpointAndStillHandOffToPageSwipe() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        var showing by mutableStateOf(true)
        var dismissals = 0
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events.add(hapticFeedbackType)
            }
        }
        val source = androidx.compose.ui.geometry.Rect(0f, 60f, 300f, 620f)
        val preview = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.CYAN)
        }.asImageBitmap()
        val request = GalleryRequest(
            List(2) { Media("", "", false) }, 0, "",
            sourceAnchor = { GalleryAnchor(source, source) },
            sourceScope = Any(),
            sourceImage = preview,
            previewImage = { preview },
        )
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ReviewTheme(JSONObject()) {
                    Box(Modifier.fillMaxSize()) {
                        if (showing) MediaGallery(request, model) {
                            dismissals++
                            showing = false
                        }
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        val dialog = compose.onNodeWithTag("media-gallery")
        val target = Offset(100f, 260f)
        for (delayBeforePress in listOf(64L, 144L, 176L)) {
            compose.onNodeWithContentDescription("返回").performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithContentDescription("返回").assertDoesNotExist()
            compose.runOnIdle { events.clear() }
            compose.mainClock.advanceTimeBy(delayBeforePress - 16L)
            dialog.performTouchInput { down(target) }
            compose.mainClock.advanceTimeBy(112)
            compose.runOnIdle {
                Assert.assertEquals(0, dismissals)
                Assert.assertTrue(events.isEmpty())
            }
            dialog.performTouchInput { up() }
            compose.runOnIdle { Assert.assertEquals(listOf(HapticFeedbackType.KeyboardTap), events) }
            compose.mainClock.advanceTimeBy(550)
            compose.onNodeWithContentDescription("返回").assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("返回").performClick()
        compose.mainClock.advanceTimeBy(144)
        dialog.performTouchInput { click(target) }
        compose.mainClock.advanceTimeBy(48)
        dialog.performTouchInput {
            swipe(Offset(width * .79f, height * .45f), Offset(width * .18f, height * .45f))
        }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
        val pagePreview = capture("gallery-paged-preview", dialog = false)
        Assert.assertEquals(android.graphics.Color.CYAN, pagePreview.getPixel(pagePreview.width / 2, pagePreview.height / 2))
        compose.runOnIdle {
            Assert.assertEquals(0, dismissals)
            Assert.assertFalse(request.flight.active)
            Assert.assertEquals(1, request.flight.index)
        }
        dialog.performTouchInput {
            swipe(Offset(width * .18f, height * .45f), Offset(width * .18f, height * .65f))
        }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle { events.clear() }
        compose.mainClock.advanceTimeBy(144)
        dialog.performTouchInput { down(target) }
        compose.mainClock.advanceTimeBy(112)
        dialog.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle {
            Assert.assertEquals(1, dismissals)
            Assert.assertTrue(events.isEmpty())
        }
        compose.mainClock.autoAdvance = true
    }
    @Test fun settingsCardsRenderDistinctFromPageAcrossThemes() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        var settings by mutableStateOf(JSONObject())
        var appearance by mutableStateOf(false)
        var background = 0
        var card = 0
        compose.setContent {
            ReviewTheme(settings) {
                val scheme = MaterialTheme.colorScheme
                background = LocalChrome.current.background.toArgb()
                card = scheme.settingsCardColor(LocalChrome.current.background).toArgb()
                Surface(color = LocalChrome.current.background) {
                    val state = ReaderState(authenticating = false, settings = settings)
                    if (appearance) SettingsScreen("Theme", model, state) else SettingsHome(model, state)
                }
            }
        }
        for (mode in listOf("light", "dark", "black", "dynamic-light", "dynamic-dark")) {
            compose.runOnIdle {
                settings = JSONObject().put("theme_mode", if (mode.endsWith("light")) 1 else 2)
                    .put("key_is_pure_black_dark", mode == "black")
                    .put("use_dynamic_color", mode.startsWith("dynamic"))
            }
            for (personalization in listOf(false, true)) {
                compose.runOnIdle { appearance = personalization }
                val label = if (personalization) "跟随系统" else "个性化"
                val row = compose.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().boundsInRoot
                val bitmap = capture("settings-card-$mode-${if (personalization) "appearance" else "home"}")
                val density = activity.get().resources.displayMetrics.density
                val y = row.center.y.toInt()
                Assert.assertNotEquals(mode, background, card)
                Assert.assertEquals(mode, background, bitmap.getPixel((8 * density).toInt(), y))
                Assert.assertEquals(mode, card, bitmap.getPixel(bitmap.width - (32 * density).toInt(), y))
            }
        }
    }
    @Test fun cachedTranslationRespectsAutoSettingWhenCardsAreRecreated() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val original = "A cached translation must respect the automatic translation switch"
        val field = NativeServices::class.java.getDeclaredField("translations").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val cache = field.get(NativeServices) as android.util.LruCache<String, String>
        cache.put(original, "缓存译文")
        val post = Post("123", User("1", "作者", "author", "", ""), original, "", emptyList(),
            null, null, "", 0, 0, 0, "", false)
        var showing by mutableStateOf(true)
        var automatic by mutableStateOf(false)
        compose.setContent {
            val settings = JSONObject().put("reading_settings", JSONObject().put("grokAutoTranslate", automatic).toString())
            ReviewTheme(settings) {
                CompositionLocalProvider(LocalActions provides UiActions(model, {}, {}, {})) {
                    if (showing) TranslatableText(post)
                }
            }
        }
        compose.onNodeWithText(original).assertIsDisplayed()
        compose.onNodeWithText("由 Google 翻译").performClick()
        compose.onNodeWithText("缓存译文").assertIsDisplayed()
        compose.runOnIdle { showing = false }
        compose.waitForIdle()
        compose.runOnIdle { showing = true }
        compose.onNodeWithText(original).assertIsDisplayed()
        compose.runOnIdle { automatic = true }
        compose.onNodeWithText("缓存译文").assertIsDisplayed()
        cache.remove(original)
    }
    @Test fun standardNavigationGrowsWithSystemFontScale() {
        activity.setup()
        var scale by mutableFloatStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(2f, scale)) {
                ReviewTheme(JSONObject().put("floating_nav", false)) {
                    Box(Modifier.testTag("navigation")) { BottomNavigation(0, {}, {}) }
                }
            }
        }
        val bar = compose.onNodeWithTag("navigation")
        val bounds = bar.getUnclippedBoundsInRoot()
        val height = bounds.bottom - bounds.top
        compose.runOnIdle { scale = 1.8f }
        val enlarged = bar.getUnclippedBoundsInRoot()
        Assert.assertTrue(enlarged.bottom - enlarged.top > height)
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText("首页", useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        Assert.assertFalse(layout.didOverflowHeight)
        Assert.assertTrue(layout.getLineRight(0) <= layout.size.width + 1f)
    }
    @Test fun loginTaskIsolationAndAutomaticCacheLimitPreservePrivateSettings() {
        activity.setup()
        val context = activity.get()
        val info = context.packageManager.getActivityInfo(android.content.ComponentName(context, XLoginActivity::class.java), 0)
        Assert.assertTrue(info.taskAffinity.isNullOrEmpty())
        val settings = AppSettings(context)
        settings.set("cache-audit-marker", true)
        val file = File(context.cacheDir, "cache-audit.tmp")
        java.io.RandomAccessFile(file, "rw").use { it.setLength(50L * 1024 * 1024) }
        kotlinx.coroutines.runBlocking { NativeServices.enforceCacheLimit(context, 0) }
        Assert.assertTrue(file.exists())
        kotlinx.coroutines.runBlocking { NativeServices.enforceCacheLimit(context, 50) }
        Assert.assertFalse(file.exists())
        Assert.assertTrue(settings.bool("cache-audit-marker"))
    }
    @Test fun diagnosticsRetainBoundsAndOmitExceptionMessageSecrets() {
        activity.setup()
        val context = activity.get()
        DiagnosticLog.initialize(context)
        repeat(320) { DiagnosticLog.record("audit.event", status = 200) }
        DiagnosticLog.record("audit.failure", error = IllegalStateException("auth_token=PRIVATE_TEST_VALUE"))
        val exported = DiagnosticLog.export(context)
        Assert.assertFalse(exported.contains("PRIVATE_TEST_VALUE"))
        val data = org.json.JSONTokener(exported.lineSequence().drop(2).joinToString("\n")).nextValue() as org.json.JSONArray
        Assert.assertEquals(300, data.length())
    }
    @Test fun settingsGeometryMatchesExportedFlutterLayout() {
        activity.setup();val model=ReaderViewModel(activity.get().application);val settings=JSONObject().put("theme_mode",1)
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(settings){Surface {SettingsHome(model,ReaderState(authenticating=false,settings=settings))}}}}
        val reference=JSONObject(File("../reference/layout/metrics.json").readText()).getJSONObject("settings-light").getJSONObject("texts")
        val density=activity.get().resources.displayMetrics.density
        fun bounds(text:String)=compose.onNodeWithText(text,useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val anchor=bounds("偏好与功能")
        val segmentOffset = mapOf(
            "个性化" to 0.0,
            "帖子与阅读样式" to 2.0,
            "网络设置" to 4.0,
            "订阅消息提醒" to 6.0,
            "存储与备份" to 6.0,
            "缓存管理" to 8.0,
            "WebDAV备份" to 10.0,
            "账号与应用" to 10.0,
        )
        for(text in listOf("个性化","帖子与阅读样式","网络设置","订阅消息提醒","存储与备份","缓存管理","WebDAV备份","账号与应用")) {
            val expected=reference.getJSONObject(text);val actual=bounds(text)
            Assert.assertEquals("$text horizontal",expected.getDouble("x")-32.0,((actual.left-anchor.left)/density).toDouble(),1.0)
            Assert.assertEquals("$text vertical",expected.getDouble("y")-20.0+(segmentOffset[text] ?: 0.0),((actual.top-anchor.top)/density).toDouble(),1.5)
        }
    }
    @Test fun personalizationUsesTheSelectedTemplateAndThemeColor() {
        activity.setup()
        val model=ReaderViewModel(activity.get().application)
        val settings=JSONObject().put("theme_mode",1)
        var primary=androidx.compose.ui.graphics.Color.Unspecified
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(settings){
            primary=androidx.compose.material3.MaterialTheme.colorScheme.primary
            Surface {Column{AppTopBar("个性化",leadingWidth=16);ThemeSettings(model,ReaderState(authenticating=false,settings=settings))}}
        }}}
        compose.onNodeWithText("自动匹配系统深色/浅色设置").assertDoesNotExist()
        for (title in listOf("明暗模式","色彩方案","字体粗细","字体大小","底部导航","显示效果","屏幕显示","触感与震动")) {
            val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            compose.onNodeWithText(title,useUnmergedTree=true).performScrollTo()
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(layouts)}
            Assert.assertEquals(title,primary,layouts.single().layoutInput.style.color)
        }
        compose.onNodeWithText("触感与震动",useUnmergedTree=true).performScrollTo()
        compose.onNodeWithText("可预测性返回",useUnmergedTree=true).assertExists()
        val backTop=compose.onNodeWithText("可预测性返回",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.top
        val hapticsTop=compose.onNodeWithText("触感与震动",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.top
        Assert.assertTrue(backTop<hapticsTop)
    }
    @Test fun videoMenuTextIsWhiteEvenInLightAppTheme() {
        activity.setup()
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",1)){Surface(color=androidx.compose.ui.graphics.Color(0xFF212121)){VideoMenuRow("1.0X",false){}}}}}
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>();compose.onNodeWithText("1.0X").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(layouts)}
        Assert.assertEquals(androidx.compose.ui.graphics.Color.White,layouts.single().layoutInput.style.color)
        capture("video-menu-light-theme")
    }
    @Test fun migratedPagesRenderWithOriginalFixtures() {
        activity.setup();val model=ReaderViewModel(activity.get().application)
        var page by mutableStateOf("network");var dark by mutableStateOf(false)
        val post=Post("123",User("1","显示对照","reviewx","","",verified=true),"同一条正文，用于对照布局。","",emptyList(),null,null,"",128,24,12,"",false,views=2048)
        compose.runOnUiThread {activity.get().setContent {
            val settings=JSONObject().put("theme_mode",if(dark)2 else 1)
            ReviewTheme(settings){Surface(color=LocalChrome.current.background){CompositionLocalProvider(LocalActions provides UiActions(model,{},{},{})){
                Column {if(page!="post"&&page!="login")AppTopBar(when(page){"reading"->"帖子与阅读样式";"cache"->"缓存管理";"account"->"账号管理";"display"->"屏幕刷新率";"network"->"网络设置";"diagnostics"->"诊断日志";"storage"->"存储设置";"webdav"->"WebDAV 云端备份与恢复";"notification-settings"->"订阅消息提醒";"history-empty"->"本机浏览历史";else->"个性化"},leadingWidth=16)
                    when(page){"reading"->ReadingSettings(model);"cache"->CacheSettings(model);"account"->AccountSettings(model,ReaderState(authenticating=false,settings=settings));"display"->DisplaySettings(model,ReaderState(authenticating=false,settings=settings));"webdav"->WebDavSettings(model);"notification-settings"->NotificationSettings(model,ReaderState(authenticating=false,settings=settings));"history-empty"->HistoryScreen(model,ReaderState(authenticating=false,settings=settings));"network"->NetworkSettings(model);"diagnostics"->DiagnosticsSettings(model);"storage"->StorageSettings(model,ReaderState(authenticating=false,settings=settings));"theme"->ThemeSettings(model,ReaderState(authenticating=false,settings=settings));"login"->LoginScreen(model,ReaderState(authenticating=false,settings=settings));else->Box(Modifier.fillMaxSize()){PostCard(post)}}
                }
            }}}
        }}
        for(theme in listOf(false,true))for(name in listOf("network","diagnostics","storage","theme","login","post","webdav","notification-settings","history-empty","reading","cache","account","display")){
            compose.runOnIdle{page=name;dark=theme};compose.waitForIdle()
            if (name == "webdav") {
                compose.onNodeWithText("全量安全备份").assertIsSelected()
                compose.onNodeWithText("不含会话及 WebDAV 密码").assertIsDisplayed()
                compose.onNodeWithText("含明文凭据，请妥善保管", substring = true).assertIsDisplayed()
                for ((title, detail) in listOf("全量安全备份" to "不含会话及 WebDAV 密码", "全量备份" to "含明文凭据，请妥善保管")) {
                    val row = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot
                    val headline = compose.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val supporting = compose.onNodeWithText(detail, substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    Assert.assertEquals(title, row.center.y, (headline.top + supporting.bottom) / 2f, 3f)
                }
            }
            if(name=="cache"){
                compose.waitUntil(10000){compose.onAllNodesWithText("图片与媒体").fetchSemanticsNodes().isNotEmpty()}
                val reference=JSONObject(File("../reference/layout/metrics.json").readText()).getJSONObject("cache-light").getJSONObject("texts")
                val density=activity.get().resources.displayMetrics.density
                val top=compose.onNodeWithText("自动清理规则",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.top/density
                Assert.assertEquals(reference.getJSONObject("自动清理规则").getDouble("y"),top.toDouble(),2.0)
            }
            capture("$name-${if(theme)"dark"else "light"}")
            compose.onAllNodes(isRoot()).assertCountEquals(1)
        }
    }
    @Test fun aboutDialogRetainsOriginalLinkAndDismissal() {
        activity.setup();val model=ReaderViewModel(activity.get().application);var open by mutableStateOf(true);var target="";val hapticEvents=mutableListOf<HapticFeedbackType>()
        val feedback=object:HapticFeedback{override fun performHapticFeedback(hapticFeedbackType:HapticFeedbackType){hapticEvents.add(hapticFeedbackType)}}
        compose.runOnUiThread {activity.get().setContent {CompositionLocalProvider(LocalHapticFeedback provides feedback){ReviewTheme(JSONObject().put("theme_mode",2).put("haptics",true)){CompositionLocalProvider(LocalActions provides UiActions(model,{},{},{target=it})){if(open)AboutDialog{open=false}}}}}}
        compose.onNodeWithText("GitHub 开源地址").assertIsDisplayed();compose.onNodeWithText("github.com/Chengeeker/ReviewX").assertDoesNotExist()
        compose.onNodeWithText("界面采用 LucentUI（Material 3 + 液态玻璃）").assertIsDisplayed()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>();compose.onNodeWithText("GitHub 开源地址",useUnmergedTree=true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(layouts)}
        Assert.assertEquals(13f,layouts.single().layoutInput.style.fontSize.value,.001f)
        capture("about-dark",dialog=true)
        compose.onNodeWithText("GitHub 开源地址").performClick();Assert.assertEquals("https://github.com/Chengeeker/ReviewX",target);Assert.assertTrue(hapticEvents.isEmpty())
        compose.onNodeWithText("我知道了").performClick();compose.onNodeWithText("GitHub 开源地址").assertDoesNotExist();Assert.assertEquals(listOf(HapticFeedbackType.VirtualKey),hapticEvents)
    }
    @Test fun videoControlsStayOnOneRowBelowOpaqueHeader() {
        activity.setup();val model=ReaderViewModel(activity.get().application);val media=Media("","",true);val request=GalleryRequest(listOf(media),0,"作者");var showChrome by mutableStateOf(true)
        compose.setContent {ReviewTheme(JSONObject().put("theme_mode",2)){CompositionLocalProvider(LocalActions provides UiActions(model,{},{},{})){VideoPlayer(media,request,false,null,{},active=false,showChrome=showChrome,onChrome={},onBack={},onControlsHeight={},onSave={},onPrevious=null,onNext=null)}}}
        compose.waitForIdle()
        val header=compose.onNodeWithTag("video-header").fetchSemanticsNode().boundsInRoot
        val surface=compose.onNodeWithTag("video-surface").fetchSemanticsNode().boundsInRoot
        val transport=compose.onNodeWithTag("video-transport-row").fetchSemanticsNode().boundsInRoot
        val speed=compose.onNodeWithText("1.0X").fetchSemanticsNode().boundsInRoot
        val fullscreen=compose.onNodeWithContentDescription("横屏").fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(header.bottom,surface.top,1f)
        Assert.assertEquals(compose.onRoot().fetchSemanticsNode().boundsInRoot.center.y,surface.center.y,1f)
        Assert.assertEquals(transport.center.y,speed.center.y,1f)
        Assert.assertEquals(transport.center.y,fullscreen.center.y,1f)
        compose.runOnUiThread {showChrome=false};compose.waitForIdle()
        val hiddenSurface=compose.onNodeWithTag("video-surface").fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(surface.top,hiddenSurface.top,1f);Assert.assertEquals(surface.bottom,hiddenSurface.bottom,1f)
        compose.runOnUiThread {showChrome=true};compose.waitForIdle()
        val restoredSurface=compose.onNodeWithTag("video-surface").fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(surface.top,restoredSurface.top,1f);Assert.assertEquals(surface.bottom,restoredSurface.bottom,1f)
    }
    @OptIn(ExperimentalLayoutApi::class)
    @Test fun videoViewportDoesNotMoveWhenStatusBarIsHidden() {
        activity.setup();val model=ReaderViewModel(activity.get().application);val media=Media("","",true);val request=GalleryRequest(listOf(media),0,"作者")
        var view:android.view.View?=null;var chrome by mutableStateOf(true);var visibleTop=0;var stableTop=0
        compose.setContent {view=androidx.compose.ui.platform.LocalView.current;val density=androidx.compose.ui.platform.LocalDensity.current;visibleTop=WindowInsets.statusBars.getTop(density);stableTop=WindowInsets.statusBarsIgnoringVisibility.getTop(density);ReviewTheme(JSONObject().put("theme_mode",2)){CompositionLocalProvider(LocalActions provides UiActions(model,{},{},{})){VideoPlayer(media,request,false,null,{},active=false,showChrome=chrome,onChrome={},onBack={},onControlsHeight={},onSave={},onPrevious=null,onNext=null)}}}
        fun insets(visible:Boolean):androidx.core.view.WindowInsetsCompat {
            val type=androidx.core.view.WindowInsetsCompat.Type.statusBars()
            val stable=androidx.core.graphics.Insets.of(0,48,0,0)
            return androidx.core.view.WindowInsetsCompat.Builder().setInsetsIgnoringVisibility(type,stable).setInsets(type,if(visible)stable else androidx.core.graphics.Insets.NONE).setVisible(type,visible).build()
        }
        compose.runOnUiThread {androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view!!,insets(true))};compose.waitForIdle()
        compose.runOnIdle {Assert.assertEquals(48,visibleTop);Assert.assertEquals(48,stableTop)}
        val initial=compose.onNodeWithTag("video-surface").fetchSemanticsNode().boundsInRoot
        compose.runOnUiThread {chrome=false;androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view!!,insets(false))};compose.waitForIdle()
        compose.runOnIdle {Assert.assertEquals(0,visibleTop);Assert.assertEquals(48,stableTop)}
        val hidden=compose.onNodeWithTag("video-surface").fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(initial.top,hidden.top,1f);Assert.assertEquals(initial.bottom,hidden.bottom,1f)
        compose.runOnUiThread {chrome=true;androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view!!,insets(true))};compose.waitForIdle()
        val restored=compose.onNodeWithTag("video-surface").fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(initial.top,restored.top,1f);Assert.assertEquals(initial.bottom,restored.bottom,1f)
    }
    @Test fun videoGalleryReturnsWithoutWaitingForImageFlightAndCanReopen() {
        activity.setup();val model=ReaderViewModel(activity.get().application);val media=Media("","",true);val request=GalleryRequest(listOf(media),0,"作者")
        var showing by mutableStateOf(true);var closed=0
        compose.setContent {ReviewTheme(JSONObject()){CompositionLocalProvider(LocalActions provides UiActions(model,{},{},{})){if(showing)MediaGallery(request,model){closed++;showing=false}}}}
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(160)
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
        compose.mainClock.autoAdvance=false
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle {Assert.assertEquals(1,closed);Assert.assertFalse(request.flight.active)}
        compose.mainClock.autoAdvance=true;compose.waitForIdle()
        compose.runOnIdle {showing=true};compose.waitForIdle()
        compose.mainClock.advanceTimeBy(160)
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
        compose.mainClock.autoAdvance=false
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle {Assert.assertEquals(2,closed);Assert.assertFalse(request.flight.active)}
        compose.mainClock.autoAdvance=true
    }
    @Test fun videoSingleTapHasOneHapticAndHonorsSetting() {
        activity.setup();val model=ReaderViewModel(activity.get().application);val media=Media("","",true);val request=GalleryRequest(listOf(media),0,"作者")
        var enabled by mutableStateOf(true);var chrome by mutableStateOf(false);val events=mutableListOf<HapticFeedbackType>()
        val feedback=object:HapticFeedback{override fun performHapticFeedback(hapticFeedbackType:HapticFeedbackType){events.add(hapticFeedbackType)}}
        compose.setContent {CompositionLocalProvider(LocalHapticFeedback provides feedback){ReviewTheme(JSONObject().put("haptics",enabled)){CompositionLocalProvider(LocalActions provides UiActions(model,{},{},{})){VideoPlayer(media,request,false,null,{},active=false,showChrome=chrome,onChrome={chrome=it},onBack={},onControlsHeight={},onSave={},onPrevious=null,onNext=null)}}}}
        val gesture=compose.onNodeWithTag("video-gesture")
        gesture.performTouchInput {down(center)}
        compose.runOnIdle {Assert.assertFalse(chrome);Assert.assertTrue(events.isEmpty())}
        gesture.performTouchInput {up()}
        compose.runOnIdle {Assert.assertTrue(chrome);Assert.assertEquals(listOf(HapticFeedbackType.VirtualKey),events);enabled=false;events.clear()}
        gesture.performTouchInput {advanceEventTime(500);click(center)}
        compose.runOnIdle {Assert.assertFalse(chrome);Assert.assertTrue(events.isEmpty())}
    }
    @Test fun videoDoubleTapAndCancelledDragDoNotToggleChrome() {
        activity.setup();val model=ReaderViewModel(activity.get().application);val media=Media("","",true);val request=GalleryRequest(listOf(media),0,"作者")
        var chrome by mutableStateOf(false);val events=mutableListOf<HapticFeedbackType>()
        val feedback=object:HapticFeedback{override fun performHapticFeedback(hapticFeedbackType:HapticFeedbackType){events.add(hapticFeedbackType)}}
        compose.setContent {CompositionLocalProvider(LocalHapticFeedback provides feedback){ReviewTheme(JSONObject().put("haptics",true)){CompositionLocalProvider(LocalActions provides UiActions(model,{},{},{})){VideoPlayer(media,request,false,null,{},active=false,showChrome=chrome,onChrome={chrome=it},onBack={},onControlsHeight={},onSave={},onPrevious=null,onNext=null)}}}}
        val gesture=compose.onNodeWithTag("video-gesture")
        gesture.performTouchInput {down(center);up()};compose.runOnIdle {Assert.assertTrue(chrome)}
        gesture.performTouchInput {advanceEventTime(100);down(center);up()};compose.runOnIdle {Assert.assertFalse(chrome);Assert.assertEquals(2,events.size)}
        gesture.performTouchInput {advanceEventTime(500);down(center);moveBy(Offset(0f,100f));up()}
        compose.runOnIdle {Assert.assertFalse(chrome)}
    }
    @Test fun localHistoryActionsHonorHapticSetting() {
        activity.setup();val model=ReaderViewModel(activity.get().application)
        model.settings.set("history_1","[{\"id\":\"123\",\"title\":\"历史帖子\",\"author\":\"作者\"}]")
        val state=ReaderState(authenticating=false,accountId="1",screens=listOf(ReaderScreen(Feed("Home",title="首页"),loaded=true),ReaderScreen(Feed("LocalHistory",title="本机浏览历史"),loaded=true)))
        var enabled by mutableStateOf(true);val events=mutableListOf<HapticFeedbackType>()
        val feedback=object:HapticFeedback{override fun performHapticFeedback(hapticFeedbackType:HapticFeedbackType){events.add(hapticFeedbackType)}}
        compose.setContent {CompositionLocalProvider(LocalHapticFeedback provides feedback){ReviewTheme(JSONObject().put("haptics",enabled)){ReaderApp(model,state)}}}
        compose.onNodeWithText("历史帖子").performClick();compose.runOnIdle {Assert.assertEquals(listOf(HapticFeedbackType.VirtualKey),events);events.clear()}
        compose.onNodeWithContentDescription("清空本机历史").performClick();compose.runOnIdle {Assert.assertEquals(listOf(HapticFeedbackType.VirtualKey),events);events.clear()}
        compose.onNodeWithText("取消").performClick();compose.runOnIdle {Assert.assertEquals(listOf(HapticFeedbackType.VirtualKey),events);events.clear();enabled=false}
        compose.onNodeWithContentDescription("清空本机历史").performClick();compose.onNodeWithText("清空").performClick()
        compose.runOnIdle {Assert.assertTrue(events.isEmpty());Assert.assertTrue(model.settings.history("1").isEmpty())}
    }
    @Test fun predictiveBackRevealsPreviousRouteAndCancellationReturnsCurrentPage() {
        activity.setup()
        val root=ReaderScreen(Feed("Settings",title="设置"),loaded=true)
        val child=ReaderScreen(Feed("About",title="关于"),loaded=true)
        val state=ReaderState(authenticating=false,screens=listOf(root,child))
        val routes=state.screens.mapIndexed { index, _ -> ReaderRoute(if(index==0)"root"else state.screens[index].key,state.copy(screens=state.screens.take(index+1))) }
        val progress=mutableStateMapOf<String,Float>()
        var rootComposed=false
        compose.setContent {
            ReaderPageStack(routes,progress) { route ->
                if(route.screens.size==1)rootComposed=true
                Box(Modifier.fillMaxSize().background(if(route.screens.size==1)androidx.compose.ui.graphics.Color.Red else androidx.compose.ui.graphics.Color.Blue).then(if(route.screens.size==1)Modifier else Modifier.testTag("current")))
            }
        }
        compose.waitForIdle()
        val current=compose.onNodeWithTag("current")
        val width=compose.onRoot().fetchSemanticsNode().boundsInRoot.width
        Assert.assertEquals(0f,current.fetchSemanticsNode().boundsInRoot.left,1f)
        compose.runOnIdle { progress[child.key]=.5f }
        compose.waitForIdle()
        Assert.assertTrue(rootComposed)
        Assert.assertEquals(width/2,current.fetchSemanticsNode().boundsInRoot.left,2f)
        compose.runOnIdle { progress.remove(child.key) }
        compose.waitForIdle()
        Assert.assertEquals(0f,current.fetchSemanticsNode().boundsInRoot.left,2f)
    }
    @Test fun grokUsesTheAppBrowserAndClosesOnAccountChanges() {
        activity.setup()
        val host = activity.get()
        val model = ReaderViewModel(host.application)
        var state by mutableStateOf(ReaderState(authenticating = false, accountId = "1"))
        compose.setContent { ReviewTheme(JSONObject()) { ReaderApp(model, state) } }
        fun openGrok() {
            compose.onNodeWithContentDescription("打开侧边栏").performClick()
            compose.onNodeWithText("Grok").performClick()
            compose.onNodeWithContentDescription("关闭 Grok").assertIsDisplayed()
            compose.onNodeWithText("x.com").assertIsDisplayed()
            compose.runOnIdle {
                Assert.assertNull(org.robolectric.Shadows.shadowOf(host).nextStartedActivity)
                Assert.assertEquals(1, model.state.value.screens.size)
            }
        }
        openGrok()
        compose.onNodeWithContentDescription("关闭 Grok").performClick()
        compose.onNodeWithContentDescription("关闭 Grok").assertDoesNotExist()
        openGrok()
        compose.runOnIdle { state = state.copy(accountId = "2") }
        compose.onNodeWithContentDescription("关闭 Grok").assertDoesNotExist()
        openGrok()
        compose.runOnIdle { state = state.copy(accountId = null) }
        compose.onNodeWithContentDescription("关闭 Grok").assertDoesNotExist()
        compose.onNodeWithContentDescription("打开侧边栏").performClick()
        compose.onNodeWithText("Grok").performClick()
        compose.runOnIdle { Assert.assertEquals("Login", model.state.value.screen.feed.kind) }
    }

    @Test fun grokOnlyRecoversOnceFromAnIdleSplash() {
        Assert.assertFalse(shouldRecoverGrok("2", 7999L, false))
        Assert.assertTrue(shouldRecoverGrok("2", 8000L, false))
        Assert.assertFalse(shouldRecoverGrok("2", 16000L, true))
        for (state in listOf(null, "0", "1", "3", "null")) {
            Assert.assertFalse(shouldRecoverGrok(state, 16000L, false))
        }
        Assert.assertFalse(recentGrokIdentity(null, 1000L))
        Assert.assertFalse(recentGrokIdentity(1000L, 999L))
        Assert.assertTrue(recentGrokIdentity(1000L, 120999L))
        Assert.assertFalse(recentGrokIdentity(1000L, 121000L))
    }
    @Test fun grokOnlyUsesTheActiveXSession() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        (ReaderViewModel::class.java.getDeclaredField("work").apply { isAccessible = true }.get(model) as? kotlinx.coroutines.Job)?.cancel()
        @Suppress("UNCHECKED_CAST")
        val flow = ReaderViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
            .get(model) as kotlinx.coroutines.flow.MutableStateFlow<ReaderState>
        val session = Session.parse("auth_token=example; ct0=test; twid=u%3D1; gt=guest")
        ReaderViewModel::class.java.getDeclaredField("session").apply { isAccessible = true }.set(model, session)
        val current = ReaderState(accountId = "1", authenticating = false)
        flow.value = current
        Assert.assertSame(session, model.grokSession("1"))
        flow.value = current.copy(expired = true)
        Assert.assertNull(model.grokSession("1"))
        flow.value = current.copy(accountId = "2")
        Assert.assertNull(model.grokSession("1"))
        Assert.assertNull(model.grokSession("2"))
        val cookies = grokCookies(session, dark = true, black = false)
        Assert.assertEquals(listOf("auth_token", "ct0", "twid", "night_mode"), cookies.map { it.substringBefore('=') })
        Assert.assertEquals("night_mode=1", cookies.last().substringBefore(';'))
        Assert.assertEquals("night_mode=2", grokCookies(session, dark = true, black = true).last().substringBefore(';'))
        Assert.assertEquals("night_mode=0", grokCookies(session, dark = false, black = true).last().substringBefore(';'))
        Assert.assertFalse(session.cookie.contains("night_mode"))
        Assert.assertTrue(cookies.all { it.contains("; Domain=x.com; Path=/; Secure;") })
        Assert.assertTrue(cookies.first().endsWith("; HttpOnly"))
        Assert.assertFalse(cookies[1].contains("HttpOnly"))
        Assert.assertEquals("https://x.com/i/grok", GROK_URL)
        Assert.assertTrue(isGrokPage(android.net.Uri.parse("$GROK_URL?conversation=1")))
        listOf("https://grok.com/", "https://x.com.evil.test/i/grok", "https://x.com/i/grok2",
            "http://x.com/i/grok", "https://x.com/i/flow/login").forEach {
            Assert.assertFalse(isGrokPage(android.net.Uri.parse(it)))
        }
    }
    @Test fun drawerFitsMenuContentAndKeepsFlutterSpacingAndRoutes() {
        activity.setup();var route="";var profile=false
        var viewport by mutableStateOf(411.dp)
        var scale by mutableDoubleStateOf(1.0)
        var user by mutableStateOf<User?>(null)
        compose.setContent {
            val settings = JSONObject().put("theme_mode", 1)
                .put("reading_settings", JSONObject().put("appTextScale", scale).toString())
            ReviewTheme(settings) {
                Surface(Modifier.width(viewport)) {
                    ModalNavigationDrawer(
                        drawerState = rememberDrawerState(DrawerValue.Open),
                        drawerContent = {
                            OriginalDrawer(ReaderState(user = user, authenticating = false), { profile = true }, { kind, _ -> route = kind })
                        },
                    ) { Box(Modifier.fillMaxSize()) }
                }
            }
        }
        val reference=JSONObject(File("../reference/layout/metrics.json").readText()).getJSONObject("drawer-light").getJSONObject("texts")
        val density=activity.get().resources.displayMetrics.density
        fun bounds(text:String)=compose.onNodeWithText(text,useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        capture("drawer-light")
        val anchor=bounds("未登录 / 访客")
        Assert.assertEquals(48f, (bounds("历史").top - bounds("Grok").top) / density, 1.5f)
        Assert.assertEquals(bounds("历史").left, bounds("Grok").left, 1f)
        compose.onNodeWithText("Grok").performClick();Assert.assertEquals("Grok",route)
        for(text in listOf("历史","通知","本机浏览历史")){
            val expected=reference.getJSONObject(text);val actual=bounds(text)
            Assert.assertEquals("$text x",expected.getDouble("x"),(actual.left/density).toDouble(),1.0)
            Assert.assertEquals("$text y",expected.getDouble("y")+48-reference.getJSONObject("未登录 / 访客").getDouble("y"),((actual.top-anchor.top)/density).toDouble(),1.5)
        }
        compose.onNodeWithText("本机浏览历史").performClick();Assert.assertEquals("LocalHistory",route)
        compose.onNodeWithText("未登录 / 访客").performClick();Assert.assertTrue(profile)
        capture("drawer-light")
        val label = "本机浏览历史"
        val row = compose.onNode(hasClickAction() and hasText(label))
        fun rowWidth() = row.fetchSemanticsNode().boundsInRoot.width / density
        fun textLayout(): androidx.compose.ui.text.TextLayoutResult {
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        val compactWidth = rowWidth()
        Assert.assertEquals(20f, compactWidth - bounds(label).right / density, 1f)
        Assert.assertTrue(compactWidth < 200f)
        compose.runOnIdle { user = User("1", "超长的账号显示名称".repeat(8), "long_handle", "", "") }
        Assert.assertEquals(compactWidth, rowWidth(), 1f)
        compose.runOnIdle { scale = 1.5 }
        Assert.assertTrue(rowWidth() > compactWidth)
        Assert.assertEquals(1, textLayout().lineCount)
        compose.runOnIdle { viewport = 240.dp }
        Assert.assertEquals(192f, rowWidth(), 1f)
        Assert.assertFalse(textLayout().hasVisualOverflow)
    }
    @Test fun drawerEntryAndEveryDestinationHonorConfirmedClickHaptics() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        var enabled by mutableStateOf(true)
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events.add(hapticFeedbackType)
            }
        }
        compose.setContent {
            val settings = JSONObject().put("haptics", enabled)
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ReviewTheme(settings) { ReaderApp(model, ReaderState(authenticating = false, settings = settings)) }
            }
        }
        for (title in listOf("Grok", "历史", "通知", "本机浏览历史", "未登录 / 访客")) {
            compose.onNodeWithContentDescription("打开侧边栏").performClick()
            val item = compose.onNodeWithText(title)
            val before = events.size
            item.performTouchInput { down(center); cancel() }
            compose.runOnIdle { Assert.assertEquals(before, events.size) }
            item.performClick()
            compose.runOnIdle { Assert.assertEquals(before + 1, events.size) }
        }
        compose.runOnIdle {
            Assert.assertEquals(10, events.size)
            enabled = false
        }
        compose.onNodeWithContentDescription("打开侧边栏").performClick()
        compose.onNodeWithText("Grok").performClick()
        compose.runOnIdle { Assert.assertEquals(10, events.size) }
    }
    @Test fun drawerDestinationBackButtonsGiveOneHapticAndHonorSetting() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val field = ReaderViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(model) as kotlinx.coroutines.flow.MutableStateFlow<ReaderState>
        var enabled by mutableStateOf(true)
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events.add(hapticFeedbackType)
            }
        }
        compose.setContent {
            val current by model.state.collectAsState()
            val settings = JSONObject().put("haptics", enabled)
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ReviewTheme(settings) { ReaderApp(model, current) }
            }
        }
        compose.runOnIdle {
            val work = ReaderViewModel::class.java.getDeclaredField("work").apply { isAccessible = true }
            (work.get(model) as? kotlinx.coroutines.Job)?.cancel()
            flow.value = ReaderState(authenticating = false, accountId = "1")
        }
        for ((title, kind) in listOf("历史" to "Bookmarks", "通知" to "NotificationsTimeline", "本机浏览历史" to "LocalHistory")) {
            compose.onNodeWithContentDescription("打开侧边栏").performClick()
            compose.onNodeWithText(title).performClick()
            val back = compose.onNodeWithContentDescription("返回")
            compose.runOnIdle {
                Assert.assertEquals(kind, model.state.value.screen.feed.kind)
                events.clear()
            }
            back.performTouchInput { down(center); cancel() }
            compose.runOnIdle {
                Assert.assertEquals(2, model.state.value.screens.size)
                Assert.assertTrue(events.isEmpty())
            }
            back.performTouchInput { click() }
            compose.runOnIdle {
                Assert.assertEquals(1, model.state.value.screens.size)
                Assert.assertEquals(listOf(HapticFeedbackType.VirtualKey), events)
            }
        }
        compose.runOnIdle {
            events.clear()
            model.open(Feed("Login", title = "账号登录"))
        }
        val loginBack = compose.onNodeWithContentDescription("返回")
        loginBack.performTouchInput { click() }
        compose.runOnIdle {
            Assert.assertEquals(1, model.state.value.screens.size)
            Assert.assertEquals(listOf(HapticFeedbackType.VirtualKey), events)
            enabled = false
            events.clear()
            model.open(Feed("Login", title = "账号登录"))
        }
        loginBack.performTouchInput { click() }
        compose.runOnIdle {
            Assert.assertEquals(1, model.state.value.screens.size)
            Assert.assertTrue(events.isEmpty())
        }
    }

    @Test fun composerBackUsesTheAppHapticSettingAcrossTheDialog() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        var enabled by mutableStateOf(true)
        val events = mutableListOf<String>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                Assert.assertEquals(HapticFeedbackType.VirtualKey, hapticFeedbackType)
                events.add("haptic")
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ReviewTheme(JSONObject().put("haptics", enabled)) {
                    CompositionLocalProvider(LocalActions provides UiActions(model, {}, {}, {})) {
                        ComposerScreen(ComposeRequest(), model) { events.add("close") }
                    }
                }
            }
        }
        val back = compose.onNodeWithContentDescription("返回")
        back.performTouchInput { click() }
        compose.runOnIdle {
            Assert.assertEquals(listOf("haptic", "close"), events)
            enabled = false
        }
        back.performTouchInput { click() }
        compose.runOnIdle { Assert.assertEquals(listOf("haptic", "close", "close"), events) }
    }

    @Test fun postAndReplyBackgroundsMatchThePageInDarkThemes() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val author = User("1", "作者", "author", "", "")
        val post = Post("123", author, "原帖正文", "", emptyList(), null, null, "", 0, 0, 0, "", false)
        val reply = post.copy(id = "124", text = "评论正文", replyTo = author.handle, replyToId = post.id)
        var screen by mutableStateOf(ReaderScreen())
        var settings by mutableStateOf(JSONObject())
        compose.setContent {
            ReviewTheme(settings) {
                Surface(Modifier.fillMaxSize(), color = LocalChrome.current.background) {
                    CompositionLocalProvider(LocalActions provides UiActions(model, {}, {}, {})) {
                        Column {
                            AppTopBar("帖子")
                            TimelineScreen(model, ReaderState(screens = listOf(screen)), rememberLazyListState(), bottom = 0)
                        }
                    }
                }
            }
        }

        val normalDark = 0xFF111215.toInt()
        for ((mode, expected) in listOf("dark" to normalDark, "dynamic-dark" to normalDark, "black" to android.graphics.Color.BLACK)) {
            for (route in listOf("HomeTimeline", "HomeLatestTimeline", "TweetDetail")) {
                val detail = route == "TweetDetail"
                compose.runOnIdle {
                    settings = JSONObject().put("theme_mode", 2)
                        .put("use_dynamic_color", mode == "dynamic-dark")
                        .put("key_is_pure_black_dark", mode == "black")
                        .put("reading_settings", JSONObject().put(HOME_POST_CONTENT_COLUMN, route != "HomeLatestTimeline").toString())
                    screen = ReaderScreen(Feed(route), posts = listOf(if (detail) reply else post),
                        selectedPost = post.takeIf { detail }, loaded = true)
                }
                val bitmap = capture("reader-background-$mode-$route")
                val labels = if (detail) listOf("帖子", "原帖正文", "回复", "评论正文") else listOf("帖子", "原帖正文")
                for (label in labels) {
                    val y = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.center.y.toInt()
                    Assert.assertEquals("$mode $route $label", expected, bitmap.getPixel(8, y))
                }
            }
        }
    }

    @Test fun commentThreadUsesAlignedColumnsAndMutedConnectors() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val author = User("1", "原帖作者", "author", "", "")
        val commentAuthor = User("2", "楼中楼作者", "commenter", "", "")
        val selected = Post("123", author, "原帖内容", "", emptyList(), null, null, "", 0, 0, 0, "", false)
        var previous = selected
        val replies = List(3) { index -> selected.copy(id = (200 + index).toString(), author = commentAuthor,
            text = "评论 $index", replyTo = previous.author.handle, replyToId = previous.id, conversationId = "123").also { previous = it } }
        val state = ReaderState(authenticating = false, accountId = "1", user = author,
            settings = JSONObject().put("theme_mode", 2).put("key_is_pure_black_dark", true),
            screens = listOf(ReaderScreen(), ReaderScreen(Feed("TweetDetail", "123", "帖子详情"), posts = replies,
                selectedPost = selected, loaded = true)))
        compose.setContent {
            ReviewTheme(state.settings) {
                Surface(color = LocalChrome.current.background) {
                    CompositionLocalProvider(LocalActions provides UiActions(model, {}, {}, {})) {
                        TimelineScreen(model, state, rememberLazyListState(), bottom = 0)
                    }
                }
            }
        }
        val comment = compose.onNodeWithText("评论 0")
        comment.performScrollTo()
        comment.assertIsDisplayed()
        compose.onAllNodesWithText("楼中楼作者", useUnmergedTree = true).onFirst().assertIsDisplayed()
        compose.onNodeWithText("回复给 @author", substring = true).assertExists()
        capture("comment-thread-layout")
    }

    @Test fun articleDetailExtendsBehindHeaderWithReadableTopInset() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val author = User("1", "作者", "author", "", "")
        val article = Post("123", author, "", "", emptyList(), null, null, "", 0, 0, 0, "", false)
            .copy(article = Article("123", "文章标题", "文章摘要", null, emptyList()))
        val detail = ReaderScreen(Feed("Article", "123", "X 文章"), selectedPost = article, loaded = true)
        val settings = JSONObject().put("theme_mode", 2).put("use_liquid_glass_effect", false)
        val state = ReaderState(authenticating = false, accountId = "1", user = author, rootTab = 2,
            screens = listOf(ReaderScreen(Feed("Settings")), detail), settings = settings)
        compose.setContent {
            ReviewTheme(settings) { ReaderApp(model, state) }
        }
        val header = compose.onNodeWithText("X 文章").getUnclippedBoundsInRoot()
        val body = compose.onNode(hasScrollToIndexAction()).getUnclippedBoundsInRoot()
        val text = compose.onNodeWithText("文章标题").getUnclippedBoundsInRoot()
        Assert.assertTrue("List extends behind the toolbar", body.top < header.top)
        Assert.assertTrue("Initial text clears the toolbar", text.top >= header.bottom)
    }

    @Test fun replySortKeepsContentAndScrollAnchorDuringReplacement() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val field = ReaderViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(model) as kotlinx.coroutines.flow.MutableStateFlow<ReaderState>
        val author = User("1", "作者", "author", "", "")
        val selected = Post("123", author, "原帖正文\n".repeat(65), "", emptyList(), null, null, "", 0, 0, 0, "", false)
        val replies = List(12) { index -> selected.copy(id = (200 + index).toString(), text = "评论 $index") }
        val screen = ReaderScreen(Feed("TweetDetail", "123", "帖子详情"), posts = replies,
            selectedPost = selected, loaded = true)
        compose.setContent {
            val current by model.state.collectAsState()
            ReviewTheme(current.settings) { ReaderApp(model, current) }
        }
        compose.runOnIdle {
            // Keep this route fixture independent of asynchronous credential restoration.
            val work = ReaderViewModel::class.java.getDeclaredField("work").apply { isAccessible = true }
            (work.get(model) as? kotlinx.coroutines.Job)?.cancel()
            flow.value = ReaderState(authenticating = false, accountId = "1", user = author,
                screens = listOf(ReaderScreen(), screen))
        }
        val sort = compose.onNodeWithText("相关")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        val y = sort.fetchSemanticsNode().boundsInRoot.top
        sort.performClick()
        compose.onNodeWithText("最近").performClick()
        compose.runOnIdle {
            Assert.assertEquals("Recency", flow.value.screen.feed.option)
            Assert.assertEquals(replies, flow.value.screen.posts)
        }
        Assert.assertEquals(y, compose.onNodeWithText("最近").fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.runOnIdle {
            flow.value = flow.value.copy(screens = flow.value.screens.dropLast(1) +
                flow.value.screen.copy(busy = true))
        }
        Assert.assertEquals(y, compose.onNodeWithText("最近").fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.runOnIdle {
            flow.value = flow.value.copy(screens = flow.value.screens.dropLast(1) +
                flow.value.screen.copy(busy = false, posts = replies.reversed()))
        }
        Assert.assertEquals(y, compose.onNodeWithText("最近").fetchSemanticsNode().boundsInRoot.top, 1f)
    }
    @Test fun requestAndFooterStatesKeepOriginalMessagesAndActions() {
        activity.setup();var screen by mutableStateOf(ReaderScreen(loaded=true));var retries=0
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",2)){Surface {Column{RequestStatus(screen.busy,screen.error){retries++};OriginalListFooter(screen,screen.feed.kind=="Followers"){retries++}}}}}}
        compose.onNodeWithText("暂无帖子，下拉刷新").assertIsDisplayed()
        compose.runOnIdle{screen=screen.copy(busy=true)}
        compose.onNodeWithText("正在连接 X… 若等待较久，请检查 VPN 或代理").assertIsDisplayed();compose.onNodeWithText("暂无帖子，下拉刷新").assertDoesNotExist()
        compose.runOnIdle{screen=screen.copy(busy=false,error="连接失败，请重试",cursor="next")}
        compose.onNodeWithText("重试").performClick();compose.onNodeWithText("重试加载").performClick();Assert.assertEquals(2,retries)
        capture("request-error-dark")
        compose.runOnIdle{screen=ReaderScreen(Feed("Followers"),loaded=true)};compose.onNodeWithText("没有用户").assertIsDisplayed()
        compose.runOnIdle{screen=ReaderScreen(Feed("NotificationsTimeline"),loaded=true)};compose.onNodeWithText("暂无通知").assertIsDisplayed()
    }
    @Test fun detailFailureUsesOriginalRetryAndChipKeepsThemeText() {
        activity.setup();var failed by mutableStateOf(true);var retried=false
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",2)){Surface {if(failed)DetailLoading("请求失败"){retried=true}else FlutterLabelChip("2.0X 倍速快进中")}}}}
        compose.onNodeWithText("重试").performClick();Assert.assertTrue(retried)
        compose.runOnIdle{failed=false};compose.onNodeWithText("2.0X 倍速快进中").assertIsDisplayed();capture("video-chip-dark")
    }
    @Test fun quoteComposerKeepsCounterBesideHelper() {
        activity.setup();val model=ReaderViewModel(activity.get().application)
        val post=Post("123",User("1","显示对照","reviewx","",""),"原版引用内容","",emptyList(),null,null,"",0,0,0,"",false)
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",1)){CompositionLocalProvider(LocalActions provides UiActions(model,{},{},{})){ComposerScreen(ComposeRequest(quote=post),model){}}}}}
        val helper=compose.onNodeWithText("本页发布文字，X 会校验账号对应的长度限制",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val count=compose.onNodeWithText("0/10000",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(helper.top,count.top,2f);Assert.assertTrue(count.left>=helper.right)
        compose.onNode(hasSetTextAction()).performTextInput("输入字体核对")
        val inputLayouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNode(hasSetTextAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(inputLayouts)}
        Assert.assertEquals(16f,inputLayouts.single().layoutInput.style.fontSize.value,.001f)
        compose.onNode(hasSetTextAction()).performTextClearance()
        capture("composer-light",dialog=true)
    }
    @Test fun startupFailureAndExpiredSessionRetainOriginalRecoveryUi() {
        activity.setup();val model=ReaderViewModel(activity.get().application);var startup by mutableStateOf(true)
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",2)){Surface(Modifier.fillMaxSize()){if(startup)ReaderApp(model,ReaderState(authenticating=false,startupError="恢复失败"))else ExpiredSessionBanner{}}}}}
        compose.onNodeWithText("恢复失败").assertIsDisplayed();compose.onNodeWithText("清除登录信息").assertIsDisplayed();compose.onNodeWithText("首页").assertDoesNotExist()
        compose.runOnIdle{startup=false};compose.onNodeWithText("X 会话已过期，请重新登录").assertIsDisplayed();compose.onNodeWithText("重新登录").assertHasClickAction();capture("expired-dark")
    }
    @Test fun failedImageOffersOriginalReloadAction() {
        activity.setup()
        compose.setContent {
            ReviewTheme(JSONObject().put("theme_mode", 1)) {
                Column {
                    NetworkImage("", "测试图", Modifier.size(160.dp))
                    NetworkImage("", "高清图覆盖层", Modifier.size(160.dp), transparentFallback = true)
                }
            }
        }
        compose.waitUntil(5000){compose.onAllNodesWithText("Failed to load image").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("Failed to load image").performClick()
        compose.waitUntil(5000){compose.onAllNodesWithText("Failed to load image").fetchSemanticsNodes().isNotEmpty()}
        compose.onAllNodesWithText("Failed to load image").assertCountEquals(1)
        compose.onNodeWithContentDescription("测试图").assertWidthIsEqualTo(160.dp).assertHeightIsEqualTo(160.dp)
        capture("image-error-light")
    }
    @Test fun photoTileUsesOriginalWhenItsPreviewFails() {
        activity.setup()
        val context = activity.get()
        val model = ReaderViewModel(context.application)
        val photo = Media("https://pbs.twimg.com/media/photo?format=jpg&name=small", "测试照片", false)
        val post = Post("101", User("51", "作者", "reader", "", ""), "", "", listOf(photo),
            null, null, "", 0, 0, 0, "", false)
        val requests = java.util.concurrent.ConcurrentLinkedQueue<Any>()
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val loader = coil.ImageLoader.Builder(context)
            .components {
                add(coil.intercept.Interceptor { chain ->
                    val request = chain.request
                    requests.add(request.data)
                    if (request.data == photo.original) {
                        coil.request.SuccessResult(android.graphics.drawable.BitmapDrawable(context.resources, bitmap),
                            request, coil.decode.DataSource.NETWORK)
                    } else {
                        coil.request.ErrorResult(null, request, java.io.IOException("preview unavailable"))
                    }
                })
            }
            .build()
        var gallery: GalleryRequest? = null
        coil.Coil.setImageLoader(loader)
        try {
            compose.setContent {
                ReviewTheme(JSONObject()) {
                    CompositionLocalProvider(LocalActions provides UiActions(model, { gallery = it }, {}, {})) {
                        MediaGrid(post)
                    }
                }
            }
            val tile = compose.onNodeWithContentDescription("测试照片")
            compose.waitUntil(5_000) { requests.contains(photo.original) }
            compose.waitUntil(5_000) {
                tile.performClick()
                gallery?.sourceImage != null
            }
            compose.onNodeWithText("Failed to load image").assertDoesNotExist()
            Assert.assertEquals(listOf(photo.url, photo.original), requests.toList())
            val opened = requireNotNull(gallery)
            Assert.assertEquals(photo, opened.media[opened.index])
        } finally {
            coil.Coil.reset()
            loader.shutdown()
        }
    }
    @Test fun exploreErrorUsesContinuousDarkBackground() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val screen = ReaderScreen(Feed("Explore"), auxiliaryError = "网络连接失败")
        compose.setContent {
            ReviewTheme(JSONObject().put("theme_mode", 2)) {
                Surface(color = LocalChrome.current.background) {
                    CompositionLocalProvider(LocalActions provides UiActions(model, {}, {}, {})) {
                        Column(Modifier.fillMaxSize()) {
                            HeaderSurface(frosted = true) { Box(Modifier.fillMaxWidth().height(48.dp)) }
                            TimelineScreen(model, ReaderState(screens = listOf(screen)), rememberLazyListState(), bottom = 0)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("重试").assertIsDisplayed()
        val top = compose.onNodeWithText("网络连接失败").fetchSemanticsNode().boundsInRoot.center.y.toInt()
        val bottom = compose.onNodeWithText("推荐关注").fetchSemanticsNode().boundsInRoot.center.y.toInt()
        val bitmap = capture("explore-error-dark")
        for (y in 0..bottom) {
            Assert.assertEquals("Dark background at row $y (error center $top)", 0xFF111215.toInt(), bitmap.getPixel(8, y))
        }
    }

    @Test fun exploreSearchOpensFocusedPageAndRestoresTrendPosition() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        compose.runOnUiThread { model.selectRoot(1) }
        val trends = List(20) { Trend("测试趋势 $it", "技术", "20 条帖子") }
        compose.setContent {
            val state by model.state.collectAsState()
            val shown = state.copy(accountId = "test", restoring = false, screens = state.screens.map { screen ->
                if (screen.feed.kind == "Explore") screen.copy(trends = trends, loaded = true) else screen
            })
            ReviewTheme(JSONObject().put("theme_mode", 2).put("key_is_pure_black_dark", true)) {
                Surface(color = LocalChrome.current.background) { ReaderApp(model, shown) }
            }
        }
        compose.onNodeWithText("搜索 X").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        capture("explore-search-entry")

        compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("测试趋势 0"))).performScrollToIndex(7)
        val trend = compose.onNodeWithText("测试趋势 7")
        val top = trend.fetchSemanticsNode().boundsInRoot.top
        val exploreKey = model.state.value.screen.key
        compose.onNodeWithText("搜索 X").performClick()
        val field = compose.onNode(hasSetTextAction())
        field.assertIsFocused()
        compose.onNodeWithText("搜索用户、话题或关键词").assertIsDisplayed()
        compose.onNodeWithText("首页").assertDoesNotExist()
        compose.onNodeWithText("当前趋势").assertDoesNotExist()
        capture("search-input-page")

        compose.onNodeWithContentDescription("返回").performClick()
        Assert.assertEquals(exploreKey, model.state.value.screen.key)
        Assert.assertEquals(top, trend.fetchSemanticsNode().boundsInRoot.top, 1f)

        compose.onNodeWithText("搜索 X").performClick()
        field.performTextInput("Compose")
        val searchKey = model.state.value.screen.key
        field.performImeAction()
        compose.onNodeWithText("最新").assertIsDisplayed()
        Assert.assertEquals("SearchTimeline", model.state.value.screen.feed.kind)
        Assert.assertEquals("Compose", model.state.value.screen.feed.value)
        Assert.assertEquals(searchKey, model.state.value.screen.key)
        compose.onNodeWithContentDescription("返回").performClick()
        Assert.assertEquals(exploreKey, model.state.value.screen.key)
        Assert.assertEquals(top, trend.fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test fun searchFieldSubmitAndResultFiltersHonorHapticSetting() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val state = ReaderState(screens = listOf(ReaderScreen(Feed("SearchTimeline", "照片", "搜索结果", "Top"))))
        var enabled by mutableStateOf(true)
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                if (hapticFeedbackType == HapticFeedbackType.VirtualKey) events.add(hapticFeedbackType)
            }
        }
        compose.setContent {
            CompositionLocalProvider(
                LocalHapticFeedback provides feedback,
                LocalActions provides UiActions(model, {}, {}, {}),
            ) {
                ReviewTheme(JSONObject().put("haptics", enabled)) {
                    SearchResults(model, state, rememberLazyListState())
                }
            }
        }
        val field = compose.onNode(hasSetTextAction())
        val submit = compose.onNodeWithContentDescription("搜索")
        val filter = compose.onNodeWithText("最新")
        field.performTouchInput { down(center); cancel() }
        compose.runOnIdle { Assert.assertTrue(events.isEmpty()) }
        field.performTouchInput { click() }
        field.assertIsFocused()
        compose.runOnIdle { Assert.assertEquals("input tap", 1, events.size) }
        field.performTouchInput { click() }
        compose.runOnIdle { Assert.assertEquals("tap while already focused", 2, events.size) }
        field.performImeAction()
        compose.runOnIdle { Assert.assertEquals("keyboard search", 3, events.size) }
        submit.performTouchInput { click() }
        compose.runOnIdle { Assert.assertEquals("search arrow", 4, events.size) }
        filter.performClick()
        compose.runOnIdle {
            Assert.assertEquals("result filter", 5, events.size)
            enabled = false
        }
        field.performTouchInput { click() }
        submit.performTouchInput { click() }
        filter.performClick()
        compose.runOnIdle { Assert.assertEquals("haptics disabled", 5, events.size) }
    }
    @Test fun progressRetainsFlutterSizeAndAccessibilityWhenConstrained() {
        activity.setup()
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject()){Column{FlutterProgress();FlutterProgress(Modifier.size(18.dp),strokeWidth=2.dp)}}}}
        val nodes=compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes()
        val density=activity.get().resources.displayMetrics.density
        Assert.assertEquals(2,nodes.size);Assert.assertEquals(36f,nodes[0].boundsInRoot.width/density,.01f);Assert.assertEquals(18f,nodes[1].boundsInRoot.width/density,.01f)
        nodes.forEach{Assert.assertEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate,it.config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo])}
    }
    @Test fun composerCountsVisibleCharactersAndWebDavShowsFieldValidation() {
        Assert.assertEquals(3,composerText("A👍🏽e\u0301").second)
        val limited=composerText("x".repeat(9999)+"😀"+"y");Assert.assertEquals(10000,limited.second);Assert.assertTrue(limited.first.endsWith("😀"))
        Assert.assertEquals(setOf("url","user","password"),webDavFormErrors("","","").keys)
        Assert.assertTrue(webDavFormErrors("https://example.com/dav/","user","secret").isEmpty())
        Assert.assertEquals(setOf("url"),webDavFormErrors("https://user@example.com/?token=1","user","secret").keys)
    }
    @Test fun postDatesUseTheSameTemporalTypeForRelativeTime() {
        val recent=java.time.Instant.now().minusSeconds(310)
        val settings=JSONObject().put("relativeTime",true)
        Assert.assertEquals("5 分钟前",postTime(recent.toString(),settings))
        val legacy=recent.atZone(java.time.ZoneOffset.UTC).format(java.time.format.DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy",java.util.Locale.US))
        Assert.assertEquals("5 分钟前",postTime(legacy,settings))
        Assert.assertEquals("2020-01-02 03:04:05 UTC",postTime("2020-01-02T03:04:05Z",JSONObject().put("utcTime",true).put("showYear",true).put("showSeconds",true)))
        Assert.assertEquals("",postTime("invalid",settings))
    }
    @Test fun cacheThresholdDialogKeepsFlutterDenseRows() {
        Assert.assertEquals("1.00 GB",formatBytes(1073741824))
        Assert.assertEquals("1.5 KB",formatBytes(1536))
        activity.setup();val model=ReaderViewModel(activity.get().application)
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",1)){Surface{CacheSettings(model)}}}}
        compose.waitUntil(10000){compose.onAllNodesWithText("自动清理缓存阈值").fetchSemanticsNodes().any{it.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)}}
        compose.onNodeWithText("自动清理缓存阈值").performClick()
        compose.onNodeWithText("选择自动清理阈值").assertIsDisplayed()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText("50 MB",useUnmergedTree=true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(layouts)}
        Assert.assertEquals(13f,layouts.single().layoutInput.style.fontSize.value,.001f)
        val density=activity.get().resources.displayMetrics.density
        fun top(text:String)=compose.onNodeWithText(text,useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.top/density
        val reference=JSONObject(File("../reference/layout/metrics.json").readText()).getJSONObject("cache-threshold-light").getJSONObject("texts")
        Assert.assertEquals(reference.getJSONObject("100 MB").getDouble("y")-reference.getJSONObject("50 MB").getDouble("y"),(top("100 MB")-top("50 MB")).toDouble(),.5)
        val dialogWidth=requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog().window).decorView.width/density
        val dialogOffset=(411f-dialogWidth)/2
        Assert.assertEquals(reference.getJSONObject("选择自动清理阈值").getDouble("x"),(dialogOffset+compose.onNodeWithText("选择自动清理阈值",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.left/density).toDouble(),1.0)
        Assert.assertEquals(reference.getJSONObject("取消").getDouble("x"),(dialogOffset+compose.onNodeWithText("取消",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.left/density).toDouble(),1.0)
        capture("cache-threshold-light",dialog=true)
        compose.onNodeWithText("取消").performClick();compose.onNodeWithText("选择自动清理阈值").assertDoesNotExist()
    }
    @Test fun specifiedLineBoxesAndTileBaselinesScaleWithoutOverlap() {
        activity.setup();var scale by mutableFloatStateOf(1f);var expectedLine=0f;var expectedTitle=0f;var expectedSubtitle=0f
        compose.runOnUiThread {activity.get().setContent {ReviewTheme(JSONObject().put("theme_mode",1)){
            val density=androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density,scale)){
                with(androidx.compose.ui.platform.LocalDensity.current){expectedLine=27.94.sp.toDp().value;expectedTitle=20.25.sp.toDp().value;expectedSubtitle=17.5.sp.toDp().value}
                Surface {Column(Modifier.width(280.dp)){
                    Box(Modifier.testTag("line-box")){Text("导出诊断日志",Modifier.flutterLineHeight(MaterialTheme.typography.titleLarge.lineHeight),style=MaterialTheme.typography.titleLarge)}
                    SettingRow("图片存储路径","Pictures/ReviewX/",titleStyle=flutterTileTitle().copy(fontSize=16.sp,lineHeight=21.6.sp),subtitleStyle=flutterTileSubtitle().copy(fontSize=14.sp,lineHeight=19.6.sp))
                    Box(Modifier.testTag("multiline-tile")){SettingRow("多行标题需要在窄屏中完整显示，不能被固定高度裁切","较长的副标题也需要自动换行并避开前面的标题")}
                }}
            }
        }}}
        val density=activity.get().resources.displayMetrics.density
        for(fontScale in listOf(.8f,1f,1.4f,2f)) {
            compose.runOnIdle{scale=fontScale};compose.waitForIdle()
            Assert.assertEquals(expectedLine,compose.onNodeWithTag("line-box").fetchSemanticsNode().boundsInRoot.height/density,.6f)
            fun lineBox(text:String,height:Float):Float {
                val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                compose.onNodeWithText(text,useUnmergedTree=true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(layouts)}
                val result=layouts.single()
                return (result.lastBaseline-result.firstBaseline)/density+height
            }
            val minimum=lineBox("多行标题需要在窄屏中完整显示，不能被固定高度裁切",expectedTitle)+lineBox("较长的副标题也需要自动换行并避开前面的标题",expectedSubtitle)+22f
            Assert.assertTrue(compose.onNodeWithTag("multiline-tile").fetchSemanticsNode().boundsInRoot.height/density>=minimum-1f)
        }
    }
    private fun capture(name:String,dialog:Boolean=false):Bitmap {
        compose.waitForIdle()
        val view=if(dialog)requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog().window).decorView else activity.get().window.decorView
        val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        compose.runOnUiThread {
            val canvas = android.graphics.Canvas(bitmap)
            canvas.javaClass.getMethod("setHwFeaturesInSwModeEnabled", Boolean::class.javaPrimitiveType).invoke(canvas, true)
            view.draw(canvas)
        }
        val file=File("build/parity/$name.png");requireNotNull(file.parentFile).mkdirs();file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        Assert.assertTrue(bitmap.width>0 && bitmap.height>0)
        val density=activity.get().resources.displayMetrics.density;val texts=JSONObject()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Text),useUnmergedTree=true).fetchSemanticsNodes().forEach{node->
            val text=node.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString(""){it.text};val r=node.boundsInRoot
            val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            val style=layouts.firstOrNull()?.layoutInput?.style
            texts.put(text,JSONObject().put("x",r.left/density).put("y",r.top/density).put("width",r.width/density).put("height",r.height/density).put("fontSize",style?.fontSize?.value?.takeIf{it.isFinite()}).put("lineHeight",style?.lineHeight?.value?.takeIf{it.isFinite()}).put("lineHeightStyle",style?.lineHeightStyle.toString()).put("platformStyle",style?.platformStyle.toString()))
        }
        File("build/parity/$name.json").writeText(texts.toString(2))
        return bitmap
    }
}
