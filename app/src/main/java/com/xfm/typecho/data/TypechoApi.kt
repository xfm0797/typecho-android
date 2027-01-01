package com.xfm.typecho.data

import com.xfm.typecho.data.model.BlogInfo
import com.xfm.typecho.data.model.Category
import com.xfm.typecho.data.model.DiscoveredBlog
import com.xfm.typecho.data.model.Post
import com.xfm.typecho.data.model.PostDraft
import com.xfm.typecho.data.model.PostStatus
import com.xfm.typecho.data.model.Site
import com.xfm.typecho.data.net.XmlRpc
import com.xfm.typecho.data.net.XmlRpcFault
import com.xfm.typecho.data.net.XmlRpcParseException
import com.xfm.typecho.data.net.rpcBool
import com.xfm.typecho.data.net.rpcList
import com.xfm.typecho.data.net.rpcMap
import com.xfm.typecho.data.net.rpcNullableBool
import com.xfm.typecho.data.net.rpcString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class TypechoException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Typecho XML-RPC 客户端。
 *
 * 端点通常为 `https://站点/index.php/action/xmlrpc`（开启伪静态后可用 `/action/xmlrpc`）。
 * User-Agent 中携带 `plain-text`，让 Typecho 返回 Markdown 原文而不是渲染后的 HTML
 * （见 Typecho 服务端 XmlRpc::getPostExtended 的预留分支）。
 */
class TypechoApi(private val client: OkHttpClient = defaultClient()) {

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android) TypechoClient/1.0.3 (plain-text)"
        private const val MARKDOWN_MARKER = "<!--markdown-->"
        private val XMLRPC_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(150, TimeUnit.SECONDS)
            .build()
    }

    // ------------------------------------------------------------------ 基础调用

    suspend fun call(endpoint: String, method: String, vararg params: Any?): Any? =
        withContext(Dispatchers.IO) {
            val payload = XmlRpc.buildRequest(method, params.toList())
            val request = Request.Builder()
                .url(endpoint)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/xml")
                .post(payload.toRequestBody(XMLRPC_MEDIA_TYPE))
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val fault = runCatching { XmlRpc.parseResponse(text) }.exceptionOrNull() as? XmlRpcFault
                    if (fault != null) throw fault
                    throw TypechoException(httpErrorMessage(response.code, text))
                }
                try {
                    XmlRpc.parseResponse(text)
                } catch (e: XmlRpcFault) {
                    throw e
                } catch (e: XmlRpcParseException) {
                    throw TypechoException(parseFailureMessage(text), e)
                }
            }
        }

    // ------------------------------------------------------------------ 站点探测

    /**
     * 根据用户填写的站点地址自动探测可用的 XML-RPC 端点并验证账号密码。
     * 支持只填域名、填写子目录地址、或直接填写完整的 xmlrpc 地址。
     */
    suspend fun discover(rawUrl: String, username: String, password: String): DiscoveredBlog {
        val input = rawUrl.trim()
        if (input.isEmpty()) throw TypechoException("请输入站点地址")
        if (username.isBlank()) throw TypechoException("请输入用户名")
        if (password.isEmpty()) throw TypechoException("请输入密码")

        // 只接受 http/https；明确写了其它协议（如 ftp://、file://）时直接提示，避免拼出畸形地址
        val explicitScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").find(input)?.value?.removeSuffix("://")?.lowercase()
        if (explicitScheme != null && explicitScheme != "http" && explicitScheme != "https") {
            throw TypechoException("只支持 http:// 或 https:// 开头的站点地址")
        }
        val hasScheme = input.startsWith("http://", ignoreCase = true) || input.startsWith("https://", ignoreCase = true)
        val withScheme = if (hasScheme) input else "https://$input"
        val uri = try {
            URI(withScheme)
        } catch (e: Exception) {
            throw TypechoException("站点地址格式不正确")
        }
        val host = uri.host ?: throw TypechoException("站点地址格式不正确")
        if (host.isBlank()) throw TypechoException("站点地址格式不正确")
        val scheme = uri.scheme.lowercase()
        val portPart = when {
            uri.port > 0 && !(scheme == "http" && uri.port == 80) && !(scheme == "https" && uri.port == 443) -> ":${uri.port}"
            else -> ""
        }
        val origin = "$scheme://$host$portPart"
        var basePath = uri.path.orEmpty().trimEnd('/')
        if (basePath.endsWith("/index.php")) basePath = basePath.removeSuffix("/index.php")

        val candidates = LinkedHashSet<String>()
        val looksLikeEndpoint = input.contains("/xmlrpc", ignoreCase = true) || input.trimEnd('/').endsWith("/xmlrpc", ignoreCase = true)
        if (looksLikeEndpoint) {
            candidates.add(withScheme.trimEnd('/'))
            if (!hasScheme) {
                // 用户只填了域名 + 路径时，同样在 HTTPS 失败后回退 HTTP
                candidates.add("http://${input.trimStart('/').trimEnd('/')}")
            }
        } else {
            candidates.add("$origin$basePath/index.php/action/xmlrpc")
            candidates.add("$origin$basePath/action/xmlrpc")
            if (!hasScheme) {
                // 未指定协议时优先 HTTPS，失败后再尝试 HTTP（不少自建站点只有 HTTP）
                val httpOrigin = "http://$host$portPart"
                candidates.add("$httpOrigin$basePath/index.php/action/xmlrpc")
                candidates.add("$httpOrigin$basePath/action/xmlrpc")
            }
        }

        // 汇总多条候选的错误时，优先保留非网络类错误（例如 404 / fault），提示更有意义
        var bestError: Throwable? = null
        fun recordError(e: Throwable) {
            if (bestError == null || (bestError is IOException && e !is IOException)) bestError = e
        }
        for (candidate in candidates) {
            try {
                val blogs = getUsersBlogs(candidate, username, password)
                val blog = blogs.firstOrNull() ?: throw TypechoException("接口未返回任何博客信息")
                val fallbackSite = origin + basePath
                return DiscoveredBlog(
                    name = blog.blogName.ifBlank { host },
                    siteUrl = normalizeSiteUrl(blog.url.ifBlank { fallbackSite }),
                    endpoint = candidate
                )
            } catch (e: XmlRpcFault) {
                if (isAuthFault(e)) throw TypechoException(authMessage(e), e)
                recordError(e)
            } catch (e: TypechoException) {
                // HTTP 401/403 同样意味着认证失败，无需继续探测其它地址
                if (e.message.orEmpty().contains("认证失败")) throw e
                recordError(e)
            } catch (e: IOException) {
                recordError(e)
            }
        }
        throw bestError ?: TypechoException("无法连接到站点")
    }

    // ------------------------------------------------------------------ 账号与分类

    suspend fun getUsersBlogs(endpoint: String, username: String, password: String): List<BlogInfo> {
        val result = call(endpoint, "metaWeblog.getUsersBlogs", 1, username, password)
        return result.rpcList().map { item ->
            val m = item.rpcMap()
            BlogInfo(
                blogId = (m["blogid"] ?: m["blogId"] ?: 1).rpcString().ifBlank { "1" },
                blogName = m["blogName"].rpcString(),
                url = m["url"].rpcString(),
                xmlrpc = m["xmlrpc"].rpcString()
            )
        }
    }

    suspend fun getCategories(site: Site): List<Category> {
        val result = call(site.endpoint, "metaWeblog.getCategories", 1, site.username, site.password)
        return result.rpcList()
            .map { item ->
                val m = item.rpcMap()
                Category(
                    id = (m["categoryId"] ?: m["categoryid"] ?: m["id"]).rpcString(),
                    name = (m["categoryName"] ?: m["title"] ?: m["description"]).rpcString().trim()
                )
            }
            .filter { it.name.isNotEmpty() }
            .distinctBy { it.name }
    }

    // ------------------------------------------------------------------ 文章读写

    suspend fun getPosts(site: Site, count: Int = 100): List<Post> {
        val result = call(
            site.endpoint, "metaWeblog.getRecentPosts",
            1, site.username, site.password, count
        )
        return result.rpcList().map { parsePost(it.rpcMap()) }.filter { it.id.isNotEmpty() }
    }

    suspend fun getPost(site: Site, postId: String): Post {
        val result = call(
            site.endpoint, "metaWeblog.getPost",
            postId.toLongOrNull() ?: postId, site.username, site.password
        )
        return parsePost(result.rpcMap())
    }

    /**
     * 解析文章状态，消除 Typecho 1.2.x 的 `getPost` 状态误差。
     *
     * 1.2.x 草稿行的数据库状态为 `type=post_draft` + `status=publish`，`getRecentPosts`
     * 会返回 `draft`，`getPost` 却返回 `publish`。仅凭列表带入的 hint 直接覆盖为 draft
     * 又有另一面风险：如果文章已在 Web 后台发布，再把已发布文章误判成草稿并保存，会把文章改回草稿。
     * 因此只在「hint 为 draft 且 getPost 为 publish」这一冲突场景下，用 `getRecentPosts`
     * 的权威状态做核验；核验不到该文章时再退回 hint。
     */
    suspend fun resolveStatus(
        site: Site,
        postId: String,
        serverStatus: String,
        hintStatus: String?
    ): String {
        val resolved = PostStatus.resolveLoaded(serverStatus, hintStatus)
        if (resolved != PostStatus.DRAFT ||
            PostStatus.normalize(serverStatus) != PostStatus.PUBLISH ||
            hintStatus?.trim()?.lowercase() != PostStatus.DRAFT
        ) {
            return resolved
        }
        return try {
            getPosts(site, 100).firstOrNull { it.id == postId }?.status ?: PostStatus.DRAFT
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 核验失败时维持 hint，避免 1.2.x 草稿被误发布
            PostStatus.DRAFT
        }
    }

    suspend fun createPost(site: Site, draft: PostDraft): String {
        val publish = draft.status != PostStatus.DRAFT
        val result = call(
            site.endpoint, "metaWeblog.newPost",
            1, site.username, site.password, draft.copy(content = encodeContent(site, draft.content)).toRpcStruct(), publish
        )
        return result.rpcString()
    }

    suspend fun updatePost(site: Site, postId: String, draft: PostDraft): Boolean {
        val publish = draft.status != PostStatus.DRAFT
        val result = call(
            site.endpoint, "metaWeblog.editPost",
            postId.toLongOrNull() ?: postId, site.username, site.password,
            draft.copy(content = encodeContent(site, draft.content)).toRpcStruct(), publish
        )
        return result.rpcBool(default = true)
    }

    suspend fun deletePost(site: Site, postId: String): Boolean {
        // metaWeblog.deletePost 在 Typecho 中映射到 bloggerDeletePost(blogId, postId, username, password, publish)
        val result = call(
            site.endpoint, "metaWeblog.deletePost",
            1, postId.toLongOrNull() ?: postId, site.username, site.password, true
        )
        return result.rpcBool(default = true)
    }

    // ------------------------------------------------------------------ 媒体上传

    suspend fun uploadMedia(site: Site, fileName: String, mimeType: String, bytes: ByteArray): String {
        val data = mapOf(
            "name" to fileName,
            "type" to mimeType,
            "bits" to bytes,
            "overwrite" to true
        )
        val result = call(
            site.endpoint, "metaWeblog.newMediaObject",
            1, site.username, site.password, data
        )
        val map = result.rpcMap()
        val url = (map["url"] ?: map["file"]).rpcString()
        if (url.isBlank()) throw TypechoException("服务器未返回文件地址")
        return url
    }

    // ------------------------------------------------------------------ 解析辅助

    private fun parsePost(m: Map<String, Any?>): Post {
        val id = (m["postid"] ?: m["postId"] ?: m["post_id"] ?: m["id"]).rpcString()
        val description = stripMarkers(m["description"].rpcString())
        val more = stripMarkers(m["mt_text_more"].rpcString(), trimLeadingNewline = false)
        val content = if (more.isEmpty()) {
            description
        } else {
            val sep = if (description.isEmpty() || description.endsWith("\n")) "" else "\n"
            "$description$sep<!--more-->\n$more"
        }
        val categories = m["categories"].rpcList()
            .map { it.rpcString().trim() }
            .filter { it.isNotEmpty() }
        val tags = m["mt_keywords"].rpcString()
            .split(',', '，')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return Post(
            id = id,
            title = m["title"].rpcString().ifBlank { "（无标题）" },
            content = content,
            dateCreated = m["dateCreated"].rpcString(),
            categories = categories,
            tags = tags,
            slug = m["wp_slug"].rpcString(),
            status = PostStatus.normalize(m["post_status"].rpcString()),
            allowComments = m["mt_allow_comments"].rpcNullableBool() ?: true,
            allowPings = m["mt_allow_pings"].rpcNullableBool() ?: true,
            link = (m["link"] ?: m["permaLink"]).rpcString(),
            author = (m["wp_author_display_name"] ?: m["wp_author"] ?: m["author"]).rpcString()
        )
    }

    /**
     * 写入选修：Typecho 1.2.x 安装后默认关闭“在 XMLRPC 接口中使用 Markdown 语法”(xmlrpcMarkdown=0)，
     * 此时服务端不会给正文添加 `<!--markdown-->` 标记，文章会被当作 HTML 原样输出（`##`、`**` 等原样显示）。
     * 因此 Markdown 模式下由客户端自行附加标记；标记独占一行，即使服务端再附加一次也不会影响
     * HyperDown 的块级解析。
     */
    private fun encodeContent(site: Site, content: String): String {
        if (!site.markdown) return content
        // 统一去掉已有标记与紧随的换行，再补一个独占一行的标记，
        // 避免手写 `<!--markdown-->## 标题` 时整行被 HyperDown 当注释吞掉，也避免重复标记
        return "$MARKDOWN_MARKER\n${stripMarkers(content)}"
    }

    /**
     * 读取时去掉存储层的 `<!--markdown-->` 标记，兼容各版本服务端的处理差异：
     * - Typecho 1.2.x 开启 xmlrpcMarkdown：服务端先剥掉一层，客户端重复写入的标记仍会留下；
     * - Typecho 1.2.x 关闭 xmlrpcMarkdown：服务端剥掉标记后只留下客户端写入的换行；
     * - Typecho 1.3.x：服务端剥掉标记，正文不再带标记。
     *
     * 末尾再去掉一个开头换行，避免编辑一次多出一个空行。
     */
    private fun stripMarkers(text: String, trimLeadingNewline: Boolean = true): String {
        var result = text
        while (result.startsWith(MARKDOWN_MARKER)) {
            result = result.removePrefix(MARKDOWN_MARKER)
            if (trimLeadingNewline) result = result.removePrefix("\r\n").removePrefix("\n")
        }
        if (trimLeadingNewline) result = result.removePrefix("\r\n").removePrefix("\n")
        return result
    }

    private fun normalizeSiteUrl(url: String): String = url.trim().trimEnd('/')

    private fun isAuthFault(e: XmlRpcFault): Boolean {
        if (e.code == 401 || e.code == 403) return true
        val msg = e.message.orEmpty().lowercase()
        return msg.contains("登录") || msg.contains("密码") || msg.contains("权限") ||
            msg.contains("login") || msg.contains("password")
    }

    private fun authMessage(e: XmlRpcFault): String =
        "登录失败：${e.message?.takeIf { it.isNotBlank() } ?: "用户名或密码错误，或账号权限不足"}"

    private fun httpErrorMessage(code: Int, body: String): String = when (code) {
        401, 403 -> "认证失败（HTTP $code），请检查用户名和密码"
        404 -> "接口地址不存在（HTTP 404）：请确认站点已开启 XML-RPC 接口"
        in 500..599 -> "服务器内部错误（HTTP $code）"
        else -> "请求失败（HTTP $code）" + body.trim().take(120).takeIf { it.isNotEmpty() }?.let { "：$it" }.orEmpty()
    }

    private fun parseFailureMessage(body: String): String {
        val snippet = body.trim().replace(Regex("\\s+"), " ").take(160)
        val hint = if (body.contains("Deprecated", ignoreCase = true) || body.contains("<br", ignoreCase = true)) {
            "（站点可能未关闭 display_errors，PHP 警告混入了 XML 响应）"
        } else ""
        return "服务器返回了无法解析的内容$hint" + if (snippet.isNotEmpty()) "：$snippet" else ""
    }
}
