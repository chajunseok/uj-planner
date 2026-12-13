package com.uj.planner

import android.app.Application
import com.uj.planner.data.Backup
import com.uj.planner.data.createPlannerDatabase
import com.uj.planner.data.PlannerRepository
import com.uj.planner.domain.nowLocalDateTime
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** DI 프레임워크 없이 여기서 직접 조립한다. 화면은 이 객체에서 의존성을 꺼내 생성자로 넘긴다. */
class PlannerApp : Application() {
    private val database by lazy { createPlannerDatabase(this) }
    val repository: PlannerRepository by lazy { PlannerRepository(database) }
    val backup: Backup by lazy { Backup(this, database) }

    override fun onCreate() {
        super.onCreate()
        StartAlarm.createChannel(this)
        // 일정이 바뀔 때마다 다음 시작 알림을 다시 건다. 시간표를 바꾸는 쓰기는 모두 앱이 떠 있을 때 일어난다.
        MainScope().launch {
            repository.observeStarts(nowLocalDateTime().date).collect { StartAlarm.schedule(this@PlannerApp, it) }
        }
    }
}
