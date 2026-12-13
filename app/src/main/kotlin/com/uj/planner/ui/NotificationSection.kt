package com.uj.planner.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.uj.planner.StartAlarm
import com.uj.planner.ui.icons.UjIcons
import com.uj.planner.ui.settings.PillButton
import com.uj.planner.ui.theme.PlannerColors

/**
 * 설정 화면의 "알림" 블록. 일정 시작 알림이 켜져 있는지 보여 주고, 꺼져 있으면 허용하러 가게 한다.
 *
 * 안드로이드 13 이상에서 처음 허용할 때는 권한 창을 띄운다. 이미 거절해 창이 더 뜨지 않거나
 * 시스템 설정에서 끈 경우에는 앱 알림 설정 화면을 연다.
 */
@Composable
fun ColumnScope.NotificationSection() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var enabled by remember { mutableStateOf(notificationsEnabled(context)) }
    // 설정 화면에 다녀오면 바뀌어 있을 수 있다.
    LifecycleResumeEffect(Unit) {
        enabled = notificationsEnabled(context)
        onPauseOrDispose { }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        enabled = notificationsEnabled(context)
        // 창이 뜨지 않고 바로 거절이 돌아왔다 — 예전에 거절해 둔 것이다. 설정에서 직접 켜게 한다.
        if (!granted && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)) {
            openNotificationSettings(context)
        }
    }

    Text("알림", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 28.dp, bottom = 6.dp))
    Text(
        if (enabled) "일정이 시작하는 시각에 알려 드려요." else "알림이 꺼져 있어요. 허용하면 일정이 시작하는 시각에 알려 드려요.",
        fontSize = 13.sp,
        lineHeight = 20.sp,
        color = PlannerColors.Muted,
    )
    if (!enabled) {
        Row(Modifier.padding(top = 14.dp)) {
            PillButton(UjIcons.Notifications, "알림 허용") {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissionGranted(context)) {
                    request.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openNotificationSettings(context)
                }
            }
        }
    }
}

/** 권한·앱 알림 스위치·"일정 시작" 채널을 함께 본다. 권한이 있어도 사용자가 설정에서 앱이나 채널만 끌 수 있다. */
private fun notificationsEnabled(context: Context): Boolean {
    val manager = NotificationManagerCompat.from(context)
    val channel = manager.getNotificationChannel(StartAlarm.CHANNEL)
    return manager.areNotificationsEnabled() && channel?.importance != NotificationManager.IMPORTANCE_NONE
}

private fun permissionGranted(context: Context) =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun openNotificationSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
    )
}
