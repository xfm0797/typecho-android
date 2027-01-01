package com.xfm.typecho

import com.xfm.typecho.data.net.Base64Codec
import com.xfm.typecho.data.net.XmlRpc
import com.xfm.typecho.data.net.XmlRpcFault
import com.xfm.typecho.data.net.rpcBool
import com.xfm.typecho.data.net.rpcInt
import com.xfm.typecho.data.net.rpcList
import com.xfm.typecho.data.net.rpcMap
import com.xfm.typecho.data.net.rpcString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class XmlRpcTest {

    @Test
    fun `buildRequest encodes nested params and escapes xml`() {
        val xml = XmlRpc.buildRequest(
            "metaWeblog.newPost",
            listOf(
                1,
                "user",
                "p<w>&d",
                mapOf(
                    "title" to "A & B <C>",
                    "tags" to listOf("x", "y"),
                    "ok" to true,
                    "count" to 3,
                    "double" to 1.5
                )
            )
        )
        assertTrue(xml.contains("<methodName>metaWeblog.newPost</methodName>"))
        assertTrue(xml.contains("<value><int>1</int></value>"))
        assertTrue(xml.contains("<string>p&lt;w&gt;&amp;d</string>"))
        assertTrue(xml.contains("<string>A &amp; B &lt;C&gt;</string>"))
        assertTrue(xml.contains("<boolean>1</boolean>"))
        assertTrue(xml.contains("<array><data><value><string>x</string></value><value><string>y</string></value></data></array>"))
        assertTrue(xml.contains("<double>1.5</double>"))
    }

    @Test
    fun `buildRequest strips illegal control characters`() {
        val xml = XmlRpc.buildRequest("m", listOf("a\u0000b\u0007c"))
        assertTrue(xml.contains("<string>abc</string>"))
    }

    @Test
    fun `parseResponse reads struct with all value types`() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <methodResponse><params><param><value><struct>
              <member><name>postid</name><value><int>42</int></value></member>
              <member><name>title</name><value><string>T &amp; t &lt;1&gt;</string></value></member>
              <member><name>dateCreated</name><value><dateTime.iso8601>20240102T03:04:05</dateTime.iso8601></value></member>
              <member><name>categories</name><value><array><data>
                <value><string>默认分类</string></value><value><string>Android</string></value>
              </data></array></value></member>
              <member><name>ratio</name><value><double>1.5</double></value></member>
              <member><name>allowed</name><value><boolean>1</boolean></value></member>
              <member><name>empty</name><value><string/></value></member>
              <member><name>rawText</name><value>plain text</value></member>
              <member><name>nothing</name><value><nil/></value></member>
              <member><name>nested</name><value><struct>
                <member><name>inner</name><value><string>deep</string></value></member>
              </struct></value></member>
            </struct></value></param></params></methodResponse>"""

        val result = XmlRpc.parseResponse(xml).rpcMap()
        assertEquals("42", result["postid"].rpcString())
        assertEquals(42L, result["postid"])
        assertEquals("T & t <1>", result["title"].rpcString())
        assertEquals("20240102T03:04:05", result["dateCreated"])
        assertEquals(listOf("默认分类", "Android"), result["categories"].rpcList().map { it.rpcString() })
        assertEquals(1.5, result["ratio"] as Double, 0.0001)
        assertTrue(result["allowed"].rpcBool())
        assertEquals("", result["empty"].rpcString())
        assertEquals("plain text", result["rawText"].rpcString())
        assertNull(result["nothing"])
        assertEquals("deep", result["nested"].rpcMap()["inner"].rpcString())
    }

    @Test
    fun `parseResponse reads top level scalar and array`() {
        assertEquals("123", XmlRpc.parseResponse(
            "<methodResponse><params><param><value><int>123</int></value></param></params></methodResponse>"
        ).rpcString())
        val list = XmlRpc.parseResponse(
            "<methodResponse><params><param><value><array><data><value><string>a</string></value><value><int>2</int></value></data></array></value></param></params></methodResponse>"
        ).rpcList()
        assertEquals(2, list.size)
        assertEquals("a", list[0].rpcString())
        assertEquals(2, list[1].rpcInt())
    }

    @Test
    fun `parseResponse throws XmlRpcFault on fault`() {
        val xml = """<?xml version="1.0"?>
            <methodResponse><fault><value><struct>
              <member><name>faultCode</name><value><int>403</int></value></member>
              <member><name>faultString</name><value><string>无法登录, 密码错误</string></value></member>
            </struct></value></fault></methodResponse>"""
        val fault = assertThrows(XmlRpcFault::class.java) { XmlRpc.parseResponse(xml) }
        assertEquals(403, fault.code)
        assertEquals("无法登录, 密码错误", fault.message)
    }

    @Test
    fun `parseResponse rejects non xml body`() {
        assertThrows(Exception::class.java) {
            XmlRpc.parseResponse("<br/><b>Deprecated</b>: something")
        }
    }

    @Test
    fun `parseResponse rejects unexpected root element`() {
        assertThrows(com.xfm.typecho.data.net.XmlRpcParseException::class.java) {
            XmlRpc.parseResponse("<html><body><params/></body></html>")
        }
    }

    @Test
    fun `base64 codec matches jdk implementation`() {
        val samples = listOf(
            ByteArray(0),
            "a".toByteArray(),
            "ab".toByteArray(),
            "abc".toByteArray(),
            "hello world!".toByteArray(),
            ByteArray(256) { it.toByte() }
        )
        for (sample in samples) {
            val expected = Base64.getEncoder().encodeToString(sample)
            assertEquals(expected, Base64Codec.encode(sample))
            assertArrayEquals(sample, Base64Codec.decode(expected))
        }
        assertArrayEquals("hello".toByteArray(), Base64Codec.decode("aGVs\nbG8="))
    }

    @Test
    fun `boolean and string helpers are tolerant`() {
        assertEquals(true, "1".rpcBool())
        assertEquals(true, "open".rpcBool())
        assertEquals(false, "closed".rpcBool())
        assertEquals(0, "".rpcInt())
        assertEquals("1", 1L.rpcString())
        assertEquals("1", 1.0.rpcString())
        assertFalse(null.rpcBool())
    }
}
