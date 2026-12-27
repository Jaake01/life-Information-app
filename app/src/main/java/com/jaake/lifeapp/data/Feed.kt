package com.jaake.lifeapp.data

import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 對應試算表 feed 分頁一列：抓到的特價（之後還有演唱會）消息。APP 只讀，不改。 */
data class FeedEntry(
    val id: String,
    val kind: String = KIND_DEAL,
    val dedupeKey: String = "",
    val title: String = "",
    val brand: String = "",
    val dealStart: String = "",
    val dealEnd: String = "",
    val price: String = "",
    val url: String = "",
    val sourceName: String = "",
    val firstSeen: String = "",
    val stage: String = "",
) {
    val start: LocalDate? get() = date(dealStart)
    val end: LocalDate? get() = date(dealEnd)

    /** 例：11/16–11/21、11/16 起、到 11/21、日期未定 */
    val periodLabel: String
        get() {
            fun f(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth}"
            val s = start
            val e = end
            return when {
                s != null && e != null -> if (s == e) f(s) else "${f(s)}–${f(e)}"
                s != null -> "${f(s)} 起"
                e != null -> "到 ${f(e)}"
                else -> "日期未定"
            }
        }

    /** 已經結束的特價。沒寫結束日的，開始（或收到）7 天後當作過期，和 deals.py 的 OPEN_END_DAYS 相同 */
    fun isOver(today: LocalDate): Boolean {
        val last = end ?: (start ?: date(firstSeen))?.plusDays(7) ?: return false
        return last.isBefore(today)
    }

    /** 例：3 天後開始、今天開始、剩 2 天、最後一天、進行中 */
    fun status(today: LocalDate): String {
        val s = start
        val e = end
        return when {
            isOver(today) -> "已結束"
            s != null && s.isAfter(today) -> ChronoUnit.DAYS.between(today, s).let { if (it == 1L) "明天開始" else "$it 天後開始" }
            e == today -> "最後一天"
            s == today -> "今天開始"
            e != null -> "剩 ${ChronoUnit.DAYS.between(today, e)} 天"
            s != null -> "進行中"
            else -> "日期未定"
        }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("dedupe_key", dedupeKey).put("title", title)
        .put("artist_or_brand", brand).put("deal_start", dealStart).put("deal_end", dealEnd)
        .put("price", price).put("url", url).put("source_name", sourceName)
        .put("first_seen", firstSeen).put("stage", stage)

    companion object {
        const val KIND_DEAL = "deal"

        fun fromJson(o: JSONObject) = FeedEntry(
            id = o.optString("id"),
            kind = o.optString("kind").ifBlank { KIND_DEAL },
            dedupeKey = o.optString("dedupe_key"),
            title = o.optString("title"),
            brand = o.optString("artist_or_brand"),
            dealStart = o.optString("deal_start"),
            dealEnd = o.optString("deal_end"),
            price = o.optString("price"),
            url = o.optString("url"),
            sourceName = o.optString("source_name"),
            firstSeen = o.optString("first_seen"),
            stage = o.optString("stage"),
        )

        private fun date(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().take(10)) }.getOrNull()
    }
}

/** 對應 mutes 分頁一列：「沒興趣」封鎖清單。scope = event（value 是 dedupe_key）或 brand（value 是品牌）。 */
data class Mute(val id: String, val scope: String, val value: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("scope", scope).put("value", value)

    fun matches(f: FeedEntry): Boolean = when (scope) {
        SCOPE_EVENT -> value == f.dedupeKey
        SCOPE_BRAND -> value == f.brand
        else -> false
    }

    companion object {
        const val SCOPE_EVENT = "event"
        const val SCOPE_BRAND = "brand"

        fun fromJson(o: JSONObject) = Mute(o.optString("id"), o.optString("scope"), o.optString("value"))
    }
}
