package com.uj.planner.data

import androidx.room.Transactor.SQLiteTransactionType
import androidx.room.useWriterConnection
import com.uj.planner.data.entity.DayAvailabilityEntity
import com.uj.planner.data.entity.FixedEventEntity
import com.uj.planner.data.entity.FlexTaskEntity
import com.uj.planner.data.entity.PlacementEntity
import com.uj.planner.data.entity.PlacementStatus
import com.uj.planner.data.entity.PlannedWeekEntity
import com.uj.planner.domain.Cutoff
import com.uj.planner.domain.Start
import com.uj.planner.domain.startOf
import com.uj.planner.domain.PlaceCheck
import com.uj.planner.domain.placeCheck
import com.uj.planner.domain.cutoffFor
import com.uj.planner.domain.fits
import com.uj.planner.domain.importDateOf
import com.uj.planner.domain.freeSlots
import com.uj.planner.domain.minuteOfDay
import com.uj.planner.domain.model.FlexTaskSpec
import com.uj.planner.domain.model.PlannedSlot
import com.uj.planner.domain.model.ScheduleInput
import com.uj.planner.domain.model.ScheduleResult
import com.uj.planner.domain.model.Slot
import com.uj.planner.domain.model.Unplaced
import com.uj.planner.domain.nowLocalDateTime
import com.uj.planner.domain.remainingSpecs
import com.uj.planner.domain.schedule
import com.uj.planner.domain.weekEndOf
import com.uj.planner.domain.weekStartOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/**
 * 밀린 일정을 처리한 결과. [moved] 는 새로 잡힌 자리, [unplaced] 는 빈칸이 없어 못 옮긴 일정이다.
 * [movedIds] 는 [moved] 가 저장된 배치의 id 로, [PlannerRepository.undoResolve] 에 되돌려 준다.
 */
data class ResolveResult(
    val moved: List<PlannedSlot> = emptyList(),
    val unplaced: List<Unplaced> = emptyList(),
    val movedIds: List<Long> = emptyList(),
)

/** 빈 시간을 눌렀을 때 고를 수 있는 가변 일정 하나. [remaining] 은 이번 주에 남은 횟수, [check] 는 그 자리에 놓을 수 있는가. */
data class PlaceOption(val task: FlexTaskEntity, val remaining: Int, val check: PlaceCheck)

/**
 * DAO 를 묶는 곳이자 **스케줄러를 호출하는 유일한 지점**이다.
 * 가변 배치가 바뀌는 경로는 [startWeek]·[recomputeWeek]·[resolveMissed]·[movePlacement]·[placeTask] 뿐이고,
 * 모두 사용자가 누른 것에서 시작한다. 일정이나 가용 시간을 저장해도 배치는 저절로 바뀌지 않는다.
 */
class PlannerRepository(
    private val db: PlannerDatabase,
    private val now: () -> LocalDateTime = ::nowLocalDateTime,
) {
    private val fixedEvents = db.fixedEvents()
    private val flexTasks = db.flexTasks()
    private val placements = db.placements()
    private val availability = db.availability()
    private val plannedWeeks = db.plannedWeeks()

    /**
     * 쓰기 트랜잭션 하나.
     *
     * room-ktx 의 `withTransaction` 은 aar 로만 나와 공용 코드에서 쓸 수 없다. 플랫폼에 따라
     * 달라지는 세부는 이 함수 하나에 가두고, 부르는 쪽 아홉 군데는 모양을 그대로 둔다.
     */
    private suspend fun <T> tx(block: suspend () -> T): T =
        db.useWriterConnection { it.withTransaction(SQLiteTransactionType.IMMEDIATE) { block() } }

    fun currentWeekStart(): LocalDate = weekStartOf(now().date)

    fun observeFixedEvents(from: LocalDate, to: LocalDate): Flow<List<FixedEventEntity>> = fixedEvents.observeBetween(from, to)

    /** 사용자가 [weekStart] 주에 `가변 일정 배치` 를 눌렀는가. */
    fun observeWeekStarted(weekStart: LocalDate): Flow<Boolean> = plannedWeeks.observeStarted(weekStart)

    /**
     * [from] 전날부터 일주일 안에 시작하는 고정 일정과 아직 하지 않은 배치. 시작 시각 알림이 쓴다.
     * 전날을 넣는 것은 자정을 넘겨 시작하는 배치가 전날 날짜로 저장되기 때문이다.
     * 알림이 울릴 때마다 다시 읽으므로 일주일이면 충분하다.
     */
    fun observeStarts(from: LocalDate): Flow<List<Start>> {
        val since = from.minus(1, DateTimeUnit.DAY)
        val until = from.plus(1, DateTimeUnit.WEEK)
        return combine(fixedEvents.observeBetween(since, until), placements.observeBetween(since, until), flexTasks.observeAll()) { fixed, placed, tasks ->
            val titles = tasks.associate { it.id to it.title }
            fixed.map { Start(it.title, startOf(it.date, it.startMin)) } +
                placed.filter { it.status == PlacementStatus.PLANNED }
                    .mapNotNull { p -> titles[p.flexTaskId]?.let { Start(it, startOf(p.date, p.startMin)) } }
        }
    }

    fun observeFlexTasks(): Flow<List<FlexTaskEntity>> = flexTasks.observeAll()

    fun observeAvailability(): Flow<List<DayAvailabilityEntity>> = availability.observeAll()

    fun observeWeek(weekStart: LocalDate): Flow<List<PlacementEntity>> =
        placements.observeBetween(weekStart, weekEndOf(weekStart))

    /** 자리를 못 받은 가변 일정. 저장하지 않고 그때그때 계산하므로 앱을 다시 열어도 사라지지 않는다. */
    fun observeUnplaced(weekStart: LocalDate): Flow<List<Unplaced>> =
        combine(flexTasks.observeAll(), observeWeek(weekStart)) { tasks, placed ->
            remainingSpecs(tasks.map { it.toSpec() }, placed.fulfilledCounts()).map { Unplaced(it.id, it.timesPerWeek) }
        }

    /** 끝났는데 아직 했음·못함·버림을 확인받지 못한 배치. */
    suspend fun overdue(): List<PlacementEntity> {
        val at = now()
        return placements.getOverdue(at.date, at.minuteOfDay())
    }

    // 아래 쓰기는 배치를 다시 짜지 않는다. 겹치거나 조건과 어긋난 배치는 사용자가 `다시 짜기` 를 눌러야 바뀐다.
    // 저장 전에 도메인 모델로 한 번 변환해 불변식을 검사한다. 이 클래스가 DB 의 유일한 작성자이므로
    // 여기서 막으면 잘못된 행이 생기지 않는다 — 한 행이라도 잘못되면 이후 모든 재계산이 실패하기 때문이다.

    /**
     * 고정 일정은 날짜당 한 줄이라, 한 주에서 여러 요일을 고른 등록은 여러 줄이 된다.
     *
     * @param replacing 편집 중이던 줄들([fixedEventSeries]). 지우고 [events] 로 바꾼다.
     * @throws IllegalArgumentException 값이 도메인 불변식을 어길 때. 아무것도 저장하지 않는다.
     */
    suspend fun saveFixedEvents(events: List<FixedEventEntity>, replacing: List<FixedEventEntity> = emptyList()) = tx {
        events.forEach { it.toBlock() }
        replacing.forEach { fixedEvents.delete(it) }
        events.forEach { fixedEvents.upsert(it.copy(id = 0)) }
    }

    /**
     * 지난주 고정 일정 [events] 를 한 주 뒤 같은 요일·시각에 복사한다. 원본은 그대로 둔다. 이미 지난 날은 뺀다.
     * 받는 주에 고정 일정이 하나라도 있으면 아무것도 넣지 않는다 — 화면이 늦게 갱신돼 두 번 눌려도 한 번만 들어간다.
     *
     * @return 넣은 줄(id 포함). 되돌리기가 이것만 지운다. 넣은 게 없으면 비어 있다.
     * @throws IllegalArgumentException 값이 도메인 불변식을 어길 때. 아무것도 저장하지 않는다.
     */
    suspend fun importFixedEvents(events: List<FixedEventEntity>): List<FixedEventEntity> = tx {
        val today = now().date
        val copies = events.mapNotNull { e -> importDateOf(e.date, today)?.let { e.copy(id = 0, date = it) } }
        val target = copies.firstOrNull()?.let { weekStartOf(it.date) } ?: return@tx emptyList()
        if (fixedEvents.getBetween(target, weekEndOf(target)).isNotEmpty()) return@tx emptyList()
        copies.forEach { it.toBlock() }
        copies.map { it.copy(id = fixedEvents.upsert(it)) }
    }

    suspend fun deleteFixedEvents(events: List<FixedEventEntity>) = tx { events.forEach { fixedEvents.delete(it) } }

    /**
     * [id] 와 함께 등록된 줄들 — 같은 주에서 이름·시작·길이가 같고 요일만 다른 것. 사용자에게는 이것이 일정 하나다.
     * 한 줄만 편집 대상으로 삼으면, 나머지 요일을 다시 고르는 순간 같은 줄이 두 번 생긴다.
     */
    suspend fun fixedEventSeries(id: Long): List<FixedEventEntity> = tx {
        val one = fixedEvents.getById(id) ?: return@tx emptyList()
        val weekStart = weekStartOf(one.date)
        fixedEvents.getBetween(weekStart, weekEndOf(weekStart))
            .filter { it.title == one.title && it.startMin == one.startMin && it.durationMin == one.durationMin }
    }

    /** @throws IllegalArgumentException 값이 도메인 불변식을 어길 때. 아무것도 저장하지 않는다. */
    suspend fun saveFlexTask(task: FlexTaskEntity) = tx {
        task.toSpec()
        flexTasks.upsert(task)
    }

    /** 이 일정의 배치도 함께 지워진다(외래키 CASCADE). 빈 껍데기 블록이 남지 않는다. */
    suspend fun deleteFlexTask(task: FlexTaskEntity) = tx { flexTasks.delete(task) }

    /** @throws IllegalArgumentException 값이 도메인 불변식을 어길 때. 아무것도 저장하지 않는다. */
    suspend fun saveAvailability(days: List<DayAvailabilityEntity>) = tx {
        days.forEach { it.toSlot() }
        availability.upsertAll(days)
    }

    /**
     * [task] 를 지금 저장하면 이번 주 어디에 놓일지. 저장할 때와 같은 계산을 쓰되 아무것도 쓰지 않는다.
     *
     * @throws IllegalArgumentException 값이 도메인 불변식을 어길 때.
     */
    suspend fun previewFlexTask(task: FlexTaskEntity): List<PlannedSlot> = tx {
        val tasks = flexTasks.getAll().filter { it.id != task.id } + task
        val plan = planWeek(currentWeekStart(), now(), tasks) { it.flexTaskId == task.id }
        plan?.result?.planned.orEmpty().filter { it.taskId == task.id }
    }

    /**
     * [weekStart] 주의 아직 시작하지 않은 예정 배치를 지우고 남은 횟수를 다시 배치한다. 그 주를 배치한 주로 표시한다.
     * 완료·못함·버림, 이미 지나갔거나 진행 중인 배치, 손으로 놓거나 옮긴 배치는 건드리지 않는다.
     * 단 손으로 옮긴 자리가 나중에 생긴 고정 일정이나 줄어든 가용 시간과 부딪히면 그 고정은 풀린다.
     *
     * `가변 일정 배치` 버튼은 기본값으로, `다시 짜기` 는 [resetPins] = true 로 부른다.
     *
     * @param resetPins true 면 손으로 놓거나 옮긴 배치도 풀고 처음부터 다시 짠다.
     * @return 자리가 없어 못 넣은 일정. 지나간 주라면 아무것도 하지 않고 빈 목록을 돌려준다.
     */
    suspend fun recomputeWeek(
        weekStart: LocalDate = currentWeekStart(),
        resetPins: Boolean = false,
    ): List<Unplaced> = tx {
        val plan = planWeek(weekStart, now(), flexTasks.getAll()) { resetPins }
            ?: return@tx emptyList()
        plannedWeeks.insert(PlannedWeekEntity(weekStart))
        placements.deleteByIds(plan.stale)
        placements.insertAll(plan.result.planned.map { PlacementEntity.from(it, weekStart) })
        plan.result.unplaced
    }

    /**
     * 빈 시간 [dayOfWeek]·[startMin] 을 눌렀을 때 고를 수 있는 가변 일정. 이번 주에 횟수가 남은 것이 앞에 온다.
     * 지나간 주면 null.
     */
    suspend fun placeOptions(weekStart: LocalDate, dayOfWeek: Int, startMin: Int): List<PlaceOption>? = tx {
        val (week, free) = placeContext(weekStart) ?: return@tx null
        val fulfilled = week.fulfilledCounts()
        flexTasks.getAll()
            .map { task ->
                val remaining = (task.timesPerWeek - (fulfilled[task.id] ?: 0)).coerceAtLeast(0)
                PlaceOption(task, remaining, placeCheck(free, week.takenDays(task.id), dayOfWeek, startMin, task.durationMin))
            }
            .sortedWith(compareBy<PlaceOption> { it.remaining == 0 }.thenByDescending { it.task.priority }.thenBy { it.task.title })
    }

    /**
     * 사용자가 빈 시간을 눌러 가변 일정 [taskId] 를 직접 놓는다. 놓은 자리는 고정되어 `다시 짜기` 전까지 유지된다.
     * 배치 버튼을 누르기 전인 주에도 놓을 수 있고, 그 주를 배치한 주로 표시하지는 않는다.
     *
     * @return 놓지 못했으면 그 이유. 일정이 없거나 지나간 주면 [PlaceCheck.NOT_FREE].
     */
    suspend fun placeTask(taskId: Long, weekStart: LocalDate, dayOfWeek: Int, startMin: Int): PlaceCheck = tx {
        val task = flexTasks.getAll().find { it.id == taskId } ?: return@tx PlaceCheck.NOT_FREE
        val (week, free) = placeContext(weekStart) ?: return@tx PlaceCheck.NOT_FREE
        val check = placeCheck(free, week.takenDays(taskId), dayOfWeek, startMin, task.durationMin)
        if (check == PlaceCheck.OK) {
            val slot = PlannedSlot(taskId, dayOfWeek, startMin, startMin + task.durationMin)
            placements.insertAll(listOf(PlacementEntity.from(slot, weekStart).copy(pinned = true)))
        }
        check
    }

    /** 배치 [placementId] 를 옮길 수 있는 요일별 빈칸. 옮길 수 없는 배치면 빈 맵. */
    suspend fun freeSlotsForMove(placementId: Long): Map<Int, List<Slot>> =
        tx { moveContext(placementId)?.second.orEmpty() }

    /**
     * 사용자가 블록을 손으로 옮긴다. 옮긴 자리는 고정되어 이후 재계산에서도 유지된다.
     *
     * @return 그 자리가 비어 있지 않아 옮기지 못했으면 false.
     */
    suspend fun movePlacement(placementId: Long, dayOfWeek: Int, startMin: Int): Boolean = tx {
        val (placement, free) = moveContext(placementId) ?: return@tx false
        val endMin = startMin + placement.endMin - placement.startMin
        if (free[dayOfWeek]?.fits(startMin, endMin) != true) return@tx false
        val date = weekStartOf(placement.date).plus(dayOfWeek - 1L, DateTimeUnit.DAY)
        placements.update(placement.copy(date = date, startMin = startMin, endMin = endMin, pinned = true))
        true
    }

    /**
     * 밀린 일정에 대한 답을 반영한다. `못함` 만, 이번 주 남은 빈칸에, 이미 짜인 배치를 건드리지 않고 다시 넣는다.
     * 지난 주의 `못함` 은 이월하지 않는다 — 새 주는 주당 횟수를 새로 받으므로 이월하면 횟수를 넘긴다.
     * 아직 끝나지 않은 예정 배치에도 쓸 수 있다(미리 완료, 이번 주 버림).
     *
     * @param decisions 배치 id → [PlacementStatus.DONE]·[PlacementStatus.MISSED]·[PlacementStatus.DROPPED] 중 하나.
     */
    suspend fun resolveMissed(decisions: Map<Long, PlacementStatus>): ResolveResult = tx {
        require(PlacementStatus.PLANNED !in decisions.values) { "PLANNED 는 밀린 일정에 대한 답이 아니다" }
        // 아직 답을 받지 않은 배치에만 적용한다. 같은 답이 두 번 들어와도 재배치가 두 번 생기지 않고,
        // 이미 완료·버림으로 확정된 배치를 덮어쓰지도 않는다.
        val pending = placements.getByIds(decisions.keys).filter { it.status == PlacementStatus.PLANNED }
        pending.forEach { placements.setStatus(it.id, decisions.getValue(it.id)) }

        // 시계는 한 번만 읽는다. 두 번 읽으면 주가 바뀌는 순간에 주 시작일과 절단점이 어긋난다.
        val at = now()
        val weekStart = weekStartOf(at.date)
        val missedCounts = pending
            .filter { decisions[it.id] == PlacementStatus.MISSED && it.date >= weekStart }
            .groupingBy { it.flexTaskId }
            .eachCount()
        if (missedCounts.isEmpty()) return@tx ResolveResult()

        val cutoff = checkNotNull(cutoffFor(weekStart, at)) { "이번 주에는 항상 절단점이 있다" }
        val specs = flexTasks.getAll().filter { it.id in missedCounts }.map { it.toSpec(times = missedCounts.getValue(it.id)) }
        val week = placements.getBetween(weekStart, weekEndOf(weekStart))
        val result = schedule(scheduleInput(weekStart, cutoff, specs, week))
        val ids = placements.insertAll(result.planned.map { PlacementEntity.from(it, weekStart) })
        ResolveResult(result.planned, result.unplaced, ids)
    }

    /**
     * [resolveMissed] 의 답 하나를 무른다. 그 답으로 새로 잡힌 자리([ResolveResult.movedIds])를 지우고 다시 확인 대기로 돌린다.
     *
     * @return 무를 수 없는 상태라 아무것도 바꾸지 않았으면 false. 새로 잡힌 자리가 그 사이 재계산으로 바뀌었거나
     *   이미 답을 받았다면, 되돌릴 때 그 자리가 남아 주당 횟수를 넘기게 된다.
     */
    suspend fun undoResolve(placementId: Long, movedIds: List<Long>): Boolean = tx {
        val answered = placements.getByIds(listOf(placementId)).singleOrNull()
        val moved = placements.getByIds(movedIds)
        val intact = moved.size == movedIds.size && moved.all { it.status == PlacementStatus.PLANNED }
        if (answered == null || answered.status == PlacementStatus.PLANNED || !intact) return@tx false
        placements.deleteByIds(movedIds)
        placements.setStatus(placementId, PlacementStatus.PLANNED)
        true
    }

    /** `못함` 으로 답했지만 다시 넣을 빈칸이 없던 배치를 이번 주에서 포기한다. 포기한 횟수는 채운 것으로 쳐서 다시 배치하지 않는다. */
    suspend fun dropMissed(placementId: Long) = tx {
        val placement = placements.getByIds(listOf(placementId)).singleOrNull()
        if (placement?.status == PlacementStatus.MISSED) placements.setStatus(placementId, PlacementStatus.DROPPED)
    }

    /** 다시 짠 결과. [stale] 은 새 배치로 바꿔 넣을 기존 배치의 id. */
    private class WeekPlan(val stale: List<Long>, val result: ScheduleResult)

    /**
     * [weekStart] 주를 [tasks] 로 다시 짜면 어떻게 되는지 계산만 한다. 지나간 주면 null.
     *
     * @param resetPins 이 배치의 고정을 풀고 다시 놓을 것인가.
     */
    private suspend fun planWeek(
        weekStart: LocalDate,
        at: LocalDateTime,
        tasks: List<FlexTaskEntity>,
        resetPins: (PlacementEntity) -> Boolean,
    ): WeekPlan? {
        val cutoff = cutoffFor(weekStart, at) ?: return null
        // 가용 시간에서 고정 일정만 뺀 것. 손으로 옮긴 자리가 아직 유효한지는 여기에 들어가는지로 본다.
        val open = freeSlots(scheduleInput(weekStart, cutoff, emptyList(), emptyList()))
        val (stale, kept) = placements.getBetween(weekStart, weekEndOf(weekStart)).partition {
            val stillValid = open[it.date.dayOfWeek.isoDayNumber]?.fits(it.startMin, it.endMin) == true
            it.copy(pinned = it.pinned && stillValid && !resetPins(it)).isReplaceable(at.date, at.minuteOfDay())
        }
        val specs = remainingSpecs(tasks.map { it.toSpec() }, kept.fulfilledCounts())
        return WeekPlan(stale.map { it.id }, schedule(scheduleInput(weekStart, cutoff, specs, kept)))
    }

    /** 옮길 배치와, 그 배치만 들어낸 상태의 빈칸. 예정 상태가 아니거나 지나간 주의 배치면 null. */
    private suspend fun moveContext(placementId: Long): Pair<PlacementEntity, Map<Int, List<Slot>>>? {
        val placement = placements.getByIds(listOf(placementId)).singleOrNull()
            ?.takeIf { it.status == PlacementStatus.PLANNED } ?: return null
        val weekStart = weekStartOf(placement.date)
        val cutoff = cutoffFor(weekStart, now()) ?: return null
        val others = placements.getBetween(weekStart, weekEndOf(weekStart)).filter { it.id != placementId }
        return placement to freeSlots(scheduleInput(weekStart, cutoff, emptyList(), others))
    }

    /** 직접 놓을 때 보는 그 주의 배치와 빈칸. 지나간 주면 null. */
    private suspend fun placeContext(weekStart: LocalDate): Pair<List<PlacementEntity>, Map<Int, List<Slot>>>? {
        val cutoff = cutoffFor(weekStart, now()) ?: return null
        val week = placements.getBetween(weekStart, weekEndOf(weekStart))
        return week to freeSlots(scheduleInput(weekStart, cutoff, emptyList(), week))
    }

    /** 예정·완료 배치가 자리를 차지한 것으로 본다. 고정 일정은 [weekStart] 주의 것만 피한다. */
    private suspend fun scheduleInput(
        weekStart: LocalDate,
        cutoff: Cutoff,
        specs: List<FlexTaskSpec>,
        weekPlacements: List<PlacementEntity>,
    ) = ScheduleInput(
        availability = availability.getAll().map { it.toSlot() },
        fixed = fixedEvents.getBetween(weekStart, weekEndOf(weekStart)).map { it.toBlock() },
        tasks = specs,
        existing = weekPlacements
            .filter { it.status == PlacementStatus.PLANNED || it.status == PlacementStatus.DONE }
            .map { it.toPlanned() },
        fromDay = cutoff.fromDay,
        fromMin = cutoff.fromMin,
    )
}

/** 일정 id → 이번 주에 자리를 받은 횟수. `못함` 은 자리를 받지 못한 것으로 친다. */
private fun List<PlacementEntity>.fulfilledCounts(): Map<Long, Int> =
    filter { it.status != PlacementStatus.MISSED }.groupingBy { it.flexTaskId }.eachCount()

/** 일정 [taskId] 가 자리를 차지한 요일. 스케줄러의 하루 한 번 규칙과 같게 예정·완료만 센다. */
private fun List<PlacementEntity>.takenDays(taskId: Long): Set<Int> =
    filter { it.flexTaskId == taskId && (it.status == PlacementStatus.PLANNED || it.status == PlacementStatus.DONE) }
        .map { it.date.dayOfWeek.isoDayNumber }
        .toSet()
