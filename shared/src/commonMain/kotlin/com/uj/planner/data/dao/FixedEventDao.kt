package com.uj.planner.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import com.uj.planner.data.entity.FixedEventEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

@Dao
interface FixedEventDao {
    @Query("SELECT * FROM fixed_event WHERE date BETWEEN :from AND :to ORDER BY date, startMin")
    fun observeBetween(from: LocalDate, to: LocalDate): Flow<List<FixedEventEntity>>

    @Query("SELECT * FROM fixed_event WHERE date BETWEEN :from AND :to")
    suspend fun getBetween(from: LocalDate, to: LocalDate): List<FixedEventEntity>

    @Query("SELECT * FROM fixed_event WHERE id = :id")
    suspend fun getById(id: Long): FixedEventEntity?

    @Upsert
    suspend fun upsert(event: FixedEventEntity): Long

    @Delete
    suspend fun delete(event: FixedEventEntity)
}
