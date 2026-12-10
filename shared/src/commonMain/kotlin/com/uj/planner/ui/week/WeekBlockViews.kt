package com.uj.planner.ui.week

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.uj.planner.data.entity.PlacementStatus
import com.uj.planner.ui.DAY_NAMES
import com.uj.planner.ui.formatRange
import com.uj.planner.ui.formatTime
import com.uj.planner.ui.icons.UjIcons
import com.uj.planner.ui.theme.BlockSubStyle
import com.uj.planner.ui.theme.PlannerColors

/** 그리드 블록의 모서리. 끌기 자리 표시도 같은 값을 쓴다. */
internal val BLOCK_RADIUS = 7.dp
private val BLOCK_SHAPE = RoundedCornerShape(BLOCK_RADIUS)

/** 한 시간 블록의 높이. 이보다 낮으면 2행(시작 시각)을 그리지 않는다. */
private const val TWO_LINE_MIN = 60

/**
 * 줄 수를 셀 때 봐주는 높이. 행 높이는 남는 높이에서 계산돼 1시간이 44dp 를 살짝 밑돌 수 있는데,
 * 그때 두 줄이 한 줄로 떨어지지 않게 한다. dp 로 고정해 글자 크기를 키워도 넘침이 블록 안쪽 여백(3dp)을 넘지 않는다.
 * 이 덕에 넘칠 수 있으므로 BlockView 는 크기가 정해진 부모 안에서만 쓴다.
 */
private val LINE_SLACK = 2.dp

val PlacementStatus?.label: String
    get() = when (this) {
        null -> "고정"
        PlacementStatus.PLANNED -> "예정"
        PlacementStatus.DONE -> "완료"
        PlacementStatus.MISSED -> "못함"
        PlacementStatus.DROPPED -> "버림"
    }

/** 블록 바깥 둘레에 [gap] 만큼 띄워 그리는 둥근 테두리. 플렉스 타임라인의 못함 카드도 같은 점선을 쓴다. */
internal fun DrawScope.outline(color: Color, width: Dp, gap: Dp = 0.dp, dashed: Boolean = false, radius: Dp = BLOCK_RADIUS) {
    val inset = width.toPx() / 2 - gap.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - inset * 2, size.height - inset * 2),
        cornerRadius = CornerRadius(radius.toPx() + gap.toPx()),
        style = Stroke(
            width = width.toPx(),
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null,
        ),
    )
}

/**
 * 그리드의 블록 하나. 이름은 블록 크기에 들어가는 만큼 줄을 바꿔 보이고, 상태는 아이콘과 테두리로 보인다.
 * 열이 넓으면(가로 화면·태블릿) 그만큼 더 보인다. 잘린 나머지는 탭해서 상세 카드로 본다.
 */
@Composable
fun BlockView(block: WeekBlock, inProgress: Boolean, dragging: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val status = block.status
    val duration = block.endMin - block.startMin
    val fg = when {
        block.color == null -> scheme.onSurfaceVariant
        status == PlacementStatus.DROPPED -> PlannerColors.Faint
        else -> block.color.fg
    }
    val bg = when {
        block.color == null -> scheme.surfaceVariant
        status == PlacementStatus.MISSED -> scheme.surface
        status == PlacementStatus.DROPPED -> Color.Transparent
        else -> block.color.bg
    }
    val icon = when {
        dragging -> UjIcons.OpenWith
        status == PlacementStatus.DONE -> UjIcons.CheckCircle
        status == PlacementStatus.MISSED -> UjIcons.Replay
        status == PlacementStatus.DROPPED -> UjIcons.Close
        else -> null
    }
    val struck = status == PlacementStatus.DONE || status == PlacementStatus.DROPPED
    val description = "${block.title}, ${DAY_NAMES[block.dayOfWeek - 1]}요일 ${formatRange(block.startMin, block.endMin)}, ${status.label}"

    Box(
        modifier
            .semantics { contentDescription = description }
            .padding(horizontal = 2.dp, vertical = 1.dp)
            .alpha(if (status == PlacementStatus.DONE) 0.6f else 1f)
            .drawBehind {
                // 진행 중: 배경색 2dp 를 띄우고 그 바깥에 글자색 2dp 링.
                if (inProgress && !dragging) outline(fg, 2.dp, gap = 4.dp)
            }
            .background(bg, BLOCK_SHAPE)
            .drawBehind {
                when {
                    dragging -> outline(fg, 2.dp)
                    status == PlacementStatus.MISSED -> outline(fg, 2.dp, dashed = true)
                    status == PlacementStatus.DROPPED -> outline(PlannerColors.FaintOutline, 1.dp)
                }
            }
            .padding(horizontal = 4.dp, vertical = 3.dp),
    ) {
        // 이름은 줄여 쓰지 않는다. 시작 시각 줄을 뺀 높이에 온전히 들어가는 줄 수만큼 줄을 바꿔 그린다.
        BoxWithConstraints {
            val titleStyle = MaterialTheme.typography.labelSmall
            val showTime = duration >= TWO_LINE_MIN
            val lines = with(LocalDensity.current) {
                val timeHeight = if (showTime) BlockSubStyle.lineHeight.toPx() else 0f
                ((constraints.maxHeight - timeHeight + LINE_SLACK.toPx()) / titleStyle.lineHeight.toPx()).toInt().coerceAtLeast(1)
            }
            Column {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = block.title,
                        style = titleStyle,
                        color = fg,
                        textDecoration = if (struck) TextDecoration.LineThrough else null,
                        maxLines = lines,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.weight(1f),
                    )
                    if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
                }
                if (showTime) {
                    // LINE_SLACK 로 이름이 한 줄 더 차지하면 Column 에 남는 높이가 모자라다. 높이 제한 없이 재서 여백으로 넘치게 둔다.
                    Text(
                        formatTime(block.startMin),
                        style = BlockSubStyle,
                        color = fg.copy(alpha = 0.8f),
                        maxLines = 1,
                        modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true),
                    )
                }
            }
        }
    }
}

/** 끌려 나간 블록의 원래 자리. */
@Composable
fun BlockGhost(block: WeekBlock, modifier: Modifier = Modifier) {
    val color = block.color?.fg ?: MaterialTheme.colorScheme.outline
    Box(
        modifier.padding(horizontal = 2.dp, vertical = 1.dp).alpha(0.6f).fillMaxSize()
            .drawBehind { outline(color, 1.dp, dashed = true) },
    )
}

/** 블록을 탭하면 뜨는 카드. 그리드에서는 이름이 블록 크기만큼만 보이므로 여기서 전체를 보여 준다. */
@Composable
fun BlockDetailCard(
    block: WeekBlock,
    canAct: Boolean,
    onDone: () -> Unit,
    onDrop: () -> Unit,
    onEdit: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 3.dp) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val dot = block.color
                Box(
                    Modifier.size(12.dp).background(dot?.bg ?: MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        .border(1.dp, dot?.fg ?: MaterialTheme.colorScheme.outline, CircleShape),
                )
                Text(block.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "${DAY_NAMES[block.dayOfWeek - 1]} ${formatRange(block.startMin, block.endMin)} · ${block.status.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (canAct && block.status == PlacementStatus.PLANNED) {
                    TextButton(onClick = onDrop) { Text("버림") }
                    TextButton(onClick = onDone) { Text("완료") }
                }
                TextButton(onClick = onEdit) { Text("편집") }
            }
        }
    }
}
