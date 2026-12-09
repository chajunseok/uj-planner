package com.uj.planner.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.datetime.LocalDate

/** 사용자가 `가변 일정 배치` 를 누른 주. 이 표시가 없는 주에는 앱이 가변 일정을 놓지 않는다. */
@Entity(tableName = "planned_week")
data class PlannedWeekEntity(@PrimaryKey val weekStart: LocalDate)
