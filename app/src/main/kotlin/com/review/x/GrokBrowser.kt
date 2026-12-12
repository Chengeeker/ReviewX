package com.review.x

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.*
import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
private const val PROFILE = "reviewx-grok"
private val browserLock = Mutex()

internal fun grokCookies(session: Session): List<String> {
    val fields = Session.fields(session.cookie)
    return listOf("auth_token", "ct0", "twid").map { name ->
        val flags = if (name == "auth_token") "; HttpOnly" else ""
        "$name=${fields.getValue(name)}; Domain=x.com; Path=/; Secure; SameSite=Lax$flags"
    }
}

internal fun isGrokPage(uri: Uri): Boolean =
    uri.scheme == "https" && uri.encodedAuthority == "x.com" &&
        (uri.path == "/i/grok" || uri.path.orEmpty().startsWith("/i/grok/"))

@Composable
internal fun GrokBrowser(model: ReaderViewModel, account: String, close: () -> Unit) {
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        var attempt by remember { mutableIntStateOf(0) }
        Surface(color = LocalChrome.current.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = hapticClick(close)) { Glyph("close_rounded", "关闭 Grok") }
                    Text("x.com", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = hapticClick { attempt++ }) { Glyph("refresh_rounded", "重新加载 Grok") }
                }
                key(attempt) {
                    GrokContent(model, account, retry = { attempt++ }, login = {
                        close()
                        model.open(Feed("Login", title = "账号登录"))
                    })
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GrokContent(model: ReaderViewModel, account: String, retry: () -> Unit, login: () -> Unit) {
    val context = LocalContext.current
    val background = LocalChrome.current.background.toArgb()
    var failure by remember { mutableStateOf<ApiFailure?>(null) }
    failure?.let { problem ->
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(problem.message.orEmpty())
            FlutterTextButton(onClick = if (problem.expired) login else retry) {
                Text(if (problem.expired) "登录 X" else "重试")
            }
        }
        return
    }
    val frame = remember { FrameLayout(context) }
    var loading by remember { mutableStateOf(true) }
    var slow by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { frame }, modifier = Modifier.fillMaxSize())
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (slow) Surface(Modifier.align(Alignment.TopCenter)) {
            Text("对话尚未加载，可点右上角刷新", Modifier.padding(12.dp))
        }
    }
    LaunchedEffect(frame) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                throw ApiFailure("请更新 Android System WebView 后再打开 Grok")
            }
            AppNetwork.awaitWebView(context.applicationContext)
            val session = model.verifiedGrokSession(account)
            // Wait for cleanup on rapid reopen, including writes still in flight when the tab closed.
            browserLock.withLock {
                val profile = ProfileStore.getInstance().getOrCreateProfile(PROFILE)
                suspend fun clear() = suspendCoroutine<Unit> { done ->
                    WebStorageCompat.deleteBrowsingData(profile.webStorage) { done.resume(Unit) }
                }
                clear()
                try {
                    val manager = profile.cookieManager
                    for (cookie in grokCookies(session)) {
                        ensureActive()
                        check(model.grokSession(account) === session)
                        check(suspendCoroutine<Boolean> { done ->
                            manager.setCookie(GROK_URL, cookie) { done.resume(it) }
                        })
                    }
                    ensureActive()
                    check(model.grokSession(account) === session)
                    check(Session.parse(manager.getCookie(GROK_URL).orEmpty()).userId == account)
                    val web = WebView(context)
                    val client = GrokClient({ loading = false }, { failure = it })
                    try {
                        WebViewCompat.setProfile(web, PROFILE)
                        web.setBackgroundColor(background)
                        web.isSaveEnabled = false
                        web.settings.apply {
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            useWideViewPort = true
                        }
                        web.webChromeClient = WebChromeClient()
                        web.webViewClient = client
                        frame.addView(web, -1, -1)
                        web.loadUrl(GROK_URL)
                        // Page completion can precede the X chat UI. Check only for an input, never its contents.
                        delay(15000)
                        if (!client.rendererGone) web.evaluateJavascript(
                            """!!document.querySelector('textarea, [contenteditable="true"], [role="textbox"]')"""
                        ) { result -> slow = result == "false" }
                        delay(5000)
                        slow = false
                        awaitCancellation()
                    } finally {
                        frame.removeView(web)
                        if (!client.rendererGone) web.stopLoading()
                        web.destroy()
                    }
                } finally {
                    clear()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = error as? ApiFailure ?: ApiFailure("无法在当前账号打开 Grok，请检查系统 WebView 后重试")
        }
    }
}

private class GrokClient(
    val loaded: () -> Unit,
    val fail: (ApiFailure) -> Unit,
) : WebViewClient() {
    var rendererGone = false
        private set
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        if (uri.scheme != "https") return true
        if (!request.isForMainFrame || isGrokPage(uri)) return false
        if (request.hasGesture() && safeLink(uri.toString())) {
            runCatching { NativeServices.open(view.context, uri.toString()) }
        } else checkLocation(uri)
        return true
    }
    private fun checkLocation(uri: Uri) {
        if (isGrokPage(uri)) return
        fail(if (uri.encodedAuthority == "x.com" &&
            (uri.path == "/login" || uri.path.orEmpty().startsWith("/i/flow/login")))
            ApiFailure("X 需要重新确认登录", expired = true)
        else ApiFailure("X 未打开 Grok，请检查当前账号的访问权限"))
    }
    override fun doUpdateVisitedHistory(view: WebView, url: String, reload: Boolean) {
        if (url != "about:blank") checkLocation(Uri.parse(url))
    }
    override fun onPageFinished(view: WebView, url: String) { loaded() }
    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) fail(ApiFailure("Grok 加载失败，请检查网络"))
    }
    @androidx.annotation.RequiresApi(26)
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        rendererGone = true
        fail(ApiFailure("网页进程已停止，请重试"))
        return true
    }
}
