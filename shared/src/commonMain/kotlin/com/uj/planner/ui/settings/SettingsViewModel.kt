package com.uj.planner.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uj.planner.data.BackupException
import com.uj.planner.data.PlannerRepository
import com.uj.planner.data.entity.DayAvailabilityEntity
import com.uj.planner.domain.GRID_MIN
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 종료는 다음 날 06:00 까지 허용한다. 그보다 늦으면 다음 날 아침 일정과 구분이 안 된다. */
const val LATEST_END_MIN = 30 * 60
const val MIDNIGHT = 24 * 60

class SettingsViewModel(private val repository: PlannerRepository) : ViewModel() {
    // 아직 저장되지 않은 변경(요일 → 값). 화면은 저장된 값 위에 이것을 덮어 보여 준다.
    // 버튼을 빠르게 연달아 눌러도 매번 최신 값에서 계산되므로 누른 횟수만큼 정확히 움직인다.
    private val edits = MutableStateFlow<Map<Int, DayAvailabilityEntity>>(emptyMap())

    /** 월요일부터 7줄. */
    val days: StateFlow<List<DayAvailabilityEntity>> =
        combine(repository.observeAvailability(), edits) { saved, local -> saved.map { local[it.dayOfWeek] ?: it } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow<String?>(null)

    /** 방금 한 일의 결과나 실패 이유. */
    val message: StateFlow<String?> = _message.asStateFlow()

    // 메인 스레드에서만 읽고 쓴다.
    private var saving = false

    /** 30분 단위로 시작·종료를 옮긴다. 범위를 벗어나거나 시작이 종료를 넘는 변경은 무시한다. */
    fun shift(dayOfWeek: Int, startSteps: Int = 0, endSteps: Int = 0) {
        val day = days.value.find { it.dayOfWeek == dayOfWeek } ?: return
        val changed = day.copy(startMin = day.startMin + startSteps * GRID_MIN, endMin = day.endMin + endSteps * GRID_MIN)
        if (changed.startMin < 0 || changed.endMin > LATEST_END_MIN || changed.startMin >= changed.endMin) return
        stage(listOf(changed))
    }

    /** 직접 넣은 시작 시각. 받아들일 수 없으면 이유를 돌려준다. */
    fun setStart(dayOfWeek: Int, startMin: Int): String? {
        val day = days.value.find { it.dayOfWeek == dayOfWeek } ?: return null
        if (startMin !in 0 until MIDNIGHT) return "00:00부터 23:59까지 넣을 수 있어요"
        if (startMin >= day.endMin) return "종료 시각보다 앞이어야 해요"
        stage(listOf(day.copy(startMin = startMin)))
        return null
    }

    /** 직접 넣은 종료 시각. 시작보다 이르면 다음 날로 본다(01:00 → 25:00). 받아들일 수 없으면 이유를 돌려준다. */
    fun setEnd(dayOfWeek: Int, endMin: Int): String? {
        val day = days.value.find { it.dayOfWeek == dayOfWeek } ?: return null
        if (endMin !in 0 until MIDNIGHT) return "00:00부터 23:59까지 넣을 수 있어요. 자정은 00:00"
        if (endMin == day.startMin) return "시작과 같은 시각은 넣을 수 없어요"
        val end = if (endMin < day.startMin) endMin + MIDNIGHT else endMin
        if (end > LATEST_END_MIN) return "종료는 다음 날 06:00까지 넣을 수 있어요"
        stage(listOf(day.copy(endMin = end)))
        return null
    }

    /** [from] 요일의 시간대를 [to] 요일들에 그대로 적용한다. */
    fun copy(from: Int, to: IntRange) {
        val source = days.value.find { it.dayOfWeek == from } ?: return
        stage(to.map { source.copy(dayOfWeek = it) })
    }

    /** 완료한 일정은 두고, 손으로 옮긴 자리까지 풀어 이번 주를 처음부터 다시 짠다. */
    fun replan() {
        viewModelScope.launch {
            try {
                val missing = repository.recomputeWeek(resetPins = true).sumOf { it.missing }
                _message.value = if (missing == 0) "이번 주를 다시 짰어요" else "다시 짰어요. ${missing}회는 빈 시간이 모자라 못 넣었어요"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = e.message ?: "다시 짜지 못했어요"
            }
        }
    }

    /**
     * 파일로 내보낸다.
     *
     * 어디에 어떻게 쓰는지는 플랫폼마다 달라 [write] 로 받는다 — 안드로이드는 SAF 의 Uri,
     * iOS 는 문서 선택기의 URL 이다. 결과를 알리는 방식은 양쪽이 같아서 여기 남는다.
     */
    fun exportWith(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
                _message.value = "파일로 내보냈어요"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "내보내지 못했어요: ${e.message.orEmpty()}"
            }
        }
    }

    /**
     * 지금 데이터를 파일의 내용으로 바꾼다.
     *
     * [read] 가 던지는 예외 중 [BackupException] 만 "아무것도 바뀌지 않은 실패" 로 보고 이유를
     * 알린다. 나머지는 전부 DB 가 이미 닫혔을 수 있다고 보고 [restart] 로 넘긴다 — 플랫폼이
     * 무엇을 던지든 이 규칙은 같다.
     */
    fun importWith(read: suspend () -> Unit, restart: () -> Unit) {
        // 가져오기는 DB 를 닫는다. 가용 시간 저장이 도는 중이면 그 저장이 깨진다.
        if (saving) {
            _message.value = "시간대를 저장하는 중이에요. 잠시 뒤에 다시 눌러 주세요"
            return
        }
        viewModelScope.launch {
            // 시작했으면 화면을 떠나도 끝까지 간다. 중간에 취소되면 DB 는 닫혔는데 다시 시작은 안 된 채로 남는다.
            withContext(NonCancellable) {
                try {
                    read()
                    restart()
                } catch (e: BackupException) {
                    _message.value = e.message
                } catch (e: Exception) {
                    restart()
                }
            }
        }
    }

    private fun stage(changed: List<DayAvailabilityEntity>) {
        edits.update { it + changed.associateBy { day -> day.dayOfWeek } }
        _message.value = null
        drain()
    }

    /**
     * 쌓인 변경을 저장한다. 저장은 주 전체를 다시 짜는 트랜잭션이라 한 번에 하나만 돌리고,
     * 그 사이에 들어온 변경은 다음 바퀴에 한꺼번에 저장한다 — 네 번 눌러도 트랜잭션은 한두 번이다.
     * 화면을 떠나도 쌓인 변경은 끝까지 저장한다(NonCancellable).
     */
    private fun drain() {
        if (saving) return
        saving = true
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    while (true) {
                        val batch = edits.value
                        if (batch.isEmpty()) break
                        repository.saveAvailability(batch.values.toList())
                        // 저장된 값이 관찰 쪽에 도착한 뒤에 덮어쓰기를 걷는다. 먼저 걷으면 잠깐 옛 값이 비친다.
                        repository.observeAvailability().first { saved -> saved.containsAll(batch.values) }
                        edits.update { current -> current.filterNot { (day, value) -> batch[day] == value } }
                    }
                } catch (e: Exception) {
                    edits.value = emptyMap()
                    _message.value = e.message ?: "저장하지 못했어요"
                } finally {
                    saving = false
                }
            }
        }
    }
}
