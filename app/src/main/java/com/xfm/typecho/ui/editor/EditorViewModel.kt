package com.xfm.typecho.ui.editor

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xfm.typecho.data.SiteStore
import com.xfm.typecho.data.TypechoApi
import com.xfm.typecho.data.TypechoException
import com.xfm.typecho.data.model.Category
import com.xfm.typecho.data.model.PostDraft
import com.xfm.typecho.data.model.PostStatus
import com.xfm.typecho.data.model.Site
import com.xfm.typecho.util.Formats
import com.xfm.typecho.util.friendlyMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EditorViewModel(
    private val api: TypechoApi,
    private val store: SiteStore,
    private val appContext: Context,
    private val siteId: String,
    private val postId: String?,
    private val knownStatus: String? = null
) : ViewModel() {

    data class UiState(
        val site: Site? = null,
        val isEdit: Boolean = false,
        val loadingPost: Boolean = false,
        val loadError: String? = null,
        val saving: Boolean = false,
        val uploading: Boolean = false,
        val title: String = "",
        val content: String = "",
        val categories: List<Category> = emptyList(),
        val categoriesLoading: Boolean = false,
        val categoriesError: String? = null,
        val selectedCategories: Set<String> = emptySet(),
        val tagsText: String = "",
        val slug: String = "",
        val status: String = PostStatus.PUBLISH,
        val allowComments: Boolean = true,
        val allowPings: Boolean = true,
        val dirty: Boolean = false,
        val contentVersion: Int = 0,
        val uploadedUrl: String? = null,
        val message: String? = null,
        val saved: Boolean = false
    )

    private val _state = MutableStateFlow(
        UiState(isEdit = postId != null, site = store.get(siteId))
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        if (_state.value.site == null) {
            _state.update { it.copy(loadError = "站点不存在或已被删除") }
        } else {
            loadCategories()
            if (postId != null) loadPost()
        }
    }

    fun retryLoad() {
        val fresh = store.get(siteId)
        if (fresh == null) {
            _state.update { it.copy(loadError = "站点不存在或已被删除") }
            return
        }
        _state.update { it.copy(site = fresh, loadError = null) }
        loadCategories()
        if (postId != null) loadPost()
    }

    private fun loadPost() {
        val site = _state.value.site ?: return
        val id = postId ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingPost = true, loadError = null) }
            try {
                val post = api.getPost(site, id)
                val status = api.resolveStatus(site, id, post.status, knownStatus)
                _state.update {
                    it.copy(
                        loadingPost = false,
                        loadError = null,
                        title = post.title,
                        content = post.content,
                        selectedCategories = post.categories.toSet(),
                        tagsText = post.tags.joinToString(", "),
                        slug = post.slug,
                        status = status,
                        allowComments = post.allowComments,
                        allowPings = post.allowPings,
                        contentVersion = it.contentVersion + 1,
                        dirty = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingPost = false, loadError = e.friendlyMessage()) }
            }
        }
    }

    fun loadCategories() {
        val site = _state.value.site ?: return
        viewModelScope.launch {
            _state.update { it.copy(categoriesLoading = true, categoriesError = null) }
            try {
                val categories = api.getCategories(site)
                _state.update { it.copy(categories = categories, categoriesLoading = false, categoriesError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(categoriesLoading = false, categoriesError = e.friendlyMessage()) }
            }
        }
    }

    fun onTitleChange(value: String) = _state.update { it.copy(title = value, dirty = true) }
    fun onContentChange(value: String) = _state.update { it.copy(content = value, dirty = true) }
    fun onTagsChange(value: String) = _state.update { it.copy(tagsText = value, dirty = true) }
    fun onSlugChange(value: String) = _state.update { it.copy(slug = value, dirty = true) }
    fun onStatusChange(value: String) = _state.update { it.copy(status = value, dirty = true) }
    fun onAllowCommentsChange(value: Boolean) = _state.update { it.copy(allowComments = value, dirty = true) }
    fun onAllowPingsChange(value: Boolean) = _state.update { it.copy(allowPings = value, dirty = true) }

    fun toggleCategory(name: String) = _state.update { s ->
        val next = if (name in s.selectedCategories) s.selectedCategories - name else s.selectedCategories + name
        s.copy(selectedCategories = next, dirty = true)
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
    fun consumeUploadedUrl() = _state.update { it.copy(uploadedUrl = null) }

    fun save() {
        val s = _state.value
        val site = s.site
        if (site == null) {
            _state.update { it.copy(message = "站点不存在或已被删除") }
            return
        }
        if (s.saving || s.uploading) return
        if (s.title.isBlank() && s.content.isBlank()) {
            _state.update { it.copy(message = "标题和正文不能同时为空") }
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val draft = PostDraft(
                    title = s.title.trim().ifBlank { "未命名文档" },
                    content = s.content,
                    categories = s.selectedCategories.toList(),
                    tags = s.tagsText.split(Regex("[,，\\n]")).map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                    slug = s.slug.trim(),
                    status = s.status,
                    allowComments = s.allowComments,
                    allowPings = s.allowPings
                )
                if (s.isEdit && postId != null) {
                    api.updatePost(site, postId, draft)
                } else {
                    api.createPost(site, draft)
                }
                _state.update { it.copy(saving = false, dirty = false, saved = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, message = "保存失败：${e.friendlyMessage()}") }
            }
        }
    }

    /** 选择图片后调用：读取字节并上传到 Typecho 媒体库，成功后通过 uploadedUrl 通知界面插入。 */
    fun uploadImage(uri: Uri) {
        val site = _state.value.site
        if (site == null) {
            _state.update { it.copy(message = "站点不存在或已被删除") }
            return
        }
        if (_state.value.uploading) return
        _state.update { it.copy(uploading = true) }
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    val resolver = appContext.contentResolver
                    resolver.openInputStream(uri)?.use { readLimited(it, MAX_IMAGE_BYTES) }
                        ?: throw TypechoException("无法读取所选图片")
                }
                if (bytes.isEmpty()) throw TypechoException("所选图片为空")
                val detectedMime = Formats.detectImageMime(bytes)
                    ?: throw TypechoException("所选文件不是支持的图片格式（JPEG / PNG / GIF / WebP / BMP）")
                val url = api.uploadMedia(site, buildFileName(detectedMime), detectedMime, bytes)
                val absolute = normalizeMediaUrl(url, site.siteUrl)
                _state.update { it.copy(uploading = false, uploadedUrl = absolute) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(uploading = false, message = "图片上传失败：${e.friendlyMessage()}") }
            }
        }
    }

    /** 流式读取并在超过上限时立即中止，避免大图一次性读入内存导致 OOM。 */
    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw TypechoException("图片超过 ${limit / 1024 / 1024} MB，请压缩后再上传")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun normalizeMediaUrl(url: String, siteUrl: String): String {
        val trimmed = url.trim()
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return trimmed
        if (trimmed.startsWith("//")) {
            val scheme = if (siteUrl.startsWith("http://", true)) "http:" else "https:"
            return scheme + trimmed
        }
        return siteUrl.trimEnd('/') + "/" + trimmed.trimStart('/')
    }

    private fun buildFileName(mime: String): String {
        val ext = when (mime.lowercase()) {
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/bmp" -> "bmp"
            else -> "jpg"
        }
        // 精确到毫秒并附加随机数，避免同一秒内多次上传互相覆盖
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return "img_${stamp}_${(1000..9999).random()}.$ext"
    }

    private companion object {
        const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
    }
}
