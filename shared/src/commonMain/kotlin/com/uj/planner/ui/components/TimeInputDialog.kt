package com.uj.planner.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uj.planner.ui.pad2
import com.uj.planner.ui.theme.PlannerColors

/**
 * 시·분을 숫자 키패드로 직접 넣는 창. 분은 30분 단위가 아니어도 된다.
 *
 * [onConfirm] 은 받아들일 수 없는 값이면 이유를 돌려주고, 받아들였으면 null 을 돌려준다. null 이면 창을 닫는다.
 * 시는 두 자리를 치면 분 칸으로 넘어간다.
 */
@Composable
fun TimeInputDialog(title: String, initialMin: Int, onDismiss: () -> Unit, onConfirm: (Int) -> String?) {
    var hour by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(selectedAll(pad2(initialMin / 60 % 24))) }
    var minute by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(selectedAll(pad2(initialMin % 60))) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val hourFocus = remember { FocusRequester() }
    val minuteFocus = remember { FocusRequester() }

    fun submit() {
        val h = hour.text.toIntOrNull()
        val m = minute.text.toIntOrNull()
        error = when {
            h == null || m == null -> "시와 분을 모두 넣어 주세요"
            m > 59 -> "분은 0~59 사이로 넣어 주세요"
            else -> onConfirm(h * 60 + m)
        }
        if (error == null) onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            // 창 내용은 따로 그려진다. 필드가 붙은 뒤에 포커스를 요청하도록 같은 자리에서 띄운다.
            LaunchedEffect(Unit) { hourFocus.requestFocus() }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DigitsField(hour, { hour = it; error = null; if (it.text.length == 2) minuteFocus.requestFocus() }, "시", ImeAction.Next, hourFocus) {
                        minuteFocus.requestFocus()
                    }
                    Text(":", fontSize = 28.sp)
                    DigitsField(minute, { minute = it; error = null }, "분", ImeAction.Done, minuteFocus, ::submit)
                }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = ::submit) { Text("확인") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", color = PlannerColors.Muted) } },
    )
}

private fun selectedAll(text: String) = TextFieldValue(text, TextRange(0, text.length))

@Composable
private fun DigitsField(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    label: String,
    imeAction: ImeAction,
    focus: FocusRequester,
    onIme: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        // 숫자 두 자리까지만. 키패드라도 붙여넣기로 다른 글자가 들어올 수 있다.
        onValueChange = { if (it.text.length <= 2 && it.text.all { c -> c in '0'..'9' }) onChange(it) },
        label = { Text(label) },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = imeAction),
        keyboardActions = KeyboardActions(onAny = { onIme() }),
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = PlannerColors.FaintOutline),
        modifier = Modifier.width(88.dp).focusRequester(focus),
    )
}
