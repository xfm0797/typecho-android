package com.xfm.typecho.ui.detail

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.xfm.typecho.data.SiteStore
import com.xfm.typecho.data.TypechoApi
import com.xfm.typecho.data.model.Post
import com.xfm.typecho.data.model.Site
import com.xfm.typecho.ui.posts.StatusBadge
import com.xfm.typecho.util.Formats
import com.xfm.typecho.util.Markdown
import com.xfm.typecho.util.friendlyMessage
import com.xfm.typecho.util.openInBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PostDetailViewModel(
    private val api: TypechoApi,
    private val store: SiteStore,
    private val siteId: String,
    private val postId: String,
    private val knownStatus: String? = null
) : ViewModel() {

    private var job: Job? = null

    data class UiState(
        val loading: Boolean = true,
        val refreshing: Boolean = false,
        val post: Post? = null,
        val site: Site? = null,
        val error: String? = null,
        val deleting: Boolean = false,
        val deleted: Boolean = false,
        val message: String? = null
    )

    private val _state = MutableStateFlow(UiState(site = store.get(siteId)))
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() = fetch(showLoading = true, silent = false)

    /** 从编辑页返回后的静默刷新；同样要用列表接口交叉核验状态，避免 1.2.x 草稿被显示成已发布。 */
    fun reload() = fetch(showLoading = false, silent = true)

    private fun fetch(showLoading: Boolean, silent: Boolean): Job? {
        val current = _state.value
        if (current.deleting || current.deleted) return null
        val site = store.get(siteId)
        if (site == null) {
            _state.update {
                it.copy(
                    loading = false,
                    refreshing = false,
                    error = if (silent) it.error else "站点不存在或已被删除",
                    message = if (silent) "站点不存在或已被删除" else it.message
                )
            }
            return null
        }
        job?.cancel()
        job = viewModelScope.launch {
            if (showLoading) _state.update { it.copy(loading = true, error = null) }
            else _state.update { it.copy(refreshing = true) }
            try {
                val post = api.getPost(site, postId)
                val hint = knownStatus ?: _state.value.post?.status
                val status = api.resolveStatus(site, postId, post.status, hint)
                val resolved = if (status == post.status) post else post.copy(status = status)
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        post = resolved,
                        site = site,
                        error = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    if (silent) {
                        it.copy(refreshing = false, message = "刷新失败：${e.friendlyMessage()}")
                    } else {
                        it.copy(loading = false, refreshing = false, error = e.friendlyMessage())
                    }
                }
            }
        }
        return job
    }

    fun delete() {
        val site = store.get(siteId)
        if (site == null) {
            _state.update { it.copy(message = "站点不存在或已被删除") }
            return
        }
        if (_state.value.deleting) return
        viewModelScope.launch {
            _state.update { it.copy(deleting = true) }
            try {
                api.deletePost(site, postId)
                _state.update { it.copy(deleting = false, deleted = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(deleting = false, message = "删除失败：${e.friendlyMessage()}") }
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostDetailScreen(
    vm: PostDetailViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDeleted: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(state.deleted) {
        if (state.deleted) onDeleted()
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (vm.state.value.post != null) vm.reload()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("文章详情", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    val post = state.post
                    if (post != null) {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Rounded.Edit, contentDescription = "编辑")
                        }
                        IconButton(onClick = {
                            val url = post.link.ifBlank { state.site?.siteUrl.orEmpty() }
                            if (!openInBrowser(context, url)) {
                                scope.launch { snackbarHostState.showSnackbar("没有可以打开链接的浏览器") }
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "在浏览器打开")
                        }
                        IconButton(onClick = { confirmDelete = true }, enabled = !state.deleting) {
                            if (state.deleting) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Delete, contentDescription = "删除")
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            val post = state.post
            when {
                state.loading && post == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                state.error != null && post == null -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("加载失败", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = state.error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(16.dp))
                        TextButton(onClick = { vm.load() }) { Text("重试") }
                    }
                }

                post != null -> {
                    val site = state.site
                    val html = remember(post.content, site?.markdown, darkTheme) {
                        wrapHtmlBody(
                            content = post.content,
                            markdownMode = site?.markdown ?: true,
                            dark = darkTheme
                        )
                    }
                    val baseUrl = site?.siteUrl?.trimEnd('/')?.plus("/") ?: "about:blank"
                    Column(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp)
                        ) {
                            Text(
                                text = post.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusBadge(post.status)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = Formats.formatDate(post.dateCreated) +
                                        if (post.author.isNotBlank()) " · ${post.author}" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (post.categories.isNotEmpty() || post.tags.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = (post.categories.map { "#$it" } + post.tags).joinToString("  ·  "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider()
                        WebViewContent(
                            html = html,
                            baseUrl = baseUrl,
                            modifier = Modifier.fillMaxWidth().weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除文章") },
            text = { Text("确定删除「${state.post?.title.orEmpty()}」吗？删除后无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete()
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun WebViewContent(html: String, baseUrl: String, modifier: Modifier = Modifier) {
    val currentBaseUrl = rememberUpdatedState(baseUrl)
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                settings.javaScriptEnabled = false
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                // https 文章中引用的 http 图片允许加载（与 manifest 允许明文流量保持一致）
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val uri = request.url
                        return when (uri.scheme?.lowercase()) {
                            "http", "https" -> {
                                // 同页锚点（#xxx）交给 WebView 自己滚动，其余链接交给系统浏览器
                                val base = currentBaseUrl.value.substringBefore('#').trimEnd('/')
                                val target = uri.toString().substringBefore('#').trimEnd('/')
                                if (uri.fragment != null && target == base) {
                                    false
                                } else {
                                    openExternal(view.context, uri.toString())
                                    true
                                }
                            }
                            "mailto", "tel" -> {
                                openExternal(view.context, uri.toString())
                                true
                            }
                            // 明确拦截 javascript:、file:、intent:、content: 等其它协议
                            else -> true
                        }
                    }
                }
            }
        },
        update = { webView ->
            val key = baseUrl + "\u0000" + html
            if (webView.tag != key) {
                webView.tag = key
                webView.loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
    )
}

private fun openExternal(context: Context, url: String): Boolean = try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    true
} catch (e: Exception) {
    false
}

private fun wrapHtmlBody(content: String, markdownMode: Boolean, dark: Boolean): String {
    val body = Markdown.renderBody(content, markdownMode)
    val bg = if (dark) "#131318" else "#FBF8FF"
    val fg = if (dark) "#E4E1E9" else "#1B1B21"
    val muted = if (dark) "#A9A8B3" else "#5C5D66"
    val link = if (dark) "#B4C5FF" else "#2F5BEA"
    val codeBg = if (dark) "#26262E" else "#EFEDF5"
    val border = if (dark) "#3A3A44" else "#DAD9E3"
    val css = """
        *{box-sizing:border-box}
        body{margin:0;padding:12px 20px 32px;background:$bg;color:$fg;
          font-family:-apple-system,"Noto Sans CJK SC","PingFang SC","Microsoft YaHei",sans-serif;
          font-size:16px;line-height:1.75;word-wrap:break-word;overflow-wrap:anywhere;-webkit-text-size-adjust:100%}
        h1{font-size:1.6em;margin:1.1em 0 .5em;line-height:1.35}
        h2{font-size:1.35em;margin:1.1em 0 .5em;line-height:1.4}
        h3{font-size:1.15em;margin:1em 0 .4em}
        h4,h5,h6{font-size:1em;margin:1em 0 .4em}
        p{margin:.75em 0}
        a{color:$link;text-decoration:none}
        img{max-width:100%;height:auto;border-radius:8px;display:block;margin:8px auto}
        pre{background:$codeBg;padding:12px 14px;border-radius:10px;overflow-x:auto;
          font-size:13.5px;line-height:1.55;white-space:pre}
        code{font-family:"JetBrains Mono","Roboto Mono",monospace;font-size:.92em}
        :not(pre)>code{background:$codeBg;padding:2px 5px;border-radius:5px}
        blockquote{margin:.8em 0;padding:2px 14px;border-left:3px solid $link;color:$muted}
        blockquote p{margin:.5em 0}
        ul,ol{padding-left:1.5em;margin:.7em 0}
        li{margin:.25em 0}
        hr{border:none;border-top:1px solid $border;margin:20px 0}
        .table-wrap{overflow-x:auto;margin:12px 0}
        table{border-collapse:collapse;width:100%;font-size:.92em}
        th,td{border:1px solid $border;padding:6px 10px;text-align:left;vertical-align:top}
        th{background:$codeBg;font-weight:600}
        del{color:$muted}
    """.trimIndent()
    return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
        "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">" +
        "<style>$css</style></head><body>$body</body></html>"
}
