package com.xfm.typecho

import com.xfm.typecho.data.model.PostStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class PostStatusTest {

    @Test
    fun `resolveLoaded keeps draft hint when typecho 1_2 getPost reports publish`() {
        // Typecho 1.2.x 草稿行存储为 type=post_draft + status=publish，
        // 列表接口返回 draft，getPost 却返回 publish
        assertEquals(PostStatus.DRAFT, PostStatus.resolveLoaded(PostStatus.PUBLISH, PostStatus.DRAFT))
        assertEquals(PostStatus.DRAFT, PostStatus.resolveLoaded("", "draft"))
    }

    @Test
    fun `resolveLoaded trusts server status for non draft hints and other states`() {
        assertEquals(PostStatus.PUBLISH, PostStatus.resolveLoaded(PostStatus.PUBLISH, PostStatus.PUBLISH))
        assertEquals(PostStatus.PUBLISH, PostStatus.resolveLoaded(PostStatus.PUBLISH, null))
        assertEquals(PostStatus.PRIVATE, PostStatus.resolveLoaded(PostStatus.PRIVATE, PostStatus.DRAFT))
        assertEquals(PostStatus.PENDING, PostStatus.resolveLoaded(PostStatus.PENDING, PostStatus.DRAFT))
        // 服务端说 draft 时始终以服务端为准
        assertEquals(PostStatus.DRAFT, PostStatus.resolveLoaded(PostStatus.DRAFT, PostStatus.PUBLISH))
    }
}
