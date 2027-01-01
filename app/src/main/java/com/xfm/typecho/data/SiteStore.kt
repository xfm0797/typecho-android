package com.xfm.typecho.data

import android.content.Context
import com.xfm.typecho.data.model.Site
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 多站点本地存储：SharedPreferences + JSON，密码经 [SecretBox] 加密。 */
class SiteStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _sites = MutableStateFlow(readAll())
    val sites: StateFlow<List<Site>> = _sites.asStateFlow()

    fun get(id: String): Site? = _sites.value.firstOrNull { it.id == id }

    fun upsert(site: Site) {
        val list = _sites.value.toMutableList()
        val index = list.indexOfFirst { it.id == site.id }
        if (index >= 0) list[index] = site else list.add(site)
        writeAll(list)
    }

    fun remove(id: String) {
        val raw = prefs.getString(KEY_SITES, null) ?: return
        val filtered = try {
            val source = JSONArray(raw)
            JSONArray().apply {
                for (i in 0 until source.length()) {
                    val obj = source.optJSONObject(i) ?: continue
                    if (obj.optString("id") != id) put(obj)
                }
            }
        } catch (e: Exception) {
            return
        }
        // 直接移除条目，不重新加密其它站点的密码
        if (prefs.edit().putString(KEY_SITES, filtered.toString()).commit()) {
            _sites.value = _sites.value.filterNot { it.id == id }
        }
    }

    fun touch(id: String) {
        // 只更新使用时间，避免每次加载文章都重新加密所有站点密码
        val raw = prefs.getString(KEY_SITES, null) ?: return
        val now = System.currentTimeMillis()
        val updated = try {
            val array = JSONArray(raw)
            var found = false
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                if (obj.optString("id") == id) {
                    obj.put("lastUsedAt", now)
                    found = true
                }
            }
            if (!found) return
            array
        } catch (e: Exception) {
            return
        }
        if (prefs.edit().putString(KEY_SITES, updated.toString()).commit()) {
            _sites.value = _sites.value.map { if (it.id == id) it.copy(lastUsedAt = now) else it }
        }
    }

    fun newId(): String = UUID.randomUUID().toString()

    private fun readAll(): List<Site> {
        val raw = prefs.getString(KEY_SITES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<Site>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val encrypted = o.optString("password", "")
                result.add(
                    Site(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        name = o.optString("name"),
                        siteUrl = o.optString("siteUrl"),
                        endpoint = o.optString("endpoint"),
                        username = o.optString("username"),
                        password = SecretBox.decrypt(encrypted),
                        markdown = o.optBoolean("markdown", true),
                        lastUsedAt = o.optLong("lastUsedAt", 0L)
                    )
                )
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun writeAll(list: List<Site>) {
        val array = JSONArray()
        for (s in list) {
            array.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("siteUrl", s.siteUrl)
                put("endpoint", s.endpoint)
                put("username", s.username)
                put("password", SecretBox.encrypt(s.password))
                put("markdown", s.markdown)
                put("lastUsedAt", s.lastUsedAt)
            })
        }
        // 同步提交，避免进程被系统回收时丢失刚保存的站点配置
        if (!prefs.edit().putString(KEY_SITES, array.toString()).commit()) {
            throw IllegalStateException("站点配置保存失败")
        }
        _sites.value = list
    }

    private companion object {
        const val PREFS_NAME = "typecho_sites"
        const val KEY_SITES = "sites_v1"
    }
}
