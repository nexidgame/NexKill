package com.nex.kill

/** Status proses paksa-berhenti lewat layanan aksesibilitas (dipakai bersama Activity dan Service). */
object KillController {
    class Result(val ok: Int, val skipped: Int, val ramBefore: Long)

    @Volatile var active = false
    var queue: List<AppItem> = emptyList()
    var index = 0
    var ok = 0
    var skipped = 0
    var ramBefore = 0L
    @Volatile private var result: Result? = null

    fun begin(items: List<AppItem>, ram: Long) {
        queue = items
        index = 0
        ok = 0
        skipped = 0
        ramBefore = ram
        result = null
        active = true
    }

    fun finish() {
        active = false
        result = Result(ok, skipped, ramBefore)
    }

    fun takeResult(): Result? {
        val r = result
        result = null
        return r
    }
}
