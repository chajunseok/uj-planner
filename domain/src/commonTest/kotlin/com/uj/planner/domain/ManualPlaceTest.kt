package com.uj.planner.domain

import com.uj.planner.domain.model.Slot
import kotlin.test.Test
import kotlin.test.assertEquals

class ManualPlaceTest {
    private val free = mapOf(1 to listOf(Slot(1, 9 * 60, 11 * 60)))

    @Test
    fun `빈칸 안에 통째로 들어가면 놓을 수 있다`() {
        assertEquals(PlaceCheck.OK, placeCheck(free, emptySet(), 1, 9 * 60, 120))
    }

    @Test
    fun `빈칸을 넘치면 놓을 수 없다`() {
        assertEquals(PlaceCheck.NOT_FREE, placeCheck(free, emptySet(), 1, 10 * 60, 90))
        assertEquals(PlaceCheck.NOT_FREE, placeCheck(free, emptySet(), 2, 9 * 60, 30))
    }

    @Test
    fun `같은 일정이 이미 있는 날에는 놓을 수 없다`() {
        assertEquals(PlaceCheck.SAME_DAY, placeCheck(free, setOf(1), 1, 9 * 60, 30))
    }

    @Test
    fun `누른 시각은 30분 칸의 시작으로 내린다`() {
        assertEquals(9 * 60 + 30, snapToGrid(9 * 60 + 59))
        assertEquals(9 * 60, snapToGrid(9 * 60))
    }
}
