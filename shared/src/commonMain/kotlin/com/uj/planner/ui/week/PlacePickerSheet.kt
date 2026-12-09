package com.uj.planner.ui.week

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.uj.planner.data.PlaceOption
import com.uj.planner.domain.PlaceCheck
import com.uj.planner.ui.DAY_NAMES
import com.uj.planner.ui.components.readableWidth
import com.uj.planner.ui.formatDuration
import com.uj.planner.ui.formatTime
import com.uj.planner.ui.theme.PlannerColors
import com.uj.planner.ui.theme.TaskColor

/** 빈 시간을 눌렀을 때 그 자리에 놓을 가변 일정을 고른다. 놓을 수 없는 일정은 이유와 함께 흐리게 보인다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacePickerSheet(picker: PlacePicker, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).readableWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "${DAY_NAMES[picker.dayOfWeek - 1]} ${formatTime(picker.startMin)}에 무엇을 할까요?",
                style = MaterialTheme.typography.titleMedium,
            )
            if (picker.options.isEmpty()) {
                Text("가변 일정이 아직 없어요. 아래 일정 버튼으로 먼저 만들어 주세요.", style = MaterialTheme.typography.bodySmall, color = PlannerColors.Muted)
            }
            picker.options.forEach { option -> OptionRow(option, onClick = { onPick(option.task.id) }) }
        }
    }
}

@Composable
private fun OptionRow(option: PlaceOption, onClick: () -> Unit) {
    val enabled = option.check == PlaceCheck.OK
    val color = TaskColor.of(option.task.colorIndex)
    val sub = when (option.check) {
        PlaceCheck.NOT_FREE -> "여기엔 ${formatDuration(option.task.durationMin)}이 들어갈 빈 시간이 없어요"
        PlaceCheck.SAME_DAY -> "이 날에는 이미 있어요"
        PlaceCheck.OK -> if (option.remaining > 0) "이번 주 ${option.remaining}회 남음" else "이번 주 횟수를 다 채웠어요"
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            // 다 채운 일정도 고를 수는 있지만 흐리게 둔다.
            .alpha(if (enabled && option.remaining > 0) 1f else 0.5f)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(12.dp).background(color.fg, RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Text("${option.task.title} · ${formatDuration(option.task.durationMin)}", style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = PlannerColors.Muted)
        }
    }
}
