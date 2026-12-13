package com.uj.planner

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.uj.planner.domain.Start
import com.uj.planner.domain.nextStartTime
import com.uj.planner.domain.nowLocalDateTime
import com.uj.planner.ui.pad2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * 일정 시작 시각 알림.
 *
 * 알람은 **다음 시작 시각 하나만** 걸어 둔다. 울리면 그 시각에 시작하는 일정을 알리고 다음 것을 건다.
 * 일정이 바뀌면 [PlannerApp] 이 다시 건다. 재부팅·시간 변경·앱 업데이트 뒤에는 [StartAlarmReceiver] 가 다시 건다.
 */
object StartAlarm {
    const val CHANNEL = "start"
    private const val ACTION = "com.uj.planner.START"
    private const val EXTRA_AT = "at"

    /** [starts] 중 지금 뒤로 가장 이른 시각에 알람을 건다. 없으면 걸려 있던 것을 지운다. */
    fun schedule(context: Context, starts: List<Start>) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val next = nextStartTime(starts, nowLocalDateTime())
        if (next == null) {
            alarms.cancel(pendingIntent(context, 0))
            return
        }
        val millis = next.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
        val intent = pendingIntent(context, millis)
        // 안드로이드 13 이상은 USE_EXACT_ALARM 으로 늘 허용된다. 12 는 기본 허용이지만 사용자가 끌 수 있어 확인한다.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
        }
    }

    /** 알람이 울렸을 때. [intent] 가 가리킨 시각에 시작하는 일정을 알리고 다음 알람을 건다. */
    suspend fun onAlarm(context: Context, intent: Intent?) {
        val starts = (context.applicationContext as PlannerApp).repository.observeStarts(nowLocalDateTime().date).first()
        val at = intent?.takeIf { it.action == ACTION }?.getLongExtra(EXTRA_AT, 0L)?.takeIf { it > 0 }
            ?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.currentSystemDefault()) }
        if (at != null) starts.filter { it.at == at }.forEach { notify(context, it) }
        schedule(context, starts)
    }

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, "일정 시작", NotificationManager.IMPORTANCE_HIGH)
            .apply { description = "일정이 시작하는 시각에 알려요" }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notify(context: Context, start: Start) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(start.title)
            .setContentText("${pad2(start.at.hour)}:${pad2(start.at.minute)} 시작")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(start.hashCode(), notification)
    }

    private fun pendingIntent(context: Context, at: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, StartAlarmReceiver::class.java).setAction(ACTION).putExtra(EXTRA_AT, at),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/**
 * 알람과 시스템 방송(재부팅·시간 변경·앱 업데이트)을 받는다.
 *
 * 시스템 방송을 받으려고 export 되어 있다. 밖에서 알람 방송을 흉내 내도 알림 내용은 늘 DB 에서 읽으므로
 * 실제로 있는 일정 말고는 띄울 수 없다.
 */
class StartAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                StartAlarm.onAlarm(context, intent)
            } finally {
                pending.finish()
            }
        }
    }
}
