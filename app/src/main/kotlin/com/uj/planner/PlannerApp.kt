package com.uj.planner

import android.app.Application
import com.uj.planner.data.Backup
import com.uj.planner.data.createPlannerDatabase
import com.uj.planner.data.PlannerRepository
import com.uj.planner.domain.nowLocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** DI 프레임워크 없이 여기서 직접 조립한다. 화면은 이 객체에서 의존성을 꺼내 생성자로 넘긴다. */
class PlannerApp : Application() {
    private val database by lazy { createPlannerDatabase(this) }
    val repository: PlannerRepository by lazy { PlannerRepository(database) }
    val backup: Backup by lazy { Backup(this, database) }

    /** 화면보다 오래 사는 일. 화면을 떠나도 끝까지 간다. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        StartAlarm.createChannel(this)
        // 일정이 바뀔 때마다 다음 시작 알림을 다시 건다. 시간표를 바꾸는 쓰기는 모두 앱이 떠 있을 때 일어난다.
        // 여기 흐름은 바뀜을 알아채는 데만 쓰고, 거는 것은 reschedule 이 그때의 오늘로 새로 읽어 한다.
        // ponytail: 프로세스가 일주일 넘게 살면 그 뒤 날짜의 편집은 여기서 못 알아챈다. 알람이 울릴 때 다시 걸리므로 두었다.
        appScope.launch {
            repository.observeStarts(nowLocalDateTime().date).collectLatest { StartAlarm.reschedule(this@PlannerApp) }
        }
    }
}
