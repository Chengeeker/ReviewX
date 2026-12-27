package com.review.x

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class HomeGroup(val tab: Int, val title: String)

internal val homeGroups = listOf(
    HomeGroup(0, "为你推荐"),
    HomeGroup(1, "正在关注"),
    HomeGroup(2, "特别关注"),
)

@Composable
internal fun HomeGroupDropdown(
    selectedTab: Int,
    specialCount: Int,
    onSelect: (Int) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val chrome = LocalChrome.current
    val backdrop = LocalBackdrop.current
    val settings = LocalSettings.current
    val shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
    val glass = if (Build.VERSION.SDK_INT >= 33) {
        readingHeaderGlass(
            layer = backdrop?.layer,
            origin = { backdrop?.origin ?: androidx.compose.ui.geometry.Offset.Zero },
            color = chrome.appBar,
            enabled = true,
            translucent = settings.optBoolean("translucentNavigationGlass"),
        )
    } else null
    val surfaceColor = if (glass != null) Color.Transparent else chrome.appBar.copy(alpha = 0.96f)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.65f)
            .clip(shape)
            .then(glass ?: Modifier)
            .background(surfaceColor)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "默认分组",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = flutterWeight(700),
            )
            Text(
                "管理",
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .hapticClickable {
                        onDismiss()
                        onManage()
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                fontSize = 13.5.sp,
                color = colors.primary,
                fontWeight = flutterWeight(600),
            )
        }
        Spacer(Modifier.height(10.dp))
        homeGroups.chunked(3).forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { group ->
                    val chosen = selectedTab == group.tab
                    val label = if (group.tab == 2 && specialCount > 0) "${group.title} ($specialCount)" else group.title
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (chosen) colors.primaryContainer
                                else colors.surfaceContainerHighest.copy(alpha = 0.35f)
                            )
                            .border(
                                width = if (chosen) 1.2.dp else 0.8.dp,
                                color = if (chosen) colors.primary else colors.outlineVariant.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(10.dp),
                            )
                            .semantics { selected = chosen }
                            .hapticClickable {
                                onDismiss()
                                onSelect(group.tab)
                            }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 13.5.sp,
                            fontWeight = flutterWeight(if (chosen) 700 else 400),
                            color = if (chosen) colors.onPrimaryContainer else colors.onSurface,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            if (specialCount == 0) "特别关注仅保存在本机，可从博主主页、帖子菜单或「管理」添加。"
            else "特别关注仅保存在本机，已标记 $specialCount 位博主。",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SpecialFollowingEmpty(onManage: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Glyph("star_border_rounded", size = 56, color = colors.primary)
        Spacer(Modifier.height(16.dp))
        Text(
            "还没有特别关注的博主",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = flutterWeight(700),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "标记你想重点关注的人（如 AI 或游戏博主），这里只聚合他们的最新动态，不受其他关注干扰。",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        FilledTonalButton(onClick = hapticClick(onManage)) {
            Glyph("person_add_outlined", size = 18)
            Spacer(Modifier.width(8.dp))
            Text("去添加博主")
        }
    }
}

@Composable
internal fun SpecialFollowingScreen(model: ReaderViewModel, state: ReaderState) {
    val specialUsers = remember(state.settings, state.accountId) {
        model.specialFollowing(state.accountId)
    }
    val specialIds = remember(specialUsers) { specialUsers.map { it.id }.toSet() }
    var query by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<User>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    var following by remember(state.accountId) { mutableStateOf<List<User>>(emptyList()) }
    var loadingFollowing by remember(state.accountId) { mutableStateOf(false) }
    var followingError by remember(state.accountId) { mutableStateOf<String?>(null) }

    LaunchedEffect(state.accountId) {
        if (!state.loggedIn) return@LaunchedEffect
        loadingFollowing = true
        followingError = null
        try {
            following = model.loadMyFollowing()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            followingError = model.safeError(error)
        } finally {
            loadingFollowing = false
        }
    }

    LaunchedEffect(query, state.accountId) {
        val trimmed = query.trim().removePrefix("@")
        if (trimmed.isBlank()) {
            searchResults = emptyList()
            searching = false
            searchError = null
            return@LaunchedEffect
        }
        searching = true
        searchError = null
        delay(350)
        try {
            searchResults = model.suggestedUsers(trimmed)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            searchError = model.safeError(error)
        } finally {
            searching = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = LocalHeaderInset.current + 12.dp,
            bottom = 32.dp,
        ),
    ) {
        item(key = "search-box") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text("搜索博主昵称或 @用户名添加") },
                leadingIcon = { Glyph("search_rounded", size = 20) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = hapticClick { query = "" }) {
                            Glyph("close_rounded", "清空搜索", size = 18)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
        }
        if (query.trim().isNotEmpty()) {
            item(key = "search-header") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "搜索结果",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = flutterWeight(700),
                    )
                    if (searching) FlutterProgress(Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }
            searchError?.let { message ->
                item(key = "search-error") {
                    Text(
                        message,
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            items(searchResults, key = { "search:${it.id}" }) { user ->
                SpecialCandidateRow(
                    user = user,
                    marked = user.id in specialIds,
                    isSelf = user.id == state.accountId,
                    onOpen = { model.openUser(user) },
                    onToggle = { model.toggleSpecialFollowing(user) },
                )
            }
            if (!searching && searchError == null && searchResults.isEmpty()) {
                item(key = "search-empty") {
                    Text(
                        "未找到匹配的用户",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        item(key = "marked-header") {
            Text(
                "已标记（${specialUsers.size}）",
                Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = flutterWeight(700),
            )
        }
        if (specialUsers.isEmpty()) {
            item(key = "marked-empty") {
                Text(
                    "暂未标记任何特别关注博主，可在上方搜索或从下方「正在关注」中点亮星标。",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else {
            items(specialUsers, key = { "marked:${it.id}" }) { user ->
                SpecialCandidateRow(
                    user = user,
                    marked = true,
                    isSelf = false,
                    onOpen = { model.openUser(user) },
                    onToggle = { model.toggleSpecialFollowing(user) },
                )
            }
        }

        item(key = "following-header") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "从正在关注添加",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = flutterWeight(700),
                )
                if (loadingFollowing) FlutterProgress(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }
        followingError?.let { message ->
            item(key = "following-error") {
                Text(
                    message,
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        val candidates = following.filterNot { it.id in specialIds }
        items(candidates, key = { "following:${it.id}" }) { user ->
            SpecialCandidateRow(
                user = user,
                marked = false,
                isSelf = user.id == state.accountId,
                onOpen = { model.openUser(user) },
                onToggle = { model.toggleSpecialFollowing(user) },
            )
        }
        if (!loadingFollowing && followingError == null && candidates.isEmpty() && following.isEmpty()) {
            item(key = "following-empty") {
                Text(
                    "暂未获取到正在关注的账号，可在上方搜索添加。",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SpecialCandidateRow(
    user: User,
    marked: Boolean,
    isSelf: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .hapticClickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(user, 40)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    user.name,
                    Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = flutterTileTitle(),
                )
                if (user.verified) {
                    Spacer(Modifier.width(4.dp))
                    Glyph("verified", "已认证", size = 14, color = colors.primary)
                }
            }
            Text(
                "@${user.handle}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = flutterTileSubtitle(),
            )
        }
        if (!isSelf) {
            IconButton(onClick = hapticClick(onToggle)) {
                Glyph(
                    if (marked) "star_rounded" else "star_border_rounded",
                    if (marked) "取消特别关注" else "加入特别关注",
                    size = 24,
                    color = if (marked) colors.primary else colors.onSurfaceVariant,
                )
            }
        }
    }
}
