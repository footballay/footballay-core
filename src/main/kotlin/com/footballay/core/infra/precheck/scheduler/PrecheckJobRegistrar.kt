package com.footballay.core.infra.precheck.scheduler

import com.footballay.core.infra.precheck.model.PrecheckPhase
import com.footballay.core.logger
import org.quartz.JobBuilder
import org.quartz.JobKey
import org.quartz.Scheduler
import org.quartz.SimpleScheduleBuilder
import org.quartz.Trigger
import org.quartz.TriggerBuilder
import org.quartz.TriggerKey
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.Date

/**
 * target 1개 = Quartz job 1개(group `PRECHECK`). 구간마다 trigger를 따로 겁니다.
 * - PRE: 킥오프 90분 전부터 킥오프까지 5분 간격
 * - LIVE: 킥오프부터 30초 간격. 양쪽 종료가 관측되면 poller가 지웁니다.
 * - POST: 종료 관측 후 체크포인트마다 1회
 * 제거할 때는 `PRECHECK` group의 job만 지우면 됩니다.
 */
@Component
class PrecheckJobRegistrar(
    private val scheduler: Scheduler,
) {
    private val log = logger()

    /** 등록 직후 PRE·LIVE trigger를 겁니다. 킥오프가 이미 지났으면 LIVE부터 시작합니다. */
    fun scheduleInitial(
        targetId: Long,
        kickoffAt: Instant,
        now: Instant,
    ) {
        ensureJob(targetId)
        schedulePreAndLive(targetId, kickoffAt, now)
    }

    /**
     * 킥오프가 바뀐 target의 PRE·LIVE trigger를 새 킥오프 기준으로 다시 겁니다.
     * 새 PRE 구간이 이미 지났으면 PRE trigger는 남기지 않습니다.
     */
    fun reschedule(
        targetId: Long,
        kickoffAt: Instant,
        now: Instant,
    ) {
        unschedule(targetId, "pre")
        schedulePreAndLive(targetId, kickoffAt, now)
    }

    private fun schedulePreAndLive(
        targetId: Long,
        kickoffAt: Instant,
        now: Instant,
    ) {
        val preStart = maxOf(now, kickoffAt.minus(PRE_WINDOW))
        if (preStart < kickoffAt) {
            schedule(
                trigger(targetId, PrecheckPhase.PRE, "pre", preStart)
                    .withSchedule(repeatForever(PRE_INTERVAL))
                    .endAt(Date.from(kickoffAt))
                    .build(),
            )
        }
        val liveStart = maxOf(now, kickoffAt)
        // 끝난 경기를 늦게 등록해도 LIVE poll이 최소 몇 번은 돌아 종료를 관측하고 POST로 넘어가게 합니다.
        val liveEnd = maxOf(kickoffAt.plus(LIVE_HARD_LIMIT), liveStart.plus(LIVE_MIN_RUN))
        schedule(
            trigger(targetId, PrecheckPhase.LIVE, "live", liveStart)
                .withSchedule(repeatForever(LIVE_INTERVAL))
                .endAt(Date.from(liveEnd))
                .build(),
        )
        log.info("Precheck jobs scheduled. targetId={}, kickoffAt={}, preStart={}", targetId, kickoffAt, preStart)
    }

    /** LIVE를 끝내고 종료 시점 기준 체크포인트를 겁니다. */
    fun switchToPost(
        targetId: Long,
        endObservedAt: Instant,
    ) {
        unschedule(targetId, "pre")
        unschedule(targetId, "live")
        POST_CHECKPOINTS.forEachIndexed { index, offset ->
            schedule(
                trigger(targetId, PrecheckPhase.POST, "post-$index", endObservedAt.plus(offset))
                    .usingJobData(KEY_LAST, index == POST_CHECKPOINTS.lastIndex)
                    .withSchedule(SimpleScheduleBuilder.simpleSchedule().withMisfireHandlingInstructionFireNow())
                    .build(),
            )
        }
        log.info("Precheck switched to POST. targetId={}, endObservedAt={}", targetId, endObservedAt)
    }

    fun unschedulePre(targetId: Long) = unschedule(targetId, "pre")

    fun delete(targetId: Long): Boolean {
        val deleted = scheduler.deleteJob(jobKey(targetId))
        log.info("Precheck job deleted. targetId={}, deleted={}", targetId, deleted)
        return deleted
    }

    fun triggerSummaries(targetId: Long): List<String> =
        scheduler.getTriggersOfJob(jobKey(targetId)).map { "${it.key.name}@${it.nextFireTime?.toInstant()}" }

    fun nextFireAt(targetId: Long): Instant? =
        scheduler.getTriggersOfJob(jobKey(targetId)).mapNotNull { it.nextFireTime?.toInstant() }.minOrNull()

    private fun ensureJob(targetId: Long) {
        val job =
            JobBuilder
                .newJob(PrecheckPollJob::class.java)
                .withIdentity(jobKey(targetId))
                .usingJobData(KEY_TARGET_ID, targetId)
                .storeDurably(true)
                .build()
        scheduler.addJob(job, true)
    }

    private fun trigger(
        targetId: Long,
        phase: PrecheckPhase,
        name: String,
        startAt: Instant,
    ): TriggerBuilder<Trigger> =
        TriggerBuilder
            .newTrigger()
            .withIdentity(triggerKey(targetId, name))
            .forJob(jobKey(targetId))
            .usingJobData(KEY_PHASE, phase.name)
            .startAt(Date.from(startAt))

    private fun schedule(trigger: Trigger) {
        if (scheduler.checkExists(trigger.key)) {
            scheduler.rescheduleJob(trigger.key, trigger)
        } else {
            scheduler.scheduleJob(trigger)
        }
    }

    private fun unschedule(
        targetId: Long,
        name: String,
    ) {
        scheduler.unscheduleJob(triggerKey(targetId, name))
    }

    private fun repeatForever(interval: Duration) =
        SimpleScheduleBuilder
            .simpleSchedule()
            .withIntervalInMilliseconds(interval.toMillis())
            .repeatForever()
            // 재배포 등으로 놓친 회차를 몰아서 실행하지 않습니다. 빠진 구간은 poll 간격으로 드러납니다.
            .withMisfireHandlingInstructionNextWithRemainingCount()

    companion object {
        const val GROUP = "PRECHECK"
        const val KEY_TARGET_ID = "targetId"
        const val KEY_PHASE = "phase"
        const val KEY_LAST = "last"

        val PRE_WINDOW: Duration = Duration.ofMinutes(90)
        val PRE_INTERVAL: Duration = Duration.ofMinutes(5)
        val LIVE_INTERVAL: Duration = Duration.ofSeconds(30)

        /** 이 시간이 지나면 종료가 관측되지 않아도 POST로 넘어갑니다. */
        val LIVE_SAFETY_LIMIT: Duration = Duration.ofHours(3)

        /** LIVE trigger 자체의 끝. poller가 [LIVE_SAFETY_LIMIT]에서 먼저 POST로 넘깁니다. */
        val LIVE_HARD_LIMIT: Duration = Duration.ofHours(4)

        val LIVE_MIN_RUN: Duration = Duration.ofMinutes(10)

        val POST_CHECKPOINTS: List<Duration> =
            listOf(
                Duration.ofMinutes(5),
                Duration.ofMinutes(15),
                Duration.ofMinutes(30),
                Duration.ofHours(1),
                Duration.ofHours(2),
                Duration.ofHours(3),
                Duration.ofHours(6),
                Duration.ofHours(12),
                Duration.ofHours(24),
            )

        fun jobKey(targetId: Long) = JobKey("target-$targetId", GROUP)

        fun triggerKey(
            targetId: Long,
            name: String,
        ) = TriggerKey("target-$targetId-$name", GROUP)
    }
}
