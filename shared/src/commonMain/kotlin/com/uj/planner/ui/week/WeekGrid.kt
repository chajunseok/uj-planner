package com.uj.planner.ui.week

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.uj.planner.data.entity.PlacementStatus
import com.uj.planner.domain.GRID_MIN
import com.uj.planner.domain.fits
import com.uj.planner.domain.minuteOfDay
import com.uj.planner.domain.model.Slot
import com.uj.planner.ui.DAY_NAMES
import com.uj.planner.ui.pad2
import com.uj.planner.ui.theme.AxisStyle
import com.uj.planner.ui.theme.PlannerColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

/**
 * 30분 한 행의 **최소** 높이. 실제 높이는 남는 높이에 맞춰 늘어난다 — [WeekGrid] 참고.
 *
 * 이 값 아래로는 줄이지 않는다. 블록의 2행(시작 시각)이 높이 44dp 부터 나오고, 그보다 얇아지면
 * 손가락으로 집기도 어렵다. 높이가 모자라면 줄이는 대신 스크롤한다.
 */
private val MIN_ROW_HEIGHT = 22.dp
private val AXIS_WIDTH = 32.dp
private val GRID_END_PADDING = 8.dp
private val GRID_TOP_PADDING = 8.dp
private val GRID_BOTTOM_PADDING = 16.dp
private val DETAIL_CARD_WIDTH = 196.dp
private const val SCROLL_WAIT_MS = 500L

/** 옮기는 중인 블록이 지금 가리키는 자리. [valid] 가 false 면 거기엔 놓을 수 없다. */
data class MoveTarget(val block: WeekBlock, val dayOfWeek: Int, val startMin: Int, val valid: Boolean) {
    val endMin get() = startMin + block.endMin - block.startMin
}

/** 넓힌 요일 열이 다른 열의 몇 배인지. 플립7 본화면에서 넓힌 열이 약 150dp, 나머지가 두세 글자 폭이 된다. */
private const val EXPANDED_WEIGHT = 4f

/** 요일 열의 폭 비율. 머리줄과 그리드가 이 하나를 같이 써야 열이 맞는다. */
private fun dayWeight(dayOfWeek: Int, expandedDay: Int?) = if (dayOfWeek == expandedDay) EXPANDED_WEIGHT else 1f

private class GridGeometry(gridWidth: Dp, expandedDay: Int?, val rowHeight: Dp, private val gridStartMin: Int) {
    private val widths: List<Dp>
    private val starts: List<Dp>

    init {
        val unit = (gridWidth - AXIS_WIDTH - GRID_END_PADDING) / (1..7).sumOf { dayWeight(it, expandedDay).toDouble() }.toFloat()
        widths = (1..7).map { unit * dayWeight(it, expandedDay) }
        starts = widths.runningFold(AXIS_WIDTH) { x, w -> x + w }.dropLast(1)
    }

    val columnsEnd: Dp get() = starts.last() + widths.last()
    fun x(dayOfWeek: Int): Dp = starts[dayOfWeek - 1]
    fun width(dayOfWeek: Int): Dp = widths[dayOfWeek - 1]

    /** [x] 가 든 요일. 열 바깥이면 가까운 끝 열(왼쪽이면 월, 오른쪽이면 일). */
    fun dayAt(x: Dp): Int = (1..7).firstOrNull { x < starts[it - 1] + widths[it - 1] } ?: 7
    fun y(min: Int): Dp = rowHeight * ((min - gridStartMin) / GRID_MIN.toFloat())
    fun height(startMin: Int, endMin: Int): Dp = y(endMin) - y(startMin)
}

/**
 * 요일·날짜 머리줄. 아래 [WeekGrid] 와 열이 맞도록 같은 축 폭과 여백, 같은 열 비율을 쓴다.
 * 요일을 누르면 [onDayTap] 으로 알린다 — 그 열을 넓혀 이름을 다 보이게 하는 데 쓴다.
 */
@Composable
fun DayHeader(weekStart: LocalDate, today: LocalDate, expandedDay: Int?, onDayTap: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Spacer(Modifier.width(AXIS_WIDTH))
        DAY_NAMES.forEachIndexed { i, name ->
            val date = weekStart.plus(i, DateTimeUnit.DAY)
            val isToday = date == today
            val expanded = expandedDay == i + 1
            val labelColor = when {
                isToday -> MaterialTheme.colorScheme.primary
                i >= 5 -> PlannerColors.Faint
                else -> PlannerColors.Muted
            }
            Column(
                Modifier.weight(dayWeight(i + 1, expandedDay))
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (expanded) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    // selectable 이라 TalkBack 이 펼친 상태를 "선택됨" 으로 읽는다.
                    .selectable(selected = expanded, role = Role.Tab) { onDayTap(i + 1) }
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    name,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                    color = labelColor,
                )
                Box(
                    Modifier.padding(top = 2.dp).size(24.dp)
                        .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        date.day.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        Spacer(Modifier.width(GRID_END_PADDING))
    }
}

/**
 * 7열 시간 그리드.
 *
 * 예정 블록은 길게 눌러 끌 수 있다. 놓을 수 있는지는 [freeSlots] 로 판정하는데, 이는 스케줄러가 쓰는 것과 같은 계산이다.
 * 빈 곳을 누르면 [onEmptyTap] 으로 그 칸을 알린다.
 *
 * @param selected 탭해서 상세 카드를 띄운 블록.
 * @param detail 상세 카드의 내용.
 */
@Composable
fun WeekGrid(
    state: WeekUiState,
    now: LocalDateTime,
    freeSlots: Map<Int, List<Slot>>,
    selected: WeekBlock?,
    onSelect: (WeekBlock?) -> Unit,
    onMoveStart: (WeekBlock) -> Unit,
    onMoveTarget: (MoveTarget?) -> Unit,
    onMoveEnd: (WeekBlock, MoveTarget?) -> Unit,
    /** 빈 시간을 눌렀다(요일, 분). null 이면 빈 시간을 눌러도 아무 일도 없다. */
    onEmptyTap: ((Int, Int) -> Unit)?,
    /** 넓혀 둔 요일. [DayHeader] 에 넘긴 것과 같은 값이어야 열이 맞는다. */
    expandedDay: Int?,
    modifier: Modifier = Modifier,
    detail: @Composable (WeekBlock) -> Unit,
) {
    val density = LocalDensity.current

    // 스크롤을 안쪽에 둔다. 스크롤 모디파이어는 안의 내용에 무한 높이를 주므로, 창 높이는 그 바깥에서 재야 한다.
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gridWidth = maxWidth
        val rows = (state.gridEndMin - state.gridStartMin) / GRID_MIN
        // 남는 높이가 있으면 행을 늘려 하루가 화면을 채우게 한다. 모자라면 최소 높이를 지키고 스크롤한다.
        // 플립7 본화면에서는 이 계산이 예전 고정값 22dp 와 거의 같은 값을 낸다 — 그 값 자체가 한 화면에 맞춰 잡은 것이라서다.
        val rowHeight = when {
            !constraints.hasBoundedHeight -> MIN_ROW_HEIGHT
            else -> ((maxHeight - GRID_TOP_PADDING - GRID_BOTTOM_PADDING) / rows).coerceAtLeast(MIN_ROW_HEIGHT)
        }
        val gridHeight = rowHeight * rows
        val geometry = remember(gridWidth, expandedDay, rowHeight, state.gridStartMin) {
            GridGeometry(gridWidth, expandedDay, rowHeight, state.gridStartMin)
        }
        // 끄는 블록과 끌린 거리를 따로 둔다. 거리는 픽셀마다 바뀌므로 그리기 단계(graphicsLayer)와 아래 derivedStateOf
        // 안에서만 읽는다 — 그래야 손가락이 움직일 때마다 모든 블록이 다시 구성되지 않는다.
        var dragging by remember { mutableStateOf<WeekBlock?>(null) }
        var dragOffset by remember { mutableStateOf(Offset.Zero) }

        // 가리키는 자리는 30분·한 열 단위로만 바뀐다. derivedStateOf 라 값이 바뀔 때만 읽는 쪽이 다시 구성된다.
        val target by remember(freeSlots, geometry, density) {
            derivedStateOf {
                dragging?.let { block ->
                    with(density) {
                        // 블록 가운데가 든 열. 열 폭이 요일마다 다를 수 있어 폭으로 나누지 않고 경계와 비교한다.
                        val center = geometry.x(block.dayOfWeek) + geometry.width(block.dayOfWeek) / 2 + dragOffset.x.toDp()
                        val day = geometry.dayAt(center)
                        val row = ((geometry.y(block.startMin).toPx() + dragOffset.y) / rowHeight.toPx()).roundToInt()
                        val start = state.gridStartMin + row * GRID_MIN
                        val valid = freeSlots[day]?.fits(start, start + block.endMin - block.startMin) == true
                        MoveTarget(block, day, start, valid)
                    }
                }
            }
        }
        LaunchedEffect(target) { onMoveTarget(target) }
        // 끌기 콜백은 블록이 바뀔 때만 다시 만들어지므로, 그 안에서 보는 값은 최신으로 따로 잡아 둔다.
        val latestTarget by rememberUpdatedState(target)
        val latestOnMoveStart by rememberUpdatedState(onMoveStart)
        val latestOnMoveEnd by rememberUpdatedState(onMoveEnd)

        val scroll = rememberScrollState()
        // 주가 바뀔 때만 이번 주면 지금 시각으로 내린다. 편집에서 돌아오면 같은 주라 보던 자리를 지킨다.
        var lastWeek by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(state.weekStart) {
            val week = state.weekStart.toString()
            if (week == lastWeek) return@LaunchedEffect
            lastWeek = week
            val viewport = maxHeight
            if (!state.isThisWeek || !constraints.hasBoundedHeight) return@LaunchedEffect
            // 현재 시각선이 창의 위에서 1/3 쯤 오게 한다 — 지난 일정도 조금 보이게.
            val target = with(density) { (GRID_TOP_PADDING + geometry.y(now.minuteOfDay()) - viewport / 3).roundToPx() }
            if (target <= 0) return@LaunchedEffect
            // 첫 배치가 끝나 스크롤 범위가 잡힌 뒤에 옮긴다. 하루가 창에 다 들어가면 범위가 0 으로 남으니 잠깐만 기다린다 —
            // 계속 기다리면 나중에 창이 줄어들 때 옛 위치로 끌려간다.
            withTimeoutOrNull(SCROLL_WAIT_MS) { snapshotFlow { scroll.maxValue }.first { it > 0 } } ?: return@LaunchedEffect
            scroll.scrollTo(target)
        }

        // 스크롤이 패딩·높이보다 앞에 온다. 그래야 스크롤 노드는 창 높이로 남고 그 안의 그리드만 gridHeight 로 자란다.
        Box(
            Modifier.verticalScroll(scroll)
                .padding(top = GRID_TOP_PADDING, bottom = GRID_BOTTOM_PADDING)
                .fillMaxWidth()
                .height(gridHeight),
        ) {
            GridBackground(state, now, geometry)

            if (onEmptyTap != null) {
                // 블록보다 먼저 그려 아래에 깐다. 블록 위를 누르면 블록이 받고, 빈 곳을 누를 때만 여기로 온다.
                val latestOnEmptyTap by rememberUpdatedState(onEmptyTap)
                Box(
                    Modifier.matchParentSize().pointerInput(geometry) {
                        detectTapGestures { offset ->
                            val x = offset.x.toDp()
                            if (x < AXIS_WIDTH || x >= geometry.columnsEnd) return@detectTapGestures
                            val minute = state.gridStartMin + (offset.y / rowHeight.toPx() * GRID_MIN).toInt()
                            latestOnEmptyTap(geometry.dayAt(x), minute)
                        }
                    },
                )
            }

            if (dragging != null) {
                freeSlots.values.flatten().forEach { slot ->
                    val start = slot.startMin.coerceAtLeast(state.gridStartMin)
                    val end = slot.endMin.coerceAtMost(state.gridEndMin)
                    if (end > start) {
                        Box(
                            Modifier.offset(geometry.x(slot.dayOfWeek), geometry.y(start))
                                .size(geometry.width(slot.dayOfWeek), geometry.height(start, end))
                                .padding(horizontal = 2.dp, vertical = 1.dp)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), RoundedCornerShape(BLOCK_RADIUS)),
                        )
                    }
                }
                target?.takeIf { it.valid }?.let { t ->
                    Box(
                        Modifier.offset(geometry.x(t.dayOfWeek), geometry.y(t.startMin))
                            .size(geometry.width(t.dayOfWeek), geometry.height(t.startMin, t.endMin))
                            .padding(horizontal = 2.dp, vertical = 1.dp)
                            .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(BLOCK_RADIUS)),
                    )
                }
            }

            val today = now.date
            val nowMin = now.minuteOfDay()
            state.blocks.forEach { block ->
                val isDragged = dragging?.key == block.key
                val date = state.weekStart.plus(block.dayOfWeek - 1L, DateTimeUnit.DAY)
                val inProgress = block.status == PlacementStatus.PLANNED && date == today && nowMin in block.startMin until block.endMin
                val movable = block.status == PlacementStatus.PLANNED && !state.isPast
                val cell = Modifier.offset(geometry.x(block.dayOfWeek), geometry.y(block.startMin))
                    .size(geometry.width(block.dayOfWeek), geometry.height(block.startMin, block.endMin))

                if (isDragged) BlockGhost(block, cell)
                BlockView(
                    block = block,
                    inProgress = inProgress,
                    dragging = isDragged,
                    modifier = cell
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer {
                            if (isDragged) {
                                translationX = dragOffset.x
                                translationY = dragOffset.y
                                scaleX = 1.08f
                                scaleY = 1.08f
                                shadowElevation = 6.dp.toPx()
                            }
                        }
                        .then(
                            if (!movable) Modifier else Modifier.pointerInput(block) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragOffset = Offset.Zero
                                        dragging = block
                                        latestOnMoveStart(block)
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount
                                    },
                                    onDragEnd = {
                                        latestOnMoveEnd(block, latestTarget?.takeIf { it.valid })
                                        dragging = null
                                    },
                                    onDragCancel = {
                                        latestOnMoveEnd(block, null)
                                        dragging = null
                                    },
                                )
                            },
                        )
                        .clickable { onSelect(block) },
                )
            }

            NowLine(state, now, geometry)

            if (selected != null) {
                // 카드 바깥을 누르면 닫힌다.
                Box(
                    Modifier.matchParentSize().zIndex(2f)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(null) },
                )
                val x = (geometry.x(selected.dayOfWeek) + geometry.width(selected.dayOfWeek) / 2 - DETAIL_CARD_WIDTH / 2)
                    .coerceIn(8.dp, gridWidth - DETAIL_CARD_WIDTH - 8.dp)
                // 블록 아래에 띄우되, 그리드 아래쪽 블록이면 카드가 잘리지 않게 위로 올린다.
                val below = geometry.y(selected.endMin) + 4.dp
                val y = if (below + 140.dp > gridHeight) (geometry.y(selected.startMin) - 144.dp).coerceAtLeast(0.dp) else below
                Box(Modifier.offset(x, y).width(DETAIL_CARD_WIDTH).zIndex(3f)) { detail(selected) }
            }
        }
    }
}

/** 시간선, 시간축 숫자, 오늘 열. */
@Composable
private fun GridBackground(state: WeekUiState, now: LocalDateTime, geometry: GridGeometry) {
    val scheme = MaterialTheme.colorScheme
    val todayColumn = now.dayOfWeek.isoDayNumber.takeIf { state.isThisWeek }

    if (todayColumn != null) {
        Box(
            Modifier.offset(x = geometry.x(todayColumn))
                .size(geometry.width(todayColumn), geometry.height(state.gridStartMin, state.gridEndMin))
                .background(PlannerColors.TodayColumn, RoundedCornerShape(8.dp)),
        )
    }
    for (min in state.gridStartMin..state.gridEndMin step 60) {
        Box(
            Modifier.offset(AXIS_WIDTH, geometry.y(min)).fillMaxWidth().padding(end = AXIS_WIDTH + GRID_END_PADDING)
                .height(1.dp).background(scheme.surfaceVariant),
        )
        if (min < state.gridEndMin) {
            Text(
                pad2(min / 60 % 24),
                style = AxisStyle,
                color = PlannerColors.Faint,
                textAlign = TextAlign.End,
                modifier = Modifier.offset(y = geometry.y(min) - 6.dp).width(AXIS_WIDTH - 4.dp),
            )
        }
    }
}

/** 현재 시각선. 블록에 가려지지 않도록 블록 다음에 그린다. */
@Composable
private fun NowLine(state: WeekUiState, now: LocalDateTime, geometry: GridGeometry) {
    val nowMin = now.minuteOfDay()
    if (!state.isThisWeek || nowMin !in state.gridStartMin..state.gridEndMin) return
    val x = geometry.x(now.dayOfWeek.isoDayNumber)
    val color = MaterialTheme.colorScheme.error
    Box(Modifier.offset(x, geometry.y(nowMin) - 1.dp).size(geometry.width(now.dayOfWeek.isoDayNumber), 2.dp).background(color))
    Box(Modifier.offset(x - 4.dp, geometry.y(nowMin) - 4.dp).size(8.dp).background(color, CircleShape))
}
