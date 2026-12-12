package com.review.x

import android.annotation.SuppressLint
import android.net.Uri
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.webkit.*
import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal const val GROK_URL = "https://x.com/i/grok"
private const val PROFILE = "reviewx-grok"
private val browserLock = Mutex()

// Only report structural state. Never read chat text, form values or verification data.
private const val GROK_STATE = """
(() => {
    if (location.origin !== 'https://x.com' ||
        !(location.pathname === '/i/grok' || location.pathname.startsWith('/i/grok/'))) return 0;
    const visible = selector => Array.from(document.querySelectorAll(selector)).some(e => e.getClientRects().length);
    if (visible('textarea, [contenteditable="true"], [role="textbox"]')) return 1;
    if (visible('iframe, input, button, a[href], [role="button"], [contenteditable]')) return 0;
    const logos = Array.from(document.querySelectorAll('#react-root svg')).filter(e => e.getClientRects().length);
    if (logos.length !== 1) return 0;
    return document.readyState === 'complete' ? 2 : 3;
})();
"""

internal fun shouldRecoverGrok(state: String?, elapsedMs: Long, retried: Boolean) =
    state == "2" && elapsedMs >= 8_000 && !retried

// X renders its own theme and navigation after loading the mobile shell.
private const val GROK_NAVIGATION = """
(() => {
    if (window !== window.top || location.origin !== 'https://x.com' ||
        !(location.pathname === '/i/grok' || location.pathname.startsWith('/i/grok/'))) return;
    function install() {
        if (document.getElementById('reviewx-grok-nav')) return;
        const style = document.createElement('style');
        style.id = 'reviewx-grok-nav';
        style.textContent = `
            [data-testid="BottomBar"], [data-testid="BottomNav"] { display:none !important }
            :is(nav,[role="navigation"],[role="tablist"],footer):has(
                :is([data-testid="AppTabBar_Home_Link"],a[href="/home"])
            ),
            div:has(> a[href="/home"]):has(> a[href="/notifications"]),
            div:has(> div > a[href="/home"]):has(> div > a[href="/notifications"]) {
                display:none !important
            }
        `;
        document.head.appendChild(style);
    }
    if (document.head) install();
    else document.addEventListener('DOMContentLoaded', install, {once:true});
})();
"""

internal fun grokCookies(session: Session, dark: Boolean, black: Boolean): List<String> {
    val nightMode = if (!dark) 0 else if (black) 2 else 1
    val fields = Session.fields(session.cookie)
    return listOf("auth_token", "ct0", "twid").map { name ->
        val flags = if (name == "auth_token") "; HttpOnly" else ""
        "$name=${fields.getValue(name)}; Domain=x.com; Path=/; Secure; SameSite=Lax$flags"
    } + "night_mode=$nightMode; Domain=x.com; Path=/; Secure; SameSite=Lax"
}

internal fun isGrokPage(uri: Uri): Boolean =
    uri.scheme == "https" && uri.encodedAuthority == "x.com" &&
        (uri.path == "/i/grok" || uri.path.orEmpty().startsWith("/i/grok/"))

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GrokBrowser(model: ReaderViewModel, account: String, close: () -> Unit) {
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        var refresh by remember { mutableIntStateOf(0) }
        var failure by remember { mutableStateOf<ApiFailure?>(null) }
        val retry: () -> Unit = { failure = null; refresh++ }
        val background = LocalChrome.current.background
        val mode = LocalSettings.current.optInt("refresh_rate")
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window, background, mode) {
            window?.apply {
                applyReaderWindow(background)
                attributes = attributes.apply { preferredDisplayModeId = mode }
            }
        }
        // Resize the web viewport once per IME transition, not on every animation frame.
        val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.imeAnimationTarget)
        Surface(color = background) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = hapticClick(close)) { Glyph("close_rounded", "关闭 Grok") }
                    Text("x.com", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = hapticClick(retry)) { Glyph("refresh_rounded", "重新加载 Grok") }
                }
                val problem = failure
                if (problem != null) {
                    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(problem.message.orEmpty())
                        FlutterTextButton(onClick = {
                            if (problem.expired) {
                                close()
                                model.open(Feed("Login", title = "账号登录"))
                            } else retry()
                        }) { Text(if (problem.expired) "登录 X" else "重试") }
                    }
                } else key(LocalDarkTheme.current, LocalSettings.current.optBoolean("key_is_pure_black_dark")) {
                    GrokContent(model, account, refresh, retry) { failure = it }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GrokContent(model: ReaderViewModel, account: String, refresh: Int, retry: () -> Unit, fail: (ApiFailure) -> Unit) {
    val context = LocalContext.current
    val background = LocalChrome.current.background.toArgb()
    val currentRefresh by rememberUpdatedState(refresh)
    val dark = LocalDarkTheme.current
    val black = LocalSettings.current.optBoolean("key_is_pure_black_dark")
    val frame = remember {
        FrameLayout(context).apply {
            // Compose already accounts for system bars and the keyboard above.
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, _ -> WindowInsetsCompat.CONSUMED }
        }
    }
    var stage by remember { mutableStateOf(GrokStage.Loading) }
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { frame }, modifier = Modifier.fillMaxSize())
        if (stage == GrokStage.Loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (stage == GrokStage.Stalled) Surface(Modifier.align(Alignment.TopCenter)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Grok 加载较慢", Modifier.weight(1f))
                FlutterTextButton(onClick = retry) { Text("重新加载") }
            }
        }
    }
    LaunchedEffect(frame) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                throw ApiFailure("请更新 Android System WebView 后再打开 Grok")
            }
            val start = SystemClock.elapsedRealtime()
            val session = withTimeoutOrNull(15_000) {
                AppNetwork.awaitWebView(context.applicationContext)
                model.verifiedGrokSession(account)
            } ?: throw ApiFailure("确认 X 账号超时，请检查网络后重试")
            // Wait for cleanup on rapid reopen, including writes still in flight when the tab closed.
            browserLock.withLock {
                val profile = ProfileStore.getInstance().getOrCreateProfile(PROFILE)
                suspend fun clear() = suspendCoroutine<Unit> { done ->
                    WebStorageCompat.deleteBrowsingData(profile.webStorage) { done.resume(Unit) }
                }
                clear()
                try {
                    val manager = profile.cookieManager
                    for (cookie in grokCookies(session, dark, black)) {
                        ensureActive()
                        check(model.grokSession(account) === session)
                        check(suspendCoroutine<Boolean> { done ->
                            manager.setCookie(GROK_URL, cookie) { done.resume(it) }
                        })
                    }
                    ensureActive()
                    check(model.grokSession(account) === session)
                    val theme = if (dark) android.R.style.Theme_Material_NoActionBar
                                else android.R.style.Theme_Material_Light_NoActionBar
                    val web = WebView(ContextThemeWrapper(context, theme))
                    val client = GrokClient(fail)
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
                        DiagnosticLog.record("grok.prepare", duration = SystemClock.elapsedRealtime() - start)
                        // Refresh in this isolated WebView so downloaded scripts survive a stalled X boot.
                        snapshotFlow { currentRefresh }.collectLatest {
                            repeat(2) { attempt ->
                                check(model.grokSession(account) === session && !client.rendererGone)
                                check(Session.parse(manager.getCookie(GROK_URL).orEmpty()).userId == account)
                                stage = GrokStage.Loading
                                web.loadUrl(GROK_URL)
                                if (!client.awaitChat(web, attempt > 0) { stage = it }) return@collectLatest
                            }
                        }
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
            fail(error as? ApiFailure ?: ApiFailure("无法在当前账号打开 Grok，请检查系统 WebView 后重试"))
        }
    }
}

private enum class GrokStage { Loading, Ready, Stalled }

private class GrokClient(
    val fail: (ApiFailure) -> Unit,
) : WebViewClient() {
    var rendererGone = false
        private set

    // Only a completed, non-interactive X splash can request one retry.
    suspend fun awaitChat(web: WebView, retried: Boolean, update: (GrokStage) -> Unit): Boolean {
        val started = SystemClock.elapsedRealtime()
        var stalled = false
        while (true) {
            delay(if (stalled) 3000L else 750L)
            if (rendererGone) return false
            val state = withTimeoutOrNull(1500L) {
                suspendCancellableCoroutine<String?> { done ->
                    web.evaluateJavascript(GROK_STATE) { done.resume(it) }
                }
            }
            val elapsed = SystemClock.elapsedRealtime() - started
            if (rendererGone) return false
            if (state == "1") {
                update(GrokStage.Ready)
                web.evaluateJavascript(GROK_NAVIGATION, null)
                DiagnosticLog.record("grok.ready", duration = elapsed)
                return false
            }
            if (shouldRecoverGrok(state, elapsed, retried)) {
                DiagnosticLog.record("grok.splash.retry", duration = elapsed)
                return true
            }
            if (elapsed >= 15_000 && !stalled) {
                DiagnosticLog.record("grok.stalled", duration = elapsed)
                update(GrokStage.Stalled)
                stalled = true
            }
            if (elapsed >= 60_000) {
                if (state == "2" || state == "3" || state == null) fail(ApiFailure("X 启动页加载超时，请检查网络后重试"))
                else {
                    // Leave interactive pages intact if X changes its composer markup.
                    update(GrokStage.Ready)
                    web.evaluateJavascript(GROK_NAVIGATION, null)
                }
                return false
            }
        }
    }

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
    private fun recordFailure(request: WebResourceRequest, status: Int) {
        if (request.isForMainFrame) DiagnosticLog.record("grok.document.error", status)
        else if (request.url.host == "abs.twimg.com" && request.url.path?.endsWith(".js") == true) {
            DiagnosticLog.record("grok.script.error", status)
        }
    }
    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        recordFailure(request, response.statusCode)
    }
    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        recordFailure(request, error.errorCode)
        if (request.isForMainFrame) fail(ApiFailure("Grok 加载失败，请检查网络"))
    }
    @androidx.annotation.RequiresApi(26)
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        rendererGone = true
        fail(ApiFailure("网页进程已停止，请重试"))
        return true
    }
}
