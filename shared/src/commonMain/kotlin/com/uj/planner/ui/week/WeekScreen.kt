package com.uj.planner.ui.week

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uj.planner.domain.nowLocalDateTime
import com.uj.planner.domain.weekEndOf
import com.uj.planner.domain.weekOfMonth
import com.uj.planner.ui.edit.EditKind
import com.uj.planner.ui.icons.UjIcons
import com.uj.planner.ui.missed.MissedSheet
import com.uj.planner.ui.missed.MissedViewModel
import com.uj.planner.ui.theme.PlannerColors
import com.uj.planner.ui.theme.serif
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.number

private val ORDINALS = listOf("첫째", "둘째", "셋째", "넷째", "다섯째")

/** 현재 시각. 현재 시각선과 "진행 중" 표시가 따라 움직이도록 30초마다 갱신한다. */
@Composable
fun rememberNow(): LocalDateTime {
    val now by produceState(nowLocalDateTime()) {
        while (true) {
            delay(30_000)
            value = nowLocalDateTime()
        }
    }
    return now
}

/**
 * @param onEdit 편집 화면으로. id 가 null 이면 새 일정. 날짜는 보고 있던 주의 시작일 — 새 고정 일정이 들어갈 주다.
 */
@Composable
fun WeekScreen(
    viewModel: WeekViewModel,
    missedViewModel: MissedViewModel,
    onEdit: (EditKind, Long?, LocalDate) -> Unit,
    onSettings: () -> Unit,
) {
    MissedSheet(missedViewModel)
    val state = viewModel.state.collectAsStateWithLifecycle().value ?: return
    val picker by viewModel.picker.collectAsStateWithLifecycle()
    picker?.let { PlacePickerSheet(it, onPick = viewModel::place, onDismiss = viewModel::closePicker) }
    val edit = { kind: EditKind, id: Long? -> onEdit(kind, id, state.weekStart) }
    val freeSlots by viewModel.freeSlots.collectAsStateWithLifecycle()
    val now = rememberNow()
    var selected by remember { mutableStateOf<WeekBlock?>(null) }
    var moveTarget by remember { mutableStateOf<MoveTarget?>(null) }
    var moving by remember { mutableStateOf<WeekBlock?>(null) }
    var unplacedExpanded by rememberSaveable { mutableStateOf(false) }
    // 요일을 누르면 그 열을 넓혀 이름을 다 보이게 한다. 같은 요일을 다시 누르면 접는다.
    var expandedDay by rememberSaveable { mutableStateOf<Int?>(null) }
    // 블록이 다시 짜이면 띄워 둔 카드가 가리키던 자리가 사라진다.
    LaunchedEffect(state.blocks) { selected = selected?.takeIf { it in state.blocks } }
    // 닫은 주는 이 화면이 살아 있는 동안 다시 권하지 않는다.
    var importDismissed by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var importOpen by remember { mutableStateOf(false) }
    val showImport = state.importable.isNotEmpty() && state.weekStart.toEpochDays() !in importDismissed
    // 시트가 떠 있는 사이 배너가 사라지면 시트도 닫힌 것으로 둔다. 남겨 두면 다른 빈 주에서 저절로 열린다.
    LaunchedEffect(showImport) { if (!showImport) importOpen = false }
    if (importOpen && showImport) {
        ImportFixedSheet(
            state.importable,
            onImport = { importOpen = false; viewModel.importFixed(it) },
            onDismiss = { importOpen = false },
        )
    }
    val snackbar = remember { SnackbarHostState() }
    val imported by viewModel.imported.collectAsStateWithLifecycle()
    LaunchedEffect(imported) {
        val events = imported ?: return@LaunchedEffect
        // 화면을 떠나 안내가 끊기면 되돌리기 기회도 끝난다. 돌아와서 옛 안내가 다시 뜨면 그사이 고친 일정을 지울 수 있다.
        try {
            // 이미 배치를 시작한 주라면 가변 일정이 새 고정 일정과 겹칠 수 있다. 배치는 사용자가 누를 때만 바뀐다.
            val text = if (state.isStarted) "고정 일정 ${events.size}개를 불러왔어요. 겹치면 다시 짜기를 눌러 주세요" else "고정 일정 ${events.size}개를 불러왔어요"
            val result = snackbar.showSnackbar(text, actionLabel = "되돌리기", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) viewModel.undoImport()
        } finally {
            viewModel.clearImported()
        }
    }
    val failure by viewModel.failure.collectAsStateWithLifecycle()
    LaunchedEffect(failure) {
        val text = failure ?: return@LaunchedEffect
        try {
            snackbar.showSnackbar(text)
        } finally {
            viewModel.clearFailure()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) { Snackbar(it, actionColor = MaterialTheme.colorScheme.primaryContainer) } },
        topBar = {
            // 끄는 동안의 안내는 제목 자리에 그린다. 그리드 위에 끼워 넣으면 그리드가 밀려 손가락과 블록이 어긋난다.
            Box(Modifier.statusBarsPadding().fillMaxWidth().height(64.dp), contentAlignment = Alignment.CenterStart) {
                val movingBlock = moving
                if (movingBlock != null) MoveBanner(movingBlock, moveTarget) else WeekHeader(state, onStart = viewModel::startPlacing, onReplan = viewModel::replan, onSettings = onSettings)
            }
        },
        bottomBar = {
            WeekBottomBar(
                isThisWeek = state.isThisWeek,
                onPrevious = { viewModel.shiftWeek(-1) },
                onThisWeek = viewModel::goToThisWeek,
                onNext = { viewModel.shiftWeek(1) },
                onAdd = { edit(EditKind.FLEX, null) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (showImport) {
                ImportFixedBanner(
                    state.importable.size,
                    onOpen = { importOpen = true },
                    onDismiss = { importDismissed = importDismissed + state.weekStart.toEpochDays() },
                )
            }
            if (state.unplaced.isNotEmpty()) {
                UnplacedBanner(state.unplaced, unplacedExpanded, onToggle = { unplacedExpanded = !unplacedExpanded })
            }
            Box(Modifier.weight(1f)) {
                Column {
                    DayHeader(
                        weekStart = state.weekStart,
                        today = now.date,
                        expandedDay = expandedDay,
                        // 끄는 중에 열 폭이 바뀌면 손가락과 블록이 어긋난다.
                        onDayTap = { day -> if (moving == null) expandedDay = day.takeIf { it != expandedDay } },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    WeekGrid(
                        state = state,
                        now = now,
                        freeSlots = freeSlots,
                        selected = selected,
                        onSelect = { selected = it },
                        onMoveStart = {
                            selected = null
                            moving = it
                            viewModel.beginMove(checkNotNull(it.placementId))
                        },
                        onMoveTarget = { moveTarget = it },
                        onMoveEnd = { block, target ->
                            moving = null
                            viewModel.endMove(checkNotNull(block.placementId), target?.let { it.dayOfWeek to it.startMin })
                        },
                        onEmptyTap = if (state.isPast) null else viewModel::openPicker,
                        expandedDay = expandedDay,
                    ) { block ->
                        BlockDetailCard(
                            block = block,
                            canAct = !state.isPast,
                            onDone = { selected = null; viewModel.markDone(checkNotNull(block.placementId)) },
                            onDrop = { selected = null; viewModel.drop(checkNotNull(block.placementId)) },
                            onEdit = {
                                selected = null
                                if (block.isFixed) edit(EditKind.FIXED, block.fixedId) else edit(EditKind.FLEX, block.flexTaskId)
                            },
                        )
                    }
                }
                // 상세와 빈 상태 카드는 그리드를 밀지 않고 위에 덮는다.
                if (state.unplaced.isNotEmpty() && unplacedExpanded) {
                    // 패널 바깥을 누르면 닫힌다. 이 막이 없으면 패널 옆으로 아래 그리드의 블록이 눌린다.
                    Box(
                        Modifier.matchParentSize().clickable(interactionSource = null, indication = null, onClickLabel = "상세 닫기") { unplacedExpanded = false },
                    )
                    UnplacedDetails(state.unplaced, onChangeConditions = { edit(EditKind.FLEX, it) }, onReplan = viewModel::replan, modifier = Modifier.padding(bottom = 12.dp))
                }
                if (state.isEmpty) {
                    EmptyCard(
                        onAddFixed = { edit(EditKind.FIXED, null) },
                        onAddFlex = { edit(EditKind.FLEX, null) },
                        modifier = Modifier.padding(top = 120.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekHeader(state: WeekUiState, onStart: () -> Unit, onReplan: () -> Unit, onSettings: () -> Unit) {
    val weekStart = state.weekStart
    val (month, ordinal) = weekOfMonth(weekStart)
    val end = weekEndOf(weekStart)
    val range = "${weekStart.month.number}.${weekStart.day} – ${end.month.number}.${end.day}"
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${month}월 ${ORDINALS[ordinal - 1]} 주", style = MaterialTheme.typography.titleMedium.serif())
            Text(
                if (state.isThisWeek) "$range · 이번 주" else range,
                style = MaterialTheme.typography.bodySmall,
                color = PlannerColors.Muted,
            )
        }
        // 가변 일정은 사용자가 누를 때만 배치된다. 처음엔 배치, 그 뒤로는 다시 짜기. 지나간 주는 짤 시간이 없다.
        if (!state.isPast) {
            if (state.isStarted) {
                OutlinedButton(onClick = onReplan, shape = RoundedCornerShape(12.dp), modifier = Modifier.height(40.dp)) {
                    Text("다시 짜기", style = MaterialTheme.typography.labelMedium)
                }
            } else {
                Button(onClick = onStart, shape = RoundedCornerShape(12.dp), modifier = Modifier.height(40.dp)) {
                    Text("가변 일정 배치", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        IconButton(onClick = onSettings) { Icon(UjIcons.Settings, "설정", tint = PlannerColors.Body) }
    }
}

@Composable
private fun WeekBottomBar(
    isThisWeek: Boolean,
    onPrevious: () -> Unit,
    onThisWeek: () -> Unit,
    onNext: () -> Unit,
    onAdd: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Row(
                Modifier.navigationBarsPadding().fillMaxWidth().height(72.dp).padding(start = 8.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onPrevious) { Icon(UjIcons.KeyboardArrowLeft, "이전 주", tint = PlannerColors.Body) }
                ThisWeekPill(enabled = !isThisWeek, onClick = onThisWeek)
                IconButton(onClick = onNext) { Icon(UjIcons.KeyboardArrowRight, "다음 주", tint = PlannerColors.Body) }
                Spacer(Modifier.weight(1f))
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    icon = { Icon(UjIcons.Add, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    text = { Text("일정", style = MaterialTheme.typography.labelLarge) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(18.dp),
                    // 확장 FAB 의 Text 는 시맨틱스 트리에 오르지 않아 라벨 없는 버튼으로 읽힌다. 직접 붙인다.
                    modifier = Modifier.height(48.dp).semantics { contentDescription = "일정 추가" },
                )
            }
        }
    }
}
