package com.uj.planner.domain

import com.uj.planner.domain.model.Slot

/** 사용자가 빈 시간을 눌러 가변 일정을 직접 놓을 수 있는가. */
enum class PlaceCheck { OK, NOT_FREE, SAME_DAY }

/**
 * 직접 놓기 판정. 고르기 시트가 못 놓는 이유를 보여 줄 때와 저장소가 저장 전에 검증할 때 같은 함수를 쓴다.
 *
 * @param free [freeSlots] 의 결과 — 지난 시간·고정 일정·기존 배치를 이미 뺀 빈칸.
 * @param takenDays 이 일정이 이번 주에 이미 자리를 받은 요일. 같은 일정은 하루 한 번이다.
 */
fun placeCheck(free: Map<Int, List<Slot>>, takenDays: Set<Int>, dayOfWeek: Int, startMin: Int, durationMin: Int): PlaceCheck =
    when {
        dayOfWeek in takenDays -> PlaceCheck.SAME_DAY
        free[dayOfWeek]?.fits(startMin, startMin + durationMin) != true -> PlaceCheck.NOT_FREE
        else -> PlaceCheck.OK
    }

/** 누른 시각을 배치 격자에 맞춘다. 누른 칸의 시작으로 내린다. */
fun snapToGrid(minute: Int): Int = minute / GRID_MIN * GRID_MIN
