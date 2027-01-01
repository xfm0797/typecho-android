package com.xfm.typecho.data.net

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class XmlRpcFault(val code: Int, message: String) : Exception(message)

class XmlRpcParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 轻量 XML-RPC 编解码器。
 *
 * 编码：把 Kotlin 值转成 methodCall XML（string / int / boolean / double / base64 / array / struct）。
 * 解码：把 methodResponse XML 转成 Kotlin 原生类型（Map / List / String / Long / Double / Boolean / ByteArray）。
 *
 * 刻意不依赖 android.util.Base64 与 android.util.Xml，方便在 JVM 单元测试中直接验证。
 */
object XmlRpc {

    fun buildRequest(method: String, params: List<Any?>): String = buildString(256) {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        append("<methodCall><methodName>").append(escapeXml(method)).append("</methodName><params>")
        for (p in params) {
            append("<param>")
            appendValue(this, p)
            append("</param>")
        }
        append("</params></methodCall>")
    }

    fun parseResponse(xml: String): Any? {
        val trimmed = xml.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) throw XmlRpcParseException("服务器返回了空响应")
        val document = try {
            newDocumentBuilder().parse(InputSource(StringReader(trimmed)))
        } catch (e: Exception) {
            throw XmlRpcParseException("服务器返回的不是合法的 XML-RPC 响应", e)
        }
        val root = document.documentElement ?: throw XmlRpcParseException("服务器返回了空响应")
        if (root.nodeName != "methodResponse") {
            throw XmlRpcParseException("服务器返回的不是合法的 XML-RPC 响应（根节点为 ${root.nodeName}）")
        }
        val faultEl = childElements(root).firstOrNull { it.nodeName == "fault" }
        if (faultEl != null) {
            val valueEl = childElements(faultEl).firstOrNull { it.nodeName == "value" }
            val fault = (valueEl?.let { readValue(it) } as? Map<*, *>).orEmpty()
            val code = fault["faultCode"].rpcInt(-1)
            val message = fault["faultString"].rpcString().ifBlank { "未知错误" }
            throw XmlRpcFault(code, message)
        }
        val params = childElements(root).firstOrNull { it.nodeName == "params" }
        val firstParam = params?.let { childElements(it).firstOrNull { e -> e.nodeName == "param" } }
        val valueEl = firstParam?.let { childElements(it).firstOrNull { e -> e.nodeName == "value" } } ?: return null
        return readValue(valueEl)
    }

    private fun newDocumentBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isExpandEntityReferences = false
        // 防止 XXE：关闭外部实体与 DOCTYPE，并禁止访问外部 DTD / Schema
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        // Android 的 XMLConstants 未暴露 ACCESS_EXTERNAL_* 常量，这里直接使用标准属性 URI
        runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
        runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "") }
        runCatching { isXIncludeAware = false }
        isValidating = false
    }.newDocumentBuilder()

    private fun appendValue(sb: StringBuilder, value: Any?) {
        sb.append("<value>")
        when (value) {
            null -> sb.append("<string></string>")
            is String -> sb.append("<string>").append(escapeXml(value)).append("</string>")
            is Boolean -> sb.append("<boolean>").append(if (value) 1 else 0).append("</boolean>")
            is Int -> sb.append("<int>").append(value).append("</int>")
            is Long -> sb.append("<int>").append(value).append("</int>")
            is Double -> sb.append("<double>").append(value).append("</double>")
            is ByteArray -> sb.append("<base64>").append(Base64Codec.encode(value)).append("</base64>")
            is Map<*, *> -> {
                sb.append("<struct>")
                for ((k, v) in value) {
                    sb.append("<member><name>").append(escapeXml(k.toString())).append("</name>")
                    appendValue(sb, v)
                    sb.append("</member>")
                }
                sb.append("</struct>")
            }
            is Iterable<*> -> {
                sb.append("<array><data>")
                for (item in value) appendValue(sb, item)
                sb.append("</data></array>")
            }
            else -> sb.append("<string>").append(escapeXml(value.toString())).append("</string>")
        }
        sb.append("</value>")
    }

    private fun readValue(valueEl: Element): Any? {
        val child = childElements(valueEl).firstOrNull()
        if (child == null) {
            val text = valueEl.textContent
            return if (text.isNullOrEmpty()) "" else text
        }
        return when (child.nodeName) {
            "string" -> child.textContent ?: ""
            "int", "i4", "i8", "ex:i8" -> child.textContent.trim().toLongOrNull() ?: 0L
            "boolean" -> child.textContent.trim().let { it == "1" || it.equals("true", ignoreCase = true) }
            "double" -> child.textContent.trim().toDoubleOrNull() ?: 0.0
            "dateTime.iso8601" -> child.textContent.trim()
            "base64" -> Base64Codec.decode(child.textContent ?: "")
            "nil" -> null
            "struct" -> {
                val map = LinkedHashMap<String, Any?>()
                for (member in childElements(child)) {
                    if (member.nodeName != "member") continue
                    val parts = childElements(member)
                    val name = parts.firstOrNull { it.nodeName == "name" }?.textContent ?: continue
                    val value = parts.firstOrNull { it.nodeName == "value" }
                    map[name] = if (value != null) readValue(value) else null
                }
                map
            }
            "array" -> {
                val data = childElements(child).firstOrNull { it.nodeName == "data" }
                if (data == null) {
                    emptyList<Any?>()
                } else {
                    childElements(data).filter { it.nodeName == "value" }.map { readValue(it) }
                }
            }
            else -> child.textContent ?: ""
        }
    }

    private fun childElements(parent: Element): List<Element> {
        val nodes = parent.childNodes
        val out = ArrayList<Element>(nodes.length)
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element) out.add(node)
        }
        return out
    }

    /** XML 文本转义，同时剔除 XML 1.0 不允许的控制字符（否则服务端会解析失败）。 */
    fun escapeXml(text: String): String = buildString(text.length + 16) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> if (ch == '\t' || ch == '\n' || ch == '\r' || ch >= ' ') append(ch)
            }
        }
    }
}

/** 纯 Kotlin 的 Base64 实现，兼容 minSdk 24 且可在 JVM 单测中使用。 */
object Base64Codec {
    private const val TABLE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val REVERSE = IntArray(128) { -1 }.also { table ->
        for (i in TABLE.indices) table[TABLE[i].code] = i
    }

    fun encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val sb = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else -1
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else -1
            sb.append(TABLE[b0 shr 2])
            sb.append(TABLE[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 shr 4 else 0)])
            sb.append(if (b1 >= 0) TABLE[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 shr 6 else 0)] else '=')
            sb.append(if (b2 >= 0) TABLE[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    fun decode(text: String): ByteArray {
        val clean = text.filter { !it.isWhitespace() && it != '=' }
        if (clean.isEmpty()) return ByteArray(0)
        val out = java.io.ByteArrayOutputStream(clean.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            val value = if (ch.code < 128) REVERSE[ch.code] else -1
            if (value < 0) continue
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}

// ---- XML-RPC 值的读取辅助 ----

fun Any?.rpcString(): String = when (this) {
    null -> ""
    is String -> this
    is Double -> if (this % 1.0 == 0.0) this.toLong().toString() else this.toString()
    is Float -> if (this % 1.0f == 0.0f) this.toLong().toString() else this.toString()
    is ByteArray -> String(this)
    else -> this.toString()
}

fun Any?.rpcInt(default: Int = 0): Int = when (this) {
    is Number -> this.toInt()
    is String -> this.trim().toIntOrNull() ?: default
    is Boolean -> if (this) 1 else 0
    else -> default
}

fun Any?.rpcLong(default: Long = 0L): Long = when (this) {
    is Number -> this.toLong()
    is String -> this.trim().toLongOrNull() ?: default
    else -> default
}

fun Any?.rpcBool(default: Boolean = false): Boolean = rpcNullableBool() ?: default

fun Any?.rpcNullableBool(): Boolean? = when (this) {
    null -> null
    is Boolean -> this
    is Number -> this.toInt() != 0
    is String -> when (this.trim().lowercase()) {
        "1", "true", "yes", "open" -> true
        "0", "false", "no", "closed", "" -> false
        else -> null
    }
    else -> null
}

@Suppress("UNCHECKED_CAST")
fun Any?.rpcMap(): Map<String, Any?> = this as? Map<String, Any?> ?: emptyMap()

fun Any?.rpcList(): List<Any?> = this as? List<*> ?: emptyList()
