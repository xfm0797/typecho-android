package com.xfm.typecho.ui.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xfm.typecho.data.model.PostStatus
import com.xfm.typecho.util.friendlyMessage
import kotlinx.coroutines.launch

private data class ToolAction(
    val label: String,
    val prefix: String,
    val suffix: String,
    val placeholder: String
)

private val TOOL_ACTIONS = listOf(
    ToolAction("H2", "## ", "", "标题"),
    ToolAction("粗体", "**", "**", "粗体文字"),
    ToolAction("斜体", "*", "*", "斜体文字"),
    ToolAction("列表", "- ", "", "列表项"),
    ToolAction("引用", "> ", "", "引用内容"),
    ToolAction("代码", "\n```\n", "\n```\n", "代码"),
    ToolAction("链接", "[", "](https://)", "链接文字"),
    ToolAction("分割线", "\n<!--more-->\n", "", "")
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    vm: EditorViewModel,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // 正文的 TextFieldValue 放在界面层，用于维护光标 / 选区；文本内容同步回 ViewModel
    var bodyValue by remember { mutableStateOf(TextFieldValue("")) }
    var syncedVersion by remember { mutableIntStateOf(-1) }
    var showExitConfirm by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.uploadImage(uri)
    }

    LaunchedEffect(state.contentVersion) {
        if (syncedVersion != state.contentVersion) {
            syncedVersion = state.contentVersion
            bodyValue = TextFieldValue(state.content)
        }
    }
    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    LaunchedEffect(state.uploadedUrl) {
        state.uploadedUrl?.let { url ->
            bodyValue = insertRaw(bodyValue, "![图片]($url)")
            vm.onContentChange(bodyValue.text)
            vm.consumeUploadedUrl()
        }
    }

    fun handleBack() {
        focusManager.clearFocus()
        when {
            state.saving -> scope.launch { snackbarHostState.showSnackbar("正在保存，请稍候") }
            state.uploading -> scope.launch { snackbarHostState.showSnackbar("图片上传中，请稍候") }
            state.dirty && !state.saved -> showExitConfirm = true
            else -> onBack()
        }
    }

    BackHandler { handleBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (state.isEdit) "编辑文章" else "新建文章",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { handleBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (!state.saving) {
                        TextButton(
                            onClick = {
                                focusManager.clearFocus()
                                vm.save()
                            },
                            enabled = !state.uploading
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("保存")
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("保存中", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loadError != null && state.contentVersion == 0 && (state.isEdit || state.site == null) -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            if (state.site == null) "无法打开编辑器" else "文章加载失败",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = state.loadError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(16.dp))
                        TextButton(onClick = { vm.retryLoad() }) { Text("重试") }
                    }
                }

                state.loadingPost -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (state.uploading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .imePadding()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp)
                                .padding(top = 4.dp, bottom = 40.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = state.title,
                                onValueChange = vm::onTitleChange,
                                placeholder = { Text("请输入标题") },
                                textStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                                singleLine = true,
                                enabled = !state.saving,
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (state.site?.markdown == false) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Rounded.Info,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "该站点未启用 Markdown 模式，正文按 HTML 保存与显示。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }

                            // Markdown 工具条
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(TOOL_ACTIONS) { action ->
                                    AssistChip(
                                        onClick = {
                                            bodyValue = insertMarkdown(
                                                bodyValue, action.prefix, action.suffix, action.placeholder
                                            )
                                            vm.onContentChange(bodyValue.text)
                                        },
                                        enabled = !state.saving && !state.uploading,
                                        label = { Text(action.label) }
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = { imagePicker.launch("image/*") },
                                        enabled = !state.saving && !state.uploading,
                                        label = { Text(if (state.uploading) "上传中…" else "图片") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.Image,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = bodyValue,
                                onValueChange = {
                                    bodyValue = it
                                    vm.onContentChange(it.text)
                                },
                                placeholder = {
                                    Text(if (state.site?.markdown != false) "开始用 Markdown 写作…" else "开始写作…")
                                },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
                                enabled = !state.saving && !state.uploading
                            )

                            // 分类
                            SectionHeader("分类")
                            when {
                                state.categoriesLoading -> {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                state.categoriesError != null -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "分类加载失败：${state.categoriesError}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { vm.loadCategories() }, enabled = !state.saving) { Text("重试") }
                                    }
                                }
                            }
                            val categoryNames = remember(state.categories, state.selectedCategories) {
                                (state.categories.map { it.name } + state.selectedCategories).distinct()
                            }
                            if (categoryNames.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    categoryNames.forEach { name ->
                                        FilterChip(
                                            selected = name in state.selectedCategories,
                                            onClick = { vm.toggleCategory(name) },
                                            enabled = !state.saving,
                                            label = { Text(name) }
                                        )
                                    }
                                }
                            } else if (!state.categoriesLoading && state.categoriesError == null) {
                                Text(
                                    "站点暂无分类，可先在 Typecho 后台创建",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            OutlinedTextField(
                                value = state.tagsText,
                                onValueChange = vm::onTagsChange,
                                label = { Text("标签") },
                                placeholder = { Text("用逗号分隔，如：Android, Typecho") },
                                supportingText = { Text("多个标签用逗号分隔") },
                                singleLine = true,
                                enabled = !state.saving,
                                modifier = Modifier.fillMaxWidth()
                            )

                            // 发布设置
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("发布设置", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "文章状态",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        PostStatus.editable.forEach { status ->
                                            FilterChip(
                                                selected = state.status == status,
                                                onClick = { vm.onStatusChange(status) },
                                                enabled = !state.saving,
                                                label = { Text(PostStatus.label(status)) }
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = state.slug,
                                        onValueChange = vm::onSlugChange,
                                        label = { Text("Slug（选填）") },
                                        placeholder = { Text("文章短链接，留空自动生成") },
                                        singleLine = true,
                                        enabled = !state.saving,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    SwitchRow(
                                        title = "允许评论",
                                        checked = state.allowComments,
                                        enabled = !state.saving,
                                        onCheckedChange = vm::onAllowCommentsChange
                                    )
                                    SwitchRow(
                                        title = "允许引用",
                                        checked = state.allowPings,
                                        enabled = !state.saving,
                                        onCheckedChange = vm::onAllowPingsChange
                                    )
                                }
                            }

                            Spacer(Modifier.height(4.dp))

                            Button(
                                onClick = {
                                    focusManager.clearFocus()
                                    vm.save()
                                },
                                enabled = !state.saving && !state.uploading,
                                modifier = Modifier.fillMaxWidth().height(52.dp)
                            ) {
                                if (state.saving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text("正在保存…")
                                } else {
                                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(saveLabel(state.isEdit, state.status), fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("放弃修改？") },
            text = { Text("当前修改尚未保存，返回后将丢失。") },
            confirmButton = {
                TextButton(onClick = {
                    showExitConfirm = false
                    onBack()
                }) {
                    Text("放弃", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) { Text("继续编辑") }
            }
        )
    }
}

private fun saveLabel(isEdit: Boolean, status: String): String = when {
    isEdit -> if (status == PostStatus.PUBLISH) "保存修改" else "保存为「${PostStatus.label(status)}」"
    status == PostStatus.PUBLISH -> "发布文章"
    status == PostStatus.DRAFT -> "保存草稿"
    else -> "保存为「${PostStatus.label(status)}」"
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

/** 在光标 / 选区处插入 Markdown 片段，返回新的文本与光标位置。 */
internal fun insertMarkdown(value: TextFieldValue, prefix: String, suffix: String, placeholder: String): TextFieldValue {
    val text = value.text
    val start = value.selection.min.coerceIn(0, text.length)
    val end = value.selection.max.coerceIn(start, text.length)
    val selected = text.substring(start, end)
    val inner = selected.ifEmpty { placeholder }
    val inserted = prefix + inner + suffix
    val newText = text.replaceRange(start, end, inserted)
    val cursor = if (selected.isEmpty() && placeholder.isNotEmpty() && suffix.isNotEmpty()) {
        start + prefix.length + inner.length
    } else {
        start + inserted.length
    }
    return TextFieldValue(newText, TextRange(cursor.coerceIn(0, newText.length)))
}

/** 替换选区为指定文本（用于插入分割线、图片等）。 */
internal fun insertRaw(value: TextFieldValue, snippet: String): TextFieldValue {
    val text = value.text
    val start = value.selection.min.coerceIn(0, text.length)
    val end = value.selection.max.coerceIn(start, text.length)
    val newText = text.replaceRange(start, end, snippet)
    return TextFieldValue(newText, TextRange((start + snippet.length).coerceIn(0, newText.length)))
}
