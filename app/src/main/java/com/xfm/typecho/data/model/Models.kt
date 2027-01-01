package com.xfm.typecho.data.model

/** 一个已保存的 Typecho 站点。password 在内存中为明文，落盘时由 SiteStore 加密。 */
data class Site(
    val id: String,
    val name: String,
    val siteUrl: String,
    val endpoint: String,
    val username: String,
    val password: String,
    val markdown: Boolean = true,
    val lastUsedAt: Long = 0L
)

/** metaWeblog.getUsersBlogs 返回的博客信息。 */
data class BlogInfo(
    val blogId: String,
    val blogName: String,
    val url: String,
    val xmlrpc: String = ""
)

/** Typecho 的 XML-RPC 使用 WordPress 风格的 post_status。 */
object PostStatus {
    const val PUBLISH = "publish"
    const val DRAFT = "draft"
    const val PRIVATE = "private"
    const val PENDING = "pending"

    val editable: List<String> = listOf(PUBLISH, DRAFT, PRIVATE, PENDING)

    fun label(status: String): String = when (status.lowercase()) {
        PUBLISH -> "已发布"
        DRAFT -> "草稿"
        PRIVATE -> "私密"
        PENDING, "waiting" -> "待审核"
        "hidden" -> "隐藏"
        else -> status.ifBlank { "已发布" }
    }

    /** 把服务端返回的任意状态归一化为 [editable] 中的值。 */
    fun normalize(raw: String): String = when (raw.trim().lowercase()) {
        PENDING, "waiting" -> PENDING
        DRAFT -> DRAFT
        PRIVATE -> PRIVATE
        else -> PUBLISH
    }

    /**
     * 解析 metaWeblog.getPost 返回的状态。
     *
     * Typecho 1.2.x 的草稿行在数据库中是 type=post_draft + status=publish，
     * getRecentPosts 会按 type 正确返回 draft，而 getPost 只看 status，
     * 会把草稿报成 publish。因此从列表/详情带入的状态为 draft、服务端却返回 publish 时，保留 draft，
     * 避免打开草稿后一保存就被发布。
     */
    fun resolveLoaded(serverStatus: String, hintStatus: String?): String {
        val resolved = normalize(serverStatus)
        if (resolved == PUBLISH && hintStatus?.trim()?.lowercase() == DRAFT) return DRAFT
        return resolved
    }
}

data class Post(
    val id: String,
    val title: String,
    val content: String,
    val dateCreated: String,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val slug: String = "",
    val status: String = PostStatus.PUBLISH,
    val allowComments: Boolean = true,
    val allowPings: Boolean = true,
    val link: String = "",
    val author: String = ""
)

data class Category(
    val id: String,
    val name: String
)

/** 提交给 newPost / editPost 的可编辑内容。 */
data class PostDraft(
    val title: String,
    val content: String,
    val categories: List<String>,
    val tags: List<String>,
    val slug: String,
    val status: String,
    val allowComments: Boolean,
    val allowPings: Boolean
) {
    fun toRpcStruct(): Map<String, Any?> {
        val map = linkedMapOf<String, Any?>(
            "title" to title,
            "description" to content,
            "mt_keywords" to tags.joinToString(","),
            "categories" to categories,
            "post_status" to status,
            "mt_allow_comments" to if (allowComments) 1 else 0,
            "mt_allow_pings" to if (allowPings) 1 else 0
        )
        if (slug.isNotBlank()) map["wp_slug"] = slug.trim()
        return map
    }
}

/** 探测成功后得到的站点信息。 */
data class DiscoveredBlog(
    val name: String,
    val siteUrl: String,
    val endpoint: String
)
