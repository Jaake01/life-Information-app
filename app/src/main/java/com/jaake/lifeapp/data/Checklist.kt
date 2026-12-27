package com.jaake.lifeapp.data

/**
 * 記事裡的清單。直接用純文字存在 body（「- [ ] 牛奶」「- [x] 雞蛋」），
 * 所以在試算表和 Claude 那邊也看得懂、改得動，不用加欄位。
 */
object Checklist {
    /** checked 為 null 代表一般文字行 */
    data class Line(val checked: Boolean?, val text: String)

    private val MARKER = Regex("""^\s*(?:[-*]\s+)?\[( |x|X|✓|v|V)?](?:\s(.*))?$""")

    fun parse(body: String): List<Line> = body.split("\n").map { raw ->
        val m = MARKER.find(raw)
        if (m == null) Line(null, raw)
        else Line(m.groupValues[1].isNotBlank(), m.groupValues[2])
    }

    fun format(lines: List<Line>): String = lines.joinToString("\n") {
        when (it.checked) {
            null -> it.text
            true -> "- [x] ${it.text}"
            false -> "- [ ] ${it.text}"
        }
    }

    fun has(body: String): Boolean = body.lineSequence().any { MARKER.matches(it) }

    /** 切換第 index 行的勾選狀態 */
    fun toggle(body: String, index: Int): String = format(
        parse(body).mapIndexed { i, l -> if (i == index && l.checked != null) l.copy(checked = !l.checked) else l }
    )

    /** 一般文字 → 每行一個項目（空行略過） */
    fun fromText(body: String): String =
        format(parse(body).filter { it.checked != null || it.text.isNotBlank() }.map { it.copy(checked = it.checked ?: false) })

    fun toText(body: String): String = parse(body).joinToString("\n") { it.text }

    fun stripMarker(line: String): String = MARKER.find(line)?.groupValues?.get(2) ?: line

    /** 已勾選／全部 */
    fun progress(body: String): Pair<Int, Int> {
        val checks = parse(body).mapNotNull { it.checked }
        return checks.count { it } to checks.size
    }
}
