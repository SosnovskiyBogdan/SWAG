package com.mochyy.mochymusic.viewmodels

import java.time.LocalDate

internal data class HistoryRange(val first: LocalDate?, val last: LocalDate?) {
    val valid get() = first == null || last == null || first <= last
    operator fun contains(day: LocalDate) = (first == null || day >= first) && (last == null || day <= last)

    companion object {
        fun recent(today: LocalDate, days: Int): HistoryRange {
            require(days > 0)
            return HistoryRange(today.minusDays(days - 1L), today)
        }
    }
}

internal fun historyClock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "%d:%02d:%02d".format(java.util.Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
}
