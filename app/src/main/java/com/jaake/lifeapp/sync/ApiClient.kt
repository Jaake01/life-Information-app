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

    /** 暫時性的問題（網路、伺服器忙線），稍後重試可能會好 */
    class RetryableException(message: String) : IOException(message)

    /** 設定錯誤（金鑰不對、部署權限不對），重試也沒用，要使用者處理 */
    class ApiException(message: String) : Exception(message)

    fun call(action: String, extra: JSONObject.() -> Unit = {}): JSONObject {
        val body = JSONObject().put("key", key).put("action", action).apply(extra)
        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(JSON))
            .build()
        client.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val msg = "HTTP ${res.code}：${text.take(200)}"
                if (res.code >= 500 || res.code == 429) throw RetryableException(msg)
                throw ApiException(if (res.code == 404) "找不到這個網址，請檢查是不是部署後的 /exec 網址" else msg)
            }
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                // 部署權限不對時，Google 會回一個 HTML 登入頁
                throw RetryableException("回應不是 JSON（檢查部署的「誰可以存取」是否為所有人）：${text.take(120)}")
            }
            if (!json.optBoolean("ok")) {
                val err = json.optString("error", "未知錯誤")
                if (err.contains("金鑰") || err.contains("API_KEY")) throw ApiException(err)
                throw RetryableException(err)
            }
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
