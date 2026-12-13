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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.uj.planner.domain.Start
import com.uj.planner.domain.nextStartTime
import com.uj.planner.domain.nowLocalDateTime
import com.uj.planner.ui.pad2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant

/**
 * 일정 시작 시각 알림.
 *
 * 알람은 **다음 시작 시각 하나만** 걸어 둔다. 울리면 그 시각에 시작하는 일정을 알리고 다음 것을 건다.
 * 일정이 바뀌면 [PlannerApp] 이, 재부팅·시간 변경·앱 업데이트 뒤에는 [BootReceiver] 가 다시 건다.
 * 어느 쪽이든 [reschedule] 이 그때의 "오늘" 로 DB 를 새로 읽는다 — 오래 떠 있던 프로세스의 옛 날짜로 걸지 않는다.
 */
object StartAlarm {
    const val CHANNEL = "start"
    private const val EXTRA_AT = "at"
    private const val TAG = "StartAlarm"
    private const val PREFS = "app"
    private const val KEY_ON = "start_alarm_on"

    /** 앱 안의 알림 스위치. 시스템 권한과 따로, 사용자가 앱에서 끌 수 있다. 처음엔 켜져 있다. */
    fun isOn(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)

    /**
     * 스위치를 바꾸고 알람을 거기에 맞춘다 — 끄면 걸린 알람을 지우고, 켜면 다음 시작 시각에 다시 건다.
     * 값은 바로 적고, 다시 걸기는 앱 범위에서 한다. 연달아 눌러도 마지막 값으로 걸리고, 화면을 떠나도 끊기지 않는다.
     */
    fun setOn(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_ON, on) }
        val app = context.applicationContext as PlannerApp
        app.appScope.launch { reschedule(app) }
    }

    /** goAsync 가 주는 10초 안에 끝낸다. */
    private const val RECEIVER_TIMEOUT_MS = 8_000L

    /** 지금 기준으로 다음 시작 시각에 알람을 다시 건다. 앞으로 일정이 없으면 걸려 있던 것을 지운다. */
    suspend fun reschedule(context: Context) = schedule(context, readStarts(context))

    /** 알람이 울렸을 때. [intent] 가 가리킨 시각에 시작하는 일정을 알리고 다음 알람을 건다. */
    suspend fun onAlarm(context: Context, intent: Intent) {
        val starts = readStarts(context)
        val at = intent.getLongExtra(EXTRA_AT, 0L).takeIf { it > 0 }
            ?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.currentSystemDefault()) }
        if (at != null) starts.filter { it.at == at }.forEachIndexed { i, start -> notify(context, start, i) }
        schedule(context, starts)
    }

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, "일정 시작", NotificationManager.IMPORTANCE_HIGH)
            .apply { description = "일정이 시작하는 시각에 알려요" }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** 리시버 공용 실행. 실패해도 프로세스를 죽이지 않고 남긴다 — 다음에 앱을 열면 [PlannerApp] 이 다시 건다. */
    fun runInReceiver(receiver: BroadcastReceiver, block: suspend () -> Unit) {
        val pending = receiver.goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(RECEIVER_TIMEOUT_MS) { block() }
            } catch (e: CancellationException) {
                Log.w(TAG, "알림 처리 시간 초과", e)
            } catch (e: Exception) {
                Log.e(TAG, "알림 처리 실패", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun readStarts(context: Context): List<Start> =
        (context.applicationContext as PlannerApp).repository.observeStarts(nowLocalDateTime().date).first()

    private fun schedule(context: Context, starts: List<Start>) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val next = nextStartTime(starts, nowLocalDateTime()).takeIf { isOn(context) }
        if (next == null) {
            existingIntent(context)?.let(alarms::cancel)
            return
        }
        val millis = next.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
        val intent = PendingIntent.getBroadcast(context, 0, alarmIntent(context).putExtra(EXTRA_AT, millis), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // 13 이상은 USE_EXACT_ALARM 으로 늘 허용된다. 12 는 기본 허용이지만 사용자가 끌 수 있어 확인하고, 꺼져 있으면 몇 분 늦게라도 울린다.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
        }
    }

    private fun alarmIntent(context: Context) = Intent(context, StartAlarmReceiver::class.java)

    private fun existingIntent(context: Context): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, alarmIntent(context), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)

    /** @param index 같은 시각에 시작하는 일정끼리 알림이 서로 덮어쓰지 않게 하는 순번. */
    private fun notify(context: Context, start: Start, index: Int) {
        if (!isOn(context)) return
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
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        // 분 단위 시각 + 순번. 같은 일정이 다시 울릴 일이 없으니 겹치지 않는다.
        val id = (start.at.toInstant(TimeZone.currentSystemDefault()).epochSeconds / 60 * 8 + index).toInt()
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}

/** 알람만 받는다. export 하지 않아 다른 앱이 부를 수 없다. */
class StartAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = StartAlarm.runInReceiver(this) { StartAlarm.onAlarm(context, intent) }
}

/** 재부팅·시간 변경·앱 업데이트 방송. 시스템 방송이라 export 하지만 하는 일은 다시 걸기뿐이다. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = StartAlarm.runInReceiver(this) { StartAlarm.reschedule(context) }
}
