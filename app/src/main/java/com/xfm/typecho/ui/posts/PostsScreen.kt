package com.xfm.typecho.ui.posts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.xfm.typecho.data.SiteStore
import com.xfm.typecho.data.TypechoApi
import com.xfm.typecho.data.model.Post
import com.xfm.typecho.data.model.PostStatus
import com.xfm.typecho.data.model.Site
import com.xfm.typecho.util.Formats
import com.xfm.typecho.util.friendlyMessage
import com.xfm.typecho.util.openInBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PostsViewModel(
    private val api: TypechoApi,
    private val store: SiteStore,
    private val siteId: String
) : ViewModel() {

    enum class LoadMode { FULL, REFRESH, SILENT }

    data class UiState(
        val site: Site? = null,
        val loading: Boolean = true,
        val refreshing: Boolean = false,
        val loaded: Boolean = false,
        val posts: List<Post> = emptyList(),
        val error: String? = null,
        val query: String = "",
        val filter: String = FILTER_ALL
    ) {
        val filtered: List<Post>
            get() {
                val q = query.trim()
                return posts.filter { p ->
                    val hitFilter = filter == FILTER_ALL || p.status == filter
                    val hitQuery = q.isEmpty() ||
                        p.title.contains(q, ignoreCase = true) ||
                        p.tags.any { it.contains(q, ignoreCase = true) } ||
                        p.categories.any { it.contains(q, ignoreCase = true) }
                    hitFilter && hitQuery
                }
            }

        fun countOf(status: String): Int = posts.count { it.status == status }
    }

    private val _state = MutableStateFlow(UiState(site = store.get(siteId)))
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        load(LoadMode.FULL)
    }

    fun load(mode: LoadMode = LoadMode.FULL) {
        // 静默刷新可被手动刷新打断；手动刷新之间去重，避免从编辑页返回时吞掉用户的刷新操作
        if (job?.isActive == true) {
            if (mode == LoadMode.SILENT) return
            job?.cancel()
        }
        val site = store.get(siteId)
        if (site == null) {
            _state.update {
                it.copy(site = null, loading = false, refreshing = false, error = "站点不存在或已被删除")
            }
            return
        }
        job = viewModelScope.launch {
            _state.update {
                when (mode) {
                    LoadMode.FULL -> it.copy(loading = true, error = null)
                    LoadMode.REFRESH -> it.copy(refreshing = true, error = null)
                    LoadMode.SILENT -> it.copy(error = null)
                }
            }
            try {
                val posts = api.getPosts(site, 100)
                    .sortedByDescending { p -> Formats.sortKey(p.dateCreated) }
                _state.update {
                    it.copy(
                        site = site,
                        posts = posts,
                        loading = false,
                        refreshing = false,
                        loaded = true,
                        error = null
                    )
                }
                store.touch(site.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        loaded = it.loaded || it.posts.isNotEmpty(),
                        error = e.friendlyMessage()
                    )
                }
            }
        }
    }

    fun setQuery(value: String) = _state.update { it.copy(query = value) }
    fun setFilter(value: String) = _state.update { it.copy(filter = value) }

    fun deletePost(postId: String, onResult: (Boolean, String) -> Unit) {
        val site = store.get(siteId)
        if (site == null) {
            onResult(false, "站点不存在或已被删除")
            return
        }
        viewModelScope.launch {
            try {
                api.deletePost(site, postId)
                _state.update { s -> s.copy(posts = s.posts.filterNot { it.id == postId }) }
                onResult(true, "文章已删除")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onResult(false, e.friendlyMessage())
            }
        }
    }

    companion object {
        const val FILTER_ALL = "all"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostsScreen(
    vm: PostsViewModel,
    onBack: () -> Unit,
    onOpenPost: (Post) -> Unit,
    onEditPost: (Post) -> Unit,
    onNewPost: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Post?>(null) }
    val searchFocus = remember { FocusRequester() }

    LaunchedEffect(searching) {
        if (searching) runCatching { searchFocus.requestFocus() }
    }

    // 从详情 / 编辑器返回时静默刷新列表
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (vm.state.value.loaded) vm.load(PostsViewModel.LoadMode.SILENT)
    }

    // 搜索状态下按返回键先退出搜索
    BackHandler(enabled = searching) {
        vm.setQuery("")
        searching = false
    }

    Scaffold(
        topBar = {
            if (searching) {
                TopAppBar(
                    title = {
                        TextField(
                            value = state.query,
                            onValueChange = vm::setQuery,
                            placeholder = { Text("搜索标题、标签或分类") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(searchFocus)
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            vm.setQuery("")
                            searching = false
                        }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "退出搜索")
                        }
                    },
                    actions = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清空")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = state.site?.name?.ifBlank { "文章" } ?: "文章",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (state.loaded) {
                                Text(
                                    text = "${state.posts.size} 篇文章",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Rounded.Search, contentDescription = "搜索")
                        }
                        IconButton(onClick = { vm.load(PostsViewModel.LoadMode.REFRESH) }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
            }
        },
        floatingActionButton = {
            if (!searching) {
                ExtendedFloatingActionButton(
                    onClick = onNewPost,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text("写文章") }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading && state.posts.isEmpty() -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                state.error != null && state.posts.isEmpty() -> {
                    ErrorState(
                        message = state.error ?: "加载失败",
                        onRetry = { vm.load(PostsViewModel.LoadMode.FULL) }
                    )
                }

                else -> {
                    Column(Modifier.fillMaxSize()) {
                        FilterRow(
                            filter = state.filter,
                            total = state.posts.size,
                            countOf = state::countOf,
                            onSelect = vm::setFilter
                        )
                        if (state.error != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = state.error ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { vm.load(PostsViewModel.LoadMode.REFRESH) }) {
                                        Text("重试")
                                    }
                                }
                            }
                        }
                        PullToRefreshBox(
                            isRefreshing = state.refreshing,
                            onRefresh = { vm.load(PostsViewModel.LoadMode.REFRESH) },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            val posts = state.filtered
                            if (posts.isEmpty()) {
                                EmptyPosts(
                                    hasQuery = state.query.isNotBlank(),
                                    hasFilter = state.filter != PostsViewModel.FILTER_ALL,
                                    onClear = {
                                        vm.setQuery("")
                                        vm.setFilter(PostsViewModel.FILTER_ALL)
                                    }
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(posts, key = { it.id }) { post ->
                                        PostCard(
                                            post = post,
                                            onClick = { onOpenPost(post) },
                                            onEdit = { onEditPost(post) },
                                            onOpenBrowser = {
                                                val url = post.link.ifBlank { state.site?.siteUrl.orEmpty() }
                                                if (!openInBrowser(context, url)) {
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar("没有可以打开链接的浏览器")
                                                    }
                                                }
                                            },
                                            onDelete = { deleteTarget = post }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { post ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除文章") },
            text = { Text("确定删除「${post.title}」吗？删除后无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    vm.deletePost(post.id) { ok, message ->
                        scope.launch { snackbarHostState.showSnackbar(message) }
                        if (!ok) vm.load(PostsViewModel.LoadMode.SILENT)
                    }
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}

private val FILTER_OPTIONS = listOf(
    PostsViewModel.FILTER_ALL to "全部",
    PostStatus.PUBLISH to "已发布",
    PostStatus.DRAFT to "草稿",
    PostStatus.PRIVATE to "私密",
    PostStatus.PENDING to "待审核"
)

@Composable
private fun FilterRow(
    filter: String,
    total: Int,
    countOf: (String) -> Int,
    onSelect: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(FILTER_OPTIONS, key = { it.first }) { (value, label) ->
            val count = if (value == PostsViewModel.FILTER_ALL) total else countOf(value)
            FilterChip(
                selected = filter == value,
                onClick = { onSelect(value) },
                label = { Text(if (count > 0) "$label $count" else label) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostCard(
    post: Post,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onOpenBrowser: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(status = post.status)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = Formats.formatDate(post.dateCreated),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "更多操作",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("编辑") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onEdit()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("在浏览器打开") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenBrowser()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("删除") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = post.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp)
            )
            val summary = remember(post.content) { Formats.plainSummary(post.content) }
            if (summary.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            if (post.categories.isNotEmpty() || post.tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                val meta = buildList {
                    addAll(post.categories.map { "#$it" })
                    addAll(post.tags.map { it })
                }.joinToString("  ·  ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}

@Composable
fun StatusBadge(status: String, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        PostStatus.PUBLISH -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        PostStatus.DRAFT -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        PostStatus.PRIVATE -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        PostStatus.PENDING -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Text(
            text = PostStatus.label(status),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun EmptyPosts(hasQuery: Boolean, hasFilter: Boolean, onClear: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (hasQuery || hasFilter) "没有符合条件的文章" else "还没有文章",
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (hasQuery || hasFilter) "换个关键词或筛选条件试试" else "点击右下角「写文章」发布第一篇内容",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (hasQuery || hasFilter) {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onClear) { Text("清除筛选") }
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("加载失败", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onRetry) { Text("重试") }
    }
}
