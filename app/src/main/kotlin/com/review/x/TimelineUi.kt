package com.review.x

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import android.graphics.drawable.BitmapDrawable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

val Post.url:String get()="https://x.com/${author.handle}/status/$id"
@Composable fun NetworkImage(url:String,description:String?,modifier:Modifier=Modifier,scale:ContentScale=ContentScale.Crop,transparentFallback:Boolean=false,onDimensions:((Int,Int)->Unit)?=null,onImageReady:((ImageBitmap)->Unit)?=null,showProgress:Boolean=false,fallbackUrl:String?=null) {
    val context = LocalContext.current
    var retry by remember(url, fallbackUrl) { mutableIntStateOf(0) }
    key(url, fallbackUrl, retry) {
        var requestUrl by remember { mutableStateOf(url) }
        val currentUrl = requestUrl
        val request = remember(context, currentUrl) {
            ImageRequest.Builder(context)
                .data(currentUrl.takeIf(::safeMediaUrl))
                .setHeader("User-Agent", ReaderRepository.USER_AGENT)
                .setHeader("Referer", "https://x.com/")
                .crossfade(false)
                .build()
        }
        var loading by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        Box(modifier, contentAlignment = Alignment.Center, propagateMinConstraints = true) {
            AsyncImage(
                model = request,
                contentDescription = description,
                contentScale = scale,
                onLoading = { loading = showProgress && !transparentFallback },
                onSuccess = {
                    loading = false
                    failed = false
                    val drawable = it.result.drawable
                    onDimensions?.invoke(drawable.intrinsicWidth, drawable.intrinsicHeight)
                    if (onImageReady != null && drawable is BitmapDrawable) {
                        onImageReady(drawable.bitmap.asImageBitmap())
                    }
                },
                onError = {
                    loading = false
                    if (fallbackUrl != null && currentUrl != fallbackUrl) {
                        requestUrl = fallbackUrl
                    } else {
                        failed = !transparentFallback
                    }
                },
            )
            if (loading || failed) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (loading) FlutterProgress(strokeWidth = 2.dp)
                    else Text("Failed to load image", Modifier.hapticClickable { retry++ })
                }
            }
        }
    }
}
@Composable fun Avatar(user:User?,size:Int=40,onImageReady:((ImageBitmap)->Unit)?=null,onClick:(()->Unit)?=null) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).then(if(onClick!=null)Modifier.hapticClickable(onClick=onClick) else Modifier),contentAlignment=Alignment.Center) {
        if(user!=null && safeMediaUrl(user.avatar)) NetworkImage(user.avatar,user.name,Modifier.fillMaxSize(),onImageReady=onImageReady) else Glyph("person",size=if(size==80)40 else 24)
    }
}
@Composable internal fun TimelinePullRefresh(
    refreshing: Boolean,
    enabled: Boolean,
    onRefresh: () -> Unit,
    failed: Boolean = false,
    active: Boolean = true,
    content: @Composable (Modifier) -> Unit,
) {
    HomeTimelineRefresh(refreshing, failed, active, enabled, onRefresh, content)
}

@Composable fun TimelineScreen(model:ReaderViewModel,state:ReaderState,list:LazyListState,bottom:Int,active:Boolean=true) {
    val screen=state.screen;val actions=LocalActions.current
    val userList=screen.feed.kind in listOf("Followers","Following") || screen.feed.kind=="SearchTimeline"&&screen.feed.option=="People"
    val detail = screen.feed.kind == "TweetDetail"
    val homeFeed = screen.feed.kind == "HomeTimeline" || screen.feed.kind == "HomeLatestTimeline" || screen.feed.kind == "SpecialFollowing"
    val homeLayout = homeFeed &&
        LocalReading.current.optBoolean(HOME_POST_CONTENT_COLUMN, true)
    if(detail&&screen.selectedPost==null){DetailLoading(screen.error){model.load()};return}
    val known=remember(detail,screen.posts,screen.selectedPost){
        if (detail) screen.posts.associateBy {it.id}+listOfNotNull(screen.selectedPost).associateBy {it.id}
        else emptyMap()
    }
    LaunchedEffect(list,screen.key,screen.cursor,screen.restoredSnapshot,screen.busy,screen.error,active) {
        if(!active)return@LaunchedEffect
        snapshotFlow {
            (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to
                (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0)
        }.collect { (index, hasScrolled) ->
            if(screen.shouldPrefetch(index,list.layoutInfo.totalItemsCount,hasScrolled))model.loadTimeline(screen.key, more=true)
        }
    }
    val refreshing = screen.busy && screen.pullRefreshing
    val privateLikes = screen.feed.kind == "Likes" && screen.profile != null && screen.profile.id != state.accountId
    val refreshEnabled = active && screen.feed.kind in ReaderViewModel.apiFeeds && !privateLikes && (!screen.busy || refreshing)
    val onRefresh = { model.loadTimeline(screen.key, fromPull = true) }
    key(screen.key) {
    val content: @Composable (Modifier) -> Unit = { motion ->
        LazyColumn(state=list,contentPadding=PaddingValues(top=LocalHeaderInset.current,bottom=bottom.dp),modifier=Modifier.fillMaxSize().then(motion).smoothFeedTail(list)) {
            if (!refreshing && (screen.busy || screen.error != null || screen.auxiliaryError != null))
                item(key="request-status"){RequestStatus(screen.busy,screen.error?:screen.auxiliaryError){model.loadTimeline(screen.key)}}
            if(screen.feed.kind=="NotificationsTimeline")item{if(screen.readUncertain)FlutterListItem(headlineContent={},supportingContent={Text("已读结果待核对，请在 X 查看")})else Spacer(Modifier.height(4.dp))}
            screen.profile?.let { user -> item(key="profile") { ProfileHeader(user,state,model) };item(key="tabs") { ProfileTabs(screen,model) } }
            if(screen.feed.kind=="Likes" && screen.profile!=null && screen.profile.id!=state.accountId) {item {Text("X 不公开其他用户的喜欢列表，仅可查看自己的喜欢",Modifier.fillMaxWidth().padding(24.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center)};return@LazyColumn}
            if(screen.feed.kind=="Explore") {
                items(screen.trends,key={"trend:${it.name}"},contentType={"trend"}) { trend -> Column(Modifier.fillMaxWidth().hapticClickable {model.search(trend.name)}.padding(horizontal=16.dp,vertical=14.dp)) {
                    Text(trend.description.ifBlank{"趋势"},fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant);Spacer(Modifier.height(4.dp))
                    Text(trend.name,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                    if(trend.meta.isNotBlank()){Spacer(Modifier.height(4.dp));Text(trend.meta,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                } }
                if(!screen.busy&&screen.trends.isEmpty()&&screen.auxiliaryError==null)item {Box(Modifier.fillMaxWidth().padding(24.dp),contentAlignment=Alignment.Center){Text("当前没有可显示的趋势")}}
                if(screen.feed.option!="false") {item {Text("推荐关注",Modifier.padding(16.dp),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)};if(!screen.busy&&screen.users.isEmpty()&&screen.auxiliaryError==null)item {Text("X 暂未返回推荐用户",Modifier.padding(16.dp))}}
            }
            items(screen.users,key={"user:${it.id}"},contentType={"user"}) {UserRow(it,state,model)}
            items(screen.notifications,key={"notification:"+it.id},contentType={"notification"}) { n ->
                FlutterCard(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp)) {Column {
                    FlutterListItem(headlineContent={Text(n.message.ifBlank {"X 通知"})},supportingContent=if(n.timestamp>0)({Text(java.time.Instant.ofEpochMilli(n.timestamp).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))})else null,
                        leadingContent={Glyph(if(n.icon.contains("heart"))"favorite"else if(n.icon.contains("retweet"))"repeat"else "notifications_outlined")},
                        modifier=Modifier.hapticClickable(enabled=n.posts.isNotEmpty()||n.actors.isNotEmpty()){if(n.posts.isNotEmpty())model.openPost(n.posts.first())else model.openUser(n.actors.first())})
                    FlowRow {n.actors.take(8).forEach {user->FlutterTextButton(onClick={model.openUser(user)}) {Text("@"+user.handle)}}}
                    n.posts.take(3).forEach {PostCard(model.effective(it))}
                }}
            }
            if(detail) {
                screen.selectedPost?.let {post->item(key="selected") {PostCard(model.effective(post),detail=true,replyParent=screen.replyParent,subtleDivider=true)}}
                item(key="reply-sort") {var menu by remember {mutableStateOf(false)}
                    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("回复",Modifier.weight(1f));Box {
                            Row(Modifier.hapticClickable{menu=true}.padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text(when(screen.feed.option){"Recency"->"最近";"Likes"->"喜欢";else->"相关"});Spacer(Modifier.width(4.dp));Glyph("expand_more",size=20)}
                            val shape = RoundedCornerShape(12.dp)
                            PostDropdownMenu(menu, { menu = false }, timelineMenuGlass(shape), shape) {listOf("Relevance" to "相关","Recency" to "最近","Likes" to "喜欢").forEach { (key,title)->DropdownMenuItem(text={Text(title)},leadingIcon={if(key==screen.feed.option||key=="Relevance"&&screen.feed.option.isBlank())Glyph("check")else Spacer(Modifier.size(24.dp))},onClick={menu=false;if(screen.feed.option!=key)model.replaceFeed(screen.feed.copy(option=key))})}}
                        }
                    }
                }
            }
            itemsIndexed(screen.posts,key={_,post->"post:"+post.id},contentType={_,_->"post"}) {index,post->
                val parent=known[post.replyToId]
                val previous=screen.posts.getOrNull(index-1)?:if(detail)screen.selectedPost else null
                val next=screen.posts.getOrNull(index+1)
                PostCard(model.effective(post),detail=detail,replyParent=parent,showParentPreview=!detail&&parent?.id!=screen.selectedPost?.id,connectedAbove=previous?.let {continues(it,post)}==true,connectedBelow=next?.let {continues(post,it)}==true,homeLayout=homeLayout||detail,subtleDivider=homeFeed||detail)
            }
            if(screen.feed.kind=="SpecialFollowing" && state.accountId?.let { model.specialFollowing(it).isEmpty() } == true) {
                item(key="special-empty") { SpecialFollowingEmpty { model.open(Feed("SpecialFollowingManage", title = "特别关注管理")) } }
                return@LazyColumn
            }
            if(screen.feed.kind!="Explore")item(key="list-footer"){OriginalListFooter(screen,userList){model.loadTimeline(screen.key,more=screen.loaded&&screen.canLoadMore)}}
        }
    }
    TimelinePullRefresh(refreshing, refreshEnabled, onRefresh,
        failed = screen.error != null || screen.auxiliaryError != null || screen.profileError,
        active = active, content = content)
    }
}
@Composable fun UserRow(user:User,state:ReaderState,model:ReaderViewModel) {
    val recommended=state.screen.feed.kind=="Explore"
    Row(Modifier.fillMaxWidth().heightIn(min=78.dp).hapticClickable {model.openUser(user)}.padding(horizontal=16.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
        if(user.avatar.isNotBlank())Avatar(user,if(recommended)40 else 42)else Box(Modifier.width(40.dp),contentAlignment=Alignment.Center){Glyph("person")}
        Spacer(Modifier.width(16.dp));Column(Modifier.weight(1f)){Text(user.name,style=flutterTileTitle(),maxLines=if(recommended)1 else Int.MAX_VALUE,overflow=TextOverflow.Ellipsis);Spacer(Modifier.height(2.dp));Text("@${user.handle}\n${user.bio}",style=flutterTileSubtitle(),maxLines=3,overflow=TextOverflow.Ellipsis)}
        if(recommended){Spacer(Modifier.width(16.dp));Button(onClick={model.follow(user)},enabled=!model.blocked("user:${user.id}")&&!user.isFollowing&&!user.followRequested){Text(if("user:${user.id}" in state.pending)"提交中"else if("user:${user.id}" in state.uncertain)"待核对"else if(user.isFollowing)"已关注"else if(user.followRequested)"已请求"else "关注")}}
    }
}
@Composable fun ProfileHeader(user:User,state:ReaderState,model:ReaderViewModel) {
    var bannerBounds by remember(user.id){mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null)};var avatarImageBounds by remember(user.id){mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null)}
    var bannerImage by remember(user.id){mutableStateOf<ImageBitmap?>(null)};var avatarImage by remember(user.id){mutableStateOf<ImageBitmap?>(null)}
    val galleryPage = LocalBackdrop.current
    val bannerScope=remember(user.id){Any()};val avatarScope=remember(user.id){Any()}
    val actions=LocalActions.current;val showBanner=LocalReading.current.optBoolean("showBanner",true);val context=LocalContext.current
    Column {
        Box(Modifier.fillMaxWidth().height((if(showBanner)178 else 96).dp)) {
            if(showBanner) Box(Modifier.fillMaxWidth().height(120.dp).onGloballyPositioned {bannerBounds=it}.background(MaterialTheme.colorScheme.surfaceContainerHighest).hideGallerySource(bannerScope,0).hapticClickable(enabled=safeMediaUrl(user.banner)) {actions.gallery(GalleryRequest(listOf(Media(user.banner,"背景图",false)),0,user.handle,sourceAnchor={bannerBounds?.galleryAnchor(galleryPage)},sourceRadius=0f,sourceScope=bannerScope,sourceImage=bannerImage,sourceBackdrop=galleryPage))}) {if(safeMediaUrl(user.banner))NetworkImage(user.banner,"背景图",Modifier.fillMaxSize(),onImageReady={bannerImage=it})}
            Box(Modifier.padding(start=16.dp,top=if(showBanner)82.dp else 8.dp).size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(4.dp)) {Box(Modifier.fillMaxSize().onGloballyPositioned {avatarImageBounds=it}.hideGallerySource(avatarScope,0)){Avatar(user,80,onImageReady={avatarImage=it},onClick={if(safeMediaUrl(user.avatar))actions.gallery(GalleryRequest(listOf(Media(user.avatar.replace("_bigger.","."),user.name,false)),0,user.handle,sourceAnchor={avatarImageBounds?.galleryAnchor(galleryPage)},sourceRadius=40f,sourceScope=avatarScope,sourceImage=avatarImage,sourceBackdrop=galleryPage))})}}
            Box(Modifier.align(Alignment.BottomEnd).padding(end=16.dp,bottom=8.dp)) {
                if(user.id==state.accountId) FlutterOutlinedButton(onClick={NativeServices.share(context,"https://x.com/${user.handle}","分享个人主页")}) {Glyph("share_outlined",size=18);Spacer(Modifier.width(8.dp));Text("分享")}
                else {
                    val isSpecial = remember(state.settings, state.accountId, user.id) { model.isSpecialFollowing(user.id) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = hapticClick { model.toggleSpecialFollowing(user) }) {
                            Glyph(
                                if (isSpecial) "star_rounded" else "star_border_rounded",
                                if (isSpecial) "取消特别关注" else "加入特别关注",
                                size = 24,
                                color = if (isSpecial) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(onClick={model.follow(user)},enabled=!model.blocked("user:${user.id}")) {Text(if("user:${user.id}" in state.pending)"提交中…" else if(user.isFollowing)"取消关注" else if(user.followRequested)"已请求关注" else if(user.protected)"请求关注" else "关注")}
                    }
                }
            }
        }
        Column(Modifier.padding(start=16.dp,top=8.dp,end=16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically){Text(user.name,Modifier.weight(1f,fill=false).flutterLineHeight(MaterialTheme.typography.titleLarge.lineHeight),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);if(user.verified){Spacer(Modifier.width(4.dp));Glyph("verified",size=20,color=MaterialTheme.colorScheme.primary)}}
            Text("@${user.handle}",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(user.followedBy || user.protected)Text(listOfNotNull(if(user.followedBy)"关注了你" else null,if(user.protected)"受保护的账号" else null).joinToString(" · "),Modifier.padding(top=6.dp),style=MaterialTheme.typography.bodySmall)
            if(user.bio.isNotBlank()){Spacer(Modifier.height(12.dp));Text(user.bio)}
            if(user.location.isNotBlank()||safeLink(user.website)||parseDate(user.created)!=null)Spacer(Modifier.height(10.dp));FlowRow(horizontalArrangement=Arrangement.spacedBy(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){if(user.location.isNotBlank())Text("⌖ ${user.location}",color=MaterialTheme.colorScheme.onSurfaceVariant);if(safeLink(user.website))Text(user.website,Modifier.hapticClickable {actions.link(user.website)},color=MaterialTheme.colorScheme.primary);parseDate(user.created)?.let {Text("◷ ${it.year}年${it.monthValue}月加入",color=MaterialTheme.colorScheme.onSurfaceVariant)}}
            FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {listOf(Triple("following",user.following,"正在关注"),Triple("followers",user.followers,"关注者")).forEach { (key,count,label)->FlutterTextButton(onClick={model.open(Feed(if(key=="followers")"Followers" else "Following",user.id,label))},contentPadding=PaddingValues(horizontal=4.dp),colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.onSurface)){Text(buildAnnotatedString{withStyle(SpanStyle(fontWeight=FontWeight.Bold)){append(if(key in user.knownCounts)"$count "else "— ")};withStyle(SpanStyle(color=MaterialTheme.colorScheme.onSurfaceVariant)){append(label)}})} } }
            if(state.screen.profileError)FlutterTextButton(onClick={model.load()}){Text("资料加载失败，点击重试")}
            if("user:${user.id}" in state.uncertain)Text("操作结果待核对，请刷新后再操作",color=MaterialTheme.colorScheme.error)
        }
    }
}
@Composable fun ProfileTabs(screen:ReaderScreen,model:ReaderViewModel) {
    val scheme=MaterialTheme.colorScheme
    val tabs=listOf("UserTweets" to "推文","UserTweetsAndReplies" to "回复","UserRepostsTimeline" to "转推","UserPhotoTimeline" to "照片","UserArticlesTweets" to "文章","Likes" to "喜欢")
    val icons=listOf("article_outlined","chat_bubble_outline","repeat","photo_library_outlined","description_outlined","favorite_border")
    var tweetMode by rememberSaveable(screen.profile?.id){mutableStateOf("UserTweets")};var mediaMode by rememberSaveable(screen.profile?.id){mutableStateOf("UserPhotoTimeline")}
    if(screen.feed.kind in listOf("UserTweets","UserHighlightsTweets"))tweetMode=screen.feed.kind
    if(screen.feed.kind in listOf("UserPhotoTimeline","UserVideoTimeline"))mediaMode=screen.feed.kind
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState())) {tabs.forEachIndexed {i,(kind,title)->
            var menu by remember {mutableStateOf(false)}
            val selected=screen.feed.kind==kind || i==0&&screen.feed.kind=="UserHighlightsTweets" || i==3&&screen.feed.kind=="UserVideoTimeline"
            Box {
                Column(Modifier.width(IntrinsicSize.Max).selectable(selected,onClick=hapticClick {if(i==0||i==3)menu=true else model.replaceFeed(screen.feed.copy(kind=kind))})) {
                    Row(Modifier.padding(horizontal=14.dp,vertical=16.dp),verticalAlignment=Alignment.CenterVertically) {
                        val color=if(selected)scheme.onSurface else scheme.onSurfaceVariant
                        Glyph(icons[i],size=18,color=color);Spacer(Modifier.width(6.dp))
                        Text(if(i==0&&tweetMode=="UserHighlightsTweets")"亮点"else if(i==3&&mediaMode=="UserVideoTimeline")"视频"else title,color=color)
                        if(i==0||i==3)Glyph("keyboard_arrow_down",size=16,color=color)
                    }
                    Box(Modifier.fillMaxWidth().height(3.dp).background(if(selected)scheme.primary else Color.Transparent))
                }
                if (i == 0 || i == 3) {
                    val shape = RoundedCornerShape(12.dp)
                    PostDropdownMenu(menu, { menu = false }, timelineMenuGlass(shape), shape) {
                        val choices = if (i == 0) listOf("UserTweets" to "推文", "UserHighlightsTweets" to "亮点")
                            else listOf("UserPhotoTimeline" to "照片", "UserVideoTimeline" to "视频")
                        choices.forEach { (op, label) ->
                            DropdownMenuItem(text={Text(label)},leadingIcon={if(op==if(i==0)tweetMode else mediaMode)Glyph("check",size=24)else Spacer(Modifier.size(24.dp))},onClick={menu=false;model.replaceFeed(screen.feed.copy(kind=op))})
                        }
                    }
                }
            }
        }}
        HorizontalDivider(color=scheme.outlineVariant)
    }
}

fun continues(parent:Post,reply:Post)=parent.repostedBy==null && reply.repostedBy==null && reply.replyToId==parent.id && (parent.conversationId.isBlank() || reply.conversationId.isBlank() || parent.conversationId==reply.conversationId)
@Composable fun PostCard(post:Post,quoted:Boolean=false,detail:Boolean=false,replyParent:Post?=null,showParentPreview:Boolean=true,connectedAbove:Boolean=false,connectedBelow:Boolean=false,homeLayout:Boolean=false,subtleDivider:Boolean=false,previewMedia:Painter?=null) {
    val actions=LocalActions.current;val model=actions.model;val context=LocalContext.current;val settings=LocalReading.current;val scheme=MaterialTheme.colorScheme
    val accountState by model.state.collectAsStateWithLifecycle()
    if(model.isDeleted(post.id)){
        if(quoted)Box(Modifier.border(1.dp,scheme.onSurface.copy(alpha=.08f),RoundedCornerShape(16.dp)).padding(12.dp)){Text("该帖子已删除",style=MaterialTheme.typography.bodySmall)}
        return
    }
    var menu by remember(post.id) { mutableStateOf(false) }
    var delete by remember(post.id) { mutableStateOf(false) }
    val interactive = previewMedia == null
    val selection = LocalOpenDetail.current
    val master = selection != null
    val chosen = !quoted && selection?.value == post.id
    val connected = !quoted && (connectedAbove || connectedBelow)
    val sidePadding = if (homeLayout) 16.dp else 12.dp
    val verticalPadding = if (homeLayout) 12.dp else 10.dp
    val avatarSize = if (homeLayout) 38 else 40
    val avatarGap = 10.dp
    val secondary = scheme.onSurfaceVariant
    val dark = LocalDarkTheme.current
    val cardColor = when {
        chosen -> scheme.secondaryContainer.copy(alpha = .62f)
        !settings.optBoolean("cardBackground", true) -> Color.Transparent
        dark -> if (quoted) LocalChrome.current.card else Color.Transparent
        homeLayout -> scheme.surface
        else -> scheme.surfaceContainerLowest
    }
    Column(
        Modifier.fillMaxWidth().drawBehind {
            if (connected && !homeLayout) {
                val color = scheme.onSurface.copy(alpha = .08f)
                drawLine(color, Offset(8.dp.toPx(), if (connectedAbove) 0f else 30.dp.toPx()),
                    Offset(8.dp.toPx(), if (connectedBelow) size.height else 30.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
                drawLine(color, Offset(8.dp.toPx(), 30.dp.toPx()), Offset(28.dp.toPx(), 30.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
            }
        }.padding(start = if (connected && !homeLayout) 16.dp else 0.dp)
    ) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (quoted) Modifier.clip(RoundedCornerShape(16.dp)).border(1.dp, scheme.onSurface.copy(alpha = .08f), RoundedCornerShape(16.dp)) else Modifier)
                .background(cardColor)
                .then(if (chosen) Modifier.semantics { selected = true }.drawBehind {
                    drawRect(scheme.primary, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height))
                } else Modifier)
                .hapticClickable(enabled = interactive && !detail) { model.openPost(post, master) }
                .drawBehind {
                    if (homeLayout && connected) {
                        val start = (sidePadding + avatarSize.dp / 2).toPx()
                        val x = if (layoutDirection == LayoutDirection.Ltr) start else size.width - start
                        val color = scheme.onSurface.copy(alpha = .08f)
                        if (connectedAbove) drawLine(color, Offset(x, 0f), Offset(x, verticalPadding.toPx()), 3.dp.toPx())
                        if (connectedBelow) drawLine(color, Offset(x, (verticalPadding + avatarSize.dp).toPx()), Offset(x, size.height), 3.dp.toPx())
                    } else if (!homeLayout && !quoted && !connected && (post.replyToId.isNotBlank() || post.replyTo.isNotBlank())) {
                        drawLine(scheme.onSurface.copy(alpha = .08f), Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), 3.dp.toPx())
                    }
                }
                .padding(horizontal = sidePadding, vertical = verticalPadding)
        ) {
            val avatarColor = if (homeLayout) secondary else postIconColor()
            post.repostedBy?.let {
                Text("↻ $it 转发了", style = MaterialTheme.typography.labelMedium, color = if (homeLayout) secondary else LocalContentColor.current,
                    modifier = Modifier.padding(start = if (homeLayout) avatarSize.dp + avatarGap else 0.dp, bottom = if (homeLayout) 6.dp else 8.dp))
            }
            Row(verticalAlignment = Alignment.Top) {
                if (post.author.avatar.isBlank()) {
                    Box(Modifier.size(avatarSize.dp).hapticClickable(enabled = interactive) { model.openUser(post.author, master) }, contentAlignment = Alignment.Center) {
                        Glyph("person", color = avatarColor)
                    }
                } else {
                    Avatar(post.author, avatarSize, onClick = if (interactive) ({ model.openUser(post.author, master) }) else null)
                }
                Spacer(Modifier.width(avatarGap))
                Column(Modifier.weight(1f).heightIn(min = avatarSize.dp).hapticClickable(enabled = interactive) { model.openUser(post.author, master) },
                    verticalArrangement = Arrangement.Center) {
                    if (homeLayout) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(post.author.name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, fontWeight = flutterWeight(700))
                            if (post.author.verified) {
                                Spacer(Modifier.width(4.dp))
                                Glyph("verified", "已认证", size = 14, color = scheme.primary)
                            }
                        }
                    } else {
                        Text(post.author.name + if (post.author.verified) " ✓" else "", maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    }
                    Row {
                        Text("@${post.author.handle}", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall)
                        if (parseDate(post.created) != null) {
                            Text("· ${postTime(post.created, settings)}", Modifier.weight(1f, fill = false).padding(start = 6.dp),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                                color = if (homeLayout) secondary else LocalContentColor.current)
                        }
                    }
                }
                IconButton(
                    onClick = hapticClick { menu = true },
                    enabled = interactive,
                    modifier = Modifier.size(if (homeLayout) 48.dp else 40.dp),
                ) {
                    Glyph("more_vert", "帖子操作", size = if (homeLayout) 18 else 24, color = avatarColor)
                }
            }
            Spacer(Modifier.height(if (homeLayout) 2.dp else 12.dp))
            Column(Modifier.fillMaxWidth().padding(start = if (homeLayout) avatarSize.dp + avatarGap else 0.dp)) {
                if(post.replyTo.isNotBlank()||post.replyToId.isNotBlank())Column(Modifier.padding(bottom=8.dp)) {
                    val handle=(replyParent?.author?.handle?:post.replyTo).removePrefix("@")
                    val openMention = hapticLinkClick(actions.link)
                    val replyLabel = buildAnnotatedString {
                        if (handle.isBlank()) append("回复帖子") else {
                            withStyle(SpanStyle(color = if (detail) scheme.onSurfaceVariant else scheme.primary)) {
                                append(if (detail) "回复给 " else "回复 ")
                            }
                            val mention = "@$handle"
                            val target = textLinkUrl(mention)
                            val style = SpanStyle(color = scheme.primary)
                            if (interactive && DeepLinks.parse(target)?.kind == "profile") {
                                withLink(LinkAnnotation.Clickable(target, TextLinkStyles(style)) { openMention(target) }) {
                                    append(mention)
                                }
                            } else withStyle(style) { append(mention) }
                        }
                    }
                    if(detail)Text(replyLabel,style=MaterialTheme.typography.bodyMedium)
                    else Row(verticalAlignment=Alignment.CenterVertically) {Glyph("subdirectory_arrow_right",size=16,color=scheme.primary);Spacer(Modifier.width(6.dp));Text(replyLabel,style=MaterialTheme.typography.labelMedium,color=scheme.primary)}
                    if(replyParent!=null&&showParentPreview)Surface(Modifier.padding(top=6.dp).fillMaxWidth().hapticClickable {model.openPost(replyParent, master)},shape=RoundedCornerShape(8.dp),color=scheme.surfaceContainerHighest.copy(alpha=.5f)) {Column(Modifier.padding(10.dp)){Text(replyParent.author.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium);Text(replyParent.text.ifBlank {"查看原帖"},maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)}}
                }
                if(post.text.isNotBlank())Box(Modifier.padding(top=if(homeLayout) 2.dp else 8.dp,bottom=8.dp)){TranslatableText(post,selectable=detail,maxLines=if(detail)Int.MAX_VALUE else 12,interactive=interactive)}
                if(settings.optBoolean("showSource") && post.source.isNotBlank())Text(post.source,style=MaterialTheme.typography.labelSmall)
                post.article?.let {article->FlutterCard(onClick={model.open(Feed("Article",post.id,"X 文章"),post=post,fromMaster=master)},modifier=Modifier.padding(horizontal=10.dp,vertical=5.dp),subtleBorder=true) {Column {article.cover?.let {NetworkImage(it.url,it.description,Modifier.fillMaxWidth().height(180.dp))};Column(Modifier.padding(12.dp)){Text(article.title,style=MaterialTheme.typography.titleMedium);if(article.preview.isNotBlank())Text(article.preview,maxLines=3,overflow=TextOverflow.Ellipsis);Text("阅读 X 文章 →")}}} }
                if(post.article==null)post.linkCard?.let {card->FlutterCard(onClick={actions.link(card.url)},modifier=Modifier.padding(horizontal=10.dp,vertical=5.dp),subtleBorder=true) {Column {if(safeMediaUrl(card.image))NetworkImage(card.image,null,Modifier.fillMaxWidth().height(150.dp));Column(Modifier.padding(12.dp)){Text(card.title,style=MaterialTheme.typography.titleSmall);Text(card.description,maxLines=2,overflow=TextOverflow.Ellipsis);Text(runCatching {java.net.URI(card.url).host}.getOrDefault(""))}}} }
                post.poll?.let {poll->
                    val total=poll.votes.sum();val end=runCatching {Instant.parse(poll.endsAt)}.getOrNull();val ended=end?.isBefore(Instant.now())==true
                    Column(Modifier.padding(vertical=12.dp)) {
                        poll.choices.forEachIndexed {i,choice->val votes=poll.votes.getOrElse(i){0};Column(Modifier.padding(vertical=4.dp)) {
                            Text(choice+(if(poll.selected==i+1)" ✓"else "")+" · $votes 票"+(if(total==0L)""else " · "+String.format(Locale.ROOT,"%.1f",votes*100.0/total)+"%"))
                            LinearProgressIndicator(progress={if(total==0L)0f else votes.toFloat()/total},modifier=Modifier.fillMaxWidth(),strokeCap=StrokeCap.Butt,gapSize=0.dp,drawStopIndicator={})
                        }}
                        Text("$total 票"+(if(end==null)""else if(ended)" · 已结束"else " · 截止 "+end.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"))))
                        if(!ended)FlutterTextButton(onClick={runCatching {NativeServices.open(context,post.url)}.onFailure {model.message("无法打开浏览器")}}){Text("在 X 投票")}
                    }
                }
                if(post.media.isNotEmpty())MediaGrid(post,detail,previewMedia)
                if(post.quote!=null && !quoted) {Row(Modifier.padding(top=8.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically){Glyph("format_quote",size=16);Spacer(Modifier.width(6.dp));Text("引用 @${post.quote.author.handle} 的帖子",style=MaterialTheme.typography.labelMedium)};PostCard(model.effective(post.quote),quoted=true)}
                if (!quoted) PostActionRow(homeLayout) { modifier, tint ->
                    ActionCell("回复", "chat_bubble_outline", compact(post.replies), modifier, tint, enabled = interactive && !detail) { model.openPost(post, master) }
                    ActionCell("转发", "repeat", compact(post.reposts), modifier, if (post.reposted) scheme.primary else tint,
                        interactive && !model.blocked(post.id)) { model.mutate(post, "repost") }
                    ActionCell("喜欢", if (post.liked) "favorite" else "favorite_border", compact(post.likes), modifier,
                        if (post.liked) scheme.error else tint, interactive && !model.blocked(post.id)) { model.mutate(post, "like") }
                    ActionCell("查看次数", "bar_chart_rounded", compact(post.views), modifier, tint, enabled = false) {}
                    ActionCell("书签", if (post.bookmarked) "bookmark" else "bookmark_border_rounded", null, modifier,
                        if (post.bookmarked) scheme.primary else tint, interactive && !model.blocked(post.id)) { model.mutate(post, "bookmark") }
                    if (!homeLayout) ActionCell("分享", "share_outlined", null, modifier, enabled = interactive) { NativeServices.share(context, post.url, "分享帖子") }
                }
                if(post.id in accountState.uncertain)Text("操作结果待核对，请刷新后再操作",Modifier.padding(top=8.dp))
            }
        }
        if (!quoted && !connectedBelow) HorizontalDivider(
            modifier = Modifier.padding(start = if (homeLayout) sidePadding + avatarSize.dp + avatarGap else 0.dp,
                end = if (homeLayout) sidePadding else 0.dp),
            thickness = if (homeLayout) .5.dp else 1.dp,
            color = if (subtleDivider || homeLayout) scheme.onSurface.copy(alpha = .08f) else scheme.outlineVariant,
        )
    }
    if (menu) {
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        PostMenuSheet({ menu = false }, timelineMenuGlass(shape), shape) {
            val canMutate = !model.blocked(post.id)
            fun close(action: () -> Unit) {
                menu = false
                action()
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
                PostMenuAction("复制正文", "content_copy_rounded") { close { NativeServices.copy(context, post.text) } }
                PostMenuAction("复制链接", "link_rounded") { close { NativeServices.copy(context, post.url) } }
                PostMenuAction("在应用内浏览", "open_in_browser") {
                    close {
                        runCatching { NativeServices.open(context, post.url) }.onFailure { model.message("无法打开浏览器") }
                    }
                }
                PostMenuAction("回复", "chat_bubble_outline") { close { actions.compose(ComposeRequest(reply = post)) } }
                PostMenuAction("引用", "format_quote") { close { actions.compose(ComposeRequest(quote = post)) } }
                PostMenuAction(if (post.bookmarked) "移除书签" else "保存到书签", "bookmark_border_rounded", enabled = canMutate) {
                    close { model.mutate(post, "bookmark") }
                }
                if (post.reposted) PostMenuAction("撤销转推", "repeat", enabled = canMutate) {
                    close { model.mutate(post, "repost") }
                }
                if (homeLayout) PostMenuAction("分享帖子", "share_outlined") {
                    close { NativeServices.share(context, post.url, "分享帖子") }
                }
                if (accountState.accountId != null && accountState.accountId != post.author.id) {
                    val isSpecial = remember(accountState.settings, accountState.accountId, post.author.id) {
                        model.isSpecialFollowing(post.author.id)
                    }
                    PostMenuAction(
                        if (isSpecial) "取消特别关注" else "加入特别关注",
                        if (isSpecial) "star_rounded" else "star_border_rounded",
                    ) { close { model.toggleSpecialFollowing(post.author) } }
                }
                if (accountState.accountId == post.author.id) {
                    FlutterDivider()
                    PostMenuAction("删除帖子", "delete_outline", enabled = canMutate, danger = true) { close { delete = true } }
                }
            }
        }
    }
    if(delete)FlutterAlertDialog(onDismissRequest={delete=false},title={Text("删除帖子？")},text={Text("删除后无法恢复。")},confirmButton={FlutterTextButton(onClick={delete=false;model.mutate(post,"delete")}){Text("删除")}},dismissButton={FlutterTextButton(onClick={delete=false}){Text("取消")}})
}
@Composable
private fun PostMenuAction(label: String, icon: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = when {
        !enabled -> scheme.onSurface.copy(alpha = .38f)
        danger -> scheme.error
        else -> scheme.onSurface
    }
    FlutterListItem(
        modifier = Modifier.hapticClickable(enabled = enabled, onClick = onClick),
        headlineContent = { Text(label, color = color) },
        leadingContent = { Glyph(icon, color = if (enabled && !danger) scheme.onSurfaceVariant else color) },
    )
}

@Composable private fun postIconColor() = if (LocalDarkTheme.current) Color.White else Color(0xDD000000)

@Composable
private fun PostActionRow(homeLayout: Boolean, content: @Composable (Modifier, Color?) -> Unit) {
    if (homeLayout) {
        val tint = MaterialTheme.colorScheme.onSurfaceVariant
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            content(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), tint)
        }
    } else {
        Row(Modifier.padding(top = 2.dp)) {
            content(Modifier.weight(1f).height(40.dp), null)
        }
    }
}

@Composable
private fun ActionCell(
    label: String, icon: String, count: String?, modifier: Modifier, color: Color? = null,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).hapticClickable(enabled = enabled, onClickLabel = label, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Glyph(icon, label, size = 17, color = color ?: postIconColor())
        if (count != null) {
            Spacer(Modifier.width(3.dp))
            Text(count, fontSize = 11.sp, color = color ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}
fun compact(n:Long)=when {n>=1000000->"%.1f".format(Locale.ROOT,n/1000000.0).removeSuffix(".0")+"M";n>=1000->"%.1f".format(Locale.ROOT,n/1000.0).removeSuffix(".0")+"K";else->n.toString()}
fun parseDate(raw:String):ZonedDateTime?=runCatching {ZonedDateTime.parse(raw,DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy",Locale.US))}.getOrNull() ?: runCatching {Instant.parse(raw).atZone(ZoneOffset.UTC)}.getOrNull()
fun postTime(raw:String,settings:org.json.JSONObject):String {
    val parsed=parseDate(raw) ?: return "";val date=parsed.withZoneSameInstant(if(settings.optBoolean("utcTime"))ZoneOffset.UTC else ZoneId.systemDefault());val minutes=Duration.between(parsed.toInstant(),Instant.now()).toMinutes()
    if(settings.optBoolean("relativeTime",true) && minutes in 0..1439)return if(minutes==0L)"刚刚" else if(minutes<60)"$minutes 分钟前" else "${minutes/60} 小时前"
    val pattern=(if(settings.optBoolean("showYear"))"yyyy-" else "")+"MM-dd"+(if(settings.optBoolean("showWeekday"))" E" else "")+" HH:mm"+(if(settings.optBoolean("showSeconds"))":ss" else "")
    return date.format(DateTimeFormatter.ofPattern(pattern,Locale.CHINA))+(if(settings.optBoolean("utcTime"))" UTC" else "")
}
@Composable fun RichText(text:String,style:TextStyle=MaterialTheme.typography.bodyMedium,maxLines:Int=Int.MAX_VALUE,selectable:Boolean=false,interactive:Boolean=true) {
    val openLink = hapticLinkClick(LocalActions.current.link)
    val color=if(LocalReading.current.optBoolean("coloredLinks",true))MaterialTheme.colorScheme.primary else style.color
    val annotated=buildAnnotatedString {
        append(text)
        textLinks(text).forEach {range->
            val end = range.offset + range.length
            if (interactive) {
                val target = textLinkUrl(range.value)
                addLink(LinkAnnotation.Clickable(target, TextLinkStyles(style = SpanStyle(color = color))) { openLink(target) }, range.offset, end)
            } else {
                addStyle(SpanStyle(color = color), range.offset, end)
            }
        }
    }
    val content:@Composable ()->Unit={Text(annotated,style=style,maxLines=maxLines,overflow=TextOverflow.Ellipsis)}
    if(selectable)SelectionContainer {content()} else content()
}
@Composable fun TranslatableText(post:Post,selectable:Boolean=false,maxLines:Int=Int.MAX_VALUE,interactive:Boolean=true) {
    val settings=LocalReading.current;val model=LocalActions.current.model;val scope=rememberCoroutineScope()
    var translated by remember(post.text) {mutableStateOf(NativeServices.cachedTranslation(post.text))};var busy by remember(post.text) {mutableStateOf(false)}
    val auto=settings.optBoolean("grokAutoTranslate");var override by remember(post.id,post.text,post.translated,auto) {mutableStateOf<Boolean?>(null)}
    val needed=NativeServices.needsTranslation(post.text)
    suspend fun translate(manual:Boolean){if(busy)return;busy=true;try{translated=NativeServices.translate(post.text);if(manual)override=true}catch(e:CancellationException){throw e}catch(e:Exception){if(manual)model.message(model.safeError(e))}finally{busy=false}}
    LaunchedEffect(post.text,post.translated,auto){if(interactive && auto && post.translated.isBlank() && needed && translated==null)translate(manual=false)}
    val available=post.translated.ifBlank {translated.orEmpty()};val shown=override ?: auto
    val style=MaterialTheme.typography.bodyMedium.copy(fontSize=settings.optDouble("fontSize",16.0).toFloat().sp,lineHeight=(settings.optDouble("fontSize",16.0)*settings.optDouble("lineHeight",1.5)).toFloat().sp)
    Column {RichText(if(shown&&available.isNotBlank())available else post.text,style,maxLines,selectable,interactive)
        if(available.isNotBlank() || needed && interactive)FlutterTextButton(onClick={if(available.isNotBlank())override=!shown else scope.launch {translate(manual=true)}},enabled=!busy,contentPadding=PaddingValues(horizontal=4.dp),modifier=Modifier.heightIn(min=32.dp)) {
            if(busy)FlutterProgress(Modifier.size(14.dp),strokeWidth=2.dp)else Glyph("translate",size=18);Spacer(Modifier.width(8.dp));Text(if(busy)"正在翻译…"else if(available.isNotBlank()&&shown)"显示原文"else if(post.translated.isNotBlank())"Grok 翻译"else "由 Google 翻译")
        }
    }
}
@Composable fun MediaGrid(post:Post,detail:Boolean=false,previewMedia:Painter?=null) {
    var revealed by rememberSaveable(post.id) {mutableStateOf(false)};val settings=LocalReading.current;val actions=LocalActions.current
    val galleryPage = LocalBackdrop.current
    val galleryScope=remember(post.id){Any()}
    if(post.sensitive && !revealed && !settings.optBoolean("showSensitive")) {FlutterOutlinedButton(onClick={revealed=true}){Glyph("visibility_outlined",size=18);Spacer(Modifier.width(8.dp));Text("显示 X 标记为敏感的媒体")};return}
    val media=post.media.take(mediaGridVisibleCount(post.media.size,detail));val columns=mediaGridColumns(media.size);val spacing=if(settings.optBoolean("largeImages",true))7.dp else 5.dp;val radius=settings.optDouble("imageRadius",16.0).dp;val screenHeight=LocalConfiguration.current.screenHeightDp.dp
    val bounds=remember(post.id){mutableMapOf<Int,androidx.compose.ui.layout.LayoutCoordinates>()}
    val previews = remember(post.id, media) { mutableMapOf<Int, ImageBitmap>() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        @Composable fun tile(index:Int,modifier:Modifier) {
            val item = media[index]
            if (previewMedia != null) {
                Image(previewMedia, item.description, modifier.clip(RoundedCornerShape(radius)), contentScale = ContentScale.Crop)
                return
            }
            var sourceImage by remember(item.url) { mutableStateOf<ImageBitmap?>(null) }
            val fallbackUrl = remember(item) {
                if (!item.video && safeMediaUrl(item.url)) item.original.takeUnless { it == item.url } else null
            }
            Box(modifier.onGloballyPositioned { bounds[index] = it }
                .clip(RoundedCornerShape(if (columns == 1) radius else 12.dp))
                .hideGallerySource(galleryScope, index)
                .hapticClickable {
                    actions.gallery(GalleryRequest(post.media, index, post.author.handle, post,
                        sourceAnchor = { bounds[it]?.galleryAnchor(galleryPage) }, sourceRadius = if (columns == 1) radius.value else 12f,
                        sourceScope = galleryScope, sourceImage = sourceImage, previewImage = { previews[it] },
                        sourceBackdrop = galleryPage))
                }
            ) {
                NetworkImage(item.url, item.description, Modifier.fillMaxSize(),
                    onImageReady = { sourceImage = it; previews[index] = it }, fallbackUrl = fallbackUrl)
                if (item.video) Glyph("play_circle_fill", size = 48, color = Color.White, modifier = Modifier.align(Alignment.Center))
                if (item.description.isNotBlank()) Text("ALT", color = Color.White, modifier = Modifier.align(Alignment.BottomStart)
                    .padding(8.dp).background(Color.Black.copy(alpha = .54f)).padding(4.dp))
                if (!detail && index == 8 && post.media.size > 9) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)), contentAlignment = Alignment.Center) {
                        Text("+${post.media.size - 9}", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if(media.size==1) {val first=media.first();val ratio=if(settings.optBoolean("largeImages",true)&&first.width>0&&first.height>0)(first.width.toFloat()/first.height).coerceIn(.2f,3f) else 1.4f;val width=minOf(maxWidth,minOf(screenHeight*.42f,480.dp)*ratio);tile(0,Modifier.width(width).aspectRatio(ratio))}
        else Column(verticalArrangement=Arrangement.spacedBy(spacing)) {media.chunked(columns).forEachIndexed {row,items->Row(horizontalArrangement=Arrangement.spacedBy(spacing)){items.forEachIndexed {column,_->tile(row*columns+column,Modifier.weight(1f).aspectRatio(1f))};repeat(columns-items.size){Spacer(Modifier.weight(1f))}}}}
    }
}
internal fun mediaGridColumns(count:Int)=when(count){1->1;2,4->2;else->3}
internal fun mediaGridVisibleCount(count:Int,detail:Boolean)=if(detail)count else count.coerceAtMost(9)
@Composable fun ComposerScreen(request:ComposeRequest,model:ReaderViewModel,onClose:()->Unit) {
    var text by rememberSaveable {mutableStateOf("")};var busy by remember {mutableStateOf(false)};var uncertain by rememberSaveable {mutableStateOf(false)};var error by remember {mutableStateOf<String?>(null)};var published by rememberSaveable {mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope();val context=LocalContext.current;val actions=LocalActions.current
    val measuredText=remember(text){composerText(text)}
    val focusRequester=remember {androidx.compose.ui.focus.FocusRequester()}
    val back = hapticClick(onClose)
    Dialog(onDismissRequest={if(!busy)onClose()},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val dark = LocalDarkTheme.current
        SideEffect { window?.applyReviewStatusBar(dark) }
        BackHandler {if(!busy)onClose()}
        Surface(Modifier.fillMaxSize(),color=LocalChrome.current.background) {Column {
            AppTopBar(if(request.reply!=null)"回复" else if(request.quote!=null)"引用帖子" else "发布帖子",leading={IconButton(onClick={if(!busy)back()}){Glyph("arrow_back","返回")}},actions={FlutterTextButton(enabled=!busy&&!uncertain&&published==null,onClick={busy=true;error=null;scope.launch {try{published=model.publish(text,request.reply,request.quote)}catch(e:CancellationException){throw e}catch(e:Exception){error=model.safeError(e);uncertain=e is ApiFailure && e.uncertain}finally{busy=false}}}){Text(if(busy)"提交中…" else "发布")}})
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(20.dp)) {
                request.reply?.let {Text("回复 @${it.author.handle}")};request.quote?.let {FlutterCard(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=5.dp)){Text("@${it.author.handle}\n${it.text}",Modifier.padding(12.dp),maxLines=5,overflow=TextOverflow.Ellipsis)}}
                LaunchedEffect(Unit){focusRequester.requestFocus()}
                OutlinedTextField(text,{text=composerText(it).first},Modifier.fillMaxWidth().focusRequester(focusRequester),textStyle=MaterialTheme.typography.bodyLarge,readOnly=busy||uncertain||published!=null,minLines=6,placeholder={Text("有什么新鲜事？")},supportingText={Row(Modifier.fillMaxWidth()){Text("本页发布文字，X 会校验账号对应的长度限制",Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis);Spacer(Modifier.width(8.dp));Text("${measuredText.second}/10000")}})
                error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
                if(uncertain){Text("这次发布结果尚未确认。请先在 X 主页核对，避免重复发布。");FlutterTextButton(onClick={NativeServices.open(context,"https://x.com/home")}){Text("在 X 核对")};FlutterTextButton(onClick={NativeServices.copy(context,text)}){Text("复制正文")}}
                published?.let {id->Text("X 已返回发布成功的帖子编号");SelectionContainer{Text(id)};FlutterTextButton(onClick={onClose();actions.link("https://x.com/i/status/$id")}){Text("查看已发布帖子")};Button(onClick=onClose,modifier=Modifier.fillMaxWidth()){Text("完成")}}
            }
        } }
    }
}



internal fun composerText(raw:String):Pair<String,Int> {
    val boundaries=android.icu.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT);boundaries.setText(raw)
    var count=0;var end=boundaries.first();var next=boundaries.next()
    while(next!=android.icu.text.BreakIterator.DONE&&count<10000){end=next;count++;next=boundaries.next()}
    return raw.substring(0,end) to count
}
