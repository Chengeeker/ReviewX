package com.review.x

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationTest {
    @Test
    fun buildsCredentialFreePostTranslateRequest() {
        val request = NativeServices.buildGoogleTranslateRequest("Hello world\nSecond line")
        assertEquals("POST", request.method)
        assertEquals("https", request.url.scheme)
        assertEquals("translate.googleapis.com", request.url.host)
        assertEquals("/translate_a/single", request.url.encodedPath)
        assertEquals("gtx", request.url.queryParameter("client"))
        assertEquals("auto", request.url.queryParameter("sl"))
        assertEquals("zh-CN", request.url.queryParameter("tl"))
        assertEquals("t", request.url.queryParameter("dt"))
        assertNull(request.header("Cookie"))
        assertNull(request.header("Authorization"))
        assertEquals(ReaderRepository.USER_AGENT, request.header("User-Agent"))
        val form = request.body as FormBody
        assertEquals(1, form.size)
        assertEquals("q", form.name(0))
        assertEquals("Hello world\nSecond line", form.value(0))
    }

    @Test
    fun parsesMultiSegmentAndIgnoresNullEntries() {
        val raw = """[[["你好世界。\n\n","Hello world.\n\n",null,null,10],[null,"skip"],null,["这是测试","This is a test",null,null,3]],null,"en"]"""
        assertEquals("你好世界。\n\n这是测试", NativeServices.parseGoogleTranslation(raw))
    }

    @Test(expected = ApiFailure::class)
    fun rejectsMalformedOrEmptyTranslationResponse() {
        NativeServices.parseGoogleTranslation("""[[[null,"Hello"]],null,"en"]""")
    }

    @Test(expected = ApiFailure::class)
    fun rejectsHtmlCaptchaResponse() {
        NativeServices.parseGoogleTranslation("<html><body>Sorry</body></html>")
    }

    @Test
    fun restrictsTranslateRedirectsToGoogleHttpsHosts() {
        val origin = "https://translate.googleapis.com/translate_a/single".toHttpUrl()
        assertNotNull(NativeServices.allowedTranslateRedirect("https://translate.google.com/translate_a/single", origin))
        assertNull(NativeServices.allowedTranslateRedirect("http://translate.googleapis.com/translate_a/single", origin))
        assertNull(NativeServices.allowedTranslateRedirect("https://evil.example/translate_a/single", origin))
        assertNull(NativeServices.allowedTranslateRedirect("https://www.google.com/sorry/index", origin))
    }

    @Test
    fun parsesGrokTranslationFromOuterVisibilityWrapperAndExpandsUrls() {
        val raw = JSONObject(
            """
            {
              "__typename": "TweetWithVisibilityResults",
              "grok_translated_post_with_availability": {
                "is_available": true,
                "data": {
                  "translation": "外层解包 https://t.co/abc",
                  "entities": {
                    "urls": [
                      { "url": "https://t.co/abc", "expanded_url": "https://example.com/full" }
                    ]
                  }
                }
              },
              "tweet": {
                "rest_id": "123456",
                "core": {
                  "user_results": {
                    "result": {
                      "rest_id": "42",
                      "legacy": { "screen_name": "tester", "name": "Tester" }
                    }
                  }
                },
                "legacy": {
                  "full_text": "Wrapped tweet https://t.co/abc",
                  "created_at": "Wed Oct 10 20:19:24 +0000 2018"
                }
              }
            }
            """.trimIndent()
        )
        val post = Post.parse(raw)
        assertNotNull(post)
        assertEquals("外层解包 https://example.com/full", post!!.translated)
    }

    @Test
    fun detectsForeignTextConsistently() {
        assertTrue(NativeServices.needsTranslation("Hello world"))
        assertTrue(NativeServices.needsTranslation("こんにちはテスト"))
        assertFalse(NativeServices.needsTranslation("你好世界"))
        assertFalse(NativeServices.needsTranslation("Hello 你好"))
        assertFalse(NativeServices.needsTranslation("12"))
    }
}
