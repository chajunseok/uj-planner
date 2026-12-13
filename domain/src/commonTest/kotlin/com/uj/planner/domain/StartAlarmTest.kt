package com.uj.planner.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StartAlarmTest {
    private val day = LocalDate(2026, 12, 13)

    @Test
    fun `자정을 넘긴 분은 다음날 시각이 된다`() {
        assertEquals(LocalDateTime(2026, 12, 14, 1, 0), startOf(day, 25 * 60))
        assertEquals(LocalDateTime(2026, 12, 13, 9, 30), startOf(day, 9 * 60 + 30))
    }

    @Test
    fun `지금 뒤의 가장 이른 시작을 고른다`() {
        val starts = listOf(
            Start("지난 것", LocalDateTime(2026, 12, 13, 8, 0)),
            Start("나중", LocalDateTime(2026, 12, 13, 15, 0)),
            Start("다음", LocalDateTime(2026, 12, 13, 10, 0)),
        )
        assertEquals(LocalDateTime(2026, 12, 13, 10, 0), nextStartTime(starts, LocalDateTime(2026, 12, 13, 9, 0)))
    }

    @Test
    fun `지금 막 시작한 일정은 다음 알림이 아니다`() {
        val now = LocalDateTime(2026, 12, 13, 10, 0, 0, 500_000_000)
        assertNull(nextStartTime(listOf(Start("방금", LocalDateTime(2026, 12, 13, 10, 0))), now))
    }
}
