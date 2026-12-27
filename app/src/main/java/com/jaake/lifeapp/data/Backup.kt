package com.jaake.lifeapp.data

import org.json.JSONArray
import org.json.JSONObject

/** 備份檔：一個 JSON，欄位名稱和試算表相同。 */
object Backup {
    private const val APP = "lifeapp"

    fun export(items: List<Item>): String = JSONObject()
        .put("app", APP)
        .put("version", 1)
        .put("exported_at", Times.nowIso())
        .put("items", JSONArray().apply { items.forEach { put(it.toJson()) } })
        .toString(2)

    /** 不是本 APP 的備份檔會丟出 IllegalArgumentException */
    fun parse(text: String): List<Item> {
        val o = runCatching { JSONObject(text) }.getOrNull()
        val arr = o?.takeIf { it.optString("app") == APP }?.optJSONArray("items")
            ?: throw IllegalArgumentException("這不是生活 APP 的備份檔")
        return (0 until arr.length()).map { Item.fromJson(arr.getJSONObject(it)) }
    }
}
