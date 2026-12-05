package com.review.x

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun ExploreSearchEntry(onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerHigh)
            .hapticClickable(onClickLabel = "打开搜索", onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph("search_rounded", color = scheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text("搜索 X", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
    }
}

@Composable
internal fun SearchInputPage(model: ReaderViewModel, state: ReaderState, active: Boolean) {
    var query by rememberSaveable { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun finishInput() {
        focus.clearFocus()
        keyboard?.hide()
    }
    fun submit(text: String) {
        if (text.isBlank()) return
        finishInput()
        model.search(text)
    }
    LaunchedEffect(active) {
        if (active) {
            withFrameNanos { }
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }

    Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
        AppTopBar(
            "搜索", height = 68,
            leading = {
                IconButton(onClick = hapticClick { finishInput(); model.back() }) { Glyph("arrow_back", "返回") }
            },
            titleContent = {
                Box(Modifier.padding(end = 16.dp)) {
                    SearchField(query, { query = it }, onSubmit = { submit(query) },
                        modifier = Modifier.focusRequester(focusRequester))
                }
            },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .38f))
        SearchSuggestions(model, state, query.trim(), active, onSubmit = ::submit, onUser = {
            finishInput()
            model.openUser(it)
        })
    }
}

@Composable
private fun SearchSuggestions(
    model: ReaderViewModel, state: ReaderState, query: String, active: Boolean,
    onSubmit: (String) -> Unit, onUser: (User) -> Unit,
) {
    val recent = state.accountId?.let(model.settings::searches).orEmpty()
    var users by remember(query, state.accountId, active) { mutableStateOf(emptyList<User>()) }
    var busy by remember(query, state.accountId, active) { mutableStateOf(false) }
    LaunchedEffect(query, state.accountId, active, state.expired) {
        if (!active || !state.loggedIn || state.expired || query.length < 2) return@LaunchedEffect
        busy = true
        try {
            delay(350)
            users = model.suggestedUsers(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            users = emptyList()
        } finally {
            busy = false
        }
    }

    if (query.isBlank() && recent.isEmpty()) {
        Text("搜索用户、话题或关键词", Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        return
    }

    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
        if (query.isBlank()) {
            item {
                Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("最近搜索", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    FlutterTextButton(onClick = { state.accountId?.let { model.setSetting("search_history_$it", "[]") } }) {
                        Text("清除全部")
                    }
                }
            }
        } else {
            item {
                FlutterListItem(headlineContent = { Text(query, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { Glyph("search_rounded") },
                    trailingContent = { if (busy) FlutterProgress(Modifier.size(18.dp), strokeWidth = 2.dp) },
                    modifier = Modifier.hapticClickable { onSubmit(query) })
            }
        }
        val matching = if (query.isBlank()) recent else recent.filter { it.startsWith(query, true) && !it.equals(query, true) }.take(4)
        items(matching, key = { "recent:$it" }) { text ->
            FlutterListItem(headlineContent = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = { Glyph("history_rounded") },
                trailingContent = if (query.isBlank()) ({
                    IconButton(onClick = hapticClick { state.accountId?.let { model.settings.removeSearch(it, text) } }) {
                        Glyph("close_rounded", "移除搜索记录")
                    }
                }) else null,
                modifier = Modifier.hapticClickable { onSubmit(text) })
        }
        if (users.isNotEmpty()) item { FlutterDivider(height = 1.dp) }
        items(users, key = { "user:${it.id}" }) { user ->
            FlutterListItem(headlineContent = { Text(user.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text("@${user.handle}", maxLines = 1) },
                leadingContent = { Avatar(user, 42) }, modifier = Modifier.hapticClickable { onUser(user) })
        }
    }
}

@Composable
private fun SearchField(
    query: String, onQueryChange: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier = Modifier,
) {
    val feedback by rememberUpdatedState(LocalHapticFeedback.current)
    var fieldLayout by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var submitLayout by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val submit = hapticClick(onSubmit)
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth()
            .onGloballyPositioned { fieldLayout = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    // Observe before the text field handles the tap so cursor and selection behavior stay intact.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val field = fieldLayout
                    val button = submitLayout
                    if (field?.isAttached != true || button?.isAttached != true) return@awaitEachGesture
                    if (field.localBoundingBoxOf(button).contains(down.position)) return@awaitEachGesture
                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        waitForUpOrCancellation(PointerEventPass.Initial)
                    }
                    if (up != null && (up.position - down.position).getDistance() < viewConfiguration.touchSlop) {
                        feedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    }
                }
            },
        placeholder = { Text("搜索 X") },
        leadingIcon = { Glyph("search_rounded") },
        trailingIcon = {
            IconButton(onClick = submit, modifier = Modifier.onGloballyPositioned { submitLayout = it }) {
                Glyph("arrow_forward_rounded", "搜索")
            }
        },
        textStyle = MaterialTheme.typography.bodyLarge,
        singleLine = true,
        shape = RoundedCornerShape(32.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() }),
        colors = TextFieldDefaults.colors(unfocusedIndicatorColor = Color.Transparent, focusedIndicatorColor = Color.Transparent),
    )
}
@Composable fun SearchResults(model:ReaderViewModel,state:ReaderState,list:LazyListState) {
    var query by rememberSaveable(state.screen.feed.value) { mutableStateOf(state.screen.feed.value) }
    val focus = LocalFocusManager.current
    Column {
        Box(Modifier.padding(12.dp)) {
            SearchField(query, { query = it }, onSubmit = { focus.clearFocus(); model.search(query) })
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {listOf("Top" to "热门","Latest" to "最新","People" to "用户","Photos" to "图片","Videos" to "视频").forEach {(key,title)->
            val selected=state.screen.feed.option==key
            Box(Modifier.padding(horizontal=4.dp).height(48.dp),contentAlignment=Alignment.Center){CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp){FilterChip(selected,hapticClick {model.search(state.screen.feed.value,key)},label={Text(title,Modifier.padding(horizontal=1.dp))},leadingIcon=if(selected)({Glyph("check",size=18)})else null,modifier=Modifier.height(38.dp),colors=FilterChipDefaults.filterChipColors(containerColor=MaterialTheme.colorScheme.surface))}}
        }}
        Box(Modifier.weight(1f)){TimelineScreen(model,state,list,24)}
    }
}
