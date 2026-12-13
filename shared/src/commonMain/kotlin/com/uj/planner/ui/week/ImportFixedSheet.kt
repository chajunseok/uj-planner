package com.uj.planner.ui.week

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.uj.planner.data.entity.FixedEventEntity
import com.uj.planner.ui.DAY_NAMES
import com.uj.planner.ui.components.readableWidth
import com.uj.planner.ui.formatRange
import com.uj.planner.ui.theme.PlannerColors

/** 지난주 고정 일정 중 이번 주에도 넣을 것을 고른다. 모두 고른 채로 열린다 — 그 주에만 있던 것만 빼면 된다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportFixedSheet(events: List<FixedEventEntity>, onImport: (List<FixedEventEntity>) -> Unit, onDismiss: () -> Unit) {
    var excluded by remember(events) { mutableStateOf(emptySet<Long>()) }
    val picked = events.filter { it.id !in excluded }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).readableWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("지난주 고정 일정 불러오기", style = MaterialTheme.typography.titleMedium)
            Text("같은 요일·시각으로 넣어요. 지난주 일정은 그대로 남아요.", style = MaterialTheme.typography.bodySmall, color = PlannerColors.Muted)
            events.forEach { e ->
                val on = e.id !in excluded
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(on, role = Role.Checkbox) { excluded = if (on) excluded + e.id else excluded - e.id },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(checked = on, onCheckedChange = null)
                    Text(
                        "${DAY_NAMES[e.dayOfWeek - 1]} ${formatRange(e.startMin, e.startMin + e.durationMin)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = PlannerColors.Muted,
                        modifier = Modifier.width(112.dp),
                    )
                    Text(e.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                }
            }
            Button(
                onClick = { onImport(picked) },
                enabled = picked.isNotEmpty(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
            ) { Text("${picked.size}개 불러오기") }
        }
    }
}
