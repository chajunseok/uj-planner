package com.uj.planner.ui.week

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uj.planner.data.PlaceOption
import com.uj.planner.data.PlannerRepository
import com.uj.planner.data.entity.FixedEventEntity
import com.uj.planner.data.entity.FlexTaskEntity
import com.uj.planner.data.entity.PlacementStatus
import com.uj.planner.domain.PlaceCheck
import com.uj.planner.domain.importDateOf
import com.uj.planner.domain.nowLocalDateTime
import com.uj.planner.domain.model.Slot
import com.uj.planner.domain.snapToGrid
import com.uj.planner.domain.weekEndOf
import com.uj.planner.ui.theme.TaskColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** 그리드에 그릴 블록 하나. 고정 일정이면 [status] 가 null 이고, 색을 고르지 않은 고정 일정은 [color] 도 null 이다. */
data class WeekBlock(
    val title: String,
    val dayOfWeek: Int,
    val startMin: Int,
    val endMin: Int,
    val fixedId: Long? = null,
    val placementId: Long? = null,
    val flexTaskId: Long? = null,
    val color: TaskColor? = null,
    val status: PlacementStatus? = null,
) {
    val isFixed get() = fixedId != null
    val key get() = if (isFixed) "f$fixedId" else "p$placementId"
}

data class UnplacedItem(val task: FlexTaskEntity, val missing: Int)

/** 빈 시간 [dayOfWeek]·[startMin] 에 놓을 가변 일정 고르기. */
data class PlacePicker(val weekStart: LocalDate, val dayOfWeek: Int, val startMin: Int, val options: List<PlaceOption>)

data class WeekUiState(
    val weekStart: LocalDate,
    val thisWeekStart: LocalDate,
    val blocks: List<WeekBlock>,
    val unplaced: List<UnplacedItem>,
    /** 이 주에 `가변 일정 배치` 를 눌렀다. 누르기 전에는 앱이 가변 일정을 놓지 않는다. */
    val isStarted: Boolean,
    /** 고정·가변 일정이 하나도 없다. 처음 실행한 상태. */
    val isEmpty: Boolean,
    val gridStartMin: Int,
    val gridEndMin: Int,
    /** 이 주에 고정 일정이 없을 때 지난주 것. 불러오기를 권한다. 지나간 주이거나 이 주에 하나라도 있으면 비어 있다. */
    val importable: List<FixedEventEntity> = emptyList(),
) {
    val isThisWeek get() = weekStart == thisWeekStart
    val isPast get() = weekStart < thisWeekStart
}

private const val DEFAULT_GRID_START = 8 * 60
private const val DEFAULT_GRID_END = 24 * 60

@OptIn(ExperimentalCoroutinesApi::class)
class WeekViewModel(private val repository: PlannerRepository) : ViewModel() {
    private val weekStart = MutableStateFlow(repository.currentWeekStart())

    val state: StateFlow<WeekUiState?> = weekStart.flatMapLatest { start ->
        combine(
            repository.observeFixedEvents(start, weekEndOf(start)).combine(
                start.minus(1, DateTimeUnit.WEEK).let { prev -> repository.observeFixedEvents(prev, weekEndOf(prev)) },
            ) { now, prev -> now to prev },
            repository.observeFlexTasks(),
            repository.observeWeek(start),
            repository.observeUnplaced(start).combine(repository.observeWeekStarted(start)) { u, started -> u to started },
            repository.observeAvailability(),
        ) { (fixed, prevFixed), tasks, placements, (unplaced, started), availability ->
            val tasksById = tasks.associateBy { it.id }
            val blocks = fixed.map {
                WeekBlock(it.title, it.dayOfWeek, it.startMin, it.startMin + it.durationMin, fixedId = it.id, color = it.colorIndex?.let(TaskColor::of))
            } + placements.mapNotNull { p ->
                val task = tasksById[p.flexTaskId] ?: return@mapNotNull null
                WeekBlock(
                    task.title, p.date.dayOfWeek.isoDayNumber, p.startMin, p.endMin,
                    placementId = p.id, flexTaskId = task.id, color = TaskColor.of(task.colorIndex), status = p.status,
                )
            }
            val thisWeek = repository.currentWeekStart()
            val today = nowLocalDateTime().date
            val starts = availability.map { it.startMin } + blocks.map { it.startMin } + DEFAULT_GRID_START
            val ends = availability.map { it.endMin } + blocks.map { it.endMin } + DEFAULT_GRID_END
            WeekUiState(
                weekStart = start,
                thisWeekStart = thisWeek,
                // 못함·버림은 자리를 비운 것이라 그 위에 새 배치가 놓일 수 있다. 먼저 그려서 살아 있는 블록이 위로 오게 한다.
                blocks = blocks.sortedBy { it.status != PlacementStatus.MISSED && it.status != PlacementStatus.DROPPED },
                // 지나간 주는 다시 짤 수 없고, 배치를 시작하지 않은 주는 아직 못 넣은 게 아니다.
                isStarted = started,
                unplaced = if (start < thisWeek || !started) emptyList() else unplaced.mapNotNull { u ->
                    tasksById[u.taskId]?.let { UnplacedItem(it, u.missing) }
                },
                isEmpty = fixed.isEmpty() && tasks.isEmpty(),
                gridStartMin = starts.min() / 60 * 60,
                gridEndMin = (ends.max() + 59) / 60 * 60,
                importable = if (fixed.isEmpty() && start >= thisWeek) prevFixed.filter { importDateOf(it.date, today) != null } else emptyList(),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _freeSlots = MutableStateFlow<Map<Int, List<Slot>>>(emptyMap())

    /** 옮기는 중인 블록이 들어갈 수 있는 빈칸. 옮기는 중이 아니면 비어 있다. */
    val freeSlots: StateFlow<Map<Int, List<Slot>>> = _freeSlots.asStateFlow()

    fun shiftWeek(delta: Long) {
        weekStart.value = weekStart.value.plus(delta, DateTimeUnit.WEEK)
    }

    fun goToThisWeek() {
        weekStart.value = repository.currentWeekStart()
    }

    fun markDone(placementId: Long) = resolve(placementId, PlacementStatus.DONE)

    fun drop(placementId: Long) = resolve(placementId, PlacementStatus.DROPPED)

    private fun resolve(placementId: Long, status: PlacementStatus) {
        viewModelScope.launch { repository.resolveMissed(mapOf(placementId to status)) }
    }

    /** `가변 일정 배치` — 직접 놓은 자리는 두고 남은 횟수를 채운다. */
    fun startPlacing() {
        viewModelScope.launch { repository.recomputeWeek(weekStart.value) }
    }

    /** `다시 짜기` — 손으로 놓거나 옮긴 자리까지 풀고 처음부터 다시 짠다. */
    fun replan() {
        viewModelScope.launch { repository.recomputeWeek(weekStart.value, resetPins = true) }
    }

    private val _picker = MutableStateFlow<PlacePicker?>(null)

    /** 빈 시간을 눌러 띄운 가변 일정 고르기. 닫혀 있으면 null. */
    val picker: StateFlow<PlacePicker?> = _picker.asStateFlow()

    fun openPicker(dayOfWeek: Int, minute: Int) {
        val week = weekStart.value
        val startMin = snapToGrid(minute)
        viewModelScope.launch {
            val options = repository.placeOptions(week, dayOfWeek, startMin) ?: return@launch
            _picker.value = PlacePicker(week, dayOfWeek, startMin, options)
        }
    }

    fun closePicker() {
        _picker.value = null
    }

    fun place(taskId: Long) {
        val p = _picker.value ?: return
        _picker.value = null
        viewModelScope.launch {
            // 시트를 연 사이 그 자리가 막혔다. 새로 계산한 목록으로 다시 띄워 못 놓는 이유를 보여 준다.
            if (repository.placeTask(taskId, p.weekStart, p.dayOfWeek, p.startMin) != PlaceCheck.OK) openPicker(p.dayOfWeek, p.startMin)
        }
    }

    private val _imported = MutableStateFlow<List<FixedEventEntity>?>(null)

    /** 방금 지난주에서 불러온 고정 일정. 되돌리기 안내가 떠 있는 동안만 있다. */
    val imported: StateFlow<List<FixedEventEntity>?> = _imported.asStateFlow()

    private val _failure = MutableStateFlow<String?>(null)

    /** 불러오기·되돌리기가 실패했을 때 알릴 말. 알린 뒤 [clearFailure] 로 비운다. */
    val failure: StateFlow<String?> = _failure.asStateFlow()

    /** 지난주 일정 [events] 를 한 주 뒤로 복사한다. 받는 주가 이미 차 있으면 저장소가 아무것도 넣지 않는다. */
    fun importFixed(events: List<FixedEventEntity>) = launchCatching("불러오지 못했어요") {
        repository.importFixedEvents(events).takeIf { it.isNotEmpty() }?.let { _imported.value = it }
    }

    fun undoImport() {
        val events = _imported.value ?: return
        _imported.value = null
        launchCatching("되돌리지 못했어요") { repository.deleteFixedEvents(events) }
    }

    fun clearFailure() {
        _failure.value = null
    }

    private fun launchCatching(failureText: String, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 트랜잭션이라 반쯤 저장된 것은 없다. 앱을 죽이지 않고 알리기만 한다.
                _failure.value = failureText
            }
        }
    }

    fun clearImported() {
        _imported.value = null
    }

    fun beginMove(placementId: Long) {
        viewModelScope.launch { _freeSlots.value = repository.freeSlotsForMove(placementId) }
    }

    /** @param target 놓은 자리(요일, 시작 분). 놓을 수 없는 곳이라 취소됐으면 null. */
    fun endMove(placementId: Long, target: Pair<Int, Int>?) {
        _freeSlots.value = emptyMap()
        if (target == null) return
        viewModelScope.launch { repository.movePlacement(placementId, target.first, target.second) }
    }
}
