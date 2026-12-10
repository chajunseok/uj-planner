package com.uj.planner.data

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.uj.planner.domain.nowLocalDateTime
import com.uj.planner.domain.weekEndOf
import com.uj.planner.domain.weekStartOf

/**
 * 1 → 2: 고정 일정이 매주 반복하던 것에서 날짜마다 따로 있는 것으로 바뀌었다.
 *
 * - 옛 고정 일정은 옮기지 않고 전부 지운다. 반복 규칙을 날짜로 펼칠 기준이 없어서, 사용자가 주마다 새로 넣기로 했다.
 * - 다음 주 이후의 예정 배치를 지운다. 이제 그 주들은 사용자가 `가변 일정 배치` 를 눌러야 짜인다.
 * - 이번 주에 배치가 있으면 이미 배치를 시작한 주로 표시한다.
 *
 * 값이 전부 우리가 계산한 epochDay(Long) 라 문자열에 그대로 넣어도 주입될 여지가 없다.
 */
internal object Migration1To2 : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        val weekStart = weekStartOf(nowLocalDateTime().date)
        val ws = weekStart.toEpochDays()
        val we = weekEndOf(weekStart).toEpochDays()
        connection.execSQL("DROP TABLE `fixed_event`")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `fixed_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                "`date` INTEGER NOT NULL, `startMin` INTEGER NOT NULL, `durationMin` INTEGER NOT NULL)",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_fixed_event_date` ON `fixed_event` (`date`)")
        connection.execSQL("CREATE TABLE IF NOT EXISTS `planned_week` (`weekStart` INTEGER NOT NULL, PRIMARY KEY(`weekStart`))")
        connection.execSQL("DELETE FROM `placement` WHERE `status` = 'PLANNED' AND `date` > $we")
        connection.execSQL(
            "INSERT INTO `planned_week` (`weekStart`) SELECT $ws WHERE EXISTS (SELECT 1 FROM `placement` WHERE `date` BETWEEN $ws AND $we)",
        )
    }
}

/** 2 → 3: 고정 일정에 색이 생겼다. 기존 일정은 색 없이(회색) 둔다. */
internal object Migration2To3 : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `fixed_event` ADD COLUMN `colorIndex` INTEGER")
    }
}
