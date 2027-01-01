package com.xfm.typecho

import com.xfm.typecho.util.Formats
import com.xfm.typecho.util.Markdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {

    @Test
    fun `renders headings emphasis code and lists`() {
        val md = "# 标题\n\n正文 **粗体** 和 `code`。\n\n- 一\n- 二\n\n1. 甲\n2. 乙\n\n```kotlin\nval a = 1 < 2\n```"
        val html = Markdown.render(md)
        assertTrue(html.contains("<h1>标题</h1>"))
        assertTrue(html.contains("<strong>粗体</strong>"))
        assertTrue(html.contains("<code>code</code>"))
        assertTrue(html.contains("<ul><li>一</li><li>二</li></ul>"))
        assertTrue(html.contains("<ol><li>甲</li><li>乙</li></ol>"))
        assertTrue(html.contains("<pre><code class=\"language-kotlin\">val a = 1 &lt; 2</code></pre>"))
    }

    @Test
    fun `escapes raw html to prevent script injection`() {
        val html = Markdown.render("<script>alert(1)</script>")
        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
    }

    @Test
    fun `does not treat underscores inside words as emphasis`() {
        val html = Markdown.render("snake_case_name and _italic_")
        assertTrue(html.contains("snake_case_name"))
        assertTrue(html.contains("<em>italic</em>"))
    }

    @Test
    fun `code span content is not parsed as emphasis`() {
        val html = Markdown.render("使用 `a * b * c` 计算")
        assertTrue(html.contains("<code>a * b * c</code>"))
        assertFalse(html.contains("<em>"))
    }

    @Test
    fun `renders links images blockquotes tables and horizontal rules`() {
        val md = """
            > 引用内容

            [Typecho](https://typecho.org) 与 ![logo](https://example.com/logo.png)

            | 名称 | 值 |
            | --- | --- |
            | a | 1 |
            | b | 2 |

            ---
        """.trimIndent()
        val html = Markdown.render(md)
        assertTrue(html.contains("<blockquote><p>引用内容</p></blockquote>"))
        assertTrue(html.contains("<a href=\"https://typecho.org\">Typecho</a>"))
        assertTrue(html.contains("<img src=\"https://example.com/logo.png\" alt=\"logo\"/>"))
        assertTrue(html.contains("<table>"))
        assertTrue(html.contains("<th>名称</th>"))
        assertTrue(html.contains("<td>2</td>"))
        assertTrue(html.contains("<hr/>"))
    }

    @Test
    fun `renderBody keeps html when not markdown mode or content looks like html`() {
        assertEquals("<p>hi</p>", Markdown.renderBody("<p>hi</p>", markdownMode = true))
        assertEquals("<p>hi</p>", Markdown.renderBody("<p>hi</p>", markdownMode = false))
        assertTrue(Markdown.renderBody("## 标题", markdownMode = true).contains("<h2>标题</h2>"))
        assertEquals("## 标题", Markdown.renderBody("## 标题", markdownMode = false))
    }

    @Test
    fun `blocks dangerous url schemes in links and images`() {
        val html = Markdown.render(
            "[点我](javascript:alert(1)) ![图](javascript:alert(2)) " +
                "[数据](data:text/html;base64,PHNjcmlwdD4=) " +
                "[正常](https://example.com/a?x=1&y=2) [邮件](mailto:a@b.com) [锚点](#sec)"
        )
        assertFalse(html.contains("javascript:"))
        assertFalse(html.contains("data:text"))
        assertFalse(html.contains("<a href=\"javascript"))
        assertTrue(html.contains("点我"))
        assertTrue(html.contains("<a href=\"https://example.com/a?x=1&amp;y=2\">正常</a>"))
        assertTrue(html.contains("<a href=\"mailto:a@b.com\">邮件</a>"))
        assertTrue(html.contains("<a href=\"#sec\">锚点</a>"))
    }

    @Test
    fun `sanitizeHtml strips scripts event handlers and obfuscated javascript urls`() {
        val dirty = """
            <p onclick="evil()">正文</p>
            <script>alert(1)</script>
            <style>body{display:none}</style>
            <iframe src="https://evil.example"></iframe>
            <a href="javascript:alert(1)">坏链接</a>
            <a href="java&#115;cript:alert(1)">混淆链接</a>
            <a href="https://ok.example">好链接</a>
            <img src="x" onerror="alert(1)">
            <form action="https://evil.example"><input name="x"></form>
        """.trimIndent()
        val clean = Markdown.sanitizeHtml(dirty)
        assertFalse(clean.contains("<script"))
        assertFalse(clean.contains("alert(1)</script"))
        assertFalse(clean.contains("<style"))
        assertFalse(clean.contains("<iframe"))
        assertFalse(clean.contains("<form"))
        assertFalse(clean.contains("onclick"))
        assertFalse(clean.contains("onerror"))
        assertFalse(clean.contains("javascript:"))
        assertTrue(clean.contains("<p>正文</p>"))
        assertTrue(clean.contains("<a href=\"https://ok.example\">好链接</a>"))
        assertTrue(clean.contains("坏链接"))
        assertTrue(clean.contains("混淆链接"))
    }

    @Test
    fun `emphasis does not corrupt link urls or alt text`() {
        val html = Markdown.render(
            "[*链接*](https://example.com/*path*) ![粗*体*](https://example.com/p*q*.png)"
        )
        assertTrue(html.contains("<a href=\"https://example.com/*path*\"><em>链接</em></a>"))
        assertTrue(html.contains("<img src=\"https://example.com/p*q*.png\" alt=\"粗*体*\"/>"))
    }

    @Test
    fun `blocks html entity obfuscated schemes in markdown links`() {
        val html = Markdown.render(
            "[双编码](javascript&amp;#58;alert(1)) [数字编码](java&#115;cript:alert(2))"
        )
        assertFalse(html.contains("<a href="))
        assertTrue(html.contains("双编码"))
        assertTrue(html.contains("数字编码"))
    }

    @Test
    fun `sanitizeHtml removes svg math and srcset`() {
        val clean = Markdown.sanitizeHtml(
            """<svg onload="alert(1)"><circle/></svg><math><mi>x</mi></math>""" +
                """<img src="ok.png" srcset="javascript:alert(1) 2x">"""
        )
        assertFalse(clean.contains("<svg"))
        assertFalse(clean.contains("<math"))
        assertFalse(clean.contains("onload"))
        assertFalse(clean.contains("srcset"))
        assertTrue(clean.contains("<img src=\"ok.png\""))
    }
}

class FormatsTest {

    @Test
    fun `formatDate handles typecho iso variants`() {
        assertEquals("2024-01-02 03:04", Formats.formatDate("20240102T03:04:05"))
        assertEquals("2024-01-02 03:04", Formats.formatDate("2024-01-02T03:04:05+0800"))
        assertEquals("2024-01-02 03:04", Formats.formatDate("2024-01-02T03:04:05.000Z"))
        assertEquals("2024-01-02 03:04", Formats.formatDate("2024-01-02 03:04:05"))
    }

    @Test
    fun `sortKey orders by time and tolerates bad input`() {
        assertEquals("20240102030405", Formats.sortKey("20240102T03:04:05"))
        assertEquals("", Formats.sortKey("not a date"))
        val keys = listOf("20240102T03:04:05", "20231231T23:59:59", "20240102T03:04:59").sortedDescending()
        assertEquals(listOf("20240102T03:04:59", "20240102T03:04:05", "20231231T23:59:59"), keys)
    }

    @Test
    fun `plainSummary strips markdown and html and truncates`() {
        val md = "# 标题\n\n## 二级\n\n![图](https://a/b.png) 这是 **粗体** 和 [链接](https://x) 文本。\n\n<!--more-->\n\n隐藏部分"
        val summary = Formats.plainSummary(md)
        assertTrue(summary.contains("标题"))
        assertTrue(summary.contains("这是 粗体 和 链接 文本"))
        assertFalse(summary.contains("隐藏部分"))
        assertFalse(summary.contains("#"))
        assertFalse(summary.contains("**"))
        val html = Formats.plainSummary("<p>你好<br/>世界</p>")
        assertTrue(html.contains("你好"))
        assertFalse(html.contains("<p>"))
        val long = Formats.plainSummary("字".repeat(200), 50)
        assertTrue(long.length <= 51)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun `detectImageMime reads magic bytes and rejects non images`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val gif = "GIF89a123456".toByteArray()
        val webp = "RIFF1234WEBP".toByteArray()
        val bmp = "BM1234567890".toByteArray()
        assertEquals("image/png", Formats.detectImageMime(png))
        assertEquals("image/jpeg", Formats.detectImageMime(jpeg))
        assertEquals("image/gif", Formats.detectImageMime(gif))
        assertEquals("image/webp", Formats.detectImageMime(webp))
        assertEquals("image/bmp", Formats.detectImageMime(bmp))
        assertEquals(null, Formats.detectImageMime("<html>not an image</html>".toByteArray()))
        assertEquals(null, Formats.detectImageMime(byteArrayOf(1, 2, 3)))
    }
}
