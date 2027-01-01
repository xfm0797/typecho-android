package com.xfm.typecho.util

/**
 * 面向博客文章的轻量 Markdown → HTML 渲染器。
 * 支持：标题、段落、粗体/斜体/删除线、行内代码、代码块、引用、有序/无序列表、链接、图片、分隔线、表格。
 * 所有文本先做 HTML 转义，避免文章内容里的脚本被执行（WebView 同时关闭了 JavaScript）。
 */
object Markdown {

    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val HR = Regex("^([-*_])(\\s*\\1){2,}\\s*$")
    private val UL = Regex("^\\s*[-*+]\\s+.*")
    private val OL = Regex("^\\s*\\d+[.)]\\s+.*")
    private val TABLE_SEP = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")
    private val CODE_SPAN = Regex("`([^`\\n]+)`")
    private val IMAGE = Regex("!\\[([^\\]]*)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)")
    private val LINK = Regex("\\[([^\\]]+)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)")
    private val BOLD_STAR = Regex("\\*\\*(.+?)\\*\\*")
    private val BOLD_UNDER = Regex("__(.+?)__")
    private val STRIKE = Regex("~~(.+?)~~")
    private val ITALIC_STAR = Regex("\\*(.+?)\\*")
    private val ITALIC_UNDER = Regex("(?<![A-Za-z0-9_])_(.+?)_(?![A-Za-z0-9_])")

    // ---- HTML 净化用正则（仅用于非 Markdown 模式或内容本身是 HTML 的场景，作为 JS 关闭之外的纵深防御） ----
    private val DANGEROUS_BLOCKS = Regex("(?is)<(script|style|iframe|object|form|noscript|template|svg|math)\\b[^>]*>.*?</\\1\\s*>")
    private val DANGEROUS_TAGS = Regex("(?is)</?(script|style|iframe|object|form|noscript|template|svg|math|embed|base|link|meta)\\b[^>]*>")
    private val EVENT_ATTR = Regex("(?i)\\son[a-z]{2,}\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)")
    private val SRCDOC_ATTR = Regex("(?i)\\ssrcdoc\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)")
    private val URL_ATTR = Regex("(?i)\\s(href|src|action|formaction|xlink:href|poster|data)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)")
    private val SRCSET_ATTR = Regex("(?i)\\ssrcset\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)")
    private val NUMERIC_ENTITY = Regex("&#(?:[xX]([0-9a-fA-F]{1,6})|(\\d{1,7}));?")
    private val NAMED_ENTITY = Regex("&(?i:amp|colon|sol|Tab|NewLine);")

    fun render(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = StringBuilder()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> i++

                trimmed.startsWith("```") || trimmed.startsWith("~~~") -> {
                    val fence = trimmed.take(3)
                    val lang = trimmed.removePrefix(fence).trim().substringBefore(' ')
                    i++
                    val code = StringBuilder()
                    while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                        code.append(lines[i]).append('\n')
                        i++
                    }
                    if (i < lines.size) i++
                    out.append("<pre><code")
                    if (lang.isNotEmpty()) out.append(" class=\"language-").append(escape(lang)).append("\"")
                    out.append(">").append(escape(code.toString().trimEnd('\n'))).append("</code></pre>\n")
                }

                HEADING.matches(trimmed) -> {
                    val m = HEADING.find(trimmed)!!
                    val level = m.groupValues[1].length
                    val text = m.groupValues[2].trim().trimEnd('#').trim()
                    out.append("<h").append(level).append(">").append(inline(text)).append("</h").append(level).append(">\n")
                    i++
                }

                HR.matches(trimmed) -> {
                    out.append("<hr/>\n")
                    i++
                }

                trimmed.startsWith(">") -> {
                    val quote = ArrayList<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) {
                        quote.add(lines[i].trim().removePrefix(">").removePrefix(" "))
                        i++
                    }
                    out.append("<blockquote>").append(render(quote.joinToString("\n")).trim()).append("</blockquote>\n")
                }

                isTableStart(lines, i) -> {
                    val header = splitTableRow(lines[i])
                    i += 2
                    val rows = ArrayList<List<String>>()
                    while (i < lines.size && lines[i].contains('|') && lines[i].trim().isNotEmpty()) {
                        rows.add(splitTableRow(lines[i]))
                        i++
                    }
                    out.append("<div class=\"table-wrap\"><table><thead><tr>")
                    for (cell in header) out.append("<th>").append(inline(cell)).append("</th>")
                    out.append("</tr></thead><tbody>")
                    for (row in rows) {
                        out.append("<tr>")
                        for (c in 0 until header.size) {
                            out.append("<td>").append(inline(row.getOrElse(c) { "" })).append("</td>")
                        }
                        out.append("</tr>")
                    }
                    out.append("</tbody></table></div>\n")
                }

                UL.matches(line) -> {
                    out.append("<ul>")
                    while (i < lines.size && UL.matches(lines[i])) {
                        val item = lines[i].trim().replaceFirst(Regex("^[-*+]\\s+"), "")
                        out.append("<li>").append(inline(item)).append("</li>")
                        i++
                    }
                    out.append("</ul>\n")
                }

                OL.matches(line) -> {
                    out.append("<ol>")
                    while (i < lines.size && OL.matches(lines[i])) {
                        val item = lines[i].trim().replaceFirst(Regex("^\\d+[.)]\\s+"), "")
                        out.append("<li>").append(inline(item)).append("</li>")
                        i++
                    }
                    out.append("</ol>\n")
                }

                else -> {
                    val paragraph = ArrayList<String>()
                    while (i < lines.size && lines[i].trim().isNotEmpty() && !isBlockStart(lines, i)) {
                        paragraph.add(lines[i].trim())
                        i++
                    }
                    if (paragraph.isEmpty()) {
                        paragraph.add(trimmed)
                        i++
                    }
                    out.append("<p>").append(paragraph.joinToString("<br/>") { inline(it) }).append("</p>\n")
                }
            }
        }
        return out.toString()
    }

    private fun isBlockStart(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        val trimmed = line.trim()
        return trimmed.startsWith("```") || trimmed.startsWith("~~~") ||
            HEADING.matches(trimmed) || HR.matches(trimmed) ||
            trimmed.startsWith(">") || UL.matches(line) || OL.matches(line) ||
            isTableStart(lines, index)
    }

    private fun isTableStart(lines: List<String>, index: Int): Boolean {
        if (index + 1 >= lines.size) return false
        val head = lines[index]
        if (!head.contains('|')) return false
        return TABLE_SEP.matches(lines[index + 1].trim()) && lines[index + 1].contains('-')
    }

    private fun splitTableRow(line: String): List<String> =
        line.trim().trim('|').split('|').map { it.trim() }

    private fun inline(raw: String): String {
        // 1. 先转义 HTML
        var text = escape(raw)

        // 2. 抽出代码片段，避免其中的 * _ 被当成强调
        val codeSpans = ArrayList<String>()
        text = CODE_SPAN.replace(text) { m ->
            codeSpans.add(m.groupValues[1])
            "\u0000${codeSpans.size - 1}\u0000"
        }

        // 3. 图片与链接：仅允许安全协议，并先用占位符隔离生成的 HTML，
        //    避免第 4 步强调替换污染 URL 或 alt 属性中的 * _ 字符
        val htmlFragments = ArrayList<String>()
        text = IMAGE.replace(text) { m ->
            val url = m.groupValues[2]
            val fragment = if (isSafeUrl(url, allowMailto = false)) {
                "<img src=\"$url\" alt=\"${m.groupValues[1]}\"/>"
            } else {
                m.groupValues[1]
            }
            "\u0001${htmlFragments.size}\u0001".also { htmlFragments.add(fragment) }
        }
        text = LINK.replace(text) { m ->
            val url = m.groupValues[2]
            val fragment = if (isSafeUrl(url, allowMailto = true)) {
                "<a href=\"$url\">${inlineEmphasisOnly(m.groupValues[1])}</a>"
            } else {
                m.groupValues[1]
            }
            "\u0001${htmlFragments.size}\u0001".also { htmlFragments.add(fragment) }
        }

        // 4. 强调
        text = inlineEmphasisOnly(text)

        // 5. 还原链接/图片与行内代码
        for (idx in htmlFragments.indices) {
            text = text.replace("\u0001$idx\u0001", htmlFragments[idx])
        }
        for (idx in codeSpans.indices) {
            text = text.replace("\u0000$idx\u0000", "<code>${codeSpans[idx]}</code>")
        }
        return text
    }

    /** 只处理强调语法；输入应为已 HTML 转义的文本。 */
    private fun inlineEmphasisOnly(text: String): String {
        var result = BOLD_STAR.replace(text, "<strong>$1</strong>")
        result = BOLD_UNDER.replace(result, "<strong>$1</strong>")
        result = STRIKE.replace(result, "<del>$1</del>")
        result = ITALIC_STAR.replace(result, "<em>$1</em>")
        return ITALIC_UNDER.replace(result, "<em>$1</em>")
    }

    private fun escape(text: String): String = buildString(text.length + 16) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                else -> append(ch)
            }
        }
    }

    /**
     * 对原始 HTML 内容做基础净化：移除脚本/样式/内嵌框架/表单等危险标签、`on*` 事件属性、
     * `srcdoc` 以及 `javascript:` 等危险协议。无法替代完整的 HTML 白名单库，但能显著降低
     * WebView 中的注入面（WebView 本身已关闭 JavaScript）。
     */
    fun sanitizeHtml(html: String): String {
        if (html.isEmpty()) return html
        var s = html
        // 成对出现的危险标签连同内容一起去掉
        var previous: String
        do {
            previous = s
            s = DANGEROUS_BLOCKS.replace(s, "")
        } while (s != previous)
        s = DANGEROUS_TAGS.replace(s, "")
        s = EVENT_ATTR.replace(s, "")
        s = SRCDOC_ATTR.replace(s, "")
        s = SRCSET_ATTR.replace(s, "")
        s = URL_ATTR.replace(s) { m ->
            val attr = m.groupValues[1]
            val value = m.groupValues[2].trim('"', '\'')
            val allowMailto = attr.equals("href", ignoreCase = true)
            if (isSafeUrl(value, allowMailto)) m.value else ""
        }
        return s
    }

    /**
     * 判断 URL 是否安全。允许 http/https 以及相对地址；`mailto:` 与 `tel:` 仅用于链接文本。
     * 传入的字符串可能是已 HTML 转义的 Markdown 文本，也可能是原始 HTML 属性值；
     * 判断前统一解码实体，防止 `java&#115;cript:`、`javascript&amp;#58;` 等混淆写法绕过。
     */
    private fun isSafeUrl(raw: String, allowMailto: Boolean): Boolean {
        val scheme = schemeOf(decodeUrlEntities(raw)) ?: return true
        if (scheme == "http" || scheme == "https") return true
        return allowMailto && (scheme == "mailto" || scheme == "tel")
    }

    /** 解码数字实体与少量会参与协议解析的命名实体，做两轮以覆盖双重编码。 */
    private fun decodeUrlEntities(raw: String): String {
        var s = raw
        repeat(2) {
            val expanded = NAMED_ENTITY.replace(s) { m ->
                when (m.value.lowercase()) {
                    "&amp;" -> "&"
                    "&colon;" -> ":"
                    "&sol;" -> "/"
                    "&tab;" -> "\t"
                    "&newline;" -> "\n"
                    else -> m.value
                }
            }
            s = NUMERIC_ENTITY.replace(expanded) { m ->
                val hex = m.groups[1]?.value
                val dec = m.groups[2]?.value
                val code = hex?.toIntOrNull(16) ?: dec?.toIntOrNull()
                if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
            }
        }
        return s
    }

    /** 取 URL 协议；相对地址返回 null。 */
    private fun schemeOf(raw: String): String? {
        val s = buildString(raw.trim().length) {
            for (ch in raw.trim()) if (ch.code > 0x20 && ch != '\u007f') append(ch)
        }
        val colon = s.indexOf(':')
        if (colon <= 0) return null
        val firstDelimiter = listOf(s.indexOf('/'), s.indexOf('?'), s.indexOf('#')).filter { it >= 0 }.minOrNull()
        if (firstDelimiter != null && colon > firstDelimiter) return null
        return s.substring(0, colon).lowercase()
    }

    /** 根据站点 Markdown 模式与内容特征选择渲染方式。 */
    fun renderBody(content: String, markdownMode: Boolean): String {
        val trimmed = content.trimStart()
        val looksLikeHtml = listOf("<p", "<div", "<h1", "<h2", "<h3", "<article", "<figure", "<ul", "<ol", "<table", "<blockquote")
            .any { trimmed.startsWith(it, ignoreCase = true) }
        return if (markdownMode && !looksLikeHtml) render(content) else sanitizeHtml(content)
    }
}
