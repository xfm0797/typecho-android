package com.xfm.typecho.util

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import com.xfm.typecho.data.TypechoException
import com.xfm.typecho.data.net.XmlRpcFault

/** 把各种底层异常翻译成用户能看懂的中文提示。 */
fun Throwable.friendlyMessage(): String = when (this) {
    is XmlRpcFault -> when {
        code == 401 || code == 403 -> "登录失败：用户名或密码错误，或账号权限不足"
        code == 404 -> "XML-RPC 接口不存在：请确认站点已开启 XML-RPC 接口"
        message?.contains("权限") == true -> "权限不足：$message"
        message?.contains("未登录") == true -> "登录失败：$message"
        else -> "服务器错误（$code）：${message?.takeIf { it.isNotBlank() } ?: "未知错误"}"
    }
    is TypechoException -> message ?: "请求失败"
    is UnknownHostException -> "无法解析域名，请检查网络连接或站点地址"
    is SSLException -> "HTTPS 证书校验失败；若站点未启用 HTTPS，请把地址改为以 http:// 开头"
    is SocketTimeoutException -> "连接超时，请检查网络后重试"
    is ConnectException -> "无法连接到服务器，请检查地址和端口"
    is java.net.SocketException -> "网络连接中断：${message ?: "请检查网络"}"
    is java.io.IOException -> "网络错误：${message ?: "请检查网络连接"}"
    else -> message?.takeIf { it.isNotBlank() } ?: "发生未知错误"
}
