package com.xfm.typecho.ui.sites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.xfm.typecho.data.SiteStore
import com.xfm.typecho.data.TypechoApi
import com.xfm.typecho.data.model.Site
import com.xfm.typecho.util.friendlyMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SiteEditViewModel(
    private val store: SiteStore,
    private val api: TypechoApi,
    private val siteId: String?
) : ViewModel() {

    data class UiState(
        val name: String = "",
        val url: String = "",
        val username: String = "",
        val password: String = "",
        val markdown: Boolean = true,
        val showPassword: Boolean = false,
        val submitting: Boolean = false,
        val error: String? = null,
        val saved: Boolean = false,
        val isEdit: Boolean = false
    )

    private val _state = MutableStateFlow(UiState(isEdit = siteId != null))
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        val existing = siteId?.let { store.get(it) }
        if (existing != null) {
            _state.value = UiState(
                name = existing.name,
                url = existing.siteUrl,
                username = existing.username,
                password = existing.password,
                markdown = existing.markdown,
                isEdit = true
            )
        } else if (siteId != null) {
            _state.value = UiState(isEdit = true, error = "站点不存在或已被删除")
        }
    }

    fun onName(value: String) = _state.update { it.copy(name = value, error = null) }
    fun onUrl(value: String) = _state.update { it.copy(url = value, error = null) }
    fun onUsername(value: String) = _state.update { it.copy(username = value, error = null) }
    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }
    fun onMarkdown(value: Boolean) = _state.update { it.copy(markdown = value) }
    fun toggleShowPassword() = _state.update { it.copy(showPassword = !it.showPassword) }

    fun submit() {
        val s = _state.value
        if (s.submitting) return
        val existing = siteId?.let { store.get(it) }
        if (siteId != null && existing == null) {
            _state.update { it.copy(error = "站点不存在或已被删除") }
            return
        }
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            try {
                val input = s.url.trim()
                val discovered = if (existing != null && isSameSite(input, existing)) {
                    // 编辑已有站点且地址未变：沿用原来的接口地址（支持自定义 XML-RPC 路径），只校验账号密码
                    val blogs = api.getUsersBlogs(existing.endpoint, s.username.trim(), s.password)
                    val blog = blogs.firstOrNull()
                    com.xfm.typecho.data.model.DiscoveredBlog(
                        name = (blog?.blogName ?: existing.name).ifBlank { existing.name },
                        siteUrl = existing.siteUrl,
                        endpoint = existing.endpoint
                    )
                } else {
                    api.discover(input, s.username.trim(), s.password)
                }
                val site = Site(
                    id = existing?.id ?: store.newId(),
                    name = s.name.trim().ifBlank { discovered.name },
                    siteUrl = discovered.siteUrl,
                    endpoint = discovered.endpoint,
                    username = s.username.trim(),
                    password = s.password,
                    markdown = s.markdown,
                    lastUsedAt = System.currentTimeMillis()
                )
                store.upsert(site)
                _state.update { it.copy(submitting = false, saved = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(submitting = false, error = e.friendlyMessage()) }
            }
        }
    }

    private fun isSameSite(input: String, existing: Site): Boolean {
        val normalized = input.trimEnd('/')
        return normalized.equals(existing.siteUrl.trimEnd('/'), ignoreCase = true) ||
            normalized.equals(existing.endpoint.trimEnd('/'), ignoreCase = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteEditScreen(vm: SiteEditViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    LaunchedEffect(state.saved) {
        if (state.saved) onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.isEdit) "编辑站点" else "添加站点", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(14.dp)) {
                    Icon(
                        Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "填写站点地址与后台账号，客户端会自动探测 XML-RPC 接口地址。请确认博客「设置 → 基本 → XML-RPC 接口」已开启。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            OutlinedTextField(
                value = state.name,
                onValueChange = vm::onName,
                label = { Text("站点名称（选填）") },
                placeholder = { Text("留空则使用博客标题") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.url,
                onValueChange = vm::onUrl,
                label = { Text("站点地址") },
                placeholder = { Text("https://example.com") },
                supportingText = { Text("可只填域名，也可填写完整的 xmlrpc 地址") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.username,
                onValueChange = vm::onUsername,
                label = { Text("用户名") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.password,
                onValueChange = vm::onPassword,
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = if (state.showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = vm::toggleShowPassword) {
                        Icon(
                            if (state.showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (state.showPassword) "隐藏密码" else "显示密码"
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    focusManager.clearFocus()
                    vm.submit()
                }),
                modifier = Modifier.fillMaxWidth()
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Markdown 模式", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "按 Markdown 读写文章。写入时会自动附带 Markdown 标记，兼容 Typecho 1.2.x / 1.3.x，无需手动开启 XML-RPC Markdown；关闭后按 HTML 原样提交。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = state.markdown, onCheckedChange = vm::onMarkdown)
                }
            }

            state.error?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(2.dp))

            Button(
                onClick = {
                    focusManager.clearFocus()
                    vm.submit()
                },
                enabled = !state.submitting,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                if (state.submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("正在连接…")
                } else {
                    Text("测试连接并保存", fontWeight = FontWeight.Medium)
                }
            }

            Text(
                "账号至少需要「贡献者」权限；编辑、删除文章需要「编辑」及以上权限。密码使用系统密钥库加密后保存在本机。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
