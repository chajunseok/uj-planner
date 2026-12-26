package com.uj.planner.ui.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uj.planner.domain.GRID_MIN
import com.uj.planner.domain.model.PlannedSlot
import com.uj.planner.domain.model.Window
import com.uj.planner.domain.weekEndOf
import com.uj.planner.ui.DAY_NAMES
import com.uj.planner.ui.components.PillChip
import com.uj.planner.ui.components.DurationPicker
import com.uj.planner.ui.components.FieldShape
import com.uj.planner.ui.components.ScreenHeader
import com.uj.planner.ui.components.SectionLabel
import com.uj.planner.ui.components.Segmented
import com.uj.planner.ui.components.Stepper
import com.uj.planner.ui.components.TimeInputDialog
import com.uj.planner.ui.components.TimeStepper
import com.uj.planner.ui.components.readableWidth
import com.uj.planner.ui.formatRange
import com.uj.planner.ui.formatTime
import com.uj.planner.ui.icons.UjIcons
import com.uj.planner.ui.label
import com.uj.planner.ui.theme.PlannerColors
import com.uj.planner.ui.theme.TaskColor
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

private const val LAST_START = 23 * 60 + 30
private const val LAST_TYPED_START = 23 * 60 + 59
private val PRIORITY_LABELS = mapOf(1 to "낮음", 2 to "보통", 3 to "높음")

private val Window.icon
    get() = when (this) {
        Window.MORNING -> UjIcons.WbTwilight
        Window.AFTERNOON -> UjIcons.LightMode
        Window.EVENING -> UjIcons.Bedtime
        Window.ANY -> UjIcons.AllInclusive
    }

@Composable
fun EditScreen(viewModel: EditViewModel, onClose: () -> Unit) {
    val isFixed = viewModel.kind == EditKind.FIXED
    val editingTitle = if (isFixed) viewModel.fixed.title else viewModel.flex.title

    Scaffold(
        topBar = { ScreenHeader(if (viewModel.isNew) "새 일정" else "$editingTitle 편집", UjIcons.Close, "닫기", onClose) },
        bottomBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                Column(
                    Modifier.navigationBarsPadding().imePadding().readableWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    viewModel.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = { viewModel.save(onClose) },
                        enabled = viewModel.canSave,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) { Text("저장", style = MaterialTheme.typography.titleSmall) }
                    if (!viewModel.isNew) {
                        val tappedDay = viewModel.tappedDay
                        Row(Modifier.fillMaxWidth()) {
                            if (tappedDay != null) {
                                DeleteButton("${DAY_NAMES[tappedDay - 1]}요일만 삭제", !viewModel.busy, Modifier.weight(1f)) { viewModel.deleteTappedDay(onClose) }
                            }
                            DeleteButton(if (tappedDay != null) "모든 요일 삭제" else "이 일정 삭제", !viewModel.busy, Modifier.weight(1f)) { viewModel.delete(onClose) }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxHeight().verticalScroll(rememberScrollState()).readableWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            if (viewModel.isNew) {
                Segmented(
                    options = EditKind.entries,
                    selected = viewModel.kind,
                    onSelect = { viewModel.kind = it },
                    label = { if (it == EditKind.FIXED) "고정" else "가변" },
                    modifier = Modifier.padding(top = 4.dp),
                    height = 40.dp,
                    checkSelected = true,
                )
            }
            Text(
                if (isFixed) "이 주에만 들어가요. 다른 주는 그 주에 따로 넣어요." else "조건을 정해 두면 가변 일정 배치나 다시 짜기를 누를 때 앱이 언제 할지 골라요.",
                style = MaterialTheme.typography.bodySmall,
                color = PlannerColors.Muted,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (isFixed) {
                FixedFields(viewModel.fixed, viewModel.weekStart) { viewModel.fixed = it }
            } else {
                val preview by viewModel.preview.collectAsStateWithLifecycle()
                FlexFields(viewModel.flex, preview) { viewModel.flex = it }
            }
        }
    }
}

@Composable
private fun DeleteButton(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Icon(UjIcons.Delete, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun NameField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value,
        onChange,
        singleLine = true,
        shape = FieldShape,
        textStyle = MaterialTheme.typography.bodyLarge,
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = PlannerColors.FaintOutline),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun ColumnScope.FixedFields(form: FixedForm, weekStart: LocalDate, onChange: (FixedForm) -> Unit) {
    // 가변 일정과 같은 배치. 고정 일정은 회색(색 없음)을 맨 앞에 하나 더 둔다.
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            SectionLabel("이름", top = 0.dp, bottom = 6.dp)
            NameField(form.title, { onChange(form.copy(title = it)) })
        }
        Column {
            SectionLabel("색", top = 0.dp, bottom = 6.dp)
            ColorGrid(form.colorIndex, allowNone = true) { onChange(form.copy(colorIndex = it)) }
        }
    }

    val weekEnd = weekEndOf(weekStart)
    SectionLabel(
        "요일",
        hint = "${weekStart.month.number}.${weekStart.day} – ${weekEnd.month.number}.${weekEnd.day} · 여러 개 선택",
        top = 26.dp,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        DAY_NAMES.forEachIndexed { i, name ->
            val day = i + 1
            val on = day in form.days
            val scheme = MaterialTheme.colorScheme
            Box(
                // 360dp 폭 폰(플립 안쪽 화면 등)에서는 48dp 원 일곱 개가 한 줄에 안 들어간다. 줄어들되 48dp 를 넘지 않는다.
                Modifier.weight(1f, fill = false).padding(horizontal = 2.dp).widthIn(max = 48.dp).aspectRatio(1f).clip(CircleShape)
                    .background(if (on) scheme.primary else Color.Transparent)
                    .border(1.dp, if (on) Color.Transparent else PlannerColors.FaintOutline, CircleShape)
                    .toggleable(on, role = Role.Checkbox) { onChange(form.copy(days = if (on) form.days - day else form.days + day)) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name,
                    fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) scheme.onPrimary else if (i >= 5) PlannerColors.Faint else scheme.onSurface,
                )
            }
        }
    }

    SectionLabel("시작 시각", top = 26.dp)
    var typingStart by rememberSaveable { mutableStateOf(false) }
    TimeStepper(
        value = formatTime(form.startMin),
        onMinus = { onChange(form.copy(startMin = form.startMin - GRID_MIN)) },
        onPlus = { onChange(form.copy(startMin = form.startMin + GRID_MIN)) },
        minusEnabled = form.startMin >= GRID_MIN,
        plusEnabled = form.startMin + GRID_MIN <= LAST_START,
        stepLabel = "시작 시각",
        onValueClick = { typingStart = true },
    )
    if (typingStart) {
        TimeInputDialog("시작 시각", form.startMin, onDismiss = { typingStart = false }) {
            if (it !in 0..LAST_TYPED_START) return@TimeInputDialog "00:00부터 23:59까지 넣을 수 있어요"
            onChange(form.copy(startMin = it))
            null
        }
    }

    SectionLabel("소요시간", top = 26.dp)
    DurationPicker(form.durationMin, { onChange(form.copy(durationMin = it)) })

    if (form.days.isNotEmpty()) {
        val days = form.days.sorted().joinToString("·") { DAY_NAMES[it - 1] }
        Text(
            "$days ${formatRange(form.startMin, form.startMin + form.durationMin)}",
            style = MaterialTheme.typography.bodySmall,
            color = PlannerColors.Muted,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
private fun ColorGrid(selected: Int?, allowNone: Boolean = false, onSelect: (Int?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // null 은 색 없음(회색). 고정 일정만 고를 수 있다.
    val options: List<TaskColor?> = (if (allowNone) listOf(null) else emptyList()) + TaskColor.entries
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.chunked(if (allowNone) 5 else 4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { color ->
                    val on = color?.ordinal == selected
                    val bg = color?.bg ?: scheme.surfaceVariant
                    val fg = color?.fg ?: scheme.onSurfaceVariant
                    val shape = RoundedCornerShape(8.dp)
                    Box(
                        Modifier.size(28.dp).clip(shape).background(bg)
                            .border(if (on) 2.dp else 1.dp, if (on) fg else Color.Black.copy(alpha = 0.06f), shape)
                            .selectable(on, role = Role.RadioButton) { onSelect(color?.ordinal) }
                            .semantics { contentDescription = color?.label ?: "회색" },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (on) Icon(UjIcons.Check, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.FlexFields(form: FlexForm, preview: List<PlannedSlot>?, onChange: (FlexForm) -> Unit) {

    // 이름과 색은 한 줄에 나란히 둔다. 색 8칸은 28dp 두 줄이면 끝난다.
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            SectionLabel("이름", top = 0.dp, bottom = 6.dp)
            NameField(form.title, { onChange(form.copy(title = it)) })
        }
        Column {
            SectionLabel("색", top = 0.dp, bottom = 6.dp)
            ColorGrid(form.colorIndex) { onChange(form.copy(colorIndex = checkNotNull(it))) }
        }
    }

    SectionLabel("소요시간", top = 18.dp, bottom = 6.dp)
    DurationPicker(form.durationMin, { onChange(form.copy(durationMin = it)) }, gap = 6.dp)

    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            SectionLabel("주당 횟수", top = 0.dp, bottom = 6.dp)
            Stepper(
                value = "${form.timesPerWeek}",
                unit = "회",
                onMinus = { onChange(form.copy(timesPerWeek = form.timesPerWeek - 1)) },
                onPlus = { onChange(form.copy(timesPerWeek = form.timesPerWeek + 1)) },
                minusEnabled = form.timesPerWeek > 1,
                plusEnabled = form.timesPerWeek < 7,
                stepLabel = "주당 횟수",
            )
        }
        Column(Modifier.weight(1f)) {
            SectionLabel("우선순위", top = 0.dp, bottom = 6.dp)
            Segmented(
                PRIORITY_LABELS.keys.toList(), form.priority, { onChange(form.copy(priority = it)) },
                label = { PRIORITY_LABELS.getValue(it) }, height = 56.dp, shape = FieldShape,
            )
        }
    }

    SectionLabel("선호 시간대", top = 18.dp, bottom = 6.dp)
    Segmented(Window.entries, form.window, { onChange(form.copy(window = it)) }, label = { it.label }, icon = { it.icon })

    SectionLabel("마감 요일", hint = "이 요일까지 다 하도록 앞쪽에 배치", top = 18.dp, bottom = 6.dp)
    // 여덟 칸이 한 줄에 들어가야 한다. 좁은 폰(본문 320dp)에서는 요일 원이 40dp 보다 작아진다.
    Row(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillChip("없음", form.deadlineDay == null, { onChange(form.copy(deadlineDay = null)) }, horizontalPadding = 10.dp)
        DAY_NAMES.forEachIndexed { i, name ->
            PillChip(
                name, form.deadlineDay == i + 1, { onChange(form.copy(deadlineDay = i + 1)) },
                modifier = Modifier.weight(1f, fill = false).padding(start = 4.dp).widthIn(max = 40.dp).aspectRatio(1f),
            )
        }
    }

    if (preview != null) {
        // 요일과 시각 사이는 줄바꿈하지 않는 공백 — "토" 와 "12:00" 이 다른 줄로 갈라지지 않게.
        val placed = preview.joinToString(" · ") { "${DAY_NAMES[it.dayOfWeek - 1]}${Typography.nbsp}${formatTime(it.startMin)}" }
        val missing = form.timesPerWeek - preview.size
        PreviewLine(
            when {
                preview.isEmpty() -> "지금 빈 시간으로는 이번 주에 넣을 자리가 없어요." to ""
                missing > 0 -> "${missing}회는 빈 시간이 모자라요. 다시 짜면 이번 주 예상: " to placed
                else -> "다시 짜면 이번 주 ${preview.size}곳에 들어가요. 예상: " to placed
            },
        )
    }
}

/** 다시 짜면 어디에 들어갈지 미리 보여 준다. 잡힐 자리만 진하게. */
@Composable
private fun PreviewLine(text: Pair<String, String>) {
    Row(
        Modifier.padding(top = 20.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, FieldShape).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(UjIcons.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Text(
            buildAnnotatedString {
                append(text.first)
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) { append(text.second) }
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
            lineHeight = 20.sp,
            color = PlannerColors.Body,
        )
    }
}
