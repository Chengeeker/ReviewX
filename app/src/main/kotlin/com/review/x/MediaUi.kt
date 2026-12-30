package com.review.x

import dev.chengeeker.glass.controlLens
import dev.chengeeker.glass.currentGlass
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.*
import androidx.core.view.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.*
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

internal class GalleryPageFeedback {
    private var lastTick = -40L

    fun shouldTick(previous: Int, next: Int, now: Long): Boolean {
        if (previous == next || now - lastTick < 40) return false
        lastTick = now
        return true
    }
}

internal fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper && current !is Activity) current = current.baseContext
    return current as? Activity
}

private suspend fun AwaitPointerEventScope.awaitGalleryRetap(
    down: PointerInputChange,
    target: Rect,
): Boolean = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
    var pointer: PointerInputChange
    do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        pointer = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
        if (pointer.isConsumed ||
            event.changes.any { it.id != down.id && it.pressed } ||
            (pointer.position - down.position).getDistance() > viewConfiguration.touchSlop
        ) return@withTimeoutOrNull false
        pointer.consume()
    } while (pointer.pressed)
    target.contains(pointer.position)
} == true

@OptIn(ExperimentalFoundationApi::class)
@Composable fun MediaGallery(request:GalleryRequest,model:ReaderViewModel,onClose:()->Unit) {
    val pager=rememberPagerState(initialPage=request.index,pageCount={request.media.size});val scope=rememberCoroutineScope();val context=LocalContext.current
    var videoControlsHeight by remember {mutableIntStateOf(0)}
    var videoFullscreen by remember { mutableStateOf(false) }
    var chrome by rememberSaveable {mutableStateOf(true)};var zoomed by remember {mutableStateOf(false)};var saving by remember {mutableStateOf(false)};var videoMessage by remember {mutableStateOf<Pair<Long,String>?>(null)};var info by remember {mutableStateOf(false)}
    val flight=remember {Animatable(if(request.media[request.index].video)1f else 0f)};var closing by remember {mutableStateOf(false)};var returning by remember {mutableStateOf(false)};var closeJob by remember {mutableStateOf<Job?>(null)}
    val pagePlanes = remember(request) { mutableMapOf<Int, () -> GalleryPlane?>() }
    var closingIndex by remember { mutableIntStateOf(request.index) }
    var closingPlane by remember { mutableStateOf<GalleryPlane?>(null) }
    var closingAnchor by remember { mutableStateOf<GalleryAnchor?>(null) }
    var overlayCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var pendingRetap by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val liquidGlass = LocalSettings.current.optBoolean("use_liquid_glass_effect")
    val hapticView = LocalView.current
    val pageFeedback = remember { GalleryPageFeedback() }
    fun tickPage(previous: Int, next: Int) {
        if (haptics !== SilentHapticFeedback && pageFeedback.shouldTick(previous, next, SystemClock.uptimeMillis())) {
            hapticView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }
    val backdrop = rememberBackdrop()
    fun anchor() = if (returning) closingAnchor else request.openingAnchor
    fun image() = if (!returning) request.sourceImage
    else if (request.media[closingIndex].video) null
    else closingPlane?.bitmap ?: request.sourceImage?.takeIf { closingIndex == request.index }
    fun sourceInOverlay(): GalleryAnchor? {
        val origin = overlayCoordinates?.takeIf { it.isAttached }?.positionInWindow() ?: return null
        return anchor()?.inOverlay(origin)
    }
    var hostAttached by remember { mutableStateOf(true) }
    var galleryVisible by remember { mutableStateOf(false) }
    var overlaySize by remember { mutableStateOf(Size.Zero) }
    fun hideSource() {
        val target = anchor()
        val measured = overlayCoordinates?.isAttached == true && overlaySize.width > 0f && overlaySize.height > 0f
        request.flight.retainedHeight = target?.retainedHeight ?: 0f
        request.flight.active = measured && request.flight.sourceScope != null && target != null && image() != null
    }
    fun finishOpening() {
        returning = false
        closingPlane = null
        closingAnchor = null
        request.flight.index = pager.currentPage
        galleryVisible = true
        scope.launch {
            withFrameNanos {}
            withFrameNanos {}
            if (!closing) {
                hostAttached = false
                request.flight.active = false
            }
        }
    }
    LaunchedEffect(overlaySize.width > 0f && overlaySize.height > 0f) {
        if (overlaySize.width > 0f && overlaySize.height > 0f && !closing && flight.value < 1f) {
            hideSource()
            flight.animateTo(1f, tween(330, easing = LinearEasing))
            finishOpening()
        } else if (flight.value >= 1f && !closing && !galleryVisible) {
            finishOpening()
        }
    }
    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start && !closing && flight.value < 1f) {
                flight.snapTo(1f)
                if (!closing) finishOpening()
            }
        }
    }
    fun close() {
        if (closing) return
        closing = true
        if (request.media[pager.currentPage].video) {
            request.flight.active = false
            onClose()
            return
        }
        if (!returning && flight.value >= .999f) {
            returning = true
            closingIndex = pager.currentPage
            closingAnchor = request.sourceAnchor?.invoke(closingIndex)
            val overlayOrigin = overlayCoordinates?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
            closingPlane = pagePlanes[closingIndex]?.invoke()?.let {
                it.copy(rect = it.rect.translate(-overlayOrigin), viewport = it.viewport.translate(-overlayOrigin))
            }
            pager.requestScrollToPage(closingIndex)
        }
        request.flight.index = if (returning) closingIndex else request.index
        val needsPrewarm = galleryVisible && request.sourceBackdrop?.coordinates?.isAttached == true
        if (request.sourceBackdrop?.coordinates?.isAttached == true) hostAttached = true
        hideSource()
        closeJob = scope.launch {
            if (needsPrewarm) {
                withFrameNanos {}
                withFrameNanos {}
            }
            galleryVisible = false
            val duration = (200 * flight.value).roundToInt().coerceAtLeast(1)
            flight.animateTo(0f, tween(duration, easing = LinearEasing))
            val needsHandoff = request.flight.active
            request.flight.active = false
            // Retain the dialog for any retap, but let the restored thumbnail own the endpoint.
            if (needsHandoff) withFrameNanos {}
            hostAttached = false
            // A pointer stream that started in this window cannot finish on the thumbnail below it.
            pendingRetap?.await()
            onClose()
        }
    }
    fun reopen() {
        if (!closing || closeJob?.isActive != true) return
        closeJob?.cancel()
        closing = false
        hideSource()
        haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
        scope.launch {
            val duration = (330 * (1f - flight.value)).roundToInt().coerceAtLeast(1)
            flight.animateTo(1f, tween(duration, easing = LinearEasing))
            finishOpening()
        }
    }
    var selectedMedia by remember {mutableStateOf<Media?>(null)}
    fun videoNotice(text:String){videoMessage=System.nanoTime() to text}
    LaunchedEffect(videoMessage){if(videoMessage!=null){delay(3000);videoMessage=null}}
    LaunchedEffect(pager.currentPage){if (!returning) request.flight.index=pager.currentPage;videoMessage=null}
    fun save(item:Media){if(saving)return;saving=true;scope.launch{try{NativeServices.save(context,item,NativeServices.folder(model.settings,item,request.author,model.state.value.user?.handle.orEmpty()));if(item.video)videoNotice("已保存到系统相册")else model.message("已保存到系统相册")}catch(e:CancellationException){throw e}catch(e:Exception){if(item.video)videoNotice("视频保存失败，请检查网络和相册权限后重试")else model.message("保存到相册失败，请检查网络和相册权限后重试")}finally{saving=false}}}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)selectedMedia?.let(::save)else if(selectedMedia?.video==true)videoNotice("未授予相册保存权限")else model.message("未授予相册保存权限")}
    fun download(item:Media){selectedMedia=item;if(Build.VERSION.SDK_INT<29 && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED)permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)else save(item)}
    val activityWindow = remember(context) { context.findActivity()?.window }
    val hostBackdrop = request.sourceBackdrop
    val radiusPx = with(LocalDensity.current) { request.sourceRadius.dp.toPx() }
    val overlaySource = sourceInOverlay()
    val flightBitmap = image()
    val drawFlight = overlaySource != null && flightBitmap != null && (flight.value < 1f || closing)
    val hostFlightActive = hostAttached && hostBackdrop?.coordinates?.isAttached == true && overlaySource != null && flightBitmap != null &&
        (!closing || flight.value > 0f || request.flight.active)
    DisposableEffect(activityWindow) {
        val controller = activityWindow?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val oldLightStatus = controller?.isAppearanceLightStatusBars
        val oldLightNav = controller?.isAppearanceLightNavigationBars
        val oldBehavior = controller?.systemBarsBehavior
        controller?.let {
            it.isAppearanceLightStatusBars = false
            it.isAppearanceLightNavigationBars = false
            it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        onDispose {
            activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.let {
                oldLightStatus?.let { v -> it.isAppearanceLightStatusBars = v }
                oldLightNav?.let { v -> it.isAppearanceLightNavigationBars = v }
                oldBehavior?.let { v -> it.systemBarsBehavior = v }
                it.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    LaunchedEffect(chrome, videoFullscreen, activityWindow) {
        activityWindow?.let {
            val control = WindowCompat.getInsetsController(it, it.decorView)
            control.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (chrome && !videoFullscreen) control.show(WindowInsetsCompat.Type.systemBars())
            else control.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    SideEffect {
        if (hostBackdrop != null) {
            hostBackdrop.galleryScrim = flight.value
            val overlayOrigin = overlayCoordinates?.takeIf { it.isAttached }?.positionInWindow()
            hostBackdrop.galleryFlight = if (
                hostFlightActive && overlaySource != null && flightBitmap != null &&
                overlayOrigin != null && overlaySize.width > 0f && overlaySize.height > 0f
            ) {
                val delta = overlayOrigin - hostBackdrop.origin
                {
                    drawRect(Color.Black.copy(alpha = flight.value))
                    drawGalleryFlightImage(
                        overlaySource, flightBitmap, flight.value, overlaySize,
                        radiusPx, request.sourceCovers, returning, closingPlane, offset = delta,
                    )
                }
            } else null
        }
    }
    DisposableEffect(hostBackdrop) {
        onDispose {
            hostBackdrop?.galleryFlight = null
            hostBackdrop?.galleryScrim = 0f
        }
    }
    BackHandler(onBack = ::close)
    CompositionLocalProvider(LocalBackdrop provides backdrop, LocalHapticFeedback provides haptics) {
        BoxWithConstraints(Modifier.fillMaxSize().pointerInput(request) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!closing) return@awaitEachGesture
                down.consume()
                val target = sourceInOverlay()?.visibleBounds ?: return@awaitEachGesture
                if (!target.contains(down.position)) return@awaitEachGesture
                val pending = CompletableDeferred<Unit>()
                pendingRetap = pending
                try {
                    if (awaitGalleryRetap(down, target)) reopen()
                } finally {
                    pendingRetap = null
                    pending.complete(Unit)
                }
            }
        }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
            }
        }.testTag("media-gallery").onGloballyPositioned {
            overlayCoordinates = it
            overlaySize = Size(it.size.width.toFloat(), it.size.height.toFloat())
        }.background(when {
            galleryVisible -> Color.Black
            hostFlightActive -> Color.Transparent
            else -> Color.Black.copy(alpha = flight.value)
        })) {
            var preparedPage by remember(request) { mutableIntStateOf(request.index) }
            LaunchedEffect(pager.settledPage, constraints.maxWidth, constraints.maxHeight) {
                val page = pager.settledPage
                val direction = if (page < preparedPage) -1 else 1
                preparedPage = page
                val next = request.media.getOrNull(page + direction) ?: return@LaunchedEffect
                if (next.video || !safeMediaUrl(next.url)) return@LaunchedEffect
                val imageRequest = coil.request.ImageRequest.Builder(context)
                    .data(next.viewerImage(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
                    .size(constraints.maxWidth, constraints.maxHeight)
                    .scale(coil.size.Scale.FIT)
                    .setHeader("User-Agent", ReaderRepository.USER_AGENT)
                    .setHeader("Referer", "https://x.com/")
                    .build()
                val loading = coil.Coil.imageLoader(context).enqueue(imageRequest)
                try { awaitCancellation() } finally { loading.dispose() }
            }
            val source = overlaySource
            val bitmap = flightBitmap
            val thumbs=rememberPagerState(initialPage=request.index,pageCount={request.media.size});val mainDrag by pager.interactionSource.collectIsDraggedAsState();val thumbDrag by thumbs.interactionSource.collectIsDraggedAsState();var driver by remember {mutableStateOf("main")};var settleJob by remember {mutableStateOf<Job?>(null)}
            val settlement = rememberGallerySettlement(pager, mainDrag || thumbDrag || thumbs.isScrollInProgress)
            val layoutVideo = request.media[settlement.committedPage.coerceIn(request.media.indices)].video
            val stripBottom=if(layoutVideo&&videoControlsHeight>0)with(LocalDensity.current){videoControlsHeight.toDp()}+8.dp else 32.dp
            val thumbnailFling=rememberGalleryThumbnailFling(thumbs)
            LaunchedEffect(mainDrag){if(mainDrag){driver="main";settleJob?.cancel()}};LaunchedEffect(thumbDrag){if(thumbDrag){driver="thumb";settleJob?.cancel()}}
            LaunchedEffect(pager,thumbs){snapshotFlow{Triple(pager.currentPage,pager.currentPageOffsetFraction,pager.isScrollInProgress)}.collect{(page,offset,_)->if(!closing && driver=="main" && !thumbDrag){val position=(page+offset).coerceIn(0f,(thumbs.pageCount-1).coerceAtLeast(0).toFloat());val nearest=position.roundToInt();thumbs.requestScrollToPage(nearest,position-nearest)}}}
            LaunchedEffect(thumbs,pager){snapshotFlow{Triple(thumbs.currentPage,thumbs.currentPageOffsetFraction,thumbDrag || thumbs.isScrollInProgress)}.collect{(page,offset,moving)->if(!closing && !returning && driver=="thumb" && !mainDrag){
                val previous = pager.currentPage
                pager.scrollToPage(page,offset)
                if (driver == "thumb" && !closing) {
                    tickPage(previous, pager.currentPage)
                }
                if(!moving){driver="settling";settleJob=scope.launch {try {coroutineScope {launch{pager.animateScrollToPage(page,animationSpec=tween(120,easing=CubicBezierEasing(.215f,.61f,.355f,1f)))};launch{thumbs.animateScrollToPage(page,animationSpec=tween(120,easing=CubicBezierEasing(.215f,.61f,.355f,1f)))}}}finally{if(driver=="settling"){driver="main"}}}}}}}
            HorizontalPager(pager,Modifier.fillMaxSize().graphicsLayer {alpha=if(galleryVisible||!drawFlight)(if(galleryVisible)1f else flight.value)else 0f}.recordBackdrop(backdrop),userScrollEnabled=!zoomed&&!closing,beyondViewportPageCount=0) {index->val item=request.media[index]
                if(item.video) {
                    if(index==settlement.readyPage && !closing && !returning && flight.value==1f) VideoPlayer(item,request,saving=saving,message=videoMessage?.second,onMessage=::videoNotice,active=true,showChrome=chrome,onChrome={chrome=it},onBack=::close,onControlsHeight={videoControlsHeight=it},onFullscreen={videoFullscreen=it},onSave={download(it)},onPrevious=if(index>0)({scope.launch{pager.animateScrollToPage(index-1)}})else null,onNext=if(index+1<request.media.size)({scope.launch{pager.animateScrollToPage(index+1)}})else null)
                    else NetworkImage(item.url,item.description,Modifier.fillMaxSize(),ContentScale.Fit)
                } else ZoomImage(item,active=index==pager.currentPage,onZoom={if(index==pager.currentPage)zoomed=it},onTap={position,width->
                    if (!closing && !pager.isScrollInProgress && index == pager.currentPage) {
                        if(position.x>=width/3&&position.x<width*2/3)chrome=!chrome else close()
                    }
                },pageIndex=index,pagePlanes=pagePlanes,preview=request.previewImage?.invoke(index) ?: request.sourceImage?.takeIf { index == request.index })
            }
            if (drawFlight && (!closing || flight.value > 0f || request.flight.active)) {
                val overlayOrigin = overlayCoordinates?.takeIf { it.isAttached }?.positionInWindow()
                val hostPaneRect = if (hostFlightActive && overlayOrigin != null) {
                    hostBackdrop?.coordinates?.takeIf { it.isAttached }?.boundsInWindow()?.translate(-overlayOrigin)
                } else null
                if (!hostFlightActive) {
                    GalleryFlight(
                        source, bitmap, flight.value, Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()),
                        request.sourceRadius, request.sourceCovers, returning, closingPlane,
                    )
                } else if (hostPaneRect != null && (hostPaneRect.left > 0.5f || hostPaneRect.top > 0.5f ||
                        hostPaneRect.right < overlaySize.width - 0.5f || hostPaneRect.bottom < overlaySize.height - 0.5f)
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val panePath = Path().apply { addRect(hostPaneRect) }
                        clipPath(panePath, ClipOp.Difference) {
                            drawGalleryFlightImage(
                                source, bitmap, flight.value, overlaySize,
                                radiusPx, request.sourceCovers, returning, closingPlane,
                            )
                        }
                    }
                }
            }
            if (!closing && flight.value == 1f) {
            AnimatedVisibility(visible=chrome&&!request.media[pager.currentPage].video,modifier=Modifier.align(Alignment.TopCenter),enter=if(liquidGlass)EnterTransition.None else slideInVertically(tween(180,easing=CubicBezierEasing(.215f,.61f,.355f,1f))){-it}+fadeIn(tween(160)),exit=if(liquidGlass)ExitTransition.None else slideOutVertically(tween(180,easing=CubicBezierEasing(.215f,.61f,.355f,1f))){-it}+fadeOut(tween(160))) {Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                GalleryButton("arrow_back_rounded","返回",::close)
                Text("${pager.currentPage+1} / ${request.media.size}",Modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha=.45f)).padding(horizontal=14.dp,vertical=6.dp),color=Color.White,fontSize=13.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
                Row{if(request.media[pager.currentPage].description.isNotBlank())GalleryButton("info_outline","图片说明",{info=true});if(saving)FlutterProgress(Modifier.padding(12.dp).size(20.dp),color=Color.White,strokeWidth=2.dp)else GalleryButton("download_rounded","保存到相册",{download(request.media[pager.currentPage])})}
            }
            }
            }
            if (chrome && !closing && !videoFullscreen && flight.value == 1f && request.media.size > 1) {
                GalleryFilmstrip(
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().fillMaxWidth().padding(bottom = stripBottom),
                    LocalDensity.current.galleryFilmstripSize(androidx.compose.ui.unit.IntSize(constraints.maxWidth, constraints.maxHeight)),
                ) { cell, _, padding, stripScale ->
                    HorizontalPager(
                        thumbs, Modifier.fillMaxSize(), pageSize = PageSize.Fixed(cell),
                        contentPadding = padding, beyondViewportPageCount = 2,
                        flingBehavior = thumbnailFling, overscrollEffect = null,
                    ) { index ->
                        Box(Modifier.fillMaxSize()
                            .padding(horizontal = 3.dp * stripScale, vertical = 2.dp * stripScale)
                            .border(2.dp * stripScale, if (index == pager.currentPage) Color.White else Color.Transparent, RoundedCornerShape(8.dp * stripScale))
                            .padding(2.dp * stripScale).clip(RoundedCornerShape(6.dp * stripScale))
                            .clickable {
                                val previous = pager.currentPage
                                if (index != previous && !closing) {
                                    tickPage(previous, index)
                                    driver = "main"
                                    settleJob?.cancel()
                                    scope.launch { pager.animateScrollToPage(index, animationSpec = tween(200)) }
                                }
                            }) {
                            NetworkImage(request.media[index].url, "第 ${index+1} 张图片", Modifier.fillMaxSize())
                            if (index != pager.currentPage) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = .5f)))
                        }
                    }
                }
            }
        }
        if(info)FlutterAlertDialog(onDismissRequest={info=false},title={Text("图片说明")},text={androidx.compose.foundation.text.selection.SelectionContainer{Text(request.media[pager.currentPage].description)}},confirmButton={FlutterTextButton(onClick={info=false}){Text("关闭")}})
    }
}
@Composable fun GalleryButton(icon:String,title:String,onClick:()->Unit) {
    val glass=LocalSettings.current.optBoolean("use_liquid_glass_effect")
    if (!glass) {
        PlainGalleryControl(title, true, hapticClick(onClick, HapticFeedbackType.KeyboardTap)) {
            when (icon) {
                "arrow_back_rounded" -> Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(22.dp), tint = Color.White)
                "download_rounded" -> Icon(painterResource(R.drawable.review_download_rounded), null, Modifier.size(22.dp), tint = Color.White)
                else -> Glyph(icon, null, size=22, color=Color.White)
            }
        }
        return
    }
    val interactions=remember {androidx.compose.foundation.interaction.MutableInteractionSource()};val pressed by interactions.collectIsPressedAsState()
    val stretch by animateFloatAsState(if(glass&&pressed)1.06f else 1f,spring(dampingRatio=.8f))
    var drag by remember {mutableStateOf(Offset.Zero)}
    val dragX by animateFloatAsState(drag.x,spring(dampingRatio=.8f,stiffness=500f));val dragY by animateFloatAsState(drag.y,spring(dampingRatio=.8f,stiffness=500f))
    Box(Modifier.size(48.dp).pointerInput(glass){if(glass)awaitEachGesture {val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Final);try {do {val event=awaitPointerEvent(PointerEventPass.Final);val point=event.changes.firstOrNull {it.id==down.id}?:break;drag=(point.position-down.position)*.8f}while(point.pressed)}finally{drag=Offset.Zero}}}.graphicsLayer {
        val x=dragX/density;val y=dragY/density
        val geometry=galleryButtonStretch(x,y)
        scaleX=stretch*geometry[0];scaleY=stretch*geometry[1];transformOrigin=TransformOrigin(geometry[2],geometry[3]);translationX=dragX*.15f;translationY=dragY*.15f
    },contentAlignment=Alignment.Center) {
        val custom = currentGlass()
        val backdrop = LocalBackdrop.current
        if (custom != null && backdrop != null) {
            val page = remember(backdrop) {
                NavigationBackdrop(backdrop.layer, {
                    val origin = backdrop.coordinates?.takeIf { it.isAttached }?.positionInRoot() ?: backdrop.origin
                    val inset = backdrop.captureInset.toFloat()
                    origin - Offset(inset, inset)
                }, Color.Black)
            }
            Box(Modifier.size(48.dp).controlLens(custom, page, Color(0x66000000)))
        } else GlassSurface(GlassStyle(Color(0x66000000),thickness=32f,refractiveIndex=1.24f,chromatic=.025f,radius=100f),Modifier.size(48.dp))

        IconButton(onClick=hapticClick(onClick, HapticFeedbackType.KeyboardTap),interactionSource=interactions,modifier=Modifier.fillMaxSize()){Glyph(icon,title,size=22,color=Color.White)}
    }
}
@Composable private fun ZoomImage(item:Media,active:Boolean,onZoom:(Boolean)->Unit,onTap:(Offset,Float)->Unit,pageIndex:Int,pagePlanes:MutableMap<Int,()->GalleryPlane?>,preview:ImageBitmap?) {
    val tap by rememberUpdatedState(onTap);val density=LocalDensity.current.density
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    var tapMoved by remember(item.url) { mutableStateOf(false) }
    var centroid by remember {mutableStateOf(Offset.Zero)}
    var zoomJob by remember {mutableStateOf<Job?>(null)};var inertiaJob by remember {mutableStateOf<Job?>(null)};var intrinsic by remember(item.url){mutableStateOf(androidx.compose.ui.unit.IntSize(item.width,item.height))}
    var scale by remember(item.url){mutableFloatStateOf(1f)};var offset by remember(item.url){mutableStateOf(Offset.Zero)};var viewport by remember{mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)};var coordinates by remember{mutableStateOf<LayoutCoordinates?>(null)};var flightImage by remember(item.url){mutableStateOf<Pair<ImageBitmap,Boolean>?>(preview?.let { it to false })};val scope=rememberCoroutineScope()
    fun clamp(value:Offset,zoom:Float):Offset {val ratio=if(intrinsic.width>0&&intrinsic.height>0)intrinsic.width.toFloat()/intrinsic.height else viewport.width.toFloat()/viewport.height.coerceAtLeast(1);val imageWidth=min(viewport.width.toFloat(),viewport.height*ratio);val imageHeight=min(viewport.height.toFloat(),viewport.width/ratio);return Offset(value.x.coerceIn(-((imageWidth*zoom-viewport.width)/2).coerceAtLeast(0f),((imageWidth*zoom-viewport.width)/2).coerceAtLeast(0f)),value.y.coerceIn(-((imageHeight*zoom-viewport.height)/2).coerceAtLeast(0f),((imageHeight*zoom-viewport.height)/2).coerceAtLeast(0f)))}
    val transform=rememberTransformableState {zoom,pan,_->zoomJob?.cancel();inertiaJob?.cancel();val next=(scale*zoom).coerceIn(1f,8f);val focus=centroid-Offset(viewport.width/2f,viewport.height/2f);offset=clamp(focus+(offset-focus)*(next/scale)+pan,next);scale=next}
    LaunchedEffect(scale){onZoom(scale>1.01f)}
    LaunchedEffect(active){if(!active){zoomJob?.cancel();inertiaJob?.cancel();scale=1f;offset=Offset.Zero}}
    DisposableEffect(pagePlanes, pageIndex, item.url) {
        pagePlanes[pageIndex] = capture@{
            val (bitmap, _) = flightImage ?: return@capture null
            val layout = coordinates?.takeIf { it.isAttached } ?: return@capture null
            val bounds=Rect(layout.positionInRoot(),Size(layout.size.width.toFloat(),layout.size.height.toFloat()))
            val fitted=galleryImagePlane(bounds,Size(bitmap.width.toFloat(),bitmap.height.toFloat()),false)
            val center=bounds.center
            val plane=Rect(center.x+(fitted.left-center.x)*scale+offset.x,center.y+(fitted.top-center.y)*scale+offset.y,center.x+(fitted.right-center.x)*scale+offset.x,center.y+(fitted.bottom-center.y)*scale+offset.y)
            GalleryPlane(bitmap, plane, bounds)
        }
        onDispose { pagePlanes.remove(pageIndex) }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned{viewport=it.size;coordinates=it}.transformable(transform,canPan={scale>1f}).pointerInput(item.url,active){
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            tapMoved = false
            inertiaJob?.cancel();centroid=down.position
            val tracker=VelocityTracker();tracker.addPosition(down.uptimeMillis,down.position)
            var multiple=false;var moved=false;var released=false
            do {
                val initial=awaitPointerEvent(PointerEventPass.Initial)
                val pointer = initial.changes.firstOrNull { it.id == down.id }
                if (pointer == null ||
                    (pointer.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                    initial.changes.any { it.id != down.id && it.pressed }
                ) tapMoved = true
                centroid=initial.calculateCentroid(useCurrent=false).takeIf{it.isSpecified}?:centroid
                val event=awaitPointerEvent(PointerEventPass.Final)
                if(event.changes.count{it.pressed}>1)multiple=true
                val point=event.changes.firstOrNull{it.id==down.id}?:break
                tracker.addPosition(point.uptimeMillis,point.position)
                moved=moved||(point.isConsumed&&point.position!=point.previousPosition)
                released=!point.pressed
            }while(!released)
            if(active&&scale>1f&&moved&&!multiple&&released) {
                val velocity=tracker.calculateVelocity()
                val delta=galleryInertia(Offset(velocity.x,velocity.y),density)
                if(delta!=Offset.Zero){val initial=offset;inertiaJob=scope.launch {
                    animate(0f,1.01f,initialVelocity=.4f,animationSpec=spring(dampingRatio=1f,stiffness=500f,visibilityThreshold=.01f)){progress,_->offset=clamp(initial+delta*progress.coerceIn(0f,1f),scale)}
                }}
            }
        }
    }.pointerInput(item.url){detectTapGestures(onTap={if (!tapMoved) tap(it,size.width.toFloat())},onDoubleTap={point->if (!tapMoved) {haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap);zoomJob?.cancel();inertiaJob?.cancel();val start=scale;val target=if(start<=1.05f){if(intrinsic.width>0&&intrinsic.height.toFloat()/intrinsic.width>2f)3.5f else 2.5f}else if(start<=3.6f)6f else 1f;val initial=offset;val end=if(target==1f)Offset.Zero else clamp((Offset(size.width/2f,size.height/2f)-point)*(target-1),target);onZoom(target>1.01f);zoomJob=scope.launch{animate(0f,1f,animationSpec=tween(260,easing=CubicBezierEasing(.215f,.61f,.355f,1f))){fraction,_->scale=start+(target-start)*fraction;offset=initial+(end-initial)*fraction}}}})}) {
        val imageModifier = Modifier.fillMaxSize().graphicsLayer { scaleX=scale;scaleY=scale;translationX=offset.x;translationY=offset.y }
        if (preview != null) Image(preview,item.description,imageModifier,contentScale=ContentScale.Fit)
        else NetworkImage(item.url,item.description,imageModifier,ContentScale.Fit,onImageReady={bitmap->if(flightImage?.second!=true)flightImage=bitmap to false},showProgress=true)
        NetworkImage(item.viewerImage(viewport.width.toFloat(),viewport.height.toFloat()),item.description,Modifier.fillMaxSize().graphicsLayer{scaleX=scale;scaleY=scale;translationX=offset.x;translationY=offset.y},ContentScale.Fit,transparentFallback=true,onDimensions={w,h->intrinsic=IntSize(w,h)},onImageReady={bitmap->flightImage=bitmap to true})
    }
}
private fun Modifier.onSizeChangedCompat(action:(androidx.compose.ui.unit.IntSize)->Unit)=this.then(Modifier.onSizeChanged(action))
fun videoHeight(url:String):Int {val match=Regex("/(\\d+)x(\\d+)/").find(url);return match?.let{min(it.groupValues[1].toInt(),it.groupValues[2].toInt())}?:0}
fun preferredVideo(media:Media,quality:String):VideoVariant? {
    val variants=media.variants.sortedByDescending {it.bitrate};if(quality=="high")return variants.firstOrNull();val cap=if(quality=="data_saver")480 else 720
    return variants.firstOrNull{videoHeight(it.url) in 1..cap} ?: if(quality=="data_saver")variants.lastOrNull()else variants.firstOrNull()
}
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun VideoPlayer(media:Media,request:GalleryRequest,saving:Boolean,message:String?,onMessage:(String)->Unit,active:Boolean,showChrome:Boolean,onChrome:(Boolean)->Unit,onBack:()->Unit,onControlsHeight:(Int)->Unit,onSave:(Media)->Unit,onPrevious:(()->Unit)?,onNext:(()->Unit)?,onFullscreen:(Boolean)->Unit={}) {
    val chromeVisible by rememberUpdatedState(showChrome);val chromeAction by rememberUpdatedState(onChrome)
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val context=LocalContext.current;val activity=remember(context){context.findActivity()};val window=(LocalView.current.parent as? DialogWindowProvider)?.window ?: activity?.window
    val doubleTapSlop=remember(context){android.view.ViewConfiguration.get(context).scaledDoubleTapSlop.toFloat()}
    val reading=LocalReading.current;val actions=LocalActions.current;val model=actions.model;val lifecycle=LocalLifecycleOwner.current.lifecycle
    val accountState by model.state.collectAsStateWithLifecycle()
    var selected by remember(media.url){mutableStateOf(preferredVideo(media,reading.str("videoQuality","balanced")))}
    var speed by rememberSaveable{mutableFloatStateOf(1f)};var gain by rememberSaveable{mutableFloatStateOf(1f)};var muted by rememberSaveable{mutableStateOf(reading.optBoolean("defaultMutedVideo"))}
    var position by remember{mutableLongStateOf(0L)};var duration by remember{mutableLongStateOf(0L)};var playing by remember{mutableStateOf(false)};var buffering by remember{mutableStateOf(true)};var failure by remember{mutableStateOf(false)}
    var delete by remember {mutableStateOf(false)};var buffered by remember {mutableLongStateOf(0L)}
    var landscape by rememberSaveable{mutableStateOf(false)};var menu by remember{mutableStateOf<String?>(null)};var hud by remember{mutableStateOf<String?>(null)};var seekDraft by remember{mutableStateOf<Float?>(null)}
    // The visible status-bar inset becomes zero in immersive mode.
    val videoTopInset=if(landscape) 0.dp else WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()+48.dp
    var gestureActive by remember {mutableStateOf(false)}
    var foreground by remember{mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))};var autoPlay by remember{mutableStateOf(true)};var held by remember{mutableStateOf(false)}
    var boostLocked by remember { mutableStateOf(false) }; val latestBoostLocked by rememberUpdatedState(boostLocked)
    var lockOnRelease by remember { mutableStateOf(false) }; var unlockOnRelease by remember { mutableStateOf(false) }; var speedCue by remember { mutableStateOf("") }; var lockCue by remember { mutableStateOf("") }
    val scope=rememberCoroutineScope();val initialBrightness=remember(window){window?.attributes?.screenBrightness?:-1f};var brightness by remember{mutableFloatStateOf(if(initialBrightness<0).5f else initialBrightness)}
    val player=remember(media.url){ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(AppNetwork.http).setUserAgent(ReaderRepository.USER_AGENT).setDefaultRequestProperties(mapOf("Referer" to "https://x.com/")))).build().apply{setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);setHandleAudioBecomingNoisy(true)}}
    DisposableEffect(player,lifecycle){val listener=object:Player.Listener{override fun onIsPlayingChanged(value:Boolean){playing=value};override fun onPlaybackStateChanged(state:Int){buffering=state==Player.STATE_BUFFERING};override fun onPlayerError(error:PlaybackException){failure=true;buffering=false;DiagnosticLog.record("video.failure",error=error)}};player.addListener(listener)
        val observer=LifecycleEventObserver{_,event->foreground=event==Lifecycle.Event.ON_RESUME || lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED);if(!foreground){autoPlay=false;player.pause();window?.attributes=window?.attributes?.apply{screenBrightness=initialBrightness}}};lifecycle.addObserver(observer)
        onDispose{onFullscreen(false);lifecycle.removeObserver(observer);player.removeListener(listener);player.pause();window?.attributes=window?.attributes?.apply{screenBrightness=initialBrightness};window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);activity?.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            // Let the dialog detach and a frame render before the synchronous codec release.
            val handler=android.os.Handler(android.os.Looper.getMainLooper());var released=false
            val release=Runnable {if(!released){released=true;player.release()}}
            handler.postDelayed(release,100)
            android.view.Choreographer.getInstance().postFrameCallback {android.view.Choreographer.getInstance().postFrameCallback {handler.removeCallbacks(release);release.run()}}
        }
    }
    LaunchedEffect(selected){val seek=player.currentPosition;val shouldPlay=player.isPlaying||autoPlay;selected?.let{player.setMediaItem(MediaItem.fromUri(it.url));player.prepare();player.seekTo(seek);failure=false;player.playWhenReady=shouldPlay&&active&&foreground}}
    LaunchedEffect(active,foreground){if(!active||!foreground){player.pause();window?.attributes=window?.attributes?.apply{screenBrightness=initialBrightness}}else if(autoPlay)player.play()}
    LaunchedEffect(speed,held,boostLocked){player.setPlaybackSpeed(if(held||boostLocked)2f else speed)};LaunchedEffect(muted,gain){player.volume=if(muted)0f else gain}
    LaunchedEffect(speedCue){if(speedCue.isNotEmpty()){delay(900);speedCue=""}}
    LaunchedEffect(lockCue){if(lockCue.isNotEmpty()){delay(900);lockCue=""}}
    LaunchedEffect(player){while(isActive){position=player.currentPosition.coerceAtLeast(0);duration=player.duration.coerceAtLeast(0);buffered=player.bufferedPosition.coerceAtLeast(0);delay(250)}}
    LaunchedEffect(playing){if(playing)window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}
    LaunchedEffect(showChrome,playing,menu,held,gestureActive,active,foreground){if(showChrome&&playing&&menu==null&&!held&&!gestureActive&&active&&foreground){delay(4000);onChrome(false)}}

    LaunchedEffect(landscape) { onFullscreen(landscape) }
    BackHandler(landscape){landscape=false;activity?.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;onChrome(true)}
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if(duration==0L&&active&&media.url.isNotBlank())NetworkImage(media.url,media.description,Modifier.fillMaxSize().padding(vertical=videoTopInset),ContentScale.Fit)
        AndroidView(factory={PlayerView(it).apply{this.player=player;useController=false;setShutterBackgroundColor(android.graphics.Color.TRANSPARENT);setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);keepScreenOn=false}},modifier=Modifier.fillMaxSize().padding(vertical=videoTopInset).testTag("video-surface"))
        var dragAxis by remember{mutableStateOf("")};var origin by remember{mutableStateOf(Offset.Zero)};var drag by remember{mutableStateOf(Offset.Zero)};var startPosition by remember{mutableLongStateOf(0)};var startBrightness by remember{mutableFloatStateOf(.5f)};var startGain by remember{mutableFloatStateOf(1f)}
        Box(Modifier.fillMaxSize().padding(top=videoTopInset).testTag("video-gesture").pointerInput(active,foreground){
            var lastTapTime:Long?=null;var lastTapPosition=Offset.Zero;var chromeBeforeTap=false
            awaitEachGesture {
                val down=awaitFirstDown()
                var finished=false
                val up=withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis){waitForUpOrCancellation().also{finished=true}}
                if(!finished){
                    lastTapTime=null
                    if(active&&foreground&&player.isPlaying){
                        held=true;lockOnRelease=false;unlockOnRelease=false;lockCue="";speedCue=if(latestBoostLocked)"2.0X 倍速已锁定"else"2.0X 快进中";haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        try {
                            while(true){
                                val event=awaitPointerEvent(PointerEventPass.Initial)
                                val change=event.changes.firstOrNull{it.id==down.id}?:break
                                if(!change.pressed)break
                                val distance=change.position.y-down.position.y
                                lockOnRelease=!latestBoostLocked&&distance>=48.dp.toPx()
                                unlockOnRelease=latestBoostLocked&&distance<=-48.dp.toPx()
                                lockCue=when{lockOnRelease->"松开锁定倍速";unlockOnRelease->"松开恢复原速";else->""}
                                change.consume()
                            }
                        } finally {
                            if(lockOnRelease)boostLocked=true
                            if(unlockOnRelease)boostLocked=false
                            held=false
                            speedCue="";lockCue=when{lockOnRelease->"2.0X 倍速已锁定";unlockOnRelease->"已恢复原速";else->""}
                        }
                    } else waitForUpOrCancellation()
                }else if(up==null){lastTapTime=null;held=false}
                else {
                    haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    val doubleTap=lastTapTime?.let{up.uptimeMillis-it in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis && (up.position-lastTapPosition).getDistance()<=doubleTapSlop}==true
                    if(doubleTap){
                        lastTapTime=null;chromeAction(chromeBeforeTap)
                        val point=up.position
                        if(active&&foreground&&player.duration>0){if(point.x in size.width*.35f..size.width*.65f){if(player.isPlaying){player.pause();autoPlay=false;chromeAction(true)}else{player.play();autoPlay=true}}else{val delta=if(point.x<size.width*.35f)-10000 else 10000;player.seekTo((player.currentPosition+delta).coerceIn(0,player.duration));hud=if(delta>0)"+10s"else "-10s"}}
                    }else{lastTapTime=up.uptimeMillis;lastTapPosition=up.position;chromeBeforeTap=chromeVisible;chromeAction(!chromeVisible)}
                }
            }
        }.pointerInput(active,foreground){detectDragGestures(
            onDragStart={point->origin=point;drag=Offset.Zero;dragAxis="";gestureActive=true;startBrightness=brightness;startGain=gain;startPosition=player.currentPosition},
            onDragEnd={gestureActive=false;dragAxis="";if(seekDraft!=null){player.seekTo(seekDraft!!.toLong());position=seekDraft!!.toLong();seekDraft=null}},
            onDragCancel={gestureActive=false;dragAxis="";seekDraft=null;hud=null}) {change,delta->if(active&&foreground){
                drag+=delta
                if(held){
                    val threshold=48.dp.toPx();lockOnRelease=!latestBoostLocked&&drag.y>=threshold;unlockOnRelease=latestBoostLocked&&drag.y<=-threshold
                    lockCue=when{lockOnRelease->"松开锁定倍速";unlockOnRelease->"松开恢复原速";else->""}
                    change.consume();return@detectDragGestures
                }
                if(dragAxis.isBlank()&&maxOf(abs(drag.x),abs(drag.y))>14.dp.toPx())dragAxis=if(abs(drag.x)>abs(drag.y))"seek"else if(origin.x<size.width/2)"brightness"else "volume"
                if(dragAxis.isNotBlank())change.consume()
                if(dragAxis=="seek"&&duration>0){val target=(startPosition+drag.x/size.width*60000).toLong().coerceIn(0,duration);seekDraft=target.toFloat();hud="定位 ${target/1000}s"}
                if(dragAxis=="brightness"){brightness=(startBrightness-drag.y/(size.height*.65f)).coerceIn(.01f,1f);window?.attributes=window?.attributes?.apply{screenBrightness=brightness};hud="brightness"}
                if(dragAxis=="volume"){gain=(startGain-drag.y/(size.height*.65f)).coerceIn(0f,1f);muted=gain<=0;hud="volume"}
            }}
        })
        LaunchedEffect(hud,gestureActive){if(hud!=null&&!gestureActive){delay(600);hud=null}}
        if(buffering)FlutterProgress(Modifier.align(Alignment.Center),color=Color.White)
        if(failure)Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally){Text("视频加载失败，请重试",color=Color.White);Button(onClick={failure=false;player.prepare();player.playWhenReady=active&&foreground}){Text("重试")}}
        hud?.let {value-> VideoHintOverlay(player,true,inset=videoTopInset) {
            Row(Modifier.shadow(12.dp,RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha=.87f),RoundedCornerShape(10.dp)).padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                if(value=="brightness"||value=="volume") {
                    val level=if(value=="brightness")brightness else gain;val color=if(value=="brightness")Color(0xFFFFD740)else Color(0xFF18FFFF)
                    Glyph(if(value=="brightness")if(level>.5f)"brightness_7_rounded"else "brightness_4_rounded"else if(level==0f)"volume_off_rounded"else if(level>.5f)"volume_up_rounded"else "volume_down_rounded",size=26,color=color)
                    Spacer(Modifier.width(12.dp));LinearProgressIndicator(progress={level},modifier=Modifier.width(100.dp).height(6.dp).clip(RoundedCornerShape(4.dp)),color=color,trackColor=Color.White.copy(alpha=.24f),gapSize=0.dp,drawStopIndicator={});Spacer(Modifier.width(12.dp));Text("${(level*100).toInt()}%",color=Color.White,fontSize=13.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
                }else {Glyph(if(value.startsWith("+"))"forward_10_rounded"else "replay_10_rounded",size=28,color=Color.White);Spacer(Modifier.width(8.dp));Text(value,color=Color.White,fontSize=16.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)}
            }
        } }
        message?.let {Text(it,Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(top=64.dp,start=16.dp,end=16.dp).background(Color.Black.copy(alpha=.87f),RoundedCornerShape(16.dp)).padding(12.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=Color.White)}
        VideoHintOverlay(player, speedCue.isNotEmpty() || lockCue.isNotEmpty(), inset = videoTopInset, contentKey = lockCue.ifEmpty { speedCue }) { Row(Modifier.background(Color.Black.copy(alpha=.87f),RoundedCornerShape(10.dp)).padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){Glyph("fast_forward_rounded",size=20,color=Color.White);Spacer(Modifier.width(8.dp));Text(lockCue.ifEmpty{speedCue.ifEmpty{"2.0X 倍速快进中"}},color=Color.White,fontSize=14.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)} }
        if(showChrome){
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().testTag("video-header").background(if(landscape) Brush.verticalGradient(listOf(Color.Black.copy(alpha=.87f),Color.Transparent)) else Brush.verticalGradient(listOf(Color.Black,Color.Black))).then(if(landscape) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal=24.dp) else Modifier.statusBarsPadding()),verticalAlignment=Alignment.CenterVertically) {
                VideoButton("arrow_back","返回",{if(landscape){landscape=false;activity?.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}else onBack()})
                Text(request.post?.author?.name?:request.author,Modifier.weight(1f),maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=Color.White)
                Text("${request.media.indexOf(media)+1}/${request.media.size}",color=Color.White.copy(alpha=.7f))
                onPrevious?.let {VideoButton("chevron_left","上一个媒体",it)};onNext?.let {VideoButton("chevron_right","下一个媒体",it)}
                if(saving)Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){FlutterProgress(Modifier.size(20.dp),strokeWidth=2.dp)}else VideoButton("download","保存视频",{selected?.let {onSave(media.copy(variants=listOf(it)))}})
                VideoButton("share","分享视频",{player.pause();runCatching {NativeServices.share(context,request.post?.url?:selected?.url.orEmpty(),"分享视频")}.onFailure {NativeServices.copy(context,request.post?.url?:selected?.url.orEmpty());onMessage("链接已复制")}})
            }
            val screenHeight=LocalConfiguration.current.screenHeightDp.dp
            Column(Modifier.align(Alignment.BottomCenter).onSizeChanged {onControlsHeight(it.height)}.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.87f),Color.Black))).then(if(landscape) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(start=28.dp,end=28.dp,top=12.dp,bottom=12.dp) else Modifier.navigationBarsPadding().padding(start=12.dp,end=12.dp,top=12.dp,bottom=8.dp)).heightIn(max=screenHeight*.55f).verticalScroll(rememberScrollState())) {
                request.post?.let {raw->val post=model.effective(raw)
                    Row(if(landscape) Modifier.wrapContentWidth().align(Alignment.End) else Modifier.fillMaxWidth()) {
                        VideoAction("评论","chat_bubble_outline",compact(post.replies),false,Color.White,landscape){player.pause();menu="comments"}
                        VideoAction(if(post.reposted)"取消转发"else "转发","repeat",compact(post.reposts),model.blocked(post.id),if(post.reposted)Color(0xFF69F0AE)else Color.White,landscape){model.mutate(post,"repost")}
                        VideoAction(if(post.liked)"取消喜欢"else "喜欢",if(post.liked)"favorite"else "favorite_border",compact(post.likes),model.blocked(post.id),if(post.liked)Color(0xFFFF4081)else Color.White,landscape){model.mutate(post,"like")}
                        VideoAction(if(post.bookmarked)"移除书签"else "加入书签",if(post.bookmarked)"bookmark"else "bookmark_outline",null,model.blocked(post.id),if(post.bookmarked)Color(0xFF40C4FF)else Color.White,landscape){model.mutate(post,"bookmark")}
                    }
                    if(accountState.accountId==post.author.id)FlutterTextButton(onClick={delete=true},enabled=!model.blocked(post.id),modifier=Modifier.align(Alignment.CenterHorizontally)){Glyph("delete_outline",color=Color(0xFFFF5252));Spacer(Modifier.width(8.dp));Text("删除帖子",color=Color(0xFFFF5252))}
                    if(post.id in accountState.uncertain)Text("操作结果待核对，请在帖子详情刷新",color=Color(0xFFFFD740),fontSize=12.sp)
                }
                Box(Modifier.fillMaxWidth().padding(vertical=10.dp).height(5.dp).background(Color.White.copy(alpha=.12f)).pointerInput(duration) {detectTapGestures {if(duration>0)player.seekTo((it.x/size.width*duration).toLong().coerceIn(0,duration))}}.pointerInput(duration) {detectDragGestures {change,_->if(duration>0){change.consume();player.seekTo((change.position.x/size.width*duration).toLong().coerceIn(0,duration))}}}) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(if(duration>0)(buffered.toFloat()/duration).coerceIn(0f,1f)else 0f).background(Color.White.copy(alpha=.38f)))
                    Box(Modifier.fillMaxHeight().fillMaxWidth(if(duration>0)((seekDraft?:position.toFloat())/duration).coerceIn(0f,1f)else 0f).background(Color.White))
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val compact=maxWidth<336.dp
                    val labelWidth=if(compact)44.dp else 56.dp
                    val timeWidth=if(compact)(maxWidth-144.dp-labelWidth*2).coerceAtLeast(40.dp)else 80.dp
                    Row(Modifier.fillMaxWidth().testTag("video-transport-row"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=if(landscape) Arrangement.Start else Arrangement.SpaceBetween) {
                        VideoButton(if(playing)"pause"else "play_arrow",if(playing)"暂停"else "播放",{if(player.isPlaying){player.pause();autoPlay=false}else{if(player.playbackState==Player.STATE_ENDED)player.seekTo(0);player.play();autoPlay=true}},enabled=duration>0)
                        VideoButton(if(muted)"volume_off_rounded"else "volume_up_rounded",if(muted)"取消静音"else "静音",{muted=!muted;if(!muted&&gain==0f)gain=1f},enabled=duration>0)
                        Box(Modifier.width(timeWidth).height(48.dp),contentAlignment=Alignment.Center){Text(if(duration>0)"${videoTime(position)} / ${videoTime(duration)}"else "--:-- / --:--",fontSize=if(compact)10.sp else 12.sp,maxLines=1,softWrap=false,color=Color.White.copy(alpha=.7f))}
                        if(landscape) Spacer(Modifier.weight(1f))
                        FlutterTextButton(onClick={menu="speed"},modifier=Modifier.width(labelWidth).height(48.dp),contentPadding=PaddingValues(horizontal=0.dp)){Text("${speed}X",maxLines=1,softWrap=false,color=Color.White)}
                        FlutterTextButton(onClick={menu="quality"},enabled=media.variants.size>1,modifier=Modifier.width(labelWidth).height(48.dp),contentPadding=PaddingValues(horizontal=0.dp)){Text(selected?.let{val h=videoHeight(it.url);if(h>0)"${h}p"else "高清"}?:"高清",maxLines=1,softWrap=false,color=Color.White.copy(alpha=.7f))}
                        VideoButton(if(landscape)"fullscreen_exit"else "fullscreen",if(landscape)"竖屏"else "横屏",{landscape=!landscape;activity?.requestedOrientation=if(landscape)ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;onChrome(true)})
                    }
                }
            }
        }

    }
    if(delete)FlutterAlertDialog(onDismissRequest={delete=false},title={Text("删除帖子？")},text={Text("删除后无法恢复。")},confirmButton={FlutterTextButton(onClick={delete=false;request.post?.let {model.mutate(it,"delete")};onBack()}){Text("删除",color=Color.Red)}},dismissButton={FlutterTextButton(onClick={delete=false}){Text("取消")}})
    if (menu == "comments") {
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        PostMenuSheet({ menu = null }, timelineMenuGlass(shape), shape) {
            Column(Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * .8f)
                .verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                SettingRow("查看评论",icon="forum_outlined",onClick={menu=null;onBack();request.post?.let { model.openPost(it) }},trailing={})
                SettingRow("发表评论",icon="edit_outlined",onClick={menu=null;onBack();request.post?.let{actions.compose(ComposeRequest(reply=it))}},trailing={})
            }
        }
    } else if(menu!=null)FlutterBottomSheet(onDismissRequest={menu=null},shape=RoundedCornerShape(topStart=16.dp,topEnd=16.dp),containerColor=Color(0xFF212121),contentColor=Color.White){Column(Modifier.heightIn(max=LocalConfiguration.current.screenHeightDp.dp*.8f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(vertical=16.dp)) {when(menu){
        "speed"->{Text("播放倍速",Modifier.padding(horizontal=20.dp,vertical=8.dp),color=Color.White.copy(alpha=.7f),fontSize=13.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold);listOf(3f,2f,1.5f,1.25f,1f,.75f,.5f).forEach{value->VideoMenuRow("${value}X",speed==value){speed=value;menu=null;onMessage("已切换至 ${value}X 倍速")}}}
        "quality"->{Text("清晰度选择",Modifier.padding(horizontal=20.dp,vertical=8.dp),color=Color.White.copy(alpha=.7f),fontSize=13.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold);media.variants.forEach{variant->VideoMenuRow(videoHeight(variant.url).let{if(it>0)"${it}p"else "${variant.bitrate/1000} kbps"},selected==variant){menu=null;if(selected!=variant){selected=variant;onMessage("已切换至 ${videoHeight(variant.url).let{if(it>0)"${it}p"else "${variant.bitrate/1000} kbps"}}")}}}}
    }}}

}
fun videoTime(ms:Long):String {val seconds=(ms/1000).coerceAtLeast(0);return if(seconds>=3600)"%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)else "%02d:%02d".format(seconds/60,seconds%60)}

@Composable private fun VideoButton(icon:String,label:String,onClick:()->Unit,enabled:Boolean=true) {IconButton(onClick=hapticClick(onClick),enabled=enabled,modifier=Modifier.size(48.dp)){Glyph(icon,label,color=if(enabled)Color.White else Color.White.copy(alpha=.38f))}}
@Composable private fun RowScope.VideoAction(label:String,icon:String,count:String?,disabled:Boolean,color:Color,landscape:Boolean,onClick:()->Unit) {
    FlutterTextButton(onClick=onClick,enabled=!disabled,modifier=(if(landscape) Modifier.widthIn(min=64.dp).padding(horizontal=4.dp) else Modifier.weight(1f)).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=4.dp)) {Glyph(icon,label,size=23,color=if(disabled)Color.White.copy(alpha=.38f)else color);if(count!=null){Spacer(Modifier.width(5.dp));Text(count,color=if(disabled)Color.White.copy(alpha=.38f)else color,maxLines=1)}}
}

internal fun galleryButtonStretch(x:Float,y:Float):FloatArray {
    fun pivot(value:Float):Float {val t=(abs(value)/20f).coerceIn(0f,1f);return .5f-kotlin.math.sign(value)*t*t*(3-2*t)*.5f}
    val rx=abs(x)/48f;val ry=abs(y)/48f
    return floatArrayOf((1+(rx*.8f).coerceAtMost(.3f))*(1-(ry*.3f).coerceAtMost(.15f)),(1+(ry*.8f).coerceAtMost(.3f))*(1-(rx*.3f).coerceAtMost(.15f)),pivot(x),pivot(y))
}

@Composable internal fun VideoMenuRow(title:String,selected:Boolean,onClick:()->Unit) {
    val color=if(selected)MaterialTheme.colorScheme.primary else Color.White
    SettingRow(title,onClick=onClick,trailing={if(selected)Glyph("check_rounded",size=20,color=color)},titleStyle=flutterTileTitle().copy(color=color,fontWeight=if(selected)androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal),minHeight=54.dp)
}
