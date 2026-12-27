package com.jaake.lifeapp.data

object Search {
    private fun words(q: String) = q.trim().lowercase().split(Regex("""\s+""")).filter { it.isNotEmpty() && it != "#" && it != "＃" }

    /** 標題符合的排前面，其次是還沒完成的，再來依修改時間 */
    fun find(items: List<Item>, query: String): List<Item> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        return items.filter { item ->
            val title = item.title.lowercase()
            val body = item.body.lowercase()
            val tags = item.tagList.map { it.lowercase() }
            words.all { w ->
                if (w.startsWith("#") || w.startsWith("＃")) tags.any { it.startsWith(w.drop(1)) }
                else w in title || w in body || tags.any { w in it }
            }
        }.sortedWith(
            compareByDescending<Item> { i -> words.any { it in i.title.lowercase() } }.thenBy { it.isFinished }.thenByDescending { it.updatedAt }
        )
    }

    /** 內容裡第一個符合處的前後文 */
    fun snippet(body: String, query: String): String? {
        val flat = body.replace('\n', ' ')
        val at = words(query).map { flat.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull() ?: return null
        val from = (at - 12).coerceAtLeast(0)
        return (if (from > 0) "…" else "") + flat.substring(from, (at + 48).coerceAtMost(flat.length)) + if (at + 48 < flat.length) "…" else ""
    }
}
