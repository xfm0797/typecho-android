package com.xfm.typecho.data.update

class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 与 GitHub Release 附件 latest.json 对应。 */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256: String,
    val releaseNotes: String = "",
    val publishedAt: String = ""
) {
    companion object {

        /** 轻量 JSON 解析：只依赖 JVM 标准库，便于在纯 JVM 单元测试中验证。 */
        fun parse(json: String): UpdateInfo {
            val text = json.trim().removePrefix("\uFEFF")
            if (!text.startsWith("{") || !text.endsWith("}")) {
                throw UpdateException("更新清单不是合法的 JSON 对象")
            }
            val fields = parseFields(text.substring(1, text.length - 1))
            val code = fields["versionCode"]?.toIntOrNull()
                ?: throw UpdateException("更新清单缺少有效的 versionCode")
            if (code <= 0) throw UpdateException("更新清单中的 versionCode 无效")
            val name = fields["versionName"]?.trim().orEmpty()
            if (name.isEmpty()) throw UpdateException("更新清单缺少 versionName")
            val url = fields["apkUrl"]?.trim().orEmpty()
            if ((!url.startsWith("https://") && !url.startsWith("http://")) ||
                url.any { it.isWhitespace() || it == '\\' }
            ) {
                throw UpdateException("更新清单中的下载地址无效")
            }
            val size = fields["apkSize"]?.toLongOrNull()
                ?: throw UpdateException("更新清单缺少有效的 apkSize")
            if (size <= 0) throw UpdateException("更新清单中的 apkSize 无效")
            val sha = fields["sha256"]?.trim().orEmpty().lowercase()
            if (!Regex("^[0-9a-f]{64}$").matches(sha)) {
                throw UpdateException("更新清单中的 sha256 无效")
            }
            return UpdateInfo(
                versionCode = code,
                versionName = name,
                apkUrl = url,
                apkSize = size,
                sha256 = sha,
                releaseNotes = fields["releaseNotes"].orEmpty(),
                publishedAt = fields["publishedAt"].orEmpty()
            )
        }

        private fun parseFields(body: String): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            var start = 0
            var depth = 0
            var inString = false
            var escaped = false
            for (i in body.indices) {
                val c = body[i]
                if (inString) {
                    if (escaped) escaped = false
                    else when (c) {
                        '\\' -> escaped = true
                        '"' -> inString = false
                    }
                    continue
                }
                when (c) {
                    '"' -> inString = true
                    '{', '[' -> depth++
                    '}', ']' -> depth--
                    ',' -> if (depth == 0) {
                        putField(result, body.substring(start, i))
                        start = i + 1
                    }
                }
            }
            if (depth != 0 || inString) throw UpdateException("更新清单 JSON 括号不匹配")
            val tail = body.substring(start).trim()
            if (tail.isNotEmpty()) putField(result, tail)
            return result
        }

        private fun putField(target: MutableMap<String, String>, raw: String) {
            val part = raw.trim()
            if (part.isEmpty()) return
            val colon = findColon(part) ?: throw UpdateException("更新清单 JSON 字段格式错误")
            val key = unescape(part.substring(0, colon).trim().trim('"'))
            val value = part.substring(colon + 1).trim()
            val decoded = if (value.startsWith("\"")) {
                if (!value.endsWith("\"") || value.length < 2) {
                    throw UpdateException("更新清单 JSON 字符串未闭合")
                }
                unescape(value.substring(1, value.length - 1))
            } else {
                value
            }
            target[key] = decoded
        }

        private fun findColon(s: String): Int? {
            var inString = false
            var escaped = false
            for (i in s.indices) {
                val c = s[i]
                if (inString) {
                    if (escaped) escaped = false
                    else when (c) {
                        '\\' -> escaped = true
                        '"' -> inString = false
                    }
                } else when (c) {
                    '"' -> inString = true
                    ':' -> return i
                }
            }
            return null
        }

        private fun unescape(s: String): String = buildString(s.length) {
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c != '\\' || i + 1 >= s.length) {
                    append(c)
                    i++
                    continue
                }
                val next = s[i + 1]
                when (next) {
                    '"' -> append('"')
                    '\\' -> append('\\')
                    '/' -> append('/')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    'u' -> {
                        if (i + 5 < s.length) {
                            val hex = s.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                append(code.toChar())
                                i += 5
                            } else {
                                append(c)
                            }
                        } else {
                            append(c)
                        }
                    }
                    else -> append(c)
                }
                i += 2
            }
        }
    }
}
