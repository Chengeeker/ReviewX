package com.review.x

import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal const val GROK_URL = "https://x.com/i/grok"
private const val GROK_PROFILE = "reviewx-grok"
private val grokLock = Mutex()

internal fun grokCookies(session: Session): List<String> {
    val fields = Session.fields(session.cookie)
    return listOf("auth_token", "ct0", "twid").map { name ->
        val value = fields.getValue(name)
        val flags = if (name == "auth_token") "; HttpOnly" else ""
        "$name=$value; Domain=x.com; Path=/; Secure; SameSite=Lax$flags"
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun GrokPage(model: ReaderViewModel, route: String) {
    val context = LocalContext.current
    val session = model.grokSession(route)
    if (session == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("请重新登录 X 后打开 Grok") }
        return
    }
    val supported = remember {
        runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) &&
                WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)
        }.getOrDefault(false)
    }
    if (!supported) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("当前 WebView 不支持独立会话")
            FlutterTextButton(onClick = {
                runCatching { NativeServices.open(context, GROK_URL) }.onFailure { model.message("无法打开浏览器") }
            }) { Text("使用浏览器账号打开 Grok") }
        }
        return
    }
    var error by remember(session) { mutableStateOf<String?>(null) }
    if (error != null) {
        DetailLoading(error) { error = null }
        return
    }
    var ready by remember(session) { mutableStateOf(false) }
    var loading by remember(session) { mutableStateOf(true) }
    LaunchedEffect(session, route) {
        try {
            AppNetwork.awaitWebView(context.applicationContext)
            // Serialize cleanup with rapid re-entry. Never touch the login WebView's default profile.
            grokLock.withLock {
                val profile = ProfileStore.getInstance().getOrCreateProfile(GROK_PROFILE)
                suspend fun clear() = suspendCoroutine<Unit> { done ->
                    WebStorageCompat.deleteBrowsingData(profile.webStorage) { done.resume(Unit) }
                }
                clear()
                try {
                    for (cookie in grokCookies(session)) {
                        ensureActive()
                        check(model.grokSession(route) === session)
                        check(suspendCoroutine<Boolean> { done ->
                            profile.cookieManager.setCookie(GROK_URL, cookie) { done.resume(it) }
                        })
                    }
                    ensureActive()
                    check(model.grokSession(route) === session)
                    ready = true
                    awaitCancellation()
                } finally {
                    clear()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "无法打开 Grok，请检查 X 登录状态后重试"
        }
    }
    val background = LocalChrome.current.background.toArgb()
    Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
        if (ready) AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    WebViewCompat.setProfile(this, GROK_PROFILE)
                    setBackgroundColor(background)
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val uri = request.url
                            if (uri.scheme != "https") return true
                            if (!request.isForMainFrame || uri.encodedAuthority == "x.com") return false
                            if (request.hasGesture() && safeLink(uri.toString())) {
                                runCatching { NativeServices.open(ctx, uri.toString()) }.onFailure { model.message("无法打开链接") }
                            } else error = "Grok 暂时无法在 X 中打开"
                            return true
                        }
                        override fun onPageFinished(view: WebView, url: String) { loading = false }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                            if (request.isForMainFrame) error = "Grok 加载失败，请检查网络"
                        }
                    }
                    if (model.grokSession(route) === session) loadUrl(GROK_URL)
                }
            },
            onReset = null,
            onRelease = { it.stopLoading(); it.destroy() },
            update = {},
        )
        if (loading) FlutterProgress()
    }
}
