package com.jaake.lifeapp.sync

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 呼叫 Apps Script 網頁 API。Apps Script 收到 POST 後會 302 轉址到
 * script.googleusercontent.com 取回結果，OkHttp 會自動跟著轉址（改用 GET）。
 */
class ApiClient(private val url: String, private val key: String) {

    class ApiException(message: String) : IOException(message)

    fun call(action: String, extra: JSONObject.() -> Unit = {}): JSONObject {
        val body = JSONObject().put("key", key).put("action", action).apply(extra)
        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(JSON))
            .build()
        client.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw ApiException("HTTP ${res.code}：${text.take(200)}")
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                // 部署權限不對時，Google 會回一個 HTML 登入頁
                throw ApiException("回應不是 JSON（檢查部署的「誰可以存取」是否為所有人）：${text.take(120)}")
            }
            if (!json.optBoolean("ok")) throw ApiException(json.optString("error", "未知錯誤"))
            return json
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
