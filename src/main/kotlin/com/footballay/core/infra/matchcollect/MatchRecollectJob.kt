package com.footballay.core.infra.matchcollect

import com.footballay.core.infra.scheduler.config.MatchCollectProperties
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

/** 종료 뒤 하루 이상 지난 경기를 다시 동기화합니다. 대상과 기간은 [MatchRecollector]. */
@DisallowConcurrentExecution
class MatchRecollectJob(
    private val recollector: MatchRecollector,
) : Job {
    private val log = logger()

    override fun execute(context: JobExecutionContext) {
        val result = recollector.recollect()
        if (result.failed > 0) {
            log.warn("Match recollect job completed with failures - result={}", result)
            return
        }
        log.info("Match recollect job completed - result={}", result)
    }
}

@Component
@ConditionalOnProperty(
    prefix = MatchCollectProperties.PREFIX,
    name = [MatchCollectProperties.RECOLLECT_ENABLED],
    havingValue = "true",
    matchIfMissing = true,
)
class MatchRecollectScheduler(
    private val scheduler: Scheduler,
    private val properties: MatchCollectProperties,
) {
    private val log = logger()

    @Order(115)
    @EventListener(ApplicationReadyEvent::class)
    fun registerOnStartup() {
        val recollect = properties.recollect
        try {
            val job =
                JobBuilder
                    .newJob(MatchRecollectJob::class.java)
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
                            .cronSchedule(recollect.cron)
                            .inTimeZone(TimeZone.getTimeZone(recollect.timeZone))
                            .withMisfireHandlingInstructionDoNothing(),
                    ).build()
            if (scheduler.checkExists(JOB_KEY)) {
                scheduler.deleteJob(JOB_KEY)
            }
            scheduler.scheduleJob(job, trigger)
            log.info("Match recollect job registered - cron={}, timeZone={}", recollect.cron, recollect.timeZone)
        } catch (e: Exception) {
            log.error("Failed to register match recollect job", e)
        }
    }

    companion object {
        private const val GROUP = "batch:match-collect"
        val JOB_KEY: JobKey = JobKey.jobKey("recollect", GROUP)
        val TRIGGER_KEY: TriggerKey = TriggerKey.triggerKey("recollect:cron", GROUP)
    }
}
