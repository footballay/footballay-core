package com.footballay.core.infra.playerform

import com.footballay.core.common.result.DomainResult
import com.footballay.core.domain.playerform.PlayerFormRefresher
import com.footballay.core.logger
import org.quartz.CronScheduleBuilder
import org.quartz.DisallowConcurrentExecution
import org.quartz.Job
import org.quartz.JobBuilder
import org.quartz.JobExecutionContext
import org.quartz.JobKey
import org.quartz.Scheduler
import org.quartz.TriggerBuilder
import org.quartz.TriggerKey
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import java.util.TimeZone

/** 경기 수집을 켠 리그 전부의 폼을 다시 계산합니다. 어드민 "다시 계산"과 같은 [PlayerFormRefresher.refresh] 를 부릅니다. */
@DisallowConcurrentExecution
class PlayerFormRefreshJob(
    private val refresher: PlayerFormRefresher,
) : Job {
    private val log = logger()

    override fun execute(context: JobExecutionContext) {
        val results = refresher.refreshAll()
        val failed = results.filterValues { it is DomainResult.Fail }
        if (failed.isNotEmpty()) {
            log.warn("Player form refresh job completed with failures - leagues={}, failed={}", results.size, failed)
            return
        }
        log.info("Player form refresh job completed - leagues={}", results.size)
    }
}

@Component
@ConditionalOnProperty(
    prefix = PlayerFormProperties.PREFIX,
    name = [PlayerFormProperties.JOB_ENABLED],
    havingValue = "true",
    matchIfMissing = true,
)
class PlayerFormRefreshScheduler(
    private val scheduler: Scheduler,
    private val properties: PlayerFormProperties,
) {
    private val log = logger()

    @Order(120)
    @EventListener(ApplicationReadyEvent::class)
    fun registerOnStartup() {
        try {
            val job =
                JobBuilder
                    .newJob(PlayerFormRefreshJob::class.java)
                    .withIdentity(JOB_KEY)
                    .storeDurably(true)
                    .build()
            val trigger =
                TriggerBuilder
                    .newTrigger()
                    .withIdentity(TRIGGER_KEY)
                    .forJob(JOB_KEY)
                    .withSchedule(
                        CronScheduleBuilder
                            .cronSchedule(properties.job.cron)
                            .inTimeZone(TimeZone.getTimeZone(properties.job.timeZone))
                            .withMisfireHandlingInstructionDoNothing(),
                    ).build()
            if (scheduler.checkExists(JOB_KEY)) {
                scheduler.deleteJob(JOB_KEY)
            }
            scheduler.scheduleJob(job, trigger)
            log.info(
                "Player form refresh job registered - cron={}, timeZone={}",
                properties.job.cron,
                properties.job.timeZone,
            )
        } catch (e: Exception) {
            log.error("Failed to register player form refresh job", e)
        }
    }

    companion object {
        private const val GROUP = "batch:player-form"
        val JOB_KEY: JobKey = JobKey.jobKey("refresh", GROUP)
        val TRIGGER_KEY: TriggerKey = TriggerKey.triggerKey("refresh:cron", GROUP)
    }
}
