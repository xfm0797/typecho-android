package com.xfm.typecho.util

import android.content.Context
import android.content.Intent
import android.net.Uri

fun openInBrowser(context: Context, url: String): Boolean {
    val target = url.trim()
    if (target.isEmpty()) return false
    return try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }
}
