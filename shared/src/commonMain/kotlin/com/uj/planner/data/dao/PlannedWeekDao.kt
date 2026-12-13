package com.uj.planner.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.uj.planner.data.entity.PlannedWeekEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

@Dao
interface PlannedWeekDao {
    @Query("SELECT EXISTS(SELECT 1 FROM planned_week WHERE weekStart = :weekStart)")
    fun observeStarted(weekStart: LocalDate): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(week: PlannedWeekEntity)
}
