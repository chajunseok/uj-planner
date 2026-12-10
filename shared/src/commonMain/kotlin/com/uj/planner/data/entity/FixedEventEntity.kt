package com.uj.planner.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.uj.planner.domain.model.FixedBlock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber

/** 그 날짜에만 있는 고정 일정. 매주 반복하지 않는다 — 주마다 사용자가 새로 넣는다. */
@Entity(tableName = "fixed_event", indices = [Index("date")])
data class FixedEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val date: LocalDate,
    val startMin: Int,
    val durationMin: Int,
    /** [com.uj.planner.ui.theme.TaskColor] 의 순서. null 이면 색 없는 회색 블록이다. */
    val colorIndex: Int? = null,
) {
    val dayOfWeek: Int get() = date.dayOfWeek.isoDayNumber

    fun toBlock() = FixedBlock(dayOfWeek, startMin, durationMin)
}
