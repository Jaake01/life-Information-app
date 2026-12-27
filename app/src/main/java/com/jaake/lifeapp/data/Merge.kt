package com.jaake.lifeapp.data

/**
 * 三方合併：編輯畫面開著的時候，同一筆可能已經被同步更新（例如 Claude 改了時間）。
 * 只套用使用者真的改過的欄位，其他欄位保留最新版本，避免整筆蓋掉別人的修改。
 */
object Merge {
    data class Result(val item: Item, val conflict: Boolean)

    fun threeWay(original: Item, edited: Item, current: Item): Result {
        var conflict = false
        fun <T> pick(o: T, e: T, c: T): T = when {
            e == o -> c
            c == o || c == e -> e
            else -> { conflict = true; e } // 兩邊改了同一欄：以使用者剛存的為準，另一版進衝突紀錄
        }
        val merged = current.copy(
            type = pick(original.type, edited.type, current.type),
            title = pick(original.title, edited.title, current.title),
            body = pick(original.body, edited.body, current.body),
            tags = pick(original.tags, edited.tags, current.tags),
            startAt = pick(original.startAt, edited.startAt, current.startAt),
            endAt = pick(original.endAt, edited.endAt, current.endAt),
            allDay = pick(original.allDay, edited.allDay, current.allDay),
            remindAt = pick(original.remindAt, edited.remindAt, current.remindAt),
            repeat = pick(original.repeat, edited.repeat, current.repeat),
            done = pick(original.done, edited.done, current.done),
            pinned = pick(original.pinned, edited.pinned, current.pinned),
            color = pick(original.color, edited.color, current.color),
            // 使用者按了儲存，代表要留下這筆；即使另一邊剛刪掉也救回來
            deleted = edited.deleted,
        )
        return Result(merged, conflict)
    }
}
