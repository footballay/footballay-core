package com.footballay.core.infra.precheck.scheduler

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.infra.precheck.poll.PrecheckPoller
import com.footballay.core.logger
import org.quartz.DisallowConcurrentExecution
import org.quartz.Job
import org.quartz.JobExecutionContext

/**
 * PRE·LIVE·POST 모두 이 job 하나가 처리합니다. 구간은 trigger의 job data로 구분합니다.
 * 예외를 던지지 않습니다. 한 번 실패해도 다음 회차는 그대로 돌아야 하기 때문입니다.
 */
@DisallowConcurrentExecution
class PrecheckPollJob(
    private val poller: PrecheckPoller,
) : Job {
    private val log = logger()

    override fun execute(context: JobExecutionContext) {
        val data = context.mergedJobDataMap
        val targetId = data.getLong(PrecheckJobRegistrar.KEY_TARGET_ID)
        val phase = PrecheckPhase.valueOf(data.getString(PrecheckJobRegistrar.KEY_PHASE))
        val last = data.containsKey(PrecheckJobRegistrar.KEY_LAST) && data.getBoolean(PrecheckJobRegistrar.KEY_LAST)
        try {
            poller.poll(targetId, phase, last)
        } catch (e: Exception) {
            log.error("Precheck poll failed. targetId={}, phase={}", targetId, phase, e)
        }
    }
}
