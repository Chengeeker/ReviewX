package com.review.x

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi", application = Application::class)
class SpecialFollowingTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java)

    @get:Rule
    val compose = AndroidComposeTestRule(TestRule { test, _ -> test }) { activity.get() }

    @After
    fun cleanup() {
        activity.pause().stop().destroy()
    }

    @Test
    fun settingsPersistSpecialFollowingPerAccountAndWhitelistBackup() {
        activity.setup()
        val settings = AppSettings(activity.get())
        val tibo = User("1001", "Tibo", "thsottiaux", "https://pbs.twimg.com/profile_images/1.jpg", "", verified = true)
        val bird = User("1002", "屠鸟哥", "tuniaoge", "", "", verified = false)

        assertTrue(AppSettings.localBackupKey("special_following_42"))
        assertTrue(AppSettings.localBackupKey("reviewx_xcache_v1_42_timeline_special"))
        assertFalse(AppSettings.localBackupKey("special_following_invalid"))

        assertTrue(settings.toggleSpecialFollowing("42", tibo))
        assertTrue(settings.toggleSpecialFollowing("42", bird))
        assertEquals(listOf("1002", "1001"), settings.specialFollowing("42").map { it.id })
        assertTrue(settings.isSpecialFollowing("42", "1001"))
        assertFalse(settings.isSpecialFollowing("99", "1001"))
        assertTrue(settings.specialFollowing("99").isEmpty())

        assertFalse(settings.toggleSpecialFollowing("42", tibo))
        assertEquals(listOf("1002"), settings.specialFollowing("42").map { it.id })

        settings.removeSpecialFollowing("42", "1002")
        assertTrue(settings.specialFollowing("42").isEmpty())
    }

    @Test
    fun mergesAndSortsSpecialTimelineNewestFirstAndDeduplicates() {
        val a = User("1", "A", "a", "", "")
        val b = User("2", "B", "b", "", "")
        val older = Post("10", a, "old", "2026-12-20T10:00:00Z", emptyList(), null, null, "", 0, 0, 0, "", false)
        val newest = Post("30", b, "new", "2026-12-27T10:00:00Z", emptyList(), null, null, "", 0, 0, 0, "", false)
        val middle = Post("20", a, "mid", "2026-12-25T10:00:00Z", emptyList(), null, null, "", 0, 0, 0, "", false)
        val dup = newest.copy(text = "duplicate")

        val merged = mergeSpecialPosts(listOf(listOf(older, middle), listOf(newest, dup)))
        assertEquals(listOf("30", "20", "10"), merged.map { it.id })
        assertEquals("new", merged.first().text)
    }

    @Test
    fun cacheKindMapsSpecialFollowing() {
        assertEquals("for_you", cacheKind("HomeTimeline"))
        assertEquals("following", cacheKind("HomeLatestTimeline"))
        assertEquals("special", cacheKind("SpecialFollowing"))
    }

    @Test
    fun homeGroupDropdownSwitchesToSpecialFollowingAndShowsEmptyState() {
        activity.setup()
        val model = ReaderViewModel(activity.get().application)
        val settings = JSONObject().put("theme_mode", 2).put("floating_nav", true)
        val home = ReaderState(
            accountId = "42",
            authenticating = false,
            settings = settings,
            screens = listOf(ReaderScreen(feed = Feed(), loaded = true)),
        )
        compose.setContent {
            ReviewTheme(settings) {
                Surface { ReaderApp(model, home) }
            }
        }
        compose.onNodeWithText("为你推荐").assertIsDisplayed()
        compose.onNodeWithContentDescription("切换分组").performClick()
        compose.onNodeWithText("默认分组").assertIsDisplayed()
        compose.onNodeWithText("管理").assertIsDisplayed()
        compose.onNodeWithText("正在关注").assertIsDisplayed()
        compose.onNodeWithText("特别关注").assertIsDisplayed().performClick()
        compose.onNodeWithText("默认分组").assertDoesNotExist()
        assertEquals(2, model.state.value.homeTab)
        assertEquals("SpecialFollowing", model.state.value.screen.feed.kind)
    }

    @Test
    fun specialFollowingEmptyStateShowsActionButton() {
        activity.setup()
        compose.setContent {
            ReviewTheme(JSONObject().put("theme_mode", 2)) {
                Surface { SpecialFollowingEmpty {} }
            }
        }
        compose.onNodeWithText("还没有特别关注的博主").assertIsDisplayed()
        compose.onNodeWithText("去添加博主").assertIsDisplayed()
    }
}
