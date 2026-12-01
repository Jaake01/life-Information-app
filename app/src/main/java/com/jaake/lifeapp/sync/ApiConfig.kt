package com.jaake.lifeapp.sync

import android.content.Context

/** Apps Script 網頁 API 的網址與金鑰，在設定頁輸入。 */
object ApiConfig {
    private const val PREFS = "api"

    fun url(context: Context): String = prefs(context).getString("url", "").orEmpty()
    fun key(context: Context): String = prefs(context).getString("key", "").orEmpty()
    fun isSet(context: Context) = url(context).isNotBlank() && key(context).isNotBlank()

    fun save(context: Context, url: String, key: String) {
        prefs(context).edit().putString("url", url.trim()).putString("key", key.trim()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
