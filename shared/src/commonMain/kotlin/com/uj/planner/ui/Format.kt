package com.uj.planner.ui

import com.uj.planner.domain.model.Window
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number

/** 월요일부터. `DAY_NAMES[dayOfWeek - 1]`. */
val DAY_NAMES = listOf("월", "화", "수", "목", "금", "토", "일")

val Window.label: String
    get() = when (this) {
        Window.MORNING -> "아침"
        Window.AFTERNOON -> "오후"
        Window.EVENING -> "저녁"
        Window.ANY -> "아무때나"
    }

/** 두 자리 0 채움. String.format 은 JVM 전용이라 공용 코드로 옮길 수 없어서 직접 만든다. */
fun pad2(value: Int): String = value.toString().padStart(2, '0')

/** 자정 기준 분 → "19:30". 24:00 을 넘은 값은 다음 날 시각으로 접는다(25:00 → "01:00"). 단 정확히 24:00 은 "24:00". */
fun formatTime(min: Int): String =
    if (min == 24 * 60) "24:00" else "${pad2(min / 60 % 24)}:${pad2(min % 60)}"

fun formatRange(startMin: Int, endMin: Int): String = "${formatTime(startMin)} – ${formatTime(endMin)}"

/** 90 → "1시간 30분". */
fun formatDuration(min: Int): String {
    val h = min / 60
    val m = min % 60
    return when {
        h == 0 -> "${m}분"
        m == 0 -> "${h}시간"
        else -> "${h}시간 ${m}분"
    }
}

/** 53dp 열에 들어가는 이름. 공백을 빼고 앞 두 글자. */
fun abbreviate(title: String): String = title.replace(" ", "").take(2)

/** "12.5 토". 지난 일정처럼 이번 주가 아닐 수 있는 날짜에 쓴다 — 요일만으로는 어느 주인지 알 수 없다. */
fun formatDay(date: LocalDate): String = "${date.month.number}.${date.day} ${DAY_NAMES[date.dayOfWeek.isoDayNumber - 1]}"
