package com.xfm.typecho

import com.xfm.typecho.data.TypechoApi
import com.xfm.typecho.data.TypechoException
import com.xfm.typecho.data.model.PostDraft
import com.xfm.typecho.data.model.PostStatus
import com.xfm.typecho.data.model.Site
import com.xfm.typecho.data.net.XmlRpcFault
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class TypechoApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: TypechoApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = TypechoApi()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun site(): Site = Site(
        id = "s1",
        name = "测试站点",
        siteUrl = server.url("/").toString().trimEnd('/'),
        endpoint = server.url("/index.php/action/xmlrpc").toString(),
        username = "admin",
        password = "secret",
        markdown = true
    )

    private fun okValue(valueXml: String): MockResponse =
        MockResponse()
            .setHeader("Content-Type", "text/xml; charset=UTF-8")
            .setBody("""<?xml version="1.0" encoding="UTF-8"?><methodResponse><params><param><value>$valueXml</value></param></params></methodResponse>""")

    private fun faultResponse(code: Int, message: String): MockResponse =
        MockResponse().setBody(
            """<?xml version="1.0"?><methodResponse><fault><value><struct>""" +
                """<member><name>faultCode</name><value><int>$code</int></value></member>""" +
                """<member><name>faultString</name><value><string>$message</string></value></member>""" +
                """</struct></value></fault></methodResponse>"""
        )

    private fun methodName(body: String): String =
        Regex("<methodName>(.*?)</methodName>").find(body)?.groupValues?.get(1).orEmpty()

    @Test
    fun `getUsersBlogs parses blogs and sends plain-text user agent`() = runBlocking {
        server.enqueue(
            okValue(
                """<array><data><value><struct>
                <member><name>blogid</name><value><int>1</int></value></member>
                <member><name>blogName</name><value><string>我的博客</string></value></member>
                <member><name>url</name><value><string>https://example.com/</string></value></member>
                <member><name>isAdmin</name><value><boolean>1</boolean></value></member>
                </struct></value></data></array>"""
            )
        )

        val blogs = api.getUsersBlogs(server.url("/action/xmlrpc").toString(), "admin", "pw")
        assertEquals(1, blogs.size)
        assertEquals("我的博客", blogs[0].blogName)
        assertEquals("1", blogs[0].blogId)
        assertEquals("https://example.com/", blogs[0].url)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("metaWeblog.getUsersBlogs", methodName(request.body.readUtf8()))
        assertTrue(request.getHeader("User-Agent")!!.contains("plain-text"))
    }

    @Test
    fun `getPosts merges description and mt_text_more and parses fields`() = runBlocking {
        server.enqueue(
            okValue(
                """<array><data><value><struct>
                <member><name>postid</name><value><int>7</int></value></member>
                <member><name>title</name><value><string>标题</string></value></member>
                <member><name>description</name><value><string>&lt;!--markdown--&gt;前半段</string></value></member>
                <member><name>mt_text_more</name><value><string>后半段</string></value></member>
                <member><name>dateCreated</name><value><dateTime.iso8601>20240102T03:04:05</dateTime.iso8601></value></member>
                <member><name>categories</name><value><array><data><value><string>技术</string></value></data></array></value></member>
                <member><name>mt_keywords</name><value><string>Kotlin, Android</string></value></member>
                <member><name>post_status</name><value><string>draft</string></value></member>
                <member><name>mt_allow_comments</name><value><int>0</int></value></member>
                <member><name>mt_allow_pings</name><value><int>1</int></value></member>
                <member><name>wp_slug</name><value><string>hello-world</string></value></member>
                <member><name>link</name><value><string>https://example.com/archives/7/</string></value></member>
                <member><name>wp_author_display_name</name><value><string>管理员</string></value></member>
                </struct></value></data></array>"""
            )
        )

        val posts = api.getPosts(site(), 50)
        assertEquals(1, posts.size)
        val p = posts[0]
        assertEquals("7", p.id)
        assertEquals("标题", p.title)
        assertEquals("前半段\n<!--more-->\n后半段", p.content)
        assertEquals(listOf("技术"), p.categories)
        assertEquals(listOf("Kotlin", "Android"), p.tags)
        assertEquals(PostStatus.DRAFT, p.status)
        assertFalse(p.allowComments)
        assertTrue(p.allowPings)
        assertEquals("hello-world", p.slug)
        assertEquals("20240102T03:04:05", p.dateCreated)
        assertEquals("https://example.com/archives/7/", p.link)
        assertEquals("管理员", p.author)
    }

    @Test
    fun `getPost sends post id as int and defaults missing status to publish`() = runBlocking {
        server.enqueue(
            okValue(
                """<struct>
                <member><name>postid</name><value><int>12</int></value></member>
                <member><name>title</name><value><string>无状态字段</string></value></member>
                <member><name>description</name><value><string>正文</string></value></member>
                </struct>"""
            )
        )

        val post = api.getPost(site(), "12")
        assertEquals("12", post.id)
        assertEquals(PostStatus.PUBLISH, post.status)
        assertEquals("正文", post.content)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("<methodName>metaWeblog.getPost</methodName>"))
        assertTrue(body.contains("<param><value><int>12</int></value></param>"))
    }

    @Test
    fun `createPost sends post_status categories tags slug and publish flag`() = runBlocking {
        server.enqueue(okValue("<int>99</int>"))
        val id = api.createPost(
            site(),
            PostDraft(
                title = "新文章",
                content = "正文 & <tag>",
                categories = listOf("技术"),
                tags = listOf("a", "b"),
                slug = "my-slug",
                status = PostStatus.PRIVATE,
                allowComments = false,
                allowPings = true
            )
        )
        assertEquals("99", id)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("<methodName>metaWeblog.newPost</methodName>"))
        assertTrue(body.contains("<name>post_status</name><value><string>private</string></value>"))
        assertTrue(body.contains("<name>mt_keywords</name><value><string>a,b</string></value>"))
        assertTrue(body.contains("<name>wp_slug</name><value><string>my-slug</string></value>"))
        assertTrue(body.contains("<name>categories</name><value><array><data><value><string>技术</string></value></data></array></value>"))
        assertTrue(body.contains("<name>mt_allow_comments</name><value><int>0</int></value>"))
        assertTrue(body.contains("<string>&lt;!--markdown--&gt;\n正文 &amp; &lt;tag&gt;</string>"))
        assertTrue(body.endsWith("<param><value><boolean>1</boolean></value></param></params></methodCall>"))
    }

    @Test
    fun `createPost prepends markdown marker for typecho 1_2 default settings`() = runBlocking {
        server.enqueue(okValue("<int>101</int>"))
        api.createPost(
            site(),
            PostDraft("标题", "## 小标题\n\n正文", emptyList(), emptyList(), "", PostStatus.PUBLISH, true, true)
        )
        val body = server.takeRequest().body.readUtf8()
        // Typecho 1.2.x 默认 xmlrpcMarkdown=0，必须由客户端带标记，否则正文被当作 HTML 输出
        assertTrue(body.contains("&lt;!--markdown--&gt;\n## 小标题\n\n正文"))
    }

    @Test
    fun `write does not prepend marker when site html mode is off or content already has one`() = runBlocking {
        val htmlSite = site().copy(markdown = false)
        server.enqueue(okValue("<int>102</int>"))
        api.createPost(
            htmlSite,
            PostDraft("标题", "<p>正文</p>", emptyList(), emptyList(), "", PostStatus.PUBLISH, true, true)
        )
        val htmlBody = server.takeRequest().body.readUtf8()
        assertTrue(htmlBody.contains("<string>&lt;p&gt;正文&lt;/p&gt;</string>"))

        server.enqueue(okValue("<int>103</int>"))
        api.createPost(
            site(),
            PostDraft("标题", "<!--markdown-->\n已带标记", emptyList(), emptyList(), "", PostStatus.PUBLISH, true, true)
        )
        val markedBody = server.takeRequest().body.readUtf8()
        assertTrue(markedBody.contains("&lt;!--markdown--&gt;\n已带标记"))
        assertFalse(markedBody.contains("&lt;!--markdown--&gt;\n&lt;!--markdown--&gt;"))
    }

    @Test
    fun `editPost also carries markdown marker`() = runBlocking {
        server.enqueue(okValue("<boolean>1</boolean>"))
        api.updatePost(
            site(), "7",
            PostDraft("改", "更新内容", emptyList(), emptyList(), "", PostStatus.DRAFT, true, false)
        )
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("&lt;!--markdown--&gt;\n更新内容"))
    }

    @Test
    fun `parse strips duplicated marker and separator newline from typecho 1_2 responses`() = runBlocking {
        server.enqueue(
            okValue(
                """<array><data><value><struct>
                <member><name>postid</name><value><int>8</int></value></member>
                <member><name>title</name><value><string>重复标记</string></value></member>
                <member><name>description</name><value><string>&lt;!--markdown--&gt;&#10;&lt;!--markdown--&gt;&#10;第一段</string></value></member>
                <member><name>mt_text_more</name><value><string>&#10;第二段</string></value></member>
                <member><name>post_status</name><value><string>publish</string></value></member>
                </struct></value></data></array>"""
            )
        )
        val post = api.getPosts(site(), 10).first()
        assertEquals("第一段\n<!--more-->\n\n第二段", post.content)
    }

    @Test
    fun `parse tolerates leading newline left after server strips our marker`() = runBlocking {
        server.enqueue(
            okValue(
                """<struct>
                <member><name>postid</name><value><int>9</int></value></member>
                <member><name>title</name><value><string>1.2 默认设置</string></value></member>
                <member><name>description</name><value><string>&#10;## 标题&#10;正文</string></value></member>
                <member><name>post_status</name><value><string>publish</string></value></member>
                </struct>"""
            )
        )
        val post = api.getPost(site(), "9")
        assertEquals("## 标题\n正文", post.content)
    }

    @Test
    fun `createPost with draft status sends publish false`() = runBlocking {
        server.enqueue(okValue("<int>100</int>"))
        api.createPost(
            site(),
            PostDraft("草稿", "内容", emptyList(), emptyList(), "", PostStatus.DRAFT, true, true)
        )
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("<name>post_status</name><value><string>draft</string></value>"))
        assertTrue(body.contains("<member><name>wp_slug</name>").not())
        assertTrue(body.endsWith("<param><value><boolean>0</boolean></value></param></params></methodCall>"))
    }

    @Test
    fun `editPost sends post id first and returns boolean`() = runBlocking {
        server.enqueue(okValue("<int>7</int>"))
        val ok = api.updatePost(
            site(), "7",
            PostDraft("改", "改内容", emptyList(), emptyList(), "", PostStatus.PUBLISH, true, false)
        )
        assertTrue(ok)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("<methodName>metaWeblog.editPost</methodName>"))
        assertTrue(body.contains("<params><param><value><int>7</int></value></param><param><value><string>admin</string></value></param>"))
    }

    @Test
    fun `deletePost uses metaWeblog signature blogId postId user password publish`() = runBlocking {
        server.enqueue(okValue("<boolean>1</boolean>"))
        assertTrue(api.deletePost(site(), "7"))
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("<methodName>metaWeblog.deletePost</methodName>"))
        assertTrue(
            body.contains(
                "<params><param><value><int>1</int></value></param>" +
                    "<param><value><int>7</int></value></param>" +
                    "<param><value><string>admin</string></value></param>" +
                    "<param><value><string>secret</string></value></param>"
            )
        )
    }

    @Test
    fun `uploadMedia posts base64 bits and returns url`() = runBlocking {
        server.enqueue(
            okValue(
                """<struct><member><name>url</name><value><string>https://example.com/usr/uploads/a.jpg</string></value></member></struct>"""
            )
        )
        val url = api.uploadMedia(site(), "a.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        assertEquals("https://example.com/usr/uploads/a.jpg", url)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("<methodName>metaWeblog.newMediaObject</methodName>"))
        assertTrue(body.contains("<name>bits</name><value><base64>AQID</base64></value>"))
        assertTrue(body.contains("<name>type</name><value><string>image/jpeg</string></value>"))
    }

    @Test
    fun `fault response is surfaced as XmlRpcFault`() = runBlocking {
        server.enqueue(faultResponse(403, "无法登录, 密码错误"))
        val fault = try {
            api.getPosts(site())
            fail("expected XmlRpcFault")
            null
        } catch (e: XmlRpcFault) {
            e
        }
        assertEquals(403, fault!!.code)
        assertEquals("无法登录, 密码错误", fault.message)
    }

    @Test
    fun `discover falls back to rewritten endpoint when index php returns 404`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("<html>Not Found</html>"))
        server.enqueue(
            okValue(
                """<array><data><value><struct>
                <member><name>blogid</name><value><int>1</int></value></member>
                <member><name>blogName</name><value><string>我的博客</string></value></member>
                <member><name>url</name><value><string>https://example.com/</string></value></member>
                </struct></value></data></array>"""
            )
        )

        val discovered = api.discover(server.url("/").toString(), "admin", "secret")
        assertEquals("我的博客", discovered.name)
        assertEquals("https://example.com", discovered.siteUrl)
        assertEquals(server.url("/action/xmlrpc").toString(), discovered.endpoint)

        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("/index.php/action/xmlrpc", first.path)
        assertEquals("/action/xmlrpc", second.path)
    }

    @Test
    fun `discover stops immediately on auth failure`() = runBlocking {
        server.enqueue(faultResponse(403, "无法登录, 密码错误"))
        val ex = assertThrows(TypechoException::class.java) {
            runBlocking { api.discover(server.url("/").toString(), "admin", "wrong") }
        }
        assertTrue(ex.message!!.contains("登录失败"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `discover rejects unsupported scheme without sending request`() {
        val ex = assertThrows(TypechoException::class.java) {
            runBlocking { api.discover("ftp://example.com/blog", "admin", "secret") }
        }
        assertTrue(ex.message.orEmpty().contains("http"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `discover accepts explicit xmlrpc endpoint`() = runBlocking {
        val endpoint = server.url("/custom/xmlrpc").toString()
        server.enqueue(
            okValue(
                """<array><data><value><struct>
                <member><name>blogName</name><value><string>自定义接口</string></value></member>
                <member><name>url</name><value><string>https://example.com</string></value></member>
                </struct></value></data></array>"""
            )
        )
        val discovered = api.discover(endpoint, "admin", "secret")
        assertEquals(endpoint, discovered.endpoint)
        assertEquals("自定义接口", discovered.name)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `http 404 without fault becomes readable error`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
        val ex = assertThrows(TypechoException::class.java) {
            runBlocking { api.getPosts(site()) }
        }
        assertTrue(ex.message!!.contains("404"))
    }

    @Test
    fun `discover stops immediately on http 403 auth failure`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setBody("Forbidden"))
        val ex = assertThrows(TypechoException::class.java) {
            runBlocking { api.discover(server.url("/").toString(), "admin", "wrong") }
        }
        assertTrue(ex.message.orEmpty().contains("认证失败"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `encodeContent normalizes marker without following newline`() = runBlocking {
        server.enqueue(okValue("<int>104</int>"))
        api.createPost(
            site(),
            PostDraft("标题", "<!--markdown-->## 标题", emptyList(), emptyList(), "", PostStatus.PUBLISH, true, true)
        )
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("&lt;!--markdown--&gt;\n## 标题"))
        assertFalse(body.contains("&lt;!--markdown--&gt;&lt;!--markdown--&gt;"))
    }

    @Test
    fun `resolveStatus cross checks getRecentPosts when 1_2 draft conflicts with getPost`() = runBlocking {
        // 场景一：真实草稿（列表返回 draft），必须维持 draft，不能误发布
        server.enqueue(
            okValue(
                """<array><data><value><struct>
                <member><name>postid</name><value><int>7</int></value></member>
                <member><name>title</name><value><string>草稿</string></value></member>
                <member><name>post_status</name><value><string>draft</string></value></member>
                </struct></value></data></array>"""
            )
        )
        assertEquals(PostStatus.DRAFT, api.resolveStatus(site(), "7", PostStatus.PUBLISH, PostStatus.DRAFT))
        assertEquals("metaWeblog.getRecentPosts", methodName(server.takeRequest().body.readUtf8()))

        // 场景二：Web 后台已发布（列表返回 publish），不能被旧 hint 误改回草稿
        server.enqueue(
            okValue(
                """<array><data><value><struct>
                <member><name>postid</name><value><int>7</int></value></member>
                <member><name>title</name><value><string>已发布</string></value></member>
                <member><name>post_status</name><value><string>publish</string></value></member>
                </struct></value></data></array>"""
            )
        )
        assertEquals(PostStatus.PUBLISH, api.resolveStatus(site(), "7", PostStatus.PUBLISH, PostStatus.DRAFT))
        server.takeRequest()

        // 场景三：无冲突时不发额外请求
        assertEquals(PostStatus.PRIVATE, api.resolveStatus(site(), "7", PostStatus.PRIVATE, PostStatus.DRAFT))
        assertEquals(2, server.requestCount)

        // 场景四：核验接口失败时退回 hint，避免 1.2.x 草稿被误发布
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
        assertEquals(PostStatus.DRAFT, api.resolveStatus(site(), "7", PostStatus.PUBLISH, PostStatus.DRAFT))
    }
}
