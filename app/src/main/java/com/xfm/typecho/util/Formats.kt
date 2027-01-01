package com.xfm.typecho.util

import java.util.Locale

object Formats {

    private val DATE_REGEX = Regex("""(\d{4})-?(\d{2})-?(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?""")

    /**
     * 把 XML-RPC 的 dateCreated（形如 20240101T12:00:00 或 2024-01-01T12:00:00+0800）
     * 格式化为 `yyyy-MM-dd HH:mm`。按服务器本地时间原样展示，不做时区换算。
     */
    fun formatDate(raw: String): String {
        val m = DATE_REGEX.find(raw) ?: return raw.take(16)
        val (y, mo, d, h, mi) = m.destructured
        return "$y-$mo-$d $h:$mi"
    }

    /** 用于排序的键：yyyyMMddHHmmss；无法解析时返回空串（排序时排最后）。 */
    fun sortKey(raw: String): String {
        val m = DATE_REGEX.find(raw) ?: return ""
        val (y, mo, d, h, mi, s) = m.destructured
        return "$y$mo$d$h$mi${s.ifEmpty { "00" }}"
    }

    /** 去掉 Markdown / HTML 标记，生成列表页摘要。 */
    fun plainSummary(content: String, maxLength: Int = 120): String {
        var text = content
        text = text.substringBefore("<!--more-->")
        text = text.replace(Regex("```[\\s\\S]*?```"), " ")
        text = text.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), " ")
        text = text.replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        text = text.replace(Regex("<[^>]+>"), " ")
        text = text.replace(Regex("^\\s{0,3}(#{1,6}|>|[-*+]|\\d+\\.)\\s+", RegexOption.MULTILINE), "")
        text = text.replace(Regex("[*_`~|]"), "")
        text = text.replace(Regex("\\s+"), " ").trim()
        return if (text.length > maxLength) text.take(maxLength).trimEnd() + "…" else text
    }

    /** 格式化安装包大小。 */
    fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    /** 通过文件头魔数识别支持的图片格式，避免依赖系统返回的 MIME（可能缺失或错误）。 */
    fun detectImageMime(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        val b = { i: Int -> bytes[i].toInt() and 0xFF }
        return when {
            b(0) == 0x89 && b(1) == 0x50 && b(2) == 0x4E && b(3) == 0x47 &&
                b(4) == 0x0D && b(5) == 0x0A && b(6) == 0x1A && b(7) == 0x0A -> "image/png"
            b(0) == 0xFF && b(1) == 0xD8 && b(2) == 0xFF -> "image/jpeg"
            b(0) == 0x47 && b(1) == 0x49 && b(2) == 0x46 && b(3) == 0x38 -> "image/gif"
            b(0) == 0x52 && b(1) == 0x49 && b(2) == 0x46 && b(3) == 0x46 &&
                b(8) == 0x57 && b(9) == 0x45 && b(10) == 0x42 && b(11) == 0x50 -> "image/webp"
            b(0) == 0x42 && b(1) == 0x4D -> "image/bmp"
            else -> null
        }
    }
}
