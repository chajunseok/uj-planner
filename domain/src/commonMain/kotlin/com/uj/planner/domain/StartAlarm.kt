package com.uj.planner.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

/** 시작 시각에 알릴 일정 하나. [at] 은 24:00 을 넘긴 배치도 실제 날짜·시각으로 푼 값이다. */
data class Start(val title: String, val at: LocalDateTime)

private const val DAY_MIN = 24 * 60

/** 날짜와 자정 기준 분을 실제 시각으로. 1500 분이면 다음날 01:00 이다. */
fun startOf(date: LocalDate, startMin: Int): LocalDateTime {
    val min = startMin % DAY_MIN
    return LocalDateTime(date.plus(startMin / DAY_MIN, DateTimeUnit.DAY), LocalTime(min / 60, min % 60))
}

/** [now] 보다 뒤에 오는 가장 이른 시작 시각. 없으면 null. */
fun nextStartTime(starts: List<Start>, now: LocalDateTime): LocalDateTime? =
    starts.asSequence().map { it.at }.filter { it > now }.minOrNull()
